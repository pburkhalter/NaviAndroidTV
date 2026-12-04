package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.util.TimeText
import java.util.Calendar

/**
 * The bell's words (UI language), shared by both designs' lists and the API (a voice assistant says them): „Sternenpfad
 * ist verfügbar.“, „Film · angefragt von dir · vor 12 Min.“, „Home Assistant nicht erreichbar“, „Zuhause · seit 19:52“.
 */
object NotifyText {
    /** „Sternenpfad ist verfügbar.“, „Hochland · Staffel 2 ist verfügbar.“ */
    fun title(e: NotifyEntry): String = when {
        e.kind != MediaKind.SERIES || e.seasons.isEmpty() -> t("notify.available", e.title)
        e.seasons.size == 1 -> t("notify.available_season", e.title, e.seasons[0])
        else -> t("notify.available_seasons", e.title, e.seasons.joinToString(", "))
    }

    /** „Film · angefragt von dir · vor 12 Min.“ ([names]: a library account's Navi profile name, else null). */
    fun line(e: NotifyEntry, names: (String) -> String?, now: Long = System.currentTimeMillis()): String =
        listOf(t(if (e.kind == MediaKind.SERIES) "notify.kind.series" else "notify.kind.movie"), by(e, names), ago(e.at, now)).joinToString(" · ")

    /** Who asked: „angefragt von dir“, else the Navi profile's name for that account, else the request service's. */
    fun by(e: NotifyEntry, names: (String) -> String?): String = if (e.mine) t("notify.by_you")
        else t("notify.by", names(e.requesterAccount).takeIf { !it.isNullOrBlank() } ?: e.requestedBy.ifBlank { t("notify.by_someone") })

    /** „gerade eben“, „vor 12 Min.“, „vor 2 Std.“, then the days („gestern“, „vor 3 Tagen“). */
    fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
        val min = (now - at) / 60_000L
        return when {
            min < 1 -> t("notify.time.now")
            min < 60 -> t("notify.time.minutes", min)
            min < 24 * 60 && sameDay(at, now) -> t("notify.time.hours", min / 60)
            else -> TimeText.ago(at, now)
        }
    }

    /** „Home Assistant nicht erreichbar“, „Mediathek nicht erreichbar“, „Spotify-Anmeldung abgelaufen“, „Fernzugang getrennt“. */
    fun title(p: ServiceProblem): String = when (p.kind) {
        ProblemKind.UNREACHABLE -> if (p.library) t("notify.problem.library") else t("notify.problem.unreachable", p.service)
        ProblemKind.LOGIN -> t("notify.problem.login", p.service)
        ProblemKind.DISCONNECTED -> t("notify.problem.remote")
    }

    /** „Zuhause · seit 19:52“ (today), „· seit gestern“, „· seit 3 Tagen“. */
    fun line(p: ServiceProblem, now: Long = System.currentTimeMillis()): String {
        val days = ((startOfDay(now) - startOfDay(p.since)) / 86_400_000L).toInt()
        val since = when {
            days <= 0 -> t("notify.since", TimeText.clock(p.since))
            days == 1 -> t("notify.since_yesterday")
            else -> t("notify.since_days", days)
        }
        return if (p.area.isEmpty()) since else p.area + " · " + since
    }

    /** The row's one action: „Einrichten ›“ for a login, else „Erneut versuchen“. */
    fun action(p: ServiceProblem): String = if (p.kind == ProblemKind.LOGIN && p.setupRoute != null) t("notify.action.setup") else t("notify.action.retry")

    private fun startOfDay(ms: Long): Long = Calendar.getInstance().run {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        timeInMillis
    }

    private fun sameDay(a: Long, b: Long) = startOfDay(a) == startOfDay(b)
}
