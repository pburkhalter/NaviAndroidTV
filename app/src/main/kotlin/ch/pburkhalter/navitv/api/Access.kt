package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.core.net.Tls
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest

/** Who calls the API: the admin token (secret "api", set over adb), a paired client, a client IP in `api.allow`, nobody. */
enum class Principal { ADMIN, CLIENT, ALLOWED_IP, NONE }

/**
 * The API's access decisions, without Android classes (tested on the JVM). Where tokens are sent (service addresses,
 * certificate pins) and the API's own reach (`api.*`) change only on the TV, on the phone setup page or over adb: a
 * paired client could otherwise point a service at its own host and collect the token with the next request.
 */
object Access {
    /**
     * [bearer] is the request's token ("" when none), [admin] the stored admin token ([adminStored]). The IP allow-list
     * never applies to [proxied] requests (a home's reverse proxy often runs on the same host as Home Assistant, so
     * allowing that IP would let everything coming through the proxy in without a token), nor to a [browser]'s (a page
     * on an allowed host, or a DNS rebinding page, would get the API without a token). No loopback exemption: every app
     * on the box could otherwise use the API.
     */
    fun principal(bearer: String, admin: String, paired: (String) -> Boolean, proxied: Boolean, remote: String?, allow: List<String>,
                  browser: Boolean = false): Principal {
        if (isAdmin(bearer, admin)) return Principal.ADMIN
        if (bearer.isNotEmpty() && paired(bearer)) return Principal.CLIENT
        if (proxied || browser) return Principal.NONE
        return if (remote != null && remote in allow) Principal.ALLOWED_IP else Principal.NONE
    }

    /** How the admin token is kept (secret "api"): its SHA-256, so a copy of secrets.json does not hold the token. */
    fun adminStored(token: String): String = if (token.isEmpty()) "" else HASHED + Tls.sha256Hex(token.toByteArray())

    /** Whether [stored] is kept as [adminStored] makes it (a token stored before 2026-11-28 is the token itself). */
    fun isHashed(stored: String) = stored.startsWith(HASHED)

    /** [bearer] is the admin token kept as [stored] (constant time; a token kept as itself still counts until migrated). */
    fun isAdmin(bearer: String, stored: String): Boolean {
        if (bearer.isEmpty() || stored.isEmpty()) return false
        val want = if (isHashed(stored)) stored else adminStored(stored)
        return MessageDigest.isEqual(adminStored(bearer).toByteArray(), want.toByteArray())
    }

    /**
     * Whether a request comes from a browser page: it sends an `Origin`, or it was addressed by a name ([host], the
     * `Host` header) rather than the box's IP address (a page that rebinds its own name to the box's address).
     */
    fun fromBrowser(origin: String?, host: String?): Boolean = origin != null || host == null || !ADDRESS_HOST.matches(host)

    /**
     * Whether [origin] (the `Origin` header, null = none) is the request's own ([host], the `Host` header): a page of
     * another site may not drive the API or MCP (the MCP spec asks servers to check it), and may not post to the phone
     * page. Scheme and port as the browser wrote them; only the authority is compared (a reverse proxy may end TLS).
     */
    fun sameOrigin(origin: String?, host: String?): Boolean {
        if (origin == null) return true
        val a = try { URI(origin).rawAuthority } catch (e: Exception) { null } ?: return false
        return host != null && a.equals(host, ignoreCase = true)
    }

    /**
     * Whether a phone page request is a cross-site one (CSRF): a POST or PUT whose `Origin` is not its own, or, without
     * an `Origin`, whose `Sec-Fetch-Site` ([fetchSite]) is not same-origin. Without either header (curl, an old browser)
     * it passes: the session cookie is `SameSite=Lax` too.
     */
    fun crossSite(method: String, origin: String?, fetchSite: String?, host: String?): Boolean {
        if (method != "POST" && method != "PUT") return false
        if (origin != null) return !sameOrigin(origin, host)
        return fetchSite != null && fetchSite != "same-origin" && fetchSite != "none"
    }

    /**
     * Why a caller may not set [key] of [plugin]'s setup over the API (`navi_setup_input`), null = it may. [offered]: the
     * keys the plugin offers (its fields, its phone page's inputs and actions), anything else is a typo or a probe (400).
     * [guarded]: its secret fields and inputs, addresses and [protectedKey]s — a paired client could otherwise swap a
     * token or point a service (or the tunnel) at its own host; only the [admin] token or the phone page set them (403).
     */
    fun setupInputRefusal(admin: Boolean, plugin: String, key: String, offered: Set<String>, guarded: Set<String>): ApiError? = when {
        key !in offered -> ApiError(400, "unknown key '$key' for $plugin")
        !admin && key in guarded -> ApiError(403, "'$plugin.$key' can only be set with the admin token or on the phone setup page")
        else -> null
    }

    /**
     * Secrets are written over REST only with the admin token: a paired client could otherwise plant an admin token that
     * outlives its own revocation, or replace a service's token. The phone page and adb write them their own way.
     */
    fun maySetSecret(p: Principal) = p == Principal.ADMIN

    /**
     * Clients are minted (`POST /api/v1/clients`, without the TV's prompt), listed and removed over REST only with the
     * admin token: a paired client could otherwise give itself tokens that outlive its own revocation, or revoke others.
     */
    fun mayManageClients(p: Principal) = p == Principal.ADMIN

    /**
     * The first key of [patch] an API client may not change, or null: `api.*`, and per plugin the keys
     * [protectedKeys] names (`Plugin.protectedKeys`). Replacing or removing all of `plugins` or one plugin's section
     * (null, a string …) would drop those keys with it, so it counts as changing them.
     */
    fun protectedKey(patch: JSONObject, protectedKeys: (pluginId: String) -> Set<String>): String? {
        if (patch.has("api")) return "api"
        if (!patch.has("plugins")) return null
        val plugins = patch.opt("plugins") as? JSONObject ?: return "plugins"
        for (id in plugins.keys()) {
            val p = plugins.opt(id) as? JSONObject ?: return "plugins.$id"
            val keys = protectedKeys(id)
            for (k in p.keys()) if (k in keys) return "plugins.$id.$k"
        }
        return null
    }

    /**
     * [raw] as a service address, or null when it is none: `http(s)://host[:port][/path]` without a trailing slash (so
     * "http://x/" and "http://x" are the same server), or a bare host name or IP with an optional port. No user info,
     * query or fragment: they have no place in a server address.
     */
    fun normalizeAddress(raw: String): String? {
        val v = raw.trim()
        if (v.isEmpty() || v.any { it.isWhitespace() || it.code < 0x20 }) return null
        if ("://" in v) {
            val u = try { URI(v) } catch (e: Exception) { return null }
            val scheme = u.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            val authority = u.rawAuthority ?: return null
            if (authority.isEmpty() || '@' in authority || u.rawQuery != null || u.rawFragment != null) return null
            return v.trimEnd('/')
        }
        val host = v.substringBefore(':')
        val port = v.substringAfter(':', "")
        if (!HOST.matches(host)) return null
        if (port.isNotEmpty() && port.toIntOrNull()?.takeIf { it in 1..65535 } == null) return null
        return v
    }

    /**
     * Whether [address] (as [normalizeAddress] keeps it) sends its token in the clear across the internet: `http://` to a
     * host that is no LAN or tunnel address (private, link-local, loopback and CGNAT/Tailscale IPv4 ranges, IPv6 ULA and
     * link-local, single-label names and `.local`, `.lan`, `.home`, `.home.arpa`, `.internal`, `.ts.net`). By name only:
     * nothing is looked up. The phone page saves it anyway and says so.
     */
    fun cleartextOutside(address: String): Boolean {
        val v = address.trim()
        if (!v.lowercase().startsWith("http://")) return false
        val host = (try { URI(v).host } catch (e: Exception) { null } ?: return false).lowercase().trim('[', ']').trimEnd('.')
        if (host.contains(':')) return !(host == "::1" || host.startsWith("fd") || host.startsWith("fc") || host.startsWith("fe80"))
        val ip = host.split('.').mapNotNull { it.toIntOrNull()?.takeIf { n -> n in 0..255 } }
        if (ip.size == 4 && host.count { it == '.' } == 3) return !(ip[0] == 10 || ip[0] == 127 || ip[0] == 192 && ip[1] == 168 || ip[0] == 172 && ip[1] in 16..31 ||
            ip[0] == 169 && ip[1] == 254 || ip[0] == 100 && ip[1] in 64..127)
        return '.' in host && LAN_SUFFIXES.none { host.endsWith(it) }
    }

    private val LAN_SUFFIXES = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".ts.net")

    private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9_-]{0,62})(\\.[A-Za-z0-9_-]{1,63})*\\.?$")

    /** A `Host` header that is an IP address with an optional port ("192.168.1.50:8765", "[fd00::5]:8765"). */
    private val ADDRESS_HOST = Regex("^(\\d{1,3}(\\.\\d{1,3}){3}|\\[[0-9A-Fa-f:.]+])(:\\d{1,5})?$")
    private const val HASHED = "sha256:"
}
