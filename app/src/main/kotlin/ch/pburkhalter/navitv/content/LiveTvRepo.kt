package ch.pburkhalter.navitv.content

import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.core.LiveTv
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.plugins.PluginRegistry

/**
 * Live TV for the pages (docs/design.md → Layers): Ansehen's Live-TV reads the operator's lineup, its logos, what runs now and next and the programme guide here, never from the plugin. The
 * [LiveTv] capability is resolved whenever a page asks ([PluginRegistry.liveTvReady]; with `ui.demo` the [DemoLiveTv]
 * while no real one is ready), so a plugin that becomes ready later is used at once. UI-free; requests run on worker
 * threads and answer on the main thread, cached for [EVERY_MS] for every page together ([AsyncCache]): what runs is
 * asked at most that often. The views' rhythm and the idle rule live in [ch.pburkhalter.navitv.ui.GuideController].
 */
object LiveTvRepo {
    private const val TAG = "NaviLiveTv"
    /** What runs is asked at most this often (the public guide backend; the views tick every minute from it). */
    const val EVERY_MS = 5 * 60_000L

    private val cache = AsyncCache(TAG, EVERY_MS, 8)
    private var source: LiveTv? = null

    /** The live TV plugin when it can be used now (its app is installed), or null. Cheap. */
    fun plugin(): LiveTv? = PluginRegistry.liveTvReady()

    /** The live TV that stands for app [pkg] (the operator's TV app: its tile resumes live TV), or null. Cheap. */
    fun forApp(pkg: String): LiveTv? = plugin()?.takeIf { it.appPackage == pkg }

    /** The channels to show, in lineup order (config: cheap). */
    fun channels(): List<TvChannel> = plugin()?.channels().orEmpty()

    /** The logo of [c] (an http(s) or content:// URL), or null. Cheap. */
    fun logo(c: TvChannel): String? = plugin()?.logo(c)

    /** The broadcasts overlapping [from] … [to] (epoch ms) on [channels]; [cb] on the main thread (null = failed). */
    fun guide(channels: List<TvChannel>, from: Long, to: Long, cb: (Map<String, List<TvProgram>>?) -> Unit) {
        val lt = current() ?: return cb(null)
        val ids = channels.map { it.id }
        cache.get("guide:$from:$to:${ids.hashCode()}", cb) {
            val t0 = SystemClock.elapsedRealtime()
            lt.guide(ids, from, to).also { Log.i(TAG, "guide ${(to - from) / 60_000} min in ${SystemClock.elapsedRealtime() - t0} ms") }
        }
    }

    /**
     * Blocking (the API, a worker thread): the channels to show and their broadcasts overlapping [from] … [to] (the
     * plugin keeps fetched hours itself, so this is not cached here); a guide that failed gives the channels without
     * broadcasts. Null when no live TV can be used now ([plugin]).
     */
    fun guideBlocking(from: Long, to: Long): Pair<List<TvChannel>, Map<String, List<TvProgram>>>? {
        val lt = plugin() ?: return null
        val chans = lt.channels()
        val guide = try { lt.guide(chans.map { it.id }, from, to) } catch (e: Exception) { Log.d(TAG, "guide: ${e.message}"); emptyMap() }
        return chans to guide
    }

    /** Memory is short: every answer goes. */
    fun trim() = cache.drop()

    /** The plugin in use; another one (demo switched, a plugin ready now) drops what was cached. Main thread. */
    private fun current(): LiveTv? {
        val lt = plugin()
        if (lt !== source) { source = lt; cache.drop() }
        return lt
    }
}
