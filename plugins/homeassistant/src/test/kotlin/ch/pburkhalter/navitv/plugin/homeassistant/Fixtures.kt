package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.I18n
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Synthetic Home Assistant responses (src/test/resources/ha, invented names) and the English texts. */
internal object Fixtures {
    fun text(name: String): String = Fixtures::class.java.getResource("/ha/$name")!!.readText()

    fun array(name: String) = JSONArray(text(name))

    fun obj(name: String) = JSONObject(text(name))

    /** The states of `states.json` by entity id. */
    fun states(): Map<String, RawState> {
        val a = array("states.json")
        return (0 until a.length()).map { a.getJSONObject(it) }.associate { it.getString("entity_id") to RawState.of(it) }
    }

    /**
     * Loads the English bundles (this plugin's and core's, for `format.percent`) into [I18n] without an Android
     * context, so `t()` returns real texts. Tests run in the module directory.
     */
    fun english() {
        val map = HashMap<String, String>()
        for (path in listOf("src/main/assets/i18n/homeassistant/en.json", "../../core/src/main/assets/i18n/core/en.json")) {
            val o = JSONObject(File(path).readText())
            for (k in o.keys()) map[k] = o.getString(k)
        }
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, map)
    }
}
