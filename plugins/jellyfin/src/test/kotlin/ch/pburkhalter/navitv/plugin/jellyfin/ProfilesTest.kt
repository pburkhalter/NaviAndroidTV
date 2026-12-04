package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Profiles (I1): one login per account, switching, signing one out, the server's public list. */
class ProfilesTest {
    private val ben = "22222222222222222222222222222222"

    private fun server() = FakeServer()
        .onBody("GET", "/Users/$USER", """{"Id":"$USER","Name":"Anna","PrimaryImageTag":"t1"}""")
        .onBody("POST", "/Users/AuthenticateByName", """{"AccessToken":"tok-ben","User":{"Id":"$ben","Name":"Ben"}}""")
        .onBody("GET", "/Users/Public", """[{"Id":"$USER","Name":"Anna","PrimaryImageTag":"t1"},{"Id":"$ben","Name":"Ben"},{"Id":"nope","Name":"X"}]""")
        .on("POST", "/Sessions/Logout", null, code = 204)

    @Test fun theOldLoginIsTheFirstAccountAndASignInAddsOne() {
        val host = FakeHost()
        val server = server()
        val p = plugin(server, host)
        assertEquals(listOf("Anna"), p.accounts().map { it.name })
        assertEquals("$BASE/Users/$USER/Images/Primary?tag=t1&maxWidth=400", p.accounts().single().image)
        assertNull(p.signIn("Ben", ""))
        val body = server.only("POST", "/Users/AuthenticateByName")
        assertEquals("Ben", body.json.getString("Username"))
        assertFalse("no token when signing in", body.headers["Authorization"]!!.contains("Token="))
        assertEquals(listOf("Anna", "Ben"), p.accounts().map { it.name })
        // Signing in another account keeps the active one.
        assertEquals(USER, p.account)
        assertEquals(TOKEN, host.secret("jellyfin.token"))
        assertEquals(setOf(USER, ben), JSONObject(host.secret("jellyfin.tokens")).keys().asSequence().toSet())
    }

    @Test fun switchingTakesThatAccountsLogin() {
        val host = FakeHost()
        val p = plugin(server(), host)
        p.signIn("Ben", "")
        assertTrue(p.switchAccount(ben))
        assertEquals(ben, p.account)
        assertEquals("tok-ben", host.secret("jellyfin.token"))
        assertFalse(p.switchAccount("33333333333333333333333333333333"))
        assertEquals(ben, p.account)
    }

    @Test fun signingTheActiveOneOutMakesTheNextActive() {
        val host = FakeHost()
        val server = server()
        val p = plugin(server, host)
        p.signIn("Ben", "")
        p.signOutAccount(USER)
        assertEquals(ben, p.account)
        assertEquals("tok-ben", host.secret("jellyfin.token"))
        assertEquals(listOf("Ben"), p.accounts().map { it.name })
        // The server forgets the signed-out account's login, with its own token.
        assertTrue(server.only("POST", "/Sessions/Logout").headers["Authorization"]!!.endsWith("Token=\"$TOKEN\""))
        p.signOutAccount(ben)
        assertNull(p.account)
        assertEquals("", host.secret("jellyfin.token"))
        assertTrue(p.accounts().isEmpty())
    }

    @Test fun settingsAreMergedInNavisNamespaceWithTheRequestedAccountsLogin() {
        val path = "/DisplayPreferences/usersettings"
        val server = server()
            .onBody("GET", path, """{"Id":"prefs","SortBy":"Name","CustomPrefs":{"navi.movies.view":"wide","other":"keep"}}""")
            .on("POST", path, null, code = 204)
        val p = plugin(server)
        assertNull(p.signIn("Ben", ""))
        val defaults = mapOf("movies.view" to "poster", "movies.size" to "medium")
        val changes = mapOf("displayName" to "Benjamin")
        assertEquals(mapOf("displayName" to "Benjamin", "movies.view" to "wide", "movies.size" to "medium"),
            p.syncPreferences(BASE, ben, defaults, changes))
        for (method in listOf("GET", "POST")) {
            val req = server.only(method, path)
            assertEquals(mapOf("userId" to ben, "client" to "navi"), req.params)
            assertTrue(req.headers["Authorization"]!!.endsWith("Token=\"tok-ben\""))
        }
        val post = server.only("POST", path).json
        assertEquals("Name", post.getString("SortBy"))
        val prefs = post.getJSONObject("CustomPrefs")
        assertEquals("keep", prefs.getString("other"))
        assertEquals("Benjamin", prefs.getString("navi.displayName"))
        assertEquals("wide", prefs.getString("navi.movies.view"))
        assertEquals("medium", prefs.getString("navi.movies.size"))
        assertEquals(USER, p.account)
    }

    @Test fun readingExistingPreferencesDoesNotRewriteThem() {
        val path = "/DisplayPreferences/usersettings"
        val server = FakeServer().onBody("GET", path, """{"CustomPrefs":{"navi.displayName":"","navi.series.size":"small"}}""")
        val p = plugin(server)
        assertEquals(mapOf("displayName" to "", "series.size" to "small"),
            p.syncPreferences(BASE, USER, mapOf("displayName" to "Legacy"), emptyMap()))
        assertEquals(listOf("GET"), server.requests.map { it.method })
    }

    @Test fun aWrongPasswordSaysSo() {
        val server = FakeServer().on("POST", "/Users/AuthenticateByName", null, code = 401)
        assertEquals(t("jellyfin.profiles.wrong"), plugin(server).signIn("Ben", "x"))
    }

    @Test fun theServersPublicAccountsWithoutForeignIds() {
        val list = plugin(server()).publicAccounts()
        assertEquals(listOf("Anna", "Ben"), list.map { it.name })
        assertNull(list[1].image)
    }
}

/** H2: Seerr's Quick Connect code approved with the active account, the TMDB number read. */
class ApproveLoginTest {
    @Test fun aCodeIsApprovedWithTheActiveLogin() {
        val server = FakeServer().onBody("POST", "/QuickConnect/Authorize", "true")
        val p = plugin(server)
        assertTrue(p.approveLogin("123456"))
        val r = server.only("POST", "/QuickConnect/Authorize")
        assertEquals("123456", r.params["code"])
        assertEquals(USER, r.params["userId"])
        assertTrue(r.headers["Authorization"]!!.endsWith("Token=\"$TOKEN\""))
        // Not a code: nothing is asked.
        assertFalse(p.approveLogin("12 34&x=1"))
        assertFalse(plugin(FakeServer().onBody("POST", "/QuickConnect/Authorize", "false")).approveLogin("123456"))
    }

    @Test fun theTmdbNumberComesFromTheProviderIds() {
        val o = JSONObject().put("Id", "a".repeat(32)).put("Name", "X").put("Type", "Movie")
            .put("ProviderIds", JSONObject().put("Tmdb", "603").put("Imdb", "tt0133093"))
        assertEquals(603, JfParse.items(org.json.JSONObject().put("Items", org.json.JSONArray().put(o)).toString(), BASE).single().tmdbId)
    }
}
