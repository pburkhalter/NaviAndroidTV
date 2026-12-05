package ch.pburkhalter.navitv.plugin.swisscomtv

import android.content.Context
import android.os.SystemClock
import android.util.JsonReader
import android.util.Log
import ch.pburkhalter.navitv.core.NowNext
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.net.forEachObject
import ch.pburkhalter.navitv.core.net.isoMillis
import ch.pburkhalter.navitv.core.net.str
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.TreeMap

/**
 * Swisscom's public TV guide: the JSON backend of the blue TV web guide (tv.blue.ch), no login, the same channel ids
 * as the box (checked 2026-11-21 for the whole preset; also used by iptv-org/epg, easyepg-lite, Init7.Epg).
 * Undocumented, so everything fails softly (empty results).
 *
 * - **Broadcasts:** `GET <base>/catalog/tv/channels/list/(ids=<id,…>;start=<yyyyMMddHHmm UTC>;end=…;level=minimal)`,
 *   one request per [BATCH] channels (the broadcast running at `start` is included), ≈ 14 KB gzip for 20 channels
 *   and 3 h. Each broadcast names its pictures (`Content.Nodes.Items`, `Kind` Image): the "Stage" one (else
 *   "Landscape") is a still at `<base>/content/images/<ContentPath>_W1920.jpg` (1920 × 1080, only that width; [still]).
 *   Navi keeps whole hours per channel ("slots"); a window asks only for the missing or stale hours (current
 *   and future hours older than 5 min; the server caches 5 min too, `max-age=300`), fetched outside the lock and
 *   once per hour slot (a second caller waits for the first), and keeps [KEEP_MS] around the last window (and around
 *   every window still being answered) plus the hours around now.
 * - **Lineup:** `GET <base>/portfolio/tv/channels` with `Accept-Language: de` (German-Swiss numbering; `fr` gives
 *   the Romandie one), ≈ 290 KB gzip. Only to find a channel's id by name (phone page, tools), at most once a day,
 *   kept as a small file (id, number, name of the visible, active channels).
 *
 * Personal use on the own box (Swisscom's legal notice): nothing from it is stored in the repo or passed on.
 */
internal class Epg(private val ctx: Context, private val settings: () -> JSONObject) {
    /** One channel's broadcasts by start, and the hours fetched (hour start → elapsedRealtime of the fetch). */
    private class Chan {
        val programs = TreeMap<Long, TvProgram>()
        val slots = HashMap<Long, Long>()
    }

    /** Guards [chans] and [loading]; never held during a request. */
    private val lock = Object()
    private val chans = HashMap<String, Chan>()
    /** Channel hours being fetched ("<id>@<hour start>" → the fetching window): others wait instead of asking too. */
    private val loading = HashMap<String, Any>()
    /**
     * The windows (from, to) of the calls inside [window] right now: a call stores its hours and collects them later
     * under a second hold of [lock], so another call's [trim] in between must keep them.
     */
    private val active = ArrayList<LongArray>()
    /** Held while the lineup is read or downloaded (one download at a time; the guide does not wait for it). */
    private val lineupLock = Any()
    @Volatile private var lineup: List<TvChannel>? = null
    @Volatile private var lineupAt = 0L

    private val base get() = settings().optString("epgBase", BASE).trimEnd('/')

    /**
     * Blocking. The broadcasts overlapping [from] … [to] per channel, sorted; fetches the missing or stale hours in
     * batches (channels that miss the same hours share a request). The requests run outside [lock]; hours another
     * caller is fetching right now are waited for (≤ [WAIT_MS]), not asked again.
     */
    fun window(ids: List<String>, from: Long, to: Long): Map<String, List<TvProgram>> {
        val now = System.currentTimeMillis()
        val h0 = from - Math.floorMod(from, HOUR_MS)
        val h1 = to - Math.floorMod(to, HOUR_MS) + if (Math.floorMod(to, HOUR_MS) == 0L) 0 else HOUR_MS
        val me = Any()
        val mine = ArrayList<String>()   // hours this call fetches
        val others = ArrayList<String>() // hours it needs that another call fetches
        val need = LinkedHashMap<Long, MutableList<String>>() // (first missing hour shl 8 | hours) → ids
        val win = longArrayOf(from, to)
        synchronized(lock) {
            active += win
            val elapsed = SystemClock.elapsedRealtime()
            for (id in ids.distinct()) {
                val c = chans.getOrPut(id) { Chan() }
                var a = -1L
                var b = -1L
                var h = h0
                while (h < h1) {
                    val at = c.slots[h]
                    if (at == null || (h + HOUR_MS > now && elapsed - at > MAX_AGE_MS)) {
                        val key = "$id@$h"
                        if (loading[key].let { it != null && it !== me }) others += key
                        else { if (a < 0) a = h; b = h + HOUR_MS }
                    }
                    h += HOUR_MS
                }
                if (a < 0) continue
                need.getOrPut((a / HOUR_MS shl 8) or ((b - a) / HOUR_MS)) { ArrayList() } += id
                var k = a
                while (k < b) { val key = "$id@$k"; if (loading.putIfAbsent(key, me) == null) mine += key; k += HOUR_MS }
            }
        }
        try {
            try {
                for ((k, list) in need) {
                    val a = (k shr 8) * HOUR_MS
                    val b = a + (k and 0xFF) * HOUR_MS
                    for (chunk in list.chunked(BATCH)) {
                        val got = try { download(chunk, a, b) } catch (e: Exception) {
                            Log.w(TAG, "guide: ${e.message}")
                            return synchronized(lock) { collect(ids, from, to) }
                        }
                        val at = SystemClock.elapsedRealtime()
                        synchronized(lock) { store(chunk, a, b, got, at) }
                    }
                }
            } finally {
                synchronized(lock) {
                    for (key in mine) loading.remove(key, me)
                    lock.notifyAll()
                }
            }
            synchronized(lock) {
                val until = System.currentTimeMillis() + WAIT_MS
                while (others.any { it in loading }) {
                    val rem = until - System.currentTimeMillis()
                    if (rem <= 0) break
                    lock.wait(rem)
                }
                trim(now)
                return collect(ids, from, to)
            }
        } finally {
            synchronized(lock) { active.remove(win) }
        }
    }

    /** Under [lock]. */
    private fun collect(ids: List<String>, from: Long, to: Long): Map<String, List<TvProgram>> {
        val out = HashMap<String, List<TvProgram>>()
        for (id in ids) {
            val c = chans[id] ?: continue
            val list = c.programs.values.filter { it.end > from && it.start < to }
            if (list.isNotEmpty()) out[id] = list
        }
        return out
    }

    /** Blocking. Now and next per channel (the window now … now + 3 h). */
    fun nowNext(ids: List<String>): Map<String, NowNext> {
        val now = System.currentTimeMillis()
        val out = HashMap<String, NowNext>()
        for ((id, list) in window(ids, now, now + NOW_MS)) {
            val cur = list.firstOrNull { it.start <= now && now < it.end }
            val next = list.firstOrNull { it.start >= (cur?.end ?: now) }
            if (cur != null || next != null) out[id] = NowNext(cur, next)
        }
        return out
    }

    /**
     * Under [lock]. Keeps [KEEP_MS] around each window being answered ([active]: the caller's own and any other call's
     * that has yet to collect what it stored) and, always, the hours around [now] that now/next and the guide's start
     * need (a request for tomorrow evening must not evict them); the rest is fetched again.
     */
    private fun trim(now: Long) {
        val nowLo = now - HOUR_MS
        val nowHi = now + NOW_MS + HOUR_MS
        fun kept(start: Long, end: Long) = (end > nowLo && start < nowHi) || active.any { w ->
            val center = (w[0] + w[1]) / 2
            end > center - KEEP_MS / 2 && start < center + KEEP_MS / 2
        }
        for (c in chans.values) {
            c.programs.values.removeAll { !kept(it.start, it.end) }
            c.slots.keys.removeAll { !kept(it, it + HOUR_MS) }
        }
    }

    /** One request for [ids] and the hours [from] … [to]; no shared state (runs outside [lock]). */
    private fun download(ids: List<String>, from: Long, to: Long): Map<String, List<TvProgram>> {
        val fmt = SimpleDateFormat("yyyyMMddHHmm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val url = "$base/catalog/tv/channels/list/(ids=${ids.joinToString(",")};start=${fmt.format(Date(from))};end=${fmt.format(Date(to))};level=minimal)"
        val t0 = SystemClock.elapsedRealtime()
        val r = Http.get(url, HEADERS, timeoutMs = 8000)
        if (!r.ok) throw java.io.IOException("HTTP ${r.code}")
        val channels = r.json().optJSONObject("Nodes")?.optJSONArray("Items") ?: JSONArray()
        val got = HashMap<String, ArrayList<TvProgram>>()
        // Channels come back sorted by id as a string, not in request order: map them by id.
        channels.forEachObject { c ->
            val items = c.optJSONObject("Content")?.optJSONObject("Nodes")?.optJSONArray("Items") ?: return@forEachObject
            val list = got.getOrPut(c.optString("Identifier")) { ArrayList() }
            items.forEachObject { b ->
                val d = b.optJSONObject("Content")?.optJSONObject("Description")
                val title = d.str("Title")
                val av = b.optJSONArray("Availabilities")?.optJSONObject(0)
                val s = isoMillis(av.str("AvailabilityStart"))
                val e = isoMillis(av.str("AvailabilityEnd"))
                if (title != null && s != null && e != null && e > s) list += TvProgram(title, s, e, d.str("Subtitle"), still(base, b))
            }
        }
        Log.i(TAG, "guide: ${ids.size} channels, ${(to - from) / HOUR_MS} h, ${r.body.size} bytes, ${got.size} with data in ${SystemClock.elapsedRealtime() - t0} ms")
        return got
    }

    /** Under [lock]: the fetched hours replace what was known there (schedules change). */
    private fun store(ids: List<String>, from: Long, to: Long, got: Map<String, List<TvProgram>>, at: Long) {
        for (id in ids) {
            val c = chans.getOrPut(id) { Chan() }
            // The broadcast running at [from] stays keyed by its own start.
            c.programs.subMap(from, to).clear()
            got[id]?.forEach { c.programs[it.start] = it }
            var h = from
            while (h < to) { c.slots[h] = at; h += HOUR_MS }
        }
    }

    /** Blocking. The public German-Swiss lineup (visible, active channels), from a file at most a day old. */
    fun lineup(): List<TvChannel> = synchronized(lineupLock) { lineupLocked() }

    private fun lineupLocked(): List<TvChannel> {
        lineup?.let { if (System.currentTimeMillis() - lineupAt < DAY_MS) return it }
        val f = File(ctx.filesDir, "swisscomtv_lineup.json")
        try {
            if (f.isFile) {
                val o = JSONObject(f.readText())
                val at = o.optLong("at")
                if (System.currentTimeMillis() - at < DAY_MS) return read(o.optJSONArray("channels")).also { lineup = it; lineupAt = at }
            }
        } catch (e: Exception) { Log.d(TAG, "lineup file: ${e.message}") }
        val list = try { download() } catch (e: Exception) {
            Log.w(TAG, "lineup: ${e.message}")
            return lineup ?: try { read(JSONObject(f.readText()).optJSONArray("channels")) } catch (x: Exception) { emptyList() }
        }
        val now = System.currentTimeMillis()
        try {
            val arr = JSONArray().apply { for (c in list) put(JSONArray().put(c.id).put(c.number).put(c.name)) }
            f.writeText(JSONObject().put("at", now).put("channels", arr).toString())
        } catch (e: Exception) { Log.d(TAG, "lineup save: ${e.message}") }
        lineup = list
        lineupAt = now
        return list
    }

    private fun read(a: JSONArray?): List<TvChannel> = if (a == null) emptyList() else
        (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { TvChannel(it.optString(0), it.optInt(1), it.optString(2)) } }

    /** Streams the 2 MB list (no object tree on the low-RAM box) and keeps id, number and name. */
    private fun download(): List<TvChannel> {
        val r = Http.get("$base/portfolio/tv/channels", HEADERS + ("Accept-Language" to "de"), timeoutMs = 15_000)
        if (!r.ok) throw java.io.IOException("HTTP ${r.code}")
        val out = ArrayList<TvChannel>()
        JsonReader(InputStreamReader(ByteArrayInputStream(r.body), Charsets.UTF_8)).use { jr ->
            jr.beginArray()
            while (jr.hasNext()) {
                var cid = ""; var title = ""; var pos = -1; var visible = false; var active = false
                val positions = ArrayList<Int>()
                jr.beginObject()
                while (jr.hasNext()) when (jr.nextName()) {
                    "Identifier" -> cid = jr.nextString()
                    "Title" -> title = jr.nextString()
                    "Position" -> pos = jr.nextInt()
                    "Visibility" -> visible = jr.nextString() == "Visible"
                    "State" -> active = jr.nextString() == "Active"
                    "Positions" -> {
                        jr.beginArray()
                        while (jr.hasNext()) {
                            var p = -1; var ended = false
                            jr.beginObject()
                            while (jr.hasNext()) when (jr.nextName()) {
                                "Position" -> p = jr.nextInt()
                                "End" -> { ended = true; jr.skipValue() }
                                else -> jr.skipValue()
                            }
                            jr.endObject()
                            if (p > 0 && !ended) positions += p
                        }
                        jr.endArray()
                    }
                    else -> jr.skipValue()
                }
                jr.endObject()
                // "blue Zoom D" has positions 0 and 12: the box shows 12.
                val n = if (pos > 0) pos else positions.minOrNull() ?: 0
                if (visible && active && cid.isNotEmpty()) out += TvChannel(cid, n, title)
            }
            jr.endArray()
        }
        Log.i(TAG, "lineup: ${out.size} channels (${r.body.size} bytes)")
        return out.sortedBy { if (it.number > 0) it.number else Int.MAX_VALUE }
    }

    companion object {
        private const val TAG = "NaviSwisscomTv"

        /** The still of broadcast [b] (its "Stage" picture, else its "Landscape" one) under [base], or null. */
        internal fun still(base: String, b: JSONObject): String? {
            val items = b.optJSONObject("Content")?.optJSONObject("Nodes")?.optJSONArray("Items") ?: return null
            var path: String? = null
            for (role in listOf("Stage", "Landscape")) {
                for (i in 0 until items.length()) {
                    val n = items.optJSONObject(i) ?: continue
                    if (n.optString("Kind") == "Image" && n.optString("Role") == role) { path = n.optString("ContentPath").takeIf { it.isNotEmpty() }; if (path != null) break }
                }
                if (path != null) break
            }
            return path?.let { "$base/content/images/${it}_W1920.jpg" }
        }
        const val BASE = "https://services.sg101.prd.sctv.ch"
        /** Public channel logos (same artwork as on the box): `{id}`, `{type}` (image_7), `{size}` (W176). */
        const val LOGO = "$BASE/content/images/tv/channel/{id}_{type}_{size}.png"
        private const val BATCH = 20
        private const val HOUR_MS = 3600_000L
        private const val MAX_AGE_MS = 5 * 60_000L
        /** This much of the guide is kept around the window last asked for (plus the hours around now). */
        private const val KEEP_MS = 7 * HOUR_MS
        /** Now/next look this far ahead. */
        private const val NOW_MS = 3 * HOUR_MS
        /** How long a window waits for hours another caller is fetching. */
        private const val WAIT_MS = 10_000L
        private const val DAY_MS = 24 * 3600_000L
        /** A generic client, no device details. */
        private val HEADERS = mapOf("User-Agent" to "Mozilla/5.0")
    }
}
