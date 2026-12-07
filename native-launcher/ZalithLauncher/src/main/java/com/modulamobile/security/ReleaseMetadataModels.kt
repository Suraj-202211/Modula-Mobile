package com.modulamobile.security

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.nio.charset.StandardCharsets

/**
 * Security-critical payload of the release metadata envelope.
 * Binds the binary APK, signing identity, package name, version, and validity window.
 */
@Serializable
data class ReleaseMetadataPayload(
    @SerialName("schema_version")
    val schemaVersion: Int = 1,

    @SerialName("release_id")
    val releaseId: String,

    @SerialName("package_id")
    val packageId: String,

    @SerialName("version_name")
    val versionName: String,

    @SerialName("version_code")
    val versionCode: Int,

    @SerialName("release_channel")
    val releaseChannel: String,

    @SerialName("apk_sha256")
    val apkSha256: String,

    @SerialName("apk_signer_fingerprint")
    val apkSignerFingerprint: String,

    @SerialName("min_supported_version_code")
    val minSupportedVersionCode: Int = 1,

    @SerialName("creation_timestamp")
    val creationTimestamp: Long,

    @SerialName("expiration_timestamp")
    val expirationTimestamp: Long,

    @SerialName("patch_manifest_digest")
    val patchManifestDigest: String? = null
) {
    /**
     * Produces a deterministic canonical UTF-8 byte representation for cryptographic signing and verification.
     * Prevents JSON key ordering or whitespace malleability attacks.
     */
    fun toCanonicalBytes(): ByteArray {
        val canonicalString = buildString {
            append("schema_version=").append(schemaVersion).append("\n")
            append("release_id=").append(releaseId.trim()).append("\n")
            append("package_id=").append(packageId.trim()).append("\n")
            append("version_name=").append(versionName.trim()).append("\n")
            append("version_code=").append(versionCode).append("\n")
            append("release_channel=").append(releaseChannel.trim().lowercase()).append("\n")
            append("apk_sha256=").append(apkSha256.trim().lowercase()).append("\n")
            append("apk_signer_fingerprint=").append(apkSignerFingerprint.trim().lowercase()).append("\n")
            append("min_supported_version_code=").append(minSupportedVersionCode).append("\n")
            append("creation_timestamp=").append(creationTimestamp).append("\n")
            append("expiration_timestamp=").append(expirationTimestamp).append("\n")
            append("patch_manifest_digest=").append((patchManifestDigest?.trim()?.lowercase()) ?: "none")
        }
        return canonicalString.toByteArray(StandardCharsets.UTF_8)
    }
}

/**
 * Authenticated release metadata envelope containing payload, algorithm identifier, and digital signature.
 */
@Serializable
data class SignedReleaseMetadata(
    @SerialName("payload")
    val payload: ReleaseMetadataPayload,

    @SerialName("algorithm")
    val algorithm: String,

    @SerialName("signature")
    val signature: String,

    @SerialName("key_id")
    val keyId: String
)

