package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.t
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How the home's devices read (docs/design.md → Zuhause): the kind of a device ("Licht", "Jalousien", "Heizung"), its main
 * value ("75 %", "21 °C", "Aus") and its short state line, made from [EntityState]'s fields (not from its tile text), so
 * an optimistic change shows the same words the pushed state will. The kind is the plugin's ([DeviceKind]); nothing
 * here reads entity ids. UI-free: the pages and the search use it.
 */
object HomeText {
    fun kindLabel(k: DeviceKind): String = when (k) {
        DeviceKind.LIGHT -> t("home.kind.light")
        DeviceKind.COVER -> t("home.kind.cover")
        DeviceKind.CLIMATE -> t("home.kind.climate")
        DeviceKind.FAN -> t("home.kind.fan")
        DeviceKind.MEDIA -> t("home.kind.media")
        DeviceKind.SWITCH -> t("home.kind.switch")
        else -> t("home.kind.other")
    }

    fun onOff(on: Boolean): String = if (on) t("common.on") else t("common.off")

    /** A temperature as the design writes it: "21 °C", "21,5 °C" (no decimals when whole). */
    fun temperature(v: Double, unit: String?): String {
        val s = if (abs(v - v.roundToInt()) < 0.05) v.roundToInt().toString() else String.format(I18n.locale, "%.1f", v)
        return "$s ${unit ?: "°C"}"
    }

    /** The big value of a device: "75 %", "21 °C", "An", "Aus"; "–" while it is unavailable. */
    fun value(s: EntityState?): String {
        s ?: return "…"
        if (!s.available) return "–"
        return when {
            s.kind == DeviceKind.CLIMATE -> if (!s.active && HomeFeature.TOGGLE in s.controls) t("common.off")
            else s.target?.let { temperature(it, s.unit) } ?: s.current?.let { temperature(it, s.unit) } ?: s.display
            HomeFeature.LEVEL in s.controls && s.level != null -> when {
                s.kind == DeviceKind.COVER -> t("format.percent", s.level)
                s.active -> t("format.percent", s.level)
                else -> t("common.off")
            }
            HomeFeature.TOGGLE in s.controls -> onOff(s.active)
            else -> s.display
        }
    }

    /** The state word after a device's name: "An", "Position", "Solltemperatur", "Geschlossen". */
    fun stateWord(s: EntityState?): String {
        s ?: return ""
        if (!s.available) return t("home.state.unavailable")
        return when (s.kind) {
            DeviceKind.CLIMATE -> if (s.active || HomeFeature.TOGGLE !in s.controls) t("home.state.target") else t("common.off")
            DeviceKind.COVER -> when {
                HomeFeature.LEVEL in s.controls -> if ((s.level ?: 0) == 0) t("home.state.closed") else t("home.state.position")
                else -> if (s.active) t("home.state.open") else t("home.state.closed")
            }
            DeviceKind.MEDIA -> s.detail?.takeIf { s.active } ?: onOff(s.active)
            else -> if (HomeFeature.TOGGLE in s.controls || HomeFeature.LEVEL in s.controls) onOff(s.active) else s.display
        }
    }

    /** The device's name without its kind ("Deckenlicht"), or null when it is only called by its kind. */
    fun name(s: EntityState?, kind: DeviceKind): String? = s?.name?.takeIf { it.isNotBlank() && !it.equals(kindLabel(kind), ignoreCase = true) }
}
