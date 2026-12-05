package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.AccountLogin
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * „Profil hinzufügen“ on the TV (owner 2026-12-05): Quick Connect's code approved with the account that is to come; its
 * login kept beside the others, the active one unchanged, a known account renewed and never twice.
 */
class AddAccountTest {
    private val ben = "22222222222222222222222222222222"

    @Before fun texts() = english()

    private fun server() = FakeServer()
        .onBody("GET", "/Users/$USER", """{"Id":"$USER","Name":"Anna","PrimaryImageTag":"t1"}""")
        .onBody("POST", "/QuickConnect/Initiate", """{"Code":"654321","Secret":"s3cret"}""")
        .onBody("GET", "/QuickConnect/Connect", """{"Authenticated":false}""")

    private fun approve(server: FakeServer, id: String, name: String, token: String) {
        server.onBody("GET", "/QuickConnect/Connect", """{"Authenticated":true}""")
        server.onBody("POST", "/Users/AuthenticateWithQuickConnect",
            """{"AccessToken":"$token","User":{"Id":"$id","Name":"$name","PrimaryImageTag":"b1"}}""")
    }

    @Test fun anApprovedCodeAddsTheAccountBesideTheActiveOne() {
        val host = FakeHost()
        val server = server()
        val p = plugin(server, host)
        assertTrue(p.addsAccounts)
        val login = p.beginAccountLogin()
        assertEquals("654321", login.code)
        assertEquals(t("jellyfin.profiles.add_hint"), login.hint)
        assertFalse(server.only("POST", "/QuickConnect/Initiate").headers["Authorization"]!!.contains("Token="))
        assertNull(login.poll())
        approve(server, ben, "Ben", "tok-ben")
        val added = login.poll()!!
        assertEquals(ben, added.id)
        assertEquals("Ben", added.name)
        assertEquals("$BASE/Users/$ben/Images/Primary?tag=b1&maxWidth=400", added.image)
        assertEquals("s3cret", server.only("POST", "/Users/AuthenticateWithQuickConnect").json.getString("Secret"))
        assertEquals("s3cret", server.requests.first { it.path == "/QuickConnect/Connect" }.params["secret"])
        assertEquals(listOf("Anna", "Ben"), p.accounts().map { it.name })
        // The active profile stays: the picker focuses the new one, OK makes it active.
        assertEquals(USER, p.account)
        assertEquals(TOKEN, host.secret("jellyfin.token"))
        assertEquals("tok-ben", JSONObject(host.secret("jellyfin.tokens")).getString(ben))
    }

    @Test fun aKnownAccountIsRenewedNotAddedTwice() {
        val host = FakeHost()
        val server = server()
        val p = plugin(server, host)
        approve(server, USER, "Anna", "tok-anna-new")
        assertEquals(USER, p.beginAccountLogin().poll()!!.id)
        assertEquals(listOf("Anna"), p.accounts().map { it.name })
        assertEquals("tok-anna-new", JSONObject(host.secret("jellyfin.tokens")).getString(USER))
        // The active account's login is the new one at once.
        assertEquals(USER, p.account)
        assertEquals("tok-anna-new", host.secret("jellyfin.token"))
    }

    @Test fun quickConnectSwitchedOffSaysSo() {
        val server = FakeServer().on("POST", "/QuickConnect/Initiate", null, code = 401)
        try { plugin(server).beginAccountLogin(); fail() }
        catch (e: AccountLogin.Unavailable) { assertEquals(t("jellyfin.profiles.quick_connect_off"), e.message) }
    }

    @Test fun anUnknownSecretIsAnExpiredCode() {
        val server = server().on("GET", "/QuickConnect/Connect", null, code = 404)
        val login = plugin(server).beginAccountLogin()
        try { login.poll(); fail() } catch (e: AccountLogin.Expired) { }
    }

    @Test fun withoutAnAddressThereIsNoCode() {
        val host = FakeHost().apply { config.put("url", "") }
        try { plugin(FakeServer(), host).beginAccountLogin(); fail() }
        catch (e: AccountLogin.Unavailable) { assertEquals(t("jellyfin.setup.no_address"), e.message) }
    }
}
