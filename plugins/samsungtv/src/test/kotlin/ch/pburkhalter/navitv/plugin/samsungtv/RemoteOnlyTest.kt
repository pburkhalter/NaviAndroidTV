package ch.pburkhalter.navitv.plugin.samsungtv

import android.content.Context
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket

/**
 * A TV whose IP Control answers on neither port (the 2023 Frame: 1515 and 1516 closed) pairs the remote alone; one that
 * answers but fails still ends the pairing (Tizen be19d33).
 */
class RemoteOnlyTest {
    private class Host(val config: JSONObject, val secrets: MutableMap<String, String> = mutableMapOf()) : PluginHost {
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

    /** A local port nothing listens on. */
    private fun closedPort() = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }

    @Test fun noIpControlOnEitherPortPairsTheRemoteAlone() {
        val host = Host(JSONObject().put("host", "127.0.0.1"))
        val p = SamsungTvPlugin().apply { init(host); ipPorts = listOf(closedPort(), closedPort()) }
        assertFalse(p.pairIpControl())
        assertEquals(0, host.config.getInt("ipPort"))
        // Once the remote is paired: ready, without inputs; switching an input says what to turn on.
        host.secrets["samsungtv.token"] = "remote"
        assertTrue(p.status().ready)
        assertEquals(t("samsungtv.status.keys_no_inputs", "127.0.0.1"), p.status().text)
        try { p.activate("HDMI1"); fail() } catch (e: IOException) {
            assertEquals(t("samsungtv.error.no_inputs", t("samsungtv.menu.ip_remote")), e.message)
        }
    }

    @Test fun anIpControlThatAnswersButFailsStillEndsThePairing() {
        val broken = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
        Thread { while (!broken.isClosed) try { broken.accept().close() } catch (e: IOException) {} }.apply { isDaemon = true }.start()
        broken.use {
            val host = Host(JSONObject().put("host", "127.0.0.1"))
            val p = SamsungTvPlugin().apply { init(host); ipPorts = listOf(closedPort(), broken.localPort) }
            try { p.pairIpControl(); fail("a port that answered and failed must not pass as „no IP Control“") } catch (e: IOException) {}
            assertFalse(host.config.has("ipPort"))
        }
        // Only keys paired, but IP Control was there: not ready, pair again.
        val host = Host(JSONObject().put("host", "127.0.0.1"), mutableMapOf("samsungtv.token" to "remote"))
        val p = SamsungTvPlugin().apply { init(host) }
        assertFalse(p.status().ready)
        assertEquals(t("samsungtv.status.short_keys_only"), p.status().short)
    }

    @Test fun modelYearFromTheDeviceApi() {
        assertEquals(2023, SamsungTvPlugin.modelYear("""{"device":{"model":"23_KANTSU2E_FTV_OS80","ip":"10.0.0.8"}}"""))
        assertEquals(2019, SamsungTvPlugin.modelYear("{\"device\":{\"model\":\"19_MUSEL\u0001_UHD\"}}"))
        assertEquals(0, SamsungTvPlugin.modelYear("""{"device":{"model":"QE65Q60R"}}"""))
        assertEquals(0, SamsungTvPlugin.modelYear("""{"device":{}}"""))
        assertEquals(0, SamsungTvPlugin.modelYear("not json"))
    }
}
