package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.LibraryAccount
import ch.pburkhalter.navitv.data.Config
import org.junit.Assert.assertEquals
import org.junit.Test

/** Owner 2026-11-29: a profile's name in Navi, derived from the library's user name until one is given. */
class ProfileNamesTest {
    @Test fun aUserNameBecomesAPersonsName() {
        assertEquals("Patrik Burkhalter", Profiles.derive("patrik.burkhalter"))
        assertEquals("Anna Maria Muster", Profiles.derive("anna_maria-muster"))
        assertEquals("Ben Keller", Profiles.derive("  ben   keller "))
        assertEquals("Lea Ö", Profiles.derive("lea.ö"))
        // A name without separators stays as it is.
        assertEquals("anna", Profiles.derive("anna"))
        assertEquals("Kinder", Profiles.derive("Kinder"))
        assertEquals("", Profiles.derive(""))
        assertEquals("Ab", Profiles.derive(".ab."))
    }

    @Test fun theFirstWordIsTheFirstName() {
        assertEquals("Patrik", Profiles.Profile(LibraryAccount("1", "patrik.burkhalter"), pin = false, guest = false).firstName)
        assertEquals("Mia", Profiles.Profile(LibraryAccount("2", "x"), pin = false, guest = false, name = "Mia Sophie").firstName)
    }

    @Test fun pullKeepsEditsMadeWhileTheRequestWasPending() {
        val local = Config.ProfilePreferences(
            values = mapOf("displayName" to "", "movies.size" to "large"),
            pending = mapOf("displayName" to "", "movies.size" to "large"),
        )
        val result = local.confirmed(
            sent = mapOf("displayName" to "Previous", "movies.size" to "large"),
            remote = mapOf("displayName" to "Previous", "movies.size" to "large", "series.view" to "wide"),
        )
        assertEquals(mapOf("displayName" to ""), result.pending)
        assertEquals(mapOf("displayName" to "", "movies.size" to "large", "series.view" to "wide"), result.values)
    }
}

/** Start's title (owner 2026-11-29): the hour's greeting with the first name, without one when there is no profile. */
class GreetingTest {
    @Test fun theHourAndTheName() {
        // English, like the other tests (texts stay loaded for the classes after this one).
        val o = org.json.JSONObject(java.io.File("src/main/assets/i18n/en.json").readText())
        val texts = HashMap<String, String>()
        for (k in o.keys()) texts[k] = o.getString(k)
        for (field in listOf("texts", "fallback")) ch.pburkhalter.navitv.core.I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
        val g = ch.pburkhalter.navitv.util.Greeting
        assertEquals("Good morning, Patrik.", g.title(7, "Patrik"))
        assertEquals("Hello, Patrik.", g.title(12, "Patrik"))
        assertEquals("Good evening, Patrik.", g.title(20, "Patrik"))
        assertEquals("Good evening, Patrik.", g.title(2, "Patrik"))
        assertEquals("Good evening.", g.title(21, null))
        assertEquals("Good morning.", g.title(6, " "))
    }

}
