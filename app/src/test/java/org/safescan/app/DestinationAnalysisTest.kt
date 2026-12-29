package org.safescan.app

import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationAnalysisTest {
    /** Tiny local web server, so the test never contacts a real website. */
    private fun withServer(pages: Map<String, String>, test: (String) -> Unit) {
        ServerSocket(0, 20, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    while (true) server.accept().use { client ->
                        val reader = client.getInputStream().bufferedReader()
                        val path = reader.readLine().split(" ")[1]
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        val response = pages[path] ?: "HTTP/1.1 404 Not Found\r\n\r\n"
                        client.getOutputStream().write(response.replace("\r\n\r\n", "\r\nConnection: close\r\n\r\n").toByteArray())
                        client.getOutputStream().flush()
                    }
                }
            }
            test("http://127.0.0.1:${server.localPort}")
        }
    }

    private fun redirect(to: String) = "HTTP/1.1 302 Found\r\nLocation: $to\r\n\r\n"
    private fun page(html: String) = "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n\r\n$html"

    @Test
    fun followsRedirectsAndFindsAPasswordForm() = withServer(
        mapOf(
            "/1" to redirect("/2"), "/2" to redirect("/3"), "/3" to redirect("/end"),
            "/end" to page("<title>Account Login</title><form><input name=p type=\"password\"></form><iframe src=x></iframe>"),
        ),
    ) { base ->
        val result = checkDestination("$base/1") { true }
        assertTrue(result.available)
        assertEquals("$base/end", result.finalUrl)
        assertEquals(3, result.redirects)
        assertEquals(20 + 40 + 15 + 10, result.score)
    }

    @Test
    fun ordinaryPageHasNoDestinationWarning() = withServer(mapOf("/" to page("<title>Cat pictures</title><p>login account bank"))) { base ->
        val result = checkDestination("$base/") { true }
        assertEquals(0, result.score)
        assertEquals(listOf("No suspicious destination behaviour detected"), result.reasons)
    }

    @Test
    fun stopsEndlessRedirects() = withServer(mapOf("/" to redirect("/"))) { base ->
        assertEquals(35, checkDestination("$base/") { true }.score)
    }

    @Test
    fun missingPageAndDownloadsAreReported() = withServer(
        mapOf("/app" to "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.android.package-archive\r\n\r\nx"),
    ) { base ->
        assertEquals(20, checkDestination("$base/none") { true }.score)
        assertEquals(30, checkDestination("$base/app") { true }.score)
    }

    @Test
    fun privateAddressesAreNeverContacted() {
        var contacted = false
        withServer(mapOf("/" to page("x"))) { base ->
            val result = checkDestination("$base/")
            contacted = result.available
        }
        assertFalse(contacted)
        listOf("192.168.1.1", "10.0.0.1", "172.16.0.1", "127.0.0.1", "169.254.1.1", "100.64.0.1", "0.0.0.0", "::1", "fd00::1").forEach {
            assertFalse(it, isPublicAddress(InetAddress.getByName(it)))
        }
        assertTrue(isPublicAddress(InetAddress.getByName("8.8.8.8")))
    }

    @Test
    fun redirectToANonWebLinkIsNotFollowed() = withServer(mapOf("/" to redirect("file:///etc/hosts"))) { base ->
        assertFalse(checkDestination("$base/") { true }.available)
    }

    @Test
    fun subdomainsOfOneWebsiteAreTheSameSite() {
        assertTrue(sameSite("www.example.com", "example.com"))
        assertTrue(sameSite("example.com", "m.example.com"))
        assertFalse(sameSite("example.com", "badexample.com"))
        assertFalse(sameSite("bit.ly", "example.com"))
    }
}
