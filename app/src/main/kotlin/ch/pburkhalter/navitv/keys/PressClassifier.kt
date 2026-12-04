package ch.pburkhalter.navitv.keys

/**
 * Tells a short, a long and a double press of one key apart the way [KeyService] does (long: held [longMs]; double: a
 * second press within [doubleMs] after the first one's release), for the setup wizard's key test, which only shows what
 * would happen. Times are uptime milliseconds; [tick] is called regularly while a press may still be decided. A press
 * kind the rule does not have ([hasLong], [hasDouble]) is never reported: a long hold is then a short press, and a
 * short press is reported at once. No Android classes (JVM-tested).
 */
class PressClassifier(
    private val longMs: Long,
    private val doubleMs: Long,
    private val hasLong: Boolean,
    private val hasDouble: Boolean,
) {
    enum class Press { SHORT, LONG, DOUBLE }

    private var downAt = -1L
    private var longFired = false
    /** Release time of a short press that waits for a second one (−1: none). */
    private var shortAt = -1L
    /** The second press of a double: its release is swallowed. */
    private var swallowUp = false

    /** The key went down ([repeat]: the platform's auto repeat while it is held). */
    fun down(t: Long, repeat: Int = 0): Press? {
        if (repeat > 0) return tick(t)
        if (shortAt >= 0 && hasDouble && t - shortAt <= doubleMs) {
            shortAt = -1
            swallowUp = true
            downAt = -1
            return Press.DOUBLE
        }
        // A pending short press whose window ran out is decided before this new press.
        downAt = t
        longFired = false
        return null
    }

    fun up(t: Long): Press? {
        if (swallowUp) { swallowUp = false; return null }
        if (downAt < 0) return null
        val held = t - downAt
        downAt = -1
        if (longFired) return null
        if (hasLong && held >= longMs) return Press.LONG
        if (hasDouble) { shortAt = t; return null }
        return Press.SHORT
    }

    /** Decides what time alone decides: a hold that became long, a short press whose double window ran out. */
    fun tick(t: Long): Press? {
        if (downAt >= 0 && hasLong && !longFired && t - downAt >= longMs) { longFired = true; return Press.LONG }
        if (shortAt >= 0 && t - shortAt > doubleMs) { shortAt = -1; return Press.SHORT }
        return null
    }

    companion object {
        /** [KeyService]'s double-press window. */
        const val DOUBLE_MS = 320L
    }
}

/**
 * The keys the wizard's key capture lets through ([KeyService.capture], the wizard's own listening): the D-pad, OK,
 * Back and volume stay what they are, so the person can still move to „Überspringen“ while Navi listens.
 */
object KeyCapture {
    private val PASS = setOf(
        19, 20, 21, 22, 23, // KEYCODE_DPAD_UP, DOWN, LEFT, RIGHT, CENTER
        66, 160,            // KEYCODE_ENTER, NUMPAD_ENTER
        4, 111,             // KEYCODE_BACK, ESCAPE
        24, 25, 164,        // KEYCODE_VOLUME_UP, VOLUME_DOWN, VOLUME_MUTE
        26, 223, 224,       // KEYCODE_POWER, SLEEP, WAKEUP
    )

    /** Whether [code] keeps its normal meaning while the wizard listens for a key. */
    fun passes(code: Int): Boolean = code in PASS

    /** KEYCODE_HOME: the Menu key of the Wingo remote, which reaches only the accessibility key filter. */
    const val HOME = 3
}
