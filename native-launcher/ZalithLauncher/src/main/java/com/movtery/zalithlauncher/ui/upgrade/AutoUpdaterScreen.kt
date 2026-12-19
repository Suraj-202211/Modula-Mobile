package com.movtery.zalithlauncher.ui.upgrade

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.upgrade.BsPatch
import com.movtery.zalithlauncher.upgrade.RemoteData
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import io.ktor.utils.io.jvm.javaio.*

@Composable
fun AutoUpdaterScreen(
    data: RemoteData,
    file: RemoteData.RemoteFile,
    onDismissRequest: () -> Unit
) {
    var statusText by remember { mutableStateOf("Preparing update...") }
    var progress by remember { mutableFloatStateOf(0f) }
    var hasError by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(file) {
        withContext(Dispatchers.IO) {
            try {
                val info = com.modulamobile.updater.UpdateInfo(
                    versionCode = data.code,
                    versionName = data.version,
                    releaseNotes = emptyList(),
                    mandatory = false,
                    apkUrl = file.uri,
                    apkSizeBytes = file.size,
                    apkSha256 = file.apkSha256 ?: "",
                    patchUrl = file.patchUri,
                    patchSizeBytes = file.patchSize,
                    patchSha256 = file.patchSha256,
                    patchFromVersionCode = file.patchForVersionCode ?: file.patchForVersionCodeLegacy,
                    patchToVersionCode = file.patchToVersionCode ?: data.code,
                    patchFromSha256 = file.patchFromSha256,
                    patchToSha256 = file.patchToSha256 ?: file.apkSha256
                )
                
                var payload = com.modulamobile.updater.PayloadSelector.selectPayload(context, info)
                var isFallback = false

                suspend fun doDownloadAndInstall(currentPayload: com.modulamobile.updater.DownloadPayload) {
                    val usePatch = currentPayload is com.modulamobile.updater.DownloadPayload.Patch
                    statusText = if (usePatch) "Downloading patch..." else "Downloading update..."
                    progress = 0f
                    
                    val connection = java.net.URL(currentPayload.url).openConnection()
                    val contentLength = currentPayload.sizeBytes
                    
                    val cacheDir = context.cacheDir
                    val downloadFile = File(cacheDir, if (usePatch) "update.patch" else "update.apk")
                    if (downloadFile.exists()) downloadFile.delete()
                    
                    connection.getInputStream().use { input ->
                        downloadFile.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            var bytesRead = input.read(buffer)
                            var bytesCopied = 0L
                            while (bytesRead != -1) {
                                output.write(buffer, 0, bytesRead)
                                bytesCopied += bytesRead
                                if (contentLength > 0) {
                                    progress = bytesCopied.toFloat() / contentLength.toFloat()
                                }
                                bytesRead = input.read(buffer)
                            }
                        }
                    }

                    if (usePatch) {
                        statusText = "Verifying patch integrity..."
                        if (!verifySha256(downloadFile, currentPayload.sha256)) {
                            throw Exception("Patch SHA-256 verification failed")
                        }
                        android.util.Log.d("UPDATE", "[UPDATE] Patch SHA-256 verified")
                    }
                    
                    val finalApkFile = if (usePatch) {
                        statusText = "Applying patch... (this may take a moment)"
                        android.util.Log.d("UPDATE", "[UPDATE] Applying bspatch")
                        progress = 0f
                        val currentApkPath = context.applicationInfo.sourceDir
                        val patchedApk = File(cacheDir, "patched_update.apk")
                        if (patchedApk.exists()) patchedApk.delete()
                        
                        val result = BsPatch.applyPatch(currentApkPath, patchedApk.absolutePath, downloadFile.absolutePath)
                        if (result != 0) {
                            throw Exception("Failed to apply bsdiff patch. Code: $result")
                        }
                        android.util.Log.d("UPDATE", "[UPDATE] bspatch completed")
                        if (!patchedApk.exists()) {
                            throw Exception("Output APK missing after bspatch")
                        }
                        patchedApk
                    } else {
                        downloadFile
                    }
                    
                    statusText = "Verifying APK integrity..."
                    val expectedApkSha256 = if (usePatch) info.apkSha256 else currentPayload.sha256
                    if (!verifySha256(finalApkFile, expectedApkSha256)) {
                        throw Exception("APK SHA-256 verification failed")
                    }
                    android.util.Log.d("UPDATE", "[UPDATE] Result APK SHA-256 verified")
                    
                    statusText = "Verifying signature..."
                    if (!com.modulamobile.updater.SignatureVerifier.verifySignatures(context, finalApkFile, expectedApkSha256)) {
                        throw Exception("Signing certificate mismatch")
                    }
                    android.util.Log.d("UPDATE", "[UPDATE] Signing certificate verified")
                    
                    val gateDecision = com.modulamobile.security.ApkInstallGate.verifyBeforeInstall(
                        context = context,
                        apkFile = finalApkFile,
                        expectedApkSha256 = expectedApkSha256,
                        expectedVersionCode = info.versionCode,
                        expectedVersionName = info.versionName.ifBlank { null }
                    )
                    if (gateDecision is com.modulamobile.security.TrustDecision.Rejected) {
                        android.util.Log.e("UPDATE", "[UPDATE] Pre-install trust gate rejected APK: ${gateDecision.reason} - ${gateDecision.details}")
                        finalApkFile.delete()
                        throw Exception("Update rejected: ${gateDecision.details}")
                    }

                    statusText = "Ready to install!"
                    android.util.Log.d("UPDATE", "[UPDATE] Ready to install")
                    installApk(context, finalApkFile)
                    onDismissRequest()
                }

                try {
                    doDownloadAndInstall(payload)
                } catch (e: Exception) {
                    android.util.Log.e("UPDATE", "Download/Install failed", e)
                    if (com.modulamobile.updater.UpdateConfig.ALLOW_AUTO_FULL_FALLBACK && payload is com.modulamobile.updater.DownloadPayload.Patch) {
                        android.util.Log.d("UPDATE", "[UPDATE] PATCH FAILED: ${e.message}")
                        android.util.Log.d("UPDATE", "[UPDATE] Explicit policy allows fallback to FULL APK")
                        
                        payload = com.modulamobile.updater.DownloadPayload.FullApk(
                            url = info.apkUrl,
                            sizeBytes = info.apkSizeBytes,
                            sha256 = info.apkSha256,
                            targetVersionCode = info.versionCode
                        )
                        doDownloadAndInstall(payload)
                    } else {
                        throw e
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                hasError = true
                statusText = "Error: ${e.message}"
            }
        }
    }

    Dialog(
        onDismissRequest = { if (hasError) onDismissRequest() },
        properties = DialogProperties(
            dismissOnBackPress = hasError, 
            dismissOnClickOutside = hasError,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(text = "Modula Mobile Update", style = MaterialTheme.typography.titleLarge)
                if (!hasError) {
                    if (progress > 0f && progress < 1f) {
                        CircularProgressIndicator(progress = { progress })
                    } else {
                        CircularProgressIndicator()
                    }
                }
                Text(text = statusText, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private fun installApk(context: Context, apkFile: File) {
    val authority = "${context.packageName}.update.provider"
    val uri = FileProvider.getUriForFile(context, authority, apkFile)
    val intent = com.modulamobile.updater.ApkInstaller.createPackageInstallIntent(uri)

    val installerPackage = com.modulamobile.updater.ApkInstaller.resolveInstallerPackage(
        packageManager = context.packageManager,
        intent = intent,
        selfPackageName = context.packageName
    )

    if (installerPackage != null) {
        intent.setPackage(installerPackage)
        try {
            context.grantUriPermission(
                installerPackage,
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {}
        context.startActivity(intent)
    } else {
        android.util.Log.e("UPDATE", "No verified external package installer found on device")
    }
}

private fun verifySha256(file: File, expectedHash: String?): Boolean {
    if (expectedHash.isNullOrBlank()) return false
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().use {
        val buffer = ByteArray(8192)
        var read = it.read(buffer)
        while (read != -1) {
            digest.update(buffer, 0, read)
            read = it.read(buffer)
        }
    }
    val hashBytes = digest.digest()
    val hashString = hashBytes.joinToString("") { "%02x".format(it) }
    return hashString.equals(expectedHash, ignoreCase = true)
}
