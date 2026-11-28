package ch.pburkhalter.navitv.plugin.homeassistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The compact event shapes of `subscribe_entities` (homeassistant/components/websocket_api/messages.py). */
class HaDiffTest {
    private val initial = JSONObject(
        """{"a":{
            "light.a":{"s":"on","a":{"brightness":200,"color_mode":"brightness","effect":"none","friendly_name":"A"},"c":"01J1","lc":1732400000.1},
            "switch.b":{"s":"off","a":{"friendly_name":"B"},"c":{"id":"01J2","parent_id":"01J0","user_id":null},"lc":1732400000.2}}}""",
    )

    private fun loaded() = HashMap<String, RawState>().also { HaDiff.apply(initial, it) }

    @Test fun addsWholeStates() {
        val m = HashMap<String, RawState>()
        val ch = HaDiff.apply(initial, m)
        assertEquals(setOf("light.a", "switch.b"), ch.changed)
        assertEquals("on", m.getValue("light.a").state)
        assertEquals(200, m.getValue("light.a").attrs.getInt("brightness"))
        assertEquals("off", m.getValue("switch.b").state)
    }

    @Test fun changeMergesStateAndAttributes() {
        val m = loaded()
        val ch = HaDiff.apply(JSONObject("""{"c":{"light.a":{"+":{"s":"off","lc":1732400100.0,"c":"01J3","a":{"brightness":null,"color_mode":null}}}}}"""), m)
        assertEquals(setOf("light.a"), ch.changed)
        val a = m.getValue("light.a")
        assertEquals("off", a.state)
        assertTrue(a.attrs.isNull("brightness"))
        assertEquals("A", a.attrs.getString("friendly_name"))  // untouched attributes stay
    }

    @Test fun anEmptyStateIsAChangeNullIsNot() {
        val m = loaded()
        HaDiff.apply(JSONObject("""{"c":{"switch.b":{"+":{"s":""}}}}"""), m)
        assertEquals("an emptied input_text keeps its new state", "", m.getValue("switch.b").state)
        HaDiff.apply(JSONObject("""{"c":{"switch.b":{"+":{"s":null,"a":{"x":1}}}}}"""), m)
        assertEquals("", m.getValue("switch.b").state)
    }

    @Test fun removedAttributesGo() {
        val m = loaded()
        HaDiff.apply(JSONObject("""{"c":{"light.a":{"+":{"lu":1732400200.0,"c":"01J4"},"-":{"a":["effect"]}}}}"""), m)
        assertFalse(m.getValue("light.a").attrs.has("effect"))
        assertEquals("on", m.getValue("light.a").state)
    }

    @Test fun contextOnlyChangeTouchesTheEntityButNotItsValues() {
        val m = loaded()
        val ch = HaDiff.apply(JSONObject("""{"c":{"switch.b":{"+":{"lu":1732400300.0,"c":{"parent_id":"01J9"}}}}}"""), m)
        assertEquals(setOf("switch.b"), ch.changed)
        assertEquals("off", m.getValue("switch.b").state)
    }

    @Test fun removeAndUnknownChanges() {
        val m = loaded()
        val ch = HaDiff.apply(JSONObject("""{"r":["switch.b","switch.never"],"c":{"light.unknown":{"+":{"s":"on"}}}}"""), m)
        assertEquals(setOf("switch.b"), ch.removed)
        assertTrue(ch.changed.isEmpty())  // a diff without a base state cannot be applied
        assertFalse("switch.b" in m)
        assertFalse("light.unknown" in m)
    }

    @Test fun readdAfterRemove() {
        val m = loaded()
        HaDiff.apply(JSONObject("""{"r":["light.a"]}"""), m)
        HaDiff.apply(JSONObject("""{"a":{"light.a":{"s":"unavailable","a":{"friendly_name":"A"},"c":"01J5","lc":1.0}}}"""), m)
        assertEquals("unavailable", m.getValue("light.a").state)
        assertFalse(m.getValue("light.a").attrs.has("brightness"))
    }
}
