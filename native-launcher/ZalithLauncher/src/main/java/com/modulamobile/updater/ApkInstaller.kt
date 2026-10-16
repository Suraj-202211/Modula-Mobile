package com.modulamobile.updater

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed class PendingInstallResult {
    object None : PendingInstallResult()
    data class Success(val installedVersionCode: Int, val installedVersionName: String) : PendingInstallResult()
    data class Failed(val targetVersionCode: Int, val installedVersionCode: Int) : PendingInstallResult()
}

@Singleton
class ApkInstaller @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "OTA-INSTALL"
        private const val PREFS_NAME = "modula_installer_state"
        private const val KEY_PENDING_VERSION_CODE = "pending_install_version_code"
        private const val KEY_PENDING_VERSION_NAME = "pending_install_version_name"
        private const val KEY_PENDING_APK_PATH = "pending_install_apk_path"
    }

    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun requestInstallPermission(activity: Activity, requestCode: Int = 1001) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Log.d(TAG, "[$TAG] Requesting ACTION_MANAGE_UNKNOWN_APP_SOURCES permission")
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
            activity.startActivityForResult(intent, requestCode)
        }
    }

    fun install(apkFile: File, targetVersionCode: Int, targetVersionName: String = "") {
        Log.d(TAG, "[$TAG] Launching APK installation for ${apkFile.absolutePath} targeting versionCode=$targetVersionCode, versionName=$targetVersionName")

        if (!apkFile.exists()) {
            Log.e(TAG, "[$TAG] Cannot install APK: file does not exist: ${apkFile.absolutePath}")
            return
        }

        // Persist pending installation state before launching Intent
        prefs.edit()
            .putInt(KEY_PENDING_VERSION_CODE, targetVersionCode)
            .putString(KEY_PENDING_VERSION_NAME, targetVersionName)
            .putString(KEY_PENDING_APK_PATH, apkFile.absolutePath)
            .apply()

        val authority = "${context.packageName}.update.provider"
        val apkUri = FileProvider.getUriForFile(context, authority, apkFile)

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val resolveActivities = context.packageManager.queryIntentActivities(intent, 0)
        val installerPackage = resolveActivities
            .map { it.activityInfo.packageName }
            .firstOrNull { it != context.packageName && (it.contains("packageinstaller") || it == "com.google.android.packageinstaller" || it == "com.android.packageinstaller") }
            ?: resolveActivities.map { it.activityInfo.packageName }.firstOrNull { it != context.packageName }

        if (installerPackage != null) {
            intent.setPackage(installerPackage)
        }

        context.startActivity(intent)
        Log.d(TAG, "[$TAG] Package installer ACTION_VIEW intent launched (targetPkg=$installerPackage)")
    }

    /**
     * Checks if a previous install was initiated and evaluates its outcome using dynamic PackageManager version.
     */
    fun checkPendingInstallResult(): PendingInstallResult {
        val targetVersionCode = prefs.getInt(KEY_PENDING_VERSION_CODE, 0)
        if (targetVersionCode <= 0) {
            return PendingInstallResult.None
        }

        val targetVersionName = prefs.getString(KEY_PENDING_VERSION_NAME, "") ?: ""
        val installedVersionCode = UpdateChecker.getInstalledVersionCode(context)
        val installedVersionName = UpdateChecker.getInstalledVersionName(context)

        Log.d(TAG, "[$TAG] Checking pending install: targetCode=$targetVersionCode, installedCode=$installedVersionCode")

        // Clear pending install state
        val pendingApkPath = prefs.getString(KEY_PENDING_APK_PATH, null)
        prefs.edit().clear().apply()

        return if (installedVersionCode >= targetVersionCode) {
            Log.d(TAG, "[$TAG] Installation SUCCESS detected: installed $installedVersionCode >= target $targetVersionCode")
            cleanupUpdatesDir(pendingApkPath)
            PendingInstallResult.Success(installedVersionCode, installedVersionName)
        } else {
            Log.d(TAG, "[$TAG] Installation FAILED or CANCELLED: installed $installedVersionCode < target $targetVersionCode")
            PendingInstallResult.Failed(targetVersionCode, installedVersionCode)
        }
    }

    fun cleanupUpdatesDir(pendingApkPath: String? = null) {
        try {
            val updateDir = File(context.filesDir, "updates")
            if (updateDir.exists()) {
                updateDir.listFiles()?.forEach { file ->
                    if (file.name.endsWith(".patch") || file.name.endsWith(".tmp") || file.name.startsWith("temp_")) {
                        file.delete()
                    }
                }
            }
            if (pendingApkPath != null) {
                val apk = File(pendingApkPath)
                if (apk.exists()) apk.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "[$TAG] Error during update directory cleanup: ${e.message}")
        }
    }
}
