package com.modulamobile.updater

import com.google.crypto.tink.subtle.Ed25519Sign
import com.modulamobile.security.ManifestKeyStatus
import com.modulamobile.security.ManifestTrustPolicy
import com.modulamobile.security.PinnedManifestKey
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
import java.util.Base64
import kotlin.concurrent.thread

class UpdateDiscoveryReliabilityTest {

    private var server: MockHttpServer? = null
    private lateinit var client: HttpClient
    private lateinit var testSigner: Ed25519Sign
    private lateinit var testPinnedKeys: Map<String, PinnedManifestKey>
    private val testKeyId = "test-ota-2026-k1"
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
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        testSigner = Ed25519Sign(kp.privateKey)
        testPinnedKeys = mapOf(
            testKeyId to PinnedManifestKey(
                keyId = testKeyId,
                publicKeyBase64 = Base64.getEncoder().encodeToString(kp.publicKey),
                status = ManifestKeyStatus.ACTIVE,
                minVersionCode = 1
            )
        )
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

    private fun signPayload(
        payload: String,
        target: String,
        keyId: String = testKeyId,
        signer: Ed25519Sign = testSigner
    ): String {
        val bytes = payload.toByteArray(Charsets.UTF_8)
        val signedMessage = ManifestTrustPolicy.buildSignedMessage(target, bytes)
        val sigB64 = Base64.getEncoder().encodeToString(signer.sign(signedMessage))
        val sha = ManifestTrustPolicy.sha256Hex(bytes)
        return """
            {
              "schemaVersion": 1,
              "algorithm": "Ed25519",
              "keyId": "$keyId",
              "target": "$target",
              "sha256": "$sha",
              "signature": "$sigB64"
            }
        """.trimIndent()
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

    private fun startSignedServer(
        releaseJson: String,
        releaseSigOverride: String? = null,
        patchesJson: String? = null,
        patchesSigOverride: String? = null,
        omitReleaseSig: Boolean = false,
        omitPatchesSig: Boolean = false
    ): Pair<String, String> {
        val releaseSig = releaseSigOverride ?: signPayload(releaseJson, ManifestTrustPolicy.TARGET_RELEASE_JSON)
        val patchesSig = patchesJson?.let {
            patchesSigOverride ?: signPayload(it, ManifestTrustPolicy.TARGET_PATCHES_JSON)
        }
        val s = MockHttpServer().apply {
            this.handler = { requestLine ->
                when {
                    requestLine.startsWith("GET /release.json.sig ") ->
                        if (omitReleaseSig) 404 to "Not Found" else 200 to releaseSig
                    requestLine.startsWith("GET /release.json ") ->
                        200 to releaseJson
                    requestLine.startsWith("GET /patches.json.sig ") ->
                        if (patchesJson == null || omitPatchesSig || patchesSig == null) 404 to "Not Found" else 200 to patchesSig
                    requestLine.startsWith("GET /patches.json ") ->
                        if (patchesJson == null) 404 to "Not Found" else 200 to patchesJson
                    else -> 404 to "Not Found"
                }
            }
        }
        server = s
        return "http://127.0.0.1:${s.port}/release.json" to "http://127.0.0.1:${s.port}/patches.json"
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
        val (releaseUrl, _) = startSignedServer(releaseJson)
        val checker = UpdateChecker(
            httpClient = client,
            releaseUrl = releaseUrl,
            patchesUrl = "",
            pinnedManifestKeys = testPinnedKeys,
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
        val (releaseUrl, _) = startSignedServer(minimalJson)
        val checker = UpdateChecker(
            httpClient = client,
            releaseUrl = releaseUrl,
            pinnedManifestKeys = testPinnedKeys,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )

        val result = checker.checkForUpdate()

        assertTrue("Minimal manifest should parse cleanly: $result", result is UpdateCheckResult.UpdateAvailable)
    }

    @Test
    fun testSignedPatchesJsonIsAcceptedAndUnsignedPatchesJsonFailsClosed() = runBlocking {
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
        val patchesJson = """
            {
              "schemaVersion": 1,
              "patches": [
                {
                  "fromVersionCode": 1,
                  "toVersionCode": 2,
                  "patchUrl": "https://example.com/p1_2.patch",
                  "patchSizeBytes": 12345,
                  "patchSha256": "$validSha256",
                  "sourceSha256": "$validSha256",
                  "targetSha256": "$validSha256"
                }
              ]
            }
        """.trimIndent()

        val (releaseUrl, patchesUrl) = startSignedServer(releaseJson, patchesJson = patchesJson)
        val okChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = releaseUrl,
            patchesUrl = patchesUrl,
            pinnedManifestKeys = testPinnedKeys,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )
        val okResult = okChecker.checkForUpdate()
        assertTrue("Expected UpdateAvailable with signed patches.json, got $okResult", okResult is UpdateCheckResult.UpdateAvailable)
        assertEquals(1, (okResult as UpdateCheckResult.UpdateAvailable).info.patches.size)

        server?.close()
        server = null

        val (badReleaseUrl, badPatchesUrl) = startSignedServer(releaseJson, patchesJson = patchesJson, omitPatchesSig = true)
        val failChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = badReleaseUrl,
            patchesUrl = badPatchesUrl,
            pinnedManifestKeys = testPinnedKeys,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        )
        val failResult = failChecker.checkForUpdate()
        assertTrue("Unsigned patches.json must fail closed: $failResult", failResult is UpdateCheckResult.InvalidMetadata)
    }

    @Test
    fun testMissingOrTamperedReleaseSignatureFailsClosedBeforeParsing() = runBlocking {
        val validJson = """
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

        val (missingSigUrl, _) = startSignedServer(validJson, omitReleaseSig = true)
        val missingSigResult = UpdateChecker(
            httpClient = client,
            releaseUrl = missingSigUrl,
            pinnedManifestKeys = testPinnedKeys,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        ).checkForUpdate()
        assertTrue("Missing .sig must fail closed: $missingSigResult", missingSigResult is UpdateCheckResult.InvalidMetadata)

        server?.close()
        server = null

        val tamperedJson = validJson.replace("\"code\": 2", "\"code\": 99")
        val validSigForOriginal = signPayload(validJson, ManifestTrustPolicy.TARGET_RELEASE_JSON)
        val (tamperedUrl, _) = startSignedServer(tamperedJson, releaseSigOverride = validSigForOriginal)
        val tamperedResult = UpdateChecker(
            httpClient = client,
            releaseUrl = tamperedUrl,
            pinnedManifestKeys = testPinnedKeys,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        ).checkForUpdate()
        assertTrue("Tampered manifest must fail closed: $tamperedResult", tamperedResult is UpdateCheckResult.InvalidMetadata)

        server?.close()
        server = null

        val (emptyPinsUrl, _) = startSignedServer(validJson)
        val emptyPinsResult = UpdateChecker(
            httpClient = client,
            releaseUrl = emptyPinsUrl,
            pinnedManifestKeys = emptyMap(),
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        ).checkForUpdate()
        assertTrue("Empty pinned key registry must fail closed: $emptyPinsResult", emptyPinsResult is UpdateCheckResult.InvalidMetadata)

        server?.close()
        server = null

        val retiredKeys = mapOf(
            testKeyId to PinnedManifestKey(
                keyId = testKeyId,
                publicKeyBase64 = testPinnedKeys.getValue(testKeyId).publicKeyBase64,
                status = ManifestKeyStatus.RETIRED_VERIFY_ONLY,
                minVersionCode = 1,
                maxVersionCode = 2
            )
        )
        val (allowedRetiredUrl, _) = startSignedServer(validJson)
        val allowedRetiredResult = UpdateChecker(
            httpClient = client,
            releaseUrl = allowedRetiredUrl,
            pinnedManifestKeys = retiredKeys,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        ).checkForUpdate()
        assertTrue("Retired key within maxVersionCode=2 must succeed: $allowedRetiredResult", allowedRetiredResult is UpdateCheckResult.UpdateAvailable)

        server?.close()
        server = null

        val newerForRetiredJson = validJson.replace("\"code\": 2", "\"code\": 3")
        val (exceededRetiredUrl, _) = startSignedServer(newerForRetiredJson)
        val exceededRetiredResult = UpdateChecker(
            httpClient = client,
            releaseUrl = exceededRetiredUrl,
            pinnedManifestKeys = retiredKeys,
            installedVersionCode = 1,
            installedVersionName = "1.0.0"
        ).checkForUpdate()
        assertTrue("Retired key signing code=3 (> maxVersionCode=2) must be rejected: $exceededRetiredResult", exceededRetiredResult is UpdateCheckResult.InvalidMetadata)
    }

    @Test
    fun testUnknownOrNonUniversalArchIsRejectedAndUniversalIsPreferred() = runBlocking {
        val rejectedArchPayloads = listOf(
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"unknown_arch","size":210000000,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","size":210000000,"apk_sha256":"$validSha256"}]}""",
            """{"code": 2, "version": "1.0.1", "files": [{"file_name":"a.apk","uri":"https://example.com/a.apk","arch":"arm64","size":210000000,"apk_sha256":"$validSha256"}]}"""
        )

        rejectedArchPayloads.forEachIndexed { idx, payload ->
            val (url, _) = startSignedServer(payload)
            val checker = UpdateChecker(
                httpClient = client,
                releaseUrl = url,
                pinnedManifestKeys = testPinnedKeys,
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
        val (multiUrl, _) = startSignedServer(multiArchJson)
        val multiChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = multiUrl,
            pinnedManifestKeys = testPinnedKeys,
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
                pinnedManifestKeys = testPinnedKeys,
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
        val (url, _) = startSignedServer(releaseJson)

        val equalChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            pinnedManifestKeys = testPinnedKeys,
            installedVersionCode = 2,
            installedVersionName = "1.0.1"
        )
        val equalResult = equalChecker.checkForUpdate()
        assertTrue(equalResult is UpdateCheckResult.UpToDate)

        val newerChecker = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            pinnedManifestKeys = testPinnedKeys,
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
            pinnedManifestKeys = testPinnedKeys,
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
            pinnedManifestKeys = testPinnedKeys,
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
            pinnedManifestKeys = testPinnedKeys,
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
            val (url, _) = startSignedServer(payload)
            val checker = UpdateChecker(
                httpClient = client,
                releaseUrl = url,
                pinnedManifestKeys = testPinnedKeys,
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

    @Test
    fun testLongVersionCodeAboveIntMaxPropagatesAcrossOtaModelsAndPatchGraph() = runBlocking {
        val installedLongCode = (1L shl 32) or 2L // 4294967298
        val remoteLongCode = (1L shl 32) or 3L    // 4294967299 (low 32 bits == 3)
        val installedSha = "a".repeat(64)
        val targetSha = validSha256
        val patchSha = "b".repeat(64)

        val releaseJson = """
            {
              "code": $remoteLongCode,
              "version": "2.0.3-major",
              "files": [
                {
                  "file_name": "ModulaMobile.apk",
                  "uri": "https://example.com/ModulaMobile.apk",
                  "arch": "all",
                  "size": 210000000,
                  "apk_sha256": "$targetSha",
                  "patch_uri": "https://example.com/p.patch",
                  "patch_size": 4000000,
                  "patch_sha256": "$patchSha",
                  "patch_from_version_code": $installedLongCode,
                  "patch_to_version_code": $remoteLongCode,
                  "patch_from_sha256": "$installedSha",
                  "patch_to_sha256": "$targetSha"
                }
              ],
              "patch_index": {
                "schemaVersion": 1,
                "patches": [
                  {
                    "fromVersionCode": $installedLongCode,
                    "toVersionCode": $remoteLongCode,
                    "patchUrl": "https://example.com/p.patch",
                    "patchSizeBytes": 4000000,
                    "patchSha256": "$patchSha",
                    "sourceSha256": "$installedSha",
                    "targetSha256": "$targetSha"
                  }
                ]
              }
            }
        """.trimIndent()
        val (url, _) = startSignedServer(releaseJson)

        val result = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            pinnedManifestKeys = testPinnedKeys,
            sdkInt = 28,
            installedVersionCode = installedLongCode,
            installedVersionName = "2.0.2-major"
        ).checkForUpdate()

        assertTrue("Expected UpdateAvailable for 64-bit versionCode on API 28+, got $result", result is UpdateCheckResult.UpdateAvailable)
        val available = result as UpdateCheckResult.UpdateAvailable
        assertEquals(installedLongCode, available.installedVersionCode)
        assertEquals(remoteLongCode, available.info.versionCode)
        assertEquals(installedLongCode, available.info.patchFromVersionCode)
        assertEquals(remoteLongCode, available.info.patchToVersionCode)
        assertEquals(1, available.info.patches.size)
        assertEquals(installedLongCode, available.info.patches[0].fromVersionCode)
        assertEquals(remoteLongCode, available.info.patches[0].toVersionCode)

        // API 26-27 devices cannot represent 64-bit versionCode > Int.MAX_VALUE -> reject explicitly
        val api26Result = UpdateChecker(
            httpClient = client,
            releaseUrl = url,
            pinnedManifestKeys = testPinnedKeys,
            sdkInt = 26,
            installedVersionCode = 2L,
            installedVersionName = "1.0.2"
        ).checkForUpdate()
        assertTrue("API 26 must reject >32-bit release versionCode explicitly, got $api26Result", api26Result is UpdateCheckResult.InvalidMetadata)

        val selected = PatchGraph.selectPayload(
            installedVersionCode = available.installedVersionCode,
            targetVersionCode = available.info.versionCode,
            installedApkSha = installedSha,
            targetApkSha = available.info.apkSha256,
            patches = available.info.patches,
            fullApkUrl = available.info.apkUrl,
            fullApkSizeBytes = available.info.apkSizeBytes,
            fullApkSha256 = available.info.apkSha256
        )
        assertTrue("Expected Patch payload, got $selected", selected is DownloadPayload.Patch)
        val patchPayload = selected as DownloadPayload.Patch
        assertEquals(installedLongCode, patchPayload.sourceVersionCode)
        assertEquals(remoteLongCode, patchPayload.targetVersionCode)

        // Installed 64-bit version must NOT falsely trigger an update for a lower 32-bit release code (20)
        val lowReleaseJson = releaseJson.replace("\"code\": $remoteLongCode", "\"code\": 20")
        val (lowUrl, _) = startSignedServer(lowReleaseJson)
        val lowResult = UpdateChecker(
            httpClient = client,
            releaseUrl = lowUrl,
            pinnedManifestKeys = testPinnedKeys,
            sdkInt = 28,
            installedVersionCode = installedLongCode,
            installedVersionName = "2.0.2-major"
        ).checkForUpdate()
        assertTrue("Installed > Int.MAX_VALUE must treat code=20 as UpToDate, got $lowResult", lowResult is UpdateCheckResult.UpToDate)
        assertEquals(installedLongCode, (lowResult as UpdateCheckResult.UpToDate).installedVersionCode)
        assertEquals(20L, lowResult.remoteVersionCode)
    }
}
