package com.modulamobile.security

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * Interface for providing trusted public verification keys.
 * In production, the trusted public key is anchored in the client application.
 */
interface MetadataPublicKeyProvider {
    fun getPublicKey(keyId: String): PublicKey?
}

/**
 * Default production key provider: strictly unconfigured until Milestone 8.
 * Fails closed for all production lookups.
 */
object DefaultProductionPublicKeyProvider : MetadataPublicKeyProvider {
    override fun getPublicKey(keyId: String): PublicKey? = null
}

/**
 * Cryptographic verifier for authenticated release metadata.
 * Validates digital signatures, expiry, version policy, package binding, and release channel.
 */
object ReleaseMetadataSignatureVerifier {

    /**
     * Documented clock-skew tolerance (10 minutes) for client-side timestamp validation.
     */
    const val CLOCK_SKEW_TOLERANCE_MS = 10 * 60 * 1000L

    val SUPPORTED_ALGORITHMS = setOf(
        "SHA256withECDSA",
        "Ed25519",
        "SHA256withRSA/PSS"
    )

    /**
     * Verifies the authenticity and validity of signed release metadata.
     *
     * @param signedMetadata The envelope containing payload, signature, and algorithm.
     * @param publicKeyProvider The provider supplying trusted public verification keys.
     * @param expectedPackage Expected Android application package ID.
     * @param expectedChannel Expected release channel (e.g. "stable").
     * @param currentInstalledVersionCode Version code of the currently installed app.
     * @param currentTimeMillis Current wall-clock time in milliseconds.
     * @param lastProcessedReleaseId Optional release ID previously installed/processed by client (to detect replays).
     * @param allowlist Optional production allowlist to evaluate against.
     */
    fun verifyMetadata(
        signedMetadata: SignedReleaseMetadata,
        publicKeyProvider: MetadataPublicKeyProvider = DefaultProductionPublicKeyProvider,
        expectedPackage: String,
        expectedChannel: String = "stable",
        currentInstalledVersionCode: Int = 0,
        currentTimeMillis: Long = System.currentTimeMillis(),
        lastProcessedReleaseId: String? = null,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        val payload = signedMetadata.payload

        // 1. Algorithm Support Check
        val algorithm = signedMetadata.algorithm.trim()
        if (algorithm !in SUPPORTED_ALGORITHMS) {
            return TrustDecision.Rejected(
                TrustRejectionReason.UNSUPPORTED_ALGORITHM,
                "Unsupported signature algorithm '$algorithm'. Supported: $SUPPORTED_ALGORITHMS"
            )
        }

        // 2. Resolve Public Verification Key
        val publicKey = publicKeyProvider.getPublicKey(signedMetadata.keyId)
            ?: return TrustDecision.Rejected(
                TrustRejectionReason.KEY_NOT_CONFIGURED,
                "No trusted public key configured for keyId '${signedMetadata.keyId}'."
            )

        // 2.1 Algorithm-to-Key Compatibility Check (Prevents Algorithm Confusion Attacks)
        val keyAlgorithm = publicKey.algorithm.uppercase()
        val isCompatible = when (algorithm) {
            "SHA256withECDSA" -> keyAlgorithm == "EC" || keyAlgorithm == "ECDSA"
            "Ed25519" -> keyAlgorithm == "EDDSA" || keyAlgorithm == "ED25519"
            "SHA256withRSA/PSS" -> keyAlgorithm == "RSA"
            else -> false
        }
        if (!isCompatible) {
            return TrustDecision.Rejected(
                TrustRejectionReason.UNSUPPORTED_ALGORITHM,
                "Algorithm confusion detected: signature algorithm '$algorithm' is incompatible with public key algorithm '${publicKey.algorithm}'."
            )
        }

        // 3. Cryptographic Digital Signature Verification
        try {
            val signatureBytes = try {
                Base64.getDecoder().decode(signedMetadata.signature.trim())
            } catch (e: Exception) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.METADATA_SIGNATURE_INVALID,
                    "Malformed Base64 signature string: ${e.message}"
                )
            }

            val sigInstance = Signature.getInstance(algorithm)
            sigInstance.initVerify(publicKey)
            sigInstance.update(payload.toCanonicalBytes())

            if (!sigInstance.verify(signatureBytes)) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.METADATA_SIGNATURE_INVALID,
                    "Digital signature verification failed. Metadata has been modified or forged."
                )
            }
        } catch (e: Exception) {
            return TrustDecision.Rejected(
                TrustRejectionReason.METADATA_SIGNATURE_INVALID,
                "Cryptographic signature evaluation error: ${e.message}"
            )
        }

        // 4. Expiration Timestamp Validation
        if (payload.expirationTimestamp > 0 && currentTimeMillis > payload.expirationTimestamp + CLOCK_SKEW_TOLERANCE_MS) {
            return TrustDecision.Rejected(
                TrustRejectionReason.METADATA_EXPIRED,
                "Release metadata has expired (expired at ${payload.expirationTimestamp}, current: $currentTimeMillis)."
            )
        }

        // 5. Future-Dating (Replay / Clock Manipulation) Validation
        if (payload.creationTimestamp > currentTimeMillis + CLOCK_SKEW_TOLERANCE_MS) {
            return TrustDecision.Rejected(
                TrustRejectionReason.METADATA_REPLAYED,
                "Release metadata creation timestamp is in the future (created at ${payload.creationTimestamp}, current: $currentTimeMillis)."
            )
        }

        // 6. Package Identity Binding
        if (!payload.packageId.equals(expectedPackage, ignoreCase = false)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Package identity mismatch: metadata specifies '${payload.packageId}', expected '$expectedPackage'."
            )
        }

        // 7. Release Channel Binding
        if (!payload.releaseChannel.equals(expectedChannel, ignoreCase = true)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.CHANNEL_MISMATCH,
                "Release channel mismatch: metadata specifies '${payload.releaseChannel}', expected '$expectedChannel'."
            )
        }

        // 8. Anti-Rollback / Downgrade Policy
        if (payload.versionCode <= currentInstalledVersionCode) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Version rollback rejected: remote version code ${payload.versionCode} <= installed version code $currentInstalledVersionCode."
            )
        }

        // 8.1 Release ID Replay / Cache Validation
        if (!lastProcessedReleaseId.isNullOrBlank() && payload.releaseId == lastProcessedReleaseId) {
            return TrustDecision.Rejected(
                TrustRejectionReason.METADATA_REPLAYED,
                "Release ID replay detected: '${payload.releaseId}' matches previously processed release ID."
            )
        }

        // 9. APK Signer Fingerprint Trust Evaluation
        val signerDecision = DistributionTrustPolicy.evaluateSignerTrust(payload.apkSignerFingerprint, allowlist)
        if (signerDecision is TrustDecision.Rejected) {
            return signerDecision
        }

        return TrustDecision.Approved(
            signerFingerprint = payload.apkSignerFingerprint,
            details = "Release metadata cryptographically authenticated and valid."
        )
    }

    /**
     * Helper to decode an X.509 encoded public key (from Base64 or bytes).
     */
    fun decodePublicKey(algorithm: String, base64Key: String): PublicKey {
        val keyBytes = Base64.getDecoder().decode(base64Key.trim())
        val spec = X509EncodedKeySpec(keyBytes)
        val keyFactory = KeyFactory.getInstance(algorithm)
        return keyFactory.generatePublic(spec)
    }
}

