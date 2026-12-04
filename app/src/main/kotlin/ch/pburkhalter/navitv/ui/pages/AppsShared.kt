package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.AppItem
import ch.pburkhalter.navitv.content.AppsModel
import ch.pburkhalter.navitv.content.AppsRepo
import ch.pburkhalter.navitv.content.LiveNow
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.kit.AppTile
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.INK_ON_LIGHT
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * The Apps page's behaviour in every design (owner 2026-12-04, variant B „Bühne“, drafts `docs/design/apps/` b1–b6;
 * docs/design.md → Apps): one row „Deine Apps“ ([AppsRepo]: the owner's order, hidden ones left out) and above it the
 * stage of the focused app, which a design draws ([showStage]); OK opens the app (the operator's TV app resumes live TV),
 * a long OK its options ([OptionsSheet]: Öffnen · Anordnen · Ausblenden | App-Info), „Anordnen“ lifts it out of the row:
 * ‹ › move it, OK drops it there (`apps.order`), Back puts it back. Up from the row reaches the stage's buttons.
 */
@SuppressLint("ViewConstructor")
abstract class AppsBase(host: StackHost) : StackPage(host) {
    protected var apps: List<AppItem> = emptyList()
        private set
    /** What runs on the channel watched last (the live TV app's stage), asked when that app has the focus. */
    protected var live: LiveNow? = null
        private set
    private var liveAsked = 0L
    private var watch: AutoCloseable? = null
    private var showing = false

    /** The row; made by the design ([makeRow]). */
    protected abstract val row: RecyclingRow<AppTile>

    /** The design's stage for [item] (null: no apps); [live] filled for the live TV app once known. */
    protected abstract fun showStage(item: AppItem?)

    /** The design's stage while [item] is arranged: at [place] of [total]. */
    protected abstract fun showArrange(item: AppItem, place: Int, total: Int)

    /** The stage's first button (Up from the row), or null. */
    protected abstract fun stageFirst(): View?

    /** How far the arranged tile rises (px) and its scale; its neighbours make [arrangeRoom] on each side. */
    protected open val arrangeRise: Float get() = px(32f)
    protected open val arrangeScale: Float get() = 1.06f
    protected open val arrangeRoom: Float get() = px(24f)

    override val content get() = row

    override fun defaultFocus(): View? = row.cellFor(row.focusIndex) ?: stageFirst()

    /** The row of app tiles ([AppTile], [lift] for the focused one), its cells wired to open, the options and arranging. */
    protected fun makeRow(cellW: Float, cellH: Float, gap: Float, lift: Float, inset: Int): RecyclingRow<AppTile> =
        RecyclingRow(context, cellW, cellH, gap, { AppTile(context, th, lift).also { c -> wire(c) } }) { c, i ->
            val a = apps.getOrNull(i)
            c.entry = a?.entry
            c.payload = a
        }.also { r ->
            r.inset = inset
            r.onFocusIndex = { i -> if (arranging < 0) showStage(apps.getOrNull(i)) }
        }

    private fun wire(c: AppTile) {
        c.onClick = { (c.payload as? AppItem)?.let { open(it, c) } }
        c.onLongPress = { (c.payload as? AppItem)?.let { options(it, c) } }
        keys(c) { code ->
            when {
                arranging >= 0 -> arrangeKey(code)
                code == KeyEvent.KEYCODE_DPAD_UP -> stageFirst()?.takeIf { it.isShown }?.requestFocus() == true
                else -> false
            }
        }
    }

    /** The focused app (the row's current one, also while the stage's buttons have the focus). */
    protected fun current(): AppItem? = apps.getOrNull(row.focusIndex)

    /** Down from a stage button: the row's current tile. */
    protected fun toRow(): Boolean = row.count > 0 && row.focusCurrent()

    fun load() {
        AppsRepo.load(act) { l ->
            if (arranging >= 0) return@load
            val was = current()?.pkg
            val at = row.focusIndex
            val had = row.hasFocus()
            apps = l.shown
            // The same app keeps the focus where it went; a hidden one hands it to the app now at its place.
            val keep = apps.indexOfFirst { it.pkg == was }.takeIf { it >= 0 } ?: minOf(at, apps.size - 1)
            row.setCount(apps.size)
            row.rebind()
            if (had && keep >= 0) row.focusCurrent(keep)
            showStage(current())
        }
    }

    /** The live TV app's stage: what runs on the channel watched last (asked again after a minute). */
    protected fun askLive(item: AppItem) {
        if (!item.live || android.os.SystemClock.uptimeMillis() - liveAsked < 60_000L && live != null) return
        liveAsked = android.os.SystemClock.uptimeMillis()
        LiveTvRepo.lastNow { l -> live = l; if (current()?.live == true && arranging < 0) showStage(current()) }
    }

    override fun onShown() {
        showing = true
        watch?.close()
        watch = AppsRepo.listen { if (showing) load() }
        load()
    }

    override fun onHidden() {
        showing = false
        watch?.close()
        watch = null
        if (arranging >= 0) cancelArrange()
    }

    init {
        // Order or hidden apps changed through the API while the page shows.
        Config.get(act).onChange(act) { if (showing && arranging < 0) load() }
    }

    // ---- actions --------------------------------------------------------------------------------------------------

    /** Starts [item] (the operator's TV app: live TV on the last channel), the fairy into [from]. */
    protected fun open(item: AppItem, from: View?) = act.launch(item.entry.ref, from)

    /** „Programm“: Ansehen's Live-TV guide. */
    protected fun openGuide() { act.navigate("live") }

    /** The options of [item] (b3) beside [from]. */
    protected fun options(item: AppItem, from: View?) {
        val tile = from as? AppTile ?: row.cellFor(row.focusIndex)
        openSheet(OptionsSheet(this, tile, item.label, AppsRepo.kind(item),
            listOf(
                SheetEntry(Glyphs.PLAY, t("apps.open")) { open(item, tile) },
                SheetEntry(Glyphs.UPDOWN, t("apps.arrange")) { startArrange(item) },
                SheetEntry(Glyphs.REMOVE, t("apps.hide")) { hide(item) },
            ),
            listOf(SheetEntry(-1, t("apps.info"), hint = t("apps.info_hint")) { appInfo(item, tile) })))
    }

    private fun hide(item: AppItem) {
        AppsRepo.setHidden(act, item.pkg, true)
        act.say(t("apps.hidden_note", item.label), 6)
    }

    private fun appInfo(item: AppItem, from: View?) =
        act.startIntent(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${item.pkg}")), from)

    // ---- arranging (b4) -------------------------------------------------------------------------------------------

    /** The arranged app's index (−1: not arranging). */
    protected var arranging = -1
        private set
    private var before: List<AppItem> = emptyList()
    private var startedAt = -1
    private val arrowLeft = Arrow(context, th, -1)
    private val arrowRight = Arrow(context, th, 1)

    private fun startArrange(item: AppItem) {
        val i = apps.indexOf(item).takeIf { it >= 0 } ?: return
        before = apps
        startedAt = i
        arranging = i
        if (arrowLeft.parent == null) {
            val d = px(44f)
            put(arrowLeft, 0f, 0f, d, d).translationZ = 6f
            put(arrowRight, 0f, 0f, d, d).translationZ = 6f
        }
        row.focusCurrent(i)
        raise()
    }

    private fun arrangeKey(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> moveTo(arranging - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveTo(arranging + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> dropArrange()
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {}
            else -> return false
        }
        return true
    }

    private fun moveTo(j: Int) {
        if (j !in apps.indices || j == arranging) return
        settleAll()
        apps = AppsModel.move(apps, arranging, j)
        arranging = j
        row.rebind()
        row.focusCurrent(j)
        raise()
    }

    /** Back while arranging: everything as before. */
    override fun dismiss(): Boolean {
        if (arranging < 0) return false
        cancelArrange()
        return true
    }

    private fun cancelArrange() {
        val at = startedAt
        apps = before
        endArrange()
        row.rebind()
        if (isShown) row.focusCurrent(at)
        showStage(current())
    }

    private fun dropArrange() {
        AppsRepo.setOrder(act, apps.map { it.pkg })
        endArrange()
        showStage(current())
    }

    private fun endArrange() {
        settleAll()
        arranging = -1
        arrowLeft.visibility = GONE
        arrowRight.visibility = GONE
    }

    /** The arranged tile up, its neighbours aside, the arrows beside it; the stage explains the keys. */
    private fun raise() {
        val i = arranging
        apps.getOrNull(i)?.let { showArrange(it, i + 1, apps.size) }
        row.cellFor(i)?.let { c ->
            c.animate().cancel()
            c.translationY = -arrangeRise
            c.scaleX = arrangeScale
            c.scaleY = arrangeScale
        }
        row.cellFor(i - 1)?.translationX = -arrangeRoom
        row.cellFor(i + 1)?.translationX = arrangeRoom
        placeArrows()
        // After the row's own scroll (180 ms) the tile stands where it stays.
        removeCallbacks(placeArrowsLater)
        postDelayed(placeArrowsLater, 220)
    }

    private val placeArrowsLater = Runnable { if (arranging >= 0) placeArrows() }

    private fun placeArrows() {
        val c = row.cellFor(arranging) ?: return
        val at = IntArray(2)
        val me = IntArray(2)
        Ui.layoutPos(c, at)
        Ui.layoutPos(this, me)
        val d = px(44f)
        val cx = at[0] - me[0] + c.width / 2f
        val half = (c.width - 2 * c.pad) * arrangeScale / 2
        val cy = at[1] - me[1] + c.height / 2f - arrangeRise
        arrowLeft.visibility = if (arranging > 0) VISIBLE else INVISIBLE
        arrowRight.visibility = if (arranging < apps.size - 1) VISIBLE else INVISIBLE
        arrowLeft.x = cx - half - arrangeRoom / 2 - d / 2 - px(6f)
        arrowRight.x = cx + half + arrangeRoom / 2 - d / 2 + px(6f)
        arrowLeft.y = cy - d / 2
        arrowRight.y = cy - d / 2
    }

    /** Every tile at rest (no rise, no room made). */
    private fun settleAll() {
        for (j in 0 until apps.size) row.cellFor(j)?.let { c ->
            c.translationX = 0f
            c.translationY = 0f
            c.settle()
        }
    }

    /** ‹ or › beside the arranged tile (b4): a light disc with a dark chevron; never focused. */
    @SuppressLint("ViewConstructor")
    private class Arrow(ctx: Context, th: Theme, private val dir: Int) : View(ctx) {
        private val disc = fillPaint(th.light)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = th.px(3f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = INK_ON_LIGHT
        }
        private val path = android.graphics.Path()

        init {
            isFocusable = false
            visibility = GONE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            val s = w * 0.16f
            path.rewind()
            path.moveTo(w / 2f - dir * s / 2, h / 2f - s)
            path.lineTo(w / 2f + dir * s / 2, h / 2f)
            path.lineTo(w / 2f - dir * s / 2, h / 2f + s)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawCircle(width / 2f, height / 2f, width / 2f, disc)
            canvas.drawPath(path, line)
        }
    }
}
