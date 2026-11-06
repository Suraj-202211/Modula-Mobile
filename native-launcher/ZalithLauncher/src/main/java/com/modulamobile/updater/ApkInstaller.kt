package com.modulamobile.updater

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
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
        const val TAG = "OTA-INSTALL"
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val PREFS_NAME = "modula_installer_state"
        private const val KEY_PENDING_VERSION_CODE = "pending_install_version_code"
        private const val KEY_PENDING_VERSION_NAME = "pending_install_version_name"
        private const val KEY_PENDING_APK_PATH = "pending_install_apk_path"

        val KNOWN_INSTALLER_PACKAGES = listOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller",
            "com.coloros.packageinstaller",
            "com.oppo.packageinstaller",
            "com.vivo.packageinstaller",
            "com.transsion.packageinstaller",
            "com.huawei.android.packageinstaller"
        )

        fun createPackageInstallIntent(apkUri: Uri, installerPackage: String? = null): Intent {
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = android.content.ClipData.newRawUri("APK update", apkUri)
                if (installerPackage != null) {
                    setPackage(installerPackage)
                }
            }
        }

        fun isUpdateArtifactUri(uri: Uri?, mimeType: String? = null): Boolean {
            if (uri == null) return false
            val uriStr = uri.toString().lowercase()
            val authority = uri.authority.orEmpty().lowercase()
            if (authority.contains("update.provider") || uriStr.contains("update.provider")) return true

            val type = mimeType.orEmpty().lowercase()
            if (type == "application/vnd.android.package-archive" || type.contains("package-archive")) return true

            // Clean query string and fragment
            val cleanUri = uriStr.substringBefore('?').substringBefore('#')
            if (cleanUri.endsWith(".apk") || cleanUri.endsWith(".patch") ||
                cleanUri.contains(".apk/") || cleanUri.contains(".patch/")) {
                return true
            }

            val path = uri.path.orEmpty().lowercase()
            val cleanPath = path.substringBefore('?').substringBefore('#')
            if (cleanPath.endsWith(".apk") || cleanPath.endsWith(".patch")) {
                return true
            }

            val lastSegment = uri.lastPathSegment.orEmpty().lowercase()
            if (lastSegment.endsWith(".apk") || lastSegment.endsWith(".patch")) {
                return true
            }

            return false
        }

        fun isSafeInstallerTarget(targetPackage: String, selfPackageName: String): Boolean {
            if (targetPackage.isBlank()) return false
            if (targetPackage.equals(selfPackageName, ignoreCase = true) ||
                targetPackage.startsWith("com.modulamobile.", ignoreCase = true) ||
                targetPackage.startsWith("com.movtery.", ignoreCase = true)) {
                return false
            }
            return targetPackage.contains("packageinstaller", ignoreCase = true) ||
                   targetPackage in KNOWN_INSTALLER_PACKAGES
        }

        fun resolveInstallerPackage(
            packageManager: PackageManager,
            intent: Intent,
            selfPackageName: String,
            knownPackages: List<String> = KNOWN_INSTALLER_PACKAGES
        ): String? {
            // 1. Discover handlers via package manager query, strictly excluding self package
            try {
                val resolveInfos = packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                val safeCandidates = resolveInfos
                    .map { it.activityInfo }
                    .filter { isSafeInstallerTarget(it.packageName, selfPackageName) }

                // 1a. Prefer verified matching system installer from known packages
                val systemKnown = safeCandidates.firstOrNull { info ->
                    val isSystem = (info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                    isSystem && (info.packageName in knownPackages || info.packageName.contains("packageinstaller", ignoreCase = true))
                }
                if (systemKnown != null) {
                    return systemKnown.packageName
                }

                // 1b. Any system app that matches the intent
                val anySystem = safeCandidates.firstOrNull { info ->
                    (info.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                }
                if (anySystem != null) {
                    return anySystem.packageName
                }

                // 1c. Any verified matching safe candidate
                val anyMatching = safeCandidates.firstOrNull()
                if (anyMatching != null) {
                    return anyMatching.packageName
                }
            } catch (e: Exception) {
                Log.w(TAG, "[$TAG] Error querying intent activities: ${e.message}")
            }

            // 2. Query handlers for ACTION_INSTALL_PACKAGE
            try {
                val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                    setDataAndType(intent.data, APK_MIME_TYPE)
                }
                val installResolves = packageManager.queryIntentActivities(installIntent, PackageManager.MATCH_DEFAULT_ONLY)
                val safeInstallCandidate = installResolves
                    .map { it.activityInfo }
                    .firstOrNull { isSafeInstallerTarget(it.packageName, selfPackageName) }
                if (safeInstallCandidate != null) {
                    return safeInstallCandidate.packageName
                }
            } catch (e: Exception) {
                Log.w(TAG, "[$TAG] Error querying ACTION_INSTALL_PACKAGE: ${e.message}")
            }

            // 3. Direct package presence verification for known package installers (system only)
            for (pkg in knownPackages) {
                if (!isSafeInstallerTarget(pkg, selfPackageName)) continue
                try {
                    val appInfo = packageManager.getApplicationInfo(pkg, 0)
                    if ((appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) {
                        return pkg
                    }
                } catch (_: Exception) {
                    // Not installed on this OEM ROM, check next
                }
            }

            return null
        }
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
        val fileSize = apkFile.length()
        Log.d(TAG, "[$TAG] INSTALL STAGE = BEGIN: path=${apkFile.absolutePath}, size=$fileSize bytes, targetCode=$targetVersionCode, targetName=$targetVersionName")

        if (apkFile.name.endsWith(".patch", ignoreCase = true)) {
            Log.e(TAG, "[$TAG] INSTALL STAGE = REJECTED: Cannot install a delta .patch file (${apkFile.name}). Only verified reconstructed APK files are installable.")
            return
        }

        if (!apkFile.name.endsWith(".apk", ignoreCase = true)) {
            Log.e(TAG, "[$TAG] INSTALL STAGE = REJECTED: Target file is not an APK: ${apkFile.name}")
            return
        }

        if (!apkFile.isFile || !apkFile.canRead() || fileSize <= 0L) {
            Log.e(TAG, "[$TAG] INSTALL STAGE = REJECTED: APK file missing, empty, or unreadable: ${apkFile.absolutePath}")
            return
        }

        // Validate package metadata if feasible
        val archiveInfo = try {
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } catch (e: Exception) {
            Log.w(TAG, "[$TAG] Failed reading packageArchiveInfo: ${e.message}")
            null
        }

        val filePackageName = archiveInfo?.packageName.orEmpty()
        val fileVersionCode = if (archiveInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.versionCode
            }
        } else -1
        Log.d(TAG, "[$TAG] INSTALL STAGE = METADATA: filePackage=$filePackageName, fileCode=$fileVersionCode, targetCode=$targetVersionCode")

        if (targetVersionCode > 0 && archiveInfo != null && fileVersionCode != targetVersionCode) {
            Log.e(TAG, "[$TAG] INSTALL STAGE = REJECTED: APK metadata mismatch: target=$targetVersionCode, file=$fileVersionCode")
            return
        }

        // Persist pending-install state (unchanged)
        prefs.edit()
            .putInt(KEY_PENDING_VERSION_CODE, targetVersionCode)
            .putString(KEY_PENDING_VERSION_NAME, targetVersionName)
            .putString(KEY_PENDING_APK_PATH, apkFile.absolutePath)
            .apply()

        val authority = "${context.packageName}.update.provider"
        val apkUri = FileProvider.getUriForFile(context, authority, apkFile)
        Log.d(TAG, "[$TAG] INSTALL STAGE = URI_CREATED: uri=$apkUri, authority=$authority")

        val intent = createPackageInstallIntent(apkUri)

        val installerPkg = resolveInstallerPackage(
            packageManager = context.packageManager,
            intent = intent,
            selfPackageName = context.packageName
        )
        Log.d(TAG, "[$TAG] INSTALL STAGE = RESOLVED_INSTALLER: installerPackage=$installerPkg")

        if (installerPkg != null) {
            intent.setPackage(installerPkg)

            try {
                context.grantUriPermission(
                    installerPkg,
                    apkUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                Log.d(TAG, "[$TAG] INSTALL STAGE = URI_PERMISSION_GRANTED to $installerPkg")
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "[$TAG] Failed to grant URI permission to $installerPkg: ${e.message}"
                )
            }

            try {
                context.startActivity(intent)
                Log.d(TAG, "[$TAG] INSTALL STAGE = LAUNCHED: Package installer started (targetPkg=$installerPkg)")
                return
            } catch (e: Exception) {
                Log.e(TAG, "[$TAG] Failed to start pinned installer: ${e.message}")
            }
        }

        // Fallback: use Android's ACTION_INSTALL_PACKAGE, strictly pinned to verified installer
        if (installerPkg != null) {
            val fallback = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = android.content.ClipData.newRawUri("APK update", apkUri)
                setPackage(installerPkg)
            }

            try {
                context.grantUriPermission(installerPkg, apkUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(fallback)
                Log.d(TAG, "[$TAG] INSTALL STAGE = LAUNCHED: Fallback pinned INSTALL_PACKAGE intent launched (target=$installerPkg)")
                return
            } catch (e: Exception) {
                Log.e(TAG, "[$TAG] Unable to launch Android package installer: ${e.message}")
            }
        }

        // Under no circumstances do we launch an unpinned intent that could resolve back to self
        Log.e(TAG, "[$TAG] INSTALL STAGE = FAILED: Refusing to launch unpinned intent: no safe external package installer resolved on device")
        throw android.content.ActivityNotFoundException("No verified external package installer found on device.")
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
