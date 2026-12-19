package com.modulamobile.security

import com.modulamobile.updater.UpdateChecker
import com.movtery.zalithlauncher.game.account.addHttpsIfMissing
import com.movtery.zalithlauncher.upgrade.RemoteData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkSecurityHardeningTest {

    private fun validRemoteData(apkUri: String): RemoteData = RemoteData(
        code = 10L,
        version = "1.1.0",
        createdAt = "2026-12-19T00:00:00Z",
        files = listOf(
            RemoteData.RemoteFile(
                fileName = "ModulaMobile.apk",
                arch = RemoteData.RemoteFile.Arch.ALL,
                uri = apkUri,
                size = 1024L,
                apkSha256 = "a".repeat(64)
            )
        )
    )

    @Test
    fun otaMetadataRejectsHttpApkUrl() {
        val error = UpdateChecker.validateReleaseMetadata(validRemoteData("http://github.com/org/repo/releases/download/v1.1.0/app.apk"))
        assertNotNull("Expected HTTP OTA APK URL to be rejected", error)
        assertTrue("Expected HTTPS error message, got: $error", error!!.contains("HTTPS", ignoreCase = true))
    }

    @Test
    fun otaMetadataAcceptsHttpsApkUrl() {
        val error = UpdateChecker.validateReleaseMetadata(validRemoteData("https://github.com/org/repo/releases/download/v1.1.0/app.apk"))
        assertNull("Expected HTTPS OTA APK URL to be accepted, got: $error", error)
    }

    @Test(expected = IllegalArgumentException::class)
    fun customAuthServerRejectsRemoteHttpUrl() {
        addHttpsIfMissing("http://auth.example.com/api/yggdrasil")
    }

    @Test
    fun customAuthServerPreservesLoopbackAndHttps() {
        assertEquals("http://localhost:8080/api", addHttpsIfMissing("http://localhost:8080/api"))
        assertEquals("http://localhost:8080/api", addHttpsIfMissing("  HTTP://LOCALHOST:8080/api  "))
        assertEquals("http://127.0.0.1:25565", addHttpsIfMissing("http://127.0.0.1:25565"))
        assertEquals("https://auth.example.com/api", addHttpsIfMissing("https://auth.example.com/api"))
        assertEquals("https://auth.example.com/api", addHttpsIfMissing("  HTTPS://AUTH.EXAMPLE.COM/api  "))
        assertEquals("https://auth.example.com/api", addHttpsIfMissing("auth.example.com/api"))
    }

    @Test
    fun customAuthServerRejectsDeceptiveOrMalformedHttpUrls() {
        val invalidUrls = listOf(
            "",
            "   ",
            "http://auth.example.com/api/yggdrasil",
            "HTTP://auth.example.com/api/yggdrasil",
            "http://localhost:80@evil.com/api",
            "http://localhost@evil.com/api",
            "http://127.0.0.1@evil.com/api",
            "http://localhost.evil.com:8080/api",
            "http://127.0.0.1.evil.com/api",
            "http://0.0.0.0:8080/api",
            "http://localhost:notaport/api",
            "http://localhost:99999/api",
            "ftp://auth.example.com/api"
        )
        for (url in invalidUrls) {
            val rejected = try {
                addHttpsIfMissing(url)
                false
            } catch (_: IllegalArgumentException) {
                true
            }
            assertTrue("Expected rejection for URL: '$url'", rejected)
        }
    }
}
