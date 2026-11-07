package com.modulamobile.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class RemoteConfigManagerTest {

    private var server: MockHttpServer? = null
    private lateinit var client: HttpClient

    private class MockHttpServer : AutoCloseable {
        private val serverSocket = ServerSocket(0)
        val port: Int = serverSocket.localPort
        val requestCount = AtomicInteger(0)
        @Volatile var handler: ((line: String) -> Pair<Int, String>)? = null
        @Volatile private var running = true

        init {
            thread(isDaemon = true) {
                while (running) {
                    try {
                        val socket = serverSocket.accept()
                        thread(isDaemon = true) {
                            handleClient(socket)
                        }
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
                    requestCount.incrementAndGet()
                    val (status, body) = handler?.invoke(firstLine) ?: Pair(404, "404 Not Found")
                    val statusText = when (status) {
                        200 -> "OK"
                        404 -> "Not Found"
                        else -> "Internal Server Error"
                    }
                    val bodyBytes = body.toByteArray(Charsets.UTF_8)
                    val out = s.getOutputStream()
                    val header = "HTTP/1.1 $status $statusText\r\nContent-Type: application/json\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                    out.write(header.toByteArray(Charsets.UTF_8))
                    out.write(bodyBytes)
                    out.flush()
                }
            } catch (_: Exception) {}
        }

        override fun close() {
            running = false
            try {
                serverSocket.close()
            } catch (_: Exception) {}
        }
    }

    @Before
    fun setUp() {
        client = HttpClient(OkHttp)
    }

    @After
    fun tearDown() {
        try {
            client.close()
        } catch (_: Exception) {}
        try {
            server?.close()
        } catch (_: Exception) {}
    }

    @Test
    fun testHttp404FallbackToDefaults() = runBlocking {
        val s = MockHttpServer()
        s.handler = { Pair(404, "404: Not Found") }
        server = s

        val url = "http://127.0.0.1:${s.port}/remote_config.json"
        val manager = RemoteConfigManager(client, initialConfigUrl = url, autoFetchOnInit = false)

        val success = manager.fetchConfig(force = true)

        assertFalse("fetchConfig should return false for 404 response", success)
        assertFalse("lastFetchSuccess should be false", manager.lastFetchSuccess)
        val config = manager.config.value
        assertFalse("maintenanceMode should default to false", config.maintenanceMode)
        assertEquals("latestAppVersion should default to 1.0.0", "1.0.0", config.latestAppVersion)
        assertFalse("forceUpdate should default to false", config.forceUpdate)
        assertEquals("updateUrl should default to empty", "", config.updateUrl)
        assertFalse("disableSnapshots should default to false", config.disableSnapshots)
        assertNull("motdMessage should default to null", config.motdMessage)
        assertEquals(1, s.requestCount.get())
    }

    @Test
    fun testHttp500FallbackToDefaults() = runBlocking {
        val s = MockHttpServer()
        s.handler = { Pair(500, "500 Internal Server Error") }
        server = s

        val url = "http://127.0.0.1:${s.port}/remote_config.json"
        val manager = RemoteConfigManager(client, initialConfigUrl = url, autoFetchOnInit = false)

        val success = manager.fetchConfig(force = true)

        assertFalse("fetchConfig should return false for 500 response", success)
        assertFalse("lastFetchSuccess should be false", manager.lastFetchSuccess)
        val config = manager.config.value
        assertEquals("1.0.0", config.latestAppVersion)
        assertFalse(config.maintenanceMode)
        assertEquals(1, s.requestCount.get())
    }

    @Test
    fun testMalformedJsonFallbackToDefaults() = runBlocking {
        val s = MockHttpServer()
        s.handler = { Pair(200, "{ malformed: json, [missing bracket") }
        server = s

        val url = "http://127.0.0.1:${s.port}/remote_config.json"
        val manager = RemoteConfigManager(client, initialConfigUrl = url, autoFetchOnInit = false)

        val success = manager.fetchConfig(force = true)

        assertFalse("fetchConfig should return false for malformed JSON", success)
        assertFalse("lastFetchSuccess should be false", manager.lastFetchSuccess)
        val config = manager.config.value
        assertEquals("1.0.0", config.latestAppVersion)
        assertFalse(config.maintenanceMode)
        assertEquals(1, s.requestCount.get())
    }

    @Test
    fun testValidJsonLoadsConfiguration() = runBlocking {
        val json = """
            {
                "maintenanceMode": true,
                "latestAppVersion": "1.0.27",
                "forceUpdate": true,
                "updateUrl": "https://modula-mobile.com/release/1.0.27.apk",
                "disableSnapshots": true,
                "motdMessage": "Welcome to Modula Mobile 1.0.27"
            }
        """.trimIndent()
        val s = MockHttpServer()
        s.handler = { Pair(200, json) }
        server = s

        val url = "http://127.0.0.1:${s.port}/remote_config.json"
        val manager = RemoteConfigManager(client, initialConfigUrl = url, autoFetchOnInit = false)

        val success = manager.fetchConfig(force = true)

        assertTrue("fetchConfig should return true for valid 200 JSON", success)
        assertTrue("lastFetchSuccess should be true", manager.lastFetchSuccess)
        val config = manager.config.value
        assertTrue("maintenanceMode should be true", config.maintenanceMode)
        assertEquals("1.0.27", config.latestAppVersion)
        assertTrue("forceUpdate should be true", config.forceUpdate)
        assertEquals("https://modula-mobile.com/release/1.0.27.apk", config.updateUrl)
        assertTrue("disableSnapshots should be true", config.disableSnapshots)
        assertEquals("Welcome to Modula Mobile 1.0.27", config.motdMessage)
        assertEquals(1, s.requestCount.get())
    }

    @Test
    fun testOfflineOrUnreachableEndpointFallback() = runBlocking {
        // Point to an unallocated local port where no server is listening
        val deadUrl = "http://127.0.0.1:59999/remote_config.json"
        val manager = RemoteConfigManager(client, initialConfigUrl = deadUrl, autoFetchOnInit = false)

        val success = manager.fetchConfig(force = true)

        assertFalse("fetchConfig should safely handle connection failures", success)
        assertFalse("lastFetchSuccess should be false", manager.lastFetchSuccess)
        val config = manager.config.value
        assertEquals("1.0.0", config.latestAppVersion)
        assertFalse(config.maintenanceMode)
    }

    @Test
    fun testRequestThrottlingCooldownOnFailure() = runBlocking {
        val s = MockHttpServer()
        s.handler = { Pair(404, "404 Not Found") }
        server = s

        val url = "http://127.0.0.1:${s.port}/remote_config.json"
        val manager = RemoteConfigManager(client, initialConfigUrl = url, autoFetchOnInit = false)

        // Attempt 1: fetch fails
        val firstResult = manager.fetchConfig(force = false)
        assertFalse(firstResult)
        assertEquals(1, s.requestCount.get())

        // Attempt 2: immediate subsequent fetch without force flag should be throttled
        val throttledResult = manager.fetchConfig(force = false)
        assertFalse(throttledResult)
        assertEquals("Request count should not increase due to failure cooldown throttling", 1, s.requestCount.get())

        // Attempt 3: forced fetch should bypass cooldown
        val forcedResult = manager.fetchConfig(force = true)
        assertFalse(forcedResult)
        assertEquals("Forced fetch should bypass cooldown and hit server", 2, s.requestCount.get())
    }

    @Test
    fun testRequestThrottlingCacheOnSuccess() = runBlocking {
        val json = """{"maintenanceMode": false, "latestAppVersion": "1.0.26"}"""
        val s = MockHttpServer()
        s.handler = { Pair(200, json) }
        server = s

        val url = "http://127.0.0.1:${s.port}/remote_config.json"
        val manager = RemoteConfigManager(client, initialConfigUrl = url, autoFetchOnInit = false)

        // Attempt 1: fetch succeeds
        val firstResult = manager.fetchConfig(force = false)
        assertTrue(firstResult)
        assertEquals(1, s.requestCount.get())

        // Attempt 2: immediate subsequent fetch without force flag should use cached success
        val cachedResult = manager.fetchConfig(force = false)
        assertTrue(cachedResult)
        assertEquals("Request count should not increase due to success cache lifetime", 1, s.requestCount.get())

        // Attempt 3: forced fetch should bypass cache
        val forcedResult = manager.fetchConfig(force = true)
        assertTrue(forcedResult)
        assertEquals("Forced fetch should bypass cache and hit server", 2, s.requestCount.get())
    }
}
