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

        var session: android.content.pm.PackageInstaller.Session? = null
        try {
            val packageInstaller = context.packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply {
                setAppPackageName(context.packageName)
            }
            val sessionId = packageInstaller.createSession(params)
            session = packageInstaller.openSession(sessionId)
            Log.d(TAG, "[$TAG] INSTALL STAGE = SESSION_CREATED: sessionId=$sessionId, size=$fileSize")

            session.openWrite("base.apk", 0, fileSize).use { out ->
                apkFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
                session.fsync(out)
            }
            Log.d(TAG, "[$TAG] INSTALL STAGE = SESSION_WRITTEN: sessionId=$sessionId")

            val action = "${context.packageName}.OTA_INSTALL_RESULT.$sessionId"
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val status = intent.getIntExtra(
                        android.content.pm.PackageInstaller.EXTRA_STATUS,
                        android.content.pm.PackageInstaller.STATUS_FAILURE
                    )
                    val message = intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE)
                    when (status) {
                        android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION")
                            val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            if (confirmIntent != null) {
                                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                try {
                                    ctx.startActivity(confirmIntent)
                                    Log.d(TAG, "[$TAG] INSTALL STAGE = USER_CONFIRMATION_LAUNCHED: sessionId=$sessionId")
                                } catch (e: Exception) {
                                    Log.e(TAG, "[$TAG] Failed to launch user confirmation: ${e.message}")
                                    try { ctx.unregisterReceiver(this) } catch (_: Exception) {}
                                }
                            }
                        }
                        android.content.pm.PackageInstaller.STATUS_SUCCESS -> {
                            Log.d(TAG, "[$TAG] INSTALL STAGE = SESSION_SUCCESS: sessionId=$sessionId")
                            try { ctx.unregisterReceiver(this) } catch (_: Exception) {}
                        }
                        else -> {
                            Log.e(TAG, "[$TAG] INSTALL STAGE = SESSION_FAILED: sessionId=$sessionId, status=$status, msg=$message")
                            try { ctx.unregisterReceiver(this) } catch (_: Exception) {}
                        }
                    }
                }
            }

            val filter = android.content.IntentFilter(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }

            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = android.app.PendingIntent.getBroadcast(
                context,
                sessionId,
                Intent(action).setPackage(context.packageName),
                piFlags
            )

            // Delete temporary APK only after successful session write & verification, immediately before commit
            if (apkFile.exists() && apkFile.delete()) {
                Log.d(TAG, "[$TAG] INSTALL STAGE = TEMP_APK_DELETED: ${apkFile.name}")
            }

            session.commit(pendingIntent.intentSender)
            Log.d(TAG, "[$TAG] INSTALL STAGE = SESSION_COMMITTED: sessionId=$sessionId")
            return
        } catch (e: Exception) {
            Log.e(TAG, "[$TAG] INSTALL STAGE = SESSION_ERROR: ${e.message}", e)
            try { session?.abandon() } catch (_: Exception) {}
            return
        } finally {
            try { session?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Streams a bsdiff patch directly into a PackageInstaller.Session via a ParcelFileDescriptor pipe,
     * verifies the staged APK SHA-256 via session.openRead(), and commits without creating a
     * temporary full APK file in app-private storage.
     */
    fun installFromPatchStream(
        sourceApkFile: File,
        patchFile: File,
        expectedTargetSha256: String,
        targetVersionCode: Int,
        targetVersionName: String = ""
    ) {
        if (!sourceApkFile.isFile || !sourceApkFile.canRead()) {
            throw java.io.IOException("Source APK missing or unreadable: ${sourceApkFile.absolutePath}")
        }
        if (!patchFile.isFile || !patchFile.canRead() || patchFile.length() <= 0L) {
            throw java.io.IOException("Patch file missing or empty: ${patchFile.absolutePath}")
        }

        prefs.edit()
            .putInt(KEY_PENDING_VERSION_CODE, targetVersionCode)
            .putString(KEY_PENDING_VERSION_NAME, targetVersionName)
            .remove(KEY_PENDING_APK_PATH)
            .apply()

        var session: android.content.pm.PackageInstaller.Session? = null
        try {
            val packageInstaller = context.packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply {
                setAppPackageName(context.packageName)
            }
            val sessionId = packageInstaller.createSession(params)
            session = packageInstaller.openSession(sessionId)
            Log.d(TAG, "[$TAG] STREAM STAGE = SESSION_CREATED: sessionId=$sessionId")

            val pipe = android.os.ParcelFileDescriptor.createPipe()
            val pipeRead = pipe[0]
            val pipeWrite = pipe[1]

            var patchResult = -1
            var patchError: Throwable? = null
            val producer = Thread {
                try {
                    patchResult = com.movtery.zalithlauncher.upgrade.BsPatch.applyPatchToFd(
                        sourceApkFile.absolutePath,
                        pipeWrite.fd,
                        patchFile.absolutePath
                    )
                } catch (t: Throwable) {
                    patchError = t
                } finally {
                    try { pipeWrite.close() } catch (_: Exception) {}
                }
            }.apply { start() }

            try {
                session.openWrite("base.apk", 0, -1).use { out ->
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(pipeRead).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                    session.fsync(out)
                }
            } finally {
                try { pipeRead.close() } catch (_: Exception) {}
            }

            producer.join()
            if (patchError != null) {
                throw java.io.IOException("Streaming bsdiff failed: ${patchError?.message}", patchError)
            }
            if (patchResult != 0) {
                throw java.io.IOException("Streaming bsdiff returned non-zero code: $patchResult")
            }
            Log.d(TAG, "[$TAG] STREAM STAGE = SESSION_WRITTEN: sessionId=$sessionId")

            // Verify staged APK SHA-256 via session.openRead() before commit
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            session.openRead("base.apk").use { stagedIn ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = stagedIn.read(buf)
                    if (n <= 0) break
                    digest.update(buf, 0, n)
                }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedTargetSha256.isBlank() || !actualSha.equals(expectedTargetSha256, ignoreCase = true)) {
                throw SecurityException("Staged APK SHA-256 mismatch: expected=$expectedTargetSha256, actual=$actualSha")
            }
            Log.d(TAG, "[$TAG] STREAM STAGE = SHA256_VERIFIED: $actualSha")

            val action = "${context.packageName}.OTA_INSTALL_RESULT.$sessionId"
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val status = intent.getIntExtra(
                        android.content.pm.PackageInstaller.EXTRA_STATUS,
                        android.content.pm.PackageInstaller.STATUS_FAILURE
                    )
                    val message = intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE)
                    when (status) {
                        android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            @Suppress("DEPRECATION")
                            val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            if (confirmIntent != null) {
                                confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                try {
                                    ctx.startActivity(confirmIntent)
                                } catch (e: Exception) {
                                    Log.e(TAG, "[$TAG] Failed to launch user confirmation: ${e.message}")
                                    try { ctx.unregisterReceiver(this) } catch (_: Exception) {}
                                }
                            }
                        }
                        android.content.pm.PackageInstaller.STATUS_SUCCESS -> {
                            Log.d(TAG, "[$TAG] STREAM STAGE = SESSION_SUCCESS: sessionId=$sessionId")
                            try { ctx.unregisterReceiver(this) } catch (_: Exception) {}
                        }
                        else -> {
                            Log.e(TAG, "[$TAG] STREAM STAGE = SESSION_FAILED: sessionId=$sessionId, status=$status, msg=$message")
                            try { ctx.unregisterReceiver(this) } catch (_: Exception) {}
                        }
                    }
                }
            }

            val filter = android.content.IntentFilter(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }

            val piFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_MUTABLE
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = android.app.PendingIntent.getBroadcast(
                context,
                sessionId,
                Intent(action).setPackage(context.packageName),
                piFlags
            )

            session.commit(pendingIntent.intentSender)
            Log.d(TAG, "[$TAG] STREAM STAGE = SESSION_COMMITTED: sessionId=$sessionId")
        } catch (e: Exception) {
            Log.e(TAG, "[$TAG] STREAM STAGE = SESSION_ERROR: ${e.message}", e)
            try { session?.abandon() } catch (_: Exception) {}
            throw e
        } finally {
            try { session?.close() } catch (_: Exception) {}
        }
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
