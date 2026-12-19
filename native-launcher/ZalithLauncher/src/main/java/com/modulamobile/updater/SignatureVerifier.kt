package com.modulamobile.updater

import android.content.Context
import android.util.Log
import com.modulamobile.security.ApkInstallGate
import com.modulamobile.security.TrustDecision
import java.io.File

object SignatureVerifier {
    private const val TAG = "UPDATE"

    fun verifySignatures(context: Context, newApkFile: File, expectedApkSha256: String): Boolean {
        return try {
            Log.d(TAG, "[SignatureVerifier] Verifying signature via unified ApkInstallGate for: ${newApkFile.absolutePath} (exists=${newApkFile.exists()}, size=${newApkFile.length()})")
            val decision = ApkInstallGate.verifyBeforeInstall(
                context = context,
                apkFile = newApkFile,
                expectedApkSha256 = expectedApkSha256
            )
            when (decision) {
                is TrustDecision.Approved -> {
                    Log.d(TAG, "[SignatureVerifier] Signature verification APPROVED (signer=${decision.signerFingerprint})")
                    true
                }
                is TrustDecision.Rejected -> {
                    Log.e(TAG, "[SignatureVerifier] Signature verification REJECTED: ${decision.reason} - ${decision.details}")
                    false
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "[SignatureVerifier] Signature verification failed with exception", e)
            false
        }
    }
}
