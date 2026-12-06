package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.ConsoleState
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.pages.stateText

/**
 * Fokus's Spielen without views (JVM-tested): the line under a console's name and the carousel's shape. Owner
 * 2026-12-06 (docs/designs.md → Fokus → Spielen).
 */
object FocusPlayLogic {
    /**
     * The state and the input, always (owner 2026-12-06: „zeige auch da die Quelle. Dieses spezielle Wecken … müssen
     * wir da nicht extra aufzeigen“ — never the wake path): „Verbunden · HDMI 3“, „Aus · HDMI 2“; an input not known
     * yet „Bereit · Eingang noch nicht erkannt“. A console whose state is not known shows only the input (its state's
     * own word, „Eingang unbekannt“, would say the input twice). Klar's pages keep their own line
     * ([ch.pburkhalter.navitv.ui.pages.stateLine]).
     */
    fun stateLine(c: Console): String {
        val input = c.input.ifEmpty { t("start.card.play.not_detected") }
        return if (c.state == ConsoleState.UNKNOWN) input else stateText(c) + " · " + input
    }

    /** The state's dot in the accent: only a console that is on (Fokus: one accent, only for what plays or is on). */
    fun lit(c: Console): Boolean = c.state == ConsoleState.ONLINE

    /**
     * The carousel's cells for [n] consoles (canvas px; owner's mockups T1–T3, S4): every console the same size on one
     * line. Up to two a pair of 640 centred, 120 apart (one alone in the middle); three across the content width (560,
     * 24 apart); four and more 460 wide, 70 apart, from the margin out over the right edge ([runsOut]: it scrolls with
     * the focus, dots show how many).
     */
    fun carousel(n: Int, canvasW: Float = 1920f, margin: Float = 96f): Carousel = when {
        n <= 2 -> {
            val k = n.coerceAtLeast(1)
            Carousel(PAIR_W, PAIR_GAP, (canvasW - (k * PAIR_W + (k - 1) * PAIR_GAP)) / 2, runsOut = false)
        }
        n == 3 -> Carousel((canvasW - 2 * margin - 2 * THREE_GAP) / 3, THREE_GAP, margin, runsOut = false)
        else -> Carousel(MANY_W, MANY_GAP, margin, runsOut = true)
    }

    /** One carousel's shape: a cell's width, the gap, the first cell's left edge (canvas px), whether it runs out of the screen. */
    data class Carousel(val cellW: Float, val gap: Float, val left: Float, val runsOut: Boolean) {
        /** The picture's height: the renders are 3 : 2 (tools/consoleshot). */
        val shotH: Float get() = cellW * 2 / 3
    }

    private const val PAIR_W = 640f
    private const val PAIR_GAP = 120f
    private const val THREE_GAP = 24f
    private const val MANY_W = 460f
    private const val MANY_GAP = 70f
}
