package ch.pburkhalter.navitv.theme

import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.pages.roomArt
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The design's tokens (docs/design.md → Tokens): its colours and radii, defaults, lengths, art. */
class ThemeTest {
    private val tokens = JSONObject(
        """{ "tokens": { "margin": 112, "ink": "#1b2848", "canvas_width": 1920,
                         "colors": { "calm": "#ffffff55", "panel_dark": "#101d39cc" }, "radii": { "row": 16 } },
             "art": { "landscape": "designs/clear/landscape.jpg", "kitchen": "designs/clear/kitchen.jpg",
                      "bedroom": "designs/clear/bedroom.jpg" },
             "tile_art": [ "landscape" ], "pages": { "home": "living-room" } }""",
    )

    @Test fun colorsAndRadiiAreParsedWithDefaults() {
        val th = Theme(tokens, 1920)
        assertEquals(0x55FFFFFF, th.calm)
        assertEquals(0xCC101D39.toInt(), th.panelDark)
        // Not in the file: the design's value.
        assertEquals(0x99FFFFFF.toInt(), th.focusFill)
        assertEquals(16f, th.rowRadius, 0f)
        assertEquals(175f, th.artistRadius, 0f)
    }

    @Test fun artNamesResolveThroughTheTheme() {
        val th = Theme(JSONObject(tokens.toString()).put("tile_art", org.json.JSONArray(listOf("landscape", "kitchen"))), 1920)
        assertEquals("designs/clear/kitchen.jpg", th.artPath("kitchen"))
        assertEquals("kitchen", th.artName("tile/3"))
        assertEquals("designs/clear/landscape.jpg", th.artPath("tile/4"))
        assertNull(th.artPath("aurora"))
        // Without art (an unreadable file) nothing resolves.
        val none = Theme(JSONObject(), 1920)
        assertNull(none.artPath("tile/0"))
        assertNull(none.artName("landscape"))
    }

    @Test fun theTrackFollowsInk() {
        val th = Theme(JSONObject(tokens.toString()).put("tokens", JSONObject("""{ "ink": "#000000" }""")), 1920)
        // Ink at 40 % unless set.
        assertEquals(0x66000000, th.track)
    }

    @Test fun lengthsScaleWithTheScreen() {
        val th = Theme(tokens, 1280)
        assertEquals(16f * 1280 / 1920, th.rowRadius, 0.001f)
        assertEquals(112f * 1280 / 1920, th.margin, 0.001f)
    }

    @Test fun tileArtUrlCyclesTheTileArt() {
        val th = Theme(tokens, 1920)
        assertEquals("asset:designs/clear/landscape.jpg", th.tileArtUrl(3))
        assertNull(Theme(JSONObject(), 1920).tileArtUrl(0))
    }

    @Test fun rowsHeightShowsOnlyWholeRows() {
        val th = Theme(tokens, 1920)
        val pad = rimPad(th)
        // Grid cards (200 high, 270 apart) from y 350: two rows end above the content's bottom line, a third would not.
        assertEquals(270f + 200f + 2 * pad, rowsHeight(th, 350f, 200f, 270f), 0.001f)
        val n = 1 + ((CONTENT_BOTTOM - 332f - 82f) / 100f).toInt()
        assertEquals((n - 1) * 100f + 82f + 2 * pad, rowsHeight(th, 332f, 82f, 100f), 0.001f)
    }

    @Test fun roomArtMatchesWholeWords() {
        val th = Theme(tokens, 1920)
        assertEquals("bedroom", roomArt(th, "Schlafzimmer"))
        assertEquals("bedroom", roomArt(th, "Elternschlafzimmer"))
        assertEquals("kitchen", roomArt(th, "Esszimmer"))
        assertEquals("kitchen", roomArt(th, "Wohnküche"))
        assertEquals("kitchen", roomArt(th, "Kitchen"))
        // Not inside a word.
        assertEquals("living-room", roomArt(th, "Fitness"))
        assertEquals("living-room", roomArt(th, "Büro Tessa"))
        assertEquals("living-room", roomArt(th, null))
    }

    @Test fun aModeIsLaidOverTheTokensGroupByGroup() {
        val json = JSONObject(
            """{ "tokens": { "margin": 96, "ink": "#111111", "colors": { "calm": "#ffffff12", "row": "#ffffff0a" } },
                 "modes": { "light": { "ink": "#16181d", "colors": { "calm": "#0000000a" } } } }""",
        )
        val light = Theme(json, 1920, Designs.FOCUS, Designs.LIGHT)
        assertEquals(0xFF16181D.toInt(), light.ink)
        assertEquals(0x0A000000, light.calm)
        // Kept from `tokens`: the group's other keys and the lengths.
        assertEquals(0x0AFFFFFF, light.rowFill)
        assertEquals(96f, light.margin, 0f)
        // A mode the file does not have: the tokens alone.
        assertEquals(0xFF111111.toInt(), Theme(json, 1920, Designs.FOCUS, Designs.DARK).ink)
    }

    @Test fun designsFallBackToKlarAndTheirFirstMode() {
        assertEquals(Designs.CLEAR, Designs.byId("navi").id)
        assertEquals(Designs.CLEAR, Designs.byId(null).id)
        val focus = Designs.byId(Designs.FOCUS)
        assertEquals(Designs.DARK, Designs.mode(focus, ""))
        assertEquals(Designs.LIGHT, Designs.mode(focus, Designs.LIGHT))
        assertEquals("", Designs.mode(Designs.byId(Designs.CLEAR), Designs.LIGHT))
    }

    @Test fun theLookIsReadFromTheTokensAndDefaultsToKlar() {
        // Without `look` (and with an unknown word): Klar's art backgrounds, glass player, HDMI view on the margin.
        for (json in listOf("{}", """{ "tokens": { "look": { "background": "photo", "player": "?", "hdmi": "" } } }""")) {
            val th = Theme(JSONObject(json), 1920)
            assertFalse(th.fieldBackground)
            assertFalse(th.minimalPlayer)
            assertFalse(th.centredHdmi)
        }
        // A mode may change a word too (the group is merged key by key).
        val th = Theme(JSONObject("""{ "tokens": { "look": { "background": "field", "player": "glass" } },
            "modes": { "dark": { "look": { "player": "minimal", "hdmi": "centre" } } } }"""), 1920, mode = "dark")
        assertTrue(th.fieldBackground)
        assertTrue(th.minimalPlayer)
        assertTrue(th.centredHdmi)
    }
}
