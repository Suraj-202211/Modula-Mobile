package com.modulamobile.updater

import com.modulamobile.ui.update.UpdateViewModel
import com.modulamobile.ui.update.toDiscoveryStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class UpdateDiscoveryReliabilityTest {

    private var server: MockHttpServer? = null
    private lateinit var client: HttpClient

    private val validSha256 = "2897bc9f1aa513b4bca67b34cd30c847bcf3c54e2e346b76f03f172ac8dc2a86"

    private class MockHttpServer : AutoCloseable {
        private val serverSocket = ServerSocket(0)
        val port: Int = serverSocket.localPort
        @Volatile var handler: ((requestLine: String) -> Pair<Int, String>)? = null
        @Volatile var responseDelayMs: Long = 0L
        @Volatile private var running = true

        init {
            thread(isDaemon = true) {
                while (running) {
                    try {
                        val socket = serverSocket.accept()
                        thread(isDaemon = true) { handleClient(socket) }
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }

        private fun handleClient(socket: Socket) {
            try {
                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val firstLine = reader.readLine() ?: return
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val delay = responseDelayMs
                    if (delay > 0) {
                        Thread.sleep(delay)
                    }
                    val (status, body) = handler?.invoke(firstLine) ?: (404 to "Not Found")
                    val statusText = when (status) {
                        200 -> "OK"
                        404 -> "Not Found"
                        503 -> "Service Unavailable"
                        else -> "Error"
                    }
                    val bodyBytes = body.toByteArray(Charsets.UTF_8)
                    val header = "HTTP/1.1 $status $statusText\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Length: ${bodyBytes.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    val out = s.getOutputStream()
                    out.write(header.toByteArray(Charsets.UTF_8))
                    out.write(bodyBytes)
                    out.flush()
                }
            } catch (_: Exception) {
            }
        }

        override fun close() {
            running = false
            try {
                serverSocket.close()
            } catch (_: Exception) {
            }
        }
    }

    @Before
    fun setUp() {
        client = HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
                socketTimeoutMillis = 10_000
            }
        }
    }

    @After
    fun tearDown() {
        try {
            client.close()
        } catch (_: Exception) {
        }
        try {
            server?.close()
        } catch (_: Exception) {
        }
    }

    private fun startServer(
        delayMs: Long = 0L,
        handler: (String) -> Pair<Int, String>
    ): String {
        val s = MockHttpServer().apply {
            responseDelayMs = delayMs
            this.handler = handler
        }
        server = s
        return "http://127.0.0.1:${s.port}/release.json"
    }

    @Test
    fun testInstalledV100DetectsPublishedV101() = runBlocking {
        val releaseJson = """
            {
              "code": 2,
              "version": "1.0.1",
              "channel": "stable",
              "created_at": "2026-10-01T00:00:00Z",
              "files": [
                {
                  "file_name": "ModulaMobile.apk",
                  "uri": "https://github.com/Suraj-202211/Modula-Mobile/releases/download/v1.0.1/ModulaMobile.apk",
                  "arch": "all",
                  "size": 210000000,
                  "apk_sha256": "$validSha256"
                }
              ],
              "default_body": {
                "language": "en",
                "markdown": "# Modula Mobile v1.0.1\n\n* Discovery fix"
              },
              "bodies": []
            }
        """.trimIndent()
        val url = startServer { 200 to releaseJson }
        val checker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            patchesUrl = "",
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )

        val result = checker.checkForUpdate()

        assertTrue("Expected UpdateAvailable, got $result", result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals(2, available.info.versionCode)
        assertEquals("1.0.1", available.info.versionName)
        assertEquals(210000000L, available.info.apkSizeBytes)
        assertEquals(validSha256, available.info.apkSha256)
        assertEquals(1, available.installedVersionCode)
    }

    @Test
    fun testMinimalReleaseManifestWithoutOptionalFieldsIsCompatible() = runBlocking {
        val minimalJson = """
            {
              "code": 2,
              "version": "1.0.1",
              "files": [
                {
                  "file_name": "ModulaMobile.apk",
                  "uri": "https://github.com/Suraj-202211/Modula-Mobile/releases/download/v1.0.1/ModulaMobile.apk",
                  "arch": "all",
                  "size": 210000000,
                  "apk_sha256": "$validSha256"
                }
              ]
            }
        """.trimIndent()
        val url = startServer { 200 to minimalJson }
        val checker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )

        val result = checker.checkForUpdate()

        assertTrue("Minimal manifest should parse cleanly: $result", result is UpdateCheckResult.UpdateAvailable)
    }

    @Test
    fun testUnknownOrNonUniversalArchIsRejectedAndUniversalIsPreferred() = runBlocking {
        val rejectedArchPayloads = listOf(
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"unknown_arch","size":210000000,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","size":210000000,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"arm64","size":210000000,"apk_sha256":"$validSha256"}]}"""
        )

        rejectedArchPayloads.forEachIndexed { idx, payload ->
            val url = startServer { 200 to payload }
            val checker = UpdateChecker(
                httpClient = client,
                releaseUrl = url,
                installedVersionCode = 1,
                installedVersionName = "1.0.0"
            )
            val result = checker.checkForUpdate()
            server?.close()
            server = null
            assertTrue(
                "Case $idx must reject missing/unknown/non-universal arch, got $result",
                result is UpdateCheckResult.InvalidMetadata
            )
        }

        val multiArchJson = """
            {
              "code": 2,
              "version": "1.0.1",
              "files": [
                {
                  "file_name": "ModulaMobile-arm64.apk",
                  "uri": "https://example.com/arm64.apk",
                  "arch": "arm64",
                  "size": 100000000,
                  "apk_sha256": "$validSha256"
                },
                {
                  "file_name": "ModulaMobile.apk",
                  "uri": "https://example.com/universal.apk",
                  "arch": "all",
                  "size": 210000000,
                  "apk_sha256": "$validSha256"
                }
              ]
            }
        """.trimIndent()
        val multiUrl = startServer { 200 to multiArchJson }
        val multiChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = multiUrl,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )
        val multiResult = multiChecker.checkForUpdate()
        assertTrue(multiResult is UpdateCheckResult.UpdateAvailable)
        assertEquals("https://example.com/universal.apk", (multiResult as UpdateCheckResult.UpdateAvailable).info.apkUrl)
    }

    @Test
    fun testPerRequestRetryPolicyBoundsOtaHttpErrorsEvenWithGlobalRetryClient() = runBlocking {
        var hits = 0
        val url = startServer {
            hits++
            503 to "Service Unavailable"
        }
        val globalClient = HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 60_000
                socketTimeoutMillis = 60_000
            }
            install(HttpRequestRetry) {
                retryOnServerErrors(3)
                retryOnException(3, true)
                exponentialDelay()
            }
        }
        try {
            val checker = UpdateChecker(
                httpClient = globalClient,
                releaseUrl = url,
                installedVersionCode = 1,
                installedVersionName = "1.0.0"
            )
            val result = checker.checkForUpdate()
            assertTrue(result is UpdateCheckResult.HttpError)
            assertEquals("Per-request OTA retry should bound attempts to 1 initial + 1 retry", 2, hits)
        } finally {
            globalClient.close()
        }
    }

    @Test
    fun testGenuineUpToDateWhenInstalledEqualsOrExceedsRemote() = runBlocking {
        val releaseJson = """
            {
              "code": 2,
              "version": "1.0.1",
              "files": [
                {
                  "file_name": "ModulaMobile.apk",
                  "uri": "https://example.com/ModulaMobile.apk",
                  "arch": "all",
                  "size": 210000000,
                  "apk_sha256": "$validSha256"
                }
              ]
            }
        """.trimIndent()
        val url = startServer { 200 to releaseJson }

        val equalChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            installedVersionCode = 2,
            installedVersionName = "1.0.1"
        )
        val equalResult = equalChecker.checkForUpdate()
        assertTrue(equalResult is UpdateCheckResult.UpToDate)

        val newerChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            installedVersionCode = 3,
            installedVersionName = "1.0.2"
        )
        val newerResult = newerChecker.checkForUpdate()
        assertTrue(newerResult is UpdateCheckResult.UpToDate)
    }

    @Test
    fun testHttpErrorReturnsHttpErrorNotUpToDate() = runBlocking {
        val url = startServer { 503 to "Service Unavailable" }
        val checker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )

        val result = checker.checkForUpdate()

        assertTrue("Expected HttpError, got $result", result is UpdateCheckResult.HttpError)
        assertEquals(503, (result as UpdateCheckResult.HttpError).statusCode)
        assertEquals(OtaErrorCode.HTTP_ERROR, UpdateViewModel.mapCheckError(result).second)
    }

    @Test
    fun testUnreachableEndpointReturnsNetworkErrorNotUpToDate() = runBlocking {
        val checker = UpdateChecker(
            httpClient = client,
            releaseUrl = "http://127.0.0.1:59998/release.json",
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )

        val result = checker.checkForUpdate()

        assertTrue("Expected NetworkError, got $result", result is UpdateCheckResult.NetworkError)
        assertEquals(OtaErrorCode.NO_NETWORK, UpdateViewModel.mapCheckError(result).second)
    }

    @Test
    fun testSlowResponseTimesOutCleanlyWithoutHanging() = runBlocking {
        val url = startServer(delayMs = 2_500L) {
            200 to """{"code":2,"version":"1.0.1","files":[]}"""
        }
        val checker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            checkTimeoutMs = 400L,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )

        val started = System.currentTimeMillis()
        val result = checker.checkForUpdate()
        val elapsed = System.currentTimeMillis() - started

        assertTrue("Expected NetworkError on timeout, got $result", result is UpdateCheckResult.NetworkError)
        assertTrue("Timeout should complete promptly (elapsed=${elapsed}ms)", elapsed < 2_000L)
    }

    @Test
    fun testMalformedOrInvalidMetadataReturnsInvalidMetadataNotUpToDate() = runBlocking {
        val invalidPayloads = listOf(
            "{ malformed json",
            "",
            """{"code": 0, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"all","size":10,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"all","size":10,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "1.0.1", "files": []}""",
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"ftp://invalid/a.apk","arch":"all","size":10,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"all","size":0,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"all","size":10,"apk_sha256":"not-a-sha"}]}"""
        )

        invalidPayloads.forEachIndexed { idx, payload ->
            val url = startServer { 200 to payload }
            val checker = UpdateChecker(
                httpClient = client,
                releaseUrl = url,
                installedVersionCode = 2,
                installedVersionName = "1.0.1"
            )
            val result = checker.checkForUpdate()
            server?.close()
            server = null

            assertTrue(
                "Case $idx should return InvalidMetadata even when installed >= 2, got $result",
                result is UpdateCheckResult.InvalidMetadata
            )
            assertEquals(OtaErrorCode.METADATA_INVALID, UpdateViewModel.mapCheckError(result).second)
        }
    }

    @Test
    fun testDiscoveryUiStatusMappingNeverFalselyReportsUpToDateOnErrors() {
        val checking = UpdateState.Checking.toDiscoveryStatus("1.0.0")
        assertTrue(checking.isChecking)
        assertFalse(checking.isError)
        assertTrue(checking.text.contains("Checking", ignoreCase = true))

        val error = UpdateState.CheckFailed(
            message = "Unable to reach update server.",
            errorCode = OtaErrorCode.NO_NETWORK,
            isManual = true
        ).toDiscoveryStatus("1.0.0")
        assertTrue(error.isError)
        assertFalse(error.isChecking)
        assertEquals("Unable to reach update server.", error.text)

        val upToDate = UpdateState.UpToDate.toDiscoveryStatus("1.0.0")
        assertFalse(upToDate.isError)
        assertTrue(upToDate.text.contains("1.0.0"))
        assertTrue(upToDate.text.contains("up to date", ignoreCase = true))

        val success = UpdateState.Success(installedVersionCode = 26).toDiscoveryStatus("1.0.0")
        assertFalse(success.isError)
        assertTrue(success.text.contains("26"))
    }
}
