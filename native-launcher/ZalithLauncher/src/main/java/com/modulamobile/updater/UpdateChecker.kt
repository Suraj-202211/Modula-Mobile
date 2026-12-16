package com.modulamobile.updater

import android.content.Context
import android.os.Build
import android.os.StatFs
import android.util.Log
import com.movtery.zalithlauncher.BuildConfig
import com.movtery.zalithlauncher.upgrade.RemoteData
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.retry
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UpdateChecker private constructor(
    private val httpClient: HttpClient,
    private val context: Context?,
    private val releaseUrl: String,
    private val patchesUrl: String,
    private val checkTimeoutMs: Long,
    private val installedVersionProvider: () -> Pair<Int, String>
) {
    @Inject
    constructor(
        httpClient: HttpClient,
        @ApplicationContext context: Context
    ) : this(
        httpClient = httpClient,
        context = context,
        releaseUrl = UpdateConfig.LATEST_RELEASE_URL,
        patchesUrl = UpdateConfig.LATEST_PATCHES_URL,
        checkTimeoutMs = DEFAULT_CHECK_TIMEOUT_MS,
        installedVersionProvider = {
            getInstalledVersionCode(context) to getInstalledVersionName(context)
        }
    )

    internal constructor(
        httpClient: HttpClient,
        releaseUrl: String,
        patchesUrl: String = "",
        checkTimeoutMs: Long = DEFAULT_CHECK_TIMEOUT_MS,
        installedVersionCode: Int,
        installedVersionName: String
    ) : this(
        httpClient = httpClient,
        context = null,
        releaseUrl = releaseUrl,
        patchesUrl = patchesUrl,
        checkTimeoutMs = checkTimeoutMs,
        installedVersionProvider = { installedVersionCode to installedVersionName }
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = false
    }

    /**
     * Fetches and validates the latest release metadata and compares it against the installed build.
     */
    suspend fun checkForUpdate(): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val (installedVersionCode, installedVersionName) = installedVersionProvider()
            Log.d(TAG, "[UPDATE] Starting update check (installed=$installedVersionName/$installedVersionCode)")

            try {
                withTimeout(checkTimeoutMs) {
                    val response = getWithOtaPolicy(
                        url = releaseUrl,
                        requestTimeoutMs = checkTimeoutMs,
                        socketTimeoutMs = SOCKET_TIMEOUT_MS
                    )

                    val statusCode = response.status.value
                    Log.d(TAG, "[UPDATE] Release metadata HTTP status: $statusCode")
                    if (!response.status.isSuccess()) {
                        Log.e(TAG, "[UPDATE] HTTP $statusCode while fetching release metadata")
                        return@withTimeout UpdateCheckResult.HttpError(
                            statusCode = statusCode,
                            message = "Update server returned HTTP $statusCode."
                        )
                    }

                    val jsonString = response.bodyAsText()
                    if (jsonString.isBlank()) {
                        Log.e(TAG, "[UPDATE] Empty release metadata body")
                        return@withTimeout UpdateCheckResult.InvalidMetadata(
                            message = "Update server returned an empty metadata response."
                        )
                    }

                    val remoteData = try {
                        json.decodeFromString<RemoteData>(jsonString)
                    } catch (e: SerializationException) {
                        Log.e(TAG, "[UPDATE] Failed to parse release metadata: ${e.message}")
                        return@withTimeout UpdateCheckResult.InvalidMetadata(
                            message = "Invalid update metadata format.",
                            cause = e
                        )
                    } catch (e: IllegalArgumentException) {
                        Log.e(TAG, "[UPDATE] Invalid release metadata structure: ${e.message}")
                        return@withTimeout UpdateCheckResult.InvalidMetadata(
                            message = "Invalid update metadata structure.",
                            cause = e
                        )
                    }

                    val validationError = validateReleaseMetadata(remoteData)
                    if (validationError != null) {
                        Log.e(TAG, "[UPDATE] Release metadata validation failed: $validationError")
                        return@withTimeout UpdateCheckResult.InvalidMetadata(message = validationError)
                    }

                    val file = selectPreferredFile(remoteData.files)!!

                    Log.d(TAG, "[UPDATE] Installed package: ${context?.packageName ?: "test"}")
                    Log.d("OTA", "[OTA] Installed versionCode: $installedVersionCode")
                    Log.d("OTA", "[OTA] Installed versionName: $installedVersionName")
                    Log.d("OTA", "[OTA] Remote versionCode: ${remoteData.code}")
                    Log.d("OTA", "[OTA] Remote versionName: ${remoteData.version}")
                    Log.d(TAG, "[UPDATE] Comparing remoteVersionCode=${remoteData.code} with installedVersionCode=$installedVersionCode")

                    val isUpdateAvailable = remoteData.code > installedVersionCode
                    Log.d("OTA", "[OTA] Update available: $isUpdateAvailable")

                    if (!isUpdateAvailable) {
                        Log.d(TAG, "[UPDATE] Update check result: UP_TO_DATE")
                        return@withTimeout UpdateCheckResult.UpToDate(
                            installedVersionCode = installedVersionCode,
                            installedVersionName = installedVersionName,
                            remoteVersionCode = remoteData.code,
                            remoteVersionName = remoteData.version
                        )
                    }

                    val patchesList = resolvePatches(remoteData)
                    val updateInfo = UpdateInfo(
                        versionCode = remoteData.code,
                        versionName = remoteData.version,
                        releaseNotes = remoteData.defaultBody.markdown
                            .lines()
                            .filter { it.isNotBlank() },
                        mandatory = false,
                        apkUrl = file.uri.trim(),
                        apkSizeBytes = file.size,
                        apkSha256 = file.apkSha256!!.trim(),
                        releaseDate = remoteData.createdAt,
                        patchUrl = file.patchUri,
                        patchSizeBytes = file.patchSize,
                        patchSha256 = file.patchSha256,
                        patchFromVersionCode = file.patchForVersionCode ?: file.patchForVersionCodeLegacy,
                        patchToVersionCode = file.patchToVersionCode ?: remoteData.code,
                        patchFromSha256 = file.patchFromSha256,
                        patchToSha256 = file.patchToSha256 ?: file.apkSha256?.trim(),
                        patches = patchesList
                    )

                    Log.d(TAG, "[UPDATE] Update check result: UPDATE_AVAILABLE (${updateInfo.versionName})")
                    UpdateCheckResult.UpdateAvailable(
                        info = updateInfo,
                        installedVersionCode = installedVersionCode,
                        installedVersionName = installedVersionName
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "[UPDATE] Update check timed out after ${checkTimeoutMs}ms")
                UpdateCheckResult.NetworkError(
                    message = "Update check timed out. Check your internet connection and try again.",
                    cause = e
                )
            } catch (e: CancellationException) {
                Log.d(TAG, "[UPDATE] Update check cancelled")
                throw e
            } catch (e: HttpRequestTimeoutException) {
                Log.e(TAG, "[UPDATE] HTTP request timed out: ${e.message}")
                UpdateCheckResult.NetworkError(
                    message = "Update request timed out. Check your internet connection and try again.",
                    cause = e
                )
            } catch (e: IOException) {
                Log.e(TAG, "[UPDATE] Network error during update check: ${e.message}")
                UpdateCheckResult.NetworkError(
                    message = "Unable to reach update server. Check your internet connection.",
                    cause = e
                )
            } catch (e: Exception) {
                Log.e(TAG, "[UPDATE] Unexpected error during update check: ${e.message}", e)
                UpdateCheckResult.NetworkError(
                    message = e.message?.takeIf { it.isNotBlank() } ?: "Update check failed unexpectedly.",
                    cause = e
                )
            }
        }

    private suspend fun getWithOtaPolicy(
        url: String,
        requestTimeoutMs: Long,
        socketTimeoutMs: Long
    ): HttpResponse = httpClient.get(url) {
        if (httpClient.pluginOrNull(HttpTimeout) != null) {
            timeout {
                connectTimeoutMillis = CONNECT_TIMEOUT_MS
                requestTimeoutMillis = requestTimeoutMs
                socketTimeoutMillis = socketTimeoutMs
            }
        }
        if (httpClient.pluginOrNull(HttpRequestRetry) != null) {
            retry {
                retryOnServerErrors(maxRetries = 1)
                retryOnException(maxRetries = 1, retryOnTimeout = false)
                constantDelay(millis = 1_000)
            }
        }
    }

    private suspend fun resolvePatches(remoteData: RemoteData): List<PatchEntry> {
        if (!remoteData.patchIndex?.patches.isNullOrEmpty()) {
            Log.d(TAG, "[UPDATE] Using embedded patch_index with ${remoteData.patchIndex?.patches?.size} patches")
            return remoteData.patchIndex!!.patches
        }
        if (patchesUrl.isBlank()) {
            return emptyList()
        }
        return try {
            val patchResp = getWithOtaPolicy(
                url = patchesUrl,
                requestTimeoutMs = PATCH_INDEX_TIMEOUT_MS,
                socketTimeoutMs = PATCH_INDEX_TIMEOUT_MS
            )
            if (patchResp.status.isSuccess()) {
                val patchJsonStr = patchResp.bodyAsText()
                json.decodeFromString<PatchIndex>(patchJsonStr).patches
            } else {
                Log.d(TAG, "[UPDATE] patches.json returned HTTP ${patchResp.status.value}")
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "[UPDATE] patches.json not available: ${e.message}")
            emptyList()
        }
    }

    fun calculateRequiredStorage(payload: DownloadPayload, fullApkSize: Long): Long {
        val stagingOverhead = fullApkSize + (32L * 1024 * 1024)
        return when (payload) {
            is DownloadPayload.FullApk -> fullApkSize + (64L * 1024 * 1024)
            is DownloadPayload.Patch -> payload.sizeBytes + stagingOverhead
            is DownloadPayload.PatchChain -> (payload.patches.maxOfOrNull { it.patchSizeBytes } ?: 0L) + stagingOverhead
        }
    }

    fun hasEnoughStorage(requiredBytes: Long): Boolean {
        val ctx = requireNotNull(context) { "Context required for storage checks" }
        val stat = StatFs(ctx.filesDir.path)
        val available = stat.availableBlocksLong * stat.blockSizeLong
        return available > requiredBytes
    }

    fun hasEnoughStorageForPayload(payload: DownloadPayload, fullApkSize: Long): Boolean {
        return hasEnoughStorage(calculateRequiredStorage(payload, fullApkSize))
    }

    fun canInstallPackages(): Boolean {
        val ctx = requireNotNull(context) { "Context required for install permission checks" }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.packageManager.canRequestPackageInstalls()
        } else true
    }

    companion object {
        private const val TAG = "UpdateChecker"
        const val DEFAULT_CHECK_TIMEOUT_MS = 20_000L
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val SOCKET_TIMEOUT_MS = 15_000L
        private const val PATCH_INDEX_TIMEOUT_MS = 10_000L
        private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

        internal fun selectPreferredFile(files: List<RemoteData.RemoteFile>): RemoteData.RemoteFile? {
            return files.firstOrNull { it.arch == RemoteData.RemoteFile.Arch.ALL }
        }

        internal fun validateReleaseMetadata(remoteData: RemoteData): String? {
            if (remoteData.code <= 0) {
                return "Invalid remote version code: ${remoteData.code}."
            }
            if (remoteData.version.isBlank()) {
                return "Remote version name is missing."
            }
            if (remoteData.files.isEmpty()) {
                return "Release metadata does not list any APK files."
            }
            val file = selectPreferredFile(remoteData.files)
                ?: return "Release metadata does not contain a universal (arch=all) APK."
            val url = file.uri.trim()
            if (url.isBlank() || (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true))) {
                return "Release metadata contains an invalid APK URL."
            }
            if (file.size <= 0L) {
                return "Release metadata contains an invalid APK size (${file.size})."
            }
            val sha256 = file.apkSha256?.trim().orEmpty()
            if (!SHA256_REGEX.matches(sha256)) {
                return "Release metadata is missing a valid APK SHA-256 checksum."
            }
            return null
        }

        fun getInstalledVersionCode(context: Context): Int {
            return try {
                val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode.toInt()
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode
                }
            } catch (e: Exception) {
                BuildConfig.VERSION_CODE
            }
        }

        fun getInstalledVersionName(context: Context): String {
            return try {
                val pkgInfo = context.packageManager.getPackageInfo(context.packageName, 0)
                pkgInfo.versionName ?: BuildConfig.VERSION_NAME
            } catch (e: Exception) {
                BuildConfig.VERSION_NAME
            }
        }
    }
}
