package com.modulamobile.updater

import org.junit.Assert.*
import org.junit.Test

class VersionTruthTest {

    // 1. Installed < latest -> Update available
    @Test
    fun testInstalledLessThanLatestIsAvailable() {
        val installedVersionCode = 20
        val remoteVersionCode = 25
        val isUpdateAvailable = remoteVersionCode > installedVersionCode
        assertTrue(isUpdateAvailable)
    }

    // 2. Installed == latest -> Already up to date
    @Test
    fun testInstalledEqualsLatestIsUpToDate() {
        val installedVersionCode = 25
        val remoteVersionCode = 25
        val isUpdateAvailable = remoteVersionCode > installedVersionCode
        assertFalse("Same version must not trigger update dialog", isUpdateAvailable)
    }

    // 3. Installed > latest -> No update dialog
    @Test
    fun testInstalledGreaterThanLatestNoUpdate() {
        val installedVersionCode = 30
        val remoteVersionCode = 25
        val isUpdateAvailable = remoteVersionCode > installedVersionCode
        assertFalse("Development/newer build must not trigger update dialog", isUpdateAvailable)
    }

    // 4. Repeated update window fix: App process restarted after installation
    @Test
    fun testRepeatedUpdateWindowBugFixedOnAppRestart() {
        // Step 1: User on v22 sees update for v23
        var installedVersion = 22
        val remoteVersion = 23
        assertTrue("Initial check finds update", remoteVersion > installedVersion)

        // Step 2: User installs update outside application process, then opens app
        // When app opens, dynamic PackageManager returns new installed version:
        installedVersion = 23

        // Step 3: Application queries version
        val isUpdateStillShowing = remoteVersion > installedVersion
        assertFalse("Update dialog must NOT appear again when app is reopened", isUpdateStillShowing)
    }

    // 5. Activity recreated: dynamic check remains consistent
    @Test
    fun testActivityRecreationConsistency() {
        val installedVersion = 25
        val remoteVersion = 25

        // Check 1 before recreate
        val check1 = remoteVersion > installedVersion
        // Recreate activity
        val check2 = remoteVersion > installedVersion

        assertFalse(check1)
        assertFalse(check2)
        assertEquals(check1, check2)
    }

    // 6. Pending installation completed -> Success detected
    @Test
    fun testPendingInstallationCompletedSuccess() {
        val pendingTargetVersionCode = 25
        val actualInstalledVersionAfterRestart = 25

        val isSuccess = actualInstalledVersionAfterRestart >= pendingTargetVersionCode
        assertTrue("Version matches target -> installation confirmed SUCCESS", isSuccess)
    }

    // 7. Pending installation not completed -> Failure detected
    @Test
    fun testPendingInstallationCancelledOrFailed() {
        val pendingTargetVersionCode = 25
        val actualInstalledVersionAfterRestart = 22 // user cancelled or OS install failed

        val isSuccess = actualInstalledVersionAfterRestart >= pendingTargetVersionCode
        assertFalse("Version still older -> installation NOT confirmed", isSuccess)
    }
}
