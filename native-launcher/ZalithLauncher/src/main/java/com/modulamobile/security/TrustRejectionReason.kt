package com.modulamobile.security

/**
 * Structured rejection reasons for distribution trust and metadata verification.
 */
enum class TrustRejectionReason {
    COMPROMISED_SIGNER,
    UNKNOWN_SIGNER,
    PRODUCTION_ALLOWLIST_EMPTY,
    INVALID_FINGERPRINT,
    METADATA_SIGNATURE_INVALID,
    METADATA_EXPIRED,
    METADATA_REPLAYED,
    APK_HASH_MISMATCH,
    PACKAGE_MISMATCH,
    VERSION_ROLLBACK,
    CHANNEL_MISMATCH,
    MALFORMED_METADATA,
    KEY_NOT_CONFIGURED,
    UNSUPPORTED_ALGORITHM
}

