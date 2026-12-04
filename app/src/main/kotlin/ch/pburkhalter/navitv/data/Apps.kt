package ch.pburkhalter.navitv.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.LruCache
import ch.pburkhalter.navitv.core.Bg

/**
 * A launchable app with its label. Its pictures (TV banner, icon) are not held here: a tile asks [Apps.art] for them
 * at its size once it is drawn, so the app lists cost no picture memory.
 */
class AppEntry(
    val ref: AppRef,
    val label: String,
    /** A TV app (LEANBACK_LAUNCHER): the Apps page shows these; false = a phone launcher entry only. */
    val leanback: Boolean = true,
    /** Android's [android.content.pm.ApplicationInfo.category] (video, audio, game …), -1 when the app names none. */
    val category: Int = -1,
)

/** An app's picture at a tile's size: its TV banner (16:9 art, [banner] true), else its icon (drawn with the label). */
class AppArt(val bitmap: Bitmap, val banner: Boolean)

/**
 * Installed apps (LEANBACK_LAUNCHER first, then LAUNCHER): labels and components, loaded on a worker thread and
 * cached. Banners and icons are decoded only for the tiles that are drawn, at their size, into GPU memory (HARDWARE
 * bitmaps), and kept in a small LRU ([ART_BYTES]); tiles let theirs go when their page hides. Package events (an
 * update sends removed, added and replaced) are merged into one refresh.
 */
object Apps {
    private const val TAG = "NaviApps"
    @Volatile private var all: List<AppEntry>? = null
    /**
     * Counts every [invalidate]: a query that began before one (a package arrived meanwhile) keeps its list for its
     * callers but does not store it, so the next use asks again and finds the new app.
     */
    @Volatile private var generation = 0
    private val listeners = ArrayList<(List<AppEntry>) -> Unit>()
    private var loading = false

    /** Calls [cb] on the main thread with all apps (immediately when cached). */
    fun all(ctx: Context, cb: (List<AppEntry>) -> Unit) {
        all?.let { cb(it); return }
        listeners += cb
        if (loading) return
        loading = true
        val app = ctx.applicationContext
        val gen = generation
        Bg.io.execute {
            val list = try { query(app) } catch (e: Exception) { Log.w(TAG, "query failed", e); emptyList() }
            Bg.main.post {
                if (gen == generation) all = list
                loading = false
                val ls = ArrayList(listeners)
                listeners.clear()
                ls.forEach { it(list) }
            }
        }
    }

    /** Blocking variant for worker threads (API). */
    fun allBlocking(ctx: Context): List<AppEntry> = all ?: generation.let { gen ->
        query(ctx.applicationContext).also { if (gen == generation) all = it }
    }

    /** Package installed/removed: reload on next use (also when a query is running now). */
    fun invalidate() { generation++; all = null }

    private val changedPackages = HashSet<String>()
    /** The packages that changed meanwhile: their pictures go, the lists are asked again, once. */
    private val applyChanges = Runnable {
        synchronized(art) { art.snapshot().keys.filter { k -> changedPackages.any { k.startsWith("$it|") } }.forEach { art.remove(it) } }
        changedPackages.clear()
        invalidate()
    }

    /** [pkg] was installed, removed or updated (null = unknown): handled once after the burst of events. Main thread. */
    fun changed(pkg: String? = null) {
        pkg?.let { changedPackages += it }
        Bg.main.removeCallbacks(applyChanges)
        Bg.main.postDelayed(applyChanges, CHANGE_MS)
    }

    private fun query(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val seen = HashSet<String>()
        val out = ArrayList<AppEntry>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(cat)
            for (ri in pm.queryIntentActivities(intent, 0)) {
                val ai = ri.activityInfo
                if (ai.packageName == ctx.packageName || !seen.add(ai.packageName)) continue
                out += AppEntry(AppRef(ai.packageName), ri.loadLabel(pm).toString(),
                    cat == Intent.CATEGORY_LEANBACK_LAUNCHER, ai.applicationInfo.category)
            }
        }
        out.sortBy { it.label.lowercase() }
        return out
    }

    /** The selected shortcuts for [page], in the order chosen in Settings. */
    fun configured(ctx: Context, page: String, cb: (List<AppEntry>) -> Unit) {
        val cfg = Config.get(ctx)
        val refs = cfg.apps(page)
        if (refs.isEmpty()) { cb(emptyList()); return }
        val app = ctx.applicationContext
        Bg.io.execute {
            val selected = refs.distinctBy { it.pkg }.mapNotNull { resolve(app, it) }
            Bg.main.post { if (refs == cfg.apps(page)) cb(selected) }
        }
    }

    /** Resolves a configured shortcut (works for apps outside the launcher categories, e.g. the Wingo home). A worker. */
    fun resolve(ctx: Context, ref: AppRef): AppEntry? {
        all?.firstOrNull { it.ref.pkg == ref.pkg && ref.activity == null }?.let { return AppEntry(ref, ref.label ?: it.label) }
        val pm = ctx.packageManager
        return try {
            // Asked also with a configured label: an app that is not installed has no tile.
            val info = if (ref.activity != null) pm.getActivityInfo(ComponentName(ref.pkg, ref.activity), 0) else pm.getApplicationInfo(ref.pkg, 0)
            AppEntry(ref, ref.label ?: info.loadLabel(pm).toString())
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    // ---- pictures -------------------------------------------------------------------------------------------------

    /** Decoded tile pictures by "<pkg>|<activity>|<w>x<h>|<icon>" (GPU memory; a few screens of tiles). */
    private val art = object : LruCache<String, AppArt>(ART_BYTES) {
        override fun sizeOf(key: String, value: AppArt) = value.bitmap.allocationByteCount
    }
    private val artWaiting = HashMap<String, MutableList<(AppArt?) -> Unit>>()

    /**
     * [e]'s picture for a tile: its banner at [w]×[h] px, else its icon at [icon]×[icon] px; decoded on a worker thread
     * as a GPU bitmap, [cb] on the main thread (at once when cached; null = neither). Main thread.
     */
    fun art(ctx: Context, e: AppEntry, w: Int, h: Int, icon: Int, cb: (AppArt?) -> Unit) {
        if (w <= 0 || h <= 0) return
        val key = "${e.ref.pkg}|${e.ref.activity}|${w}x$h|$icon"
        synchronized(art) { art.get(key) }?.let { return cb(it) }
        artWaiting[key]?.let { it += cb; return }
        artWaiting[key] = mutableListOf(cb)
        val app = ctx.applicationContext
        Bg.io.execute {
            val a = try { decode(app, e.ref, w, h, icon) } catch (x: Exception) { Log.d(TAG, "art ${e.ref.pkg}: ${x.message}"); null }
            Bg.main.post {
                if (a != null) synchronized(art) { art.put(key, a) }
                artWaiting.remove(key)?.forEach { it(a) }
            }
        }
    }

    /**
     * App [pkg]'s icon at [size] px (a stage's chip), decoded on a worker as a GPU bitmap; [cb] on the main thread (at
     * once when cached; null = none, an app that is not installed). Main thread.
     */
    fun icon(ctx: Context, pkg: String, size: Int, cb: (Bitmap?) -> Unit) {
        if (size <= 0) return
        val key = "$pkg|icon|$size"
        synchronized(art) { art.get(key) }?.let { return cb(it.bitmap) }
        artWaiting[key]?.let { it += { a -> cb(a?.bitmap) }; return }
        artWaiting[key] = mutableListOf({ a -> cb(a?.bitmap) })
        val app = ctx.applicationContext
        Bg.io.execute {
            val a = try {
                val pm = app.packageManager
                val launch = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
                val d = launch?.component?.let { c -> pm.getActivityIcon(c) } ?: pm.getApplicationIcon(pkg)
                AppArt(render(d, size, size), false)
            } catch (x: Exception) { null }
            Bg.main.post {
                if (a != null) synchronized(art) { art.put(key, a) }
                artWaiting.remove(key)?.forEach { it(a) }
            }
        }
    }

    /** Memory is short: the decoded pictures go (tiles ask again when drawn). */
    fun trimArt() = synchronized(art) { art.evictAll() }

    /** Bytes of decoded app art the cache holds (for the trim log). */
    val artBytes: Int get() = synchronized(art) { art.size() }

    private fun decode(ctx: Context, ref: AppRef, w: Int, h: Int, icon: Int): AppArt? {
        val pm = ctx.packageManager
        val (banner, ic) = if (ref.activity != null) {
            val ai = pm.getActivityInfo(ComponentName(ref.pkg, ref.activity), 0)
            (ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm)) to ai
        } else {
            val launch = pm.getLeanbackLaunchIntentForPackage(ref.pkg) ?: pm.getLaunchIntentForPackage(ref.pkg)
            val ai = launch?.component?.let { c -> try { pm.getActivityInfo(c, 0) } catch (e: Exception) { null } }
            val appInfo = pm.getApplicationInfo(ref.pkg, 0)
            (ai?.loadBanner(pm) ?: appInfo.loadBanner(pm)) to (ai ?: appInfo)
        }
        if (banner != null) return AppArt(render(banner, w, h), true)
        return AppArt(render(ic.loadIcon(pm) ?: return null, icon, icon), false)
    }

    /**
     * Blocking (a worker): app [pkg]'s TV banner (else its icon) as PNG bytes at its own size (at most [PICTURE_MAX_W] px wide), for
     * [Images]' `app:<pkg>` pictures (the Apps page's stage, Start's slide, a colour field); null = neither.
     */
    fun pictureBytes(ctx: Context, pkg: String): ByteArray? {
        val pm = ctx.packageManager
        val launch = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        val ai = launch?.component?.let { c -> try { pm.getActivityInfo(c, 0) } catch (e: Exception) { null } }
        val appInfo = try { pm.getApplicationInfo(pkg, 0) } catch (e: PackageManager.NameNotFoundException) { return null }
        // The banner (else the icon) in the sharpest density the app ships: the box's own density gives a 320 × 180
        // banner, too small for the Apps page's stage (owner 2026-12-04: „sehr pixelig“). Vector art draws sharp at any size.
        val banner = sharpest(pm, appInfo, ai?.banner ?: 0) ?: sharpest(pm, appInfo, appInfo.banner)
            ?: ai?.loadBanner(pm) ?: appInfo.loadBanner(pm)
        val d = banner ?: sharpest(pm, appInfo, ai?.icon?.takeIf { it != 0 } ?: appInfo.icon)
            ?: (ai ?: appInfo).loadIcon(pm) ?: return null
        val iw = d.intrinsicWidth.takeIf { it > 0 } ?: 320
        val ih = d.intrinsicHeight.takeIf { it > 0 } ?: 180
        val s = minOf(1f, PICTURE_MAX_W / iw)
        val bmp = Bitmap.createBitmap(maxOf(1, (iw * s).toInt()), maxOf(1, (ih * s).toInt()), Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, bmp.width, bmp.height)
        d.draw(Canvas(bmp))
        val out = java.io.ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    /** App resource [resId] at the highest density (xxxhdpi: what the app ships nearest to it), or null. */
    private fun sharpest(pm: PackageManager, appInfo: android.content.pm.ApplicationInfo, resId: Int): Drawable? {
        if (resId == 0) return null
        return try {
            pm.getResourcesForApplication(appInfo).getDrawableForDensity(resId, android.util.DisplayMetrics.DENSITY_XXXHIGH, null)
        } catch (e: Exception) { Log.d(TAG, "picture ${appInfo.packageName}: ${e.message}"); null }
    }

    /** [d] drawn once at [w]×[h] into a GPU bitmap (the software one only lives for the copy). */
    private fun render(d: Drawable, w: Int, h: Int): Bitmap {
        val sw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(sw))
        return sw.copy(Bitmap.Config.HARDWARE, false)?.also { sw.recycle() } ?: sw
    }

    fun launchIntent(ctx: Context, ref: AppRef): Intent? {
        val pm = ctx.packageManager
        val i = if (ref.activity != null) {
            Intent(Intent.ACTION_MAIN).setComponent(ComponentName(ref.pkg, ref.activity))
        } else {
            pm.getLeanbackLaunchIntentForPackage(ref.pkg) ?: pm.getLaunchIntentForPackage(ref.pkg) ?: return null
        }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    }

    fun launch(ctx: Context, ref: AppRef): Boolean {
        val i = launchIntent(ctx, ref) ?: return false
        return try {
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            Log.w(TAG, "launch ${ref.pkg} failed", e)
            false
        }
    }

    /** Package events of one install or update come together: handled once after this pause. */
    private const val CHANGE_MS = 1_500L
    /** About two screens of tiles at the box's size. */
    private const val ART_BYTES = 6 * 1024 * 1024
    /** The widest picture [pictureBytes] hands out (the stage draws banners up to 960 px on screen). */
    private const val PICTURE_MAX_W = 1280f
}
