package ch.pburkhalter.navitv.keys

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRulesTest {
    private fun parse(json: String) = KeyRules.parse(JSONArray(json))

    @Test fun defaultWithoutMap() {
        val p = KeyRules.parse(null)
        assertSame(KeyRules.DEFAULT, p.rules)
        assertTrue(p.errors.isEmpty())
        val r = p.rules.single()
        assertEquals(3, r.code)
        assertEquals("navi", r.short)
        assertEquals("live", r.long)
        assertEquals(600L, r.longMs)
        assertEquals("system", r.double)
        assertSame(KeyRules.DEFAULT, KeyRules.parse(JSONObject.NULL).rules)
    }

    @Test fun validMap() {
        val p = parse("""[{"code":3,"short":"navi:for_you","long":"live","longMs":800},{"code":"183","short":"app:com.x/.Main","double":null}]""")
        assertTrue(p.errors.isEmpty())
        assertEquals(2, p.rules.size)
        assertEquals("navi:for_you", p.rules[0].short)
        assertEquals(800L, p.rules[0].longMs)
        // The Menu/Home key keeps the system menu on a double press unless the map says otherwise.
        assertEquals("system", p.rules[0].double)
        assertEquals(183, p.rules[1].code)
        assertNull(p.rules[1].double)
        assertNull(p.rules[1].long)
    }

    /** C2: a broken entry is left out, never thrown in the key filter. */
    @Test fun badEntriesAreSkipped() {
        val p = parse("""[1, {"code":"x"}, {"short":"navi"}, {"code":3,"short":5}, {"code":3,"short":"reboot"}, {"code":3,"longMs":"soon"},
            {"code":3,"longMs":5}, {"code":0}, {"code":24,"short":"system"}]""")
        assertEquals(1, p.rules.size)
        assertEquals(24, p.rules[0].code)
        assertEquals(8, p.errors.size)
    }

    @Test fun allBadFallsBackToTheDefault() {
        val p = parse("""[{"code":"x"},[]]""")
        assertSame(KeyRules.DEFAULT, p.rules)
        assertEquals(2, p.errors.size)
        val notAList = KeyRules.parse(JSONObject("""{"code":3}"""))
        assertSame(KeyRules.DEFAULT, notAList.rules)
        assertEquals(1, notAList.errors.size)
    }

    @Test fun emptyMapIsAllowed() {
        val p = parse("[]")
        assertTrue(p.rules.isEmpty())
        assertTrue(p.errors.isEmpty())
    }

    @Test fun problems() {
        assertNull(KeyRules.problem(null))
        assertNull(KeyRules.problem(JSONObject.NULL))
        assertNull(KeyRules.problem(JSONArray("""[{"code":3,"short":"navi"}]""")))
        assertNotNull(KeyRules.problem("x"))
        assertNotNull(KeyRules.problem(JSONArray("""[{"code":3,"short":"navi"},{"code":"x"}]""")))
    }
}
