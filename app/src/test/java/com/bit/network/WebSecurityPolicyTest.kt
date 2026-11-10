package com.bit.network

import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class WebSecurityPolicyTest {

    @Test
    fun localSchemes_areBlocked() {
        assertNotNull(WebSecurityPolicy.checkUrlSafety("file:///data/data/com.bit/databases/app.db"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("content://media/external/images/media"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("bit.workspace://workspace/file.txt"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("javascript:alert(1)"))
    }

    @Test
    fun localAndIntranetHostnames_areBlocked() {
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://localhost:8080/admin"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://localhost/api"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://service.local/status"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://router.internal/config"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://device.lan/setup"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://gateway.home/"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://bit.workspace/secret"))
    }

    @Test
    fun bitWorkspace_onAnyPort_isBlocked() {
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://bit.workspace:8080/"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://bit.workspace:3000/api"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("https://bit.workspace:9999/secret"))
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://sub.bit.workspace:8000/test"))
    }

    @Test
    fun privateAndLoopbackIpSafety_areBlocked() {
        val loopback = InetAddress.getByName("127.0.0.1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(loopback))

        val rfc1918_10 = InetAddress.getByName("10.0.0.1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(rfc1918_10))

        val rfc1918_172 = InetAddress.getByName("172.16.0.1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(rfc1918_172))

        val rfc1918_192 = InetAddress.getByName("192.168.1.1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(rfc1918_192))

        val metadata = InetAddress.getByName("169.254.169.254")
        assertNotNull(WebSecurityPolicy.checkIpSafety(metadata))

        val cgnat = InetAddress.getByName("100.64.0.1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(cgnat))
    }

    @Test
    fun ipv6SpecialRanges_areBlocked() {
        val ula = InetAddress.getByName("fc00::1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(ula))

        val ulaFd = InetAddress.getByName("fd12:3456:789a::1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(ulaFd))

        val mappedLoopback = InetAddress.getByName("::ffff:127.0.0.1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(mappedLoopback))

        val mappedPrivate = InetAddress.getByName("::ffff:192.168.1.1")
        assertNotNull(WebSecurityPolicy.checkIpSafety(mappedPrivate))
    }

    @Test
    fun numericAndHexIpBypass_areBlocked() {
        // 2130706433 is 127.0.0.1 in decimal notation
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://2130706433/admin"))
        // 0x7f000001 is 127.0.0.1 in hex notation
        assertNotNull(WebSecurityPolicy.checkUrlSafety("http://0x7f000001/admin"))
    }

    @Test
    fun redirect_toLoopback_isBlocked() {
        val interceptor = WebSecurityPolicy.RedirectValidationInterceptor()
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor { chain ->
                val req = chain.request()
                if (req.url.toString() == "https://example.com/start") {
                    Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "http://127.0.0.1:8080/admin")
                        .body(ResponseBody.create(null, ""))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(ResponseBody.create(null, "OK"))
                        .build()
                }
            }
            .build()

        try {
            val req = okhttp3.Request.Builder().url("https://example.com/start").build()
            client.newCall(req).execute().use {
                fail("Must throw IOException on redirect to 127.0.0.1")
            }
        } catch (e: IOException) {
            assertTrue("Exception message must indicate redirect was blocked", e.message?.contains("Redirect target blocked") == true)
        }
    }

    @Test
    fun redirect_toLoopback_failsWithMockWebServer() {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(
            okhttp3.mockwebserver.MockResponse()
                .setResponseCode(302)
                .setHeader("Location", "http://127.0.0.1:8080/admin")
        )
        server.start()
        try {
            val client = WebSecurityPolicy.createSafeHttpClient()
            val startUrl = server.url("/start").toString()
            val req = okhttp3.Request.Builder().url(startUrl).build()

            var caught: IOException? = null
            try {
                WebSecurityPolicy.executeSafeRequest(client, req, allowTestLoopbackInitialUrl = startUrl)
            } catch (e: IOException) {
                caught = e
            }
            assertNotNull("Expected redirect to 127.0.0.1 to be blocked", caught)
            val msg = caught?.message.orEmpty()
            assertTrue(
                "Expected blocked redirect message, got: $msg",
                msg.contains("127.0.0.1") || msg.contains("loopback") || msg.contains("forbidden") || msg.contains("Redirect target blocked")
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun publicIp_isSafe() {
        val googleDns = InetAddress.getByName("8.8.8.8")
        assertNull(WebSecurityPolicy.checkIpSafety(googleDns))

        val cloudflareDns = InetAddress.getByName("1.1.1.1")
        assertNull(WebSecurityPolicy.checkIpSafety(cloudflareDns))
    }
}
