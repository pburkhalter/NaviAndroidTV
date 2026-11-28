package ch.pburkhalter.navitv.player

import android.util.Log
import ch.pburkhalter.navitv.core.net.Http

/**
 * The cues of an external text subtitle, sorted by start (ms). The player shows them itself: one callback per change
 * ([nextChange]) from the playback position, no polling. (The platform's SubRip path, `addTimedTextSource`, needs a
 * local file, joins lines without breaks and never clears a cue that ended.)
 */
internal class Cues(private val start: LongArray, private val end: LongArray, private val text: Array<String>) {
    val size get() = start.size

    /** The last cue starting at or before [pos], or -1. */
    private fun last(pos: Long): Int {
        var lo = 0
        var hi = start.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (start[mid] <= pos) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    /** What shows at [pos]: the active cue(s), "" for none. */
    fun textAt(pos: Long): String {
        val i = last(pos)
        if (i < 0) return ""
        var from = i
        while (from > 0 && i - from < OVERLAP && end[from - 1] > pos) from--
        val active = (from..i).filter { end[it] > pos }
        return when (active.size) {
            0 -> ""
            1 -> text[active[0]]
            else -> active.joinToString("\n") { text[it] }
        }
    }

    /** The next time after [pos] when the shown text changes; [Long.MAX_VALUE] after the last cue. */
    fun nextChange(pos: Long): Long {
        val i = last(pos)
        var next = if (i + 1 < start.size) start[i + 1] else Long.MAX_VALUE
        var j = i
        while (j >= 0 && i - j <= OVERLAP) {
            if (end[j] > pos && end[j] < next) next = end[j]
            j--
        }
        return next
    }

    private companion object { const val OVERLAP = 3 }
}

internal object Subtitles {
    private const val TAG = "NaviPlayer"
    private val TAGS = Regex("<[^>]*>|\\{\\\\[^}]*\\}")
    private val TIME = Regex("^((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d{1,3})\\s+-->\\s+((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d{1,3}).*$")

    /**
     * Blocking. The cues of [url] (SubRip or WebVTT), or null when it cannot be fetched or holds none. Fetched only
     * when picked, with a long timeout: a server extracting a text track from an MKV needed more than 20 s.
     */
    fun fetch(url: String, headers: Map<String, String>): Cues? {
        val r = try { Http.get(url, headers + ("Accept" to "*/*"), timeoutMs = 120_000) } catch (e: Exception) {
            Log.w(TAG, "subtitle fetch failed: ${e.javaClass.simpleName}"); return null
        }
        if (!r.ok) { Log.w(TAG, "subtitle fetch: HTTP ${r.code}"); return null }
        return parse(r.text()).takeIf { it.size > 0 }
    }

    /** SubRip and WebVTT alike: blocks with a "start --> end" line, the text below it; headers and notes skipped. */
    fun parse(src: String): Cues {
        val starts = ArrayList<Long>()
        val ends = ArrayList<Long>()
        val texts = ArrayList<String>()
        val blocks = src.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n[ \t]*\n"))
        for (block in blocks) {
            val lines = block.split('\n')
            val at = lines.indexOfFirst { TIME.matches(it.trim()) }
            if (at < 0) continue
            val m = TIME.matchEntire(lines[at].trim()) ?: continue
            val text = plain(lines.drop(at + 1).joinToString("\n"))
            if (text.isEmpty()) continue
            starts += ms(m.groupValues[1])
            ends += ms(m.groupValues[2])
            texts += text
        }
        val order = starts.indices.sortedBy { starts[it] }
        return Cues(LongArray(order.size) { starts[order[it]] }, LongArray(order.size) { ends[order[it]] },
            Array(order.size) { texts[order[it]] })
    }

    private fun ms(t: String): Long {
        val parts = t.replace(',', '.').split(':')
        val h = if (parts.size == 3) parts[0].toLong() else 0L
        val m = parts[parts.size - 2].toLong()
        val sec = parts.last().substringBefore('.').toLong()
        val frac = parts.last().substringAfter('.', "0").padEnd(3, '0').take(3).toLong()
        return ((h * 60 + m) * 60 + sec) * 1000 + frac
    }

    /** A cue as plain text: markup (`<i>`, `{\an8}`) removed, lines trimmed. */
    fun plain(cue: String): String = cue.replace(TAGS, "").lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}
