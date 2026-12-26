package com.modulamobile.updater

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
enum class ReleaseChannel(val id: String) {
    @SerialName("stable")
    STABLE("stable"),
    @SerialName("beta")
    BETA("beta"),
    @SerialName("nightly")
    NIGHTLY("nightly");

    companion object {
        fun fromString(value: String?): ReleaseChannel {
            return entries.firstOrNull { it.id.equals(value, ignoreCase = true) } ?: STABLE
        }
    }
}

enum class OtaErrorCode(val code: String, val userMessage: String) {
    NO_NETWORK("NO_NETWORK", "No internet connection."),
    HTTP_ERROR("HTTP_ERROR", "Failed to communicate with update server."),
    METADATA_INVALID("METADATA_INVALID", "Invalid update metadata received."),
    PATCH_NOT_FOUND("PATCH_NOT_FOUND", "Patch asset not found on server."),
    SOURCE_HASH_MISMATCH("SOURCE_HASH_MISMATCH", "Installed app hash does not match patch source."),
    PATCH_HASH_MISMATCH("PATCH_HASH_MISMATCH", "Downloaded patch integrity verification failed."),
    BSPATCH_FAILED("BSPATCH_FAILED", "Failed to apply delta patch."),
    INTERMEDIATE_HASH_MISMATCH("INTERMEDIATE_HASH_MISMATCH", "Intermediate update step hash mismatch."),
    FINAL_HASH_MISMATCH("FINAL_HASH_MISMATCH", "Target APK integrity verification failed."),
    SIGNATURE_MISMATCH("SIGNATURE_MISMATCH", "Target APK signature does not match installed application."),
    INSUFFICIENT_STORAGE("INSUFFICIENT_STORAGE", "Insufficient storage space to download or process update."),
    INSTALL_PERMISSION_REQUIRED("INSTALL_PERMISSION_REQUIRED", "Permission required to install unknown applications."),
    PATCH_STREAM_FAILED("PATCH_STREAM_FAILED", "Failed while streaming delta patch."),
    SESSION_STAGING_FAILED("SESSION_STAGING_FAILED", "Failed while staging update in Android PackageInstaller."),
    INSTALL_FAILED("INSTALL_FAILED", "Package installer reported failure or was cancelled."),
    VERSION_MISMATCH("VERSION_MISMATCH", "Target version does not match installed outcome.")
}

@Serializable
data class PatchEntry(
    @SerialName("fromVersionCode")
    val fromVersionCode: Long,
    @SerialName("toVersionCode")
    val toVersionCode: Long,
    @SerialName("patchUrl")
    val patchUrl: String,
    @SerialName("patchSizeBytes")
    val patchSizeBytes: Long,
    @SerialName("patchSha256")
    val patchSha256: String,
    @SerialName("sourceSha256")
    val sourceSha256: String,
    @SerialName("targetSha256")
    val targetSha256: String
)

@Serializable
data class PatchIndex(
    @SerialName("schemaVersion")
    val schemaVersion: Int = 1,
    @SerialName("patches")
    val patches: List<PatchEntry> = emptyList()
)

@Serializable
data class UpdateInfo(
    @SerialName("versionCode")
    val versionCode: Long,
    @SerialName("versionName")
    val versionName: String,
    @SerialName("releaseNotes")
    val releaseNotes: List<String>,
    @SerialName("mandatory")
    val mandatory: Boolean = false,
    @SerialName("channel")
    val channel: String = "stable",
    @SerialName("apkUrl")
    val apkUrl: String,
    @SerialName("apkSizeBytes")
    val apkSizeBytes: Long,
    @SerialName("apkSha256")
    val apkSha256: String,
    @SerialName("releaseDate")
    val releaseDate: String = "",
    @SerialName("patchUrl")
    val patchUrl: String? = null,
    @SerialName("patchSizeBytes")
    val patchSizeBytes: Long? = null,
    @SerialName("patchSha256")
    val patchSha256: String? = null,
    @SerialName("patchFromVersionCode")
    val patchFromVersionCode: Long? = null,
    @SerialName("patchToVersionCode")
    val patchToVersionCode: Long? = null,
    @SerialName("patchFromSha256")
    val patchFromSha256: String? = null,
    @SerialName("patchToSha256")
    val patchToSha256: String? = null,
    @SerialName("patches")
    val patches: List<PatchEntry> = emptyList()
)

sealed class DownloadPayload {
    abstract val url: String
    abstract val sizeBytes: Long
    abstract val sha256: String

    data class Patch(
        override val url: String,
        override val sizeBytes: Long,
        override val sha256: String,
        val sourceVersionCode: Long,
        val targetVersionCode: Long = 0L,
        val sourceSha256: String,
        val targetSha256: String = ""
    ) : DownloadPayload()

    data class PatchChain(
        val patches: List<PatchEntry>,
        override val sizeBytes: Long = patches.sumOf { it.patchSizeBytes },
        override val url: String = patches.firstOrNull()?.patchUrl ?: "",
        override val sha256: String = patches.lastOrNull()?.targetSha256 ?: "",
        val targetVersionCode: Long = patches.lastOrNull()?.toVersionCode ?: 0L
    ) : DownloadPayload()

    data class FullApk(
        override val url: String,
        override val sizeBytes: Long,
        override val sha256: String,
        val targetVersionCode: Long = 0L
    ) : DownloadPayload()
}

// GitHub API response for file content
@Serializable
data class GitHubFileContent(
    val name: String,
    val content: String,  // base64 encoded
    val encoding: String,
    @SerialName("download_url")
    val downloadUrl: String? = null
)

data class PostInstallNotification(
    val isSuccess: Boolean,
    val title: String,
    val message: String
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(
        val info: UpdateInfo,
        val installedVersionCode: Long,
        val installedVersionName: String
    ) : UpdateCheckResult()

    data class UpToDate(
        val installedVersionCode: Long,
        val installedVersionName: String,
        val remoteVersionCode: Long,
        val remoteVersionName: String
    ) : UpdateCheckResult()

    data class NetworkError(
        val message: String,
        val cause: Throwable? = null
    ) : UpdateCheckResult()

    data class HttpError(
        val statusCode: Int,
        val message: String
    ) : UpdateCheckResult()

    data class InvalidMetadata(
        val message: String,
        val cause: Throwable? = null
    ) : UpdateCheckResult()
}

sealed class UpdateState {
    object Idle : UpdateState()
    object Checking : UpdateState()
    object UpToDate : UpdateState()
    data class Available(
        val info: UpdateInfo
    ) : UpdateState()
    data class CheckFailed(
        val message: String,
        val errorCode: OtaErrorCode,
        val isManual: Boolean
    ) : UpdateState()
    data class Downloading(
        val info: UpdateInfo,
        val progress: Float,
        val downloadedMb: Float,
        val totalMb: Float,
        val speedMbps: Float,
        val currentStep: Int = 1,
        val totalSteps: Int = 1
    ) : UpdateState()
    data class Applying(
        val info: UpdateInfo,
        val statusMessage: String = "Applying update...",
        val currentStep: Int = 1,
        val totalSteps: Int = 1
    ) : UpdateState()
    data class Processing(
        val info: UpdateInfo,
        val statusMessage: String = "Applying update...",
        val currentStep: Int = 1,
        val totalSteps: Int = 1
    ) : UpdateState()
    data class Verifying(
        val info: UpdateInfo,
        val statusMessage: String = "Verifying update...",
        val currentStep: Int = 1,
        val totalSteps: Int = 1
    ) : UpdateState()
    data class ReadyToInstall(
        val info: UpdateInfo,
        val apkFile: File
    ) : UpdateState()
    data class Installing(
        val info: UpdateInfo
    ) : UpdateState()
    data class Success(
        val installedVersionCode: Long
    ) : UpdateState()
    data class Failed(
        val info: UpdateInfo?,
        val message: String,
        val errorCode: OtaErrorCode? = null
    ) : UpdateState()
}
