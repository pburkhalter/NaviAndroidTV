package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.net.strings
import org.json.JSONObject

/**
 * The compact events of Home Assistant's `subscribe_entities` (homeassistant/components/websocket_api/messages.py):
 * `{"a": {id: {"s", "a", "c", "lc"|"lu"}}}` adds whole states (the first event lists every subscribed entity),
 * `{"c": {id: {"+": {"s", "a": {changed attributes}, …}, "-": {"a": [removed attribute names]}}}}` changes one and
 * `{"r": [id, …]}` removes entities.
 */
internal object HaDiff {
    class Changes(val changed: Set<String>, val removed: Set<String>)

    /** Applies [event] to [into]; returns which entities it touched. A change of an unknown entity is ignored. */
    fun apply(event: JSONObject, into: MutableMap<String, RawState>): Changes {
        val changed = HashSet<String>()
        val removed = HashSet<String>()
        event.optJSONObject("a")?.let { adds ->
            for (id in adds.keys()) {
                val o = adds.optJSONObject(id) ?: continue
                into[id] = RawState(o.str("s") ?: "", o.optJSONObject("a") ?: JSONObject())
                changed += id
            }
        }
        event.optJSONObject("c")?.let { diffs ->
            for (id in diffs.keys()) {
                val raw = into[id] ?: continue
                val d = diffs.optJSONObject(id) ?: continue
                d.optJSONObject("+")?.let { plus ->
                    // A new state may be "" (an emptied input_text): only a missing or null one is no change.
                    if (!plus.isNull("s")) raw.state = plus.optString("s")
                    plus.optJSONObject("a")?.let { attrs -> for (k in attrs.keys()) raw.attrs.put(k, attrs.opt(k)) }
                }
                d.optJSONObject("-")?.optJSONArray("a")?.strings()?.forEach { raw.attrs.remove(it) }
                changed += id
            }
        }
        event.optJSONArray("r")?.strings()?.forEach { id -> if (into.remove(id) != null) removed += id }
        return Changes(changed, removed)
    }
}
