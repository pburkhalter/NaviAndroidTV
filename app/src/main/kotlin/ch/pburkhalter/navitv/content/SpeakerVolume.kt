package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.Speaker

/**
 * The speakers' volume and a group's state (owner 2026-11-29, on the box): a step moves to the next multiple of 5 (from
 * 7: up 10, down 5; from 10: 15 and 5); a group shows its quietest member's volume and a change sets every member to the
 * new value, so the group stays aligned; a group plays when any member plays. No Android classes (JVM-tested).
 */
object SpeakerVolume {
    const val STEP = 5

    /** One step [up] or down from [current], on the multiples of [STEP], within 0–100. */
    fun step(current: Int, up: Boolean): Int {
        val r = current.coerceIn(0, 100) % STEP
        val base = current.coerceIn(0, 100) - r
        val to = when {
            r == 0 -> base + if (up) STEP else -STEP
            up -> base + STEP
            else -> base
        }
        return to.coerceIn(0, 100)
    }

    /**
     * The speakers a volume of [s] stands for: a group's members; a speaker that plays with others (its Sonos group,
     * leader first) all of them when [together]; else itself.
     */
    fun members(s: Speaker, states: Map<String, EntityState>, together: Boolean = false): List<String> = when {
        s.group -> s.members
        together -> states[s.id]?.media?.grouped?.takeIf { it.size > 1 } ?: listOf(s.id)
        else -> listOf(s.id)
    }

    /** The volume [ids] show together: the quietest one's (null when none is known). */
    fun of(ids: List<String>, states: Map<String, EntityState>): Int? = ids.mapNotNull { states[it]?.level }.minOrNull()

    /** The state that stands for [s]: a group's first member that plays (else its first member's, else its own). */
    fun state(s: Speaker, states: Map<String, EntityState>): EntityState? {
        if (!s.group) return states[s.id]
        return s.members.mapNotNull { states[it] }.let { m -> m.firstOrNull { it.media?.playing == true } ?: m.firstOrNull() } ?: states[s.id]
    }

    /** Whether [s] plays (a group: any member). */
    fun playing(s: Speaker, states: Map<String, EntityState>): Boolean =
        if (s.group) s.members.any { states[it]?.media?.playing == true } else states[s.id]?.media?.playing == true
}
