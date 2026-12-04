package ch.pburkhalter.navitv.data

import ch.pburkhalter.navitv.core.t
import org.json.JSONObject

/** An app shortcut: package, optional explicit activity and label override. */
data class AppRef(val pkg: String, val activity: String? = null, val label: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("pkg", pkg).apply {
        if (activity != null) put("activity", activity)
        if (label != null) put("label", label)
    }

    companion object {
        fun from(o: JSONObject?): AppRef? {
            val pkg = o?.optString("pkg").orEmpty()
            if (pkg.isEmpty()) return null
            return AppRef(pkg, o!!.optString("activity").ifEmpty { null }, o.optString("label").ifEmpty { null })
        }
    }
}

/**
 * An external source on a TV input (console, player, …). [category] decides where the UI shows it ("console" →
 * Play; "live": a live TV receiver, owner 2026-11-27, switched to like a player). [source] = "<plugin>:<sourceId>" of a SourceControl that brings it onto the screen locally; empty = not
 * detected yet, the card shows [hint] instead. hdmi 0 = unknown.
 */
data class ExternalSource(
    val id: String, val name: String, val short: String, val hdmi: Int, val color: Int, val enabled: Boolean,
    val source: String = "", val hint: String = "",
    /** Text under the logo on the card ("" when the logo already carries the name). */
    val caption: String = short,
    val category: String = CONSOLE,
    /**
     * A Home device whose natural action wakes this source before Navi puts it on the TV (the Switch 2's ESP32 waker:
     * `button.switch_2_wake`; chosen on the phone page), "" = none.
     */
    val wake: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("category", category).put("name", name).put("short", short).put("hdmi", hdmi)
        .put("color", String.format("#%06X", color and 0xFFFFFF)).put("enabled", enabled).put("source", source).put("hint", hint)
        .put("caption", caption).put("wake", wake)

    companion object {
        fun from(o: JSONObject?): ExternalSource? {
            o ?: return null
            val id = o.optString("id").ifEmpty { return null }
            val color = try { android.graphics.Color.parseColor(o.optString("color", "#333A55")) } catch (e: Exception) { 0xFF333A55.toInt() }
            val short = o.optString("short", o.optString("name", id))
            return ExternalSource(id, o.optString("name", id), short, o.optInt("hdmi", 0), color,
                o.optBoolean("enabled", true), o.optString("source"), o.optString("hint"), o.optString("caption", short),
                o.optString("category", CONSOLE).ifEmpty { CONSOLE }, o.optString("wake"))
        }

        const val CONSOLE = "console"
        const val PLAYER = "player"
        const val OTHER = "other"
        const val LIVE = "live"
        val CATEGORIES = listOf(CONSOLE, PLAYER, OTHER, LIVE)

        /** The category's name in the UI language. */
        fun categoryName(category: String): String = when (category) {
            CONSOLE -> t("source.category.console")
            PLAYER -> t("source.category.player")
            OTHER -> t("source.category.other")
            LIVE -> t("source.category.live")
            else -> category
        }
    }
}

/**
 * A scene the owner chose (config `home.scenes[]`, Zuhause's scenes): runs [entity] through
 * [ch.pburkhalter.navitv.core.HomeControl.runScene]. [action] is the home plugin's own word for how (JSON `service`,
 * opaque here; Home Assistant: "script.turn_on"), "" = the entity's natural action. Needs an entity or an action.
 */
data class HomeScene(val label: String, val icon: String, val action: String, val entity: String, val confirm: Boolean) {
    /** What names it as a favourite (`home.favorites`): its entity, else its action. */
    val id: String get() = entity.ifEmpty { action }

    fun toJson(): JSONObject = JSONObject().put("label", label).put("icon", icon).put("service", action).put("entity", entity).put("confirm", confirm)

    companion object {
        fun from(o: JSONObject?): HomeScene? {
            o ?: return null
            val action = o.optString("service")
            val entity = o.optString("entity")
            if (action.isEmpty() && entity.isEmpty()) return null
            return HomeScene(o.optString("label", entity.ifEmpty { action }), o.optString("icon", "auto_awesome"), action, entity, o.optBoolean("confirm", false))
        }
    }
}
