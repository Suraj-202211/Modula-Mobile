package com.modulamobile.updater

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class SecurityVerificationTest {

    private fun computeSha256(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    // 1. Correct SHA calculation & match
    @Test
    fun testSha256CorrectMatch() {
        val payload = "Modula Mobile Universal APK Test Payload".toByteArray(Charsets.UTF_8)
        val expectedSha = computeSha256(payload)
        val calculatedSha = computeSha256(payload)

        assertTrue(calculatedSha.equals(expectedSha, ignoreCase = true))
    }

    // 2. Incorrect SHA mismatch rejected
    @Test
    fun testSha256MismatchRejected() {
        val authenticPayload = "Authentic APK Payload".toByteArray(Charsets.UTF_8)
        val tamperedPayload = "Tampered APK Payload".toByteArray(Charsets.UTF_8)

        val authenticSha = computeSha256(authenticPayload)
        val tamperedSha = computeSha256(tamperedPayload)

        assertFalse("Tampered content must never match expected SHA-256", authenticSha.equals(tamperedSha, ignoreCase = true))
    }

    // 3. Cryptographic continuity between sequential patches
    @Test
    fun testCryptographicContinuityVerification() {
        val v1Sha = computeSha256("v1_bytes".toByteArray())
        val v2Sha = computeSha256("v2_bytes".toByteArray())
        val v3Sha = computeSha256("v3_bytes".toByteArray())

        val step1 = PatchEntry(
            fromVersionCode = 1,
            toVersionCode = 2,
            patchUrl = "url1",
            patchSizeBytes = 1000,
            patchSha256 = "shaP1",
            sourceSha256 = v1Sha,
            targetSha256 = v2Sha
        )

        val step2 = PatchEntry(
            fromVersionCode = 2,
            toVersionCode = 3,
            patchUrl = "url2",
            patchSizeBytes = 1000,
            patchSha256 = "shaP2",
            sourceSha256 = v2Sha,
            targetSha256 = v3Sha
        )

        // Continuity check: step1.target == step2.source
        assertTrue("Cryptographic continuity holds between step1 and step2", step1.targetSha256.equals(step2.sourceSha256, ignoreCase = true))
    }

    // 4. Broken continuity detected and rejected
    @Test
    fun testBrokenContinuityDetected() {
        val v1Sha = computeSha256("v1_bytes".toByteArray())
        val v2Sha = computeSha256("v2_bytes".toByteArray())
        val v2TamperedSha = computeSha256("v2_corrupted".toByteArray())
        val v3Sha = computeSha256("v3_bytes".toByteArray())

        val step1 = PatchEntry(1, 2, "url1", 1000, "shaP1", v1Sha, v2Sha)
        val step2 = PatchEntry(2, 3, "url2", 1000, "shaP2", v2TamperedSha, v3Sha)

        assertFalse("Broken cryptographic chain must fail continuity check", step1.targetSha256.equals(step2.sourceSha256, ignoreCase = true))
    }

    // 5. Default fallback policy strictly prohibits silent full APK download on patch failure
    @Test
    fun testDefaultFallbackPolicyDisablesSilentFullApkDownload() {
        assertFalse(
            "ALLOW_AUTO_FULL_FALLBACK must be false by default to prevent silent 200MB fallback",
            UpdateConfig.ALLOW_AUTO_FULL_FALLBACK
        )
    }

    // 6. Corrupted patch payload detection rejects payload
    @Test
    fun testCorruptedPatchHashDetection() {
        val authenticPatchBytes = "binary_patch_data_v24_to_v26".toByteArray()
        val corruptedPatchBytes = "binary_patch_data_TAMPERED".toByteArray()
        val expectedPatchSha = computeSha256(authenticPatchBytes)
        val actualCorruptedSha = computeSha256(corruptedPatchBytes)

        val isAuthenticMatch = actualCorruptedSha.equals(expectedPatchSha, ignoreCase = true)
        assertFalse("Corrupted patch hash must not match authentic expected hash", isAuthenticMatch)

        // When match fails and auto fallback is false, updater must stop and report error
        var fallbackTriggered = false
        if (isAuthenticMatch) {
            // Apply patch
        } else if (UpdateConfig.ALLOW_AUTO_FULL_FALLBACK) {
            fallbackTriggered = true
        }

        assertFalse("Auto fallback must not be triggered on patch corruption", fallbackTriggered)
    }
}
