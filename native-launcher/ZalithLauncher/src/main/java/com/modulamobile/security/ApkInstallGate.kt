package com.modulamobile.security

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.util.Log
import java.io.File
import java.security.MessageDigest

/**
 * Universal pre-installation security gate for Modula Mobile.
 *
 * Enforces that EVERY APK installation route (Full APK, Delta-reconstructed APK,
 * recovery download, or cached binary) MUST pass authoritative trust verification
 * before a PackageInstaller intent can be created or dispatched.
 */
object ApkInstallGate {

    private const val TAG = "ApkInstallGate"

    /**
     * Extracts X.509 signing certificate SHA-256 fingerprints from an APK InputStream
     * (e.g. PackageInstaller.Session.openRead()) without writing a temporary APK file.
     */
    fun extractSignerFingerprintsFromStream(apkStream: java.io.InputStream): List<String> {
        val fingerprints = mutableListOf<String>()
        java.util.zip.ZipInputStream(java.io.BufferedInputStream(apkStream)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.uppercase(java.util.Locale.US)
                if (!entry.isDirectory && name.startsWith("META-INF/") &&
                    (name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC"))
                ) {
                    val certBytes = zis.readBytes()
                    val certFactory = java.security.cert.CertificateFactory.getInstance("X.509")
                    val certs = certFactory.generateCertificates(java.io.ByteArrayInputStream(certBytes))
                    for (cert in certs) {
                        fingerprints.add(computeSha256(cert.encoded))
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return fingerprints.distinct()
    }

    /**
     * Pre-commit verification gate for streaming bsdiff updates where no physical APK file exists.
     */
    fun verifyStreamingBeforeCommit(
        context: Context,
        expectedTargetSha256: String,
        actualStagedSha256: String,
        stagedArchiveFingerprints: List<String>,
        expectedVersionCode: Int,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        if (expectedTargetSha256.isBlank() || !actualStagedSha256.equals(expectedTargetSha256, ignoreCase = true)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "Staged APK SHA-256 mismatch: expected=$expectedTargetSha256, actual=$actualStagedSha256"
            )
        }

        if (stagedArchiveFingerprints.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "No signing certificates found in staged APK stream."
            )
        }

        val installedVersionCode = com.modulamobile.updater.UpdateChecker.getInstalledVersionCode(context)
        if (expectedVersionCode <= installedVersionCode) {
            return TrustDecision.Rejected(
                TrustRejectionReason.DOWNGRADE_DETECTED,
                "Target version $expectedVersionCode is not newer than installed $installedVersionCode"
            )
        }

        val installedSignatures = getInstalledAppSignatures(context, context.packageManager)
        val installedFingerprints = installedSignatures.map { computeSha256(it.toByteArray()) }
        val signerDecision = DistributionTrustPolicy.evaluateApkSignerTrust(
            archiveFingerprints = stagedArchiveFingerprints,
            installedFingerprints = installedFingerprints,
            allowlist = allowlist
        )
        if (signerDecision is TrustDecision.Rejected) {
            Log.e(TAG, "SECURITY REJECTION at streaming pre-commit gate: ${signerDecision.reason} - ${signerDecision.details}")
            return signerDecision
        }

        return TrustDecision.Approved
    }

    /**
     * Authoritative pre-installation verification gate.
     *
     * @param context Application context.
     * @param apkFile The binary APK proposed for installation.
     * @param expectedVersionCode Optional expected target version code.
     * @param allowlist The approved production signer allowlist (defaults to DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS).
     * @return TrustDecision.Approved if all checks pass; TrustDecision.Rejected otherwise.
     */
    fun verifyBeforeInstall(
        context: Context,
        apkFile: File,
        expectedVersionCode: Int? = null,
        allowlist: Set<String> = DistributionTrustPolicy.APPROVED_PRODUCTION_FINGERPRINTS
    ): TrustDecision {
        Log.d(TAG, "Executing pre-installation trust audit on APK: ${apkFile.absolutePath}")

        // 1. File Existence & Non-Empty Check
        if (!apkFile.exists() || apkFile.length() <= 0) {
            return TrustDecision.Rejected(
                TrustRejectionReason.APK_HASH_MISMATCH,
                "APK file does not exist or has 0 bytes: ${apkFile.absolutePath}"
            )
        }

        val pm = context.packageManager

        // 2. Extract Archive Package Info & Certificates
        val archiveSignatures = getArchiveSignatures(pm, apkFile)
        if (archiveSignatures.isEmpty()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.INVALID_FINGERPRINT,
                "Failed to extract signing certificates from APK archive. Unsigned APKs cannot be installed."
            )
        }

        val archiveFingerprints = archiveSignatures.map { computeSha256(it.toByteArray()) }
        Log.d(TAG, "Archive APK signer fingerprints (${archiveFingerprints.size}): $archiveFingerprints")

        // 3. Extract Installed Application Package Info & Certificates
        val installedSignatures = getInstalledAppSignatures(context, pm)
        val installedFingerprints = installedSignatures.map { computeSha256(it.toByteArray()) }
        Log.d(TAG, "Installed app signer fingerprints (${installedFingerprints.size}): $installedFingerprints")

        // 4. Evaluate Signers against Trust Policy
        // (CRITICAL: Denylist check runs first; continuity NEVER overrides compromised status!)
        val signerDecision = DistributionTrustPolicy.evaluateApkSignerTrust(
            archiveFingerprints = archiveFingerprints,
            installedFingerprints = installedFingerprints,
            allowlist = allowlist
        )
        if (signerDecision is TrustDecision.Rejected) {
            Log.e(TAG, "SECURITY REJECTION at pre-install gate: ${signerDecision.reason} - ${signerDecision.details}")
            return signerDecision
        }

        // 5. Package Name Binding & Sanity
        val archivePkgInfo = getArchivePackageInfo(pm, apkFile)
        val archivePackageName = archivePkgInfo?.packageName
        if (archivePackageName.isNullOrBlank()) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Could not determine package name from archive manifest."
            )
        }

        val expectedPackage = context.packageName
        if (!archivePackageName.equals(expectedPackage, ignoreCase = false)) {
            return TrustDecision.Rejected(
                TrustRejectionReason.PACKAGE_MISMATCH,
                "Archive package name '$archivePackageName' does not match installed application '$expectedPackage'."
            )
        }

        // 6. Anti-Rollback / Version Monotonicity Check
        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archivePkgInfo.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            archivePkgInfo.versionCode
        }

        val installedVersionCode = try {
            val pkgInfo = pm.getPackageInfo(expectedPackage, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode
            }
        } catch (e: Exception) {
            0
        }

        if (archiveVersionCode <= installedVersionCode) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Version rollback rejected: archive version $archiveVersionCode <= installed version $installedVersionCode."
            )
        }

        if (expectedVersionCode != null && expectedVersionCode > 0 && archiveVersionCode != expectedVersionCode) {
            return TrustDecision.Rejected(
                TrustRejectionReason.VERSION_ROLLBACK,
                "Archive version code $archiveVersionCode does not match expected update version $expectedVersionCode."
            )
        }

        Log.d(TAG, "Pre-installation trust audit APPROVED for APK: ${apkFile.name} (versionCode=$archiveVersionCode)")
        return TrustDecision.Approved(
            signerFingerprint = archiveFingerprints.first(),
            details = "APK verified by pre-installation trust gate: signer valid, package bound, version monotonic."
        )
    }

    private fun getArchivePackageInfo(pm: PackageManager, apkFile: File): android.content.pm.PackageInfo? {
        return try {
            pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read archive package info", e)
            null
        }
    }

    private fun getInstalledAppSignatures(context: Context, pm: PackageManager): List<Signature> {
        val sigs = mutableListOf<Signature>()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = pkgInfo.signingInfo
                if (signingInfo != null) {
                    val certs = if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners
                    } else {
                        signingInfo.signingCertificateHistory
                    }
                    certs?.let { sigs.addAll(it) }
                }
            }
            if (sigs.isEmpty()) {
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.let { sigs.addAll(it) }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read installed package signatures", e)
        }
        return sigs
    }

    private fun getArchiveSignatures(pm: PackageManager, apkFile: File): List<Signature> {
        val sigs = mutableListOf<Signature>()
        try {
            @Suppress("DEPRECATION")
            val pkgInfoSignatures = pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
            @Suppress("DEPRECATION")
            pkgInfoSignatures?.signatures?.let {
                if (it.isNotEmpty()) sigs.addAll(it)
            }

            if (sigs.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfoSigning = pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = pkgInfoSigning?.signingInfo
                if (signingInfo != null) {
                    val certs = if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners else signingInfo.signingCertificateHistory
                    certs?.let { sigs.addAll(it) }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to read archive signatures", e)
        }
        return sigs
    }

    private fun computeSha256(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}

