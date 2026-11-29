package ch.pburkhalter.navitv.content

import android.content.Context
import android.os.SystemClock
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.t

/**
 * Where music plays now, for Musik's hero and the full-screen player (owner 2026-11-29): the music service's own
 * playback (Navi itself or a Connect device), or a speaker of the home (a Sonos or a group of them, through the home).
 */
sealed class ActiveOutput {
    class Service(val now: MusicNow) : ActiveOutput()

    /**
     * A speaker of the home: [state] what it plays (a group: its member that plays), [ids] the speakers its volume
     * stands for (a group's members; a speaker playing with others: all of them).
     */
    class Home(val speaker: Speaker, val state: EntityState, val ids: List<String>) : ActiveOutput()
}

/** The one rule for [ActiveOutput] and what the pages do with it: its name, its volume, a volume step. */
object ActiveOutputs {
    /** The device the service plays on when it names none: Navi itself. */
    const val NAVI = "Navi"

    /**
     * What the service plays, else a speaker of the home that plays ([sentTo], where Navi sent music, first; one alone
     * before a group), else what the service holds paused; null: nothing.
     */
    fun pick(now: MusicNow?, speakers: List<Speaker>, states: Map<String, EntityState>, sentTo: String?): ActiveOutput? {
        if (now != null && now.np.playing) return ActiveOutput.Service(now)
        fun home(s: Speaker): ActiveOutput.Home? {
            if (!SpeakerVolume.playing(s, states)) return null
            val st = SpeakerVolume.state(s, states)?.takeIf { it.media != null } ?: return null
            return ActiveOutput.Home(s, st, if (s.group) s.members else st.media?.grouped?.takeIf { it.size > 1 } ?: listOf(s.id))
        }
        sentTo?.let { id -> speakers.firstOrNull { it.id == id }?.let { s -> home(s)?.let { return it } } }
        for (s in speakers.sortedBy { it.group }) home(s)?.let { return it }
        return now?.let { ActiveOutput.Service(it) }
    }

    /**
     * Its name: the service's device; a speaker by its name, a group of the home's by the group's („Lautsprecher
     * Wohnung“), Sonos playing together by the home's group of exactly them, else „Wohnzimmer + 2“.
     */
    fun name(o: ActiveOutput, speakers: List<Speaker>): String = when (o) {
        is ActiveOutput.Service -> o.now.np.device ?: NAVI
        is ActiveOutput.Home -> when {
            o.speaker.group || o.ids.size < 2 -> o.speaker.name
            else -> speakers.firstOrNull { it.group && it.members.toSet() == o.ids.toSet() }?.name
                ?: t("music.speaker_and", speakers.firstOrNull { it.id == o.ids.first() }?.name ?: o.speaker.name, o.ids.size - 1)
        }
    }

    /** The player's room line: the name, and for several speakers „· 3 Lautsprecher“. */
    fun roomLine(o: ActiveOutput, speakers: List<Speaker>): String {
        val n = name(o, speakers)
        return if (o is ActiveOutput.Home && o.ids.size > 1) t("music.output.speakers", n, o.ids.size) else n
    }

    /** Its volume: the device's (null when it has none), a group's quietest member's. */
    fun volume(o: ActiveOutput, states: Map<String, EntityState>): Int? = when (o) {
        is ActiveOutput.Service -> o.now.np.volume
        is ActiveOutput.Home -> SpeakerVolume.of(o.ids, states)
    }

    /**
     * One step [up] or down from [current] ([SpeakerVolume.step]: the multiples of 5): the service's device through the
     * service, a speaker or group through the home (every member to the new value). Returns the new value, null when
     * the volume is not known. Main thread.
     */
    fun step(ctx: Context, o: ActiveOutput, current: Int?, up: Boolean, onError: (String) -> Unit): Int? = when (o) {
        is ActiveOutput.Service -> current?.let { cur ->
            SpeakerVolume.step(cur, up).also { to -> MusicRepo.setVolume(o.now.service, to) { e -> if (e != null) onError(e) } }
        }
        is ActiveOutput.Home -> HomeRepo.stepVolume(ctx, o.ids, up, onError)
    }

    /** Where a speaker's track is now (its position run on by the clock while it plays), and its length. */
    fun homePosition(o: ActiveOutput.Home): Pair<Long, Long> {
        val md = o.state.media ?: return 0L to 0L
        val p = if (md.playing && md.at > 0) md.positionMs + (System.currentTimeMillis() - md.at) else md.positionMs
        return (if (md.durationMs > 0) p.coerceIn(0, md.durationMs) else p) to md.durationMs
    }

    /** A volume set here is shown for this long, until the answers carry it. */
    const val HOLD_MS = 3000L

    /** Uptime now (the pages' hold of a volume they set). */
    fun clock(): Long = SystemClock.uptimeMillis()
}
