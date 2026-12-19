package com.modulamobile.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed class InstallResultEvent {
    data class PendingUserAction(val sessionId: Int) : InstallResultEvent()
    data class Success(val installedVersionCode: Long) : InstallResultEvent()
    data class Failed(val errorCode: OtaErrorCode, val message: String) : InstallResultEvent()
}

object InstallResultBus {
    private val _events = MutableSharedFlow<InstallResultEvent>(replay = 1, extraBufferCapacity = 4)
    val events: SharedFlow<InstallResultEvent> = _events.asSharedFlow()

    fun emit(event: InstallResultEvent) {
        _events.tryEmit(event)
    }

    fun clearReplay() {
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        _events.resetReplayCache()
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    companion object {
        const val TAG = "OTA-INSTALL"
        const val ACTION_INSTALL_RESULT = "com.modulamobile.updater.ACTION_INSTALL_RESULT"
        const val EXTRA_SESSION_ID = "extra_session_id"
        const val PREFS_NAME = "modula_installer_state"
        const val KEY_PENDING_VERSION_CODE = "pending_install_version_code"
        const val KEY_PENDING_SESSION_ID = "pending_session_id"
        const val KEY_PENDING_STATUS = "pending_install_status"
        const val KEY_PENDING_ERROR_CODE = "pending_install_error_code"
        const val KEY_PENDING_MESSAGE = "pending_install_message"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(
            PackageInstaller.EXTRA_SESSION_ID,
            intent.getIntExtra(EXTRA_SESSION_ID, -1)
        )
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val expectedSessionId = prefs.getInt(KEY_PENDING_SESSION_ID, -1)
        if (expectedSessionId <= 0 || sessionId <= 0 || sessionId != expectedSessionId) {
            Log.w(TAG, "[$TAG] Ignoring result for invalid/stale sessionId=$sessionId (expected=$expectedSessionId)")
            return
        }

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Log.d(TAG, "[$TAG] STATUS_PENDING_USER_ACTION: sessionId=$sessionId")
                persistResult(context, sessionId, "PENDING_USER_ACTION", null, null)
                InstallResultBus.emit(InstallResultEvent.PendingUserAction(sessionId))
                @Suppress("DEPRECATION")
                val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirmIntent)
                    } catch (e: Exception) {
                        Log.e(TAG, "[$TAG] Failed to launch user confirmation: ${e.message}")
                        val errMsg = "Unable to open Android installer confirmation: ${e.message}"
                        persistResult(context, sessionId, "FAILED", OtaErrorCode.INSTALL_FAILED, errMsg)
                        InstallResultBus.emit(
                            InstallResultEvent.Failed(
                                OtaErrorCode.INSTALL_FAILED,
                                errMsg
                            )
                        )
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                val installedCode = UpdateChecker.getInstalledVersionCode(context)
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val targetCode = (prefs.all[KEY_PENDING_VERSION_CODE] as? Number)?.toLong() ?: 0L
                if (targetCode > 0L && installedCode < targetCode) {
                    Log.e(TAG, "[$TAG] STATUS_SUCCESS but installedCode ($installedCode) < targetCode ($targetCode)")
                    val msg = "Installer reported success, but installed version ($installedCode) is below target ($targetCode)."
                    persistResult(context, sessionId, "FAILED", OtaErrorCode.INSTALL_FAILED, msg)
                    InstallResultBus.emit(InstallResultEvent.Failed(OtaErrorCode.INSTALL_FAILED, msg))
                } else {
                    Log.d(TAG, "[$TAG] STATUS_SUCCESS: sessionId=$sessionId, installedCode=$installedCode")
                    persistResult(context, sessionId, "SUCCESS", null, null)
                    InstallResultBus.emit(InstallResultEvent.Success(installedCode))
                }
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                Log.w(TAG, "[$TAG] STATUS_FAILURE_ABORTED: sessionId=$sessionId, msg=$message")
                val msg = "Installation cancelled by user."
                persistResult(context, sessionId, "FAILED", OtaErrorCode.INSTALL_FAILED, msg)
                InstallResultBus.emit(InstallResultEvent.Failed(OtaErrorCode.INSTALL_FAILED, msg))
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                Log.e(TAG, "[$TAG] STATUS_FAILURE_STORAGE: sessionId=$sessionId, msg=$message")
                val msg = "Not enough internal storage to complete installation."
                persistResult(context, sessionId, "FAILED", OtaErrorCode.INSUFFICIENT_STORAGE, msg)
                InstallResultBus.emit(InstallResultEvent.Failed(OtaErrorCode.INSUFFICIENT_STORAGE, msg))
            }

            else -> {
                Log.e(TAG, "[$TAG] INSTALL_FAILED: sessionId=$sessionId, status=$status, msg=$message")
                val detail = message?.takeIf { it.isNotBlank() } ?: "Installation failed (status $status)."
                persistResult(context, sessionId, "FAILED", OtaErrorCode.INSTALL_FAILED, detail)
                InstallResultBus.emit(InstallResultEvent.Failed(OtaErrorCode.INSTALL_FAILED, detail))
            }
        }
    }

    private fun persistResult(
        context: Context,
        sessionId: Int,
        status: String,
        errorCode: OtaErrorCode?,
        message: String?
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_PENDING_SESSION_ID, sessionId)
            .putString(KEY_PENDING_STATUS, status)
            .putString(KEY_PENDING_ERROR_CODE, errorCode?.name)
            .putString(KEY_PENDING_MESSAGE, message)
            .commit()
    }
}
