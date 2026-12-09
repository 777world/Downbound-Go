package com.downbound.mobile

import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.IDN
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.net.URL
import java.util.Locale

internal class AVUnsafeUrl : IllegalArgumentException("Unsafe or non-public HTTPS destination.")

/**
 * Resolves and validates a host once, then gives OkHttp only those exact addresses.
 * TLS still uses the original hostname for SNI and certificate verification.
 */
internal object AVNetworkPolicy {
    private val connectionPool = ConnectionPool()

    fun valid(raw: String): Boolean = runCatching {
        if (raw.length !in 8..32768 || raw.any { it.isISOControl() || it.isWhitespace() }) return false
        val u = URI(raw)
        u.scheme.equals("https", true) && !u.host.isNullOrBlank() &&
            u.userInfo == null && u.port in listOf(-1, 443)
    }.getOrDefault(false)

    fun publicAddress(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress ||
            a.isSiteLocalAddress || a.isMulticastAddress) return false

        val b = a.address.map { it.toInt() and 255 }
        if (b.size == 4) {
            if (b[0] == 0 || b[0] >= 224 ||
                b[0] == 100 && b[1] in 64..127 ||
                b[0] == 192 && b[1] == 0 && b[2] == 0 ||
                b[0] == 192 && b[1] == 0 && b[2] == 2 ||
                b[0] == 192 && b[1] == 88 && b[2] == 99 ||
                b[0] == 198 && b[1] in 18..19 ||
                b[0] == 198 && b[1] == 51 && b[2] == 100 ||
                b[0] == 203 && b[1] == 0 && b[2] == 113) return false
        } else if (b.size == 16) {
            // Only global-unicast 2000::/3 is eligible; reject transition and documentation ranges too.
            if ((b[0] and 0xe0) != 0x20) return false
            if (b[0] == 0x20 && b[1] == 0x01 &&
                (b[2] and 0xfe) == 0x00) return false // IETF protocol assignments, 2001::/23
            if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0d && b[3] == 0xb8) return false
            if (b[0] == 0x20 && b[1] == 0x02) return false // 6to4
            if (b[0] == 0x3f && b[1] == 0xff && (b[2] and 0xf0) == 0x00) return false
        } else return false
        return true
    }

    internal fun resolvePublic(
        host: String,
        lookup: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) }
    ): List<InetAddress> {
        val addresses = runCatching { lookup(host).toList() }.getOrElse { throw AVUnsafeUrl() }
        if (addresses.isEmpty() || addresses.any { !publicAddress(it) }) throw AVUnsafeUrl()
        return addresses.distinctBy { it.address.joinToString(",") }
    }

    internal fun pinnedDns(host: String, addresses: List<InetAddress>): Dns {
        val expected = canonicalHost(host)
        val approved = addresses.toList()
        if (approved.isEmpty() || approved.any { !publicAddress(it) }) throw AVUnsafeUrl()
        return object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (canonicalHost(hostname) != expected) throw UnknownHostException("Unpinned destination host.")
                return approved
            }
        }
    }

    private fun canonicalHost(host: String): String {
        val unwrapped = host.removePrefix("[").removeSuffix("]")
        return runCatching { IDN.toASCII(unwrapped).lowercase(Locale.ROOT) }
            .getOrDefault(unwrapped.lowercase(Locale.ROOT))
    }

    fun openConnection(raw: String): java.net.HttpURLConnection {
        if (!valid(raw)) throw AVUnsafeUrl()
        val host = (URI(raw).host ?: throw AVUnsafeUrl()).removePrefix("[").removeSuffix("]")
        if (host.equals("localhost", true) || host.endsWith(".localhost", true) ||
            host.endsWith(".local", true)) throw AVUnsafeUrl()

        val addresses = resolvePublic(host)
        val client = OkHttpClient.Builder()
            .connectionPool(connectionPool)
            .proxy(java.net.Proxy.NO_PROXY)
            .dns(pinnedDns(host, addresses))
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        return AVPinnedHttpURLConnection(URL(raw), client)
    }

    fun requirePublic(raw: String) {
        if (!valid(raw)) throw AVUnsafeUrl()
        val host = (URI(raw).host ?: throw AVUnsafeUrl()).removePrefix("[").removeSuffix("]")
        if (host.equals("localhost", true) || host.endsWith(".localhost", true) ||
            host.endsWith(".local", true)) throw AVUnsafeUrl()
        resolvePublic(host)
    }
}