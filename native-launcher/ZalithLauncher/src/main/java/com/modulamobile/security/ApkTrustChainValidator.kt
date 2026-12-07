package com.modulamobile.security

import java.io.File
import java.security.MessageDigest

/**
 * End-to-end distribution trust chain validator.
 * Enforces the complete 11-step verification sequence required for APK acceptance:
 *
 * 1. Metadata envelope validation.
 * 2. Cryptographic signature verification against pinned public key.
 * 3. Metadata freshness, expiration, and replay protection.
 * 4. Package identity binding.
 * 5. Release channel binding.
 * 6. Anti-rollback / version monotonicity policy.
 * 7. APK SHA-256 integrity verification against authenticated metadata.
 * 8. Compromised legacy certificate rejection (unconditional).
 * 9. Production allowlist enforcement (fails closed when empty).
 * 10. Signer binding between binary APK and authenticated metadata.
 * 11. Final approval gate.
 */
object ApkTrustChainValidator {

    /**
     * Validates an APK file against signed release metadata.
     *
     * @param apkFile The downloaded/reconstructed APK file.
     * @param signedMetadata The authenticated release metadata envelope.
     * @param expectedPackage Expected package name.
     * @param currentInstalledVersionCode Version code of installed app.
     * @param archiveSignerFingerprints Extracted certificate fingerprints from the APK.
     * @param publicKeyProvider Provider for trusted public verification keys.
     * @param allowlist Approved production signer fingerprint allowlist.
     */
    fun validateApkTrustChain(
        apkFile: File,
        signedMetadata: SignedReleaseMetadata?,
        expectedPackage: String,
        currentInstalledVersionCode: Int,
        archiveSignerFingerprints: List<String>,
        publicKeyProvider: MetadataPublicKeyProvider = DefaultProductionPublicKeyProvider,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS,
        currentTimeMillis: Long = System.currentTimeMillis(),
        lastProcessedReleaseId: String? = null
    ): TrustDecision {
        // Step 1: File Existence & Basic Sanity
        if (!apkFile.exists() || apkFile.length() <= 0) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "APK file does not exist or is empty: ${apkFile.absolutePath}"
            )
        }

        // Step 2: Authenticated Metadata Presence Check
        if (signedMetadata == null) {
            return TrustDecision.Rejected(
                TrustRejectionReason.METADATA_SIGNATURE_INVALID,
                "Release metadata is unauthenticated. Modula Mobile requires cryptographically signed release metadata."
            )
        }

        // Step 3: Verify Metadata Signature and Envelope Constraints
        val metadataDecision = ReleaseMetadataSignatureVerifier.verifyMetadata(
            signedMetadata = signedMetadata,
            publicKeyProvider = publicKeyProvider,
            expectedPackage = expectedPackage,
            currentInstalledVersionCode = currentInstalledVersionCode,
            currentTimeMillis = currentTimeMillis,
            lastProcessedReleaseId = lastProcessedReleaseId,
            allowlist = allowlist
        )
        if (metadataDecision is TrustDecision.Rejected) {
            return metadataDecision
        }

        val payload = signedMetadata.payload

        // Step 4: Verify APK SHA-256 Matches Authenticated Metadata
        val actualApkSha = calculateFileSha256(apkFile)
        if (!actualApkSha.equals(payload.apkSha256, ignoreCase = true)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "APK SHA-256 mismatch: actual $actualApkSha != authenticated metadata ${payload.apkSha256}."
            )
        }

        // Step 5: Unconditional Compromised Signer Bar on Archive Certificates
        if (archiveSignerFingerprints.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "No signing certificate found in APK archive."
            )
        }

        for (fp in archiveSignerFingerprints) {
            if (DistributionTrustPolicy.isCompromisedSigner(fp)) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.COMPROMISED_SIGNER,
                    "SECURITY REJECTION: APK is signed with compromised legacy certificate CN=MovTery ($fp)."
                )
            }
        }

        // Step 6: Verify Signer Binding between APK and Authenticated Metadata
        val normalizedMetadataSigner = DistributionTrustPolicy.normalizeFingerprint(payload.apkSignerFingerprint)
        val normalizedArchiveFingerprints = archiveSignerFingerprints.mapNotNull {
            DistributionTrustPolicy.normalizeFingerprint(it)
        }

        if (normalizedMetadataSigner == null || !normalizedArchiveFingerprints.contains(normalizedMetadataSigner)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.UNKNOWN_SIGNER,
                "APK signing certificate ($normalizedArchiveFingerprints) does not match authenticated metadata signer ($normalizedMetadataSigner)."
            )
        }

        // Step 7: Production Allowlist Check
        val allowlistDecision = DistributionTrustPolicy.evaluateSignerTrust(normalizedMetadataSigner, allowlist)
        if (allowlistDecision is TrustDecision.Rejected) {
            return allowlistDecision
        }

        return TrustDecision.Approved(
            signerFingerprint = normalizedMetadataSigner,
            details = "Complete APK trust chain verified: metadata signature valid, APK hash verified, signer approved."
        )
    }

    /**
     * Calculates SHA-256 digest of a local file.
     */
    fun calculateFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(8192)
            var bytesRead = stream.read(buffer)
            while (bytesRead != -1) {
                digest.update(buffer, 0, bytesRead)
                bytesRead = stream.read(buffer)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

