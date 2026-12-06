package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.KeyEvent
import android.view.animation.DecelerateInterpolator
import android.view.View
import android.view.ViewTreeObserver
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.Sections
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.BellTool
import ch.pburkhalter.navitv.ui.kit.DateClock
import ch.pburkhalter.navitv.ui.kit.INK_ON_LIGHT
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.HeaderTool
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * Fokus's one header line (docs/designs.md → Fokus): at the left the path from Home to what shows („Home · Serien ·
 * Nordlicht“), every part a place to go back to (Left/Right walk it, OK goes there, no menus); at the right always the
 * same four tools in the same places — bell (owner 2026-12-04), search, settings, profile (Klar's three, owner
 * 2026-12-01) — then the time with the short date on one line („11:18  So. 06.12“, owner 2026-12-06); a page's own tool
 * (the views tool) stands left of the bell, never between them (owner 2026-12-06: „Diese Abfolge Glocke, Lupe,
 * Settings, Profil bleibt also immer, und zusätzliche reihen sich links an“); in the middle a page's sections (Ansehen's
 * Für dich · Filme · …, [arrange]). Rebuilt only when the path changes ([show]); nothing allocates while drawing.
 */
@SuppressLint("ViewConstructor")
class FocusHeader(ctx: Context, private val th: Theme) : FixedLayer(ctx) {
    val search = HeaderTool(ctx, th, HeaderTool.SEARCH, t("topbar.search"))
    val settings = HeaderTool(ctx, th, HeaderTool.SETTINGS, t("settings.title"))
    val profile = HeaderTool(ctx, th, HeaderTool.PROFILE, t("profile"))
    /** The bell (owner 2026-12-04): the first of the four fixed tools. */
    val bell = BellTool(ctx, th)
    /** The time and the short date on one line (owner 2026-12-06: „11:18  So. 06.12“). */
    val clock = DateClock(ctx, th, oneLine = true)
    /** The page's looks („Darstellung“), left of the bell; shown only while the page has some ([show]'s views). */
    val views = ViewsTool(ctx, th)
    private val divider = Divider(ctx, th)
    private val parts = ArrayList<View>()
    private var shown: List<String> = emptyList()
    private val sections = ArrayList<Part>()
    private var sectionLabels: List<String> = emptyList()
    private var sectionIndex = -1
    private var pathCollapsed = false
    private var middleCollapsed = false
    private val focusListener = ViewTreeObserver.OnGlobalFocusChangeListener { _, focus ->
        if (sections.isNotEmpty()) arrange(focus, animate = true)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalFocusChangeListener(focusListener)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusListener)
        super.onDetachedFromWindow()
    }
    /** Where Down from the header goes (the page's own choice, else the nearest view below). */
    var down: () -> View? = { null }

    init {
        // Klar's spacing (owner 2026-12-01: „näher zusammen und näher an der Uhr, wie altes Design“): the tools 50 apart,
        // a thin divider, then the clock as wide as its longest date.
        val r = th.px(HeaderTool.TOOL_R)
        val y = th.px(HeaderTool.TOOL_Y) - r
        val right = th.canvasW * th.scale - th.margin
        put(clock, right - clock.wantedWidth(), th.px(HeaderTool.CLOCK_TOP), clock.wantedWidth(), th.px(HeaderTool.CLOCK_H))
        put(divider, 0f, th.px(HeaderTool.DIVIDER_TOP), th.px(HeaderTool.DIVIDER_W), th.px(HeaderTool.DIVIDER_H))
        // In the order they read (left to right): the page's tool, then the four fixed ones.
        for (tool in listOf(views, bell, search, settings, profile)) item(tool, 0f, y, 2 * r, 2 * r)
        views.visibility = GONE
        place(clock.wantedWidth())
        // The date's width changes once a day: the divider and the tools follow it.
        clock.onWidth = { place(it) }
        for (tool in listOf(views, bell, search, settings, profile)) downKey(tool)
    }

    /**
     * The tools for a clock text [w] wide: the same room between the profile, the divider and the text (owner
     * 2026-12-01: „gleich viel wie Uhr zu Strich“); the tools [HeaderTool.TOOL_PITCH] apart, from the right profile,
     * settings, search, bell (always these places) and a page's own tool left of them.
     */
    private fun place(w: Float) {
        val right = th.canvasW * th.scale - th.margin
        val gap = th.px(HeaderTool.DIVIDER_GAP)
        val r = th.px(HeaderTool.TOOL_R)
        val y = th.px(HeaderTool.TOOL_Y) - r
        val pitch = th.px(HeaderTool.TOOL_PITCH)
        val divX = right - w - gap
        setX(divider, divX)
        val first = divX - gap - r
        for ((k, tool) in listOf(profile, settings, search, bell, views).withIndex()) move(tool, first - k * pitch - r, y)
    }

    private fun setX(v: View, x: Float) {
        val lp = v.layoutParams as LayoutParams
        if (lp.leftMargin != x.toInt()) { lp.leftMargin = x.toInt(); v.layoutParams = lp }
    }

    /** The path [home] + [crumbs]; the last part is where the page is (bright), the others lead back (muted). */
    internal fun show(home: Crumb, crumbs: List<Crumb>, looks: (() -> Unit)? = null, selection: Sections? = null) {
        views.onClick = looks
        val vv = if (looks != null) VISIBLE else GONE
        if (views.visibility != vv) views.visibility = vv
        val all = listOf(home) + crumbs
        val labels = all.map { it.label }
        if (labels != shown) {
            shown = labels
            for (v in parts) removeView(v)
            parts.clear()
            all.forEachIndexed { i, c ->
                if (i > 0) parts += put(Dot(context, th), 0f, th.px(46f), th.px(DOT_W), th.px(52f))
                val p = Part(context, th, c.label)
                p.here = i == all.lastIndex
                downKey(p)
                parts += put(p, 0f, th.px(46f), p.wantedWidth, th.px(52f))
            }
        }
        parts.filterIsInstance<Part>().forEachIndexed { i, part -> part.onGo = all[i].go }
        bindSections(selection)
        arrange(findFocus())
    }

    private fun bindSections(selection: Sections?) {
        val entries = selection?.entries.orEmpty()
        val labels = entries.map { it.label }
        sectionIndex = selection?.active ?: -1
        if (labels != sectionLabels) {
            sectionLabels = labels
            for (view in sections) removeView(view)
            sections.clear()
            for (label in labels) {
                val part = Part(context, th, label, centered = true)
                downKey(part)
                sections += put(part, 0f, th.px(46f), part.wantedWidth, th.px(52f))
            }
        }
        sections.forEachIndexed { i, part ->
            part.here = i == sectionIndex
            part.onGo = { entries[i].go(part) }
        }
    }

    /**
     * With sections, the path and the sections never both stand at full length: the path shows only its last part
     * („Ansehen ›“) unless it has the focus, and the sections stay whole (the current one chosen, the others muted)
     * unless the path has it — then they fold to the current one („‹ Filme ›“), because the path needs the room
     * (owner 2026-12-05: „nur kollapsen …, wenn wir links das Menü fokussieren“).
     */
    private fun arrange(focus: View?, animate: Boolean = false) {
        val compactPath = sections.isNotEmpty() && focus !in parts
        val compactSections = focus in parts
        if (animate) {
            if (compactPath == pathCollapsed && compactSections == middleCollapsed) return
            if (isLaidOut) animateNavigation()
        }
        pathCollapsed = compactPath
        middleCollapsed = compactSections
        var x = th.margin - th.px(Part.INSET)
        parts.forEachIndexed { i, part ->
            val visible = !compactPath || i == parts.lastIndex
            part.visibility = if (visible) VISIBLE else GONE
            if (visible) {
                setX(part, x)
                val action = part as? Part
                action?.hint = compactPath
                x += action?.wantedWidth ?: th.px(DOT_W)
            }
        }
        val visibleSections = if (compactSections) listOfNotNull(sections.getOrNull(sectionIndex)) else sections
        x = (th.canvasW * th.scale - visibleSections.sumOf { it.wantedWidth.toDouble() }.toFloat()) / 2
        for (part in sections) {
            val visible = part in visibleSections
            part.visibility = if (visible) VISIBLE else GONE
            if (visible) {
                part.hint = compactSections
                part.chosen = !compactSections && part.here
                setX(part, x)
                x += part.wantedWidth
            }
        }
    }

    /**
     * Up from the page lands on the current section, never on the path or a tool that happens to lie above (the path
     * would fold the sections the page was just showing).
     */
    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        val current = sections.getOrNull(sectionIndex)
        if (direction == FOCUS_UP && current != null && current.isShown && !hasFocus()) views.add(current)
        else super.addFocusables(views, direction, focusableMode)
    }

    private fun animateNavigation() {
        val transition = TransitionSet()
            .addTransition(ChangeBounds())
            .addTransition(Fade())
            .addTarget(Part::class.java)
            .addTarget(Dot::class.java)
            .setDuration(160)
            .setInterpolator(DecelerateInterpolator())
        TransitionManager.beginDelayedTransition(this, transition)
    }

    private fun downKey(v: View) = v.setOnKeyListener { _, code, ev ->
        ev.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN && down()?.requestFocus() == true
    }

    /** One part of the path: its name; focused it fills white with dark text (the design's focus for controls). */
    @SuppressLint("ViewConstructor")
    private class Part(ctx: Context, private val th: Theme, private val label: String, private val centered: Boolean = false) : View(ctx) {
        private val idle = textPaint(th.px(28f), th.muted, 500)
        var here = false
            set(value) { if (field != value) { field = value; idle.color = if (value) th.ink else th.muted; invalidate() } }
        var hint = false
            set(value) { if (field != value) { field = value; invalidate() } }
        /** The current section among the whole row: its line under the text while not focused (Fokus's chosen tab). */
        var chosen = false
            set(value) { if (field != value) { field = value; invalidate() } }
        private val lit = textPaint(th.px(28f), FOCUS_INK, 500)
        private val fill = fillPaint(th.focusSolid ?: th.ink)
        private val inset = th.px(INSET)
        private val labelWidth = idle.measureText(label)
        val wantedWidth = labelWidth + 2 * inset
        private val caret = fillPaint(th.muted).apply { strokeWidth = th.px(2f) }
        var onGo: () -> Unit = {}

        init {
            isFocusable = true
            isClickable = true
            contentDescription = label
            setOnClickListener { onGo() }
        }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val h = height.toFloat()
            if (isFocused) canvas.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, fill)
            val p = if (isFocused) lit else idle
            canvas.drawText(label, inset, h / 2 - (p.ascent() + p.descent()) / 2, p)
            if (chosen && !isFocused) canvas.drawRoundRect(inset, h - th.px(4f), inset + labelWidth, h - th.px(1f), th.px(2f), th.px(2f), idle)
            if (hint) {
                val gap = th.px(8f)
                val size = th.px(4f)
                drawChevron(canvas, inset + labelWidth + gap, h / 2, size)
                if (centered) drawChevron(canvas, inset - gap, h / 2, -size)
            }
        }

        private fun drawChevron(canvas: Canvas, x: Float, y: Float, dx: Float) {
            val dy = th.px(4f)
            canvas.drawLine(x, y - dy, x + dx, y, caret)
            canvas.drawLine(x + dx, y, x, y + dy, caret)
        }

        override fun hasOverlappingRendering() = false

        companion object { const val INSET = 16f }
    }

    /** The view tool: four squares, focused a white disc with them dark (like the path's parts). */
    @SuppressLint("ViewConstructor")
    class ViewsTool(ctx: Context, th: Theme) : FocusItem(ctx, th) {
        private val sign = ctx.getDrawable(ch.pburkhalter.navitv.R.drawable.ic_apps)!!.mutate()
        private val fill = fillPaint(th.focusSolid ?: th.ink)
        private val ink = th.ink

        init { contentDescription = t("view.panel"); sign.setTint(ink) }

        override fun sized() {
            val s = (box.width() * 0.54f).toInt()
            sign.setBounds((box.centerX() - s / 2).toInt(), (box.centerY() - s / 2).toInt(), (box.centerX() + s / 2).toInt(), (box.centerY() + s / 2).toInt())
        }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
            sign.setTint(if (gainFocus) FOCUS_INK else ink)
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        }

        override fun onDraw(canvas: Canvas) {
            if (isFocused) canvas.drawCircle(box.centerX(), box.centerY(), box.width() / 2, fill)
            sign.draw(canvas)
        }

        override fun drawOver(canvas: Canvas, r: android.graphics.RectF, focused: Boolean) {}
    }

    /** The muted dot between two parts. */
    @SuppressLint("ViewConstructor")
    private class Dot(ctx: Context, th: Theme) : View(ctx) {
        private val paint = fillPaint(th.muted)
        private val r = th.px(3f)
        override fun onDraw(canvas: Canvas) = canvas.drawCircle(width / 2f, height / 2f, r, paint)
        override fun hasOverlappingRendering() = false
    }

    /** The thin line between the tools and the clock (Klar's divider). */
    @SuppressLint("ViewConstructor")
    private class Divider(ctx: Context, th: Theme) : View(ctx) {
        init { setBackgroundColor((th.muted and 0xFFFFFF) or 0x80000000.toInt()) }
    }

    companion object {
        internal const val HEIGHT = 120f

        /** The path's last part in the activity's [root] (a page whose Up the geometry would send elsewhere). */
        fun lastPart(root: android.view.ViewGroup): View? {
            for (i in 0 until root.childCount) {
                val h = root.getChildAt(i) as? FocusHeader ?: continue
                return h.parts.lastOrNull { it is Part && it.isShown }
            }
            return null
        }

        private fun from(root: android.view.ViewGroup): FocusHeader? {
            if (root is FocusHeader) return root
            for (i in 0 until root.childCount) {
                (root.getChildAt(i) as? FocusHeader)?.let { return it }
            }
            return null
        }

        /** The active section entry while it shows ([root]: the activity's root or the header itself). */
        internal fun sectionPart(root: android.view.ViewGroup): View? =
            from(root)?.let { it.sections.getOrNull(it.sectionIndex) }?.takeIf { it.isShown }

        /** Whether a section entry has the focus ([root]: the activity's root or the header itself). */
        internal fun sectionHasFocus(root: android.view.ViewGroup): Boolean =
            from(root)?.sections?.any { it.isFocused } == true

        private const val DOT_W = 30f
        /** Text on a focused (white) control ([INK_ON_LIGHT], kept under this name for Fokus's pages). */
        const val FOCUS_INK = INK_ON_LIGHT
    }
}
