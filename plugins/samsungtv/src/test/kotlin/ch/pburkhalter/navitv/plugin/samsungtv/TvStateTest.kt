package ch.pburkhalter.navitv.plugin.samsungtv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvStateTest {
    private fun parse(json: String) = SamsungTvPlugin.parseState(JSONObject(json))

    @Test fun fullAnswer() {
        val s = parse("""{"inputSource":"HDMI4","volume":11,"mute":"muteOff","pictureMode":"Standard"}""")
        assertEquals(true, s.power)
        assertEquals("HDMI4", s.input)
        assertEquals(11, s.volume)
        assertEquals(false, s.muted)
    }

    @Test fun lenientValues() {
        val s = parse("""{"inputSource":" TV ","volume":"23","mute":"muteOn"}""")
        assertEquals("TV", s.input)
        assertEquals(23, s.volume)
        assertEquals(true, s.muted)
        assertEquals(true, parse("""{"mute":true}""").muted)
        assertEquals(false, parse("""{"mute":"off"}""").muted)
    }

    @Test fun unknownStaysNull() {
        val s = parse("""{"volume":"loud","mute":"maybe"}""")
        assertEquals(true, s.power)
        assertNull(s.input)
        assertNull(s.volume)
        assertNull(s.muted)
        // Outside 0–100 is no volume.
        assertNull(parse("""{"volume":250}""").volume)
    }
}
