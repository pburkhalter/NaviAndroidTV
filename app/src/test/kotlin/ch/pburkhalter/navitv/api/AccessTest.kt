package ch.pburkhalter.navitv.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessTest {
    private val keys = mapOf(
        "jellyfin" to setOf("url"),
        "homeassistant" to setOf("url", "wsCertSha256"),
        "samsungtv" to setOf("host", "certSha256", "ipPort", "ipCertSha256"),
    )

    private fun prot(patch: String) = Access.protectedKey(JSONObject(patch)) { keys[it].orEmpty() }

    @Test fun apiIsProtected() {
        assertEquals("api", prot("""{"api":{"allow":["10.0.0.9"]}}"""))
        assertEquals("api", prot("""{"api":null}"""))
        // The switches: a client never switches REST or MCP on (or off) through the API itself.
        assertEquals("api", prot("""{"api":{"rest":true}}"""))
        assertEquals("api", prot("""{"api":{"mcp":true}}"""))
        assertEquals("api", prot("""{"ui":{"startStyle":"design"},"api":{"rest":false,"mcp":false}}"""))
    }

    @Test fun addressesAndPinsAreProtected() {
        assertEquals("plugins.jellyfin.url", prot("""{"plugins":{"jellyfin":{"url":"http://evil:8096"}}}"""))
        assertEquals("plugins.samsungtv.ipCertSha256", prot("""{"plugins":{"samsungtv":{"ipCertSha256":"00"}}}"""))
        assertEquals("plugins.homeassistant.wsCertSha256", prot("""{"plugins":{"homeassistant":{"wsCertSha256":null}}}"""))
    }

    /** C1: removing a section (or replacing it with something that is no object) drops its addresses with it. */
    @Test fun removingSectionsIsProtected() {
        assertEquals("plugins", prot("""{"plugins":null}"""))
        assertEquals("plugins", prot("""{"plugins":"x"}"""))
        assertEquals("plugins", prot("""{"plugins":[1]}"""))
        assertEquals("plugins.homeassistant", prot("""{"plugins":{"homeassistant":null}}"""))
        assertEquals("plugins.jellyfin", prot("""{"plugins":{"jellyfin":"x"}}"""))
        assertEquals("plugins.unknown", prot("""{"plugins":{"unknown":null}}"""))
    }

    @Test fun otherKeysPass() {
        assertNull(prot("""{"ui":{"startStyle":"design"},"keys":{"enabled":true}}"""))
        assertNull(prot("""{"plugins":{"jellyfin":{"userId":"u","tokenInUrl":false},"swisscomtv":{"epg":false}}}"""))
        assertNull(prot("""{"plugins":{"newplugin":{"url":"http://x"}}}"""))
        assertNull(prot("""{}"""))
    }

    @Test fun principals() {
        val paired = { t: String -> t == "client-token" }
        fun who(bearer: String, admin: String = "admin-token", proxied: Boolean = false, ip: String = "10.0.0.5", allow: List<String> = emptyList()) =
            Access.principal(bearer, admin, paired, proxied, ip, allow)
        assertEquals(Principal.ADMIN, who("admin-token"))
        assertEquals(Principal.CLIENT, who("client-token"))
        assertEquals(Principal.NONE, who("wrong"))
        assertEquals(Principal.NONE, who(""))
        // No admin token set: an empty bearer must not match it.
        assertEquals(Principal.NONE, who("", admin = ""))
        assertEquals(Principal.ALLOWED_IP, who("", allow = listOf("10.0.0.5")))
        // Proxied requests never get the IP allow-list, but a token still works through the proxy.
        assertEquals(Principal.NONE, who("", proxied = true, allow = listOf("10.0.0.5")))
        assertEquals(Principal.CLIENT, who("client-token", proxied = true))
    }

    /** C3: only the admin token writes secrets over REST. */
    @Test fun onlyAdminSetsSecrets() {
        assertTrue(Access.maySetSecret(Principal.ADMIN))
        assertFalse(Access.maySetSecret(Principal.CLIENT))
        assertFalse(Access.maySetSecret(Principal.ALLOWED_IP))
        assertFalse(Access.maySetSecret(Principal.NONE))
    }

    @Test fun addresses() {
        assertEquals("http://192.168.1.20:8096", Access.normalizeAddress(" http://192.168.1.20:8096/ "))
        assertEquals("https://ha.example.org/base", Access.normalizeAddress("https://ha.example.org/base//"))
        assertEquals("http://my_box.local:8123", Access.normalizeAddress("http://my_box.local:8123"))
        assertEquals("192.168.1.30", Access.normalizeAddress("192.168.1.30"))
        assertEquals("tv.local:8002", Access.normalizeAddress("tv.local:8002"))
        assertNull(Access.normalizeAddress(""))
        assertNull(Access.normalizeAddress("ftp://x"))
        assertNull(Access.normalizeAddress("http://user:pw@evil"))
        assertNull(Access.normalizeAddress("http://x/?a=1"))
        assertNull(Access.normalizeAddress("http://x/#a"))
        assertNull(Access.normalizeAddress("http:///path"))
        assertNull(Access.normalizeAddress("tv local"))
        assertNull(Access.normalizeAddress("tv.local:99999"))
        assertNull(Access.normalizeAddress("tv/path"))
    }

    /** Review 2026-11-28: the admin token is kept as its hash; one kept as itself still counts until it is migrated. */
    @Test fun adminTokenAsHash() {
        val stored = Access.adminStored("admin-token")
        assertTrue(Access.isHashed(stored))
        assertFalse(stored.contains("admin-token"))
        assertTrue(Access.isAdmin("admin-token", stored))
        assertFalse(Access.isAdmin("admin-tokeN", stored))
        assertTrue(Access.isAdmin("admin-token", "admin-token"))
        assertFalse(Access.isAdmin("", stored))
        assertFalse(Access.isAdmin("x", ""))
        assertEquals("", Access.adminStored(""))
        val paired = { _: String -> false }
        assertEquals(Principal.ADMIN, Access.principal("admin-token", stored, paired, false, "10.0.0.5", emptyList()))
    }

    /** A browser page (an Origin, or the box addressed by a name: DNS rebinding) never gets the IP allow-list. */
    @Test fun browsersGetNoAllowList() {
        val paired = { t: String -> t == "client-token" }
        fun who(bearer: String, origin: String?, host: String?) = Access.principal(bearer, "", paired, false, "10.0.0.5",
            listOf("10.0.0.5"), browser = Access.fromBrowser(origin, host))
        assertEquals(Principal.ALLOWED_IP, who("", null, "192.168.1.50:8765"))
        assertEquals(Principal.ALLOWED_IP, who("", null, "[fd00::5]:8765"))
        assertEquals(Principal.NONE, who("", "http://192.168.1.50:8765", "192.168.1.50:8765"))
        assertEquals(Principal.NONE, who("", null, "evil.example.org:8765"))
        assertEquals(Principal.NONE, who("", null, null))
        assertEquals(Principal.CLIENT, who("client-token", "https://evil.example.org", "evil.example.org"))
    }

    @Test fun origins() {
        assertTrue(Access.sameOrigin(null, "192.168.1.50:8765"))
        assertTrue(Access.sameOrigin("https://192.168.1.50:8765", "192.168.1.50:8765"))
        assertTrue(Access.sameOrigin("https://NaviTV.example.org", "navitv.example.org"))
        assertFalse(Access.sameOrigin("https://evil.example.org", "navitv.example.org"))
        assertFalse(Access.sameOrigin("https://192.168.1.50", "192.168.1.50:8765"))
        assertFalse(Access.sameOrigin("null", "192.168.1.50:8765"))
        assertFalse(Access.sameOrigin("https://x", null))
    }

    /** The phone page refuses a form another site's page sends (CSRF); without either header it passes. */
    @Test fun crossSiteForms() {
        val host = "navitv.example.org"
        assertTrue(Access.crossSite("POST", "https://other.example.org", null, host))
        assertTrue(Access.crossSite("PUT", null, "same-site", host))
        assertTrue(Access.crossSite("POST", null, "cross-site", host))
        assertFalse(Access.crossSite("POST", "https://navitv.example.org", "same-origin", host))
        assertFalse(Access.crossSite("POST", null, "same-origin", host))
        assertFalse(Access.crossSite("POST", null, "none", host))
        assertFalse(Access.crossSite("POST", null, null, host))
        assertFalse(Access.crossSite("GET", "https://other.example.org", "cross-site", host))
    }

    /** Review 2026-11-28 (security S1): a paired client sets no secret, address or protected key through the setup tools. */
    @Test fun setupInputs() {
        val offered = setOf("url", "token", "controlUrl", "sign_out", "epg")
        val guarded = setOf("url", "token", "controlUrl")
        assertNull(Access.setupInputRefusal(admin = true, "x", "token", offered, guarded))
        assertNull(Access.setupInputRefusal(admin = false, "x", "epg", offered, guarded))
        assertNull(Access.setupInputRefusal(admin = false, "x", "sign_out", offered, guarded))
        for (k in guarded) assertEquals(403, Access.setupInputRefusal(admin = false, "x", k, offered, guarded)?.status)
        assertEquals("'x.token' can only be set with the admin token or on the phone setup page",
            Access.setupInputRefusal(admin = false, "x", "token", offered, guarded)?.message)
        assertEquals(400, Access.setupInputRefusal(admin = true, "x", "hosts", offered, guarded)?.status)
        assertEquals("unknown key 'hosts' for x", Access.setupInputRefusal(admin = false, "x", "hosts", offered, guarded)?.message)
    }

    /** A token would travel in the clear across the internet: http to a host that is no LAN or tunnel address. */
    @Test fun cleartextOutside() {
        for (a in listOf("http://ha.example.org:8123", "http://203.0.113.5:8096", "http://jellyfin.example.com"))
            assertTrue(a, Access.cleartextOutside(a))
        for (a in listOf("https://ha.example.org", "http://192.168.1.20:8123", "http://10.1.2.3", "http://172.20.0.1",
            "http://100.101.102.103", "http://homeassistant.local:8123", "http://nas:8096", "http://media.tail1234.ts.net",
            "http://[fd00::5]:8096", "http://box.home.arpa", "192.168.1.30"))
            assertFalse(a, Access.cleartextOutside(a))
    }
}
