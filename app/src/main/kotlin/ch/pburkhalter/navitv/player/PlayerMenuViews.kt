package ch.pburkhalter.navitv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.Fonts
import kotlin.math.max

/**
 * The control bar under the progress row (docs/design.md → player → menu): transport on the title's axis on the left
 * (⏮, −10 s, ⏯, +30 s, ⏭), the menus on the right edge. One view that draws every button: a key changes only which
 * one wears the rim (one redraw), no Android focus (the activity moves [selected]). The focused button's name stands
 * above it, like "Spulen" above the knob. Canvas y [TOP] … [TOP] + [HEIGHT].
 */
internal class ControlBar(ctx: Context, private val st: Style) : View(ctx) {
    enum class Button { PREVIOUS, BACK, PLAY, FORWARD, NEXT, TRACKS, OPTIONS }

    private val shown = listOf(Button.BACK, Button.PLAY, Button.FORWARD, Button.TRACKS, Button.OPTIONS)
    private val captions = listOf("−10 s", t("player.bar.resume"), "+30 s", t("player.menu.tracks"), t("player.menu.options") + "  ›")
    private val pauseName = t("player.bar.pause")
    private val playIcon = ctx.getDrawable(R.drawable.ic_play_fill)!!.mutate().apply { setTint(st.ink) }
    private val pauseIcon = ctx.getDrawable(R.drawable.ic_pause)!!.mutate().apply { setTint(st.ink) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = st.px(st.caption)
        typeface = Fonts.semibold
        textAlign = Paint.Align.CENTER
    }
    private val widths = FloatArray(shown.size) { i ->
        val textW = label.measureText(captions[i])
        val playW = if (shown[i] == Button.PLAY) maxOf(textW, label.measureText(pauseName)) + st.px(30f) else textW
        playW + st.px(36f)
    }
    private val left = FloatArray(shown.size)
    private val menuLeft = FloatArray(shown.size)
    private val focusPlay = ctx.getDrawable(R.drawable.ic_play_fill)!!.mutate()
    private val focusPause = ctx.getDrawable(R.drawable.ic_pause)!!.mutate()
    private val seekBack = ctx.getDrawable(R.drawable.ic_replay_10)!!.mutate()
    private val seekForward = ctx.getDrawable(R.drawable.ic_forward_30)!!.mutate()
    private val r = RectF()

    /** The pill with the rim; null when progress or a floater has focus. */
    var selected: Button? = Button.PLAY
        set(v) { if (v != field) { field = v; invalidate() } }
    var panelOpen = false
        set(v) { if (v != field) { field = v; invalidate() } }
    var paused = false
        set(v) { if (v != field) { field = v; invalidate() } }

    init { isFocusable = false }

    fun move(dir: Int): Boolean {
        val i = shown.indexOf(selected ?: Button.PLAY) + dir
        selected = shown.getOrNull(i) ?: return false
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val gap = st.px(GAP)
        left[0] = st.px(st.margin)
        left[1] = left[0] + widths[0] + gap
        left[2] = left[1] + widths[1] + gap
        left[4] = st.px(st.right) - widths[4]
        left[3] = left[4] - gap - widths[3]
        menuLeft[3] = (w - widths[3] - widths[4] - gap) / 2f
        menuLeft[4] = menuLeft[3] + widths[3] + gap
    }

    fun rowStart(button: Button): Float = menuLeft[shown.indexOf(button).coerceAtLeast(0)]

    override fun onDraw(c: Canvas) {
        if (st.minimal) {
            drawFocus(c)
            return
        }
        val top = st.px(BUTTON_TOP - TOP)
        val height = st.px(SIZE)
        val rad = height / 2
        for ((i, button) in shown.withIndex()) {
            val focus = button == selected
            val play = button == Button.PLAY
            r.set(left[i], top, left[i] + widths[i], top + height)
            if (focus) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = st.px(st.focusWidth + 4)
                paint.color = st.focusOuter
                c.drawRoundRect(r, rad, rad, paint)
            }
            paint.style = Paint.Style.FILL
            paint.color = if (play) st.primary else Style.SECONDARY
            c.drawRoundRect(r, rad, rad, paint)
            if (focus) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = st.px(st.focusWidth)
                paint.color = st.focusColor
                c.drawRoundRect(r, rad, rad, paint)
            }
            var cx = r.centerX()
            val text = if (play && !paused) pauseName else captions[i]
            if (play) {
                val d = if (paused) playIcon else pauseIcon
                val icon = st.px(22f)
                val x = cx - (label.measureText(text) + st.px(30f)) / 2f
                d.setBounds(x.toInt(), (r.centerY() - icon / 2).toInt(),
                    (x + icon).toInt(), (r.centerY() + icon / 2).toInt())
                d.draw(c)
                cx += st.px(15f)
            }
            label.color = if (play) st.ink else st.light
            c.drawText(text, cx, r.centerY() - (label.ascent() + label.descent()) / 2, label)
        }
    }

    private fun drawFocus(c: Canvas) {
        val top = st.px(BUTTON_TOP - TOP)
        val size = st.px(SIZE)
        val gap = st.px(GAP)
        if (selected == Button.TRACKS || selected == Button.OPTIONS) {
            for (i in 3..4) {
                val chosen = shown[i] == selected
                val lit = chosen && !panelOpen
                r.set(menuLeft[i], top, menuLeft[i] + widths[i], top + size)
                if (chosen) {
                    paint.style = Paint.Style.FILL
                    paint.color = if (lit) Style.LIT else Style.SECONDARY
                    c.drawRoundRect(r, size / 2, size / 2, paint)
                }
                label.color = if (lit) Style.LIT_INK else st.light
                c.drawText(captions[i], r.centerX(), r.centerY() - (label.ascent() + label.descent()) / 2, label)
            }
            return
        }
        val first = (width - 3 * size - 2 * gap) / 2
        for (i in 0..2) {
            val lit = shown[i] == selected
            val x = first + i * (size + gap)
            r.set(x, top, x + size, top + size)
            paint.style = Paint.Style.FILL
            paint.color = if (lit) Style.LIT else Style.SECONDARY
            c.drawRoundRect(r, size / 2, size / 2, paint)
            val icon = when (i) {
                0 -> seekBack
                1 -> if (paused) focusPlay else focusPause
                else -> seekForward
            }
            icon.setTint(if (lit) Style.LIT_INK else st.light)
            val inset = size * 0.22f
            icon.setBounds((r.left + inset).toInt(), (r.top + inset).toInt(),
                (r.right - inset).toInt(), (r.bottom - inset).toInt())
            icon.draw(c)
            if (lit) {
                label.color = st.light
                val text = if (i == 1 && !paused) pauseName else captions[i]
                c.drawText(text, r.centerX(), top - st.px(16f), label)
            }
        }
    }

    override fun hasOverlappingRendering() = false

    companion object {
        /** Canvas y of the view and of the control pills. */
        const val TOP = 884f
        const val HEIGHT = 124f
        const val BUTTON_TOP = 932f
        const val SIZE = 60f
        const val GAP = 16f
        /** How far title and progress move up while the bar shows (canvas px). */
        const val LIFT = 76f
    }
}

/** A dark panel of the design ("#101d39cc", radius 22) with a heading and a vertical list that scrolls with the focus. */
internal class MenuPanel(ctx: Context, private val st: Style) : LinearLayout(ctx) {
    private val heading = st.text(ctx, st.caption, Fonts.semibold, Style.DIM)
    private val scroll = ScrollView(ctx).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isSmoothScrollingEnabled = false
        isFocusable = false
    }
    val rows = LinearLayout(ctx).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        background = panelBackground(st)
        val p = st.ipx(PAD)
        setPadding(p, p, p, p)
        heading.setPadding(st.ipx(st.focusWidth + 24f), 0, 0, st.ipx(14f))
        addView(heading)
        scroll.addView(rows)
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun hasOverlappingRendering() = false

    /** Empties the list under [title] (rows are added by the caller). */
    fun reset(title: String) {
        heading.text = title
        rows.removeAllViews()
        scroll.scrollTo(0, 0)
    }

    /** A selectable row (✓ when [checked]); OK runs [pick]. */
    fun choice(label: String, checked: Boolean, pick: () -> Unit): Pill = Pill(context, st, label, primary = false).apply {
        this.checked = checked
        fixedWidth = ROW_WIDTH
        onClick = pick
        rows.addView(this)
    }

    /** A value that Left/Right (and OK) step through ("Grösse ‹ Mittel ›"): [step] moves it, [text] words it. */
    fun value(label: String, text: () -> String, step: (Int) -> Unit): ValueRow =
        ValueRow(context, st, label, text, step).also { rows.addView(it) }

    fun section(text: String) {
        rows.addView(st.text(context, st.caption, Fonts.semibold, Style.DIM).apply {
            this.text = text
            setPadding(st.ipx(st.focusWidth + 24f), st.ipx(22f), 0, st.ipx(10f))
        })
    }

    /** A dim line of explanation (wraps). */
    fun note(text: String) {
        rows.addView(TextView(context).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, st.px(st.caption))
            typeface = Fonts.regular
            setTextColor(Style.DIM)
            includeFontPadding = false
            isFocusable = false
            maxWidth = st.ipx(ROW_WIDTH - 48f)
            this.text = text
            setPadding(st.ipx(st.focusWidth + 24f), st.ipx(10f), st.ipx(24f), st.ipx(6f))
        })
    }

    /** At most [MAX_HEIGHT] tall (canvas px); longer lists scroll with the focus. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(st.ipx(MAX_HEIGHT), MeasureSpec.AT_MOST))
    }

    companion object {
        const val PAD = 28f
        const val ROW_WIDTH = 600f
        /** From below the breadcrumb (≈ 140) to [BOTTOM]. */
        const val MAX_HEIGHT = 692f
        /**
         * Canvas y of the list panels' lower edge (and Info's): above the progress row, whose bar (927 − LIFT = 851)
         * and total time run under the panel's right end, so both stay readable.
         */
        const val BOTTOM = 832f
        /** Canvas y of the card strips' lower edge (Kapitel, Folgen: margin to margin over title and progress). */
        const val STRIP_BOTTOM = 880f
    }
}

/**
 * A setting inside a panel: the label left, "‹ value ›" right. Left/Right step it ([step] gets -1/+1), OK steps
 * forward; [valueText] words the value (asked after each step, not per draw). Focus as the list rows (the design's
 * rim on a light veil).
 */
internal class ValueRow(
    ctx: Context, private val st: Style, private val label: String, private val valueText: () -> String,
    private val step: (Int) -> Unit,
) : View(ctx) {
    private val pad = st.px(st.focusWidth)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = st.px(st.body); typeface = Fonts.semibold; color = st.light }
    private val dim = Paint(text).apply { color = Style.DIM; typeface = Fonts.regular; textAlign = Paint.Align.RIGHT }
    /** The baseline below the row's centre (the paints' size is fixed: their metrics read once, not per draw). */
    private val baseOffset = text.fontMetrics.let { -(it.ascent + it.descent) / 2 }
    private val r = RectF()
    private var shown = "‹  ${valueText()}  ›"

    init {
        isFocusable = true
        isClickable = true
        setOnClickListener { change(1) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((st.px(MenuPanel.ROW_WIDTH) + 2 * pad).toInt(), (st.px(st.buttonHeight) + 2 * pad).toInt())

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> { change(-1); true }
        KeyEvent.KEYCODE_DPAD_RIGHT -> { change(1); true }
        else -> super.onKeyDown(keyCode, event)
    }

    private fun change(dir: Int) {
        step(dir)
        val v = "‹  ${valueText()}  ›"
        if (v != shown) { shown = v; invalidate() }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val focus = isFocused
        r.set(pad, pad, width - pad, height - pad)
        val rad = r.height() / 2
        if (st.minimal) {
            // Fokus: the focused row white with dark text, no rim.
            if (focus) { paint.style = Paint.Style.FILL; paint.color = Style.LIT; c.drawRoundRect(r, rad, rad, paint) }
            val base = r.centerY() + baseOffset
            text.color = if (focus) Style.LIT_INK else st.light
            c.drawText(label, r.left + st.px(64f), base, text)
            dim.color = if (focus) Style.LIT_INK else Style.DIM
            c.drawText(shown, r.right - st.px(28f), base, dim)
            return
        }
        if (focus) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth + 4)
            paint.color = st.focusOuter
            c.drawRoundRect(r, rad, rad, paint)
            paint.style = Paint.Style.FILL
            paint.color = 0x29FFFFFF
            c.drawRoundRect(r, rad, rad, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth)
            paint.color = st.focusColor
            c.drawRoundRect(r, rad, rad, paint)
        }
        val baseline = r.centerY() + baseOffset
        c.drawText(label, r.left + st.px(64f), baseline, text)
        dim.color = if (focus) st.light else Style.DIM
        c.drawText(shown, r.right - st.px(28f), baseline, dim)
    }
}

/** A picture card of a strip (a chapter, an episode): still, title, a second line, progress; the rim when focused. */
internal class MenuCard(ctx: Context, private val st: Style) : View(ctx) {
    var title = ""
    var line = ""
    /** 0..1 watched (a bar along the still's lower edge), negative = none. */
    var progress = -1f
    /** Marks the item that plays now. */
    var current = false
    var onClick: (() -> Unit)? = null
    /** Asked for its still once it is near the focus (the strip loads only those). */
    var image: String? = null
    var requested = false
    private var shader: BitmapShader? = null
    private val pad = st.px(st.focusWidth)
    private val imgW = st.px(CARD_W)
    private val imgH = st.px(CARD_H)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = st.px(st.body); typeface = Fonts.semibold; color = st.light }
    private val linePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = st.px(st.caption); typeface = Fonts.regular; color = Style.DIM }
    private val r = RectF()
    private var shownTitle: CharSequence = ""
    private var shownLine: CharSequence = ""
    private val now = t("player.episode.playing")
    private val nowWidth = linePaint.measureText(now) + st.px(24f)

    init {
        isFocusable = true
        isClickable = true
        setOnClickListener { onClick?.invoke() }
    }

    fun setBitmap(b: Bitmap?) {
        shader = b?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        invalidate()
    }

    /** Texts ellipsized once for the card's width (not per draw). */
    fun bind(title: String, line: String) {
        this.title = title
        this.line = line
        shownTitle = TextUtils.ellipsize(title, titlePaint, imgW - st.px(8f), TextUtils.TruncateAt.END)
        shownLine = TextUtils.ellipsize(line, linePaint, imgW - st.px(8f), TextUtils.TruncateAt.END)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension((imgW + 2 * pad).toInt(), (st.px(CARD_TOTAL_H) + 2 * pad).toInt())

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val rad = st.px(16f)
        r.set(pad, pad, pad + imgW, pad + imgH)
        if (isFocused) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth + 4)
            paint.color = st.focusOuter
            c.drawRoundRect(r, rad, rad, paint)
        }
        paint.style = Paint.Style.FILL
        val s = shader
        if (s != null) {
            // The still is decoded at exactly the card's size: no scaling, the shader starts at the card's corner.
            c.save()
            c.translate(pad, pad)
            // Opaque: the shader is drawn with the paint's alpha (the placeholder's was a faint one).
            paint.color = 0xFF000000.toInt()
            paint.shader = s
            c.drawRoundRect(0f, 0f, imgW, imgH, rad, rad, paint)
            paint.shader = null
            c.restore()
        } else {
            paint.color = 0x33FFFFFF
            c.drawRoundRect(r, rad, rad, paint)
        }
        if (progress > 0f) {
            val h = st.px(6f)
            paint.color = Style.TRACK
            c.drawRect(r.left + rad / 2, r.bottom - h - st.px(10f), r.right - rad / 2, r.bottom - st.px(10f), paint)
            paint.color = st.light
            c.drawRect(r.left + rad / 2, r.bottom - h - st.px(10f), r.left + rad / 2 + (r.width() - rad) * progress.coerceAtMost(1f),
                r.bottom - st.px(10f), paint)
        }
        if (current) {
            paint.color = st.badge
            r.set(pad + st.px(10f), pad + st.px(10f), pad + st.px(10f) + nowWidth, pad + st.px(42f))
            c.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
            linePaint.color = st.light
            c.drawText(now, r.left + st.px(12f), r.centerY() + linePaint.textSize * 0.35f, linePaint)
            linePaint.color = Style.DIM
        }
        if (isFocused) {
            r.set(pad, pad, pad + imgW, pad + imgH)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth)
            paint.color = st.focusColor
            c.drawRoundRect(r, rad, rad, paint)
            paint.style = Paint.Style.FILL
        }
        c.drawText(shownTitle, 0, shownTitle.length, pad + st.px(4f), pad + imgH + st.px(36f), titlePaint)
        c.drawText(shownLine, 0, shownLine.length, pad + st.px(4f), pad + imgH + st.px(66f), linePaint)
    }

    override fun hasOverlappingRendering() = false

    companion object {
        const val CARD_W = 288f
        const val CARD_H = 162f
        const val CARD_TOTAL_H = 238f
    }
}

/**
 * Kapitel and Folgen: a full-width panel above the bar with a heading and a row of [MenuCard]s that scrolls with the
 * focus. Stills load only for the cards near the focus ([near]).
 */
internal class CardStrip(ctx: Context, private val st: Style) : LinearLayout(ctx) {
    private val heading = st.text(ctx, st.caption, Fonts.semibold, Style.DIM)
    private val status = st.text(ctx, st.body, Fonts.regular, Style.DIM)
    private val scroll = HorizontalScrollView(ctx).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isSmoothScrollingEnabled = false
        isFocusable = false
        clipToPadding = false
    }
    val cards = LinearLayout(ctx).apply { orientation = HORIZONTAL }

    init {
        orientation = VERTICAL
        background = panelBackground(st)
        val p = st.ipx(MenuPanel.PAD)
        setPadding(p, p, p, p)
        heading.setPadding(st.ipx(st.focusWidth + 4f), 0, 0, st.ipx(14f))
        status.setPadding(st.ipx(st.focusWidth + 4f), st.ipx(12f), 0, st.ipx(12f))
        addView(heading)
        addView(status)
        scroll.addView(cards)
        addView(scroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun hasOverlappingRendering() = false

    /** Empties the row under [title]; [line] a status ("Folgen werden geladen …") until cards come. */
    fun reset(title: String, line: String = "") {
        heading.text = title
        status.text = line
        status.visibility = if (line.isEmpty()) GONE else VISIBLE
        cards.removeAllViews()
        scroll.scrollTo(0, 0)
    }

    fun add(card: MenuCard) {
        status.visibility = GONE
        cards.addView(card, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (cards.childCount > 0) leftMargin = st.ipx(GAP - 2 * st.focusWidth)
        })
    }

    /** The cards within [AHEAD] of index [i]: those load their stills. */
    fun near(i: Int, load: (MenuCard) -> Unit) {
        for (k in max(0, i - AHEAD) until minOf(cards.childCount, i + AHEAD + 1)) {
            val c = cards.getChildAt(k) as MenuCard
            if (!c.requested && c.image != null) { c.requested = true; load(c) }
        }
    }

    companion object {
        const val GAP = 24f
        /** Five and a half cards show; the stills of a screen's worth on each side of the focus load. */
        const val AHEAD = 6
    }
}

/** Info: label and value rows in a panel; not focusable (Back or Info closes it). */
internal class InfoPanel(ctx: Context, private val st: Style) : LinearLayout(ctx) {
    private val heading = st.text(ctx, st.caption, Fonts.semibold, Style.DIM)
    private val list = LinearLayout(ctx).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        background = panelBackground(st)
        val p = st.ipx(MenuPanel.PAD + 8f)
        setPadding(p, p, p, p)
        heading.setPadding(0, 0, 0, st.ipx(16f))
        addView(heading)
        addView(list)
    }

    override fun hasOverlappingRendering() = false

    fun show(title: String, rows: List<Pair<String, String>>) {
        heading.text = title
        // Same rows as before: only their texts change (a refresh while it is open).
        while (list.childCount > rows.size) list.removeViewAt(list.childCount - 1)
        while (list.childCount < rows.size) list.addView(row())
        rows.forEachIndexed { i, (k, v) ->
            val row = list.getChildAt(i) as LinearLayout
            (row.getChildAt(0) as TextView).text = k
            (row.getChildAt(1) as TextView).text = v
        }
    }

    private fun row() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        setPadding(0, st.ipx(6f), 0, st.ipx(6f))
        addView(st.text(context, st.caption, Fonts.semibold, Style.DIM).apply { gravity = Gravity.START },
            LayoutParams(st.ipx(LABEL_W), ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(st.text(context, st.caption, Fonts.regular).apply { setSingleLine(false); maxLines = 2; maxWidth = st.ipx(VALUE_W) },
            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    companion object {
        const val LABEL_W = 220f
        const val VALUE_W = 560f
    }
}

/**
 * Where the menu's panels sit in the overlay's root: a list panel's lower edge above the progress row, its right edge
 * on the right margin (the music queue's panel does the same); [fullWidth] (the card strips) from margin to margin,
 * their lower edge above the bar's labels.
 */
internal fun panelParams(st: Style, fullWidth: Boolean) = FrameLayout.LayoutParams(
    if (fullWidth) st.ipx(Style.CANVAS_W - 2 * st.margin) else ViewGroup.LayoutParams.WRAP_CONTENT,
    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or (if (fullWidth) Gravity.CENTER_HORIZONTAL else Gravity.END),
).apply {
    if (!fullWidth) rightMargin = st.ipx(st.margin)
    bottomMargin = st.ipx(Style.CANVAS_H - if (fullWidth) MenuPanel.STRIP_BOTTOM else MenuPanel.BOTTOM)
}
