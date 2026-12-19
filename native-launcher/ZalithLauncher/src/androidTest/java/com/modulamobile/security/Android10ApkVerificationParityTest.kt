package com.modulamobile.security

import android.content.ContextWrapper
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.apksig.ApkSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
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

@RunWith(AndroidJUnit4::class)
class Android10ApkVerificationParityTest {

    private data class SigningIdentity(
        val keyPair: KeyPair,
        val cert: X509Certificate,
        val sha256: String
    )

    @Test
    fun installedApkAndProductionPolicyFailClosedOnAndroid10() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("Expected Android O+ (API >= 26), got ${Build.VERSION.SDK_INT}", Build.VERSION.SDK_INT >= 26)
        assertEquals(
            setOf("c8f601ac54dfe52aa02f0c4d301bc37e8ff90d9e581004c51afd51b0cf2dcfa2"),
            DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
        )

        val sourceApk = File(context.applicationInfo.sourceDir)
        assertTrue("Installed source APK missing: ${sourceApk.absolutePath}", sourceApk.exists())

        // Non-OTA local archive check fails closed on untrusted debug signer or same-version replacement
        val nonOtaDecision = ApkInstallGate.verifyNonOtaArchiveWithoutReleaseHash(
            context = context,
            apkFile = sourceApk
        )
        assertTrue("Non-OTA local archive inspection must fail closed", nonOtaDecision is TrustDecision.Rejected)

        // OTA gate rejects empty/missing release SHA-256 fail-closed
        val missingHashDecision = ApkInstallGate.verifyBeforeInstall(
            context = context,
            apkFile = sourceApk,
            expectedApkSha256 = ""
        )
        assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (missingHashDecision as TrustDecision.Rejected).reason)
    }

    @Test
    fun fullApkAndRealPackageInstallerSessionVerifyIdenticallyOnAndroid10() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installedCode = com.modulamobile.updater.UpdateChecker.getInstalledVersionCode(context)
        val upgradeCode = installedCode + 1L
        val installedCodeMinor = (installedCode and 0xFFFF_FFFFL).toInt()
        val installedCodeMajor = (installedCode ushr 32).toInt().takeIf { it != 0 }
        val upgradeCodeMinor = (upgradeCode and 0xFFFF_FFFFL).toInt()
        val upgradeCodeMajor = (upgradeCode ushr 32).toInt().takeIf { it != 0 }
        val upgradeName = "9.9.9-s13-parity"
        val signer = generateSigningIdentity("Modula Android10 Test Key")
        val allowlist = setOf(signer.sha256)

        val validUpgradeApk = createSignedTestApk(context.packageName, upgradeCodeMinor, upgradeName, signer, versionCodeMajor = upgradeCodeMajor)
        val wrongPkgApk = createSignedTestApk("com.attacker.modula", upgradeCodeMinor, upgradeName, signer, versionCodeMajor = upgradeCodeMajor)
        val rollbackApk = createSignedTestApk(context.packageName, installedCodeMinor, upgradeName, signer, versionCodeMajor = installedCodeMajor)

        try {
            val validBytes = validUpgradeApk.readBytes()
            val validSha = sha256Hex(validBytes)

            // 1. Valid upgrade accepted on full-APK file route
            val fileApproved = ApkInstallGate.verifyBeforeInstall(
                context = context,
                apkFile = validUpgradeApk,
                expectedApkSha256 = validSha,
                expectedVersionCode = upgradeCode,
                expectedVersionName = upgradeName,
                allowlist = allowlist
            )
            assertTrue("Full APK valid upgrade rejected on Android 10: $fileApproved", fileApproved is TrustDecision.Approved)

            // 2. Same APK accepted on real PackageInstaller.Session streaming route (no commit; abandoned cleanly)
            val streamApproved = verifyInRealPackageInstallerSession(validBytes) { session, stagedSha, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = context,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = validSha,
                    actualStagedSha256 = stagedSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
            }
            assertTrue("Staged session valid upgrade rejected on Android 10: $streamApproved", streamApproved is TrustDecision.Approved)

            // 3. Untrusted signer rejected against default immutable production allowlist on BOTH routes
            val untrustedFile = ApkInstallGate.verifyBeforeInstall(
                context = context,
                apkFile = validUpgradeApk,
                expectedApkSha256 = validSha,
                expectedVersionCode = upgradeCode,
                expectedVersionName = upgradeName
            )
            assertEquals(TrustRejectionReason.UNKNOWN_SIGNER, (untrustedFile as TrustDecision.Rejected).reason)

            val untrustedSession = verifyInRealPackageInstallerSession(validBytes) { session, stagedSha, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = context,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = validSha,
                    actualStagedSha256 = stagedSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName
                )
            }
            assertEquals(TrustRejectionReason.UNKNOWN_SIGNER, (untrustedSession as TrustDecision.Rejected).reason)

            // 4. Tampered bytes rejected by apksig on BOTH routes even if expected hash matches tampered bytes
            val tamperedBytes = validBytes.copyOf().also { it[45] = (it[45].toInt() xor 0xFF).toByte() }
            val tamperedSha = sha256Hex(tamperedBytes)
            val tamperedFile = File(context.cacheDir, "tampered_s13_test.apk").apply { writeBytes(tamperedBytes) }
            try {
                val tamperedFileDecision = ApkInstallGate.verifyBeforeInstall(
                    context = context,
                    apkFile = tamperedFile,
                    expectedApkSha256 = tamperedSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
                assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (tamperedFileDecision as TrustDecision.Rejected).reason)
            } finally {
                tamperedFile.delete()
            }

            val tamperedSessionDecision = verifyInRealPackageInstallerSession(tamperedBytes) { session, stagedSha, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = context,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = tamperedSha,
                    actualStagedSha256 = stagedSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
            }
            assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (tamperedSessionDecision as TrustDecision.Rejected).reason)

            // 5. Wrong package rejected on BOTH routes
            val wrongPkgBytes = wrongPkgApk.readBytes()
            val wrongPkgSha = sha256Hex(wrongPkgBytes)
            val wrongPkgFileDecision = ApkInstallGate.verifyBeforeInstall(
                context = context,
                apkFile = wrongPkgApk,
                expectedApkSha256 = wrongPkgSha,
                expectedVersionCode = upgradeCode,
                expectedVersionName = upgradeName,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.PACKAGE_MISMATCH, (wrongPkgFileDecision as TrustDecision.Rejected).reason)

            val wrongPkgSessionDecision = verifyInRealPackageInstallerSession(wrongPkgBytes) { session, stagedSha, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = context,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = wrongPkgSha,
                    actualStagedSha256 = stagedSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
            }
            assertEquals(TrustRejectionReason.PACKAGE_MISMATCH, (wrongPkgSessionDecision as TrustDecision.Rejected).reason)

            // 6. Rollback & wrong versionName rejected on BOTH routes
            val rollbackBytes = rollbackApk.readBytes()
            val rollbackSha = sha256Hex(rollbackBytes)
            val rollbackFileDecision = ApkInstallGate.verifyBeforeInstall(
                context = context,
                apkFile = rollbackApk,
                expectedApkSha256 = rollbackSha,
                expectedVersionCode = installedCode,
                expectedVersionName = upgradeName,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (rollbackFileDecision as TrustDecision.Rejected).reason)

            val rollbackSessionDecision = verifyInRealPackageInstallerSession(rollbackBytes) { session, stagedSha, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = context,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = rollbackSha,
                    actualStagedSha256 = stagedSha,
                    expectedVersionCode = installedCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
            }
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (rollbackSessionDecision as TrustDecision.Rejected).reason)

            val wrongNameSessionDecision = verifyInRealPackageInstallerSession(validBytes) { session, stagedSha, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = context,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = validSha,
                    actualStagedSha256 = stagedSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = "0.0.0-mismatch",
                    allowlist = allowlist
                )
            }
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (wrongNameSessionDecision as TrustDecision.Rejected).reason)

            // 7. Blank / malformed release SHA-256 rejected on BOTH routes
            for (badHash in listOf("", "   ", "bad-hash")) {
                val badHashFile = ApkInstallGate.verifyBeforeInstall(
                    context = context,
                    apkFile = validUpgradeApk,
                    expectedApkSha256 = badHash,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
                assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (badHashFile as TrustDecision.Rejected).reason)

                val badHashSession = verifyInRealPackageInstallerSession(validBytes) { session, stagedSha, stagedSize ->
                    ApkInstallGate.verifyStagedSessionBeforeCommit(
                        context = context,
                        session = session,
                        apkSizeBytes = stagedSize,
                        expectedTargetSha256 = badHash,
                        actualStagedSha256 = stagedSha,
                        expectedVersionCode = upgradeCode,
                        expectedVersionName = upgradeName,
                        allowlist = allowlist
                    )
                }
                assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (badHashSession as TrustDecision.Rejected).reason)
            }

            // 8. PackageManager lookup failure for installed version fails closed on BOTH routes
            val unresolvablePkgContext = object : ContextWrapper(context) {
                override fun getPackageName(): String = "com.nonexistent.modula.s13.missing"
            }
            val pmFailFile = ApkInstallGate.verifyBeforeInstall(
                context = unresolvablePkgContext,
                apkFile = validUpgradeApk,
                expectedApkSha256 = validSha,
                expectedVersionCode = upgradeCode,
                expectedVersionName = upgradeName,
                allowlist = allowlist
            )
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (pmFailFile as TrustDecision.Rejected).reason)

            val pmFailSession = verifyInRealPackageInstallerSession(validBytes) { session, stagedSha, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = unresolvablePkgContext,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = validSha,
                    actualStagedSha256 = stagedSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
            }
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (pmFailSession as TrustDecision.Rejected).reason)

            // 9. Non-zero android:versionCodeMajor preserved across both Android 10 routes
            val majorApk = createSignedTestApk(
                context.packageName,
                upgradeCodeMinor,
                upgradeName,
                signer,
                versionCodeMajor = 1
            )
            try {
                val majorBytes = majorApk.readBytes()
                val majorSha = sha256Hex(majorBytes)
                val majorLongCode = (1L shl 32) or (upgradeCodeMinor.toLong() and 0xFFFF_FFFFL)

                val truncatedFile = ApkInstallGate.verifyBeforeInstall(
                    context = context,
                    apkFile = majorApk,
                    expectedApkSha256 = majorSha,
                    expectedVersionCode = upgradeCodeMinor.toLong(),
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
                assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (truncatedFile as TrustDecision.Rejected).reason)

                val truncatedSession = verifyInRealPackageInstallerSession(majorBytes) { session, stagedSha, stagedSize ->
                    ApkInstallGate.verifyStagedSessionBeforeCommit(
                        context = context,
                        session = session,
                        apkSizeBytes = stagedSize,
                        expectedTargetSha256 = majorSha,
                        actualStagedSha256 = stagedSha,
                        expectedVersionCode = upgradeCodeMinor.toLong(),
                        expectedVersionName = upgradeName,
                        allowlist = allowlist
                    )
                }
                assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (truncatedSession as TrustDecision.Rejected).reason)

                val majorFileApproved = ApkInstallGate.verifyBeforeInstall(
                    context = context,
                    apkFile = majorApk,
                    expectedApkSha256 = majorSha,
                    expectedVersionCode = majorLongCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
                assertTrue("Expected full 64-bit approval on Android 10: $majorFileApproved", majorFileApproved is TrustDecision.Approved)

                val majorSessionApproved = verifyInRealPackageInstallerSession(majorBytes) { session, stagedSha, stagedSize ->
                    ApkInstallGate.verifyStagedSessionBeforeCommit(
                        context = context,
                        session = session,
                        apkSizeBytes = stagedSize,
                        expectedTargetSha256 = majorSha,
                        actualStagedSha256 = stagedSha,
                        expectedVersionCode = majorLongCode,
                        expectedVersionName = upgradeName,
                        allowlist = allowlist
                    )
                }
                assertTrue("Expected full 64-bit session approval on Android 10: $majorSessionApproved", majorSessionApproved is TrustDecision.Approved)
            } finally {
                majorApk.delete()
            }

            // 10. TOCTOU protection on Android 10 (both file snapshot & staged session chunk pinning) + API 26-27 guard
            val toctouFile = File(context.cacheDir, "toctou_a10_test.apk").apply { writeBytes(tamperedBytes) }
            try {
                val toctouRejected = ApkInstallGate.verifyArchiveFile(
                    apkFile = toctouFile,
                    expectedPackageName = context.packageName,
                    installedVersionCode = installedCode,
                    installedFingerprints = emptyList(),
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    expectedApkSha256 = tamperedSha,
                    allowlist = allowlist,
                    snapshotWorkDir = context.cacheDir,
                    afterSnapshotHashHook = { toctouFile.writeBytes(validBytes) }
                )
                assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (toctouRejected as TrustDecision.Rejected).reason)
            } finally {
                toctouFile.delete()
            }

            // Gate-owned staged session digest (caller does NOT supply actualStagedSha256) succeeds in real PackageInstaller.Session
            val gateDigestSessionApproved = verifyInRealPackageInstallerSession(validBytes) { session, _, stagedSize ->
                ApkInstallGate.verifyStagedSessionBeforeCommit(
                    context = context,
                    session = session,
                    apkSizeBytes = stagedSize,
                    expectedTargetSha256 = validSha,
                    expectedVersionCode = upgradeCode,
                    expectedVersionName = upgradeName,
                    allowlist = allowlist
                )
            }
            assertTrue("Gate-owned staged session verification failed on Android 10: $gateDigestSessionApproved", gateDigestSessionApproved is TrustDecision.Approved)

            // Mutating session buffer between digest and ApkVerifier on Android 10 ART fails chunk pinning immediately
            val mutableSessionBytes = tamperedBytes.copyOf()
            val stagedToctouRejected = ApkInstallGate.verifySessionDataSource(
                rawSessionDataSource = object : com.android.apksig.util.DataSource {
                    private fun ds() = com.android.apksig.util.DataSources.asDataSource(ByteBuffer.wrap(mutableSessionBytes))
                    override fun size(): Long = mutableSessionBytes.size.toLong()
                    override fun feed(offset: Long, size: Long, sink: com.android.apksig.util.DataSink) = ds().feed(offset, size, sink)
                    override fun getByteBuffer(offset: Long, size: Int): ByteBuffer = ds().getByteBuffer(offset, size)
                    override fun copyTo(offset: Long, size: Int, dest: ByteBuffer) = ds().copyTo(offset, size, dest)
                    override fun slice(offset: Long, size: Long): com.android.apksig.util.DataSource = ds().slice(offset, size)
                },
                expectedPackageName = context.packageName,
                installedVersionCode = installedCode,
                installedFingerprints = emptyList(),
                expectedVersionCode = upgradeCode,
                expectedVersionName = upgradeName,
                expectedApkSha256 = tamperedSha,
                allowlist = allowlist,
                afterSessionHashHook = {
                    val len = minOf(mutableSessionBytes.size, validBytes.size)
                    System.arraycopy(validBytes, 0, mutableSessionBytes, 0, len)
                }
            )
            assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (stagedToctouRejected as TrustDecision.Rejected).reason)

            // Non-zero versionCodeMajor rejected on API 26-27 policy simulation on Android 10 ART
            val api26Rejected = ApkInstallGate.verifySessionDataSource(
                rawSessionDataSource = com.android.apksig.util.DataSources.asDataSource(ByteBuffer.wrap(validBytes)),
                expectedPackageName = context.packageName,
                installedVersionCode = installedCode,
                installedFingerprints = emptyList(),
                expectedVersionCode = (1L shl 32) or 5L,
                expectedVersionName = upgradeName,
                expectedApkSha256 = validSha,
                allowlist = allowlist,
                sdkInt = 26
            )
            assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (api26Rejected as TrustDecision.Rejected).reason)
        } finally {
            validUpgradeApk.delete()
            wrongPkgApk.delete()
            rollbackApk.delete()
        }
    }

    private fun verifyInRealPackageInstallerSession(
        apkBytes: ByteArray,
        verifier: (session: PackageInstaller.Session, stagedSha: String, stagedSize: Long) -> TrustDecision
    ): TrustDecision {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val sessionId = installer.createSession(params)
        var session: PackageInstaller.Session? = null
        return try {
            session = installer.openSession(sessionId)
            session.openWrite("base.apk", 0, apkBytes.size.toLong()).use { out ->
                out.write(apkBytes)
                session.fsync(out)
            }
            var stagedBytes = 0L
            val md = MessageDigest.getInstance("SHA-256")
            session.openRead("base.apk").use { stagedIn ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = stagedIn.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                    stagedBytes += n
                }
            }
            val stagedSha = md.digest().joinToString("") { "%02x".format(it) }
            verifier(session, stagedSha, stagedBytes)
        } finally {
            try { session?.abandon() } catch (_: Exception) {}
            try { session?.close() } catch (_: Exception) {}
        }
    }

    private fun createSignedTestApk(
        packageName: String,
        versionCode: Int,
        versionName: String,
        signer: SigningIdentity,
        versionCodeMajor: Int? = null
    ): File {
        val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val unsigned = File.createTempFile("modula_a10_unsigned_", ".apk", cacheDir)
        val signed = File.createTempFile("modula_a10_signed_", ".apk", cacheDir)
        try {
            val manifestBytes = buildBinaryAndroidManifest(packageName, versionCode, versionName, versionCodeMajor = versionCodeMajor)
            ZipOutputStream(unsigned.outputStream().buffered()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(manifestBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/modula_test_payload.txt"))
                zos.write("Modula Android 10 S1.3 Verification Payload v=$versionCode".toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
            }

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
            byteArrayOf(
                0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(),
                0x0D, 0x01, 0x01, 0x0B, 0x05, 0x00
            )
        )
        val cnBytes = commonName.toByteArray(StandardCharsets.UTF_8)
        val name = derSequence(
            derSet(
                derSequence(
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
            "versionCode",
            "versionName",
            "minSdkVersion",
            "versionCodeMajor",
            "http://schemas.android.com/apk/res/android",
            "android",
            "manifest",
            "uses-sdk",
            "package",
            packageName,
            versionName
        )

        val stringPoolChunk = buildUtf16StringPoolChunk(strings)
        val resMapChunk = buildResourceMapChunk(intArrayOf(0x0101021b, 0x0101021c, 0x0101020c, 0x01010576))
        val manifestAttrs = buildList {
            add(XmlAttr(-1, 8, 9, 0x03, 9))
            add(XmlAttr(4, 0, -1, 0x10, versionCode))
            add(XmlAttr(4, 1, 10, 0x03, 10))
            if (versionCodeMajor != null) {
                add(XmlAttr(4, 3, -1, 0x10, versionCodeMajor))
            }
        }

        val body = ByteArrayOutputStream().apply {
            write(stringPoolChunk)
            write(resMapChunk)
            write(startNamespaceChunk(1, 5, 4))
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
                    attributes = listOf(XmlAttr(4, 2, -1, 0x10, minSdkVersion))
                )
            )
            write(endElementChunk(3, 7))
            write(endElementChunk(4, 6))
            write(endNamespaceChunk(4, 5, 4))
        }.toByteArray()

        return leBuffer(8 + body.size).apply {
            putShort(0x0003)
            putShort(8)
            putInt(8 + body.size)
            put(body)
        }.array()
    }

    private data class XmlAttr(val nsIdx: Int, val nameIdx: Int, val rawValueIdx: Int, val dataType: Int, val data: Int)

    private fun buildUtf16StringPoolChunk(strings: List<String>): ByteArray {
        val offsets = IntArray(strings.size)
        val poolData = ByteArrayOutputStream()
        for (i in strings.indices) {
            offsets[i] = poolData.size()
            val s = strings[i]
            poolData.write(s.length and 0xFF)
            poolData.write((s.length shr 8) and 0xFF)
            poolData.write(s.toByteArray(StandardCharsets.UTF_16LE))
            poolData.write(0)
            poolData.write(0)
        }
        while (poolData.size() % 4 != 0) poolData.write(0)

        val headerSize = 28
        val stringsStart = headerSize + strings.size * 4
        val totalSize = stringsStart + poolData.size()
        return leBuffer(totalSize).apply {
            putShort(0x0001)
            putShort(headerSize.toShort())
            putInt(totalSize)
            putInt(strings.size)
            putInt(0)
            putInt(0)
            putInt(stringsStart)
            putInt(0)
            offsets.forEach { putInt(it) }
            put(poolData.toByteArray())
        }.array()
    }

    private fun buildResourceMapChunk(resourceIds: IntArray): ByteArray {
        val totalSize = 8 + resourceIds.size * 4
        return leBuffer(totalSize).apply {
            putShort(0x0180)
            putShort(8)
            putInt(totalSize)
            resourceIds.forEach { putInt(it) }
        }.array()
    }

    private fun startNamespaceChunk(lineNumber: Int, prefixIdx: Int, uriIdx: Int): ByteArray =
        leBuffer(24).apply {
            putShort(0x0100); putShort(16); putInt(24); putInt(lineNumber); putInt(-1); putInt(prefixIdx); putInt(uriIdx)
        }.array()

    private fun endNamespaceChunk(lineNumber: Int, prefixIdx: Int, uriIdx: Int): ByteArray =
        leBuffer(24).apply {
            putShort(0x0101); putShort(16); putInt(24); putInt(lineNumber); putInt(-1); putInt(prefixIdx); putInt(uriIdx)
        }.array()

    private fun startElementChunk(lineNumber: Int, nameIdx: Int, attributes: List<XmlAttr>): ByteArray {
        val totalSize = 36 + attributes.size * 20
        return leBuffer(totalSize).apply {
            putShort(0x0102); putShort(16); putInt(totalSize); putInt(lineNumber); putInt(-1); putInt(-1); putInt(nameIdx)
            putShort(20); putShort(20); putShort(attributes.size.toShort()); putShort(0); putShort(0); putShort(0)
            for (attr in attributes) {
                putInt(attr.nsIdx); putInt(attr.nameIdx); putInt(attr.rawValueIdx)
                putShort(8); put(0); put(attr.dataType.toByte()); putInt(attr.data)
            }
        }.array()
    }

    private fun endElementChunk(lineNumber: Int, nameIdx: Int): ByteArray =
        leBuffer(24).apply {
            putShort(0x0103); putShort(16); putInt(24); putInt(lineNumber); putInt(-1); putInt(-1); putInt(nameIdx)
        }.array()

    private fun leBuffer(capacity: Int): ByteBuffer = ByteBuffer.allocate(capacity).order(ByteOrder.LITTLE_ENDIAN)

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
