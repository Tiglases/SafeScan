package org.safescan.app

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale

/** What SafeScan learned by contacting the link, without showing or running the page. */
internal data class DestinationResult(
    val available: Boolean,
    val finalUrl: String,
    val redirects: Int,
    val score: Int,
    val reasons: List<String>,
)

private const val MAX_REDIRECTS = 5
private const val MAX_PAGE_BYTES = 100_000
private val RedirectCodes = setOf(301, 302, 303, 307, 308)
private val PageKeywords = listOf(
    "login", "log in", "signin", "sign in", "verify", "confirm", "update", "paypal",
    "comcast", "bank", "account", "security", "authenticate",
)
private val DownloadTypes = listOf(
    "octet-stream", "vnd.android.package-archive", "x-msdownload", "x-msdos-program",
    "zip", "x-rar", "x-7z", "java-archive", "x-msi",
)

/** Follows redirects one by one, then reads at most 100 KB of the final page as plain text. */
internal fun checkDestination(
    startUrl: String,
    timeoutMs: Int = 4_000,
    isAllowedHost: (String) -> Boolean = ::resolvesToPublicAddress,
): DestinationResult {
    var current = startUrl
    var redirects = 0
    val deadline = System.nanoTime() + timeoutMs * 2_000_000L
    try {
        while (true) {
            val url = URL(current)
            if (url.protocol != "http" && url.protocol != "https") {
                return unavailable(current, redirects, "The link leads to something that is not a web page.")
            }
            if (!isAllowedHost(url.host)) {
                return unavailable(current, redirects, "Destination not opened because it points to a private or local address.")
            }
            val connection = url.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = timeoutMs
                connection.readTimeout = timeoutMs
                connection.useCaches = false
                connection.setRequestProperty("User-Agent", "SafeScan-QR-Safety-Checker")
                val status = connection.responseCode
                val location = connection.getHeaderField("Location")
                if (status in RedirectCodes && !location.isNullOrBlank()) {
                    redirects += 1
                    current = URL(url, location).toString()
                    if (redirects > MAX_REDIRECTS || System.nanoTime() > deadline) {
                        return DestinationResult(true, current, redirects, 35, listOf("Too many redirects before reaching a page"))
                    }
                    continue
                }
                val type = connection.contentType.orEmpty().lowercase(Locale.ROOT)
                val html = if (status < 400 && "text/html" in type) readPage(connection, deadline) else ""
                val (score, reasons) = analyzeDestination(
                    startUrl, current, redirects, status, type,
                    connection.getHeaderField("Content-Disposition").orEmpty(), html,
                )
                return DestinationResult(true, current, redirects, score, reasons)
            } finally {
                connection.disconnect()
            }
        }
    } catch (_: UnknownHostException) {
        return unavailable(current, redirects, "Destination not checked: the site was not found or the phone is offline.")
    } catch (_: Exception) {
        return unavailable(current, redirects, "Destination not checked: the site did not respond properly.")
    }
}

/** Scores destination behaviour. Keep in step with fetch_and_analyze in engine3.py. */
internal fun analyzeDestination(
    startUrl: String,
    finalUrl: String,
    redirects: Int,
    status: Int,
    contentType: String,
    contentDisposition: String,
    html: String,
): Pair<Int, List<String>> {
    var score = 0
    val reasons = mutableListOf<String>()
    if (redirects >= 3) { score += 20; reasons += "Redirects $redirects times before the final page" }
    if (!sameSite(URL(startUrl).host, URL(finalUrl).host)) {
        score += 15; reasons += "Final site is different from the scanned link: ${URL(finalUrl).host}"
    }
    if (status >= 400) { score += 20; reasons += "Destination returned an error (HTTP $status)" }
    if (contentDisposition.trim().startsWith("attachment", ignoreCase = true) || DownloadTypes.any { it in contentType }) {
        score += 30; reasons += "Destination starts a file download"
    }
    if (html.isNotEmpty()) {
        if (Regex("<input\\b[^>]*\\btype\\s*=\\s*[\"']?password", RegexOption.IGNORE_CASE).containsMatchIn(html)) {
            score += 40; reasons += "Page asks for a password"
        }
        val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.get(1).orEmpty().lowercase(Locale.ROOT)
        if (PageKeywords.any { it in title }) { score += 15; reasons += "Page title uses login or account wording" }
        if (Regex("<iframe\\b", RegexOption.IGNORE_CASE).containsMatchIn(html)) {
            score += 10; reasons += "Page loads another page inside it (iframe)"
        }
    }
    if (reasons.isEmpty()) reasons += "No suspicious destination behaviour detected"
    return score.coerceAtMost(100) to reasons
}

/** "www.example.com" and "m.example.com" count as the same site as "example.com". */
internal fun sameSite(first: String, second: String): Boolean {
    val a = first.lowercase(Locale.ROOT).removePrefix("www.")
    val b = second.lowercase(Locale.ROOT).removePrefix("www.")
    return a == b || a.endsWith(".$b") || b.endsWith(".$a")
}

/** Stops a QR code from making the phone contact its own network, such as a home router. */
internal fun resolvesToPublicAddress(host: String): Boolean {
    val addresses = InetAddress.getAllByName(host.removeSurrounding("[", "]"))
    return addresses.isNotEmpty() && addresses.all(::isPublicAddress)
}

internal fun isPublicAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress
    ) return false
    val bytes = address.address.map { it.toInt() and 0xFF }
    return if (bytes.size == 4) {
        bytes[0] != 0 && bytes[0] < 224 && !(bytes[0] == 100 && bytes[1] in 64..127)
    } else {
        bytes[0] and 0xFE != 0xFC
    }
}

private fun readPage(connection: HttpURLConnection, deadline: Long): String {
    val output = ByteArrayOutputStream()
    connection.inputStream.use { input ->
        val buffer = ByteArray(8_192)
        while (output.size() < MAX_PAGE_BYTES && System.nanoTime() < deadline) {
            val count = input.read(buffer, 0, minOf(buffer.size, MAX_PAGE_BYTES - output.size()))
            if (count < 0) break
            output.write(buffer, 0, count)
        }
    }
    return output.toString("UTF-8")
}

private fun unavailable(url: String, redirects: Int, reason: String) =
    DestinationResult(false, url, redirects, 0, listOf(reason))
