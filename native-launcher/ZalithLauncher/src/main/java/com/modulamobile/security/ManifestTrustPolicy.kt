package com.modulamobile.security

import com.google.crypto.tink.subtle.Ed25519Verify
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale

enum class ManifestKeyStatus {
    ACTIVE,
    RETIRED_VERIFY_ONLY,
    REVOKED
}

/**
 * Pinned Ed25519 manifest verification key entry.
 *
 * @param keyId Stable key identifier referenced by `.sig` envelopes (supports rotation).
 * @param publicKeyBase64 Base64-encoded raw 32-byte Ed25519 public key.
 * @param status Lifecycle status of the key (`REVOKED` keys fail closed immediately;
 * `RETIRED_VERIFY_ONLY` keys require an explicit [maxVersionCode] upper bound).
 * @param minVersionCode Minimum release `versionCode` accepted when signed by this key.
 * @param maxVersionCode Optional inclusive upper `versionCode` accepted (required for `RETIRED_VERIFY_ONLY`).
 */
data class PinnedManifestKey(
    val keyId: String,
    val publicKeyBase64: String,
    val status: ManifestKeyStatus = ManifestKeyStatus.ACTIVE,
    val minVersionCode: Long = 1L,
    val maxVersionCode: Long? = null
)

@Serializable
data class ManifestSignatureEnvelope(
    @SerialName("schemaVersion")
    val schemaVersion: Int = 0,
    @SerialName("algorithm")
    val algorithm: String = "",
    @SerialName("keyId")
    val keyId: String = "",
    @SerialName("target")
    val target: String = "",
    @SerialName("sha256")
    val sha256: String = "",
    @SerialName("signature")
    val signature: String = ""
)

sealed class ManifestVerificationResult {
    data class Verified(
        val key: PinnedManifestKey,
        val sha256: String
    ) : ManifestVerificationResult()

    data class Rejected(
        val reason: String
    ) : ManifestVerificationResult()
}

/**
 * Authoritative Ed25519 manifest trust policy for `release.json` and `patches.json`.
 *
 * Fails closed when [PINNED_KEYS] is empty or when a manifest signature references
 * an unknown, revoked, or mismatched key.
 */
object ManifestTrustPolicy {

    const val TARGET_RELEASE_JSON = "release.json"
    const val TARGET_PATCHES_JSON = "patches.json"
    const val SIGNATURE_DOMAIN_PREFIX = "MODULA-OTA-MANIFEST-V1"
    const val ALGORITHM_ED25519 = "Ed25519"
    const val ENVELOPE_SCHEMA_VERSION = 1
    const val ED25519_PUBLIC_KEY_BYTES = 32
    const val ED25519_SIGNATURE_BYTES = 64

    fun buildSignedMessage(target: String, manifestBytes: ByteArray): ByteArray {
        val header = "$SIGNATURE_DOMAIN_PREFIX\n$target\n".toByteArray(Charsets.UTF_8)
        return ByteArray(header.size + manifestBytes.size).apply {
            System.arraycopy(header, 0, this, 0, header.size)
            System.arraycopy(manifestBytes, 0, this, header.size, manifestBytes.size)
        }
    }

    /**
     * Pinned production manifest verification keys keyed by `keyId`.
     * Populate with the public key(s) matching `MODULA_MANIFEST_ED25519_PRIVATE_KEY`
     * in GitHub Secrets before shipping production OTA releases.
     */
    val PINNED_KEYS: Map<String, PinnedManifestKey> = mapOf(
        "modula-ota-2026-k1" to PinnedManifestKey(
            keyId = "modula-ota-2026-k1",
            publicKeyBase64 = "kbKEc8YCG5bowfvbxZd39WHyLG1+PPzfhF4zgNYRS8o=",
            status = ManifestKeyStatus.ACTIVE,
            minVersionCode = 1L
        )
    )

    /**
     * Enforces lifecycle and version-bound policy for a verified [PinnedManifestKey]
     * against a parsed release `versionCode`. Returns an error reason string or `null` if allowed.
     */
    fun evaluateKeyVersionPolicy(key: PinnedManifestKey, releaseVersionCode: Long): String? {
        if (key.status == ManifestKeyStatus.REVOKED) {
            return "Manifest signing keyId '${key.keyId}' has been revoked."
        }
        if (key.status == ManifestKeyStatus.RETIRED_VERIFY_ONLY && key.maxVersionCode == null) {
            return "Retired manifest signing keyId '${key.keyId}' is missing a maxVersionCode ceiling."
        }
        if (key.maxVersionCode != null && key.maxVersionCode < key.minVersionCode) {
            return "Invalid version bounds for key '${key.keyId}': maxVersionCode (${key.maxVersionCode}) < minVersionCode (${key.minVersionCode})."
        }
        if (releaseVersionCode < key.minVersionCode) {
            return "Release versionCode $releaseVersionCode is below pinned key floor ${key.minVersionCode} for key '${key.keyId}'."
        }
        if (key.maxVersionCode != null && releaseVersionCode > key.maxVersionCode) {
            return "Release versionCode $releaseVersionCode exceeds pinned key ceiling ${key.maxVersionCode} for key '${key.keyId}'."
        }
        return null
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun decodeEd25519PublicKey(publicKeyBase64: String): ByteArray {
        val decoded = Base64.getDecoder().decode(publicKeyBase64.trim())
        require(decoded.size == ED25519_PUBLIC_KEY_BYTES) {
            "Expected $ED25519_PUBLIC_KEY_BYTES-byte Ed25519 public key, got ${decoded.size}"
        }
        return decoded
    }
}

/**
 * Verifies detached Ed25519 signatures over the exact downloaded bytes of OTA metadata manifests
 * before any manifest JSON deserialization occurs.
 */
object ManifestSignatureVerifier {

    private val envelopeJson = Json {
        ignoreUnknownKeys = false
        isLenient = false
    }

    private val HEX_64_REGEX = Regex("^[0-9a-f]{64}$")

    fun verify(
        manifestBytes: ByteArray,
        signatureEnvelopeJson: String,
        expectedTarget: String,
        pinnedKeys: Map<String, PinnedManifestKey> = ManifestTrustPolicy.PINNED_KEYS
    ): ManifestVerificationResult {
        if (manifestBytes.isEmpty()) {
            return ManifestVerificationResult.Rejected("Manifest payload is empty.")
        }
        if (signatureEnvelopeJson.isBlank()) {
            return ManifestVerificationResult.Rejected("Manifest signature envelope is empty.")
        }
        if (pinnedKeys.isEmpty()) {
            return ManifestVerificationResult.Rejected(
                "No pinned Ed25519 manifest verification keys are configured."
            )
        }

        val envelope = try {
            envelopeJson.decodeFromString<ManifestSignatureEnvelope>(signatureEnvelopeJson)
        } catch (e: SerializationException) {
            return ManifestVerificationResult.Rejected("Invalid manifest signature envelope JSON: ${e.message}")
        } catch (e: IllegalArgumentException) {
            return ManifestVerificationResult.Rejected("Malformed manifest signature envelope: ${e.message}")
        }

        if (envelope.schemaVersion != ManifestTrustPolicy.ENVELOPE_SCHEMA_VERSION) {
            return ManifestVerificationResult.Rejected(
                "Unsupported manifest signature schemaVersion: ${envelope.schemaVersion}."
            )
        }
        if (envelope.algorithm != ManifestTrustPolicy.ALGORITHM_ED25519) {
            return ManifestVerificationResult.Rejected(
                "Unsupported manifest signature algorithm: '${envelope.algorithm}'."
            )
        }
        if (envelope.target != expectedTarget) {
            return ManifestVerificationResult.Rejected(
                "Manifest signature target '${envelope.target}' does not match expected '$expectedTarget'."
            )
        }
        if (envelope.keyId.isBlank()) {
            return ManifestVerificationResult.Rejected("Manifest signature is missing keyId.")
        }

        val pinnedKey = pinnedKeys[envelope.keyId]
            ?: return ManifestVerificationResult.Rejected(
                "Unknown manifest signing keyId '${envelope.keyId}'."
            )
        if (pinnedKey.status == ManifestKeyStatus.REVOKED) {
            return ManifestVerificationResult.Rejected(
                "Manifest signing keyId '${envelope.keyId}' has been revoked."
            )
        }
        if (pinnedKey.status == ManifestKeyStatus.RETIRED_VERIFY_ONLY && pinnedKey.maxVersionCode == null) {
            return ManifestVerificationResult.Rejected(
                "Retired manifest signing keyId '${envelope.keyId}' is missing a maxVersionCode ceiling."
            )
        }
        if (pinnedKey.maxVersionCode != null && pinnedKey.maxVersionCode < pinnedKey.minVersionCode) {
            return ManifestVerificationResult.Rejected(
                "Pinned manifest key '${envelope.keyId}' has invalid version bounds."
            )
        }

        val normalizedExpectedSha = envelope.sha256.trim().lowercase(Locale.ROOT)
        if (!HEX_64_REGEX.matches(normalizedExpectedSha)) {
            return ManifestVerificationResult.Rejected("Manifest signature contains invalid SHA-256 digest.")
        }
        val actualSha = ManifestTrustPolicy.sha256Hex(manifestBytes)
        if (!MessageDigest.isEqual(
                actualSha.toByteArray(Charsets.US_ASCII),
                normalizedExpectedSha.toByteArray(Charsets.US_ASCII)
            )
        ) {
            return ManifestVerificationResult.Rejected(
                "Manifest SHA-256 mismatch against signature envelope."
            )
        }

        val publicKeyBytes = try {
            ManifestTrustPolicy.decodeEd25519PublicKey(pinnedKey.publicKeyBase64)
        } catch (e: Exception) {
            return ManifestVerificationResult.Rejected("Invalid pinned Ed25519 public key: ${e.message}")
        }

        val signatureBytes = try {
            Base64.getDecoder().decode(envelope.signature.trim())
        } catch (e: IllegalArgumentException) {
            return ManifestVerificationResult.Rejected("Manifest signature is not valid Base64.")
        }
        if (signatureBytes.size != ManifestTrustPolicy.ED25519_SIGNATURE_BYTES) {
            return ManifestVerificationResult.Rejected(
                "Invalid Ed25519 signature length: ${signatureBytes.size} bytes."
            )
        }

        return try {
            val signedMessage = ManifestTrustPolicy.buildSignedMessage(expectedTarget, manifestBytes)
            Ed25519Verify(publicKeyBytes).verify(signatureBytes, signedMessage)
            ManifestVerificationResult.Verified(key = pinnedKey, sha256 = actualSha)
        } catch (e: GeneralSecurityException) {
            ManifestVerificationResult.Rejected("Ed25519 signature verification failed for '${envelope.keyId}'.")
        }
    }
}
