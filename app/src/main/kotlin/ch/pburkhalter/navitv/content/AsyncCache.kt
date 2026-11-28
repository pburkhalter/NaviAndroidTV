package ch.pburkhalter.navitv.content

import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.net.Errors
import java.util.concurrent.Executor

/**
 * The repositories' one cache of answers (docs/design.md → Layers). [get] runs a request on a worker thread ([Bg.io]
 * unless told otherwise) and answers on the main thread; callers of a key whose request is under way wait for that one
 * (one request per key), a fresh answer ([ttlMs]) comes at once. At most [max] answers are kept, the least used go
 * first. [drop] forgets answers and counts a generation: an answer to a request asked before it is handed to its
 * callers but not cached (a "Weiterschauen" from before playback must not stay for minutes). Main thread only.
 *
 * Keys carry their kind as a prefix ("details:<id>"), so one key always holds one type of answer.
 */
class AsyncCache(
    private val tag: String,
    private val ttlMs: Long,
    private val max: Int,
    /** Where answers are handed on: the main thread (JVM tests run them inline). */
    private val main: Executor = Executor { Bg.main.post(it) },
    /** Uptime in ms (tests move it by hand). */
    private val clock: () -> Long = { SystemClock.uptimeMillis() },
) {
    private class Entry(val value: Any?, val at: Long)

    /** Access-ordered: the least used answer goes first when there are more than [max]. */
    private val cache = object : LinkedHashMap<String, Entry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?) = size > max
    }
    private val pending = HashMap<String, MutableList<(Any?) -> Unit>>()
    private var gen = 0

    /**
     * Why the last request failed, in the UI language ([Errors.text]); null after one that answered. Set just before the
     * request's callers are told, so a status view asks it in its callback (the Tizen app's `LastError`).
     */
    var lastError: String? = null
        private set

    /**
     * [cb] gets the answer for [key] (null = failed, or the request's own null): a fresh cached one at once, else
     * [block]'s on [executor]. [force] asks again even when a fresh answer is cached.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String, cb: (T?) -> Unit, force: Boolean = false, executor: Executor = Bg.io, block: () -> T?) {
        val now = clock()
        if (!force) cache[key]?.let { e -> if (now - e.at < ttlMs) return cb(e.value as T?) }
        val waiter: (Any?) -> Unit = { v -> cb(v as T?) }
        pending[key]?.let { it += waiter; return }
        pending[key] = mutableListOf(waiter)
        val g = gen
        executor.execute {
            var error: String? = null
            val v = try { block() } catch (e: Exception) { Log.w(tag, "$key: ${e.message}"); error = Errors.text(e); null }
            main.execute {
                // Asked before a drop (another source, back from playback): handed on, not cached.
                if (error == null && g == gen) cache[key] = Entry(v, clock())
                lastError = error
                pending.remove(key)?.forEach { it(v) }
            }
        }
    }

    /** Whether a fresh answer for [key] is cached. */
    fun fresh(key: String): Boolean = cache[key]?.let { clock() - it.at < ttlMs } == true

    /** The last answer for [key], also one that ran out (shown until a new one arrives), or null. */
    @Suppress("UNCHECKED_CAST")
    fun <T> last(key: String): T? = cache[key]?.value as T?

    /** Forgets every answer (another source, memory short). */
    fun drop() { cache.clear(); gen++ }

    /** Forgets the answers whose key [stale] matches (after a change those answers describe). */
    fun drop(stale: (String) -> Boolean) { cache.keys.removeAll(stale); gen++ }
}
