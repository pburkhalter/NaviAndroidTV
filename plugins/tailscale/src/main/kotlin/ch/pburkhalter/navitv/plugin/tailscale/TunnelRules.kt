package ch.pburkhalter.navitv.plugin.tailscale

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.text.Normalizer
import java.util.Locale

/**
 * Which hosts go through the tailnet (pure; JVM-tested). By the host alone: a tailnet address (100.64.0.0/10, or
 * Tailscale's IPv6 range fd7a:115c:a1e0::/48), a host the person listed (`*.example.org` lists a domain), a `.ts.net`
 * name or one under the tailnet's own MagicDNS suffix (Headscale's base domain). Other literal addresses never do.
 * The rest is the router's answer from DNS ([RESOLVE], cached): a name goes through when it resolves to a tailnet
 * address (a public name pointing into the tailnet, like play.example.com) or not at all (a name only
 * MagicDNS knows). The media library's server ([PREFER]) goes through unless it resolves to the local network only
 * (a library at the friend's own home stays reachable).
 */
internal object TunnelRules {
    enum class ByHost { TAILNET, DIRECT, RESOLVE, PREFER }

    fun byHost(rawHost: String, listed: Collection<String>, magicSuffix: String?, preferred: Collection<String> = emptyList()): ByHost {
        val host = normalize(rawHost) ?: return ByHost.DIRECT
        if (host == "localhost" || host.endsWith(".localhost")) return ByHost.DIRECT
        if (listed.any { matches(host, it) }) return ByHost.TAILNET
        literal(host)?.let { return if (isTailnet(it)) ByHost.TAILNET else ByHost.DIRECT }
        if (host.endsWith(".ts.net")) return ByHost.TAILNET
        if (!magicSuffix.isNullOrEmpty() && host.endsWith(".$magicSuffix")) return ByHost.TAILNET
        if (preferred.any { matches(host, it) }) return ByHost.PREFER
        return ByHost.RESOLVE
    }

    /** Whether a [normalize]d host could go through the tunnel at all: a name (not localhost) or a tailnet address. */
    fun mayCarry(host: String): Boolean =
        literal(host)?.let(::isTailnet) ?: (host != "localhost" && !host.endsWith(".localhost"))

    /** A home network's own address: private (RFC 1918, fc00::/7 but Tailscale's), loopback, link-local. */
    fun isLocal(addr: InetAddress): Boolean =
        addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress ||
            (addr is Inet6Address && (addr.address[0].toInt() and 0xFE) == 0xFC && !isTailnet(addr))

    /** Whether [addr] lies in the tailnet's ranges. */
    fun isTailnet(addr: InetAddress): Boolean {
        val b = addr.address
        return when (addr) {
            // 100.64.0.0/10: first byte 100, top two bits of the second 01.
            is Inet4Address -> (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 0x40
            is Inet6Address -> b.size == 16 && (b[0].toInt() and 0xFF) == 0xFD && (b[1].toInt() and 0xFF) == 0x7A &&
                (b[2].toInt() and 0xFF) == 0x11 && (b[3].toInt() and 0xFF) == 0x5C && (b[4].toInt() and 0xFF) == 0xA1 &&
                (b[5].toInt() and 0xFF) == 0xE0
            else -> false
        }
    }

    /** A literal IPv4/IPv6 address (never a DNS lookup), else null. */
    fun literal(host: String): InetAddress? {
        if (host.contains(':')) return try { InetAddress.getByName(host) } catch (e: Exception) { null }
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val p = parts[i]
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            val v = p.toInt()
            if (v > 255) return null
            bytes[i] = v.toByte()
        }
        return InetAddress.getByAddress(bytes)
    }

    /** Lower case, without brackets and a trailing dot; null when empty. */
    fun normalize(host: String): String? =
        host.trim().removePrefix("[").removeSuffix("]").removeSuffix(".").lowercase(Locale.ROOT).ifEmpty { null }

    private fun matches(host: String, entry: String): Boolean =
        if (entry.startsWith("*.")) host.endsWith(entry.substring(1)) || host == entry.substring(2) else host == entry

    /**
     * The field „Über Tailscale“: hosts, URLs or `*.domain` entries separated by commas, spaces or lines; each becomes
     * its normalized host (a URL's host, without port).
     */
    fun parseHosts(text: String): List<String> =
        text.split(',', ' ', '\n', ';', '\t').mapNotNull { hostOf(it) }.distinct()

    /** A DNS label from a device name ("Wohnzimmer-TV (Sony)" → "wohnzimmer-tv-sony"): a–z, 0–9 and dashes, ≤ 40. */
    fun dnsLabel(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-')

    /** The host of a URL or a bare host (with or without port), normalized; null when there is none. */
    fun hostOf(value: String): String? {
        var v = value.trim()
        if (v.isEmpty()) return null
        v = v.substringAfter("://")
        v = v.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        if (v.startsWith("[")) return normalize(v.substringBefore(']') + "]")
        if (v.count { it == ':' } == 1) v = v.substringBefore(':')
        return normalize(v)
    }
}
