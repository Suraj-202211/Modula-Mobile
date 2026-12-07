package com.modulamobile.security

/**
 * Result of evaluating an APK or release metadata against distribution trust policy.
 */
sealed class TrustDecision {
    data class Approved(
        val signerFingerprint: String,
        val details: String = "Authorized by production trust policy."
    ) : TrustDecision()

    data class Rejected(
        val reason: TrustRejectionReason,
        val details: String
    ) : TrustDecision() {
        val isCompromised: Boolean
            get() = reason == TrustRejectionReason.COMPROMISED_SIGNER
    }
}

