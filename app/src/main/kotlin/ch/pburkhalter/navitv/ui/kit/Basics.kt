package ch.pburkhalter.navitv.ui.kit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.FairyAnchored
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.GlassCard
import ch.pburkhalter.navitv.ui.Glow
import ch.pburkhalter.navitv.ui.Sounds
import ch.pburkhalter.navitv.ui.Ui
import kotlin.math.ceil

/*
 * Building blocks every design's pages use (ui/kit, docs/designs.md; first drawn for Klar, docs/design.md, design
 * `Navi/Design/design-system/render.py`). Geometry is the design's: positions are px of its 1920 × 1080 canvas, scaled
 * once ([Theme.px]); texts are placed on their baselines like the SVG's; type sizes and colours come only from [Theme],
 * so nothing here names a design. Views draw themselves (no layout inside a card), have fixed sizes (a rebind never lays
 * out the page) and keep their drawing inside their bounds.
 */

/** Weights of the design (400, 600, 700) on the platform's sans-serif. */
fun weight(w: Int): Typeface = when {
    w >= 700 -> Fonts.bold
    w >= 600 -> Fonts.semibold
    w >= 500 -> Fonts.medium
    else -> Fonts.regular
}

fun textPaint(size: Float, color: Int, w: Int = 400, align: Paint.Align = Paint.Align.LEFT) =
    TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size
        typeface = weight(w)
        this.color = color
        textAlign = align
    }

fun fillPaint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

/** Room an item needs around its shape for the focus rim (px): the dark edge reaches (focus_width + 4) / 2 outside. */
fun rimPad(th: Theme): Int = ceil((th.focusWidth + th.px(4)) / 2 + 1).toInt()

/** How far the light seam's glow reaches beyond a control's shape, and how far its shadow lies below it (design px). */
private const val SEAM_SPREAD = 26f
private const val SEAM_DROP = 5f
/** The seam's shadow: the shadow colour at this alpha (a hint of depth on the light pages, not a dark band). */
private const val SEAM_SHADOW_ALPHA = 70

/** Room a control with the light seam needs around its shape ([FocusItem], `seam`): its glow and the shadow below. */
fun seamPad(th: Theme): Int = ceil(th.px(SEAM_SPREAD + SEAM_DROP) + 1).toInt()

/**
 * The design's width estimate of [s] at [size] px (render.py `text_width`, a conservative Arial approximation): the
 * design sizes its pills with it, so using it keeps their geometry whatever font draws the label.
 */
fun designWidth(s: String, size: Float): Float = s.sumOf { c ->
    when {
        Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> 1.0
        c in " il.,:;!|'`" -> 0.33
        c in "mwMW@%&" -> 0.98
        else -> 0.66
    }
}.toFloat() * size

/** [s] cut to [width] with "…" (the design ellipsizes card and list labels). */
fun fit(s: String, p: TextPaint, width: Float): String =
    if (width <= 0f || p.measureText(s) <= width) s else TextUtils.ellipsize(s, p, width, TextUtils.TruncateAt.END).toString()

/**
 * One label drawn with [paint], ellipsized ([fit]) only when its text or width changed: draw code runs on every
 * re-record (focus, rebind, scroll) and must not measure and allocate each time.
 */
class Fitted(val paint: TextPaint) {
    private var text = ""
    private var width = -1f
    private var out = ""

    fun of(s: String, w: Float): String {
        if (w != width || s != text) { text = s; width = w; out = fit(s, paint, w) }
        return out
    }

    /** The paint's size changed: the next [of] cuts anew. */
    fun reset() { width = -1f }
}

/**
 * Where lists, grids and the guide end (design px): above the TV's overscan band (the bottom 5 %), so nothing focusable
 * sits where a TV may cut it off.
 */
private const val TV_BOTTOM_INSET = 0.05f
const val CONTENT_BOTTOM = 1080f * (1f - TV_BOTTOM_INSET)

/**
 * The view height (screen px, the rim's room above and below included) of a list or grid whose first row's shape starts
 * at [top] (screen px), rows [cellH] high and [pitch] apart: only whole rows that end above [CONTENT_BOTTOM] (the design
 * shows no cut rows; the rest scrolls in with the focus).
 */
fun rowsHeight(th: Theme, top: Float, cellH: Float, pitch: Float): Float {
    val n = maxOf(1, ((th.px(CONTENT_BOTTOM) - top - cellH) / pitch).toInt() + 1)
    return (n - 1) * pitch + cellH + 2 * rimPad(th)
}

/** A recycling row or grid ([RecyclingRow], [RecyclingGrid]): fixed cells rebound by index, the focus moves by index. */
interface Recycling {
    val count: Int
    val focusIndex: Int

    /** The cell showing [index], if it exists now. */
    fun cellFor(index: Int): View?

    /** Focuses [index]; before the cells exist the request waits for them. */
    fun focusCurrent(index: Int = focusIndex): Boolean

    /** Binds the cells again (their data, or their pictures after [dropPicturesUnder]). */
    fun rebind()

    /**
     * Makes the first item the current one and scrolls back to it, without the focus
     * ([ch.pburkhalter.navitv.ui.stack.StackPage.backToTop]).
     */
    fun toStart()

    /**
     * Runs [action] once, the next time [count] goes from 0 to more (its items came after the view showed: the page's
     * first focus waits for them, [ch.pburkhalter.navitv.ui.stack.StackPage.claimFocus]). A later call replaces an action that has not run.
     */
    fun whenFilled(action: () -> Unit)

    /** The current cell can take the focus now (bound, laid out with a size: Android refuses zero-sized views). */
    fun ready(): Boolean = cellFor(focusIndex)?.let { it.isLaidOut && it.width > 0 } == true
}

/**
 * Focuses [r]'s current cell once it is [Recycling.ready] (a new row or grid places its cells a frame or two after its
 * first layout), as long as [still] holds; after [tries] frames it asks anyway (the row then waits for its layout).
 */
internal fun focusLater(r: Recycling, tries: Int = 12, still: () -> Boolean) {
    (r as View).postDelayed({
        if (!still()) return@postDelayed
        if (r.ready() || tries == 0) r.focusCurrent() else focusLater(r, tries - 1, still)
    }, 16)
}

/** The design's word wrap (render.py `wrapped`): at most [max] lines, the rest joins the last one, each line ellipsized. */
fun wrap(s: String, p: TextPaint, width: Float, max: Int): List<String> {
    if (max <= 1) return listOf(fit(s, p, width))
    val lines = ArrayList<String>()
    var line = ""
    for (word in s.split(' ').filter { it.isNotEmpty() }) {
        val cand = if (line.isEmpty()) word else "$line $word"
        if (line.isNotEmpty() && p.measureText(cand) > width) { lines += line; line = word } else line = cand
    }
    if (line.isNotEmpty()) lines += line
    val out = if (lines.size <= max) lines else lines.take(max - 1) + lines.drop(max - 1).joinToString(" ")
    return out.map { fit(it, p, width) }
}

/**
 * Text on its baseline: one line ellipsized to the view's width (or up to [maxLines] wrapped lines, [lineHeight] apart,
 * like the design's descriptions). Left, centre or right aligned by the paint. Setting the same text again costs
 * nothing; another text redraws only this view.
 */
@SuppressLint("ViewConstructor")
class BaselineText(ctx: Context, val paint: TextPaint, private val maxLines: Int = 1, val lineHeight: Float = paint.textSize * 1.35f) : View(ctx) {
    var text: String = ""
        set(v) { if (v == field) return; field = v; linesFor = -1; invalidate() }
    private var lines: List<String> = emptyList()
    private var linesFor = -1

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** The paint's metrics, read into one object again only when its size changed (onDraw allocates nothing). */
    private val metrics = Paint.FontMetrics()
    private var metricsFor = -1f

    private fun metrics(): Paint.FontMetrics {
        if (metricsFor != paint.textSize) { paint.getFontMetrics(metrics); metricsFor = paint.textSize }
        return metrics
    }

    /** The view's height for its lines. */
    val boxHeight: Int get() = metrics().let { ceil(-it.ascent + it.descent + (maxLines - 1) * lineHeight).toInt() + 1 }

    /** Distance from the view's top to the first baseline. */
    val ascent: Float get() = -metrics().ascent

    override fun onDraw(canvas: Canvas) {
        if (text.isEmpty()) return
        if (linesFor != width) { lines = wrap(text, paint, width.toFloat(), maxLines); linesFor = width }
        val x = when (paint.textAlign) { Paint.Align.RIGHT -> width.toFloat(); Paint.Align.CENTER -> width / 2f; else -> 0f }
        lines.forEachIndexed { i, l -> canvas.drawText(l, x, ascent + i * lineHeight, paint) }
    }

    override fun hasOverlappingRendering() = false
}

/**
 * A page layer that places its children at absolute design positions (px, already scaled). Fixed sizes: a child's
 * rebind never lays out its siblings.
 */
@SuppressLint("ViewConstructor")
open class FixedLayer(ctx: Context) : FrameLayout(ctx) {
    override fun hasOverlappingRendering() = false

    fun <V : View> put(v: V, x: Float, y: Float, w: Float, h: Float): V {
        addView(v, LayoutParams(w.toInt(), h.toInt()).apply { leftMargin = x.toInt(); topMargin = y.toInt() })
        return v
    }

    /**
     * Places content below the page's own controls. Height comes from the parent and leaves room for TV overscan.
     * A child with a preferred height (such as a whole-row grid) can wrap within the same bounds.
     */
    internal fun putTvContent(view: View, top: Float, left: Float = 0f, width: Int = LayoutParams.MATCH_PARENT,
                              height: Int = LayoutParams.MATCH_PARENT) {
        addView(view, TvContentParams(width, height).apply {
            leftMargin = left.toInt()
            topMargin = top.toInt()
        })
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val safeInset = ceil((MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom)
            .coerceAtLeast(0) * TV_BOTTOM_INSET).toInt()
        for (i in 0 until childCount) {
            val params = getChildAt(i).layoutParams as? TvContentParams ?: continue
            params.bottomMargin = safeInset
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private class TvContentParams(width: Int, height: Int) : LayoutParams(width, height)

    /** A focusable item whose shape is at x, y, w × h (its view is larger by the rim's room). */
    fun <V : FocusItem> item(v: V, x: Float, y: Float, w: Float, h: Float): V = put(v, x - v.pad, y - v.pad, w + 2 * v.pad, h + 2 * v.pad)

    /** A text whose first baseline is at [baseline]; [x] is its left edge (right edge when right-aligned, centre when centred). */
    fun text(paint: TextPaint, x: Float, baseline: Float, width: Float, maxLines: Int = 1, text: String = ""): BaselineText {
        val t = BaselineText(context, paint, maxLines)
        t.text = text
        val left = when (paint.textAlign) { Paint.Align.RIGHT -> x - width; Paint.Align.CENTER -> x - width / 2; else -> x }
        return put(t, left, baseline - t.ascent, width, t.boxHeight.toFloat())
    }

    /** Moves an item's shape to [x], [y] (same size). */
    fun move(v: FocusItem, x: Float, y: Float) {
        val lp = v.layoutParams as LayoutParams
        val l = (x - v.pad).toInt()
        val t = (y - v.pad).toInt()
        if (lp.leftMargin != l || lp.topMargin != t) { lp.leftMargin = l; lp.topMargin = t; v.layoutParams = lp }
    }

    /** Changes an item's shape width (a button whose label changed). */
    fun resize(v: FocusItem, w: Float) {
        val lp = v.layoutParams as LayoutParams
        val ww = (w + 2 * v.pad).toInt()
        if (lp.width != ww) { lp.width = ww; v.layoutParams = lp }
    }

    /** Moves any child's view (a text's box, a grid with its rim's room) to [top], same x and size. */
    fun moveY(v: View, top: Float) {
        val lp = v.layoutParams as LayoutParams
        if (lp.topMargin != top.toInt()) { lp.topMargin = top.toInt(); v.layoutParams = lp }
    }
}

/**
 * A [FixedLayer] taller than the screen that scrolls up and down as a whole ([to]): Zuhause's Übersicht, whose
 * favourites, scenes and rooms do not fit one screen. Nothing of it draws below [clipBottom] (screen px: the next row
 * peeks in as a sliver, its texts stay below the line), and scrolled nothing above [clipTop], so the page's title line
 * stays clear; at the top it clips nothing there (a control's glow reaches above that line). The page says where to
 * scroll for the focus; the focus search, [Ui.layoutPos] (the fairy) and the pointer include the scroll.
 */
@SuppressLint("ViewConstructor")
open class ScrollLayer(
    ctx: Context, private val clipTop: Float, private val clipBottom: Float, edgeFade: Float = 0f, private val fadeTop: Float = edgeFade, private val fadeBottom: Float = edgeFade,
) : FixedLayer(ctx) {
    private val edgeShader = LinearGradient(0f, 0f, 0f, 1f, 0, -1, Shader.TileMode.CLAMP)
    private val edgeMatrix = Matrix()
    private val edgePaint = Paint().apply {
        shader = edgeShader
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private var anim: ValueAnimator? = null
    /** Where it rests (the end of a scroll under way). */
    private var target = 0

    /** Scrolls to [y] (screen px): animated like the lists (180 ms), or at once. */
    fun to(y: Int, animate: Boolean) {
        if (y == target && (anim != null || scrollY == y)) return
        target = y
        anim?.cancel()
        anim = null
        if (!animate || scrollY == y) { scrollTo(0, y); return }
        anim = ValueAnimator.ofInt(scrollY, y).setDuration(180).apply {
            interpolator = GlassCard.DECEL
            addUpdateListener { scrollTo(0, it.animatedValue as Int) }
            start()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val top = if (scrollY == 0) 0f else scrollY + clipTop
        val bottom = scrollY + minOf(clipBottom, height.toFloat())
        val cutTop = fadeTop > 0f && scrollY != 0 && cutAt(top)
        val cutBottom = fadeBottom > 0f && cutAt(bottom)
        val first = if (cutTop) top + fadeTop else top
        val last = if (cutBottom) bottom - fadeBottom else bottom
        canvas.save()
        canvas.clipRect(0f, first, width.toFloat(), last)
        super.dispatchDraw(canvas)
        canvas.restore()
        if (cutTop) drawEdge(canvas, top, first, true)
        if (cutBottom) drawEdge(canvas, last, bottom, false)
    }

    /** Edges only fade when content passes through them. Fully visible rows and buttons stay opaque. */
    private fun cutAt(y: Float): Boolean {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility == VISIBLE && child.top < y && child.bottom > y) return true
        }
        return false
    }

    /** Composite only the narrow clipped strip offscreen, leaving the full body and header on their normal layers. */
    private fun drawEdge(canvas: Canvas, top: Float, bottom: Float, atTop: Boolean) {
        canvas.save()
        canvas.clipRect(0f, top, width.toFloat(), bottom)
        canvas.saveLayer(0f, top, width.toFloat(), bottom, null)
        super.dispatchDraw(canvas)
        edgeMatrix.setScale(1f, if (atTop) bottom - top else top - bottom)
        edgeMatrix.postTranslate(0f, if (atTop) top else bottom)
        edgeShader.setLocalMatrix(edgeMatrix)
        canvas.drawRect(0f, top, width.toFloat(), bottom, edgePaint)
        canvas.restore()
        canvas.restore()
    }
}

/**
 * Base of every focusable element of the design: its shape (box) inside the view, the room around it for the focus.
 * Focus on cards, pictures and rows (DESIGN.md): a 4 px light rim with a dark outer edge around exactly the element OK
 * activates, drawn by the element itself (no blur, no scale): like the design's SVG, the dark edge (focus_width + 4,
 * centred on the shape's edge) is drawn before the fill, the light rim after it, so filled pills show only the outer
 * dark line and pictures a thin dark line inside too.
 *
 * Controls ([seam]: buttons, pills, tabs, „‹ Zurück“, the header's tools) show the focus as a light seam instead (owner
 * 2026-11-25, „Lichtsaum“): a light fill under the label, a 2 px light line around the shape, a soft glow around it and
 * a faint shadow below. Glow and shadow are [Glow]'s baked 9-slices (no blur at draw time), inside the view's larger
 * [pad]; the focused control is lifted above its neighbours (Z), so their fills never cover its glow. Spatial navigation
 * sees only the shape ([getFocusedRect]), whatever the room around it. A focus change redraws only this view.
 */
@SuppressLint("ViewConstructor")
abstract class FocusItem(ctx: Context, protected val th: Theme, private val seam: Boolean = false) : View(ctx), FairyAnchored {
    /** Room around the shape for the rim or the seam (px). */
    val pad: Int = if (seam) seamPad(th) else rimPad(th)
    var radius = th.cardRadius
    var onClick: (() -> Unit)? = null
    /**
     * A long OK (owner 2026-11-29, D1: the confirm key held [LONG_PRESS_MS]; the remote's OK, Enter held on a keyboard):
     * the options of what the item shows. A shorter press stays [onClick]. Null: OK held is a short OK.
     */
    var onLongPress: (() -> Unit)? = null
    /** The confirm key went down on this item and is still held ([onLongPress]). */
    private var held = false
    /** The long press ran: its key's release is no click. */
    private var longRan = false
    private val longPress = Runnable {
        if (!held) return@Runnable
        longRan = true
        Sounds.play("select")
        onLongPress?.invoke()
    }
    /** What the item shows (an item, a genre, a device); the page's own. */
    var payload: Any? = null
    /** The picture being loaded for [payload] ([loadPicture]); dropped when the item shows something else. */
    internal var request: Images.Request? = null
    /** Where the fairy sits: a point of the shape (fractions) and her scale there. */
    var fairyX = 0.94f
    var fairyY = 0.04f
    var fairyScale = 0.5f
    protected val box = RectF()
    private val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.focusWidth + th.px(4); color = th.focusOuter }
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.focusWidth; color = th.focusColor }
    // The light seam (only for [seam]): glow reach and shadow offset, the fill under the label, the 2 px line.
    private val spread = th.px(SEAM_SPREAD).toInt()
    private val drop = th.px(SEAM_DROP)
    private val lift = fillPaint(th.focusLift)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(2f); color = th.focusColor }
    private val seamBox = RectF()

    init {
        isFocusable = true
        isClickable = true
        defaultFocusHighlightEnabled = false
        setOnClickListener { Sounds.play("select"); onClick?.invoke() }
        // Lifted when focused (Z) for the drawing order only: no outline, so no platform shadow.
        if (seam) outlineProvider = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        box.set(pad.toFloat(), pad.toFloat(), (w - pad).toFloat(), (h - pad).toFloat())
        sized()
        // The seam's glow and shadow for this radius are baked on a worker before the first focus needs them.
        if (seam) { Glow.prewarm(radius, spread, th.focusGlow); Glow.prewarm(radius, spread, th.focusShadow) }
    }

    /** The shape got its size (gradients, cached text). */
    protected open fun sized() {}

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (seam) translationZ = if (gainFocus) 1f else 0f
        if (!gainFocus) { held = false; removeCallbacks(longPress) }
        invalidate()
    }

    /** With [onLongPress]: OK starts its timer (the key's repeats are swallowed); else the platform's own handling. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (onLongPress == null || !confirm(keyCode)) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) {
            held = true
            longRan = false
            postDelayed(longPress, LONG_PRESS_MS)
        }
        return true
    }

    /** Released before the long press ran: a click (OK); after it: nothing more. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (onLongPress == null || !confirm(keyCode) || !held) return super.onKeyUp(keyCode, event)
        held = false
        removeCallbacks(longPress)
        if (!longRan && !event.isCanceled) performClick()
        longRan = false
        return true
    }

    /** The shape, not the view with its room around it: the D-pad's geometry is the same for rim and seam. */
    override fun getFocusedRect(r: android.graphics.Rect) {
        r.set(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        drawUnder(canvas, box)
        if (f && seam) {
            seamBox.set(box)
            seamBox.offset(0f, drop)
            Glow.draw(canvas, seamBox, radius, spread, th.focusShadow, this, SEAM_SHADOW_ALPHA)
            // Twice: the baked glow alone is a faint ring; the seam wants the rendering's brighter, wider halo.
            Glow.draw(canvas, box, radius, spread, th.focusGlow, this)
            Glow.draw(canvas, box, radius, spread, th.focusGlow, this)
            canvas.drawRoundRect(box, radius, radius, lift)
        } else if (f) rimOuter(canvas, box, radius)
        drawOver(canvas, box, f)
        if (f && seam) {
            // Just outside the shape, like the rendering's 2 px light line.
            seamBox.set(box)
            seamBox.inset(-line.strokeWidth / 2, -line.strokeWidth / 2)
            val rr = radius + line.strokeWidth / 2
            canvas.drawRoundRect(seamBox, rr, rr, line)
        } else if (f) rimInner(canvas, box, radius)
    }

    /** The rim's dark outer edge around [r] (drawn before the fill). */
    protected fun rimOuter(canvas: Canvas, r: RectF, rad: Float) = canvas.drawRoundRect(r, rad, rad, outer)

    /** The rim's light line around [r] (drawn last). */
    protected fun rimInner(canvas: Canvas, r: RectF, rad: Float) = canvas.drawRoundRect(r, rad, rad, inner)

    /** Below the dark edge: pictures. */
    protected open fun drawUnder(canvas: Canvas, r: RectF) {}

    /** Above it: fills, shades, texts. */
    protected abstract fun drawOver(canvas: Canvas, r: RectF, focused: Boolean)

    override fun fairyAnchor(pos: IntArray, out: FloatArray) {
        Ui.layoutPos(this, pos)
        out[0] = pos[0] + box.left + box.width() * fairyX
        out[1] = pos[1] + box.top + box.height() * fairyY
        out[2] = fairyScale
    }

    override fun hasOverlappingRendering() = false
}

/** How long OK is held for an item's options ([FocusItem.onLongPress]; owner 2026-11-29: at least 500 ms). */
const val LONG_PRESS_MS = 500L

/** The keys a view takes as OK (the platform's own confirm keys: the remote's OK, Enter, Space). */
private fun confirm(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
    code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_SPACE

/**
 * Loads [url] (cropped to [w] × [h]) for what the item shows now ([FocusItem.payload]) and hands it to [set]; the item's
 * previous request is dropped first, so a recycled cell never waits for, or fetches, the picture of an item that
 * scrolled away. [set] gets null at once (no old picture under a new title).
 */
internal fun FocusItem.loadPicture(url: String?, w: Int, h: Int, set: (Bitmap?) -> Unit) {
    request?.cancel()
    request = null
    set(null)
    url ?: return
    val p = payload
    request = Images.load(url, w, h) { b -> if (payload === p) { request = null; set(b) } }
}

/**
 * A view that keeps pictures of its own (a card's, a row's thumbnail, a console's render, a tile's stills):
 * [dropPicturesUnder] lets it drop them, so the walk names no design's classes.
 */
interface HoldsPictures {
    /** Lets its pictures go (their HARDWARE bitmaps); it loads them again when it is bound or shown anew. */
    fun dropPicture()
}

/**
 * Drops the pictures of every item under [v] (a view that left the pool for good, a spare, a trim: its HARDWARE bitmaps
 * can go). A view that shows again loads them anew ([ch.pburkhalter.navitv.ui.stack.StackPage.restorePictures]). A view
 * that [HoldsPictures] drops its own and is not walked further.
 */
internal fun dropPicturesUnder(v: View) {
    if (v is FocusItem) { v.request?.cancel(); v.request = null }
    when (v) {
        is HoldsPictures -> v.dropPicture()
        is ViewGroup -> for (i in 0 until v.childCount) dropPicturesUnder(v.getChildAt(i))
    }
}

/** Rebinds every recycling row and grid under [v] (their cells load their pictures again). */
internal fun rebindUnder(v: View) {
    if (v is Recycling) { v.rebind(); return }
    if (v is ViewGroup) for (i in 0 until v.childCount) rebindUnder(v.getChildAt(i))
}

/** Runs [onKey] for D-pad keys pressed on [v] (true = handled): explicit focus paths where geometry would guess. */
fun keys(v: View, onKey: (Int) -> Boolean) = v.setOnKeyListener { _, code, ev -> ev.action == KeyEvent.ACTION_DOWN && onKey(code) }
