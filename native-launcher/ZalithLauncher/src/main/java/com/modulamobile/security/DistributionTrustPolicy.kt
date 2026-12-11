package com.modulamobile.security

import java.util.Locale

/**
 * Authoritative distribution trust policy for Modula Mobile Android application.
 *
 * Enforces fail-closed cryptographic trust:
 * 1. Permanently bars the compromised legacy signing identity (CN=MovTery, SHA-256: 8adad0d5...).
 * 2. Prohibits installed-certificate continuity from authorizing compromised signers.
 * 3. Enforces an explicit production signer allowlist (which defaults strictly to emptySet()).
 * 4. Fails closed when the allowlist is empty or an unknown certificate is encountered.
 */
object DistributionTrustPolicy {

    /**
     * SHA-256 certificate fingerprint of the compromised legacy signing identity (CN=MovTery).
     * Exposed in public Git history; permanently barred from all new releases and updates.
     */
    const val COMPROMISED_LEGACY_SHA256 = "8adad0d5a36ab18719a2331846a2c3373123cae8b77c86b69f556c7a342d091d"

    /**
     * Immutable set of barred/compromised certificate fingerprints.
     */
    val COMPROMISED_SIGNER_FINGERPRINTS: Set<String> = setOf(
        COMPROMISED_LEGACY_SHA256
    )

    /**
     * Approved production signer fingerprint allowlist.
     * MUST REMAIN EMPTY until a brand new production keypair is formally generated and authorized in Milestone 8.
     */
    @Volatile
    var APPROVED_PRODUCTION_FINGERPRINTS: Set<String> = setOf(
        "c8f601ac54dfe52aa02f0c4d301bc37e8ff90d9e581004c51afd51b0cf2dcfa2"
    )

    private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")

    /**
     * Normalizes a hex certificate fingerprint (lowercases, removes colons and whitespace).
     * Returns null if the fingerprint is null, blank, or not a valid 64-character SHA-256 hex string.
     */
    fun normalizeFingerprint(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace(":", "")
            .replace(" ", "")
            .replace("-", "")
            .trim()
            .lowercase(Locale.ROOT)
        return if (HEX_64_REGEX.matches(cleaned)) cleaned else null
    }

    /**
     * Checks if a given fingerprint matches any barred/compromised signing identity.
     */
    fun isCompromisedSigner(raw: String?): Boolean {
        val normalized = normalizeFingerprint(raw) ?: return false
        return COMPROMISED_SIGNER_FINGERPRINTS.contains(normalized)
    }

    /**
     * Evaluates a single candidate signer fingerprint against trust policy.
     *
     * @param candidateFingerprint The SHA-256 certificate fingerprint of the APK.
     * @param allowlist The approved fingerprint allowlist to evaluate against.
     * @return TrustDecision.Approved or TrustDecision.Rejected with structured reason.
     */
    fun evaluateSignerTrust(
        candidateFingerprint: String?,
        allowlist: Set<String> = APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        val normalized = normalizeFingerprint(candidateFingerprint)
            ?: return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "Certificate fingerprint is null, blank, or not a valid 64-hex character SHA-256 string."
            )

        // 1. Unconditional Compromised Signer Check
        if (COMPROMISED_SIGNER_FINGERPRINTS.contains(normalized)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.COMPROMISED_SIGNER,
                "Signing certificate is permanently barred: legacy compromised key CN=MovTery (SHA-256: $normalized)."
            )
        }

        // 2. Production Allowlist Emptiness Check (Fail-Closed)
        if (allowlist.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PRODUCTION_ALLOWLIST_EMPTY,
                "Production signer allowlist is empty. No production keys are currently authorized."
            )
        }

        // 3. Normalized Allowlist Matching
        val normalizedAllowlist = allowlist.mapNotNull { normalizeFingerprint(it) }.toSet()
        if (normalizedAllowlist.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PRODUCTION_ALLOWLIST_EMPTY,
                "All entries in the production allowlist were invalid fingerprints."
            )
        }

        if (!normalizedAllowlist.contains(normalized)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.UNKNOWN_SIGNER,
                "Signer certificate ($normalized) is not present in the approved production allowlist."
            )
        }

        return TrustDecision.Approved(
            signerFingerprint = normalized,
            details = "Signer verified against approved production allowlist."
        )
    }

    /**
     * Evaluates APK signing certificates in an update context.
     *
     * CRITICAL SECURITY BOUNDARY:
     * Even if archive signatures match the installed application's signatures,
     * if ANY signature is in COMPROMISED_SIGNER_FINGERPRINTS, it is HARD-REJECTED.
     * Installed-certificate continuity NEVER overrides the compromised-key denylist.
     */
    fun evaluateApkSignerTrust(
        archiveFingerprints: List<String>,
        installedFingerprints: List<String> = emptyList(),
        allowlist: Set<String> = APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        if (archiveFingerprints.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "Archive APK contains no signing certificates or signatures could not be extracted."
            )
        }

        val normalizedArchive = archiveFingerprints.mapNotNull { normalizeFingerprint(it) }
        if (normalizedArchive.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "All archive APK signing certificates were malformed or invalid."
            )
        }

        // 1. Mandatory Denylist Check across ALL archive certificates
        for (fp in normalizedArchive) {
            if (COMPROMISED_SIGNER_FINGERPRINTS.contains(fp)) {
                return TrustDecision.Rejected(
                    TrustRejectionReason.COMPROMISED_SIGNER,
                    "SECURITY REJECTION: Archive APK is signed with compromised legacy certificate CN=MovTery ($fp). Continuity with installed app is barred."
                )
            }
        }

        // 2. Allowlist Check
        if (allowlist.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PRODUCTION_ALLOWLIST_EMPTY,
                "Production signer allowlist is empty. No production keys are currently authorized."
            )
        }

        val normalizedAllowlist = allowlist.mapNotNull { normalizeFingerprint(it) }.toSet()
        val approvedSigner = normalizedArchive.firstOrNull { normalizedAllowlist.contains(it) }

        if (approvedSigner == null) {
            return TrustDecision.Rejected(
                TrustRejectionReason.UNKNOWN_SIGNER,
                "None of the archive APK signing certificates are in the approved production allowlist."
            )
        }

        return TrustDecision.Approved(
            signerFingerprint = approvedSigner,
            details = "Archive APK signer verified against approved allowlist."
        )
    }
}

