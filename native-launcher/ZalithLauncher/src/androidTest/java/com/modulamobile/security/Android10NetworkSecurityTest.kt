package com.modulamobile.security

import android.os.Build
import android.security.NetworkSecurityPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class Android10NetworkSecurityTest {

    @Test
    fun networkSecurityPolicyEnforcesHttpsDefaultAndLoopbackOnlyOnAndroid10() {
        assertTrue("Expected Android O+ (API >= 26), got ${Build.VERSION.SDK_INT}", Build.VERSION.SDK_INT >= 26)
        val policy = NetworkSecurityPolicy.getInstance()

        // Global default and remote hosts must deny cleartext HTTP
        assertFalse("Global cleartext must be disabled", policy.isCleartextTrafficPermitted)
        assertFalse("Cleartext to example.com must be denied", policy.isCleartextTrafficPermitted("example.com"))
        assertFalse("Cleartext to github.com must be denied", policy.isCleartextTrafficPermitted("github.com"))
        assertFalse("Cleartext to login.microsoftonline.com must be denied", policy.isCleartextTrafficPermitted("login.microsoftonline.com"))
        assertFalse("Cleartext to localhost.evil.com must be denied", policy.isCleartextTrafficPermitted("localhost.evil.com"))

        // Loopback exceptions must be allowed for offline Yggdrasil / authlib-injector
        assertTrue("Cleartext to localhost must be permitted", policy.isCleartextTrafficPermitted("localhost"))
        assertTrue("Cleartext to 127.0.0.1 must be permitted", policy.isCleartextTrafficPermitted("127.0.0.1"))
    }

    @Test
    fun realLoopbackHttpRequestsSucceedOnLocalhostAnd127001() {
        for (host in listOf("localhost", "127.0.0.1")) {
            ServerSocket(0).use { server ->
                val port = server.localPort
                val serverThread = thread(start = true) {
                    try {
                        server.accept().use { socket ->
                            val out = socket.getOutputStream()
                            val body = "ok".toByteArray()
                            val response = "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()
                            out.write(response)
                            out.write(body)
                            out.flush()
                        }
                    } catch (_: Exception) {
                    }
                }
                val conn = (URL("http://$host:$port/").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                }
                try {
                    assertEquals("Expected HTTP 200 on http://$host:$port/", 200, conn.responseCode)
                } finally {
                    conn.disconnect()
                    serverThread.join(3000)
                }
            }
        }
    }
}
