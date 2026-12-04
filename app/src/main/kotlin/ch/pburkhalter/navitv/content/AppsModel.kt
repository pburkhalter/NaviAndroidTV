package ch.pburkhalter.navitv.content

/**
 * The Apps page's rules without Android (owner 2026-12-04, docs/design.md → Apps; JVM-tested): which apps show in which
 * order, moving one, and what the launches Navi made say („Zuletzt geöffnet“, „Diese Woche 4×“, the apps used last).
 */
object AppsModel {
    /** Launch times kept per app: the last [KEEP_DAYS] days, at most [KEEP]. */
    const val KEEP = 40
    const val KEEP_DAYS = 30
    private const val DAY = 86_400_000L

    /**
     * The page's apps: [installed] (packages in their own order, the list's) without [hidden], those in the owner's
     * [order] first in that order, every other one (a new app) after them in [installed]'s order. Duplicates go.
     */
    fun arrange(installed: List<String>, order: List<String>, hidden: Collection<String>): List<String> {
        val shown = installed.filter { it !in hidden }.distinct()
        val set = shown.toHashSet()
        val first = order.filter { it in set }.distinct()
        val known = first.toHashSet()
        return first + shown.filter { it !in known }
    }

    /** [list] with the entry at [from] moved to [to] (both clamped to the list). */
    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (list.isEmpty() || from !in list.indices) return list
        val out = list.toMutableList()
        val v = out.removeAt(from)
        out.add(to.coerceIn(0, out.size), v)
        return out
    }

    /**
     * The order to store after the page showed [shown] in a new order: [shown]'s, then what [stored] had of apps the page
     * does not show now (hidden or uninstalled ones keep their place for when they come back, at the end).
     */
    fun storeOrder(shown: List<String>, stored: List<String>): List<String> = shown + stored.filter { it !in shown }

    /** [times] with a launch at [now]: only the last [KEEP_DAYS] days, at most [KEEP], newest last. */
    fun record(times: List<Long>, now: Long): List<Long> = (times.filter { now - it < KEEP_DAYS * DAY } + now).takeLast(KEEP)

    /** Launches of the last seven days before [now]. */
    fun week(times: List<Long>, now: Long): Int = times.count { now - it in 0 until 7 * DAY }

    /** The apps of [shown] launched last, newest first, at most [n] (never-launched ones not at all). */
    fun recent(launches: Map<String, List<Long>>, shown: List<String>, n: Int): List<String> =
        shown.mapNotNull { p -> launches[p]?.maxOrNull()?.let { p to it } }.sortedByDescending { it.second }.take(n).map { it.first }
}
