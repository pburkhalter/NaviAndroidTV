package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.FocusFinder
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.Notifications
import ch.pburkhalter.navitv.content.NotifyEntry
import ch.pburkhalter.navitv.content.NotifyFilter
import ch.pburkhalter.navitv.content.NotifyText
import ch.pburkhalter.navitv.content.ProblemKind
import ch.pburkhalter.navitv.content.ServiceProblem
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme

/**
 * The bell's list (owner 2026-12-04, drafts b3–b6, b9): a sheet under the bell at the content's right edge over the
 * dimmed page. „Benachrichtigungen · 2 neu“ and the filter Meine · Alle (only where everyone's requests may be seen),
 * then „Navi“ (a new version, the sideload build's self-update), „Dienste“ (the problems, on top: they are current) and „Jetzt verfügbar“ (the titles, newest first), at the end
 * „Alle löschen“ with the hint that problems stay. Empty: one line of what shows here. Rows scroll with the focus
 * (about five show). The focus stays inside; Back closes it ([onClose]). Built when it opens and on each change while it
 * shows (a handful of views); a design draws it by subclassing ([sheetTop], [veil], …) — the layout and the keys are
 * shared. Words from [NotifyText].
 */
@SuppressLint("ViewConstructor")
abstract class NotifyPanel(ctx: Context, protected val th: Theme) : FixedLayer(ctx) {
    /** The sheet's top (screen px): under the header. */
    protected abstract val sheetTop: Float
    /** The page's veil under the sheet. */
    protected abstract val veil: Int
    protected open val sheetWidth: Float get() = th.px(700f)
    protected open val sheetRight: Float get() = th.canvasW * th.scale - th.margin
    protected open val sheetRadius: Float get() = th.px(24f)
    protected open val sheetFill: Int get() = th.sheet

    /** What the rows do (the bell's controller). */
    interface Actions {
        fun openTitle(e: NotifyEntry)
        fun problem(p: ServiceProblem)
        /** „Jetzt aktualisieren“ on a new Navi. */
        fun update()
        fun filter(f: NotifyFilter)
        fun clear()
        fun close()
    }

    var actions: Actions? = null
    /** A Navi profile's name for a library account (the line's „angefragt von Leo“). */
    var names: (String) -> String? = { null }

    private val veilPaint by lazy { Paint().apply { color = veil } }
    private val sheetPaint by lazy { fillPaint(sheetFill) }
    private val linePaint by lazy { fillPaint(th.divider) }
    private val edgePaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(1.5f); color = th.glassLine } }
    private val box = RectF()
    private var dividerY = -1f
    private var list: ScrollLayer? = null
    /** A section's first row → its heading's top: the heading scrolls in with it („Dienste“ above the first). */
    private val headTops = HashMap<View, Float>()
    private var listH = 0f

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun px(v: Float) = th.px(v)

    /** The list's focusables in their order: the filter, the rows, „Alle löschen“. */
    private val focusables = ArrayList<View>()

    /** Which of the focusables has the focus (-1: none): a rebuild keeps the place. */
    fun focusedIndex(): Int = focusables.indexOfFirst { it.isFocused }

    /**
     * Shows [s] ([dots]: what was unread when the list opened, `r:<request>`); [focus] the focusable to focus afterwards
     * in their order ([FIRST_ROW]: the first row, else the first focusable; the list itself when there is none).
     */
    fun bind(s: Notifications.Snapshot, dots: Set<String>, focus: Int) {
        // The focus waits on the list itself while its rows are made anew (never on the page below).
        if (hasFocus()) {
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            requestFocus()
        }
        removeAllViews()
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        list = null
        focusables.clear()
        val w = sheetWidth
        val left = sheetRight - w
        val top = sheetTop
        val pad = px(36f)
        val right = left + w - pad
        // The heading: the title, „2 neu“, the filter at the right.
        val title = textPaint(px(30f), th.ink, 700)
        val titleText = t("notify.title")
        text(title, left + pad, top + px(58f), title.measureText(titleText) + px(4f), text = titleText)
        val newOnes = s.available.count { "r:${it.requestId}" in dots }
        if (newOnes > 0) text(textPaint(px(22f), th.mutedSurface), left + pad + title.measureText(titleText) + px(16f), top + px(58f), px(160f),
            text = t("notify.new", newOnes))
        val filters = ArrayList<NotifyButton>()
        if (s.seesAll) {
            var x = right
            for (f in listOf(NotifyFilter.ALL, NotifyFilter.MINE)) {
                val b = NotifyButton(context, th, t(if (f == NotifyFilter.MINE) "notify.filter.mine" else "notify.filter.all"))
                val bw = b.wantedWidth(px(44f))
                item(b, x - bw, top + px(26f), bw, px(44f))
                b.chosen = s.filter == f
                b.onClick = { actions?.filter(f) }
                x -= bw + px(8f)
                filters.add(0, b)
            }
        }
        val listTop = top + px(88f)
        val empty = s.problems.isEmpty() && s.available.isEmpty() && s.update == null
        val footer = s.total > 0 || s.problems.isNotEmpty()
        focusables += filters
        if (empty) {
            listH = px(EMPTY_H)
            emptyState(left, listTop, w)
        } else {
            val content = rows(s, dots, w, focusables)
            val max = px(CONTENT_BOTTOM) - listTop - px(FOOTER_H)
            listH = minOf(content, max)
            val l = ScrollLayer(context, 0f, listH)
            l.clipChildren = false
            content(l)
            put(l, left, listTop, w, listH)
            list = l
        }
        var bottom = listTop + listH
        dividerY = -1f
        if (footer) {
            dividerY = bottom + px(10f)
            val hint = s.problems.isNotEmpty()
            if (s.total > 0) {
                val clear = NotifyButton(context, th, t("notify.clear"), trash = true, filled = true)
                val bw = clear.wantedWidth(px(52f))
                item(clear, left + px(22f), dividerY + px(20f), bw, px(52f))
                clear.onClick = { actions?.clear() }
                focusables += clear
            }
            if (hint) text(textPaint(px(19f), th.mutedSurface, align = Paint.Align.RIGHT), right, dividerY + px(54f), w - px(300f), text = t("notify.problems_stay"))
            bottom = dividerY + px(92f)
        } else bottom += px(24f)
        box.set(left, top, left + w, bottom)
        invalidate()
        val target = when {
            focus == FIRST_ROW -> focusables.firstOrNull { it is NotifyRow } ?: focusables.firstOrNull()
            focus >= 0 -> focusables.getOrNull(focus.coerceAtMost(focusables.lastIndex))
            else -> null
        }
        if (focus != NONE) (target ?: this).requestFocus()
    }

    /** The rows of [s] into a builder for the list (its height returned); the focusables appended in order. */
    private lateinit var content: (ScrollLayer) -> Unit

    private fun rows(s: Notifications.Snapshot, dots: Set<String>, w: Float, focusables: MutableList<View>): Float {
        val label = textPaint(px(20f), th.mutedSurface, 500)
        val items = ArrayList<Pair<Float, (ScrollLayer) -> View>>()
        var y = px(4f)
        val rowW = w - px(44f)
        var headAt = -1f
        headTops.clear()
        fun heading(text: String) {
            val at = y
            headAt = at
            items += at to { l -> l.text(label, px(36f), at + px(26f), w - px(72f), text = text) }
            y += px(HEADING_H)
        }
        fun row(bind: (NotifyRow) -> Unit) {
            val at = y
            val head = headAt
            headAt = -1f
            items += at to { l -> NotifyRow(context, th).also { r -> l.item(r, px(22f), at, rowW, px(ROW_H)); bind(r); if (head >= 0f) headTops[r] = head } }
            y += px(ROW_PITCH)
        }
        s.update?.let { u ->
            heading(t("notify.section.navi"))
            row { r ->
                r.title = t("notify.update", u.version)
                r.line = u.line
                r.action = t("notify.action.update")
                r.icon(R.drawable.ic_auto_awesome)
                r.onClick = { actions?.update() }
            }
        }
        if (s.problems.isNotEmpty()) {
            heading(t("notify.section.services"))
            for (p in s.problems) row { r ->
                r.title = NotifyText.title(p)
                r.line = NotifyText.line(p)
                r.action = NotifyText.action(p)
                r.icon(iconOf(p))
                r.onClick = { actions?.problem(p) }
            }
        }
        if (s.available.isNotEmpty()) {
            heading(t("notify.section.available"))
            for (e in s.available) row { r ->
                r.title = NotifyText.title(e)
                r.line = NotifyText.line(e, names)
                r.dot = "r:${e.requestId}" in dots
                r.payload = e
                r.poster(e.poster)
                r.onClick = { actions?.openTitle(e) }
            }
        }
        content = { l ->
            for ((_, make) in items) {
                val v = make(l)
                if (v is NotifyRow) {
                    focusables += v
                    v.onFocusChangeListener = OnFocusChangeListener { _, has -> if (has) reveal(v) }
                }
            }
        }
        return y
    }

    private fun iconOf(p: ServiceProblem): Int = when {
        p.kind == ProblemKind.DISCONNECTED -> R.drawable.ic_link
        p.kind == ProblemKind.LOGIN && p.area == t("nav.music") -> R.drawable.ic_music_note
        p.library -> R.drawable.ic_video_library
        p.area == t("nav.home") -> R.drawable.ic_home
        p.area == t("nav.music") -> R.drawable.ic_music_note
        p.area == t("nav.play") -> R.drawable.ic_sports_esports
        else -> R.drawable.ic_info
    }

    private fun emptyState(left: Float, top: Float, w: Float) {
        val cx = left + w / 2
        val bell = EmptyBell(context, th)
        put(bell, cx - px(42f), top + px(24f), px(84f), px(84f))
        text(textPaint(px(26f), th.ink, 600, Paint.Align.CENTER), cx, top + px(150f), w - px(72f), text = t("notify.empty"))
        text(textPaint(px(21f), th.mutedSurface, align = Paint.Align.CENTER), cx, top + px(190f), w - px(72f), maxLines = 2, text = t("notify.empty_text"))
    }

    /** The focused row in view: the list scrolls so it shows whole (with its rim's room), a section's first with its heading. */
    private fun reveal(v: View) {
        val l = list ?: return
        val pad = (v as? FocusItem)?.pad ?: 0
        val bottom = v.bottom
        val top = headTops[v]?.takeIf { bottom - it <= listH }?.toInt() ?: v.top
        val y = l.scrollY
        val to = when {
            top < y -> top - pad
            bottom > y + listH -> (bottom - listH + pad).toInt()
            else -> return
        }
        l.to(to.toInt().coerceAtLeast(0), animate = true)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), veilPaint)
        if (box.isEmpty) return
        canvas.drawRoundRect(box, sheetRadius, sheetRadius, sheetPaint)
        if (th.glassLine != 0) canvas.drawRoundRect(box, sheetRadius, sheetRadius, edgePaint)
        if (dividerY > 0f) canvas.drawRect(box.left + px(36f), dividerY, box.right - px(36f), dividerY + px(1.5f), linePaint)
    }

    /** Back closes the list (the controller puts the focus back on the bell). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) actions?.close()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** The focus stays inside the list. */
    override fun focusSearch(focused: View?, direction: Int): View? =
        FocusFinder.getInstance().findNextFocus(this, focused, direction) ?: focused

    override fun hasOverlappingRendering() = false

    /** The empty list's bell on a calm disc (b6). */
    @SuppressLint("ViewConstructor")
    private class EmptyBell(ctx: Context, th: Theme) : View(ctx) {
        private val disc = fillPaint(th.calm)
        private val bell = BellTool(ctx, th).apply { isFocusable = false }
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            bell.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            bell.layout(0, 0, w, h)
        }
        override fun onDraw(canvas: Canvas) {
            canvas.drawCircle(width / 2f, height / 2f, width / 2f, disc)
            bell.draw(canvas)
        }
        override fun hasOverlappingRendering() = false
    }

    companion object {
        const val FIRST_ROW = -2
        const val NONE = -1
        const val ROW_H = 96f
        const val ROW_PITCH = 104f
        const val HEADING_H = 44f
        const val FOOTER_H = 110f
        const val EMPTY_H = 250f
    }
}
