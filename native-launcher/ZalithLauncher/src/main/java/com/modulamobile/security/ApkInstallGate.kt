package com.modulamobile.security

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/**
 * Universal pre-installation security gate for Modula Mobile.
 *
 * Enforces that EVERY APK installation route (Full APK, Delta-reconstructed APK,
 * streaming bsdiff PackageInstaller session, recovery download, or cached binary)
 * MUST pass authoritative trust verification before a PackageInstaller session
 * can be committed or an installer intent can be dispatched.
 */
object ApkInstallGate {

    private const val TAG = "ApkInstallGate"
    private const val ANDROID_ATTR_VERSION_NAME = 0x0101021c
    private const val ANDROID_XML_NAMESPACE = "http://schemas.android.com/apk/res/android"
    internal const val SESSION_CHUNK_SIZE_BYTES = 256 * 1024
    private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")

    private class SessionSnapshotTamperedException(message: String, cause: Throwable? = null) :
        SecurityException(message, cause)

    internal data class PinnedSessionSnapshot(
        val dataSource: com.android.apksig.util.DataSource,
        val sha256: String
    )

    internal fun createSessionDataSource(
        session: android.content.pm.PackageInstaller.Session,
        apkSizeBytes: Long
    ): com.android.apksig.util.DataSource {
        return object : com.android.apksig.util.DataSource {
            override fun size(): Long = apkSizeBytes

            override fun feed(offset: Long, size: Long, sink: com.android.apksig.util.DataSink) {
                if (size <= 0L) return
                session.openRead("base.apk").use { raw ->
                    var remainingToSkip = offset
                    while (remainingToSkip > 0L) {
                        val skipped = raw.skip(remainingToSkip)
                        if (skipped <= 0L) {
                            if (raw.read() == -1) throw java.io.EOFException("Unexpected EOF while skipping to $offset")
                            remainingToSkip--
                        } else {
                            remainingToSkip -= skipped
                        }
                    }
                    val buf = ByteArray(64 * 1024)
                    var remaining = size
                    while (remaining > 0L) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val read = raw.read(buf, 0, toRead)
                        if (read == -1) throw java.io.EOFException("Unexpected EOF at offset ${offset + (size - remaining)}")
                        sink.consume(buf, 0, read)
                        remaining -= read
                    }
                }
            }

            override fun getByteBuffer(offset: Long, size: Int): ByteBuffer {
                val out = ByteBuffer.allocate(size)
                copyTo(offset, size, out)
                out.flip()
                return out
            }

            override fun copyTo(offset: Long, size: Int, dest: ByteBuffer) {
                feed(offset, size.toLong(), object : com.android.apksig.util.DataSink {
                    override fun consume(buf: ByteArray, off: Int, len: Int) {
                        dest.put(buf, off, len)
                    }
                    override fun consume(buf: ByteBuffer) {
                        dest.put(buf)
                    }
                })
            }

            override fun slice(offset: Long, size: Long): com.android.apksig.util.DataSource {
                val outer = this
                return object : com.android.apksig.util.DataSource {
                    override fun size(): Long = size
                    override fun feed(subOffset: Long, subSize: Long, sink: com.android.apksig.util.DataSink) {
                        outer.feed(offset + subOffset, subSize, sink)
                    }
                    override fun getByteBuffer(subOffset: Long, subSize: Int): ByteBuffer =
                        outer.getByteBuffer(offset + subOffset, subSize)
                    override fun copyTo(subOffset: Long, subSize: Int, dest: ByteBuffer) {
                        outer.copyTo(offset + subOffset, subSize, dest)
                    }
                    override fun slice(subOffset: Long, subSize: Long): com.android.apksig.util.DataSource =
                        outer.slice(offset + subOffset, subSize)
                }
            }
        }
    }

    /**
     * Authoritative unified pre-commit gate for a staged streaming PackageInstaller.Session.
     * Applies the exact same apksig verification, signer policy, SHA-256, package identity,
     * anti-rollback, and version identity checks as full-APK installation.
     *
     * Requires both [expectedTargetSha256] and [actualStagedSha256] to be valid 64-char hex SHA-256 digests,
     * and fails closed if the currently installed version code cannot be determined.
     */
    fun verifyStagedSessionBeforeCommit(
        context: Context,
        session: android.content.pm.PackageInstaller.Session,
        apkSizeBytes: Long,
        expectedTargetSha256: String,
        actualStagedSha256: String? = null,
        expectedVersionCode: Int,
        expectedVersionName: String? = null,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision = verifyStagedSessionBeforeCommit(
        context = context,
        session = session,
        apkSizeBytes = apkSizeBytes,
        expectedTargetSha256 = expectedTargetSha256,
        actualStagedSha256 = actualStagedSha256,
        expectedVersionCode = expectedVersionCode.toLong(),
        expectedVersionName = expectedVersionName,
        allowlist = allowlist
    )

    fun verifyStagedSessionBeforeCommit(
        context: Context,
        session: android.content.pm.PackageInstaller.Session,
        apkSizeBytes: Long,
        expectedTargetSha256: String,
        actualStagedSha256: String? = null,
        expectedVersionCode: Long?,
        expectedVersionName: String? = null,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        if (apkSizeBytes <= 0L) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "Staged APK stream is empty ($apkSizeBytes bytes)."
            )
        }
        val expectedPackage = context.packageName
        if (expectedPackage.isBlank()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Installed application package name is blank."
            )
        }

        val pm = context.packageManager
        val installedVersionCode = getInstalledVersionCode(pm, expectedPackage)
            ?: return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Cannot verify anti-rollback policy: failed to query installed versionCode for '$expectedPackage'."
            )
        val installedFingerprints = getInstalledAppSignatures(context, pm).map { computeSha256(it.toByteArray()) }
        val rawSessionDataSource = createSessionDataSource(session, apkSizeBytes)

        val decision = verifySessionDataSource(
            rawSessionDataSource = rawSessionDataSource,
            expectedPackageName = expectedPackage,
            installedVersionCode = installedVersionCode,
            installedFingerprints = installedFingerprints,
            expectedVersionCode = expectedVersionCode,
            expectedVersionName = expectedVersionName,
            expectedApkSha256 = expectedTargetSha256,
            callerStagedSha256 = actualStagedSha256,
            allowlist = allowlist
        )
        if (decision is TrustDecision.Rejected) {
            Log.e(TAG, "SECURITY REJECTION at streaming pre-commit gate: ${decision.reason} - ${decision.details}")
        }
        return decision
    }

    internal fun verifySessionDataSource(
        rawSessionDataSource: com.android.apksig.util.DataSource,
        expectedPackageName: String,
        installedVersionCode: Long?,
        installedFingerprints: List<String>,
        expectedVersionCode: Long? = null,
        expectedVersionName: String? = null,
        expectedApkSha256: String,
        callerStagedSha256: String? = null,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS,
        sdkInt: Int = Build.VERSION.SDK_INT,
        afterSessionHashHook: (() -> Unit)? = null
    ): TrustDecision {
        if (!isValidSha256Hex(expectedApkSha256)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "Expected target APK SHA-256 is missing or malformed."
            )
        }

        val pinned = try {
            pinSessionDataSourceIntegrity(rawSessionDataSource)
        } catch (e: Exception) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "Failed to digest staged session APK: ${e.message}"
            )
        }

        if (!callerStagedSha256.isNullOrBlank() &&
            !pinned.sha256.equals(callerStagedSha256.trim(), ignoreCase = true)
        ) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "Staged APK digest changed before gate verification: expected=${callerStagedSha256.trim()}, observed=${pinned.sha256}"
            )
        }

        afterSessionHashHook?.invoke()

        return try {
            evaluateVerifiedArchivePolicy(
                dataSource = pinned.dataSource,
                expectedPackageName = expectedPackageName,
                installedVersionCode = installedVersionCode,
                installedFingerprints = installedFingerprints,
                expectedVersionCode = expectedVersionCode,
                expectedVersionName = expectedVersionName,
                expectedApkSha256 = expectedApkSha256,
                actualApkSha256 = pinned.sha256,
                requireApkSha256 = true,
                allowlist = allowlist,
                sdkInt = sdkInt
            )
        } catch (e: SessionSnapshotTamperedException) {
            TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                e.message ?: "Staged session contents changed between SHA-256 verification and signature verification."
            )
        }
    }

    /**
     * Reads [rawSource] once sequentially in [chunkSize]-byte blocks to compute both the full
     * SHA-256 digest and per-chunk SHA-256 digests, returning a [DataSource] that validates every
     * subsequent chunk read against its pinned digest before yielding bytes to [ApkVerifier] or
     * manifest parsing. Prevents staged-session TOCTOU without allocating an extra full-APK file.
     */
    internal fun pinSessionDataSourceIntegrity(
        rawSource: com.android.apksig.util.DataSource,
        chunkSize: Int = SESSION_CHUNK_SIZE_BYTES
    ): PinnedSessionSnapshot {
        val totalSize = rawSource.size()
        require(totalSize > 0L) { "Staged session DataSource must be non-empty ($totalSize)" }

        val fullDigest = MessageDigest.getInstance("SHA-256")
        val chunkDigest = MessageDigest.getInstance("SHA-256")
        val chunkHashes = mutableListOf<ByteArray>()
        var bytesInCurrentChunk = 0
        var totalObserved = 0L

        rawSource.feed(0L, totalSize, object : com.android.apksig.util.DataSink {
            override fun consume(buf: ByteArray, off: Int, len: Int) {
                var pos = off
                var remaining = len
                while (remaining > 0) {
                    val step = minOf(remaining, chunkSize - bytesInCurrentChunk)
                    fullDigest.update(buf, pos, step)
                    chunkDigest.update(buf, pos, step)
                    pos += step
                    remaining -= step
                    bytesInCurrentChunk += step
                    totalObserved += step
                    if (bytesInCurrentChunk == chunkSize) {
                        chunkHashes.add(chunkDigest.digest())
                        chunkDigest.reset()
                        bytesInCurrentChunk = 0
                    }
                }
            }

            override fun consume(buf: ByteBuffer) {
                val arr = ByteArray(buf.remaining())
                buf.get(arr)
                consume(arr, 0, arr.size)
            }
        })

        if (totalObserved != totalSize) {
            throw SessionSnapshotTamperedException(
                "Staged session size mismatch during digesting: expected=$totalSize, read=$totalObserved"
            )
        }
        if (bytesInCurrentChunk > 0) {
            chunkHashes.add(chunkDigest.digest())
        }

        val snapshotSha = fullDigest.digest().joinToString("") { "%02x".format(it) }
        val pinnedDataSource = createIntegrityPinnedDataSource(
            rawSource = rawSource,
            totalSize = totalSize,
            chunkSize = chunkSize,
            chunkHashes = chunkHashes
        )
        return PinnedSessionSnapshot(pinnedDataSource, snapshotSha)
    }

    private fun createIntegrityPinnedDataSource(
        rawSource: com.android.apksig.util.DataSource,
        totalSize: Long,
        chunkSize: Int,
        chunkHashes: List<ByteArray>
    ): com.android.apksig.util.DataSource {
        return object : com.android.apksig.util.DataSource {
            override fun size(): Long = totalSize

            override fun feed(offset: Long, size: Long, sink: com.android.apksig.util.DataSink) {
                if (offset < 0L || size < 0L || offset > totalSize || size > totalSize - offset) {
                    throw IndexOutOfBoundsException("Invalid read range: offset=$offset, size=$size, total=$totalSize")
                }
                if (size == 0L) return

                val firstChunk = (offset / chunkSize).toInt()
                val lastChunk = ((offset + size - 1L) / chunkSize).toInt()
                val verifierDigest = MessageDigest.getInstance("SHA-256")
                val endOffset = offset + size

                for (chunkIdx in firstChunk..lastChunk) {
                    val chunkStart = chunkIdx.toLong() * chunkSize
                    val expectedChunkLen = minOf(chunkSize.toLong(), totalSize - chunkStart).toInt()
                    val chunkBuf = ByteArray(expectedChunkLen)
                    var written = 0

                    try {
                        rawSource.feed(chunkStart, expectedChunkLen.toLong(), object : com.android.apksig.util.DataSink {
                            override fun consume(buf: ByteArray, off: Int, len: Int) {
                                if (written + len > expectedChunkLen) {
                                    throw SessionSnapshotTamperedException(
                                        "Staged session chunk $chunkIdx overflowed expected length $expectedChunkLen"
                                    )
                                }
                                System.arraycopy(buf, off, chunkBuf, written, len)
                                written += len
                            }

                            override fun consume(buf: ByteBuffer) {
                                val len = buf.remaining()
                                if (written + len > expectedChunkLen) {
                                    throw SessionSnapshotTamperedException(
                                        "Staged session chunk $chunkIdx overflowed expected length $expectedChunkLen"
                                    )
                                }
                                buf.get(chunkBuf, written, len)
                                written += len
                            }
                        })
                    } catch (e: SessionSnapshotTamperedException) {
                        throw e
                    } catch (e: Exception) {
                        throw SessionSnapshotTamperedException(
                            "Failed to read staged session chunk $chunkIdx cleanly: ${e.message}",
                            e
                        )
                    }

                    if (written != expectedChunkLen) {
                        throw SessionSnapshotTamperedException(
                            "Staged session chunk $chunkIdx truncated: expected=$expectedChunkLen, actual=$written"
                        )
                    }

                    verifierDigest.reset()
                    verifierDigest.update(chunkBuf, 0, expectedChunkLen)
                    val actualChunkDigest = verifierDigest.digest()
                    if (!MessageDigest.isEqual(actualChunkDigest, chunkHashes[chunkIdx])) {
                        throw SessionSnapshotTamperedException(
                            "Staged session modified after SHA-256 calculation (chunk $chunkIdx mismatch at offset $chunkStart)."
                        )
                    }

                    val sliceStart = maxOf(offset, chunkStart)
                    val sliceEnd = minOf(endOffset, chunkStart + expectedChunkLen)
                    val localOff = (sliceStart - chunkStart).toInt()
                    val localLen = (sliceEnd - sliceStart).toInt()
                    if (localLen > 0) {
                        sink.consume(chunkBuf, localOff, localLen)
                    }
                }
            }

            override fun getByteBuffer(offset: Long, size: Int): ByteBuffer {
                val out = ByteBuffer.allocate(size)
                copyTo(offset, size, out)
                out.flip()
                return out
            }

            override fun copyTo(offset: Long, size: Int, dest: ByteBuffer) {
                feed(offset, size.toLong(), object : com.android.apksig.util.DataSink {
                    override fun consume(buf: ByteArray, off: Int, len: Int) {
                        dest.put(buf, off, len)
                    }

                    override fun consume(buf: ByteBuffer) {
                        dest.put(buf)
                    }
                })
            }

            override fun slice(offset: Long, size: Long): com.android.apksig.util.DataSource {
                if (offset < 0L || size < 0L || offset > totalSize || size > totalSize - offset) {
                    throw IndexOutOfBoundsException("Invalid slice range: offset=$offset, size=$size, total=$totalSize")
                }
                val outer = this
                return object : com.android.apksig.util.DataSource {
                    override fun size(): Long = size
                    override fun feed(subOffset: Long, subSize: Long, sink: com.android.apksig.util.DataSink) {
                        if (subOffset < 0L || subSize < 0L || subOffset > size || subSize > size - subOffset) {
                            throw IndexOutOfBoundsException("Invalid sub-slice range: offset=$subOffset, size=$subSize, slice=$size")
                        }
                        outer.feed(offset + subOffset, subSize, sink)
                    }

                    override fun getByteBuffer(subOffset: Long, subSize: Int): ByteBuffer =
                        outer.getByteBuffer(offset + subOffset, subSize)

                    override fun copyTo(subOffset: Long, subSize: Int, dest: ByteBuffer) {
                        outer.copyTo(offset + subOffset, subSize, dest)
                    }

                    override fun slice(subOffset: Long, subSize: Long): com.android.apksig.util.DataSource {
                        if (subOffset < 0L || subSize < 0L || subOffset > size || subSize > size - subOffset) {
                            throw IndexOutOfBoundsException("Invalid nested slice range")
                        }
                        return outer.slice(offset + subOffset, subSize)
                    }
                }
            }
        }
    }

    /**
     * Authoritative pre-installation verification gate for OTA file-based APKs (full download,
     * reconstructed patch APK, recovery download, or cached release APK).
     *
     * Requires a valid 64-character hex [expectedApkSha256] and fails closed if missing, blank,
     * malformed, or if the currently installed version code cannot be determined.
     */
    fun verifyBeforeInstall(
        context: Context,
        apkFile: File,
        expectedApkSha256: String,
        expectedVersionCode: Int,
        expectedVersionName: String? = null,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision = verifyBeforeInstall(
        context = context,
        apkFile = apkFile,
        expectedApkSha256 = expectedApkSha256,
        expectedVersionCode = expectedVersionCode.toLong(),
        expectedVersionName = expectedVersionName,
        allowlist = allowlist
    )

    fun verifyBeforeInstall(
        context: Context,
        apkFile: File,
        expectedApkSha256: String,
        expectedVersionCode: Long? = null,
        expectedVersionName: String? = null,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        Log.d(TAG, "Executing pre-installation trust audit on OTA APK: ${apkFile.absolutePath}")

        val expectedPackage = context.packageName
        if (expectedPackage.isBlank()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Installed application package name is blank."
            )
        }

        val pm = context.packageManager
        val installedVersionCode = getInstalledVersionCode(pm, expectedPackage)
            ?: return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Cannot verify anti-rollback policy: failed to query installed versionCode for '$expectedPackage'."
            )
        val installedFingerprints = getInstalledAppSignatures(context, pm).map { computeSha256(it.toByteArray()) }

        return verifyArchiveFile(
            apkFile = apkFile,
            expectedPackageName = expectedPackage,
            installedVersionCode = installedVersionCode,
            installedFingerprints = installedFingerprints,
            expectedVersionCode = expectedVersionCode,
            expectedVersionName = expectedVersionName,
            expectedApkSha256 = expectedApkSha256,
            requireApkSha256 = true,
            allowlist = allowlist,
            snapshotWorkDir = context.cacheDir
        )
    }

    /**
     * Non-OTA archive inspection helper for local diagnostics where no release manifest SHA-256 exists.
     * Enforces apksig v1/v2/v3 verification, signer trust policy, package identity, and anti-rollback
     * without an external release hash.
     *
     * SECURITY POLICY: OTA full-APK and reconstructed-patch installation routes MUST NEVER call
     * this method; they MUST call [verifyBeforeInstall] or [verifyStagedSessionBeforeCommit].
     */
    internal fun verifyNonOtaArchiveWithoutReleaseHash(
        context: Context,
        apkFile: File,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        val expectedPackage = context.packageName
        if (expectedPackage.isBlank()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Installed application package name is blank."
            )
        }
        val pm = context.packageManager
        val installedVersionCode = getInstalledVersionCode(pm, expectedPackage)
            ?: return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Cannot verify anti-rollback policy: failed to query installed versionCode for '$expectedPackage'."
            )
        val installedFingerprints = getInstalledAppSignatures(context, pm).map { computeSha256(it.toByteArray()) }
        return verifyArchiveFile(
            apkFile = apkFile,
            expectedPackageName = expectedPackage,
            installedVersionCode = installedVersionCode,
            installedFingerprints = installedFingerprints,
            expectedVersionCode = null,
            expectedVersionName = null,
            expectedApkSha256 = null,
            requireApkSha256 = false,
            allowlist = allowlist,
            snapshotWorkDir = context.cacheDir
        )
    }

    internal fun verifyArchiveFile(
        apkFile: File,
        expectedPackageName: String,
        installedVersionCode: Long?,
        installedFingerprints: List<String>,
        expectedVersionCode: Long? = null,
        expectedVersionName: String? = null,
        expectedApkSha256: String? = null,
        requireApkSha256: Boolean = true,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS,
        sdkInt: Int = Build.VERSION.SDK_INT,
        snapshotWorkDir: File? = null,
        afterSnapshotHashHook: (() -> Unit)? = null
    ): TrustDecision {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() <= 0L) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "APK file does not exist or has 0 bytes: ${apkFile.absolutePath}"
            )
        }

        if (requireApkSha256 && !isValidSha256Hex(expectedApkSha256)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "Expected APK SHA-256 is missing or malformed."
            )
        }

        return withImmutableSnapshotDataSource(
            sourceFile = apkFile,
            snapshotWorkDir = snapshotWorkDir ?: apkFile.parentFile,
            computeHash = requireApkSha256 || expectedApkSha256 != null
        ) { dataSource, actualSha256 ->
            afterSnapshotHashHook?.invoke()
            val decision = evaluateVerifiedArchivePolicy(
                dataSource = dataSource,
                expectedPackageName = expectedPackageName,
                installedVersionCode = installedVersionCode,
                installedFingerprints = installedFingerprints,
                expectedVersionCode = expectedVersionCode,
                expectedVersionName = expectedVersionName,
                expectedApkSha256 = expectedApkSha256,
                actualApkSha256 = actualSha256,
                requireApkSha256 = requireApkSha256,
                allowlist = allowlist,
                sdkInt = sdkInt
            )
            if (decision is TrustDecision.Rejected) {
                Log.e(TAG, "SECURITY REJECTION at pre-install gate: ${decision.reason} - ${decision.details}")
            }
            decision
        }
    }

    internal fun evaluateVerifiedArchivePolicy(
        dataSource: com.android.apksig.util.DataSource,
        expectedPackageName: String,
        installedVersionCode: Long?,
        installedFingerprints: List<String>,
        expectedVersionCode: Long? = null,
        expectedVersionName: String? = null,
        expectedApkSha256: String? = null,
        actualApkSha256: String? = null,
        requireApkSha256: Boolean = true,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS,
        sdkInt: Int = Build.VERSION.SDK_INT
    ): TrustDecision {
        // 0. Fail-closed installed version pre-check before allowing any monotonic comparison
        if (installedVersionCode == null || installedVersionCode <= 0L) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Cannot verify anti-rollback policy: installed version code is unknown or invalid ($installedVersionCode)."
            )
        }

        // 1. Target SHA-256 Check (mandatory for all OTA verification routes)
        if (requireApkSha256 || expectedApkSha256 != null) {
            val normalizedExpected = expectedApkSha256?.trim().orEmpty()
            val normalizedActual = actualApkSha256?.trim().orEmpty()
            if (!isValidSha256Hex(normalizedExpected) ||
                !isValidSha256Hex(normalizedActual) ||
                !normalizedActual.equals(normalizedExpected, ignoreCase = true)
            ) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.APK_HASH_MISMATCH,
                    "APK SHA-256 validation failed: expected=$expectedApkSha256, actual=$actualApkSha256"
                )
            }
        }

        // 2. Cryptographic v1/v2/v3 APK Signature Verification via official apksig
        val verifyResult = try {
            com.android.apksig.ApkVerifier.Builder(dataSource).build().verify()
        } catch (e: SessionSnapshotTamperedException) {
            throw e
        } catch (e: Exception) {
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "APK signature verification failed with exception: ${e.message}"
            )
        }

        if (!verifyResult.isVerified) {
            val errors = verifyResult.errors.joinToString("; ") { it.toString() }
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "APK failed v1/v2/v3 signature verification: $errors"
            )
        }

        val archiveFingerprints = verifyResult.signerCertificates.map { computeSha256(it.encoded) }.distinct()
        if (archiveFingerprints.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "Failed to extract verified signing certificates from APK archive."
            )
        }

        // 3. Signer Policy Evaluation (Compromised Denylist + Allowlist + Continuity)
        val signerDecision = DistributionTrustPolicy.evaluateApkSignerTrust(
            archiveFingerprints = archiveFingerprints,
            installedFingerprints = installedFingerprints,
            allowlist = allowlist
        )
        if (signerDecision is TrustDecision.Rejected) {
            return signerDecision
        }

        // 4. Parse Cryptographically Protected Binary AndroidManifest.xml
        val manifestBuffer = try {
            com.android.apksig.apk.ApkUtils.getAndroidManifest(dataSource)
        } catch (e: SessionSnapshotTamperedException) {
            throw e
        } catch (e: Exception) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Could not extract AndroidManifest.xml from verified APK: ${e.message}"
            )
        }

        val archivePackageName = try {
            com.android.apksig.apk.ApkUtils.getPackageNameFromBinaryAndroidManifest(manifestBuffer.slice())
        } catch (e: Exception) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Could not parse package name from APK manifest: ${e.message}"
            )
        }

        if (expectedPackageName.isBlank() || archivePackageName.isNullOrBlank() || archivePackageName != expectedPackageName) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Archive package name '${archivePackageName ?: "<missing>"}' does not match installed application '$expectedPackageName'."
            )
        }

        val archiveVersionCode = try {
            com.android.apksig.apk.ApkUtils.getLongVersionCodeFromBinaryAndroidManifest(manifestBuffer.slice())
        } catch (e: Exception) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Could not parse versionCode from APK manifest: ${e.message}"
            )
        }

        // 4b. API 26-27 compatibility: Android < P (API 28) only reports 32-bit signed PackageInfo.versionCode,
        // so APKs carrying non-zero versionCodeMajor or > Int.MAX_VALUE must be rejected explicitly.
        if (sdkInt < Build.VERSION_CODES.P &&
            ((archiveVersionCode ushr 32) != 0L || archiveVersionCode > Int.MAX_VALUE.toLong())
        ) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "APK versionCode $archiveVersionCode specifies non-zero versionCodeMajor / >32-bit version code, which is unsupported on Android SDK $sdkInt (< API 28)."
            )
        }
        if (sdkInt < Build.VERSION_CODES.P && expectedVersionCode != null &&
            ((expectedVersionCode ushr 32) != 0L || expectedVersionCode > Int.MAX_VALUE.toLong())
        ) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Expected target versionCode $expectedVersionCode exceeds 32-bit limit supported on Android SDK $sdkInt (< API 28)."
            )
        }

        // 5. Anti-Rollback & Exact Target VersionCode Binding
        if (archiveVersionCode <= 0L || archiveVersionCode <= installedVersionCode) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Version rollback rejected: archive version $archiveVersionCode <= installed version $installedVersionCode."
            )
        }

        if (expectedVersionCode != null && (expectedVersionCode <= 0L || archiveVersionCode != expectedVersionCode)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Archive version code $archiveVersionCode does not match expected update version $expectedVersionCode."
            )
        }

        // 6. Exact Target VersionName Binding
        if (!expectedVersionName.isNullOrBlank()) {
            val archiveVersionName = try {
                extractVersionNameFromBinaryAndroidManifest(manifestBuffer.slice())
            } catch (e: Exception) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.VERSION_ROLLBACK,
                    "Could not parse versionName from APK manifest: ${e.message}"
                )
            }
            if (archiveVersionName?.trim() != expectedVersionName.trim()) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.VERSION_ROLLBACK,
                    "Archive version name '${archiveVersionName ?: "<missing>"}' does not match expected update version '$expectedVersionName'."
                )
            }
        }

        val approvedSigner = (signerDecision as TrustDecision.Approved).signerFingerprint
        Log.d(
            TAG,
            "Unified apksig trust audit APPROVED: package=$archivePackageName, versionCode=$archiveVersionCode"
        )
        return TrustDecision.Approved(
            signerFingerprint = approvedSigner,
            details = "APK verified by pre-installation trust gate: apksig valid, signer allowed, package bound, version monotonic."
        )
    }

    internal fun extractVersionNameFromBinaryAndroidManifest(manifestBuffer: ByteBuffer): String? {
        val parser = com.android.apksig.internal.apk.AndroidBinXmlParser(manifestBuffer)
        var eventType = parser.eventType
        while (eventType != com.android.apksig.internal.apk.AndroidBinXmlParser.EVENT_END_DOCUMENT) {
            if (eventType == com.android.apksig.internal.apk.AndroidBinXmlParser.EVENT_START_ELEMENT &&
                parser.depth == 1 &&
                parser.name == "manifest" &&
                parser.namespace.isEmpty()
            ) {
                for (i in 0 until parser.attributeCount) {
                    val isVersionNameAttr =
                        parser.getAttributeNameResourceId(i) == ANDROID_ATTR_VERSION_NAME ||
                            (parser.getAttributeName(i) == "versionName" &&
                                parser.getAttributeNamespace(i) == ANDROID_XML_NAMESPACE)
                    if (isVersionNameAttr &&
                        parser.getAttributeValueType(i) == com.android.apksig.internal.apk.AndroidBinXmlParser.VALUE_TYPE_STRING
                    ) {
                        return parser.getAttributeStringValue(i)
                    }
                }
                return null
            }
            eventType = parser.next()
        }
        return null
    }

    internal fun isValidSha256Hex(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return SHA256_HEX_REGEX.matches(raw.trim())
    }

    internal fun getInstalledVersionCode(pm: PackageManager, packageName: String): Long? =
        queryInstalledVersionCode(packageName) { pkg -> pm.getPackageInfo(pkg, 0) }

    internal fun queryInstalledVersionCode(
        packageName: String,
        sdkInt: Int = Build.VERSION.SDK_INT,
        packageInfoProvider: (String) -> android.content.pm.PackageInfo?
    ): Long? {
        return try {
            val pkgInfo = packageInfoProvider(packageName) ?: return null
            val code = if (sdkInt >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            code.takeIf { it > 0L }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query installed versionCode for '$packageName': ${e.message}", e)
            null
        }
    }

    /**
     * Copies [sourceFile] into a newly created, owner-private, exclusively locked snapshot file and
     * computes SHA-256 (when requested) and runs verification against the exact same snapshot [DataSource].
     * Eliminates TOCTOU races where [sourceFile] could be mutated between integrity and signature checks.
     */
    private inline fun withImmutableSnapshotDataSource(
        sourceFile: File,
        snapshotWorkDir: File?,
        computeHash: Boolean,
        block: (dataSource: com.android.apksig.util.DataSource, actualSha256: String?) -> TrustDecision
    ): TrustDecision {
        var snapshotPath: Path? = null
        var snapshotLock: FileLock? = null
        var snapshotRaf: RandomAccessFile? = null
        return try {
            val baseDir = snapshotWorkDir?.takeIf { it.isDirectory || it.mkdirs() }?.toPath()
            snapshotPath = createPrivateTempSnapshot(baseDir)
            snapshotRaf = RandomAccessFile(snapshotPath.toFile(), "rw")
            val channel: FileChannel = snapshotRaf.channel
            snapshotLock = channel.lock()

            var snapshotSize = 0L
            sourceFile.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                val outBuf = ByteBuffer.wrap(buffer)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    outBuf.limit(read)
                    outBuf.position(0)
                    while (outBuf.hasRemaining()) {
                        snapshotSize += channel.write(outBuf)
                    }
                }
            }
            if (snapshotSize <= 0L) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.APK_HASH_MISMATCH,
                    "APK snapshot is empty ($snapshotSize bytes): ${sourceFile.absolutePath}"
                )
            }
            channel.truncate(snapshotSize)
            channel.force(true)
            channel.position(0L)

            val snapshotDataSource = com.android.apksig.util.DataSources.asDataSource(snapshotRaf, 0L, snapshotSize)
            val actualSha256 = if (computeHash) computeDataSourceSha256(snapshotDataSource) else null
            block(snapshotDataSource, actualSha256)
        } catch (e: Exception) {
            Log.e(TAG, "SECURITY REJECTION creating or reading APK verification snapshot: ${e.message}", e)
            TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "Failed to read or verify APK archive snapshot: ${e.message}"
            )
        } finally {
            try { snapshotLock?.release() } catch (_: Exception) {}
            try { snapshotRaf?.close() } catch (_: Exception) {}
            snapshotPath?.let { path ->
                try { Files.deleteIfExists(path) } catch (_: Exception) {}
            }
        }
    }

    private fun createPrivateTempSnapshot(baseDir: Path?): Path {
        return try {
            val ownerOnlyAttr = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
            if (baseDir != null) {
                Files.createTempFile(baseDir, ".modula_apk_snapshot_", ".apk", ownerOnlyAttr)
            } else {
                Files.createTempFile(".modula_apk_snapshot_", ".apk", ownerOnlyAttr)
            }
        } catch (_: UnsupportedOperationException) {
            // Windows / non-POSIX filesystems
            if (baseDir != null) {
                Files.createTempFile(baseDir, ".modula_apk_snapshot_", ".apk")
            } else {
                Files.createTempFile(".modula_apk_snapshot_", ".apk")
            }
        }
    }

    internal fun computeDataSourceSha256(dataSource: com.android.apksig.util.DataSource): String {
        val md = MessageDigest.getInstance("SHA-256")
        val sink = object : com.android.apksig.util.DataSink {
            override fun consume(buf: ByteArray, off: Int, len: Int) {
                md.update(buf, off, len)
            }

            override fun consume(buf: ByteBuffer) {
                val slice = buf.slice()
                md.update(slice)
                buf.position(buf.limit())
            }
        }
        dataSource.feed(0L, dataSource.size(), sink)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun getInstalledAppSignatures(context: Context, pm: PackageManager): List<Signature> {
        val sigs = mutableListOf<Signature>()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = pkgInfo.signingInfo
                if (signingInfo != null) {
                    val certs = if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners
                    } else {
                        signingInfo.signingCertificateHistory
                    }
                    certs?.let { sigs.addAll(it) }
                }
            }
            if (sigs.isEmpty()) {
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.let { sigs.addAll(it) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read installed package signatures", e)
        }
        return sigs
    }

    private fun computeSha256(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}

