package com.modulamobile.security

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.android.apksig.apk.ApkUtils
import com.android.apksig.util.DataSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkVerificationParityTest {

    private data class SigningIdentity(
        val keyPair: KeyPair,
        val cert: X509Certificate,
        val sha256: String
    )

    @Test
    fun validFullApkAndStagedDataSourceApproveIdentically() {
        val signer = generateSigningIdentity("Modula Release Key")
        val apkFile = createSignedTestApk(
            packageName = "com.modulamobile.launcher.v2",
            versionCode = 3,
            versionName = "1.0.2",
            signer = signer
        )
        try {
            val expectedSha = sha256Hex(apkFile.readBytes())
            val allowlist = setOf(signer.sha256)

            val fileDecision = ApkInstallGate.verifyArchiveFile(
                apkFile = apkFile,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = expectedSha,
                allowlist = allowlist
            )
            assertTrue("Full APK should be approved: $fileDecision", fileDecision is TrustDecision.Approved)

            val stagedBytes = apkFile.readBytes()
            val streamDecision = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(stagedBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = expectedSha,
                actualApkSha256 = sha256Hex(stagedBytes),
                allowlist = allowlist
            )
            assertTrue("Staged DataSource should be approved: $streamDecision", streamDecision is TrustDecision.Approved)
        } finally {
            apkFile.delete()
        }
    }

    @Test
    fun modifiedApkRejectedBySha256AndByApksigSignatureOnBothPaths() {
        val signer = generateSigningIdentity("Modula Release Key")
        val apkFile = createSignedTestApk(
            packageName = "com.modulamobile.launcher.v2",
            versionCode = 3,
            versionName = "1.0.2",
            signer = signer
        )
        try {
            val originalSha = sha256Hex(apkFile.readBytes())
            val tamperedBytes = apkFile.readBytes()
            // Flip a payload byte near the start of the APK (inside payload entry)
            tamperedBytes[45] = (tamperedBytes[45].toInt() xor 0xFF).toByte()
            apkFile.writeBytes(tamperedBytes)
            val tamperedSha = sha256Hex(tamperedBytes)
            val allowlist = setOf(signer.sha256)

            // 1. Caught at SHA-256 layer when expected hash matches genuine APK
            val hashMismatchFile = ApkInstallGate.verifyArchiveFile(
                apkFile = apkFile,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = originalSha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (hashMismatchFile as TrustDecision.Rejected).reason)

            val hashMismatchStream = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(tamperedBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = originalSha,
                actualApkSha256 = tamperedSha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (hashMismatchStream as TrustDecision.Rejected).reason)

            // 2. Caught at apksig cryptographic layer even if attacker supplies matching tampered SHA-256
            val sigTamperFile = ApkInstallGate.verifyArchiveFile(
                apkFile = apkFile,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = tamperedSha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (sigTamperFile as TrustDecision.Rejected).reason)

            val sigTamperStream = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(tamperedBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = tamperedSha,
                actualApkSha256 = tamperedSha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (sigTamperStream as TrustDecision.Rejected).reason)
        } finally {
            apkFile.delete()
        }
    }

    @Test
    fun unsignedAndUntrustedSignerApksRejectedAgainstProductionPolicy() {
        val unsignedFile = createUnsignedTestApk("com.modulamobile.launcher.v2", 3, "1.0.2")
        val unknownSigner = generateSigningIdentity("Rogue Debug Key")
        val untrustedSignedFile = createSignedTestApk("com.modulamobile.launcher.v2", 3, "1.0.2", unknownSigner)
        try {
            val unsignedSha = sha256Hex(unsignedFile.readBytes())
            val unsignedDecision = ApkInstallGate.verifyArchiveFile(
                apkFile = unsignedFile,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(unknownSigner.sha256),
                expectedVersionCode = 3L,
                expectedApkSha256 = unsignedSha,
                allowlist = setOf(unknownSigner.sha256)
            )
            assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (unsignedDecision as TrustDecision.Rejected).reason)

            val untrustedBytes = untrustedSignedFile.readBytes()
            val untrustedSha = sha256Hex(untrustedBytes)

            // Default production allowlist (immutable DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS)
            val prodPolicyFileDecision = ApkInstallGate.verifyArchiveFile(
                apkFile = untrustedSignedFile,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(unknownSigner.sha256),
                expectedVersionCode = 3L,
                expectedApkSha256 = untrustedSha
            )
            assertEquals(TrustRejectionReason.UNKNOWN_SIGNER, (prodPolicyFileDecision as TrustDecision.Rejected).reason)

            val prodPolicyStreamDecision = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(untrustedBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(unknownSigner.sha256),
                expectedVersionCode = 3L,
                expectedApkSha256 = untrustedSha,
                actualApkSha256 = untrustedSha
            )
            assertEquals(TrustRejectionReason.UNKNOWN_SIGNER, (prodPolicyStreamDecision as TrustDecision.Rejected).reason)

            // Empty allowlist fails closed
            val emptyAllowlistDecision = ApkInstallGate.verifyArchiveFile(
                apkFile = untrustedSignedFile,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(unknownSigner.sha256),
                expectedVersionCode = 3L,
                expectedApkSha256 = untrustedSha,
                allowlist = emptySet()
            )
            assertEquals(TrustRejectionReason.PRODUCTION_ALLOWLIST_EMPTY, (emptyAllowlistDecision as TrustDecision.Rejected).reason)
        } finally {
            unsignedFile.delete()
            untrustedSignedFile.delete()
        }
    }

    @Test
    fun wrongPackageNameRejectedOnBothPaths() {
        val signer = generateSigningIdentity("Modula Release Key")
        val wrongPkgApk = createSignedTestApk(
            packageName = "com.attacker.spoofed",
            versionCode = 3,
            versionName = "1.0.2",
            signer = signer
        )
        try {
            val bytes = wrongPkgApk.readBytes()
            val sha = sha256Hex(bytes)
            val allowlist = setOf(signer.sha256)

            val fileDecision = ApkInstallGate.verifyArchiveFile(
                apkFile = wrongPkgApk,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = sha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.PACKAGE_MISMATCH, (fileDecision as TrustDecision.Rejected).reason)

            val streamDecision = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(bytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = sha,
                actualApkSha256 = sha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.PACKAGE_MISMATCH, (streamDecision as TrustDecision.Rejected).reason)
        } finally {
            wrongPkgApk.delete()
        }
    }

    @Test
    fun rollbackSameVersionAndVersionNameMismatchRejectedOnBothPaths() {
        val signer = generateSigningIdentity("Modula Release Key")
        val downgradeApk = createSignedTestApk("com.modulamobile.launcher.v2", versionCode = 1, versionName = "1.0.0", signer = signer)
        val sameVersionApk = createSignedTestApk("com.modulamobile.launcher.v2", versionCode = 2, versionName = "1.0.1", signer = signer)
        val upgradeApk = createSignedTestApk("com.modulamobile.launcher.v2", versionCode = 3, versionName = "1.0.2", signer = signer)
        val allowlist = setOf(signer.sha256)
        try {
            // Downgrade (archive=1 < installed=2)
            assertBothPathsReject(downgradeApk, installedCode = 2, expectedCode = 1, expectedName = "1.0.0", allowlist = allowlist, signer = signer)
            // Same version (archive=2 == installed=2)
            assertBothPathsReject(sameVersionApk, installedCode = 2, expectedCode = 2, expectedName = "1.0.1", allowlist = allowlist, signer = signer)
            // VersionCode mismatch against expected target (archive=3 != expected=4)
            assertBothPathsReject(upgradeApk, installedCode = 2, expectedCode = 4, expectedName = "1.0.2", allowlist = allowlist, signer = signer)
            // VersionName mismatch against expected target (archive="1.0.2" != expected="1.0.99")
            assertBothPathsReject(upgradeApk, installedCode = 2, expectedCode = 3, expectedName = "1.0.99", allowlist = allowlist, signer = signer)
        } finally {
            downgradeApk.delete()
            sameVersionApk.delete()
            upgradeApk.delete()
        }
    }

    @Test
    fun installedVersionLookupFailureFailsClosedOnBothPaths() {
        val signer = generateSigningIdentity("Modula Release Key")
        val upgradeApk = createSignedTestApk("com.modulamobile.launcher.v2", versionCode = 3, versionName = "1.0.2", signer = signer)
        try {
            val bytes = upgradeApk.readBytes()
            val sha = sha256Hex(bytes)
            val allowlist = setOf(signer.sha256)

            // Null, zero, or negative installedVersionCode must fail closed in core policy on both paths
            for (badInstalledVersion in listOf<Long?>(null, 0L, -1L)) {
                val fileDecision = ApkInstallGate.verifyArchiveFile(
                    apkFile = upgradeApk,
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = badInstalledVersion,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = 3L,
                    expectedVersionName = "1.0.2",
                    expectedApkSha256 = sha,
                    allowlist = allowlist
                )
                assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (fileDecision as TrustDecision.Rejected).reason)

                val streamDecision = ApkInstallGate.evaluateVerifiedArchivePolicy(
                    dataSource = DataSources.asDataSource(ByteBuffer.wrap(bytes)),
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = badInstalledVersion,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = 3L,
                    expectedVersionName = "1.0.2",
                    expectedApkSha256 = sha,
                    actualApkSha256 = sha,
                    allowlist = allowlist
                )
                assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (streamDecision as TrustDecision.Rejected).reason)
            }

            // Simulate PackageManager throwing NameNotFoundException, returning null, returning versionCode <= 0,
            // and returning 64-bit longVersionCode values > Int.MAX_VALUE (whose .toInt() would truncate to 0 or negative)
            assertNull(
                ApkInstallGate.queryInstalledVersionCode("com.modulamobile.launcher.v2") {
                    throw android.content.pm.PackageManager.NameNotFoundException("Simulated lookup failure")
                }
            )
            assertNull(ApkInstallGate.queryInstalledVersionCode("com.modulamobile.launcher.v2") { null })
            assertNull(
                ApkInstallGate.queryInstalledVersionCode("com.modulamobile.launcher.v2") {
                    android.content.pm.PackageInfo().apply { versionCode = 0 }
                }
            )
            assertNull(
                ApkInstallGate.queryInstalledVersionCode("com.modulamobile.launcher.v2", sdkInt = 28) {
                    object : android.content.pm.PackageInfo() {
                        override fun getLongVersionCode(): Long = -1L
                    }
                }
            )
            val truncatedToZeroIfInt = 1L shl 32
            assertEquals(
                truncatedToZeroIfInt,
                ApkInstallGate.queryInstalledVersionCode("com.modulamobile.launcher.v2", sdkInt = 28) {
                    object : android.content.pm.PackageInfo() {
                        override fun getLongVersionCode(): Long = truncatedToZeroIfInt
                    }
                }
            )
            assertEquals(
                Long.MAX_VALUE,
                ApkInstallGate.queryInstalledVersionCode("com.modulamobile.launcher.v2", sdkInt = 28) {
                    object : android.content.pm.PackageInfo() {
                        override fun getLongVersionCode(): Long = Long.MAX_VALUE
                    }
                }
            )
        } finally {
            upgradeApk.delete()
        }
    }

    @Test
    fun nonZeroVersionCodeMajorAndHighInstalledVersionPreservedAcrossBothPaths() {
        val signer = generateSigningIdentity("Modula Release Key")
        val majorUpgradeApk = createSignedTestApk(
            packageName = "com.modulamobile.launcher.v2",
            versionCode = 3,
            versionName = "1.0.3-major",
            signer = signer,
            versionCodeMajor = 1
        )
        val lowMajorApk = createSignedTestApk(
            packageName = "com.modulamobile.launcher.v2",
            versionCode = 20,
            versionName = "1.0.20",
            signer = signer
        )
        try {
            val majorBytes = majorUpgradeApk.readBytes()
            val majorSha = sha256Hex(majorBytes)
            val majorLongCode = (1L shl 32) or 3L
            val allowlist = setOf(signer.sha256)

            // 1. Archive with versionCodeMajor=1, versionCode=3 must NOT match expectedVersionCode=3L (low 32 bits only)
            val truncatedExpectFile = ApkInstallGate.verifyArchiveFile(
                apkFile = majorUpgradeApk,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.3-major",
                expectedApkSha256 = majorSha,
                allowlist = allowlist,
                sdkInt = 28
            )
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (truncatedExpectFile as TrustDecision.Rejected).reason)

            val truncatedExpectStream = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(majorBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.3-major",
                expectedApkSha256 = majorSha,
                actualApkSha256 = majorSha,
                allowlist = allowlist,
                sdkInt = 28
            )
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (truncatedExpectStream as TrustDecision.Rejected).reason)

            // 2. Same APK approved when full 64-bit longVersionCode matches across installed -> target
            val majorApprovedFile = ApkInstallGate.verifyArchiveFile(
                apkFile = majorUpgradeApk,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = (1L shl 32) or 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = majorLongCode,
                expectedVersionName = "1.0.3-major",
                expectedApkSha256 = majorSha,
                allowlist = allowlist,
                sdkInt = 28
            )
            assertTrue("Expected full 64-bit upgrade approval: $majorApprovedFile", majorApprovedFile is TrustDecision.Approved)

            val majorApprovedStream = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(majorBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = (1L shl 32) or 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = majorLongCode,
                expectedVersionName = "1.0.3-major",
                expectedApkSha256 = majorSha,
                actualApkSha256 = majorSha,
                allowlist = allowlist,
                sdkInt = 28
            )
            assertTrue("Expected full 64-bit staged upgrade approval: $majorApprovedStream", majorApprovedStream is TrustDecision.Approved)

            // 3. Out-of-Int-range installedVersionCode (major=1, minor=10) must reject a 32-bit versionCode=20 APK as rollback
            val lowBytes = lowMajorApk.readBytes()
            val lowSha = sha256Hex(lowBytes)
            val highInstalledCode = (1L shl 32) or 10L
            val highInstalledFileReject = ApkInstallGate.verifyArchiveFile(
                apkFile = lowMajorApk,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = highInstalledCode,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 20L,
                expectedVersionName = "1.0.20",
                expectedApkSha256 = lowSha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (highInstalledFileReject as TrustDecision.Rejected).reason)

            val highInstalledStreamReject = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(lowBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = highInstalledCode,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 20L,
                expectedVersionName = "1.0.20",
                expectedApkSha256 = lowSha,
                actualApkSha256 = lowSha,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (highInstalledStreamReject as TrustDecision.Rejected).reason)
        } finally {
            majorUpgradeApk.delete()
            lowMajorApk.delete()
        }
    }

    @Test
    fun missingBlankOrMalformedApkSha256RejectedOnBothOtaPaths() {
        val signer = generateSigningIdentity("Modula Release Key")
        val upgradeApk = createSignedTestApk("com.modulamobile.launcher.v2", versionCode = 3, versionName = "1.0.2", signer = signer)
        try {
            val bytes = upgradeApk.readBytes()
            val allowlist = setOf(signer.sha256)
            val invalidHashes = listOf("", "   ", "not-a-valid-sha256", "a".repeat(63), "a".repeat(65), "g".repeat(64))

            for (badHash in invalidHashes) {
                val fileDecision = ApkInstallGate.verifyArchiveFile(
                    apkFile = upgradeApk,
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = 2L,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = 3L,
                    expectedVersionName = "1.0.2",
                    expectedApkSha256 = badHash,
                    requireApkSha256 = true,
                    allowlist = allowlist
                )
                assertEquals(
                    "Expected APK_HASH_MISMATCH for full APK hash='$badHash'",
                    TrustRejectionReason.APK_HASH_MISMATCH,
                    (fileDecision as TrustDecision.Rejected).reason
                )

                val streamDecision = ApkInstallGate.evaluateVerifiedArchivePolicy(
                    dataSource = DataSources.asDataSource(ByteBuffer.wrap(bytes)),
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = 2L,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = 3L,
                    expectedVersionName = "1.0.2",
                    expectedApkSha256 = badHash,
                    actualApkSha256 = sha256Hex(bytes),
                    requireApkSha256 = true,
                    allowlist = allowlist
                )
                assertEquals(
                    "Expected APK_HASH_MISMATCH for stream hash='$badHash'",
                    TrustRejectionReason.APK_HASH_MISMATCH,
                    (streamDecision as TrustDecision.Rejected).reason
                )
            }

            // Passing null when requireApkSha256 = true also fails closed
            val nullFileHash = ApkInstallGate.verifyArchiveFile(
                apkFile = upgradeApk,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedApkSha256 = null,
                requireApkSha256 = true,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (nullFileHash as TrustDecision.Rejected).reason)

            val nullStreamHash = ApkInstallGate.evaluateVerifiedArchivePolicy(
                dataSource = DataSources.asDataSource(ByteBuffer.wrap(bytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedApkSha256 = null,
                actualApkSha256 = sha256Hex(bytes),
                requireApkSha256 = true,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (nullStreamHash as TrustDecision.Rejected).reason)
        } finally {
            upgradeApk.delete()
        }
    }

    @Test
    fun concurrentFileModificationBetweenHashAndVerifyCannotBypassSnapshot() {
        val signer = generateSigningIdentity("Modula Release Key")
        val validApk = createSignedTestApk("com.modulamobile.launcher.v2", versionCode = 3, versionName = "1.0.2", signer = signer)
        val tamperedApk = createSignedTestApk("com.modulamobile.launcher.v2", versionCode = 3, versionName = "1.0.2", signer = signer)
        val snapshotDir = java.nio.file.Files.createTempDirectory("modula_snapshot_dir_").toFile()
        try {
            val validBytes = validApk.readBytes()
            val validSha = sha256Hex(validBytes)
            val tamperedBytes = validBytes.copyOf().also { it[45] = (it[45].toInt() xor 0xFF).toByte() }
            tamperedApk.writeBytes(tamperedBytes)
            val tamperedSha = sha256Hex(tamperedBytes)
            val allowlist = setOf(signer.sha256)

            // Scenario 1: File starts valid; attacker overwrites disk file with tampered bytes AFTER snapshot hash
            // and BEFORE ApkVerifier. Verification MUST inspect the immutable snapshot consistently -> Approved.
            val targetFile1 = File(snapshotDir, "toctou_case1.apk").apply { writeBytes(validBytes) }
            val case1Decision = ApkInstallGate.verifyArchiveFile(
                apkFile = targetFile1,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = validSha,
                allowlist = allowlist,
                snapshotWorkDir = snapshotDir,
                afterSnapshotHashHook = { targetFile1.writeBytes(tamperedBytes) }
            )
            assertTrue("Snapshot must remain immune to disk mutation after hashing: $case1Decision", case1Decision is TrustDecision.Approved)

            // Scenario 2: File starts tampered (with expectedSha == tamperedSha); attacker swaps disk file to valid bytes
            // AFTER snapshot hash and BEFORE ApkVerifier. Both SHA-256 and ApkVerifier must see the same tampered snapshot -> Rejected!
            val targetFile2 = File(snapshotDir, "toctou_case2.apk").apply { writeBytes(tamperedBytes) }
            val case2Decision = ApkInstallGate.verifyArchiveFile(
                apkFile = targetFile2,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = tamperedSha,
                allowlist = allowlist,
                snapshotWorkDir = snapshotDir,
                afterSnapshotHashHook = { targetFile2.writeBytes(validBytes) }
            )
            assertEquals(
                "Attacker must not swap valid APK in after tampered snapshot hash: $case2Decision",
                TrustRejectionReason.INVALID_FINGERPRINT,
                (case2Decision as TrustDecision.Rejected).reason
            )

            // Scenario 3: File starts as another APK (different hash), swapped to expected APK after snapshot hash -> Rejected by hash!
            val targetFile3 = File(snapshotDir, "toctou_case3.apk").apply { writeBytes(tamperedBytes) }
            val case3Decision = ApkInstallGate.verifyArchiveFile(
                apkFile = targetFile3,
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signer.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = validSha,
                allowlist = allowlist,
                snapshotWorkDir = snapshotDir,
                afterSnapshotHashHook = { targetFile3.writeBytes(validBytes) }
            )
            assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (case3Decision as TrustDecision.Rejected).reason)

            // Ensure snapshot temporary files were cleaned up cleanly
            val leakedSnapshots = snapshotDir.listFiles()?.filter { it.name.startsWith(".modula_apk_snapshot_") }.orEmpty()
            assertTrue("Expected zero leaked snapshot temp files, found $leakedSnapshots", leakedSnapshots.isEmpty())
        } finally {
            validApk.delete()
            tamperedApk.delete()
            snapshotDir.deleteRecursively()
        }
    }

    @Test
    fun stagedSessionModificationBetweenDigestAndVerifyRejected() {
        val signerA = generateSigningIdentity("Modula Release Key")
        val signerB = generateSigningIdentity("Modula Secondary Key")
        val apkA = createSignedTestApk(
            packageName = "com.modulamobile.launcher.v2",
            versionCode = 3,
            versionName = "1.0.2",
            signer = signerA,
            extraPayloadBytes = 320 * 1024 // Spans >1 chunk (256 KB) to verify multi-chunk pinning
        )
        val apkB = createSignedTestApk(
            packageName = "com.modulamobile.launcher.v2",
            versionCode = 3,
            versionName = "1.0.2",
            signer = signerB,
            extraPayloadBytes = 320 * 1024
        )
        try {
            val bytesA = apkA.readBytes()
            val bytesB = apkB.readBytes()
            assertEquals("Test setup assumes comparable multi-chunk length or use exact size copy", true, bytesA.size > ApkInstallGate.SESSION_CHUNK_SIZE_BYTES)
            val shaA = sha256Hex(bytesA)
            val allowlistBoth = setOf(signerA.sha256, signerB.sha256)

            // 1. Unmodified multi-chunk session approves cleanly via gate-owned digest + chunk pinning
            var activeBytes = bytesA.copyOf()
            val unmodifiedDecision = ApkInstallGate.verifySessionDataSource(
                rawSessionDataSource = DataSources.asDataSource(ByteBuffer.wrap(activeBytes)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signerA.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = shaA,
                allowlist = allowlistBoth,
                sdkInt = 29
            )
            assertTrue("Unmodified multi-chunk session should approve: $unmodifiedDecision", unmodifiedDecision is TrustDecision.Approved)

            // 2. Caller supplies mismatched actualStagedSha256 -> gate ignores unverified claim and rejects
            val mismatchedCallerShaDecision = ApkInstallGate.verifySessionDataSource(
                rawSessionDataSource = DataSources.asDataSource(ByteBuffer.wrap(bytesA)),
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signerA.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = shaA,
                callerStagedSha256 = "f".repeat(64),
                allowlist = allowlistBoth,
                sdkInt = 29
            )
            assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (mismatchedCallerShaDecision as TrustDecision.Rejected).reason)

            // 3. Backing session buffer mutated in chunk 0 BETWEEN SHA-256 calculation and ApkVerifier -> rejected!
            val mutableChunk0 = bytesA.copyOf()
            val chunk0Toctou = ApkInstallGate.verifySessionDataSource(
                rawSessionDataSource = object : com.android.apksig.util.DataSource {
                    private fun backing() = DataSources.asDataSource(ByteBuffer.wrap(mutableChunk0))
                    override fun size(): Long = mutableChunk0.size.toLong()
                    override fun feed(offset: Long, size: Long, sink: com.android.apksig.util.DataSink) =
                        backing().feed(offset, size, sink)
                    override fun getByteBuffer(offset: Long, size: Int): ByteBuffer = backing().getByteBuffer(offset, size)
                    override fun copyTo(offset: Long, size: Int, dest: ByteBuffer) = backing().copyTo(offset, size, dest)
                    override fun slice(offset: Long, size: Long): com.android.apksig.util.DataSource = backing().slice(offset, size)
                },
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signerA.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = shaA,
                allowlist = allowlistBoth,
                sdkInt = 29,
                afterSessionHashHook = {
                    val copyLen = minOf(mutableChunk0.size, bytesB.size)
                    System.arraycopy(bytesB, 0, mutableChunk0, 0, copyLen)
                }
            )
            assertEquals(
                "Session swap between digest and ApkVerifier must fail chunk pinning: $chunk0Toctou",
                TrustRejectionReason.APK_HASH_MISMATCH,
                (chunk0Toctou as TrustDecision.Rejected).reason
            )

            // 4. Mutation inside second chunk (offset > 256 KB) between digest and ApkVerifier -> also rejected!
            val mutableChunk1 = bytesA.copyOf()
            val offsetInChunk1 = ApkInstallGate.SESSION_CHUNK_SIZE_BYTES + 128
            val chunk1Toctou = ApkInstallGate.verifySessionDataSource(
                rawSessionDataSource = object : com.android.apksig.util.DataSource {
                    private fun backing() = DataSources.asDataSource(ByteBuffer.wrap(mutableChunk1))
                    override fun size(): Long = mutableChunk1.size.toLong()
                    override fun feed(offset: Long, size: Long, sink: com.android.apksig.util.DataSink) =
                        backing().feed(offset, size, sink)
                    override fun getByteBuffer(offset: Long, size: Int): ByteBuffer = backing().getByteBuffer(offset, size)
                    override fun copyTo(offset: Long, size: Int, dest: ByteBuffer) = backing().copyTo(offset, size, dest)
                    override fun slice(offset: Long, size: Long): com.android.apksig.util.DataSource = backing().slice(offset, size)
                },
                expectedPackageName = "com.modulamobile.launcher.v2",
                installedVersionCode = 2L,
                installedFingerprints = listOf(signerA.sha256),
                expectedVersionCode = 3L,
                expectedVersionName = "1.0.2",
                expectedApkSha256 = shaA,
                allowlist = allowlistBoth,
                sdkInt = 29,
                afterSessionHashHook = {
                    mutableChunk1[offsetInChunk1] = (mutableChunk1[offsetInChunk1].toInt() xor 0xFF).toByte()
                }
            )
            assertEquals(
                "Chunk-1 session tampering after digest must fail chunk pinning: $chunk1Toctou",
                TrustRejectionReason.APK_HASH_MISMATCH,
                (chunk1Toctou as TrustDecision.Rejected).reason
            )
        } finally {
            apkA.delete()
            apkB.delete()
        }
    }

    @Test
    fun api26And27RejectNonZeroVersionCodeMajorWhileApi28PlusAllows() {
        val signer = generateSigningIdentity("Modula Release Key")
        val majorApk = createSignedTestApk(
            packageName = "com.modulamobile.launcher.v2",
            versionCode = 3,
            versionName = "2.0.3-major",
            signer = signer,
            versionCodeMajor = 1
        )
        try {
            val bytes = majorApk.readBytes()
            val sha = sha256Hex(bytes)
            val majorCode = (1L shl 32) or 3L
            val allowlist = setOf(signer.sha256)

            for (legacySdk in listOf(26, 27)) {
                val fileRejected = ApkInstallGate.verifyArchiveFile(
                    apkFile = majorApk,
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = 2L,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = majorCode,
                    expectedVersionName = "2.0.3-major",
                    expectedApkSha256 = sha,
                    allowlist = allowlist,
                    sdkInt = legacySdk
                )
                assertEquals(
                    "API $legacySdk must reject non-zero versionCodeMajor on full APK",
                    TrustRejectionReason.VERSION_ROLLBACK,
                    (fileRejected as TrustDecision.Rejected).reason
                )

                val sessionRejected = ApkInstallGate.verifySessionDataSource(
                    rawSessionDataSource = DataSources.asDataSource(ByteBuffer.wrap(bytes)),
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = 2L,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = majorCode,
                    expectedVersionName = "2.0.3-major",
                    expectedApkSha256 = sha,
                    allowlist = allowlist,
                    sdkInt = legacySdk
                )
                assertEquals(
                    "API $legacySdk must reject non-zero versionCodeMajor on staged session",
                    TrustRejectionReason.VERSION_ROLLBACK,
                    (sessionRejected as TrustDecision.Rejected).reason
                )
            }

            for (modernSdk in listOf(28, 29)) {
                val fileApproved = ApkInstallGate.verifyArchiveFile(
                    apkFile = majorApk,
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = (1L shl 32) or 2L,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = majorCode,
                    expectedVersionName = "2.0.3-major",
                    expectedApkSha256 = sha,
                    allowlist = allowlist,
                    sdkInt = modernSdk
                )
                assertTrue("API $modernSdk must accept 64-bit versionCode: $fileApproved", fileApproved is TrustDecision.Approved)

                val sessionApproved = ApkInstallGate.verifySessionDataSource(
                    rawSessionDataSource = DataSources.asDataSource(ByteBuffer.wrap(bytes)),
                    expectedPackageName = "com.modulamobile.launcher.v2",
                    installedVersionCode = (1L shl 32) or 2L,
                    installedFingerprints = listOf(signer.sha256),
                    expectedVersionCode = majorCode,
                    expectedVersionName = "2.0.3-major",
                    expectedApkSha256 = sha,
                    allowlist = allowlist,
                    sdkInt = modernSdk
                )
                assertTrue("API $modernSdk must accept 64-bit staged session: $sessionApproved", sessionApproved is TrustDecision.Approved)
            }
        } finally {
            majorApk.delete()
        }
    }

    private fun assertBothPathsReject(
        apkFile: File,
        installedCode: Int,
        expectedCode: Int,
        expectedName: String,
        allowlist: Set<String>,
        signer: SigningIdentity
    ) {
        val bytes = apkFile.readBytes()
        val sha = sha256Hex(bytes)

        val fileDecision = ApkInstallGate.verifyArchiveFile(
            apkFile = apkFile,
            expectedPackageName = "com.modulamobile.launcher.v2",
            installedVersionCode = installedCode.toLong(),
            installedFingerprints = listOf(signer.sha256),
            expectedVersionCode = expectedCode.toLong(),
            expectedVersionName = expectedName,
            expectedApkSha256 = sha,
            allowlist = allowlist
        )
        assertTrue("Expected file rejection for $expectedCode/$expectedName: $fileDecision", fileDecision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (fileDecision as TrustDecision.Rejected).reason)

        val streamDecision = ApkInstallGate.evaluateVerifiedArchivePolicy(
            dataSource = DataSources.asDataSource(ByteBuffer.wrap(bytes)),
            expectedPackageName = "com.modulamobile.launcher.v2",
            installedVersionCode = installedCode.toLong(),
            installedFingerprints = listOf(signer.sha256),
            expectedVersionCode = expectedCode.toLong(),
            expectedVersionName = expectedName,
            expectedApkSha256 = sha,
            actualApkSha256 = sha,
            allowlist = allowlist
        )
        assertTrue("Expected stream rejection for $expectedCode/$expectedName: $streamDecision", streamDecision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (streamDecision as TrustDecision.Rejected).reason)
    }

    private fun createUnsignedTestApk(
        packageName: String,
        versionCode: Int,
        versionName: String,
        versionCodeMajor: Int? = null,
        extraPayloadBytes: Int = 0
    ): File {
        val apkFile = File.createTempFile("modula_unsigned_", ".apk")
        val manifestBytes = buildBinaryAndroidManifest(packageName, versionCode, versionName, versionCodeMajor = versionCodeMajor)
        ZipOutputStream(apkFile.outputStream().buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(manifestBytes)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("assets/modula_test_payload.txt"))
            zos.write("Modula Mobile S1.3 Verification Payload v=$versionCode".toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()

            if (extraPayloadBytes > 0) {
                zos.putNextEntry(ZipEntry("assets/chunk_padding.bin"))
                val chunk = ByteArray(extraPayloadBytes)
                java.util.Random(42L).nextBytes(chunk)
                zos.write(chunk)
                zos.closeEntry()
            }
        }
        return apkFile
    }

    private fun createSignedTestApk(
        packageName: String,
        versionCode: Int,
        versionName: String,
        signer: SigningIdentity,
        versionCodeMajor: Int? = null,
        extraPayloadBytes: Int = 0
    ): File {
        val unsigned = createUnsignedTestApk(packageName, versionCode, versionName, versionCodeMajor, extraPayloadBytes)
        val signed = File.createTempFile("modula_signed_", ".apk")
        try {
            val signerConfig = ApkSigner.SignerConfig.Builder(
                "test-signer",
                signer.keyPair.private,
                listOf(signer.cert)
            ).build()
            ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(unsigned)
                .setOutputApk(signed)
                .setMinSdkVersion(26)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build()
                .sign()

            // Sanity check manifest parsing roundtrip via apksig
            val expectedLongCode = ((versionCodeMajor ?: 0).toLong() shl 32) or (versionCode.toLong() and 0xFFFF_FFFFL)
            RandomAccessFile(signed, "r").use { raf ->
                val ds = DataSources.asDataSource(raf, 0L, signed.length())
                val verifierResult = ApkVerifier.Builder(ds).build().verify()
                assertTrue("Test helper created invalid APK signature: ${verifierResult.errors}", verifierResult.isVerified)
                val manifestBuf = ApkUtils.getAndroidManifest(ds)
                assertEquals(packageName, ApkUtils.getPackageNameFromBinaryAndroidManifest(manifestBuf.slice()))
                assertEquals(expectedLongCode, ApkUtils.getLongVersionCodeFromBinaryAndroidManifest(manifestBuf.slice()))
                assertEquals(versionName, ApkInstallGate.extractVersionNameFromBinaryAndroidManifest(manifestBuf.slice()))
            }
            return signed
        } finally {
            unsigned.delete()
        }
    }

    private fun generateSigningIdentity(commonName: String): SigningIdentity {
        val keyGen = KeyPairGenerator.getInstance("RSA")
        keyGen.initialize(2048)
        val keyPair = keyGen.generateKeyPair()
        val certBytes = buildSelfSignedX509CertificateDer(keyPair, commonName)
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
        return SigningIdentity(
            keyPair = keyPair,
            cert = cert,
            sha256 = sha256Hex(cert.encoded)
        )
    }

    private fun buildSelfSignedX509CertificateDer(keyPair: KeyPair, commonName: String): ByteArray {
        val sigAlgId = derSequence(
            // sha256WithRSAEncryption: 1.2.840.113549.1.1.11 + NULL
            byteArrayOf(
                0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(),
                0x0D, 0x01, 0x01, 0x0B, 0x05, 0x00
            )
        )
        val cnBytes = commonName.toByteArray(StandardCharsets.UTF_8)
        val name = derSequence(
            derSet(
                derSequence(
                    // commonName OID 2.5.4.3 + UTF8String
                    byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03) + derTlv(0x0C, cnBytes)
                )
            )
        )
        val validity = derSequence(
            derTlv(0x17, "250101000000Z".toByteArray(StandardCharsets.US_ASCII)) +
                derTlv(0x17, "450101000000Z".toByteArray(StandardCharsets.US_ASCII))
        )
        val serial = derTlv(0x02, BigInteger.valueOf(System.nanoTime() and 0x7FFF_FFFFL).toByteArray())
        val tbsCertificate = derSequence(
            serial + sigAlgId + name + validity + name + keyPair.public.encoded
        )
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(keyPair.private)
            update(tbsCertificate)
            sign()
        }
        val signatureBitString = derTlv(0x03, byteArrayOf(0x00) + signature)
        return derSequence(tbsCertificate + sigAlgId + signatureBitString)
    }

    private fun derSequence(content: ByteArray): ByteArray = derTlv(0x30, content)
    private fun derSet(content: ByteArray): ByteArray = derTlv(0x31, content)

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val len = content.size
        val lenBytes = when {
            len < 0x80 -> byteArrayOf(len.toByte())
            len <= 0xFF -> byteArrayOf(0x81.toByte(), len.toByte())
            len <= 0xFFFF -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
            else -> byteArrayOf(
                0x83.toByte(),
                (len shr 16).toByte(),
                (len shr 8).toByte(),
                len.toByte()
            )
        }
        return byteArrayOf(tag.toByte()) + lenBytes + content
    }

    private fun buildBinaryAndroidManifest(
        packageName: String,
        versionCode: Int,
        versionName: String,
        minSdkVersion: Int = 26,
        versionCodeMajor: Int? = null
    ): ByteArray {
        val strings = listOf(
            "versionCode",                                // 0 (resId 0x0101021b)
            "versionName",                                // 1 (resId 0x0101021c)
            "minSdkVersion",                              // 2 (resId 0x0101020c)
            "versionCodeMajor",                           // 3 (resId 0x01010576)
            "http://schemas.android.com/apk/res/android", // 4
            "android",                                    // 5
            "manifest",                                   // 6
            "uses-sdk",                                   // 7
            "package",                                    // 8
            packageName,                                  // 9
            versionName                                   // 10
        )

        val stringPoolChunk = buildUtf16StringPoolChunk(strings)
        val resMapChunk = buildResourceMapChunk(
            intArrayOf(0x0101021b, 0x0101021c, 0x0101020c, 0x01010576)
        )

        val manifestAttrs = buildList {
            add(XmlAttr(nsIdx = -1, nameIdx = 8, rawValueIdx = 9, dataType = 0x03, data = 9))
            add(XmlAttr(nsIdx = 4, nameIdx = 0, rawValueIdx = -1, dataType = 0x10, data = versionCode))
            add(XmlAttr(nsIdx = 4, nameIdx = 1, rawValueIdx = 10, dataType = 0x03, data = 10))
            if (versionCodeMajor != null) {
                add(XmlAttr(nsIdx = 4, nameIdx = 3, rawValueIdx = -1, dataType = 0x10, data = versionCodeMajor))
            }
        }

        val body = ByteArrayOutputStream().apply {
            write(stringPoolChunk)
            write(resMapChunk)
            write(startNamespaceChunk(lineNumber = 1, prefixIdx = 5, uriIdx = 4))
            write(
                startElementChunk(
                    lineNumber = 2,
                    nameIdx = 6,
                    attributes = manifestAttrs
                )
            )
            write(
                startElementChunk(
                    lineNumber = 3,
                    nameIdx = 7,
                    attributes = listOf(
                        XmlAttr(nsIdx = 4, nameIdx = 2, rawValueIdx = -1, dataType = 0x10, data = minSdkVersion)
                    )
                )
            )
            write(endElementChunk(lineNumber = 3, nameIdx = 7))
            write(endElementChunk(lineNumber = 4, nameIdx = 6))
            write(endNamespaceChunk(lineNumber = 4, prefixIdx = 5, uriIdx = 4))
        }.toByteArray()

        return leBuffer(8 + body.size).apply {
            putShort(0x0003) // RES_XML_TYPE
            putShort(8)      // headerSize
            putInt(8 + body.size)
            put(body)
        }.array()
    }

    private data class XmlAttr(
        val nsIdx: Int,
        val nameIdx: Int,
        val rawValueIdx: Int,
        val dataType: Int,
        val data: Int
    )

    private fun buildUtf16StringPoolChunk(strings: List<String>): ByteArray {
        val offsets = IntArray(strings.size)
        val poolData = ByteArrayOutputStream()
        for (i in strings.indices) {
            offsets[i] = poolData.size()
            val s = strings[i]
            require(s.length < 0x8000)
            poolData.write(s.length and 0xFF)
            poolData.write((s.length shr 8) and 0xFF)
            val utf16 = s.toByteArray(StandardCharsets.UTF_16LE)
            poolData.write(utf16)
            poolData.write(0)
            poolData.write(0)
        }
        while (poolData.size() % 4 != 0) poolData.write(0)

        val headerSize = 28
        val stringsStart = headerSize + strings.size * 4
        val totalSize = stringsStart + poolData.size()
        return leBuffer(totalSize).apply {
            putShort(0x0001) // RES_STRING_POOL_TYPE
            putShort(headerSize.toShort())
            putInt(totalSize)
            putInt(strings.size)
            putInt(0) // styleCount
            putInt(0) // flags (UTF-16)
            putInt(stringsStart)
            putInt(0) // stylesStart
            offsets.forEach { putInt(it) }
            put(poolData.toByteArray())
        }.array()
    }

    private fun buildResourceMapChunk(resourceIds: IntArray): ByteArray {
        val totalSize = 8 + resourceIds.size * 4
        return leBuffer(totalSize).apply {
            putShort(0x0180) // RES_XML_RESOURCE_MAP_TYPE
            putShort(8)
            putInt(totalSize)
            resourceIds.forEach { putInt(it) }
        }.array()
    }

    private fun startNamespaceChunk(lineNumber: Int, prefixIdx: Int, uriIdx: Int): ByteArray =
        leBuffer(24).apply {
            putShort(0x0100)
            putShort(16)
            putInt(24)
            putInt(lineNumber)
            putInt(-1)
            putInt(prefixIdx)
            putInt(uriIdx)
        }.array()

    private fun endNamespaceChunk(lineNumber: Int, prefixIdx: Int, uriIdx: Int): ByteArray =
        leBuffer(24).apply {
            putShort(0x0101)
            putShort(16)
            putInt(24)
            putInt(lineNumber)
            putInt(-1)
            putInt(prefixIdx)
            putInt(uriIdx)
        }.array()

    private fun startElementChunk(lineNumber: Int, nameIdx: Int, attributes: List<XmlAttr>): ByteArray {
        val totalSize = 36 + attributes.size * 20
        return leBuffer(totalSize).apply {
            putShort(0x0102)
            putShort(16)
            putInt(totalSize)
            putInt(lineNumber)
            putInt(-1)
            putInt(-1) // ns
            putInt(nameIdx)
            putShort(20) // attributeStart
            putShort(20) // attributeSize
            putShort(attributes.size.toShort())
            putShort(0) // idIndex
            putShort(0) // classIndex
            putShort(0) // styleIndex
            for (attr in attributes) {
                putInt(attr.nsIdx)
                putInt(attr.nameIdx)
                putInt(attr.rawValueIdx)
                putShort(8) // Res_value.size
                put(0)      // res0
                put(attr.dataType.toByte())
                putInt(attr.data)
            }
        }.array()
    }

    private fun endElementChunk(lineNumber: Int, nameIdx: Int): ByteArray =
        leBuffer(24).apply {
            putShort(0x0103)
            putShort(16)
            putInt(24)
            putInt(lineNumber)
            putInt(-1)
            putInt(-1)
            putInt(nameIdx)
        }.array()

    private fun leBuffer(capacity: Int): ByteBuffer =
        ByteBuffer.allocate(capacity).order(ByteOrder.LITTLE_ENDIAN)

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
