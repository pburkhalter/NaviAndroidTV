package ch.pburkhalter.navitv.plugin.homeassistant

import android.content.Context
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.PluginHost
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** mDNS TXT records as a find, duplicates, and taking a found server as Home Assistant's address. */
class HaDiscoveryTest {
    private class Host(val config: JSONObject, val secrets: MutableMap<String, String>) : PluginHost {
        override val context: Context get() = throw UnsupportedOperationException("no Android context in JVM tests")
        override fun settings(pluginId: String) = config
        override fun save() {}
        override fun secret(name: String) = secrets[name].orEmpty()
        override fun setSecret(name: String, value: String?) { if (value == null) secrets.remove(name) else secrets[name] = value }
        override val shellReady = false
        override fun shell(command: String, authWaitMs: Int) = ""
        override val baseUrl = "https://navi.test"
        override fun phoneSetupUrl(pluginId: String) = ""
        override fun launchInBackground(pkg: String, returnAfterMs: Long) {}
        override fun returnToNavi() {}
    }

    private val txt = mapOf(
        "location_name" to "Zuhause", "uuid" to "0123abcd", "version" to "2026.11.0",
        "internal_url" to "http://192.168.1.40:8123/", "base_url" to "http://192.168.1.40:8123", "requires_api_password" to "True",
    )

    @Test fun theTxtRecordsNameAndAddressIt() {
        val (id, f) = HaDiscovery.found("Home", txt, "192.168.1.40", 8123)!!
        assertEquals("0123abcd", id)
        assertEquals("Zuhause", f.name)
        assertEquals("http://192.168.1.40:8123", f.address)
    }

    @Test fun baseUrlWhenThereIsNoInternalOne() {
        val f = HaDiscovery.found("Home", txt - "internal_url" + ("base_url" to "https://ha.example.com"), "192.168.1.40", 8123)!!.second
        assertEquals("https://ha.example.com", f.address)
    }

    @Test fun aLocalNameBecomesTheResolvedAddress() {
        val f = HaDiscovery.found("Home", mapOf("base_url" to "http://homeassistant.local:8123"), "192.168.1.40", 8123)!!.second
        assertEquals("http://192.168.1.40:8123", f.address)
    }

    @Test fun withoutUrlsTheResolvedHostAndPort() {
        val (id, f) = HaDiscovery.found("Home\\032Assistant", emptyMap(), "192.168.1.40", 8123)!!
        assertEquals("Home Assistant", f.name)
        assertEquals("http://192.168.1.40:8123", f.address)
        assertEquals("http://192.168.1.40:8123", id)
        assertEquals("http://[fd00::40]:8123", HaDiscovery.found("Home", emptyMap(), "fd00::40%eth0", 8123)!!.second.address)
    }

    @Test fun nothingToReachIsNoFind() {
        assertNull(HaDiscovery.found("Home", mapOf("base_url" to "not a url"), null, 0))
    }

    @Test fun oneInstallationAnsweringTwiceCountsOnce() {
        val a = HaDiscovery.found("Home", txt, "192.168.1.40", 8123)!!
        val b = HaDiscovery.found("Home (2)", txt, "192.168.1.40", 8123)!!
        val other = HaDiscovery.found("Other", mapOf("uuid" to "ffff"), "192.168.1.41", 8123)!!
        assertEquals(listOf("Zuhause", "Other"), HaDiscovery.dedupe(listOf(a, b, other)).map { it.name })
    }

    @Test fun anotherServerDropsTokenAndPin() {
        val config = JSONObject().put("url", "http://192.168.1.40:8123").put("wsCertSha256", "aa")
        val secrets = mutableMapOf("homeassistant.token" to "t")
        val p = HomeAssistantPlugin().apply { init(Host(config, secrets)) }
        assertNull(p.useFound(Found("Zweites", "http://192.168.1.41:8123/")))
        assertEquals("http://192.168.1.41:8123", config.getString("url"))
        assertFalse(config.has("wsCertSha256"))
        assertEquals("", secrets["homeassistant.token"].orEmpty())
    }

    @Test fun theSameServerKeepsTheToken() {
        val config = JSONObject().put("url", "http://192.168.1.40:8123/")
        val secrets = mutableMapOf("homeassistant.token" to "t")
        val p = HomeAssistantPlugin().apply { init(Host(config, secrets)) }
        assertNull(p.useFound(Found("Zuhause", "http://192.168.1.40:8123")))
        assertEquals("t", secrets["homeassistant.token"])
    }

    @Test fun aBrokenAddressIsRefused() {
        val config = JSONObject()
        val p = HomeAssistantPlugin().apply { init(Host(config, mutableMapOf())) }
        assertNotNull(p.useFound(Found("?", "192.168.1.40:8123")))
        assertFalse(config.has("url"))
    }
}
