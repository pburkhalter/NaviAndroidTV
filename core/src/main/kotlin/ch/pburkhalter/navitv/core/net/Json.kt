package ch.pburkhalter.navitv.core.net

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

// Reading the JSON of web APIs with Android's org.json. Its `optString` turns JSON null into the text "null" and a
// missing key into "", so nullable fields go through [str].

/** The string at [key]: null when the object is null, the key missing, its value JSON null or "". */
fun JSONObject?.str(key: String): String? = if (this == null || isNull(key)) null else optString(key).ifEmpty { null }

/** The entries as strings (a number or object as its JSON text), in order; JSON null and "" are left out (as [str]). */
fun JSONArray.strings(): List<String> {
    val out = ArrayList<String>(length())
    for (i in 0 until length()) if (!isNull(i)) optString(i).takeIf { it.isNotEmpty() }?.let(out::add)
    return out
}

/** The object entries, in order; other entries are left out. */
fun JSONArray.objects(): List<JSONObject> {
    val out = ArrayList<JSONObject>(length())
    for (i in 0 until length()) optJSONObject(i)?.let(out::add)
    return out
}

/** An ISO 8601 time as web APIs write it ("2026-11-20T14:33:12.1234567Z") in epoch ms; null when it is none. */
fun isoMillis(iso: String?): Long? = if (iso.isNullOrEmpty()) null else try { Instant.parse(iso).toEpochMilli() } catch (e: Exception) { null }

/** [action] for every object entry, in order, without a list in between. */
inline fun JSONArray.forEachObject(action: (JSONObject) -> Unit) {
    for (i in 0 until length()) optJSONObject(i)?.let(action)
}
