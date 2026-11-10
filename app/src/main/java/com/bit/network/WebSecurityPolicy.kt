package com.bit.network

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

object WebSecurityPolicy {

    /**
     * Validates a URL for SSRF, local file access, private IP, and intranet targets.
     * Returns null if safe, or a descriptive error reason if blocked.
     */
    fun checkUrlSafety(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "URL cannot be empty."

        val lower = trimmed.lowercase()
        if (lower.startsWith("file:") || lower.startsWith("content:") || lower.startsWith("bit.workspace:")) {
            return "Blocked: local URI scheme is not allowed ($trimmed)."
        }
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return "Blocked: only http and https protocols are supported ($trimmed)."
        }

        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return "Blocked: malformed URL ($trimmed)."

        val host = uri.host?.lowercase()?.trim('[', ']')
            ?: return "Blocked: URL missing host."

        val authority = uri.rawAuthority?.lowercase()
        if (host == "bit.workspace" || host.endsWith(".bit.workspace") ||
            authority?.startsWith("bit.workspace:") == true ||
            authority?.contains("@bit.workspace") == true ||
            lower.contains("://bit.workspace:") || lower.contains("://bit.workspace/") || lower.endsWith("://bit.workspace")
        ) {
            return "Blocked: access to workspace host is forbidden."
        }
        if (host == "localhost" || host == "0.0.0.0" || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".lan") || host.endsWith(".home")) {
            return "Blocked: access to local or intranet hostname is forbidden ($host)."
        }

        // Detect decimal or hex IP notation
        val isNumericHost = host.all { it.isDigit() } || (host.startsWith("0x") && host.drop(2).all { it in '0'..'9' || it in 'a'..'f' })
        if (isNumericHost) {
            val num = runCatching {
                if (host.startsWith("0x")) host.drop(2).toLong(16) else host.toLong()
            }.getOrNull()
            if (num != null && num in 0L..0xFFFFFFFFL) {
                val ipStr = "${(num shr 24) and 0xFF}.${(num shr 16) and 0xFF}.${(num shr 8) and 0xFF}.${num and 0xFF}"
                val err = checkIpSafety(InetAddress.getByName(ipStr))
                if (err != null) return "Blocked: numeric IP resolves to forbidden address $ipStr ($err)."
            }
        }

        // Resolve DNS and check all returned IP addresses
        val resolved = runCatching { InetAddress.getAllByName(host) }.getOrNull()
        if (resolved == null || resolved.isEmpty()) {
            return "Blocked: could not resolve host '$host' (fail-closed)."
        }

        for (addr in resolved) {
            val err = checkIpSafety(addr)
            if (err != null) {
                return "Blocked: host '$host' resolves to forbidden IP ${addr.hostAddress} ($err)."
            }
        }

        return null
    }

    /**
     * Checks if an IP address is private, loopback, link-local, carrier-grade NAT, or ULA.
     */
    fun checkIpSafety(addr: InetAddress): String? {
        if (addr.isLoopbackAddress) return "loopback address"
        if (addr.isAnyLocalAddress) return "wildcard local address"
        if (addr.isSiteLocalAddress) return "private intranet address (RFC 1918)"
        if (addr.isLinkLocalAddress) return "link-local address"

        // Handle IPv4-mapped IPv6 (::ffff:x.x.x.x)
        if (addr is Inet6Address) {
            val bytes = addr.address
            val isIpv4Mapped = (0..9).all { bytes[it] == 0.toByte() } &&
                    bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
            if (isIpv4Mapped) {
                val ipv4Bytes = bytes.copyOfRange(12, 16)
                val mapped = InetAddress.getByAddress(ipv4Bytes)
                return checkIpSafety(mapped)
            }
            // IPv6 ULA (fc00::/7)
            val firstByte = bytes[0].toInt() and 0xFF
            if ((firstByte and 0xFE) == 0xFC) {
                return "IPv6 unique local address (fc00::/7)"
            }
        }

        if (addr is Inet4Address) {
            val bytes = addr.address
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF

            // Carrier-grade NAT (100.64.0.0/10)
            if (b0 == 100 && (b1 and 0xC0) == 64) {
                return "carrier-grade NAT address (100.64.0.0/10)"
            }
            // Link-local cloud metadata (169.254.0.0/16)
            if (b0 == 169 && b1 == 254) {
                return "cloud link-local metadata address (169.254.0.0/16)"
            }
        }

        return null
    }

    /**
     * OkHttp Dns implementation that validates every IP resolved before connecting.
     */
    class SafeDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addrs = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull()
            if (addrs == null || addrs.isEmpty()) {
                throw IOException("Blocked: could not resolve host '$hostname' (fail-closed)")
            }
            for (addr in addrs) {
                val err = checkIpSafety(addr)
                if (err != null) {
                    throw IOException("Blocked: host '$hostname' resolved to forbidden IP ${addr.hostAddress} ($err)")
                }
            }
            return addrs
        }
    }

    /**
     * Redirect interceptor that checks every redirect hop URL.
     */
    class RedirectValidationInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val urlStr = request.url.toString()
            val err = checkUrlSafety(urlStr)
            if (err != null) {
                throw IOException(err)
            }
            val response = chain.proceed(request)
            // If response is a redirect, validate the location header
            if (response.isRedirect) {
                val location = response.header("Location")
                if (!location.isNullOrBlank()) {
                    val resolvedUrl = request.url.resolve(location)?.toString() ?: location
                    val redirectErr = checkUrlSafety(resolvedUrl)
                    if (redirectErr != null) {
                        response.close()
                        throw IOException("Redirect target blocked: $redirectErr")
                    }
                }
            }
            return response
        }
    }

    /**
     * Build an OkHttpClient pinned with SafeDns and with automatic redirects disabled
     * so that all redirect hops must be manually followed and validated.
     */
    fun createSafeHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .dns(SafeDns())
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /**
     * Executes an HTTP request following redirects manually hop-by-hop.
     * Validates each redirect target with WebSecurityPolicy.
     * Throws IOException if any target is blocked (e.g. 127.0.0.1, private IP, bit.workspace).
     */
    fun executeSafeRequest(
        client: OkHttpClient = createSafeHttpClient(),
        initialRequest: okhttp3.Request,
        maxHops: Int = 10,
        allowTestLoopbackInitialUrl: String? = null
    ): Response {
        var currentRequest = initialRequest
        var hops = 0

        while (true) {
            val urlStr = currentRequest.url.toString()
            if (allowTestLoopbackInitialUrl == null || urlStr != allowTestLoopbackInitialUrl) {
                val safetyErr = checkUrlSafety(urlStr)
                if (safetyErr != null) {
                    throw IOException(safetyErr)
                }
            }

            val response = client.newCall(currentRequest).execute()
            if (response.isRedirect || response.code in 300..399) {
                hops++
                if (hops > maxHops) {
                    response.close()
                    throw IOException("Too many redirects (max $maxHops)")
                }
                val location = response.header("Location")
                if (location.isNullOrBlank()) {
                    return response
                }
                val targetUrl = currentRequest.url.resolve(location)
                    ?: run {
                        response.close()
                        throw IOException("Invalid redirect Location header: '$location'")
                    }
                val targetSafetyErr = checkUrlSafety(targetUrl.toString())
                if (targetSafetyErr != null) {
                    response.close()
                    throw IOException("Redirect target blocked: $targetSafetyErr")
                }

                response.close()
                currentRequest = currentRequest.newBuilder()
                    .url(targetUrl)
                    .build()
                continue
            }

            return response
        }
    }
}
