package ch.pburkhalter.navitv.ui.subpages.wizard

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.view.View
import ch.pburkhalter.navitv.ui.Colors
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.kit.fit

/**
 * The wizard's rail (drafts e1–e16): every step by name in a line, ✓ done, a dashed ring skipped or not needed (with
 * the reason under its name), the current one in the [accent], „nötig“ under a required step that is not done yet.
 * Everything a frame draws is computed in [set] (texts fitted once), nothing is allocated in [onDraw].
 */
class StepRail(ctx: Context, private val accent: Int) : View(ctx) {
    private var names: List<String> = emptyList()
    private var fitted: Array<String> = emptyArray()
    private var subs: Array<String> = emptyArray()
    private var numbers: Array<String> = emptyArray()
    private var states: Array<StepState> = emptyArray()
    private var required: BooleanArray = BooleanArray(0)
    private var current = 0
    private var needWord = ""

    private val labelP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(ctx, 9f); typeface = Fonts.regular; textAlign = Paint.Align.CENTER }
    private val subP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(ctx, 7f); typeface = Fonts.regular; textAlign = Paint.Align.CENTER }
    private val numP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = sp(ctx, 7f); typeface = Fonts.medium; textAlign = Paint.Align.CENTER }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f.dp }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f.dp }
    private val dashed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1f.dp; color = 0x80FFFFFF.toInt()
        pathEffect = DashPathEffect(floatArrayOf(3f.dp, 2.5f.dp), 0f)
    }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.4f.dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        color = 0xFF0E1A30.toInt()
    }
    private val check = Path()
    private val r = 7.5f.dp

    init { isFocusable = false }

    override fun hasOverlappingRendering() = false

    /** The rail as it stands: the steps' [names] and [states], the [current] one, the [required] ones; [subOf] the line under a skipped one. */
    fun set(names: List<String>, states: List<StepState>, current: Int, required: List<Boolean>, need: String, subOf: (StepState) -> String) {
        this.names = names
        this.states = states.toTypedArray()
        this.required = required.toBooleanArray()
        this.current = current
        needWord = need
        numbers = Array(names.size) { "${it + 1}" }
        subs = Array(names.size) { i ->
            when {
                states[i] == StepState.SKIPPED || states[i] == StepState.NOT_NEEDED -> subOf(states[i])
                required[i] && states[i] != StepState.DONE -> need
                else -> ""
            }
        }
        refit()
        invalidate()
    }

    private fun refit() {
        val n = names.size
        if (n == 0 || width == 0) { fitted = names.toTypedArray(); return }
        val cell = width / n.toFloat() - 6.dp
        fitted = Array(n) { fit(names[it], labelP, cell) }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = refit()

    override fun onDraw(canvas: Canvas) {
        val n = names.size
        if (n == 0) return
        val cell = width / n.toFloat()
        val cy = r + 3.dp
        for (i in 0 until n - 1) {
            val x0 = cell * (i + 0.5f) + r
            val x1 = cell * (i + 1.5f) - r
            line.color = if (i < current) 0x8CFFFFFF.toInt() else 0x33FFFFFF
            canvas.drawLine(x0, cy, x1, cy, line)
        }
        for (i in 0 until n) {
            val cx = cell * (i + 0.5f)
            val st = states.getOrElse(i) { StepState.OPEN }
            when {
                i == current -> {
                    halo.color = (accent and 0xFFFFFF) or 0x33000000
                    canvas.drawCircle(cx, cy, r + 3.dp, halo)
                    ring.color = accent; ring.strokeWidth = 1.5f.dp
                    canvas.drawCircle(cx, cy, r, ring)
                    numP.color = accent
                    canvas.drawText(numbers[i], cx, cy - (numP.ascent() + numP.descent()) / 2, numP)
                }
                st == StepState.DONE -> {
                    disc.color = 0xFFF2F3F5.toInt()
                    canvas.drawCircle(cx, cy, r, disc)
                    check.reset()
                    check.moveTo(cx - r * 0.4f, cy + r * 0.02f); check.lineTo(cx - r * 0.1f, cy + r * 0.32f); check.lineTo(cx + r * 0.42f, cy - r * 0.3f)
                    canvas.drawPath(check, tick)
                }
                st == StepState.SKIPPED || st == StepState.NOT_NEEDED -> {
                    canvas.drawCircle(cx, cy, r, dashed)
                    numP.color = 0x99FFFFFF.toInt()
                    canvas.drawText("–", cx, cy - (numP.ascent() + numP.descent()) / 2, numP)
                }
                else -> {
                    ring.color = 0x66FFFFFF; ring.strokeWidth = 1f.dp
                    canvas.drawCircle(cx, cy, r, ring)
                    numP.color = 0xB3FFFFFF.toInt()
                    canvas.drawText(numbers[i], cx, cy - (numP.ascent() + numP.descent()) / 2, numP)
                }
            }
            labelP.color = when {
                i == current -> Colors.TEXT
                st == StepState.DONE -> 0xE6FFFFFF.toInt()
                st == StepState.SKIPPED || st == StepState.NOT_NEEDED -> 0x80FFFFFF.toInt()
                else -> 0xA6FFFFFF.toInt()
            }
            labelP.typeface = if (i == current) Fonts.semibold else Fonts.regular
            val ly = cy + r + 15.dp
            canvas.drawText(fitted.getOrElse(i) { "" }, cx, ly, labelP)
            val sub = subs.getOrElse(i) { "" }
            if (sub.isNotEmpty()) {
                subP.color = if (sub == needWord) accent else 0x80FFFFFF.toInt()
                canvas.drawText(sub, cx, ly + 11.dp, subP)
            }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 50.dp)
}

/**
 * A plain remote (drafts e3, e5): the D-pad, the key Navi listens for lit in the [accent] with rings around it while
 * [listening]. Drawn from shapes made in [onSizeChanged]; no animation (a frame only when its state changes).
 */
class RemoteArt(ctx: Context, private val accent: Int) : View(ctx) {
    var listening = true
        set(v) { if (field != v) { field = v; invalidate() } }
    private val body = RectF()
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f.dp; color = 0x66FFFFFF }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14FFFFFF }
    private val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF }
    private val lit = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f.dp }
    private val house = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0E1A30.toInt() }
    private val housePath = Path()

    init { isFocusable = false }

    override fun hasOverlappingRendering() = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val bw = minOf(w * 0.9f, h * 0.36f)
        body.set((w - bw) / 2, 2f.dp, (w + bw) / 2, h - 2f.dp)
        val kx = w / 2f
        val ky = body.top + body.height() * 0.55f
        val s = bw * 0.07f
        housePath.reset()
        housePath.moveTo(kx, ky - s); housePath.lineTo(kx + s, ky - s * 0.1f); housePath.lineTo(kx + s * 0.7f, ky - s * 0.1f)
        housePath.lineTo(kx + s * 0.7f, ky + s * 0.8f); housePath.lineTo(kx - s * 0.7f, ky + s * 0.8f)
        housePath.lineTo(kx - s * 0.7f, ky - s * 0.1f); housePath.lineTo(kx - s, ky - s * 0.1f); housePath.close()
    }

    override fun onDraw(canvas: Canvas) {
        val w = body.width()
        val cx = width / 2f
        canvas.drawRoundRect(body, w / 2, w / 2, fill)
        canvas.drawRoundRect(body, w / 2, w / 2, outline)
        canvas.drawCircle(cx, body.top + body.height() * 0.1f, w * 0.05f, soft)
        val dy = body.top + body.height() * 0.32f
        canvas.drawCircle(cx, dy, w * 0.36f, fill)
        canvas.drawCircle(cx, dy, w * 0.36f, outline)
        canvas.drawCircle(cx, dy, w * 0.16f, soft)
        val ky = body.top + body.height() * 0.55f
        if (listening) {
            ringP.color = (accent and 0xFFFFFF) or 0x88000000.toInt()
            canvas.drawCircle(cx, ky, w * 0.26f, ringP)
            ringP.color = (accent and 0xFFFFFF) or 0x44000000
            canvas.drawCircle(cx, ky, w * 0.38f, ringP)
        }
        lit.color = accent
        canvas.drawCircle(cx, ky, w * 0.15f, lit)
        canvas.drawPath(housePath, house)
        for (row in 0..1) for (col in -1..1) {
            canvas.drawCircle(cx + col * w * 0.24f, body.top + body.height() * (0.72f + row * 0.1f), w * 0.07f, soft)
        }
        canvas.drawRoundRect(cx - w * 0.16f, body.bottom - body.height() * 0.08f, cx + w * 0.16f, body.bottom - body.height() * 0.08f + 3.dp, 2f.dp, 2f.dp, soft)
    }
}
