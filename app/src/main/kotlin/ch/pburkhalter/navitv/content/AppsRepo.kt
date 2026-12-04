package ch.pburkhalter.navitv.content

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.data.AppRef
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.JsonFiles
import ch.pburkhalter.navitv.util.TimeText
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** An app of the Apps page; [live]: the operator's TV app (its stage shows what runs on the channel watched last). */
class AppItem(val entry: AppEntry, val live: Boolean) {
    val pkg: String get() = entry.ref.pkg
    val label: String get() = entry.label
}

/**
 * The Apps page's data (owner 2026-12-04, docs/design.md → Apps): every TV app of the box (LEANBACK_LAUNCHER, [Apps])
 * but Navi, plus the operator's TV app of the live TV plugin, minus the hidden ones (`apps.hidden`), in the owner's
 * order (`apps.order`, new apps appended; [AppsModel]); and the launches Navi made (`files/app_launches.json`, read and
 * written on [Bg.cpu]) for „Zuletzt geöffnet“ and the apps used last. Pages, Start's sources and the API read it here.
 */
object AppsRepo {
    private const val TAG = "NaviAppsRepo"
    private const val FILE = "app_launches.json"

    /** The apps the page shows, in order, and those hidden. */
    class Lists(val shown: List<AppItem>, val hidden: List<AppItem>)

    /** The launches by package (what [Bg.cpu] read or wrote last); empty until read. */
    @Volatile private var snapshot: Map<String, List<Long>> = emptyMap()
    /** The launches as stored ([Bg.cpu] only); null until read. */
    private var store: MutableMap<String, List<Long>>? = null
    @Volatile private var reading = false
    private val listeners = ArrayList<() -> Unit>()

    /** The page's apps and the hidden ones; [cb] on the main thread (the list is asked on a worker, [Apps.all]). */
    fun load(ctx: Context, cb: (Lists) -> Unit) {
        warm(ctx)
        Apps.all(ctx) { all -> cb(lists(ctx, all)) }
    }

    /** Blocking (the API, a worker thread): [load]'s answer. */
    fun loadBlocking(ctx: Context): Lists = lists(ctx, Apps.allBlocking(ctx))

    private fun lists(ctx: Context, all: List<AppEntry>): Lists {
        val cfg = Config.get(ctx)
        val items = LinkedHashMap<String, AppItem>()
        // The operator's TV app first (b1); it may be no leanback app (the vendor's home), its tile resumes live TV.
        LiveTvRepo.plugin()?.appPackage?.let { live ->
            val cat = all.firstOrNull { it.ref.pkg == live }?.category ?: ApplicationInfo.CATEGORY_VIDEO
            items[live] = AppItem(AppEntry(AppRef(live), t("watch.live_tv"), true, cat), live = true)
        }
        for (e in all) if (e.leanback && e.ref.pkg !in items) items[e.ref.pkg] = AppItem(e, false)
        val hidden = cfg.appsHidden.toHashSet()
        val order = AppsModel.arrange(items.keys.toList(), cfg.appsOrder, hidden)
        return Lists(order.map { items.getValue(it) }, items.values.filter { it.pkg in hidden })
    }

    /** The page shows [shown] in this order now (Anordnen dropped an app): stored as the owner's order. */
    fun setOrder(ctx: Context, shown: List<String>) {
        val cfg = Config.get(ctx)
        cfg.appsOrder = AppsModel.storeOrder(shown, cfg.appsOrder)
        changed()
    }

    /** „Ausblenden“ ([hide] true) or back on the page (Einstellungen → Apps). */
    fun setHidden(ctx: Context, pkg: String, hide: Boolean) {
        val cfg = Config.get(ctx)
        cfg.appsHidden = if (hide) cfg.appsHidden + pkg else cfg.appsHidden - pkg
        changed()
    }

    fun isHidden(ctx: Context, pkg: String): Boolean = pkg in Config.get(ctx).appsHidden

    // ---- launches -------------------------------------------------------------------------------------------------

    /** Reads the launches once (on [Bg.cpu]); the listeners hear when they are there. */
    fun warm(ctx: Context) {
        if (store != null || reading) return
        reading = true
        val app = ctx.applicationContext
        Bg.cpu.execute {
            // The files directory too: its first use checks the disk (never on the main thread).
            val m = read(File(app.filesDir, FILE))
            Bg.main.post { snapshot = m; reading = false; changed() }
        }
    }

    /** Navi started app [pkg] (a tile, Start, the API, a channel in the operator's app): kept per box. Any thread. */
    fun launched(ctx: Context, pkg: String) {
        val now = System.currentTimeMillis()
        val app = ctx.applicationContext
        Bg.cpu.execute {
            val f = File(app.filesDir, FILE)
            val m = read(f)
            m[pkg] = AppsModel.record(m[pkg].orEmpty(), now)
            val json = JSONObject()
            for ((k, v) in m) json.put(k, JSONArray(v))
            try { JsonFiles.write(f, json.toString()) } catch (e: Exception) { Log.w(TAG, "launches: ${e.message}") }
            val copy = HashMap(m)
            Bg.main.post { snapshot = copy; changed() }
        }
    }

    /** [Bg.cpu]: the stored launches (read from [f] the first time). */
    private fun read(f: File): MutableMap<String, List<Long>> = store ?: HashMap<String, List<Long>>().also { m ->
        val o = JsonFiles.read(f)
        o?.keys()?.forEach { k -> o.optJSONArray(k)?.let { a -> m[k] = (0 until a.length()).map { a.optLong(it) }.filter { it > 0 } } }
        store = m
    }

    /** When Navi last started [pkg] (epoch ms), or 0. */
    fun lastLaunch(pkg: String): Long = snapshot[pkg]?.maxOrNull() ?: 0L

    /** The page's apps of [shown] started last, newest first (at most [n]). */
    fun recent(shown: List<AppItem>, n: Int): List<AppItem> {
        val by = shown.associateBy { it.pkg }
        return AppsModel.recent(snapshot, shown.map { it.pkg }, n).mapNotNull { by[it] }
    }

    /** „Zuletzt geöffnet gestern, 21:40“ and „Diese Woche 4×“ (from two launches), or „Über Navi noch nicht geöffnet“. */
    fun openedParts(pkg: String, now: Long = System.currentTimeMillis()): List<String> {
        val times = snapshot[pkg].orEmpty()
        val last = times.maxOrNull() ?: return listOf(t("apps.never"))
        val d = (now - last) / 86_400_000L
        val first = if (d <= 1) t("apps.opened_at", TimeText.ago(last, now), TimeText.clock(last)) else t("apps.opened", TimeText.ago(last, now))
        val week = AppsModel.week(times, now)
        return if (week >= 2) listOf(first, t("apps.week", week)) else listOf(first)
    }

    /** The kind of app in the UI language („Filme und Serien“, „Fernsehen“ for the live TV app). */
    fun kind(item: AppItem): String = if (item.live) t("apps.kind.live") else when (item.entry.category) {
        ApplicationInfo.CATEGORY_GAME -> t("apps.kind.game")
        ApplicationInfo.CATEGORY_AUDIO -> t("apps.kind.audio")
        ApplicationInfo.CATEGORY_VIDEO -> t("apps.kind.video")
        ApplicationInfo.CATEGORY_IMAGE -> t("apps.kind.image")
        ApplicationInfo.CATEGORY_NEWS -> t("apps.kind.news")
        else -> t("apps.kind.app")
    }

    // ---- changes --------------------------------------------------------------------------------------------------

    /** [cb] on the main thread whenever the order, the hidden apps or the launches change; close to stop. */
    fun listen(cb: () -> Unit): AutoCloseable {
        listeners += cb
        return AutoCloseable { listeners.remove(cb) }
    }

    private fun changed() = ArrayList(listeners).forEach { it() }
}
