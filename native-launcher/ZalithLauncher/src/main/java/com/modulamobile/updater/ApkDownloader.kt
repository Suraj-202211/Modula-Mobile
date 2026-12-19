package com.modulamobile.updater

import android.content.Context
import android.util.Log
import com.movtery.zalithlauncher.BuildConfig
import com.movtery.zalithlauncher.upgrade.BsPatch
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import io.ktor.client.plugins.timeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ApkDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: HttpClient
) {
    companion object {
        private const val TAG = "OTA"
    }

    suspend fun download(
        info: UpdateInfo,
        payload: DownloadPayload = PayloadSelector.selectPayload(context, info),
        onStatus: (status: String, currentStep: Int, totalSteps: Int) -> Unit = { _, _, _ -> },
        onProgress: (progress: Float, downloadedMb: Float, totalMb: Float, speedMbps: Float, currentStep: Int, totalSteps: Int) -> Unit
    ): File = withContext(Dispatchers.IO) {

        val updateDir = File(context.filesDir, "updates")
        updateDir.mkdirs()

        // Clean previous stale temporary files before starting
        cleanTemporaryFiles(updateDir)

        try {
            return@withContext when (payload) {
                is DownloadPayload.FullApk -> processFullApk(payload, info, updateDir, onStatus, onProgress)
                is DownloadPayload.Patch -> processSinglePatch(payload, info, updateDir, onStatus, onProgress)
                is DownloadPayload.PatchChain -> processPatchChain(payload, info, updateDir, onStatus, onProgress)
            }
        } catch (e: Exception) {
            Log.e("OTA-PATCH", "[OTA-PATCH] Download/Processing failed: ${e.message}", e)
            cleanTemporaryFiles(updateDir)
            throw e
        }
    }

    private suspend fun processFullApk(
        payload: DownloadPayload.FullApk,
        info: UpdateInfo,
        updateDir: File,
        onStatus: (status: String, currentStep: Int, totalSteps: Int) -> Unit,
        onProgress: (progress: Float, downloadedMb: Float, totalMb: Float, speedMbps: Float, currentStep: Int, totalSteps: Int) -> Unit
    ): File {
        val downloadFile = File(updateDir, "ModulaMobile-${info.versionName}.apk")
        if (downloadFile.exists()) downloadFile.delete()

        Log.d(TAG, "[OTA] FULL APK DOWNLOAD START: ${payload.url} (${payload.sizeBytes} bytes)")
        onStatus("DOWNLOADING", 1, 1)

        downloadFileContentAtomic(payload.url, downloadFile, payload.sizeBytes) { downloaded, total, speed ->
            val p = if (total > 0) downloaded.toFloat() / total.toFloat() else 0f
            onProgress(p, downloaded / 1024f / 1024f, total / 1024f / 1024f, speed, 1, 1)
        }

        Log.d(TAG, "[OTA] Full APK download complete: ${downloadFile.length()} bytes")
        onStatus("VERIFYING", 1, 1)
        
        Log.d("OTA-VERIFY", "[OTA-VERIFY] Verifying Full APK SHA-256")
        val actualSha = calculateSha256(downloadFile) ?: ""
        if (!actualSha.equals(payload.sha256, ignoreCase = true)) {
            Log.e("OTA-VERIFY", "[OTA-VERIFY] Full APK SHA mismatch: expected ${payload.sha256}, actual $actualSha")
            downloadFile.delete()
            throw IOException("Full APK SHA-256 verification failed (expected: ${payload.sha256}, actual: $actualSha)")
        }

        Log.d("OTA-VERIFY", "[OTA-VERIFY] Verifying Full APK signature")
        if (!SignatureVerifier.verifySignatures(context, downloadFile, payload.sha256)) {
            Log.e("OTA-VERIFY", "[OTA-VERIFY] Full APK signing certificate verification failed")
            downloadFile.delete()
            throw IOException("Full APK signing certificate verification failed")
        }

        Log.d(TAG, "[OTA] Full APK verification SUCCESS")
        return downloadFile
    }

    private suspend fun processSinglePatch(
        payload: DownloadPayload.Patch,
        info: UpdateInfo,
        updateDir: File,
        onStatus: (status: String, currentStep: Int, totalSteps: Int) -> Unit,
        onProgress: (progress: Float, downloadedMb: Float, totalMb: Float, speedMbps: Float, currentStep: Int, totalSteps: Int) -> Unit
    ): File {
        val patchFile = File(updateDir, "ModulaMobile-${info.versionName}.patch")
        if (patchFile.exists()) patchFile.delete()

        Log.d("OTA-PATCH", "[OTA-PATCH] DIRECT PATCH DOWNLOAD START: ${payload.url} (${payload.sizeBytes} bytes)")
        onStatus("DOWNLOADING", 1, 1)

        downloadFileContentAtomic(payload.url, patchFile, payload.sizeBytes) { downloaded, total, speed ->
            val p = if (total > 0) downloaded.toFloat() / total.toFloat() else 0f
            onProgress(p, downloaded / 1024f / 1024f, total / 1024f / 1024f, speed, 1, 1)
        }

        val sourceDir = context.applicationInfo?.sourceDir
            ?: throw IOException("Installed application sourceDir is not accessible")
        val currentApkFile = File(sourceDir)
        val expectedSourceSha = info.patchFromSha256 ?: payload.sourceSha256
        val expectedTargetSha = info.patchToSha256 ?: info.apkSha256

        return applyPatchAndVerify(
            sourceApkFile = currentApkFile,
            patchFile = patchFile,
            expectedSourceVersionCode = payload.sourceVersionCode,
            expectedSourceSha = expectedSourceSha,
            expectedPatchSha = payload.sha256,
            expectedTargetSha = expectedTargetSha,
            updateDir = updateDir,
            targetApkName = "ModulaMobile-${info.versionName}.apk",
            currentStep = 1,
            totalSteps = 1,
            onStatus = onStatus,
            verifySignature = true
        )
    }

    /**
     * Downloads and SHA-256 verifies a direct delta patch without reconstructing a full APK on disk.
     */
    suspend fun downloadAndVerifyPatchOnly(
        info: UpdateInfo,
        payload: DownloadPayload.Patch,
        onProgress: (Float, Float, Float, Float, Int, Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val updateDir = File(context.filesDir, "updates").apply { mkdirs() }
        val patchFile = File(updateDir, "ModulaMobile-${info.versionName}.patch")
        if (patchFile.exists()) patchFile.delete()

        downloadFileContentAtomic(payload.url, patchFile, payload.sizeBytes) { downloaded, total, speed ->
            val p = if (total > 0) downloaded.toFloat() / total.toFloat() else 0f
            onProgress(p, downloaded / 1024f / 1024f, total / 1024f / 1024f, speed, 1, 1)
        }

        val actualPatchSha = calculateSha256(patchFile)
        if (!actualPatchSha.equals(payload.sha256, ignoreCase = true)) {
            patchFile.delete()
            throw SecurityException("Patch SHA-256 mismatch: expected=${payload.sha256}, actual=$actualPatchSha")
        }
        patchFile
    }

    private suspend fun processPatchChain(
        payload: DownloadPayload.PatchChain,
        info: UpdateInfo,
        updateDir: File,
        onStatus: (status: String, currentStep: Int, totalSteps: Int) -> Unit,
        onProgress: (progress: Float, downloadedMb: Float, totalMb: Float, speedMbps: Float, currentStep: Int, totalSteps: Int) -> Unit
    ): File {
        val totalPatches = payload.patches.size
        Log.d("OTA-CHAIN", "[OTA-CHAIN] PATCH CHAIN START: $totalPatches patches, total size: ${payload.sizeBytes} bytes")
        
        val sourceDir = context.applicationInfo?.sourceDir
            ?: throw IOException("Installed application sourceDir is not accessible")
        var currentApkFile = File(sourceDir)
        var totalDownloadedBytes = 0L
        val totalChainBytes = payload.sizeBytes
        val finalApkName = "ModulaMobile-${info.versionName}.apk"

        for ((index, patchEntry) in payload.patches.withIndex()) {
            val stepNumber = index + 1
            val isLast = index == payload.patches.lastIndex
            val stepName = "patch_${patchEntry.fromVersionCode}_to_${patchEntry.toVersionCode}"
            val patchFile = File(updateDir, "$stepName.patch")
            if (patchFile.exists()) patchFile.delete()

            Log.d("OTA-CHAIN", "[OTA-CHAIN] Step $stepNumber/$totalPatches: Downloading patch ${patchEntry.fromVersionCode}->${patchEntry.toVersionCode} (${patchEntry.patchSizeBytes} bytes)")
            onStatus("DOWNLOADING", stepNumber, totalPatches)

            downloadFileContentAtomic(patchEntry.patchUrl, patchFile, patchEntry.patchSizeBytes) { downloaded, _, speed ->
                val currentTotalDownloaded = totalDownloadedBytes + downloaded
                val p = if (totalChainBytes > 0) currentTotalDownloaded.toFloat() / totalChainBytes.toFloat() else 0f
                onProgress(p, currentTotalDownloaded / 1024f / 1024f, totalChainBytes / 1024f / 1024f, speed, stepNumber, totalPatches)
            }
            totalDownloadedBytes += patchEntry.patchSizeBytes

            val targetApkName = if (isLast) finalApkName else "temp_apk_${patchEntry.toVersionCode}.apk"

            val newApkFile = applyPatchAndVerify(
                sourceApkFile = currentApkFile,
                patchFile = patchFile,
                expectedSourceVersionCode = patchEntry.fromVersionCode,
                expectedSourceSha = patchEntry.sourceSha256,
                expectedPatchSha = patchEntry.patchSha256,
                expectedTargetSha = patchEntry.targetSha256,
                updateDir = updateDir,
                targetApkName = targetApkName,
                currentStep = stepNumber,
                totalSteps = totalPatches,
                onStatus = onStatus,
                verifySignature = isLast // Verify signature only on the final reconstructed APK
            )

            // Safely delete intermediate APK (never delete the installed source APK itself)
            if (index > 0 && currentApkFile.exists() && currentApkFile.absolutePath != sourceDir) {
                currentApkFile.delete()
                Log.d("OTA-CHAIN", "[OTA-CHAIN] Cleaned intermediate APK: ${currentApkFile.name}")
            }
            currentApkFile = newApkFile
        }

        Log.d("OTA-CHAIN", "[OTA-CHAIN] PATCH CHAIN COMPLETED SUCCESSFULLY: ${currentApkFile.absolutePath}")
        return currentApkFile
    }

    private suspend fun applyPatchAndVerify(
        sourceApkFile: File,
        patchFile: File,
        expectedSourceVersionCode: Long,
        expectedSourceSha: String,
        expectedPatchSha: String,
        expectedTargetSha: String,
        updateDir: File,
        targetApkName: String,
        currentStep: Int,
        totalSteps: Int,
        onStatus: (status: String, currentStep: Int, totalSteps: Int) -> Unit,
        verifySignature: Boolean = true
    ): File {
        val installedSourceDir = context.applicationInfo?.sourceDir
        val installedSourceSha256 = calculateSha256(sourceApkFile) ?: ""
        val actualPatchSha256 = calculateSha256(patchFile) ?: ""

        Log.d("OTA-PATCH", "[OTA-PATCH] ===== STEP $currentStep/$totalSteps: PATCH PROCESSING =====")
        Log.d("OTA-PATCH", "[OTA-PATCH] Source APK: ${sourceApkFile.absolutePath}")
        Log.d("OTA-PATCH", "[OTA-PATCH] Source APK SHA256 actual: $installedSourceSha256 (Expected: $expectedSourceSha)")
        Log.d("OTA-PATCH", "[OTA-PATCH] Patch: ${patchFile.absolutePath}")
        Log.d("OTA-PATCH", "[OTA-PATCH] Patch SHA256 actual: $actualPatchSha256 (Expected: $expectedPatchSha)")

        // Version check on the initial installed APK
        if (sourceApkFile.absolutePath == installedSourceDir) {
            val installedVersionCode = UpdateChecker.getInstalledVersionCode(context)
            if (expectedSourceVersionCode != installedVersionCode) {
                Log.e("OTA-PATCH", "[OTA-PATCH] FAILURE STAGE = VERSION_CHAIN (Step $currentStep/$totalSteps: installed is $installedVersionCode, patch requires $expectedSourceVersionCode)")
                patchFile.delete()
                throw IOException("FAILURE STAGE = VERSION_CHAIN: installed is $installedVersionCode, patch requires $expectedSourceVersionCode")
            }
        }

        // Verify source SHA continuity
        if (!installedSourceSha256.equals(expectedSourceSha, ignoreCase = true)) {
            Log.e("OTA-PATCH", "[OTA-PATCH] FAILURE STAGE = SOURCE_HASH_MISMATCH (Step $currentStep/$totalSteps: source SHA $installedSourceSha256 != expected $expectedSourceSha)")
            patchFile.delete()
            throw IOException("FAILURE STAGE = SOURCE_HASH_MISMATCH: expected $expectedSourceSha, actual $installedSourceSha256")
        }

        // Verify patch SHA
        val patchShaMatch = actualPatchSha256.equals(expectedPatchSha, ignoreCase = true)
        if (!patchShaMatch) {
            Log.e("OTA-PATCH", "[OTA-PATCH] FAILURE STAGE = PATCH_HASH_MISMATCH (Step $currentStep/$totalSteps: expected $expectedPatchSha, actual $actualPatchSha256)")
            patchFile.delete()
            throw IOException("FAILURE STAGE = PATCH_HASH_MISMATCH: expected $expectedPatchSha, actual $actualPatchSha256")
        }

        val targetApkFile = File(updateDir, targetApkName)
        if (targetApkFile.exists()) targetApkFile.delete()

        onStatus("PROCESSING", currentStep, totalSteps)
        Log.d("OTA-PATCH", "[OTA-PATCH] Starting BsPatch.applyPatch(source=${sourceApkFile.name}, target=$targetApkName, patch=${patchFile.name})")

        val result = BsPatch.applyPatch(sourceApkFile.absolutePath, targetApkFile.absolutePath, patchFile.absolutePath)
        // Clean downloaded patch file immediately after bspatch completes
        patchFile.delete()

        Log.d("OTA-PATCH", "[OTA-PATCH] BsPatch result code = $result")

        if (result != 0) {
            Log.e("OTA-PATCH", "[OTA-PATCH] FAILURE STAGE = BSPATCH_FAILED (Step $currentStep/$totalSteps: code $result)")
            if (targetApkFile.exists()) targetApkFile.delete()
            throw IOException("FAILURE STAGE = BSPATCH_FAILED: code $result")
        }

        if (!targetApkFile.exists() || targetApkFile.length() == 0L) {
            Log.e("OTA-PATCH", "[OTA-PATCH] FAILURE STAGE = BSPATCH_FAILED (Step $currentStep/$totalSteps: output APK missing or empty)")
            throw IOException("FAILURE STAGE = BSPATCH_FAILED: output APK missing or empty")
        }

        onStatus("VERIFYING", currentStep, totalSteps)
        val actualTargetSha256 = calculateSha256(targetApkFile) ?: ""
        Log.d("OTA-PATCH", "[OTA-PATCH] Output APK SHA256 actual = $actualTargetSha256 (Expected: $expectedTargetSha)")

        val targetShaMatch = actualTargetSha256.equals(expectedTargetSha, ignoreCase = true)
        if (!targetShaMatch) {
            val stage = if (verifySignature) "FINAL_HASH_MISMATCH" else "INTERMEDIATE_HASH_MISMATCH"
            Log.e("OTA-PATCH", "[OTA-PATCH] FAILURE STAGE = $stage (Step $currentStep/$totalSteps: expected $expectedTargetSha, actual $actualTargetSha256)")
            targetApkFile.delete()
            throw IOException("FAILURE STAGE = $stage: expected $expectedTargetSha, actual $actualTargetSha256")
        }

        if (verifySignature) {
            Log.d("OTA-VERIFY", "[OTA-VERIFY] Final APK signature verification starting")
            val sigMatch = SignatureVerifier.verifySignatures(context, targetApkFile, expectedTargetSha)
            Log.d("OTA-VERIFY", "[OTA-VERIFY] Signature verification result = $sigMatch")

            if (!sigMatch) {
                Log.e("OTA-VERIFY", "[OTA-VERIFY] FAILURE STAGE = SIGNATURE_MISMATCH")
                targetApkFile.delete()
                throw IOException("FAILURE STAGE = SIGNATURE_MISMATCH")
            }
        }

        Log.d("OTA-PATCH", "[OTA-PATCH] Step $currentStep/$totalSteps SUCCESS: ${targetApkFile.name}")
        return targetApkFile
    }

    private suspend fun downloadFileContentAtomic(
        url: String,
        targetFile: File,
        totalBytes: Long,
        onProgress: (downloaded: Long, total: Long, speedMbps: Float) -> Unit
    ) {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        if (tempFile.exists()) tempFile.delete()

        try {
            httpClient.prepareGet(url) {
                header("User-Agent", "ModulaMobile/${BuildConfig.VERSION_NAME}")
                timeout {
                    requestTimeoutMillis = null
                    socketTimeoutMillis = 120_000
                }
            }.execute { response ->
                if (!response.status.isSuccess()) {
                    throw IOException("Download failed: HTTP ${response.status.value}")
                }

                var downloadedBytes = 0L
                var lastTime = System.currentTimeMillis()
                var lastBytes = 0L

                FileOutputStream(tempFile).use { output ->
                    val channel = response.bodyAsChannel()
                    val buffer = ByteArray(8192)
                    while (!channel.isClosedForRead) {
                        val read = channel.readAvailable(buffer, 0, buffer.size)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        val now = System.currentTimeMillis()
                        if (now - lastTime >= 200) {
                            val elapsed = (now - lastTime).toFloat() / 1000f
                            val speed = if (elapsed > 0f) ((downloadedBytes - lastBytes).toFloat() / 1024f / 1024f) / elapsed else 0f
                            onProgress(downloadedBytes, totalBytes, speed)
                            lastTime = now
                            lastBytes = downloadedBytes
                        }
                    }
                }
                onProgress(downloadedBytes, totalBytes, 0f)
            }

            // Verify non-empty before committing
            if (!tempFile.exists() || tempFile.length() == 0L) {
                throw IOException("Download resulted in missing or empty payload")
            }

            // Atomic rename to final target file
            if (targetFile.exists()) targetFile.delete()
            val renamed = tempFile.renameTo(targetFile)
            if (!renamed) {
                // Fallback copy if renameTo fails across file systems
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Exception) {
            if (tempFile.exists()) tempFile.delete()
            throw e
        }
    }

    private fun cleanTemporaryFiles(updateDir: File) {
        try {
            updateDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".tmp") || file.name.endsWith(".patch") || file.name.startsWith("temp_")) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "[OTA] Error cleaning temp files: ${e.message}")
        }
    }

    suspend fun verifySha256(file: File, expected: String): Boolean = withContext(Dispatchers.IO) {
        val actual = calculateSha256(file) ?: return@withContext false
        actual.equals(expected, ignoreCase = true)
    }

    fun calculateSha256(file: File): String? {
        if (!file.exists()) return null
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { fis ->
                val buffer = ByteArray(65536)
                var bytesRead: Int
                while (fis.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to calculate SHA-256 for ${file.absolutePath}", e)
            null
        }
    }
}
