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
    data class Success(val installedVersionCode: Int) : InstallResultEvent()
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
        private const val PREFS_NAME = "modula_ota_install_prefs"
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

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Log.d(TAG, "[$TAG] STATUS_PENDING_USER_ACTION: sessionId=$sessionId")
                InstallResultBus.emit(InstallResultEvent.PendingUserAction(sessionId))
                @Suppress("DEPRECATION")
                val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirmIntent)
                    } catch (e: Exception) {
                        Log.e(TAG, "[$TAG] Failed to launch user confirmation: ${e.message}")
                        clearPendingPrefs(context)
                        InstallResultBus.emit(
                            InstallResultEvent.Failed(
                                OtaErrorCode.INSTALL_FAILED,
                                "Unable to open Android installer confirmation: ${e.message}"
                            )
                        )
                    }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                val installedCode = UpdateChecker.getInstalledVersionCode(context)
                Log.d(TAG, "[$TAG] STATUS_SUCCESS: sessionId=$sessionId, installedCode=$installedCode")
                clearPendingPrefs(context)
                InstallResultBus.emit(InstallResultEvent.Success(installedCode))
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                Log.w(TAG, "[$TAG] STATUS_FAILURE_ABORTED: sessionId=$sessionId, msg=$message")
                clearPendingPrefs(context)
                InstallResultBus.emit(
                    InstallResultEvent.Failed(
                        OtaErrorCode.INSTALL_FAILED,
                        "Installation cancelled by user."
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                Log.e(TAG, "[$TAG] STATUS_FAILURE_STORAGE: sessionId=$sessionId, msg=$message")
                clearPendingPrefs(context)
                InstallResultBus.emit(
                    InstallResultEvent.Failed(
                        OtaErrorCode.INSUFFICIENT_STORAGE,
                        "Not enough internal storage to complete installation."
                    )
                )
            }

            else -> {
                Log.e(TAG, "[$TAG] INSTALL_FAILED: sessionId=$sessionId, status=$status, msg=$message")
                clearPendingPrefs(context)
                val detail = message?.takeIf { it.isNotBlank() } ?: "Installation failed (status $status)."
                InstallResultBus.emit(
                    InstallResultEvent.Failed(OtaErrorCode.INSTALL_FAILED, detail)
                )
            }
        }
    }

    private fun clearPendingPrefs(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
