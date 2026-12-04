package ch.pburkhalter.navitv.ui.subpages.wizard

/** How a step stands on the wizard's rail and its summary. */
enum class StepState { OPEN, DONE, SKIPPED, NOT_NEEDED }

/**
 * The setup wizard's steps in order (docs/navigation.md → Setup wizard) and where the person is: which are done,
 * skipped or not needed, which one shows, where „Weiter“ and „Zurück“ lead. Pure (JVM-tested); the screen
 * ([ch.pburkhalter.navitv.ui.subpages.WizardScreen]) decides what each step is and when it is done.
 *
 * Every step but the [required] ones may be skipped; the first (Willkommen) and the last (Fertig) are no tasks. A step
 * marked [StepState.NOT_NEEDED] (Quellen after „nur HDMI-CEC“, Fernzugang while the server answers at home) is passed
 * over both ways.
 */
class WizardSteps(val keys: List<String>, private val required: Set<String> = emptySet()) {
    private val states = HashMap<String, StepState>()

    init { require(keys.isNotEmpty()) }

    var index = 0
        private set

    val current: String get() = keys[index]
    val count: Int get() = keys.size

    fun state(key: String): StepState = states[key] ?: StepState.OPEN
    fun isRequired(key: String) = key in required
    fun isTask(key: String) = key != keys.first() && key != keys.last()
    fun canSkip(key: String) = isTask(key) && !isRequired(key)

    /** [key] is done now (true) or no longer (false: back to open, a skip or „not needed“ stays). */
    fun setDone(key: String, done: Boolean) {
        if (done) states[key] = StepState.DONE
        else if (states[key] == StepState.DONE) states.remove(key)
    }

    /** Skipped by the person: kept as skipped unless it is done; a required step cannot be skipped. */
    fun skip(key: String): Boolean {
        if (!canSkip(key)) return false
        if (state(key) != StepState.DONE) states[key] = StepState.SKIPPED
        return true
    }

    /** Not needed here (passed over by itself). */
    fun notNeeded(key: String) { if (state(key) != StepState.DONE) states[key] = StepState.NOT_NEEDED }

    fun go(i: Int) { index = i.coerceIn(0, keys.size - 1) }

    /** The step after [from] that is needed (the last step at most). */
    fun nextIndex(from: Int = index): Int {
        var i = from + 1
        while (i < keys.size - 1 && state(keys[i]) == StepState.NOT_NEEDED) i++
        return i.coerceAtMost(keys.size - 1)
    }

    /** The needed step before [from]; −1 when there is none (Back then leaves the wizard). */
    fun prevIndex(from: Int = index): Int {
        var i = from - 1
        while (i > 0 && state(keys[i]) == StepState.NOT_NEEDED) i--
        return i
    }

    /** „Weiter“ may leave [key]: done, or not required. */
    fun mayLeave(key: String, done: Boolean) = done || !isRequired(key)

    /** The first skipped step (Fertig's „Übersprungenes einrichten“); −1 when none. */
    fun firstSkipped(): Int = keys.indexOfFirst { state(it) == StepState.SKIPPED }

    /** Where a wizard that restarted Navi (a language change) goes on: [key]'s index, else the first step. */
    fun resume(key: String) { go(keys.indexOf(key).coerceAtLeast(0)) }

    companion object {
        const val WELCOME = "welcome"
        const val REMOTE = "remote"
        const val TV = "tv"
        const val SOURCES = "sources"
        const val TUNNEL = "tunnel"
        const val LIBRARY = "library"
        const val MUSIC = "music"
        const val HOME = "home"
        const val REQUESTS = "requests"
        const val CONSOLES = "consoles"
        const val PROFILES = "profiles"
        const val DONE = "done"

        /** The owner's order (2026-12-04); [MUSIC] stands for every music service, each its own step. */
        val ORDER = listOf(WELCOME, REMOTE, TV, SOURCES, TUNNEL, LIBRARY, MUSIC, HOME, REQUESTS, CONSOLES, PROFILES, DONE)

        /**
         * The steps there are: those of [ORDER] in [available] (Willkommen and Fertig always), [MUSIC] replaced by one
         * key per music service in [music] (`music:<plugin id>`).
         */
        fun order(available: Set<String>, music: List<String> = emptyList()): List<String> = ORDER.flatMap { k ->
            when {
                k == WELCOME || k == DONE -> listOf(k)
                k == MUSIC -> music.map { "$MUSIC:$it" }
                k in available -> listOf(k)
                else -> emptyList()
            }
        }
    }
}
