package ch.pburkhalter.navitv.core.net

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The JSON helpers on Android's org.json (JSON null → "null" with optString) and [LoginState]. */
class JsonAuthTest {
    @Test fun strIsNullForMissingNullAndEmpty() {
        val o = JSONObject("""{"a":"x","n":null,"e":"","num":3}""")
        assertEquals("x", o.str("a"))
        assertNull(o.str("n"))
        assertEquals("plain optString gives the text null on Android", "null", o.optString("n"))
        assertNull(o.str("e"))
        assertNull(o.str("missing"))
        assertEquals("3", o.str("num"))
        assertNull((null as JSONObject?).str("a"))
    }

    @Test fun stringsAndObjectsSkipTheRest() {
        val a = JSONArray("""["a",null,"",{"k":1},"b"]""")
        assertEquals(listOf("a", "{\"k\":1}", "b"), a.strings())
        assertEquals(1, a.objects().size)
        var n = 0
        a.forEachObject { n += it.getInt("k") }
        assertEquals(1, n)
    }

    @Test fun isoTimesOfTheWebApis() {
        assertEquals(1_795_464_900_000L, isoMillis("2026-11-23T20:15:00Z"))
        assertEquals("fractions of any length (Jellyfin: seven digits)", 1_795_464_900_123L, isoMillis("2026-11-23T20:15:00.1234567Z"))
        assertNull(isoMillis(""))
        assertNull(isoMillis(null))
        assertNull(isoMillis("yesterday"))
    }

    @Test fun aRefusedLoginStaysRefusedUntilANewOneOrASuccess() {
        val s = LoginState()
        assertFalse(s.refused("tok"))
        try { s.watch("tok") { throw AuthExpired("no") } ; fail() } catch (e: AuthExpired) {}
        assertTrue(s.refused("tok"))
        assertFalse("a new token is a new login", s.refused("tok2"))
        assertEquals(1, s.watch("tok") { 1 })
        assertFalse("a successful call clears it", s.refused("tok"))
    }

    @Test fun aMarkSetInsideWatchIsKept() {
        val s = LoginState()
        try {
            s.watch("old") { s.refuse(""); throw AuthExpired("refresh token refused and deleted") }
            fail()
        } catch (e: AuthExpired) {}
        assertTrue("the deleted login reads as expired", s.refused(""))
        assertFalse(s.refused("old"))
    }

    @Test fun otherErrorsMarkNothing() {
        val s = LoginState()
        try { s.watch("tok") { throw java.io.IOException("offline") }; fail() } catch (e: java.io.IOException) {}
        assertFalse(s.refused("tok"))
    }
}
