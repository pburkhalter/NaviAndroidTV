package ch.pburkhalter.navitv.data

import java.util.Calendar
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Sunrise, solar noon and sunset for a day and place (NOAA approximation, ±2 min), in local minutes after midnight. */
object Sun {
    class Times(val rise: Int, val noon: Int, val set: Int)

    fun times(day: Calendar, lat: Double, lon: Double): Times {
        val n = day.get(Calendar.DAY_OF_YEAR)
        val g = 2 * Math.PI / 365.0 * (n - 1)
        val eq = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val la = Math.toRadians(lat)
        val c = (cos(Math.toRadians(90.833)) / (cos(la) * cos(decl)) - tan(la) * tan(decl)).coerceIn(-1.0, 1.0)
        val ha = Math.toDegrees(acos(c))
        val tz = (day.get(Calendar.ZONE_OFFSET) + day.get(Calendar.DST_OFFSET)) / 60_000.0
        val noon = 720 - 4 * lon - eq + tz
        return Times((noon - 4 * ha).toInt(), noon.toInt(), (noon + 4 * ha).toInt())
    }

    /** Whether the sun is below the horizon at [now] (polar night: always; midnight sun: never). */
    fun isNight(now: Calendar, lat: Double, lon: Double): Boolean {
        val t = times(now, lat, lon)
        // Midnight sun: rise and set a whole day apart (the sun never sets).
        if (t.set - t.rise >= 24 * 60 - 1) return false
        val m = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        // Near the polar circle the day wraps over midnight: a sunset after it (Reykjavik in June: 00:03) leaves the first
        // minutes light, a sunrise before it (the day's rise lies yesterday) makes the last minutes light again.
        if (t.set >= 24 * 60 && m < t.set - 24 * 60) return false
        if (t.rise < 0 && m >= t.rise + 24 * 60) return false
        return m < t.rise || m >= t.set
    }
}
