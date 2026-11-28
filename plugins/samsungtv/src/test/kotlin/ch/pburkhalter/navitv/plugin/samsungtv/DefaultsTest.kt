package ch.pburkhalter.navitv.plugin.samsungtv

import android.content.Context
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.SetupUi
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** No default address (2026-11-27): a fresh install names no TV, and pairing asks for the address first. */
class DefaultsTest {
    private class Host(val config: JSONObject) : PluginHost {
        var saves = 0
        override val context: Context get() = throw UnsupportedOperationException("no Android context in JVM tests")
        override fun settings(pluginId: String) = config
        override fun save() { saves++ }
        override fun secret(name: String) = ""
        override fun setSecret(name: String, value: String?) {}
        override val shellReady = false
        override fun shell(command: String, authWaitMs: Int) = ""
        override val baseUrl = "https://navi.test"
        override fun phoneSetupUrl(pluginId: String) = ""
        override fun launchInBackground(pkg: String, returnAfterMs: Long) {}
        override fun returnToNavi() {}
    }

    @Test fun aFreshInstallNamesNoTvAndPairingAsksForTheAddress() {
        val host = Host(JSONObject())
        val p = SamsungTvPlugin().apply { init(host) }
        assertFalse(host.config.has("host"))
        assertEquals(0, host.saves)
        val shown = ArrayList<String>()
        p.setup().run(object : SetupUi {
            override fun show(status: String, code: String?, hint: String) { shown += status }
            override fun ask(prompt: String, numeric: Boolean): String? = null
            override fun choose(prompt: String, options: List<String>) = -1
            override val cancelled = false
        })
        assertEquals(listOf(t("samsungtv.setup.no_host")), shown)
    }

    @Test fun aStoredAddressStays() {
        val host = Host(JSONObject().put("host", "10.0.0.7"))
        SamsungTvPlugin().init(host)
        assertEquals("10.0.0.7", host.config.getString("host"))
        assertEquals(0, host.saves)
    }
}
