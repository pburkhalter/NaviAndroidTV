package ch.pburkhalter.navitv.plugin.homeassistant

import android.content.Context
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.net.Http
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** The REST side against a fake transport: which 401 means "sign-in expired" and which a refused action (R2C-3). */
class HaRestTest {
    private class Host : PluginHost {
        val config = JSONObject().put("url", BASE)
        override val context: Context get() = throw UnsupportedOperationException("no Android context in JVM tests")
        override fun settings(pluginId: String) = config
        override fun save() {}
        override fun secret(name: String) = if (name == "homeassistant.token") "token-1" else ""
        override fun setSecret(name: String, value: String?) {}
        override val shellReady = false
        override fun shell(command: String, authWaitMs: Int) = ""
        override val baseUrl = "https://navi.test"
        override fun phoneSetupUrl(pluginId: String) = ""
        override fun launchInBackground(pkg: String, returnAfterMs: Long) {}
        override fun returnToNavi() {}
    }

    /** Answers per "METHOD path"; unknown routes 404. */
    private val routes = HashMap<String, Int>()
    private val calls = ArrayList<String>()
    private val ha = HomeAssistantPlugin().apply {
        init(Host())
        transport = { method, url, _, _, _ ->
            val key = "$method ${url.removePrefix(BASE)}"
            calls += key
            Http.Response(routes[key] ?: 404, if (key == "GET /api/states") "[]".toByteArray() else ByteArray(0))
        }
    }

    @Before fun texts() = Fixtures.english()

    @Test fun withoutAnAddressItIsNotSetUpAndNoneIsMadeUp() {
        val host = Host().apply { config.remove("url") }
        val plain = HomeAssistantPlugin().apply { init(host) }
        assertFalse("no default address is written", host.config.has("url"))
        assertFalse(plain.status().ready)
        assertEquals(t("homeassistant.status.no_token"), plain.status().text)
        assertTrue("a stored address stays", ha.status().ready)
    }

    @Test fun anActionTheUserMayNotRunIsAnActionErrorNotAnExpiredLogin() {
        routes["POST /api/services/script/turn_on"] = 401
        routes["GET /api/"] = 200
        try {
            ha.runScene("script.turn_on", "script.admin_only")
            fail()
        } catch (e: AuthExpired) {
            fail("a refused action must not count as a refused token")
        } catch (e: IOException) {
            assertEquals("Home Assistant does not allow script.turn_on for Navi", e.message)
        }
        assertEquals(listOf("POST /api/services/script/turn_on", "GET /api/"), calls)
        assertTrue(ha.status().ready)
    }

    @Test fun aSceneThatIsNoSceneIsRefusedWithoutARequest() {
        try { ha.runScene("homeassistant.restart", ""); fail() } catch (e: IOException) {
            assertEquals("homeassistant.restart is not a scene Navi may run", e.message)
        }
        try { ha.runScene("lock.unlock", "lock.door"); fail() } catch (e: IOException) {}
        assertEquals(emptyList<String>(), calls)
        assertEquals("'lock.unlock' is not a scene action for 'lock.door'", ha.sceneProblem("lock.unlock", "lock.door"))
        assertEquals(null, ha.sceneProblem("", "script.mood_light"))
        assertEquals(null, ha.sceneProblem("input_boolean.turn_on", "input_boolean.night_mode"))
    }

    @Test fun anActionWithARefusedTokenMarksTheLoginExpired() {
        routes["POST /api/services/light/toggle"] = 401
        routes["GET /api/"] = 401
        try { ha.activate("light.a"); fail() } catch (e: AuthExpired) {}
        assertFalse(ha.status().ready)
        assertEquals("Sign-in expired · renew it on the phone", ha.status().text)
        // The next successful call clears the mark.
        routes["POST /api/services/light/toggle"] = 200
        ha.activate("light.a")
        assertTrue(ha.status().ready)
    }

    @Test fun aRefusedReadMarksTheLoginExpiredWithoutAskingAgain() {
        routes["GET /api/states"] = 401
        try { ha.entities(); fail() } catch (e: AuthExpired) {}
        assertEquals(listOf("GET /api/states"), calls)
        assertFalse(ha.status().ready)
    }

    @Test fun otherFailuresAreNoLoginProblem() {
        routes["POST /api/services/script/turn_on"] = 500
        try { ha.runScene("script.turn_on", "script.a"); fail() } catch (e: AuthExpired) { fail() } catch (e: IOException) {}
        // A 401 whose check fails otherwise (HA restarting) says what happened and marks nothing.
        routes["POST /api/services/script/turn_on"] = 401
        routes["GET /api/"] = 503
        try { ha.runScene("script.turn_on", "script.a"); fail() } catch (e: AuthExpired) { fail() } catch (e: IOException) {}
        assertTrue(ha.status().ready)
    }

    private companion object {
        const val BASE = "http://ha.test:8123"
    }
}
