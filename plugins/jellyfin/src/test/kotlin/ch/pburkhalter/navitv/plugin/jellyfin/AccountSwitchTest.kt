package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.SetupUi
import ch.pburkhalter.navitv.core.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Signing out and connecting another account, on the TV (the setup flow) and on the phone page. */
class AccountSwitchTest {
    private class Ui(val pick: Int) : SetupUi {
        val shown = ArrayList<String>()
        var offered: List<String> = emptyList()
        override fun show(status: String, code: String?, hint: String) { shown += status }
        override fun ask(prompt: String, numeric: Boolean): String? = null
        override fun choose(prompt: String, options: List<String>): Int { offered = options; return pick }
        override val cancelled = false
    }

    private fun connected() = FakeServer().onBody("GET", "/Users/$USER", """{"Name":"Anna"}""").on("POST", "/Sessions/Logout", null, code = 204)

    @Test fun signOutOnTheTvForgetsTheTokenAndTheUser() {
        val server = connected()
        val host = FakeHost()
        val p = plugin(server, host)
        val ui = Ui(pick = 1)
        p.setup().run(ui)
        assertEquals(listOf(t("jellyfin.setup.reconnect"), t("jellyfin.setup.sign_out")), ui.offered)
        assertEquals(listOf(t("jellyfin.quick_connect.done", "Anna"), t("jellyfin.setup.signed_out")), ui.shown)
        assertEquals("", host.secret("jellyfin.token"))
        assertFalse(host.config.has("userId"))
        assertFalse(p.status().ready)
        assertEquals(t("jellyfin.status.not_connected"), p.status().text)
        // The server forgets this device's token too, with the old token.
        assertTrue(server.only("POST", "/Sessions/Logout").headers["Authorization"]!!.endsWith("Token=\"$TOKEN\""))
    }

    @Test fun connectAgainSignsOutAndStartsQuickConnect() {
        val server = connected()
        val host = FakeHost()
        try { plugin(server, host).setup().run(Ui(pick = 0)) } catch (e: Exception) {
            // The fake server has no Quick Connect: it is enough that it was asked, without the old token.
        }
        assertEquals("", host.secret("jellyfin.token"))
        val initiate = server.only("POST", "/QuickConnect/Initiate")
        assertFalse(initiate.headers["Authorization"]!!.contains("Token="))
    }

    @Test fun leavingTheChoiceChangesNothing() {
        val host = FakeHost()
        plugin(connected(), host).setup().run(Ui(pick = -1))
        assertEquals(TOKEN, host.secret("jellyfin.token"))
        assertEquals(USER, host.config.getString("userId"))
    }

    @Test fun thePhonePageSignsOutWhileConnected() {
        val host = FakeHost()
        val p = plugin(connected(), host)
        val action = p.phoneSteps().filterIsInstance<PhoneStep.Action>().single()
        assertEquals(t("jellyfin.phone.sign_out"), action.label)
        assertEquals(null, p.phoneInput(action.key, "1"))
        assertFalse(p.status().ready)
        // Signed out: the address and how to connect, no sign-out button.
        assertTrue(p.phoneSteps().none { it is PhoneStep.Action })
        assertTrue(p.phoneSteps().any { it is PhoneStep.Input && it.key == "url" })
    }
}
