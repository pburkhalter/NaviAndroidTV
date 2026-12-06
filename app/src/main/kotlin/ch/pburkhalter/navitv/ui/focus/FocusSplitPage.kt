package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.ScrollList
import ch.pburkhalter.navitv.ui.kit.SlotText
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.wrap
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/** The geometry of Fokus's split list: rows at the left, the explanation at the right. */
@SuppressLint("ViewConstructor")
abstract class FocusSplitPage(host: StackHost) : StackPage(host) {
    protected val rowW = px(720f)
    protected val rowH = px(58f)
    protected val list = ScrollList(context)
    protected val rimRoom = FRow.room(th)
    private val textX = m + px(864f)
    private val textW = px(760f)
    private val hero = text(textPaint(th.px(52f), th.ink, 700), textX, px(195f), textW, maxLines = 2)
    private val meta = text(textPaint(th.px(24f), th.muted), textX, px(240f), textW)
    private val desc = text(textPaint(th.px(24f), th.ink, 300), textX, px(292f), textW, maxLines = 5)
    /** A choice's values under the explanation: name, description, the current one's dot. */
    private val optNames = ArrayList<BaselineText>()
    private val optDescs = ArrayList<BaselineText>()
    private val optDots = ArrayList<Dot>()
    private val optBacks = ArrayList<View>()
    private val technical = text(textPaint(px(23f), th.ink).apply {
        typeface = android.graphics.Typeface.MONOSPACE
    }, textX, px(292f), textW, maxLines = 6)
    /** The row the right side explains. */
    protected var shownRow: View? = null

    init {
        // The rows carry their rim and the headings' baselines count it, so the list adds no pad of its own: the first
        // row's shape (or heading's box) starts at LIST_TOP, as in the mockup (a pad here put everything 5 px lower).
        put(list, m - rimRoom, px(LIST_TOP) - rimRoom, rowW + 2 * rimRoom, px(CONTENT_BOTTOM - LIST_TOP) + 2 * rimRoom)
        // A section's heading shows only with its first row (none alone at the list's end; scrolling brings both).
        list.keepWithNext = { it is SlotText }
        for (i in 0 until MAX_OPTIONS) {
            val y = px(OPTIONS_TOP + i * OPTION_GAP)
            optBacks += put(View(context).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(th.calm)
                    cornerRadius = px(12f)
                }
            }, textX, y - px(38f), px(680f), px(56f))
            optNames += text(textPaint(th.px(26f), th.ink, 400), textX + px(20f), y, px(560f))
            optDescs += text(textPaint(th.px(20f), th.muted), textX + px(20f), y, px(520f))
            optDots += put(Dot(context, th), textX + px(640f), y - px(14f), px(16f), px(16f))
        }
        showOptions(emptyList(), "")
    }

    /** The right side: [label] big, [value] muted, [text] up to five lines. */
    protected fun explainText(label: String, value: String, text: String) {
        hero.text = label
        technical.text = ""
        meta.text = value
        desc.text = text
        val headingLines = wrap(label, hero.paint, textW, 2).size
        val headingShift = (headingLines - 1).coerceAtLeast(0) * hero.lineHeight
        meta.translationY = headingShift
        desc.translationY = headingShift
        val lines = if (text.isEmpty()) 0 else wrap(text, desc.paint, textW, 5).size
        val shift = headingShift + desc.lineHeight * (lines - 2).coerceAtLeast(0)
        for (v in optNames) v.translationY = shift
        for (v in optDots) v.translationY = shift
        for (v in optBacks) v.translationY = shift
        technical.translationY = headingShift
        for (i in optDescs.indices) optDescs[i].translationY = shift
    }

    /** A choice's [options] (value → label) with their descriptions; [current] marked. Empty: none shown. */
    protected fun explainTechnical(label: String, value: String) {
        explainText(label, "", "")
        technical.text = value.replace('​', ' ')
    }

    protected fun showOptions(options: List<Triple<String, String, String>>, current: String, compact: Boolean = false) {
        for (i in 0 until MAX_OPTIONS) {
            val o = options.getOrNull(i)
            optNames[i].text = o?.second.orEmpty()
            optDescs[i].text = o?.third.orEmpty()
            optDescs[i].translationX = if (o == null) 0f else optNames[i].paint.measureText(o.second) + px(16f)
            val selected = o != null && o.first == current
            optDots[i].check = compact
            optDots[i].alpha = if (selected) 1f else 0f
            optBacks[i].visibility = if (compact && selected) VISIBLE else INVISIBLE
        }
    }

    /** A section heading in the list (small, muted). */
    protected fun headingView(text: String, first: Boolean, reuse: SlotText? = null): Pair<View, Int> {
        val v = reuse ?: SlotText(context, textPaint(th.px(21f), th.muted, 500), 0f, rimRoom)
        v.baseline = px(if (first) 22f else 44f) + rimRoom
        v.text = text
        v.layoutParams = ViewGroup.LayoutParams(-1, -1)
        return v to px(if (first) 34f else 56f).toInt()
    }

    protected fun rowLayout(r: FRow): Pair<View, Int> {
        r.layoutParams = ViewGroup.LayoutParams((rowW + 2 * rimRoom).toInt(), (rowH + 2 * rimRoom).toInt())
        // The slot holds the row with its rim room (ScrollList draws whole children only: an overlap hid them all).
        return r to (rowH + 2 * rimRoom + px(2f)).toInt()
    }

    /** The muted dot that marks a choice's current value. */
    @SuppressLint("ViewConstructor")
    private class Dot(ctx: Context, th: Theme) : View(ctx) {
        private val p = fillPaint(th.ink)
        var check = false
            set(value) { if (field != value) { field = value; invalidate() } }
        override fun onDraw(canvas: Canvas) {
            if (!check) canvas.drawCircle(width / 2f, height / 2f, width / 3f, p)
            else {
                p.strokeWidth = 2f
                canvas.drawLine(width * .10f, height * .52f, width * .38f, height * .79f, p)
                canvas.drawLine(width * .38f, height * .79f, width * .9f, height * .19f, p)
            }
        }
    }

    companion object {
        /** The list's top (design px): under the header line. */
        const val LIST_TOP = 150f
        private const val MAX_OPTIONS = 6
        private const val OPTIONS_TOP = 420f
        private const val OPTION_GAP = 64f
    }
}

/**
 * Fokus's list row: the title at the left, the value muted at the right (a switch for a toggle, a bar for a volume, ›
 * for a link); idle no fill, focused a white fill with dark text (the design's focus for rows). Paints change only
 * when the focus changes; the title is cut once per text and width. [surface]: the row lies on a solid panel (a
 * „Darstellung“), whose secondary text is [Theme.mutedSurface]; else on the colour field ([Theme.muted]).
 */
@SuppressLint("ViewConstructor")
class FRow(ctx: Context, th: Theme, surface: Boolean = false) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var value = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var link = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** A toggle's state (a switch at the right); null: no switch. */
    var toggle: Boolean? = null
        set(v) { if (v == field) return; field = v; invalidate() }
    /** A volume 0..100 (a bar at the right); < 0: none. */
    var level = -1
        set(v) { if (v == field) return; field = v; invalidate() }
    var faded = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** The chosen value of a choice, an app on the page (a ✓ at the right). */
    var checked = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** An order's row: its grip ⇅ at the right; [gripFocus] while the focus is on it; [lifted] while it moves. */
    var grip = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var gripFocus = false
        set(v) { if (v == field) return; field = v; recolor(isFocused); invalidate() }
    var lifted = false
        set(v) { if (v == field) return; field = v; recolor(isFocused); invalidate() }

    private val secondary = if (surface) th.mutedSurface else th.muted
    private val titleFit = Fitted(textPaint(th.px(24f), th.ink, 400))
    private val valuePaint = textPaint(th.px(21f), secondary, 400, Paint.Align.RIGHT)
    private val valueFit = Fitted(valuePaint)
    private val chevron = textPaint(th.px(26f), secondary, 400, Paint.Align.RIGHT)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    /** The switch's track when off: the design's track (white on dark, dark on the light mode; owner 2026-12-06's panel). */
    private val trackOff = fillPaint(th.track)
    private val trackOn = fillPaint(th.on)
    private val knob = fillPaint(th.ink)
    private val bar = fillPaint(th.ink)
    private val barTrack = fillPaint(th.track)
    private val sw = RectF()
    private val check = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(3f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val checkPath = android.graphics.Path()
    private val gripText = textPaint(th.px(26f), th.ink, 400, Paint.Align.CENTER)
    private val gripDisc = fillPaint(th.ink)

    init {
        radius = th.px(10f)
        fairyX = 0.985f; fairyY = 0.06f; fairyScale = 0.4f
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (!gainFocus && !lifted) gripFocus = false
        recolor(gainFocus)
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    /** Dark text on the white fill (the row focused, not on its grip; or lifted), else the page's ink. */
    private fun recolor(focused: Boolean) {
        val dark = focused && !gripFocus || lifted
        val ink = if (dark) FocusHeader.FOCUS_INK else th.ink
        val muted = if (dark) DARK_MUTED else secondary
        titleFit.paint.color = ink
        valuePaint.color = muted
        chevron.color = muted
        knob.color = ink
        // On the white fill the off track darkens (the mockups' `.prow.focus i`).
        trackOff.color = if (dark) 0x33000000 else th.track
        bar.color = ink
        check.color = ink
    }

    override fun onDraw(canvas: Canvas) {
        val r = box
        val f = isFocused
        if (f && !gripFocus || lifted) canvas.drawRoundRect(r, radius, radius, lit)
        val base = r.centerY() - (valuePaint.ascent() + valuePaint.descent()) / 2
        var right = r.right - th.px(20f)
        if (link) { canvas.drawText("›", right, base, chevron); right -= th.px(30f) }
        if (grip) {
            val cx = right - th.px(18f)
            val dark = f && !gripFocus || lifted
            if (gripFocus && !lifted) canvas.drawCircle(cx, r.centerY(), th.px(24f), gripDisc)
            gripText.color = if (dark || gripFocus) FocusHeader.FOCUS_INK else th.ink
            canvas.drawText("⇅", cx, base, gripText)
            right -= th.px(60f)
        }
        if (checked) {
            val cx = right - th.px(14f)
            val cy = r.centerY()
            checkPath.rewind()
            checkPath.moveTo(cx - th.px(10f), cy); checkPath.lineTo(cx - th.px(3f), cy + th.px(8f)); checkPath.lineTo(cx + th.px(11f), cy - th.px(10f))
            canvas.drawPath(checkPath, check)
            right -= th.px(44f)
        }
        toggle?.let { on ->
            val w = th.px(50f)
            val h = th.px(28f)
            sw.set(right - w, r.centerY() - h / 2, right, r.centerY() + h / 2)
            canvas.drawRoundRect(sw, h / 2, h / 2, if (on) trackOn else trackOff)
            val k = h / 2 - th.px(3f)
            canvas.drawCircle(if (on) sw.right - h / 2 else sw.left + h / 2, sw.centerY(), k, knob)
            right -= w + th.px(20f)
        }
        if (level >= 0) {
            val w = th.px(200f)
            val h = th.px(6f)
            val cy = r.centerY()
            canvas.drawRoundRect(right - w, cy - h / 2, right, cy + h / 2, h / 2, h / 2, barTrack)
            canvas.drawRoundRect(right - w, cy - h / 2, right - w + w * level / 100f, cy + h / 2, h / 2, h / 2, bar)
            right -= w + th.px(20f)
        }
        val x = r.left + th.px(20f)
        if (value.isNotEmpty() && right > x) {
            val shown = valueFit.of(value, (right - x) * .66f)
            canvas.drawText(shown, right, base, valuePaint)
            right -= valuePaint.measureText(shown) + th.px(24f)
        }
        val p = titleFit.paint
        p.alpha = if (faded) 0x80 else 0xFF
        canvas.drawText(titleFit.of(title, right - x), x, r.centerY() - (p.ascent() + p.descent()) / 2, p)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    companion object {
        /** The muted text on a focused (white) row. */
        private const val DARK_MUTED = 0xFF3A3D44.toInt()

        /** Room around a row for its rim (the list's padding). */
        fun room(th: Theme): Float = ch.pburkhalter.navitv.ui.kit.rimPad(th).toFloat()
    }
}
