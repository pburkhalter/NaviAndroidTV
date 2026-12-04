package ch.pburkhalter.navitv.plugin.spotify

import ch.pburkhalter.navitv.core.MusicItem
import org.json.JSONArray
import org.json.JSONObject

/** One page of an offset-paged list: the parsed items, how many entries the page had and the list's total. */
internal class Page(val items: List<MusicItem>, val raw: Int, val total: Int)

/** [limit] items from [start] in pages of at most [max] (each call of [fetch] gets offset and count). */
internal fun paged(start: Int, limit: Int, max: Int, fetch: (Int, Int) -> Page): List<MusicItem> {
    val out = ArrayList<MusicItem>()
    var offset = start.coerceAtLeast(0)
    val want = limit.coerceAtLeast(1)
    while (out.size < want) {
        val n = minOf(max, want - out.size)
        val p = fetch(offset, n)
        out += p.items
        offset += p.raw
        if (p.raw < n || offset >= p.total) break
    }
    return if (out.size > want) out.subList(0, want).toList() else out
}

internal fun items(o: JSONObject?) = o?.optJSONArray("items") ?: JSONArray()
