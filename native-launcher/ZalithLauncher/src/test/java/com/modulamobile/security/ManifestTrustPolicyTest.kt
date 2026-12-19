package com.modulamobile.security

import com.google.crypto.tink.subtle.Ed25519Sign
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class ManifestTrustPolicyTest {

    private fun generateTestKey(
        keyId: String,
        status: ManifestKeyStatus = ManifestKeyStatus.ACTIVE,
        minVersionCode: Long = 1L,
        maxVersionCode: Long? = null
    ): Pair<Ed25519Sign, PinnedManifestKey> {
        val keyPair = Ed25519Sign.KeyPair.newKeyPair()
        val signer = Ed25519Sign(keyPair.privateKey)
        val pinned = PinnedManifestKey(
            keyId = keyId,
            publicKeyBase64 = Base64.getEncoder().encodeToString(keyPair.publicKey),
            status = status,
            minVersionCode = minVersionCode,
            maxVersionCode = maxVersionCode
        )
        return signer to pinned
    }

    private fun signEnvelope(
        manifestBytes: ByteArray,
        target: String,
        keyId: String,
        signer: Ed25519Sign
    ): String {
        val signedMessage = ManifestTrustPolicy.buildSignedMessage(target, manifestBytes)
        val sigB64 = Base64.getEncoder().encodeToString(signer.sign(signedMessage))
        val sha = ManifestTrustPolicy.sha256Hex(manifestBytes)
        return """
            {
              "schemaVersion": 1,
              "algorithm": "Ed25519",
              "keyId": "$keyId",
              "target": "$target",
              "sha256": "$sha",
              "signature": "$sigB64"
            }
        """.trimIndent()
    }

    @Test
    fun testValidEd25519SignatureVerifiesExactBytes() {
        val (signer, pinned) = generateTestKey("modula-ota-2026-k1")
        val bytes = """{"code":2,"version":"1.0.1","files":[]}""".toByteArray(Charsets.UTF_8)
        val sig = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, pinned.keyId, signer)

        val result = ManifestSignatureVerifier.verify(
            manifestBytes = bytes,
            signatureEnvelopeJson = sig,
            expectedTarget = ManifestTrustPolicy.TARGET_RELEASE_JSON,
            pinnedKeys = mapOf(pinned.keyId to pinned)
        )

        assertTrue("Expected Verified, got $result", result is ManifestVerificationResult.Verified)
        assertEquals(pinned.keyId, (result as ManifestVerificationResult.Verified).key.keyId)
    }

    @Test
    fun testTamperedManifestBytesRejected() {
        val (signer, pinned) = generateTestKey("modula-ota-2026-k1")
        val original = """{"code":2,"version":"1.0.1","files":[]}""".toByteArray(Charsets.UTF_8)
        val sig = signEnvelope(original, ManifestTrustPolicy.TARGET_RELEASE_JSON, pinned.keyId, signer)
        val tampered = """{"code":9,"version":"1.0.1","files":[]}""".toByteArray(Charsets.UTF_8)

        val result = ManifestSignatureVerifier.verify(
            manifestBytes = tampered,
            signatureEnvelopeJson = sig,
            expectedTarget = ManifestTrustPolicy.TARGET_RELEASE_JSON,
            pinnedKeys = mapOf(pinned.keyId to pinned)
        )

        assertTrue(result is ManifestVerificationResult.Rejected)
    }

    @Test
    fun testWrongKeyAndUnknownKeyIdRejected() {
        val (_, pinned1) = generateTestKey("modula-ota-2026-k1")
        val (signer2, _) = generateTestKey("modula-ota-2026-k2")
        val bytes = """{"code":2,"version":"1.0.1"}""".toByteArray(Charsets.UTF_8)

        val wrongKeySig = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, pinned1.keyId, signer2)
        val wrongResult = ManifestSignatureVerifier.verify(
            manifestBytes = bytes,
            signatureEnvelopeJson = wrongKeySig,
            expectedTarget = ManifestTrustPolicy.TARGET_RELEASE_JSON,
            pinnedKeys = mapOf(pinned1.keyId to pinned1)
        )
        assertTrue(wrongResult is ManifestVerificationResult.Rejected)

        val unknownIdSig = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, "unknown-k9", signer2)
        val unknownResult = ManifestSignatureVerifier.verify(
            manifestBytes = bytes,
            signatureEnvelopeJson = unknownIdSig,
            expectedTarget = ManifestTrustPolicy.TARGET_RELEASE_JSON,
            pinnedKeys = mapOf(pinned1.keyId to pinned1)
        )
        assertTrue(unknownResult is ManifestVerificationResult.Rejected)
    }

    @Test
    fun testEmptyPinnedKeysFailsClosed() {
        val (signer, pinned) = generateTestKey("modula-ota-2026-k1")
        val bytes = """{"code":2}""".toByteArray(Charsets.UTF_8)
        val sig = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, pinned.keyId, signer)

        val result = ManifestSignatureVerifier.verify(
            manifestBytes = bytes,
            signatureEnvelopeJson = sig,
            expectedTarget = ManifestTrustPolicy.TARGET_RELEASE_JSON,
            pinnedKeys = emptyMap()
        )
        assertTrue(result is ManifestVerificationResult.Rejected)
    }

    @Test
    fun testTargetReplayRejected() {
        val (signer, pinned) = generateTestKey("modula-ota-2026-k1")
        val patchesBytes = """{"schemaVersion":1,"patches":[]}""".toByteArray(Charsets.UTF_8)
        val patchesSig = signEnvelope(patchesBytes, ManifestTrustPolicy.TARGET_PATCHES_JSON, pinned.keyId, signer)

        val replayResult = ManifestSignatureVerifier.verify(
            manifestBytes = patchesBytes,
            signatureEnvelopeJson = patchesSig,
            expectedTarget = ManifestTrustPolicy.TARGET_RELEASE_JSON,
            pinnedKeys = mapOf(pinned.keyId to pinned)
        )
        assertTrue(replayResult is ManifestVerificationResult.Rejected)

        // Even if an attacker rewrites the unsigned envelope "target" field to "release.json",
        // domain separation in the signed message must still reject the signature.
        val forgedEnvelope = patchesSig.replace("\"target\": \"patches.json\"", "\"target\": \"release.json\"")
        val forgedReplayResult = ManifestSignatureVerifier.verify(
            manifestBytes = patchesBytes,
            signatureEnvelopeJson = forgedEnvelope,
            expectedTarget = ManifestTrustPolicy.TARGET_RELEASE_JSON,
            pinnedKeys = mapOf(pinned.keyId to pinned)
        )
        assertTrue(forgedReplayResult is ManifestVerificationResult.Rejected)
    }

    @Test
    fun testKeyRotationAndRevocationLifecycle() {
        val (signer1, retiredKey1) = generateTestKey(
            "modula-ota-2026-k1",
            ManifestKeyStatus.RETIRED_VERIFY_ONLY,
            minVersionCode = 1,
            maxVersionCode = 4
        )
        val (signer2, activeKey2) = generateTestKey("modula-ota-2027-k2", ManifestKeyStatus.ACTIVE, minVersionCode = 5)
        val (_, revokedKey3) = generateTestKey("modula-ota-2025-k0", ManifestKeyStatus.REVOKED)
        val (signer4, retiredWithoutMax) = generateTestKey(
            "modula-ota-2026-broken",
            ManifestKeyStatus.RETIRED_VERIFY_ONLY,
            minVersionCode = 1,
            maxVersionCode = null
        )

        val registry = mapOf(
            retiredKey1.keyId to retiredKey1,
            activeKey2.keyId to activeKey2,
            revokedKey3.keyId to revokedKey3,
            retiredWithoutMax.keyId to retiredWithoutMax
        )
        val bytes = """{"code":5,"version":"1.0.5"}""".toByteArray(Charsets.UTF_8)

        val sigK1 = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, retiredKey1.keyId, signer1)
        val sigK2 = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, activeKey2.keyId, signer2)
        val sigK0 = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, revokedKey3.keyId, signer1)
        val sigBrokenRetired = signEnvelope(bytes, ManifestTrustPolicy.TARGET_RELEASE_JSON, retiredWithoutMax.keyId, signer4)

        // Retired key with maxVersionCode=4 verifies cryptographically, allows <= 4, rejects 5
        assertTrue(
            ManifestSignatureVerifier.verify(bytes, sigK1, ManifestTrustPolicy.TARGET_RELEASE_JSON, registry)
                is ManifestVerificationResult.Verified
        )
        assertNull(ManifestTrustPolicy.evaluateKeyVersionPolicy(retiredKey1, 4))
        assertNotNull(
            "Retired key must be rejected for releases above maxVersionCode=4",
            ManifestTrustPolicy.evaluateKeyVersionPolicy(retiredKey1, 5)
        )

        // Active key with minVersionCode=5 allows 5, rejects 4
        assertTrue(
            ManifestSignatureVerifier.verify(bytes, sigK2, ManifestTrustPolicy.TARGET_RELEASE_JSON, registry)
                is ManifestVerificationResult.Verified
        )
        assertNull(ManifestTrustPolicy.evaluateKeyVersionPolicy(activeKey2, 5))
        assertNotNull(ManifestTrustPolicy.evaluateKeyVersionPolicy(activeKey2, 4))

        // Revoked key always rejected
        assertTrue(
            ManifestSignatureVerifier.verify(bytes, sigK0, ManifestTrustPolicy.TARGET_RELEASE_JSON, registry)
                is ManifestVerificationResult.Rejected
        )
        assertNotNull(ManifestTrustPolicy.evaluateKeyVersionPolicy(revokedKey3, 1))

        // Retired key missing maxVersionCode fails closed at verification time
        assertTrue(
            ManifestSignatureVerifier.verify(bytes, sigBrokenRetired, ManifestTrustPolicy.TARGET_RELEASE_JSON, registry)
                is ManifestVerificationResult.Rejected
        )
    }

    @Test
    fun testProductionPinnedKeyRegistryIsValidAndActive() {
        val key = ManifestTrustPolicy.PINNED_KEYS["modula-ota-2026-k1"]
        assertNotNull("Expected provisioned production manifest key modula-ota-2026-k1", key)
        assertEquals(ManifestKeyStatus.ACTIVE, key!!.status)
        assertEquals(1L, key.minVersionCode)
        assertEquals(
            ManifestTrustPolicy.ED25519_PUBLIC_KEY_BYTES,
            ManifestTrustPolicy.decodeEd25519PublicKey(key.publicKeyBase64).size
        )
    }
}
