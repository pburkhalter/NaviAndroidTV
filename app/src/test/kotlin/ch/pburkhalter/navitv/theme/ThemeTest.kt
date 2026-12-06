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

    @Test fun rowsHeightReachesTheContentBottom() {
        val th = Theme(tokens, 1920)
        val pad = rimPad(th)
        // From a rim above the first row's shape down to the content's bottom line, where a cut row fades.
        assertEquals(th.px(CONTENT_BOTTOM) - 350f + pad, rowsHeight(th, 350f), 0.001f)
        assertEquals(th.px(CONTENT_BOTTOM) - 332f + pad, rowsHeight(th, 332f), 0.001f)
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

    @Test fun secondaryTextDefaultsToMuted() {
        val th = Theme(JSONObject("""{ "tokens": { "muted": "#9aa0aa" } }"""), 1920)
        assertEquals(0xFF9AA0AA.toInt(), th.mutedSurface)
        // Dimmed once more: the muted colour at 75 % (191), as Spielen's state line of a console not chosen always was.
        assertEquals(0xBF9AA0AA.toInt(), th.mutedSoft)
        assertEquals(0x6016181D, Theme.withAlphaOf(0xC016181D.toInt(), 0.5f))
    }

    /**
     * Fokus's light mode (owner 2026-12-06): secondary text on the colour field reads at WCAG AA against the fields the
     * emulator showed (details, Zuhause, Filme: #9b9bb3 … #c7becb), the solid surfaces keep their grey (AA on the panel),
     * and the dark mode keeps its muted grey to the pixel.
     */
    @Test fun fokusSecondaryTextReadsOnTheLightField() {
        val json = JSONObject(java.io.File("src/main/assets/designs/focus/design.json").readText())
        val light = Theme(json, 1920, Designs.FOCUS, Designs.LIGHT)
        for (field in listOf(0xFF9B9BB3.toInt(), 0xFFB1AEBF.toInt(), 0xFFC7BECB.toInt(), 0xFFDFE2E7.toInt())) {
            val c = contrast(over(light.muted, field), field)
            assertTrue("muted on #%06x: %.2f".format(field and 0xFFFFFF, c), c >= 4.5)
            // The softer line (a console not chosen) stays readable, lighter than the muted line.
            assertTrue(contrast(over(light.mutedSoft, field), field) in 3.0..c)
        }
        val panel = light.panelSolid or 0xFF000000.toInt()
        assertTrue(contrast(over(light.mutedSurface, panel), panel) >= 4.5)
        val dark = Theme(json, 1920, Designs.FOCUS, Designs.DARK)
        assertEquals(0xFF9AA0AA.toInt(), dark.muted)
        assertEquals(dark.muted, dark.mutedSurface)
        assertEquals(0xBF9AA0AA.toInt(), dark.mutedSoft)
    }

    /** [c] (ARGB) laid over the opaque [ground]. */
    private fun over(c: Int, ground: Int): Int {
        val a = (c ushr 24) / 255.0
        fun ch(s: Int) = ((c shr s and 0xFF) * a + (ground shr s and 0xFF) * (1 - a)).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun contrast(a: Int, b: Int): Double {
        fun lum(c: Int): Double {
            fun ch(s: Int): Double { val v = (c shr s and 0xFF) / 255.0; return if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
            return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
        }
        val (x, y) = lum(a) to lum(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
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
