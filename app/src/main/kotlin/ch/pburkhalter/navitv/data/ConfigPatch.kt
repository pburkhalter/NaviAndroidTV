package ch.pburkhalter.navitv.data

import ch.pburkhalter.navitv.keys.KeyRules
import ch.pburkhalter.navitv.nav.Nav
import org.json.JSONArray
import org.json.JSONObject

/** Config patches (`PATCH /api/v1/config`, adb): what they may contain and how they merge. No Android classes. */
object ConfigPatch {
    /**
     * Why [patch] must not be applied, or null when it may. Checked before anything changes: `version` belongs to Navi
     * (an older number would put the config aside at the next start), `keys.map` is read on every key press, and
     * `start` would otherwise drop what Start cannot show without a word.
     */
    fun problem(patch: JSONObject): String? {
        if (patch.has("version")) return "version is set by Navi"
        startProblem(patch.opt("start"))?.let { return "start: $it" }
        val keys = patch.opt("keys") as? JSONObject ?: return null
        if (!keys.has("map")) return null
        return KeyRules.problem(keys.opt("map"))?.let { "keys.map: $it" }
    }

    /**
     * Why a scene of [patch] (`home.scenes[i]`) must not be stored, or null: [check] is the home plugin's own rule
     * ([ch.pburkhalter.navitv.core.HomeControl.sceneProblem]: what may run as a scene; a paired client could otherwise
     * store any service as a "scene" and run it). A scene that is no object, or without an entity, is refused too.
     */
    fun sceneProblem(patch: JSONObject, check: (action: String, entity: String) -> String?): String? {
        val home = patch.opt("home") as? JSONObject ?: return null
        val v = home.opt("scenes")
        if (v == null || v == JSONObject.NULL) return null
        val a = v as? JSONArray ?: return "home.scenes: must be a list of scenes"
        for (i in 0 until a.length()) {
            val o = a.opt(i) as? JSONObject ?: return "home.scenes[$i]: must be an object with label and entity"
            val entity = o.optString("entity")
            if (entity.isEmpty()) return "home.scenes[$i]: entity missing"
            check(o.optString("service"), entity)?.let { return "home.scenes[$i]: $it" }
        }
        return null
    }

    /** Start's entries (config `start`): top-level pages and Filme/Serien ([Nav.startKeys]); other sections and unknown keys are not. */
    private fun startProblem(v: Any?): String? {
        if (v == null || v == JSONObject.NULL) return null
        val pages = Nav.startKeys.joinToString()
        val a = v as? JSONArray ?: return "must be a list of pages ($pages)"
        for (i in 0 until a.length()) {
            val k = a.opt(i) as? String ?: return "must be a list of pages ($pages)"
            if (k !in Nav.startKeys) return "'$k' is not a page Start can show (sections but movies and series open from Ansehen); possible: $pages"
        }
        return null
    }

    /** Deep-merges [src] into [dst]: objects merge, null removes, everything else replaces; new objects go through [wrap]. */
    fun merge(dst: JSONObject, src: JSONObject, wrap: (JSONObject) -> JSONObject) {
        for (k in src.keys()) {
            val v = src.get(k)
            val cur = dst.opt(k)
            if (v is JSONObject && cur is JSONObject) merge(cur, v, wrap)
            else if (v == JSONObject.NULL) dst.remove(k)
            else dst.put(k, if (v is JSONObject) wrap(v) else v)
        }
    }
}
