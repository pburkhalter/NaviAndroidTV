package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.ConsoleState
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Fokus's Spielen (owner 2026-12-06): the state line never names the wake path, the carousel's shapes. */
class PlayLogicTest {
    @Before fun english() {
        val o = JSONObject(File("src/main/assets/i18n/en.json").readText())
        val texts = HashMap<String, String>()
        for (k in o.keys()) texts[k] = o.getString(k)
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
    }

    private fun console(state: ConsoleState, input: String, wake: String = "") =
        Console("switch", "Nintendo Switch", "Switch", input, 0, state, wake = wake)

    @Test fun stateAndInputAlways() {
        assertEquals(t("play.online") + " · HDMI 3", FocusPlayLogic.stateLine(console(ConsoleState.ONLINE, "HDMI 3")))
        assertEquals(t("play.off") + " · HDMI 2", FocusPlayLogic.stateLine(console(ConsoleState.OFF, "HDMI 2")))
        assertEquals(t("play.ready") + " · HDMI 1", FocusPlayLogic.stateLine(console(ConsoleState.READY, "HDMI 1")))
    }

    @Test fun aWakeDeviceIsNeverNamed() {
        val line = FocusPlayLogic.stateLine(console(ConsoleState.OFF, "HDMI 2", wake = "button.example_wake"))
        assertEquals(t("play.off") + " · HDMI 2", line)
        assertFalse(line.contains("wake", ignoreCase = true))
    }

    @Test fun anInputNotDetectedYetSaysSo() {
        assertEquals(t("play.off") + " · " + t("start.card.play.not_detected"), FocusPlayLogic.stateLine(console(ConsoleState.OFF, "")))
        // A state not known: only the input (its own word would say the input twice).
        assertEquals(t("start.card.play.not_detected"), FocusPlayLogic.stateLine(console(ConsoleState.UNKNOWN, "")))
        assertEquals("HDMI 4", FocusPlayLogic.stateLine(console(ConsoleState.UNKNOWN, "HDMI 4")))
    }

    @Test fun onlyAConsoleThatIsOnIsLit() {
        assertTrue(FocusPlayLogic.lit(console(ConsoleState.ONLINE, "HDMI 1")))
        for (s in listOf(ConsoleState.READY, ConsoleState.OFF, ConsoleState.UNKNOWN)) assertFalse(FocusPlayLogic.lit(console(s, "HDMI 1")))
    }

    @Test fun carouselShapes() {
        // One alone and a pair: 640 wide, centred.
        assertEquals(FocusPlayLogic.Carousel(640f, 120f, 640f, false), FocusPlayLogic.carousel(1))
        assertEquals(FocusPlayLogic.Carousel(640f, 120f, 260f, false), FocusPlayLogic.carousel(2))
        // Three across the content width: 3 × 560 + 2 × 24 = 1728.
        val three = FocusPlayLogic.carousel(3)
        assertEquals(FocusPlayLogic.Carousel(560f, 24f, 96f, false), three)
        assertEquals(1728f, 3 * three.cellW + 2 * three.gap, 0.01f)
        assertEquals(373.33f, three.shotH, 0.01f)
        // Four and more run out at the right: the fourth is cut by the screen's edge.
        val many = FocusPlayLogic.carousel(6)
        assertTrue(many.runsOut)
        assertTrue(many.left + 4 * many.cellW + 3 * many.gap > 1920f)
        assertTrue(many.left + 3 * many.cellW + 2 * many.gap < 1920f)
    }
}
