package ch.pburkhalter.navitv.plugin.samsungtv

import android.content.Context
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.PluginHost
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SSDP answers, the device API's confirmation, duplicates, and taking a found TV as the plugin's. */
class SamsungDiscoveryTest {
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

    @Test fun theMSearchAsksForOneTarget() {
        val m = SamsungDiscovery.mSearch(SamsungDiscovery.TARGETS[0])
        assertTrue(m.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue("MAN: \"ssdp:discover\"\r\n" in m)
        assertTrue("ST: urn:samsung.com:device:RemoteControlReceiver:1\r\n" in m)
        assertTrue(m.endsWith("\r\n\r\n"))
    }

    @Test fun anSsdpAnswerNamesItsResponder() {
        val answer = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\n" +
            "Location: http://192.168.1.30:7676/smp_15_\r\nSERVER: SHP, UPnP/1.0, Samsung UPnP SDK/1.0\r\n" +
            "ST: urn:samsung.com:device:RemoteControlReceiver:1\r\nUSN: uuid:0000::urn:samsung.com:device:RemoteControlReceiver:1\r\n\r\n"
        assertEquals("192.168.1.30", SamsungDiscovery.responder(answer, "192.168.1.99"))
        // Without a usable LOCATION, the packet's sender.
        assertEquals("192.168.1.31", SamsungDiscovery.responder("HTTP/1.1 200 OK\r\nST: x\r\n\r\n", "192.168.1.31"))
    }

    @Test fun otherSsdpTrafficIsNoAnswer() {
        assertNull(SamsungDiscovery.responder(SamsungDiscovery.mSearch("ssdp:all"), "192.168.1.32"))
        assertNull(SamsungDiscovery.responder("NOTIFY * HTTP/1.1\r\nLOCATION: http://192.168.1.33/\r\n\r\n", "192.168.1.33"))
        assertNull(SamsungDiscovery.responder("garbage", "192.168.1.34"))
    }

    @Test fun theDeviceApiConfirmsATv() {
        val json = """{"device":{"type":"Samsung SmartTV","name":"[TV] Samsung Q60 Series (65)","modelName":"QE65Q60RATXZG","model":"19_MUSEL_UHD"},"type":"Samsung SmartTV"}"""
        val f = SamsungDiscovery.device(json, "192.168.1.30")!!
        assertEquals("Samsung Q60 Series (65) · QE65Q60RATXZG", f.name)
        assertEquals("192.168.1.30", f.address)
        // A name that holds the model already, and control characters in the answer.
        assertEquals("Samsung QE55LS03B", SamsungDiscovery.device("{\"device\":{\"type\":\"Samsung SmartTV\",\"name\":\"Samsung QE55LS03B\u0001\",\"modelName\":\"QE55LS03B\"}}", "192.168.1.31")!!.name)
    }

    @Test fun anythingButATvIsNotConfirmed() {
        assertNull(SamsungDiscovery.device("""{"device":{"type":"Samsung Soundbar","name":"Bar"}}""", "192.168.1.35"))
        assertNull(SamsungDiscovery.device("""{"id":"x"}""", "192.168.1.35"))
        assertNull(SamsungDiscovery.device("<html/>", "192.168.1.35"))
    }

    @Test fun aTvAnsweringTwiceCountsOnce() {
        val tvs = listOf(Found("A", "192.168.1.30"), Found("A", "192.168.1.30"), Found("B", "192.168.1.31"))
        assertEquals(listOf("A", "B"), SamsungDiscovery.dedupe(tvs).map { it.name })
    }

    @Test fun anotherTvDropsThePairing() {
        val config = JSONObject().put("host", "192.168.1.30").put("certSha256", "aa").put("ipCertSha256", "bb").put("ipPort", 1515)
        val secrets = mutableMapOf("samsungtv.token" to "t", "samsungtv.ipcontrol" to "i")
        val p = SamsungTvPlugin().apply { init(Host(config, secrets)) }
        assertNull(p.useFound(Found("B", "192.168.1.31")))
        assertEquals("192.168.1.31", config.getString("host"))
        assertFalse(config.has("certSha256") || config.has("ipCertSha256") || config.has("ipPort"))
        assertTrue(secrets.isEmpty())
    }

    @Test fun theSameTvKeepsItsPairing() {
        val config = JSONObject().put("host", "192.168.1.30").put("certSha256", "aa")
        val secrets = mutableMapOf("samsungtv.token" to "t")
        val p = SamsungTvPlugin().apply { init(Host(config, secrets)) }
        assertNull(p.useFound(Found("A", " 192.168.1.30 ")))
        assertEquals("aa", config.getString("certSha256"))
        assertEquals("t", secrets["samsungtv.token"])
    }

    @Test fun aBrokenAddressIsRefused() {
        val config = JSONObject()
        val p = SamsungTvPlugin().apply { init(Host(config, mutableMapOf())) }
        assertNotNull(p.useFound(Found("?", "http://192.168.1.30:8001")))
        assertNotNull(p.useFound(Found("?", "")))
        assertFalse(config.has("host"))
    }
}
