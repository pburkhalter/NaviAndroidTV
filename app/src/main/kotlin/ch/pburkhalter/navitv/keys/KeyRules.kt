package ch.pburkhalter.navitv.keys

import org.json.JSONArray
import org.json.JSONObject

/**
 * A mapped key: actions for a short press, a long press (held [longMs]) and a double press (within [KeyService]'s
 * double-press window). Actions: "navi", "navi:<destination>" (a page or section of the navigation model, e.g.
 * "navi:live", docs/navigation.md), "live", "system", "settings", "app:<pkg>[/<activity>]", "none".
 */
class KeyRule(val code: Int, val short: String?, val long: String?, val longMs: Long, val double: String? = null)

/**
 * Config `keys.map` → [KeyRule]s. The map is read inside the accessibility key filter, so a broken one must never
 * throw there: [parse] skips bad entries (and falls back to [DEFAULT] when nothing usable is left), [problem] lets a
 * config patch be refused before it is stored. No Android classes.
 */
object KeyRules {
    /** KEYCODE_HOME: the remote's Menu key on the Wingo box. */
    private const val HOME = 3
    private const val MAX_CODE = 999

    const val DEFAULT_JSON = """[{"code":3,"short":"navi","long":"live","longMs":600,"double":"system"}]"""
    val DEFAULT: List<KeyRule> = entries(JSONArray(DEFAULT_JSON)).rules

    class Parsed(val rules: List<KeyRule>, val errors: List<String>)

    /** The rules of [map] (null: no map, the default); [Parsed.errors] names every entry that was left out. */
    fun parse(map: Any?): Parsed {
        if (map == null || map == JSONObject.NULL) return Parsed(DEFAULT, emptyList())
        val a = map as? JSONArray ?: return Parsed(DEFAULT, listOf("not a list"))
        val p = entries(a)
        // A map whose every entry is broken would leave the Menu key dead: the default instead.
        return if (p.rules.isEmpty() && p.errors.isNotEmpty()) Parsed(DEFAULT, p.errors) else p
    }

    /**
     * [r] as one `keys.map` entry: every action written, "" for none (read back as none, so the Menu key's default double
     * is not implied and [KeyService] does not wait for a long or a second press that does nothing).
     */
    fun toJson(r: KeyRule): JSONObject = JSONObject().put("code", r.code).put("short", r.short ?: "")
        .put("long", r.long ?: "").put("longMs", r.longMs).put("double", r.double ?: "")

    /**
     * The `keys.map` with [rule] in it (the setup wizard's remote step): the rules in effect now ([parse]: the default
     * when there is no map, so the Menu key keeps its rule when another key is chosen), the one for the same key code
     * replaced.
     */
    fun withRule(map: Any?, rule: KeyRule): JSONArray {
        val out = JSONArray()
        for (r in parse(map).rules) if (r.code != rule.code) out.put(toJson(r))
        out.put(toJson(rule))
        return out
    }

    /** The rule for [code] in [map], null when there is none. */
    fun ruleFor(map: Any?, code: Int): KeyRule? = parse(map).rules.firstOrNull { it.code == code }

    /** Why [map] is not a valid `keys.map` (null: it is; JSON null removes the map, which is fine too). */
    fun problem(map: Any?): String? {
        if (map == null || map == JSONObject.NULL) return null
        if (map !is JSONArray) return "must be a list of {code, short, long, longMs, double}"
        return entries(map).errors.firstOrNull()
    }

    private fun entries(a: JSONArray): Parsed {
        val rules = ArrayList<KeyRule>(a.length())
        val errors = ArrayList<String>()
        for (i in 0 until a.length()) {
            val r = rule(a.opt(i))
            if (r is KeyRule) rules += r else errors += "entry ${i + 1}: $r"
        }
        return Parsed(rules, errors)
    }

    /** A [KeyRule], or the reason (a String) why [v] is none. */
    private fun rule(v: Any?): Any {
        val o = v as? JSONObject ?: return "not an object"
        val code = int(o.opt("code")) ?: return "code must be a number"
        if (code !in 1..MAX_CODE) return "code $code out of range"
        val actions = arrayOfNulls<String>(3)
        for ((i, k) in listOf("short", "long", "double").withIndex()) {
            val a = o.opt(k) ?: continue
            if (a == JSONObject.NULL) continue
            val s = a as? String ?: return "$k must be text"
            if (s.isNotEmpty() && !validAction(s)) return "$k: unknown action '$s'"
            actions[i] = s.ifEmpty { null }
        }
        val longMs = if (o.has("longMs")) (int(o.opt("longMs")) ?: return "longMs must be a number").toLong() else 600L
        if (longMs !in 100L..10_000L) return "longMs must be 100..10000"
        // The Menu/Home key keeps the system's own menu on a double press unless the map says otherwise.
        val double = if (o.has("double")) actions[2] else if (code == HOME) "system" else null
        return KeyRule(code, actions[0], actions[1], longMs, double)
    }

    private fun int(v: Any?): Int? = when (v) {
        is Int -> v
        is Long -> v.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
        is Number -> v.toDouble().takeIf { it == Math.floor(it) && !it.isInfinite() }?.toInt()
        is String -> v.trim().toIntOrNull()
        else -> null
    }

    private fun validAction(a: String): Boolean = when {
        a == "none" || a == "navi" || a == "live" || a == "system" || a == "settings" -> true
        a.startsWith("navi:") -> a.length > 5
        a.startsWith("app:") -> a.length > 4 && !a.substring(4).startsWith("/")
        else -> false
    }
}
