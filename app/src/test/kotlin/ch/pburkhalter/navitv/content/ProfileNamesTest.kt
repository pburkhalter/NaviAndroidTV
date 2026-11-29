package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.LibraryAccount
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
}
