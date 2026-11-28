package ch.pburkhalter.navitv.util

import ch.pburkhalter.navitv.core.t
import java.util.Calendar

/** Times as the UI writes them: relative days ("heute", "vor 3 Tagen" …), clock times ("20:15") and lengths ("2:14", "1:24:18"). */
object TimeText {
    fun ago(epochMs: Long, now: Long = System.currentTimeMillis()): String {
        val d = (now - epochMs) / 86_400_000L
        return when {
            d <= 0 -> t("time.today"); d == 1L -> t("time.yesterday"); d < 30 -> t("time.days_ago", d); d < 60 -> t("time.month_ago")
            d < 365 -> t("time.months_ago", d / 30); d < 730 -> t("time.year_ago"); else -> t("time.years_ago", d / 365)
        }
    }

    /** One calendar for [clock] (no formatter or date objects per call: the guide writes many times per frame). */
    private val cal = Calendar.getInstance()

    /** "20:15": the local clock time of [epochMs] (24 h, as on the box). Main thread. */
    fun clock(epochMs: Long): String {
        cal.timeInMillis = epochMs
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        return (if (h < 10) "0$h" else "$h") + ":" + (if (m < 10) "0$m" else "$m")
    }

    /** "2:14" or, from an hour on, "1:24:18": a position or length (a track, a movie: "Fortsetzen ab 1:24:18"). */
    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = s / 60 % 60
        val sec = s % 60
        val ss = if (sec < 10) "0$sec" else "$sec"
        return if (h > 0) "$h:" + (if (m < 10) "0$m" else "$m") + ":" + ss else "$m:$ss"
    }
}
