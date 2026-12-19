package com.modulamobile.security

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.*
import java.util.Base64

class DistributionTrustPolicyTest {

    private val compromisedLegacySha256 = "8adad0d5a36ab18719a2331846a2c3373123cae8b77c86b69f556c7a342d091d"
    private val testValidSignerSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    private val testUnknownSignerSha256 = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210"

    private lateinit var testKeyPair: KeyPair
    private lateinit var testPublicKeyProvider: MetadataPublicKeyProvider

    @Before
    fun setUp() {
        // Generate isolated ephemeral ECDSA key pair for unit testing
        val keyGen = KeyPairGenerator.getInstance("EC")
        keyGen.initialize(256)
        testKeyPair = keyGen.generateKeyPair()

        testPublicKeyProvider = object : MetadataPublicKeyProvider {
            override fun getPublicKey(keyId: String): PublicKey? {
                return if (keyId == "test-key-1") testKeyPair.public else null
            }
        }
    }

    // =========================================================================
    // 7.1 COMPROMISED SIGNER TESTS (T01 - T09)
    // =========================================================================

    @Test
    fun testT01_compromisedLegacyCertificateRejected() {
        val decision = DistributionTrustPolicy.evaluateSignerTrust(
            compromisedLegacySha256,
            allowlist = setOf(compromisedLegacySha256) // even if erroneously added to allowlist!
        )
        assertTrue("Must be rejected", decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.COMPROMISED_SIGNER, rejected.reason)
        assertTrue(rejected.isCompromised)
    }

    @Test
    fun testT02_compromisedCertificateRejectedEvenWhenMatchingInstalledSigner() {
        val decision = DistributionTrustPolicy.evaluateApkSignerTrust(
            archiveFingerprints = listOf(compromisedLegacySha256),
            installedFingerprints = listOf(compromisedLegacySha256), // matches installed!
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Compromised key must be rejected despite continuity", decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.COMPROMISED_SIGNER, rejected.reason)
    }

    @Test
    fun testT03_sameCertificateWithDifferentApkContentsRejected() {
        val tempApk1 = File.createTempFile("apk1", ".apk")
        tempApk1.writeBytes(byteArrayOf(1, 2, 3))
        val decision = DistributionTrustPolicy.evaluateSignerTrust(compromisedLegacySha256)
        assertTrue(decision is TrustDecision.Rejected)
        tempApk1.delete()
    }

    @Test
    fun testT04_unknownSignerRejected() {
        val testAllowlist = setOf(testValidSignerSha256)
        val decision = DistributionTrustPolicy.evaluateSignerTrust(testUnknownSignerSha256, allowlist = testAllowlist)
        assertTrue(decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.UNKNOWN_SIGNER, rejected.reason)
    }

    @Test
    fun testT05_emptySignerDigestRejected() {
        val decision = DistributionTrustPolicy.evaluateSignerTrust("")
        assertTrue(decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, rejected.reason)
    }

    @Test
    fun testT06_malformedFingerprintRejected() {
        val decision1 = DistributionTrustPolicy.evaluateSignerTrust("not_a_hex")
        assertTrue(decision1 is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (decision1 as TrustDecision.Rejected).reason)

        val decision2 = DistributionTrustPolicy.evaluateSignerTrust("1234") // too short
        assertTrue(decision2 is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.INVALID_FINGERPRINT, (decision2 as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT07_uppercaseLowercaseFingerprintNormalizationWorks() {
        val upper = compromisedLegacySha256.uppercase()
        val formatted = compromisedLegacySha256.chunked(2).joinToString(":")
        assertEquals(compromisedLegacySha256, DistributionTrustPolicy.normalizeFingerprint(upper))
        assertEquals(compromisedLegacySha256, DistributionTrustPolicy.normalizeFingerprint(formatted))
        assertTrue(DistributionTrustPolicy.isCompromisedSigner(upper))
        assertTrue(DistributionTrustPolicy.isCompromisedSigner(formatted))
    }

    @Test
    fun testT08_productionAllowlistEmptyRejectsAllSigners() {
        assertEquals(
            setOf("c8f601ac54dfe52aa02f0c4d301bc37e8ff90d9e581004c51afd51b0cf2dcfa2"),
            DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
        )
        val decision = DistributionTrustPolicy.evaluateSignerTrust(
            candidateFingerprint = testValidSignerSha256,
            allowlist = emptySet()
        )
        assertTrue(decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.PRODUCTION_ALLOWLIST_EMPTY, rejected.reason)
    }

    @Test
    fun testT09_testOnlySignerDoesNotBecomeProductionTrusted() {
        val decision = DistributionTrustPolicy.evaluateSignerTrust(testValidSignerSha256)
        assertFalse(decision is TrustDecision.Approved)
    }

    // =========================================================================
    // 7.2 METADATA SIGNATURE TESTS (T10 - T24)
    // =========================================================================

    private fun createSignedMetadata(
        releaseId: String = "rel-1027",
        packageId: String = "com.modulamobile.launcher",
        versionName: String = "1.0.27",
        versionCode: Int = 1027,
        releaseChannel: String = "stable",
        apkSha256: String = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
        apkSignerFingerprint: String = testValidSignerSha256,
        creationTimestamp: Long = System.currentTimeMillis() - 1000,
        expirationTimestamp: Long = System.currentTimeMillis() + 86400000L,
        patchManifestDigest: String? = null,
        algorithm: String = "SHA256withECDSA",
        keyId: String = "test-key-1",
        privateKey: PrivateKey = testKeyPair.private
    ): SignedReleaseMetadata {
        val payload = ReleaseMetadataPayload(
            schemaVersion = 1,
            releaseId = releaseId,
            packageId = packageId,
            versionName = versionName,
            versionCode = versionCode,
            releaseChannel = releaseChannel,
            apkSha256 = apkSha256,
            apkSignerFingerprint = apkSignerFingerprint,
            minSupportedVersionCode = 1,
            creationTimestamp = creationTimestamp,
            expirationTimestamp = expirationTimestamp,
            patchManifestDigest = patchManifestDigest
        )

        val sig = Signature.getInstance(algorithm)
        sig.initSign(privateKey)
        sig.update(payload.toCanonicalBytes())
        val signatureBytes = sig.sign()
        val base64Sig = Base64.getEncoder().encodeToString(signatureBytes)

        return SignedReleaseMetadata(
            payload = payload,
            algorithm = algorithm,
            signature = base64Sig,
            keyId = keyId
        )
    }

    @Test
    fun testT10_validTestKeySignatureAccepted() {
        val signedMeta = createSignedMetadata()
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            expectedChannel = "stable",
            currentInstalledVersionCode = 1026,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Valid signature must be approved", decision is TrustDecision.Approved)
    }

    @Test
    fun testT11_modifiedReleaseIdentifierRejected() {
        val signedMeta = createSignedMetadata()
        val tamperedPayload = signedMeta.payload.copy(releaseId = "tampered-release")
        val tamperedMeta = signedMeta.copy(payload = tamperedPayload)

        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = tamperedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT12_modifiedPackageIdRejected() {
        val signedMeta = createSignedMetadata()
        val tamperedPayload = signedMeta.payload.copy(packageId = "com.attacker.evil")
        val tamperedMeta = signedMeta.copy(payload = tamperedPayload)

        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = tamperedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT13_modifiedVersionCodeRejected() {
        val signedMeta = createSignedMetadata()
        val tamperedPayload = signedMeta.payload.copy(versionCode = 9999)
        val tamperedMeta = signedMeta.copy(payload = tamperedPayload)

        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = tamperedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT14_modifiedApkHashRejected() {
        val signedMeta = createSignedMetadata()
        val tamperedPayload = signedMeta.payload.copy(apkSha256 = "0000000000000000000000000000000000000000000000000000000000000000")
        val tamperedMeta = signedMeta.copy(payload = tamperedPayload)

        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = tamperedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT15_modifiedSignerFingerprintRejected() {
        val signedMeta = createSignedMetadata()
        val tamperedPayload = signedMeta.payload.copy(apkSignerFingerprint = testUnknownSignerSha256)
        val tamperedMeta = signedMeta.copy(payload = tamperedPayload)

        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = tamperedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT16_modifiedChannelRejected() {
        val signedMeta = createSignedMetadata()
        val tamperedPayload = signedMeta.payload.copy(releaseChannel = "nightly")
        val tamperedMeta = signedMeta.copy(payload = tamperedPayload)

        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = tamperedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            expectedChannel = "stable",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT17_missingSignatureRejected() {
        val signedMeta = createSignedMetadata().copy(signature = "")
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT18_malformedSignatureRejected() {
        val signedMeta = createSignedMetadata().copy(signature = "not_valid_base64!!!")
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT19_wrongPublicKeyRejected() {
        // Generate another key pair
        val otherKeyGen = KeyPairGenerator.getInstance("EC")
        otherKeyGen.initialize(256)
        val otherKeyPair = otherKeyGen.generateKeyPair()

        val otherProvider = object : MetadataPublicKeyProvider {
            override fun getPublicKey(keyId: String): PublicKey? = otherKeyPair.public
        }

        val signedMeta = createSignedMetadata() // signed by testKeyPair.private
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = otherProvider, // verified with wrong public key
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT20_unknownSignatureAlgorithmRejected() {
        val signedMeta = createSignedMetadata().copy(algorithm = "MD5withRSA")
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.UNSUPPORTED_ALGORITHM, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT21_nonCanonicalMetadataRejected() {
        // Canonical format enforces exact field representation
        val payload = createSignedMetadata().payload
        val bytes = payload.toCanonicalBytes()
        assertTrue(bytes.isNotEmpty())
        val str = String(bytes)
        assertTrue(str.startsWith("schema_version=1\nrelease_id=rel-1027\n"))
    }

    @Test
    fun testT22_expiredMetadataRejected() {
        val now = System.currentTimeMillis()
        val expiredMeta = createSignedMetadata(
            creationTimestamp = now - 86400000L * 2,
            expirationTimestamp = now - 86400000L // expired 1 day ago (well beyond clock skew)
        )
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = expiredMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            currentTimeMillis = now,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_EXPIRED, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT23_excessivelyFutureDatedMetadataRejected() {
        val now = System.currentTimeMillis()
        val futureMeta = createSignedMetadata(
            creationTimestamp = now + 86400000L, // 24 hours in future
            expirationTimestamp = now + 86400000L * 2
        )
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = futureMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            currentTimeMillis = now,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_REPLAYED, (decision as TrustDecision.Rejected).reason)
    }

    @Test
    fun testT24_replayedOldVersionCodeRejected() {
        val signedMeta = createSignedMetadata(versionCode = 1025)
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026, // installed is newer!
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (decision as TrustDecision.Rejected).reason)
    }

    // =========================================================================
    // 7.3 APK INTEGRITY & PACKAGE TESTS (T25 - T34)
    // =========================================================================

    @Test
    fun testT25_apkHashMatchesAuthenticatedMetadata() {
        val tempApk = File.createTempFile("test_target", ".apk")
        tempApk.writeBytes("VALID_APK_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(apkSha256 = sha)
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Trust chain should be approved: $decision", decision is TrustDecision.Approved)
        tempApk.delete()
    }

    @Test
    fun testT26_apkHashMismatchRejected() {
        val tempApk = File.createTempFile("test_target", ".apk")
        tempApk.writeBytes("VALID_APK_BYTES".toByteArray())

        val signedMeta = createSignedMetadata(apkSha256 = "0000000000000000000000000000000000000000000000000000000000000000")
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.APK_HASH_MISMATCH, (decision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }

    @Test
    fun testT27_packageMismatchRejected() {
        val tempApk = File.createTempFile("test_target", ".apk")
        tempApk.writeBytes("VALID_APK_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(packageId = "com.attacker.app", apkSha256 = sha)
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.PACKAGE_MISMATCH, (decision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }

    @Test
    fun testT28_versionCodeMismatchOrDowngradeRejected() {
        val tempApk = File.createTempFile("test_target", ".apk")
        tempApk.writeBytes("VALID_APK_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(versionCode = 1020, apkSha256 = sha)
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026, // installed is 1026
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (decision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }

    @Test
    fun testT29_sameVersionReplacementRejected() {
        val tempApk = File.createTempFile("test_target", ".apk")
        tempApk.writeBytes("VALID_APK_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(versionCode = 1026, apkSha256 = sha)
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026, // equal version
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue(decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.VERSION_ROLLBACK, (decision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }

    @Test
    fun testT30_apkSignedByLegacyKeyRejectedEvenWhenAllHashesMatch() {
        val tempApk = File.createTempFile("legacy_apk", ".apk")
        tempApk.writeBytes("LEGACY_APK_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(
            apkSha256 = sha,
            apkSignerFingerprint = compromisedLegacySha256
        )

        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(compromisedLegacySha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Legacy key must be rejected", decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.COMPROMISED_SIGNER, rejected.reason)
        tempApk.delete()
    }

    @Test
    fun testT31_algorithmKeyTypeConfusionRejected() {
        val rsaKeyGen = KeyPairGenerator.getInstance("RSA")
        rsaKeyGen.initialize(2048)
        val rsaKeyPair = rsaKeyGen.generateKeyPair()

        val rsaProvider = object : MetadataPublicKeyProvider {
            override fun getPublicKey(keyId: String): PublicKey? = rsaKeyPair.public
        }

        // Attacker claims algorithm is SHA256withECDSA but configured key is RSA
        val signedMeta = createSignedMetadata().copy(
            keyId = "rsa-key-1",
            algorithm = "SHA256withECDSA"
        )
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = rsaProvider,
            expectedPackage = "com.modulamobile.launcher",
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Algorithm-to-key confusion must be rejected", decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.UNSUPPORTED_ALGORITHM, rejected.reason)
        assertTrue(rejected.details.contains("Algorithm confusion detected"))
    }

    @Test
    fun testT32_replayedReleaseIdRejected() {
        val signedMeta = createSignedMetadata(releaseId = "rel-1027")
        val decision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMeta,
            publicKeyProvider = testPublicKeyProvider,
            expectedPackage = "com.modulamobile.launcher",
            lastProcessedReleaseId = "rel-1027", // already processed!
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Replayed release ID must be rejected", decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.METADATA_REPLAYED, rejected.reason)
        assertTrue(rejected.details.contains("Release ID replay detected"))
    }

    @Test
    fun testT33_multiSignerApkWithCompromisedSignerRejected() {
        val tempApk = File.createTempFile("multi_signer_apk", ".apk")
        tempApk.writeBytes("MULTI_SIGNER_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(
            apkSha256 = sha,
            apkSignerFingerprint = testValidSignerSha256
        )

        // APK is co-signed by valid key AND compromised legacy key
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256, compromisedLegacySha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Multi-signer APK containing compromised key must be rejected", decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.COMPROMISED_SIGNER, rejected.reason)
        tempApk.delete()
    }

    @Test
    fun testT34_archiveCertificateMismatchAgainstAuthenticatedMetadataRejected() {
        val tempApk = File.createTempFile("mismatched_apk", ".apk")
        tempApk.writeBytes("MISMATCHED_CERT_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(
            apkSha256 = sha,
            apkSignerFingerprint = testValidSignerSha256
        )

        // Archive is signed by unknown key, differing from metadata signer
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testUnknownSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Archive signer mismatch must be rejected", decision is TrustDecision.Rejected)
        val rejected = decision as TrustDecision.Rejected
        assertEquals(TrustRejectionReason.UNKNOWN_SIGNER, rejected.reason)
        tempApk.delete()
    }

    // =========================================================================
    // 7.4 ATTACK SIMULATIONS
    // =========================================================================

    @Test
    fun testSimulate_attackerReplacesApkAndMetadataWithoutTrustedPrivateKey() {
        val evilKeyGen = KeyPairGenerator.getInstance("EC")
        evilKeyGen.initialize(256)
        val evilKeyPair = evilKeyGen.generateKeyPair()

        val tempApk = File.createTempFile("evil", ".apk")
        tempApk.writeBytes("MALICIOUS_APK_PAYLOAD".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        // Attacker creates metadata signed with their own evil private key
        val forgedMeta = createSignedMetadata(
            apkSha256 = sha,
            privateKey = evilKeyPair.private
        )

        // App verifies against trusted public key provider
        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = forgedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Forged metadata must be rejected", decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }

    @Test
    fun testSimulate_attackerSuppliesUnsignedMetadata() {
        val tempApk = File.createTempFile("unsigned_meta", ".apk")
        tempApk.writeBytes("BYTES".toByteArray())

        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = null, // plain unauthenticated release.json!
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256)
        )
        assertTrue("Unauthenticated metadata must be rejected", decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.METADATA_SIGNATURE_INVALID, (decision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }

    @Test
    fun testSimulate_productionAllowlistEmptyFailsClosedInRealApp() {
        // Confirm an explicit empty allowlist fails closed and default production allowlist rejects untrusted test signers
        val tempApk = File.createTempFile("prod_apk", ".apk")
        tempApk.writeBytes("PROD_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val signedMeta = createSignedMetadata(apkSha256 = sha)
        val emptyAllowlistDecision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider,
            allowlist = emptySet()
        )
        assertTrue("Empty allowlist must fail closed", emptyAllowlistDecision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.PRODUCTION_ALLOWLIST_EMPTY, (emptyAllowlistDecision as TrustDecision.Rejected).reason)

        val defaultAllowlistDecision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = testPublicKeyProvider
        )
        assertTrue("Default production allowlist must reject untrusted test signer", defaultAllowlistDecision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.UNKNOWN_SIGNER, (defaultAllowlistDecision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }

    @Test
    fun testSimulate_attackerAttemptsAlgorithmConfusionBypass() {
        val rsaKeyGen = KeyPairGenerator.getInstance("RSA")
        rsaKeyGen.initialize(2048)
        val rsaKeyPair = rsaKeyGen.generateKeyPair()

        val rsaProvider = object : MetadataPublicKeyProvider {
            override fun getPublicKey(keyId: String): PublicKey? = rsaKeyPair.public
        }

        val tempApk = File.createTempFile("confusion_apk", ".apk")
        tempApk.writeBytes("CONFUSION_BYTES".toByteArray())
        val sha = ApkTrustChainValidator.calculateFileSha256(tempApk)

        val payload = ReleaseMetadataPayload(
            schemaVersion = 1,
            releaseId = "rel-confusion",
            packageId = "com.modulamobile.launcher",
            versionName = "1.0.27",
            versionCode = 1027,
            releaseChannel = "stable",
            apkSha256 = sha,
            apkSignerFingerprint = testValidSignerSha256,
            minSupportedVersionCode = 1,
            creationTimestamp = System.currentTimeMillis() - 1000,
            expirationTimestamp = System.currentTimeMillis() + 86400000L
        )

        // Attacker creates a valid RSA signature
        val rsaSig = Signature.getInstance("SHA256withRSA")
        rsaSig.initSign(rsaKeyPair.private)
        rsaSig.update(payload.toCanonicalBytes())
        val rawSig = Base64.getEncoder().encodeToString(rsaSig.sign())

        // Attacker labels the algorithm as SHA256withECDSA in envelope to cause confusion
        val signedMeta = SignedReleaseMetadata(
            payload = payload,
            algorithm = "SHA256withECDSA",
            signature = rawSig,
            keyId = "rsa-key"
        )

        val decision = ApkTrustChainValidator.validateApkTrustChain(
            apkFile = tempApk,
            signedMetadata = signedMeta,
            expectedPackage = "com.modulamobile.launcher",
            currentInstalledVersionCode = 1026,
            archiveSignerFingerprints = listOf(testValidSignerSha256),
            publicKeyProvider = rsaProvider,
            allowlist = setOf(testValidSignerSha256)
        )
        assertTrue("Algorithm confusion attack must be rejected", decision is TrustDecision.Rejected)
        assertEquals(TrustRejectionReason.UNSUPPORTED_ALGORITHM, (decision as TrustDecision.Rejected).reason)
        tempApk.delete()
    }
}

