package ch.pburkhalter.navitv.util

import ch.pburkhalter.navitv.core.t

/** Start's greeting by time of day. */
object Greeting {
    fun title(hour: Int): String = when (hour) {
        in 5..10 -> t("start.greeting.morning")
        in 11..16 -> t("start.greeting.day")
        in 17..23 -> t("start.greeting.evening")
        else -> t("start.greeting.night")
    }
}
