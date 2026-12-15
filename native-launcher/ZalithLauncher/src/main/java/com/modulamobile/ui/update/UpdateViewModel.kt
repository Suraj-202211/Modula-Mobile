package com.modulamobile.ui.update

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.modulamobile.network.RemoteConfig
import com.modulamobile.network.RemoteConfigManager
import com.modulamobile.updater.ApkDownloader
import com.modulamobile.updater.ApkInstaller
import com.modulamobile.updater.DownloadPayload
import com.modulamobile.updater.InstallResultBus
import com.modulamobile.updater.InstallResultEvent
import com.modulamobile.updater.OtaErrorCode
import com.modulamobile.updater.PayloadSelector
import com.modulamobile.updater.PendingInstallResult
import com.modulamobile.updater.UpdateChecker
import com.modulamobile.updater.UpdateConfig
import com.modulamobile.updater.UpdateInfo
import com.modulamobile.updater.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val checker: UpdateChecker,
    private val downloader: ApkDownloader,
    private val installer: ApkInstaller,
    private val dataStore: DataStore<Preferences>,
    private val remoteConfigManager: RemoteConfigManager,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()

    private val _isBannerDismissed = MutableStateFlow(false)
    val isBannerDismissed = _isBannerDismissed.asStateFlow()

    private val _resolvedPayload = MutableStateFlow<DownloadPayload?>(null)
    val resolvedPayload: StateFlow<DownloadPayload?> = _resolvedPayload.asStateFlow()

    private var downloadJob: Job? = null
    private var lastCheckTime = 0L

    val remoteConfig: StateFlow<RemoteConfig> = remoteConfigManager.config

    val targetVersionKey = intPreferencesKey("target_update_version")

    init {
        // Detect pending installation outcome upon ViewModel / Application startup
        viewModelScope.launch {
            when (val result = installer.checkPendingInstallResult()) {
                is PendingInstallResult.Success -> {
                    Log.d("OTA-INSTALL", "[OTA-INSTALL] Confirmed successful installation of version code ${result.installedVersionCode}")
                    _state.value = UpdateState.Success(result.installedVersionCode)
                }
                is PendingInstallResult.Failed -> {
                    Log.d("OTA-INSTALL", "[OTA-INSTALL] Installation not completed. Target: ${result.targetVersionCode}, Installed: ${result.installedVersionCode}")
                    _state.value = UpdateState.Failed(null, "App update cancelled or failed to install.", OtaErrorCode.INSTALL_FAILED)
                }
                is PendingInstallResult.None -> {
                    // Check fallback DataStore entry if present
                    val targetVersion = dataStore.data.first()[targetVersionKey] ?: 0
                    if (targetVersion > 0) {
                        val currentCode = UpdateChecker.getInstalledVersionCode(context)
                        if (currentCode >= targetVersion) {
                            _state.value = UpdateState.Success(currentCode)
                        } else {
                            _state.value = UpdateState.Failed(null, "App update cancelled or failed to install.", OtaErrorCode.INSTALL_FAILED)
                        }
                        dataStore.edit { it.remove(targetVersionKey) }
                    }
                }
            }
        }

        // Observe live PackageInstaller results from InstallResultReceiver
        viewModelScope.launch {
            InstallResultBus.events.collect { event ->
                when (event) {
                    is InstallResultEvent.PendingUserAction -> {
                        Log.d("OTA-INSTALL", "[OTA-INSTALL] Awaiting user confirmation for session ${event.sessionId}")
                    }
                    is InstallResultEvent.Success -> {
                        Log.d("OTA-INSTALL", "[OTA-INSTALL] Live install success: versionCode=${event.installedVersionCode}")
                        InstallResultBus.clearReplay()
                        _state.value = UpdateState.Success(event.installedVersionCode)
                    }
                    is InstallResultEvent.Failed -> {
                        Log.e("OTA-INSTALL", "[OTA-INSTALL] Live install failed: ${event.message}")
                        InstallResultBus.clearReplay()
                        _state.value = UpdateState.Failed(null, event.message, event.errorCode)
                    }
                }
            }
        }
    }

    fun checkSilently(force: Boolean = false) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (!force && now - lastCheckTime < 10 * 60 * 1000L) {
                return@launch
            }
            lastCheckTime = now

            try {
                remoteConfigManager.fetchConfig()
            } catch (_: Exception) {}

            try {
                // Clear any legacy skip setting
                dataStore.edit { prefs ->
                    prefs.remove(intPreferencesKey("skipped_version"))
                }

                val info = checker.checkForUpdate()

                if (info != null) {
                    val currentVersion = UpdateChecker.getInstalledVersionCode(context)
                    if (info.versionCode > currentVersion) {
                        val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            PayloadSelector.selectPayload(context, info)
                        }
                        _resolvedPayload.value = payload
                        _isBannerDismissed.value = false
                        _state.value = UpdateState.Available(info)
                    } else {
                        // Already up to date, ensure no update banner is shown
                        _resolvedPayload.value = null
                        _state.value = UpdateState.UpToDate
                    }
                }
            } catch (e: Exception) {
                Log.d("OTA", "[OTA] Silent update check error: ${e.message}")
            }
        }
    }

    fun checkManually() {
        viewModelScope.launch {
            _state.value = UpdateState.Checking
            _isBannerDismissed.value = false
            lastCheckTime = System.currentTimeMillis()
            val info = checker.checkForUpdate()
            val currentVersion = UpdateChecker.getInstalledVersionCode(context)
            if (info != null && info.versionCode > currentVersion) {
                val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    PayloadSelector.selectPayload(context, info)
                }
                _resolvedPayload.value = payload
                _state.value = UpdateState.Available(info)
            } else {
                _resolvedPayload.value = null
                _state.value = UpdateState.UpToDate
            }
        }
    }

    private suspend fun downloadWithPayload(
        info: UpdateInfo,
        payload: DownloadPayload
    ): File {
        val totalSteps = if (payload is DownloadPayload.PatchChain) payload.patches.size else 1
        _state.value = UpdateState.Downloading(
            info = info,
            progress = 0f,
            downloadedMb = 0f,
            totalMb = payload.sizeBytes / 1024f / 1024f,
            speedMbps = 0f,
            currentStep = 1,
            totalSteps = totalSteps
        )

        if (payload is DownloadPayload.Patch) {
            return downloader.downloadAndVerifyPatchOnly(
                info = info,
                payload = payload,
                onProgress = { progress, dMb, tMb, speed, step, steps ->
                    _state.value = UpdateState.Downloading(
                        info = info,
                        progress = progress,
                        downloadedMb = dMb,
                        totalMb = tMb,
                        speedMbps = speed,
                        currentStep = step,
                        totalSteps = steps
                    )
                }
            )
        }

        return downloader.download(
            info = info,
            payload = payload,
            onStatus = { status, currentStep, steps ->
                when (status) {
                    "DOWNLOADING" -> {
                        // Progress reported via onProgress
                    }
                    "PROCESSING" -> {
                        val msg = if (steps > 1) "Applying update (Patch $currentStep of $steps)..." else "Applying update..."
                        _state.value = UpdateState.Processing(info, msg, currentStep, steps)
                    }
                    "VERIFYING" -> {
                        val msg = if (steps > 1) "Verifying patch $currentStep of $steps..." else "Verifying update..."
                        _state.value = UpdateState.Verifying(info, msg, currentStep, steps)
                    }
                    else -> {}
                }
            },
            onProgress = { progress, dlMb, totalMb, speed, currentStep, steps ->
                if (_state.value is UpdateState.Downloading) {
                    _state.value = UpdateState.Downloading(
                        info = info,
                        progress = progress,
                        downloadedMb = dlMb,
                        totalMb = totalMb,
                        speedMbps = speed,
                        currentStep = currentStep,
                        totalSteps = steps
                    )
                }
            }
        )
    }

    fun startDownload(info: UpdateInfo, forceFullApk: Boolean = false) {
        downloadJob = viewModelScope.launch {
            try {
                val initialPayload = if (forceFullApk) {
                    Log.d("OTA", "[OTA] User requested explicit FULL APK download")
                    DownloadPayload.FullApk(
                        url = info.apkUrl,
                        sizeBytes = info.apkSizeBytes,
                        sha256 = info.apkSha256,
                        targetVersionCode = info.versionCode
                    )
                } else {
                    PayloadSelector.selectPayload(context, info)
                }

                if (!forceFullApk && (info.patchSizeBytes ?: 0L) > 0 && initialPayload is DownloadPayload.FullApk && !UpdateConfig.ALLOW_AUTO_FULL_FALLBACK) {
                    val installedSha = context.applicationInfo?.sourceDir?.let { PayloadSelector.getOrCalculateInstalledSha256(it) }
                    val isShaMismatch = !info.patchFromSha256.isNullOrBlank() && !info.patchFromSha256.equals(installedSha, ignoreCase = true)
                    val failureMessage = if (isShaMismatch) {
                        "Delta patch cannot be applied to this custom/debug build (base APK checksum differs). Tap [FULL APK] to download the complete update."
                    } else {
                        "Delta patch is not applicable to the currently installed build. Tap [FULL APK] to download the complete update."
                    }
                    Log.w("OTA", "[OTA] Delta patch rejected: $failureMessage")
                    _state.value = UpdateState.Failed(
                        info,
                        failureMessage,
                        OtaErrorCode.SOURCE_HASH_MISMATCH
                    )
                    return@launch
                }

                if (!checker.hasEnoughStorageForPayload(initialPayload, info.apkSizeBytes)) {
                    val reqBytes = checker.calculateRequiredStorage(initialPayload, info.apkSizeBytes)
                    _state.value = UpdateState.Failed(
                        info,
                        "Not enough storage. Need approximately ${reqBytes / 1024 / 1024}MB free space.",
                        OtaErrorCode.INSUFFICIENT_STORAGE
                    )
                    return@launch
                }

                var activePayload: DownloadPayload = initialPayload
                val apkFile = try {
                    downloadWithPayload(info, initialPayload)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (UpdateConfig.ALLOW_AUTO_FULL_FALLBACK && initialPayload !is DownloadPayload.FullApk) {
                        Log.w("OTA", "[OTA] Delta update failed (${e.message}), falling back to Full APK as allowed by policy", e)
                        val fullApkPayload = DownloadPayload.FullApk(
                            url = info.apkUrl,
                            sizeBytes = info.apkSizeBytes,
                            sha256 = info.apkSha256,
                            targetVersionCode = info.versionCode
                        )
                        activePayload = fullApkPayload
                        downloadWithPayload(info, fullApkPayload)
                    } else {
                        // Do NOT silently download 200MB! Stop chain and show concise failure message.
                        Log.e("OTA", "[OTA] Update payload failed: ${e.message}", e)
                        throw e
                    }
                }

                _resolvedPayload.value = activePayload
                _state.value = UpdateState.ReadyToInstall(info, apkFile)

            } catch (e: CancellationException) {
                _state.value = UpdateState.Available(info)
            } catch (e: Exception) {
                val msg = e.message ?: "Update failed. Please try again."
                _state.value = UpdateState.Failed(info, msg)
            }
        }
    }

    fun install(apkFile: File, activity: Activity, targetVersionCode: Int, targetVersionName: String = "") {
        Log.d("OTA", "[OTA] User tapped INSTALL NOW: file=${apkFile.name}, size=${apkFile.length()} bytes, targetCode=$targetVersionCode, targetName=$targetVersionName")
        if (!checker.canInstallPackages()) {
            Log.d("OTA", "[OTA] REQUEST_INSTALL_PACKAGES permission not yet granted; requesting via settings")
            installer.requestInstallPermission(activity)
            return
        }
        viewModelScope.launch {
            val currentPayload = _resolvedPayload.value
            val isStreamingPatch = currentPayload is DownloadPayload.Patch && apkFile.name.endsWith(".patch", ignoreCase = true)
            if (!isStreamingPatch) {
                val gateDecision = com.modulamobile.security.ApkInstallGate.verifyBeforeInstall(
                    context = context,
                    apkFile = apkFile,
                    expectedVersionCode = targetVersionCode
                )
                if (gateDecision is com.modulamobile.security.TrustDecision.Rejected) {
                Log.e("OTA-INSTALL", "[OTA-INSTALL] Pre-install trust gate rejected APK: ${gateDecision.reason} - ${gateDecision.details}")
                _state.value = UpdateState.Failed(null, "Update rejected: ${gateDecision.details}")
                apkFile.delete()
                return@launch
                }
            }

            dataStore.edit { it[targetVersionKey] = targetVersionCode }
            val readyInfo = (_state.value as? UpdateState.ReadyToInstall)?.info
            if (readyInfo != null) {
                _state.value = UpdateState.Installing(readyInfo)
            }
            if (isStreamingPatch) {
                try {
                    val sourceFile = File(context.applicationInfo.sourceDir)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        installer.installFromPatchStream(
                            sourceApkFile = sourceFile,
                            patchFile = apkFile,
                            expectedTargetSha256 = currentPayload.targetSha256,
                            targetVersionCode = targetVersionCode,
                            targetVersionName = targetVersionName
                        )
                    }
                } catch (e: Exception) {
                    Log.e("OTA-INSTALL", "[OTA-INSTALL] Streaming patch install failed: ${e.message}", e)
                    _state.value = UpdateState.Failed(null, "Update failed: ${e.message}", OtaErrorCode.INSTALL_FAILED)
                } finally {
                    apkFile.delete()
                }
            } else {
                try {
                    installer.install(apkFile, targetVersionCode, targetVersionName)
                } catch (e: Exception) {
                    Log.e("OTA-INSTALL", "[OTA-INSTALL] Full APK install failed: ${e.message}", e)
                    _state.value = UpdateState.Failed(null, "Update failed: ${e.message}", OtaErrorCode.INSTALL_FAILED)
                }
            }
        }
    }

    fun cancelDownload(info: UpdateInfo) {
        downloadJob?.cancel()
        _state.value = UpdateState.Available(info)
    }

    fun dismissBanner() {
        _isBannerDismissed.value = true
    }

    fun skipVersion(versionCode: Int) {
        dismissBanner()
    }

    fun dismiss() {
        dismissBanner()
    }

    fun resetState() {
        _state.value = UpdateState.Idle
    }
}
