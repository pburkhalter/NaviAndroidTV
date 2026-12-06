package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.PlayedTitle

/**
 * Which console is the one used last (owner 2026-12-06: Vollbild's Spielen shows it, Fokus's Spielen puts it first at
 * the left): the console that is online now, else Navi's own last switch ([GamesRepo.lastStarted]) unless a game was
 * played on another console since, else the console of the game played last, else the first. One rule for every page
 * (`summary/PlaySummary`, `ui/focus/FocusPlay`); no Android classes (JVM-tested).
 */
object ConsoleOrder {
    /** The console with the game played last and that game, or null when no console knows a game. */
    fun lastPlayed(consoles: List<Console>): Pair<Console, PlayedTitle>? =
        consoles.mapNotNull { c -> c.recent.firstOrNull()?.let { c to it } }.maxByOrNull { it.second.lastPlayed ?: 0L }

    /** The console used last of [consoles] ([started]: Navi's last switch, the console's id and when), null when there are none. */
    fun usedLast(consoles: List<Console>, started: Pair<String, Long>?): Console? {
        if (consoles.isEmpty()) return null
        consoles.firstOrNull { it.online }?.let { return it }
        val last = lastPlayed(consoles)
        // Navi's own last switch, unless a game was played on another console since.
        val used = started?.let { (id, at) -> consoles.firstOrNull { it.id == id }?.takeIf { at >= (last?.second?.lastPlayed ?: 0L) } }
        return used ?: last?.first ?: consoles.first()
    }

    /** [consoles] with the one used last first; the others keep their order (config `sources[]`). */
    fun usedLastFirst(consoles: List<Console>, started: Pair<String, Long>?): List<Console> {
        val first = usedLast(consoles, started) ?: return consoles
        return listOf(first) + consoles.filter { it !== first }
    }
}
