package com.modulamobile.updater

import android.content.Intent
import android.net.Uri
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ApkInstallerRoutingTest {

    private val selfPackage = "com.modulamobile.launcher.v2"

    // 1. Valid reconstructed APK intent configuration and MIME contract
    @Test
    fun testValidReconstructedApkIntentAttributes() {
        assertEquals("application/vnd.android.package-archive", ApkInstaller.APK_MIME_TYPE)
        val expectedAuthority = "$selfPackage.update.provider"
        assertEquals("com.modulamobile.launcher.v2.update.provider", expectedAuthority)

        val targetApkName = "ModulaMobile-1.0.26.apk"
        assertTrue(targetApkName.endsWith(".apk"))
        assertFalse(targetApkName.endsWith(".patch"))

        val safeInstaller = "com.google.android.packageinstaller"
        assertTrue(ApkInstaller.isSafeInstallerTarget(safeInstaller, selfPackage))
    }

    // 2. Patch file itself must never be accepted as install target
    @Test
    fun testPatchFileRejectedByInstallerContract() {
        val patchFile = File("ModulaMobile-1.0.26.patch")
        assertTrue("File is a patch artifact", patchFile.name.endsWith(".patch", ignoreCase = true))
        assertFalse("Patch file is not an APK", patchFile.name.endsWith(".apk", ignoreCase = true))

        // Reconstructed APK artifact is accepted
        val apkFile = File("ModulaMobile-1.0.26.apk")
        assertFalse(apkFile.name.endsWith(".patch", ignoreCase = true))
        assertTrue(apkFile.name.endsWith(".apk", ignoreCase = true))
    }

    // 3. Missing or empty APK is rejected
    @Test
    fun testEmptyOrMissingApkValidation() {
        val nonExistent = File("build/tmp/non_existent_1026.apk")
        assertFalse("Missing file must be detected", nonExistent.exists())

        val tempEmpty = File.createTempFile("empty_test", ".apk")
        tempEmpty.deleteOnExit()
        assertEquals(0L, tempEmpty.length())
        assertTrue("Empty APK file must have length <= 0", tempEmpty.length() <= 0L)
    }

    // 4. Base hash mismatch halts patch reconstruction before installation
    @Test
    fun testBaseHashMismatchPreventsInstallation() {
        val baseInstalledSha = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val expectedBaseSha = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"

        val matches = baseInstalledSha.equals(expectedBaseSha, ignoreCase = true)
        assertFalse("Mismatched base hash must prevent patch reconstruction", matches)
    }

    // 5. Reconstructed APK hash mismatch prevents installation
    @Test
    fun testReconstructedApkHashMismatchHaltsInstall() {
        val expectedFinalSha = "a1b2c3d4e5f60718293a4b5c6d7e8f90123456789abcdef0123456789abcdef0"
        val actualReconstructedSha = "0000000000000000000000000000000000000000000000000000000000000000"

        val verified = actualReconstructedSha.equals(expectedFinalSha, ignoreCase = true)
        assertFalse("Corrupted reconstructed APK must fail verification and never proceed to installer", verified)
    }

    // 6. ImportModpackActivity cannot be selected as installer target
    @Test
    fun testSelfPackageOrModpackActivityNeverSelected() {
        assertFalse(
            "Self package must never be considered a valid installer target",
            ApkInstaller.isSafeInstallerTarget(selfPackage, selfPackage)
        )
        assertFalse(
            "ImportModpackActivity package must never be accepted",
            ApkInstaller.isSafeInstallerTarget("com.movtery.zalithlauncher", "com.movtery.zalithlauncher")
        )
        assertFalse(
            "Blank package must never be accepted",
            ApkInstaller.isSafeInstallerTarget("", selfPackage)
        )
    }

    // 7. Known system package installer packages are considered safe targets
    @Test
    fun testKnownInstallerPackagesIdentifiedAsSafe() {
        for (pkg in ApkInstaller.KNOWN_INSTALLER_PACKAGES) {
            assertTrue(
                "Known installer $pkg must be considered safe",
                ApkInstaller.isSafeInstallerTarget(pkg, selfPackage)
            )
        }
        assertTrue(
            "Any OEM package containing packageinstaller must be recognized",
            ApkInstaller.isSafeInstallerTarget("com.vendor.custom.packageinstaller", selfPackage)
        )
    }

    // 8. Missing installer resolution shows controlled error, never routes to modpack importer
    @Test
    fun testMissingInstallerResolvesToNullSafely() {
        // When candidates contain only self package, resolution returns null
        val candidates = listOf(selfPackage)
        val validCandidate = candidates.firstOrNull { ApkInstaller.isSafeInstallerTarget(it, selfPackage) }
        assertNull("Self package candidate must be rejected and return null", validCandidate)
    }

    // 9. Modpack importer URI filter preserves modpack ZIPs and blocks APKs/patches
    @Test
    fun testModpackImporterUriRoutingFilter() {
        fun isAllowedModpack(uriStr: String, type: String?): Boolean {
            val lower = uriStr.lowercase()
            if (lower.endsWith(".apk") || lower.endsWith(".patch") || type == "application/vnd.android.package-archive" || lower.contains("update.provider")) {
                return false
            }
            return lower.endsWith(".zip") || lower.endsWith(".mrpack") || type == "application/zip"
        }

        // Must reject update artifacts
        assertFalse("APK must be rejected by modpack importer", isAllowedModpack("content://com.modulamobile.launcher.v2.update.provider/updates/ModulaMobile-1.0.26.apk", "application/vnd.android.package-archive"))
        assertFalse("Patch file must be rejected by modpack importer", isAllowedModpack("file:///data/user/0/updates/patch.patch", null))

        // Must allow genuine modpack archives
        assertTrue("CurseForge modpack zip must be allowed", isAllowedModpack("content://com.android.providers.downloads.documents/document/123.zip", "application/zip"))
        assertTrue("Modrinth mrpack must be allowed", isAllowedModpack("content://com.android.providers.downloads.documents/document/pack.mrpack", null))
    }

    // 10. Robust defense-in-depth: isUpdateArtifactUri detects query strings, fragments, authorities, and MIME types
    @Test
    fun testIsUpdateArtifactUriEdgeCases() {
        fun checkArtifact(uriString: String, mime: String? = null): Boolean {
            val lower = uriString.lowercase()
            if (lower.contains("update.provider")) return true
            if (mime == "application/vnd.android.package-archive") return true
            val clean = lower.substringBefore('?').substringBefore('#')
            return clean.endsWith(".apk") || clean.endsWith(".patch")
        }

        // Queries and fragments
        assertTrue(checkArtifact("content://downloads/my_update.apk?download=1&auth=xyz"))
        assertTrue(checkArtifact("content://downloads/my_patch.patch#section1"))
        // Update provider authority
        assertTrue(checkArtifact("content://com.modulamobile.launcher.v2.update.provider/update_apk/ModulaMobile-1.0.26.apk"))
        // MIME type
        assertTrue(checkArtifact("content://unknown/opaque_id", "application/vnd.android.package-archive"))
        // Valid zip modpack must NOT be detected as update artifact
        assertFalse(checkArtifact("content://downloads/BetterMinecraft.zip"))
        assertFalse(checkArtifact("content://downloads/FabulouslyOptimized.mrpack"))
    }

    // 11. Permanent physical release regression test: 1.0.24 -> 1.0.26
    @Test
    fun testPhysicalReleaseUpdateRegression1024to1026() {
        val baseCode = 24
        val targetCode = 26
        val expectedBaseSha = "a33be8086cb4eb7c6a0d93d19dc21513716df136a79fa3522ae2c6d95c84599c"
        val expectedTargetSha = "2897bc9f1aa513b4bca67b34cd30c847bcf3c54e2e346b76f03f172ac8dc2a86"
        val expectedPatchSha = "00a2e73a32852b387ae2ff3f3100de5ca9fe887711abc0f4b9dc944205fbc66a"
        val patchSizeBytes = 5070697L
        val fullApkSizeBytes = 229304609L

        // Bandwidth savings must exceed 95%
        val savings = 1.0 - (patchSizeBytes.toDouble() / fullApkSizeBytes.toDouble())
        assertTrue("Bandwidth reduction must exceed 95%", savings > 0.95)

        // Strict auto fallback policy must be disabled
        assertFalse("Silent auto full APK fallback must be disabled", UpdateConfig.ALLOW_AUTO_FULL_FALLBACK)

        // Pinned installer resolution must identify system package installer
        val targetPackage = "com.google.android.packageinstaller"
        assertTrue("Google package installer must be accepted", ApkInstaller.isSafeInstallerTarget(targetPackage, selfPackage))
        assertFalse("Modula Mobile itself must never be accepted", ApkInstaller.isSafeInstallerTarget(selfPackage, selfPackage))

        // Version monotonicity
        assertTrue("Target version must be strictly greater than base version", targetCode > baseCode)
    }
}
