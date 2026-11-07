package com.modulamobile.launcher

import com.movtery.zalithlauncher.BuildConfig
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/**
 * Validates launcher version truth, dynamic build configuration binding,
 * and decoupling between Minecraft instance versions and Modula Mobile launcher version.
 * Part of Milestone 4 pre-release verification.
 */
class LauncherVersionIdentityTest {

    // 1. Launcher version comes from BuildConfig.VERSION_NAME
    @Test
    fun testLauncherVersionNameFromBuildConfig() {
        val versionName = BuildConfig.VERSION_NAME
        assertNotNull("VERSION_NAME must not be null", versionName)
        assertTrue("VERSION_NAME must not be empty", versionName.isNotBlank())
        // Suffix verification for debug or release
        if (BuildConfig.DEBUG) {
            assertTrue("Debug build must contain debug identifier", versionName.contains("debug", ignoreCase = true))
        }
    }

    // 2. Launcher build number comes from BuildConfig.VERSION_CODE
    @Test
    fun testLauncherVersionCodeFromBuildConfig() {
        val versionCode = BuildConfig.VERSION_CODE
        assertTrue("VERSION_CODE must be greater than zero", versionCode > 0)
        assertEquals("Build number must match expected integer code", 24, versionCode)
    }

    // 3. No stale V1.0.0-GOLDEN label remains in source
    @Test
    fun testNoStaleGoldenVersionStringInSource() {
        val settingsFile = File("src/main/java/com/modulamobile/ui/screens/SettingsScreen.kt")
        if (settingsFile.exists()) {
            val content = settingsFile.readText()
            assertFalse("SettingsScreen must not contain hardcoded V1.0.0-GOLDEN", content.contains("V1.0.0-GOLDEN"))
            assertFalse("SettingsScreen must not contain hardcoded v1.0.0-GOLDEN", content.contains("v1.0.0-GOLDEN"))
        }

        val discordFile = File("src/main/java/com/modulamobile/discord/DiscordPresenceManager.kt")
        if (discordFile.exists()) {
            val content = discordFile.readText()
            assertFalse("DiscordPresenceManager must not contain hardcoded v1.0.0-GOLDEN", content.contains("v1.0.0-GOLDEN"))
        }
    }

    // 4. No stale BUILD 2026-05-22 label remains in source
    @Test
    fun testNoStaleBuildDateStringInSource() {
        val settingsFile = File("src/main/java/com/modulamobile/ui/screens/SettingsScreen.kt")
        if (settingsFile.exists()) {
            val content = settingsFile.readText()
            assertFalse("SettingsScreen must not contain hardcoded BUILD 2026-05-22", content.contains("BUILD 2026-05-22"))
            assertFalse("SettingsScreen must not contain 2026-05-22", content.contains("2026-05-22"))
        }
    }

    // 5. Minecraft profile version is distinguishable from launcher version
    @Test
    fun testMinecraftProfileDistinguishableFromLauncherVersion() {
        val homeFile = File("src/main/java/com/modulamobile/ui/screens/HomeScreen.kt")
        if (homeFile.exists()) {
            val content = homeFile.readText()
            // Verify explicit profile chip label exists
            assertTrue("HomeScreen must explicitly label Minecraft Profile", content.contains("Minecraft Profile:"))
            // Verify explicit launcher chip label exists
            assertTrue("HomeScreen must explicitly label Launcher version", content.contains("Launcher:"))
            // Verify old ambiguous chip was replaced
            assertFalse("HomeScreen must not contain ambiguous 'v${'$'}{currentVersion.value?.getVersionName() ?: \"1.0.0\"}'",
                content.contains("\"v\${currentVersion.value?.getVersionName() ?: \\\"1.0.0\\\"}\""))
        }
    }

    // 6. Debug and release variant version handling logic
    @Test
    fun testVariantVersionHandling() {
        val isDebug = BuildConfig.DEBUG
        val versionName = BuildConfig.VERSION_NAME

        if (isDebug) {
            assertEquals("debug", BuildConfig.BUILD_TYPE)
            assertTrue("Debug build type must have debug in version name", versionName.endsWith("-debug"))
        } else {
            assertEquals("release", BuildConfig.BUILD_TYPE)
            assertFalse("Release build type must not have debug in version name", versionName.endsWith("-debug"))
        }
    }

    // 7. Release signing environment variable names contract
    @Test
    fun testReleaseSigningEnvironmentVariableContract() {
        val expectedVars = listOf(
            "MODULA_RELEASE_KEYSTORE",
            "MODULA_RELEASE_STORE_PASSWORD",
            "MODULA_RELEASE_KEY_ALIAS",
            "MODULA_RELEASE_KEY_PASSWORD"
        )
        val buildGradle = File("build.gradle.kts")
        if (buildGradle.exists()) {
            val gradleText = buildGradle.readText()
            for (v in expectedVars) {
                assertTrue("build.gradle.kts must reference $v", gradleText.contains(v))
            }
            // Verify debug keystore is not used in releaseBuild
            val releaseBlock = gradleText.substringAfter("create(\"releaseBuild\")").substringBefore("create(\"debugBuild\")")
            assertFalse("releaseBuild must not reference zalith_launcher_debug.jks", releaseBlock.contains("zalith_launcher_debug.jks"))
        }
    }
}

