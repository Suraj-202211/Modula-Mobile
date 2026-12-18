package com.modulamobile.security

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.subtle.Ed25519Sign
import com.modulamobile.updater.UpdateCheckResult
import com.modulamobile.updater.UpdateChecker
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class Android10Ed25519RuntimeTest {

    private val validSha256 = "2897bc9f1aa513b4bca67b34cd30c847bcf3c54e2e346b76f03f172ac8dc2a86"

    private class LoopbackManifestServer(
        private val handler: (String) -> Pair<Int, String>
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0)
        val port: Int = serverSocket.localPort
        @Volatile private var running = true

        init {
            thread(isDaemon = true) {
                while (running) {
                    try {
                        val socket = serverSocket.accept()
                        thread(isDaemon = true) { handle(socket) }
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }

        private fun handle(socket: Socket) {
            try {
                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val firstLine = reader.readLine() ?: return
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val (status, body) = handler(firstLine)
                    val statusText = if (status == 200) "OK" else "Not Found"
                    val bodyBytes = body.toByteArray(Charsets.UTF_8)
                    val header = "HTTP/1.1 $status $statusText\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Length: ${bodyBytes.size}\r\n" +
                        "Connection: close\r\n\r\n"
                    s.getOutputStream().apply {
                        write(header.toByteArray(Charsets.UTF_8))
                        write(bodyBytes)
                        flush()
                    }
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

    private fun signEnvelope(
        manifestBytes: ByteArray,
        target: String,
        keyId: String,
        signer: Ed25519Sign
    ): String {
        val signedMessage = ManifestTrustPolicy.buildSignedMessage(target, manifestBytes)
        val sigB64 = Base64.getEncoder().encodeToString(signer.sign(signedMessage))
        val sha = ManifestTrustPolicy.sha256Hex(manifestBytes)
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

    @Test
    fun testEd25519VerificationAndFailClosedBehaviorOnAndroid10Runtime() = runBlocking {
        assertTrue("Expected API >= 26, was ${Build.VERSION.SDK_INT}", Build.VERSION.SDK_INT >= 26)

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installedCodeBefore = UpdateChecker.getInstalledVersionCode(context)

        // 1. Verify pinned production key decodes cleanly on Android ART
        val prodKey = ManifestTrustPolicy.PINNED_KEYS["modula-ota-2026-k1"]
        assertNotNull("Production pinned key must exist", prodKey)
        assertEquals(32, ManifestTrustPolicy.decodeEd25519PublicKey(prodKey!!.publicKeyBase64).size)

        // 2. Generate ephemeral test keypair on device & verify Tink Ed25519Sign/Verify on Android 10
        val kp = Ed25519Sign.KeyPair.newKeyPair()
        val signer = Ed25519Sign(kp.privateKey)
        val keyId = "android10-test-k1"
        val pinnedKeys = mapOf(
            keyId to PinnedManifestKey(
                keyId = keyId,
                publicKeyBase64 = Base64.getEncoder().encodeToString(kp.publicKey),
                status = ManifestKeyStatus.ACTIVE,
                minVersionCode = 1
            )
        )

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
        val releaseSig = signEnvelope(
            releaseJson.toByteArray(Charsets.UTF_8),
            ManifestTrustPolicy.TARGET_RELEASE_JSON,
            keyId,
            signer
        )

        val client = HttpClient(OkHttp) {
            install(HttpTimeout) {
                connectTimeoutMillis = 5_000
                requestTimeoutMillis = 10_000
                socketTimeoutMillis = 10_000
            }
        }

        try {
            // 2a. Valid signed manifest accepted on Android 10
            LoopbackManifestServer { line ->
                when {
                    line.startsWith("GET /release.json.sig ") -> 200 to releaseSig
                    line.startsWith("GET /release.json ") -> 200 to releaseJson
                    else -> 404 to "Not Found"
                }
            }.use { srv ->
                val result = UpdateChecker(
                    httpClient = client,
                    releaseUrl = "http://127.0.0.1:${srv.port}/release.json",
                    pinnedManifestKeys = pinnedKeys,
                    installedVersionCode = 1,
                    installedVersionName = "1.0.0"
                ).checkForUpdate()
                assertTrue("Expected UpdateAvailable on Android 10, got $result", result is UpdateCheckResult.UpdateAvailable)
            }

            // 2b. Tampered manifest rejected on Android 10
            val tamperedJson = releaseJson.replace("\"code\": 2", "\"code\": 99")
            LoopbackManifestServer { line ->
                when {
                    line.startsWith("GET /release.json.sig ") -> 200 to releaseSig
                    line.startsWith("GET /release.json ") -> 200 to tamperedJson
                    else -> 404 to "Not Found"
                }
            }.use { srv ->
                val result = UpdateChecker(
                    httpClient = client,
                    releaseUrl = "http://127.0.0.1:${srv.port}/release.json",
                    pinnedManifestKeys = pinnedKeys,
                    installedVersionCode = 1,
                    installedVersionName = "1.0.0"
                ).checkForUpdate()
                assertTrue("Expected InvalidMetadata on tampered manifest, got $result", result is UpdateCheckResult.InvalidMetadata)
            }

            // 2c. Missing signature rejected fail-closed on Android 10
            LoopbackManifestServer { line ->
                when {
                    line.startsWith("GET /release.json ") -> 200 to releaseJson
                    else -> 404 to "Not Found"
                }
            }.use { srv ->
                val result = UpdateChecker(
                    httpClient = client,
                    releaseUrl = "http://127.0.0.1:${srv.port}/release.json",
                    pinnedManifestKeys = pinnedKeys,
                    installedVersionCode = 1,
                    installedVersionName = "1.0.0"
                ).checkForUpdate()
                assertTrue("Expected InvalidMetadata on missing .sig, got $result", result is UpdateCheckResult.InvalidMetadata)
            }
        } finally {
            client.close()
        }

        // 3. Installed launcher remains unchanged after failed discovery checks
        assertEquals(installedCodeBefore, UpdateChecker.getInstalledVersionCode(context))
    }
}
