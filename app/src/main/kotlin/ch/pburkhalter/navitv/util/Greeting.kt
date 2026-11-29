package ch.pburkhalter.navitv.util

import ch.pburkhalter.navitv.core.t

/**
 * Start's greeting by time of day (night = evening), with the active profile's first name when there is one (owner
 * 2026-11-29): „Guten Morgen, Patrik.“; without a profile „Guten Abend.“.
 */
object Greeting {
    fun title(hour: Int, name: String? = null): String {
        val n = name?.trim().orEmpty()
        return when (hour) {
            in 5..10 -> if (n.isEmpty()) t("start.greeting.morning") else t("start.greeting.morning_name", n)
            in 11..16 -> if (n.isEmpty()) t("start.greeting.day") else t("start.greeting.day_name", n)
            in 17..23 -> if (n.isEmpty()) t("start.greeting.evening") else t("start.greeting.evening_name", n)
            else -> if (n.isEmpty()) t("start.greeting.night") else t("start.greeting.night_name", n)
        }
    }
}
