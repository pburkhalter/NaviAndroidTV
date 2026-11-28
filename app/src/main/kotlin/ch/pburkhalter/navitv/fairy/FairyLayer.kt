package ch.pburkhalter.navitv.fairy

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import ch.pburkhalter.navitv.ui.Fonts
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.ui.Ui
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One retained sprite: records its bitmap draw once; afterwards only RenderNode properties change. */
@SuppressLint("ViewConstructor")
private class SpriteView(ctx: Context, val bmp: Bitmap, private val paint: Paint) : View(ctx) {
    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun hasOverlappingRendering() = false
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(bmp.width, bmp.height)
    override fun onDraw(canvas: Canvas) = canvas.drawBitmap(bmp, 0f, 0f, paint)

    /** Puts the pivot at world position (x, y). Setters early-out when a value is unchanged. */
    fun place(x: Float, y: Float, sx: Float, sy: Float, rot: Float, a: Float) {
        translationX = x - pivotX
        translationY = y - pivotY
        scaleX = sx
        scaleY = sy
        rotation = rot
        alpha = a
    }
}

/** Speech bubble next to the fairy. Re-records only when its text changes; moves by translation. */
@SuppressLint("ViewConstructor")
private class Bubble(ctx: Context) : View(ctx) {
    private val d = Ui.density
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        typeface = Fonts.medium
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, ctx.resources.displayMetrics)
    }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE0121630.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = 0x66C8DCFF }
    private var layout: StaticLayout? = null
    private val pad = 14f * d

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        alpha = 0f
    }

    fun setText(t: String) {
        val maxW = (360 * d).toInt()
        val w = minOf(maxW, text.measureText(t).toInt() + 1)
        layout = StaticLayout.Builder.obtain(t, 0, t.length, text, w).setMaxLines(3)
            .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        contentDescription = t
        requestLayout()
        invalidate()
    }

    override fun hasOverlappingRendering() = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val l = layout
        if (l == null) { setMeasuredDimension(0, 0); return }
        var w = 0f
        for (i in 0 until l.lineCount) w = maxOf(w, l.getLineWidth(i))
        setMeasuredDimension((w + 2 * pad).toInt() + 1, (l.height + 2 * pad).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        val r = 16f * d
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, bg)
        canvas.drawRoundRect(0.6f * d, 0.6f * d, width - 0.6f * d, height - 0.6f * d, r, r, border)
        canvas.save()
        canvas.translate(pad, pad)
        l.draw(canvas)
        canvas.restore()
    }
}

/**
 * The fairy: a glowing light with four wings and a trail of sparkles, flying to whatever has focus.
 *
 * Game-loop rules that keep it cheap on the 4x A53 box:
 * - Every part is a retained sprite view; a frame only sets RenderNode properties (no display-list re-recording,
 *   no allocations). HWUI then damages only the small moved rectangles, and EGL partial update repaints only those.
 * - Motion: critically damped spring (SmoothDamp) to a target, arc on long flights, wander from incommensurate sines.
 * - Particles live in fixed float arrays (struct of arrays) with an xorshift RNG.
 * - Adaptive frame rate: 50 fps only while flying or doing a trick, 25 fps while hovering. Each frame also costs
 *   SurfaceFlinger a GPU composition of the 1080p graphics plane, so fewer frames is the biggest saving.
 * - Idle: after [BORED_MS] without input she gets bored and does a trick every few seconds; after [AWAY_MS] she
 *   shrinks where she is behind the UI, rising a little, flashes like a shooting star and is gone; the loop stops
 *   (zero cost, nothing frozen on screen). Any key brings her back, flying in from the side.
 * - While Start loads ([held]) she waits outside the picture with her loop stopped, so her frames never compete with
 *   the first cards; then she flies in from the side.
 */
class FairyLayer(ctx: Context) : ViewGroup(ctx), Choreographer.FrameCallback {

    /** Fills out = [x, y, scale] for the focused view; returns false to fall back to the home position. */
    var anchorResolver: ((View, FloatArray) -> Boolean)? = null
    /** Shown (Einstellungen → Aussehen → Fee zeigen): the first switch-on bakes her sprites ([bake]). */
    var fairyOn = false
        set(v) { field = v; visibility = if (v) VISIBLE else INVISIBLE; if (v) { bake(); wake() } else stop() }
    /** 1 = lively, lower = calmer (less wander and fewer sparkles). */
    var liveliness = 1f
    /** Idle times (config fairy.boredAfter / fairy.awayAfter, seconds): tricks, then leaving. */
    var boredMs = BORED_MS
    var awayMs = AWAY_MS
    /** Events for sounds: "fairy_out" (vanished), "fairy_in" (back after being gone). */
    var onEvent: ((String) -> Unit)? = null
    /**
     * Start is still loading (owner 2026-11-28: she lagged while the cards came in): she is gone, her loop does not run
     * and nothing brings her (keys, focus, messages wait). Released, she flies in from the side to where she belongs.
     */
    var held = false
        set(v) {
            if (v == field) return
            field = v
            if (v) {
                stop()
                gone = true
                exiting = false
                vis = 0f
                if (baked) applyPose()
            } else wake()
        }
    /**
     * A light background (the design's pages): additive blending would burn her into a white blob, so she is drawn
     * normally there. Switching re-records the sprites once; frames cost the same either way.
     */
    var brightBackdrop = false
        set(v) {
            if (v == field) return
            field = v
            plus.blendMode = if (v) BlendMode.SRC_OVER else BlendMode.PLUS
            for (i in 0 until childCount) getChildAt(i).invalidate()
        }

    private val d = Ui.density
    private val plus = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.PLUS }

    // Pool size caps the trail density in flight (~5 live while hovering). Measured: idle pool nodes cost nothing
    // noticeable; the per-frame cost is HWUI/GL/kernel overhead, which the adaptive frame rate addresses.
    private val n = 40
    // The sprite views exist once the sprites are baked ([attach]); the loop runs only then.
    private lateinit var sparks: Array<SpriteView>
    private lateinit var halo: SpriteView
    // 0..3: wings, 4..7: "ghost" wings a little behind in phase (motion blur: reads as a fast flutter without
    // needing more frames).
    private lateinit var wings: Array<SpriteView>
    private lateinit var core: SpriteView
    private var baking = false
    private var baked = false
    private val bubble = Bubble(ctx)
    private var sayUntil = 0L
    private var bubbleA = 0f

    // Particles, struct of arrays.
    private val pX = FloatArray(n)
    private val pY = FloatArray(n)
    private val pVX = FloatArray(n)
    private val pVY = FloatArray(n)
    private val pLife = FloatArray(n)
    private val pMax = FloatArray(n)
    private val pSize = FloatArray(n)
    private val pTw = FloatArray(n)
    private val pTwF = FloatArray(n)
    private val pAlive = BooleanArray(n)
    private var pNext = 0
    private var aliveCount = 0

    // Motion state (pixels, seconds). She starts outside the picture and flies in.
    private var x = Ui.screenW + 140f * Ui.density
    private var y = -110f * Ui.density
    private var vx = 0f
    private var vy = 0f
    private var scale = 1f
    private var tilt = 0f
    private var wingPhase = 0f
    private var time = 0f
    private var energy = 1f
    private var wanderGain = 1f
    private var emitAcc = 0f
    private var flying = false
    private var flightDist = 1f
    private var lastAx = Float.NaN
    private var lastAy = Float.NaN
    private var hopX = 0f
    private var hopY = 0f
    private var hopTimer = 4f
    private var rng = 0x2545F491

    // Bored: one trick at a time (kind, elapsed, duration) and a pause until the next one.
    private var trickKind = -1
    private var trickT = 0f
    private var trickDur = 0f
    private var trickPause = 3f
    private var trickNext = 0
    private var trickOX = 0f
    private var trickOY = 0f
    private var trickS = 1f

    // Leaving: she shrinks where she is, rising a little, flashes like a shooting star and is gone until the next key.
    private var exiting = false
    private var exitT = 0f
    private var exitAtX = 0f
    private var exitAtY = 0f
    private var gone = false
    private var quickExit = false
    /** 1 = drawn, 0 = gone (all parts transparent; the sparkles live on). */
    private var vis = 1f

    // Hover point without focus: in the sky right of the greeting, like the mockup (495 / 235 dp).
    var homeX = 495f * Ui.density
    var homeY = 235f * Ui.density
    var homeScale = 1f

    private var target: View? = null
    private val anchor = FloatArray(3)
    private val choreographer = Choreographer.getInstance()
    private var running = false
    private var lastFrameNanos = 0L
    private var lastInputMs = SystemClock.uptimeMillis()
    private var dashTimer = 0f
    /** She moves at the full frame rate (a flight, a dash, a trick, leaving): work that can wait should. */
    val inMotion: Boolean get() = running && (moving || exiting || dashTimer > 0f || trickKind >= 0)
    private var dashX = 0f
    private var dashY = 0f

    init {
        isFocusable = false
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setWillNotDraw(true)
        visibility = INVISIBLE
        addView(bubble)
    }

    /**
     * Bakes the sprites (blur, gradients and the GPU uploads, ≈ 25 % of onCreate when done there) on a worker the
     * first time she is wanted, never while she is switched off. She starts outside the picture and flies in, so
     * appearing a few frames later shows nothing.
     */
    private fun bake() {
        if (baked || baking) return
        baking = true
        // Local work: never behind a network request on Bg.io.
        Bg.cpu.execute {
            val s = FairySprites.bake(d)
            Bg.main.post { attach(s) }
        }
    }

    /** Builds the sprite views below the bubble and starts the loop. */
    private fun attach(sprites: FairySprites) {
        val ctx = context
        sparks = Array(n) { i -> SpriteView(ctx, if (i % 4 == 0) sprites.star else sprites.dot, plus) }
        halo = SpriteView(ctx, sprites.halo, plus)
        wings = Array(8) { i ->
            val upper = i % 4 < 2
            val bmp = if (i < 4) (if (upper) sprites.wingUpper else sprites.wingLower) else (if (upper) sprites.wingUpperSoft else sprites.wingLowerSoft)
            SpriteView(ctx, bmp, plus)
        }
        core = SpriteView(ctx, sprites.core, plus)
        // Draw order: sparkles behind, then halo, wings, bright core, the bubble on top.
        var at = 0
        for (s in sparks) { addView(s, at++); s.pivotX = s.bmp.width / 2f; s.pivotY = s.bmp.height / 2f; park(s) }
        addView(halo, at++); halo.pivotX = halo.bmp.width / 2f; halo.pivotY = halo.bmp.height / 2f
        for (i in intArrayOf(4, 5, 6, 7, 0, 1, 2, 3)) {
            val w = wings[i]
            addView(w, at++)
            if (i % 4 < 2) { w.pivotX = sprites.wingUpperRootX; w.pivotY = sprites.wingUpperRootY } else { w.pivotX = sprites.wingLowerRootX; w.pivotY = sprites.wingLowerRootY }
        }
        addView(core, at); core.pivotX = core.bmp.width / 2f; core.pivotY = core.bmp.height / 2f
        baked = true
        applyPose()
        wake()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.layout(0, 0, c.measuredWidth, c.measuredHeight)
        }
    }

    override fun hasOverlappingRendering() = false

    // ---- control -------------------------------------------------------------------------------------------

    /** Focus moved: fly to the new view. */
    fun follow(v: View?) {
        target = v
        wake()
    }

    /** Any user input keeps the loop alive. */
    fun wake() {
        lastInputMs = SystemClock.uptimeMillis()
        if (held || !fairyOn || !baked || running || !isAttachedToWindow) return
        running = true
        lastFrameNanos = 0L
        choreographer.postFrameCallback(this)
    }

    /** Stop the loop now (activity stopped, TV switched to another input). */
    fun stop() {
        running = false
        choreographer.removeFrameCallback(this)
    }

    /** Shows [text] in a bubble next to the fairy for [ms]; she comes back if she was away. */
    fun say(text: String, ms: Long) {
        bubble.setText(text)
        sayUntil = SystemClock.uptimeMillis() + ms
        wake()
    }

    /** Fly out of the picture now (e.g. after switching the TV to a console). */
    fun leave() {
        lastInputMs = SystemClock.uptimeMillis() - awayMs
        quickExit = true // nobody is watching (the TV shows another input): just disappear
    }

    /** OK pressed on a card: dash into it with a burst of sparkles (covers the app start latency). */
    fun dash(cx: Float, cy: Float) {
        dashX = cx
        dashY = cy
        dashTimer = 0.45f
        burst(cx, cy, 18, 1f)
        wake()
    }

    /** A ring of [count] sparkles flying outwards from (cx, cy). */
    private fun burst(cx: Float, cy: Float, count: Int, size: Float) {
        for (i in 0 until count) {
            val a = (i / count.toFloat()) * 2f * PI.toFloat() + rnd() * 0.3f
            val sp = (110f + rnd() * 160f) * d * size
            spawn(cx + cos(a) * 6f * d, cy + sin(a) * 6f * d, cos(a) * sp, sin(a) * sp, (0.5f + rnd() * 0.5f) * size, 0.6f + rnd() * 0.6f)
        }
    }

    // ---- idle: tricks and the far-away pass ------------------------------------------------------------------

    /** Advances the current trick (or waits for the next one); sets [trickOX]/[trickOY]/[trickS]. */
    private fun stepTrick(dt: Float, bored: Boolean, s: Float) {
        if (trickKind < 0) {
            trickOX = 0f; trickOY = 0f; trickS = 1f
            if (!bored) return
            trickPause -= dt
            if (trickPause > 0f) return
            trickKind = trickNext
            trickNext = (trickNext + 1) % TRICK_DUR.size
            trickT = 0f
            trickDur = TRICK_DUR[trickKind]
        }
        trickT += dt
        val p = (trickT / trickDur).coerceIn(0f, 1f)
        val e = p * p * (3f - 2f * p)
        val pi = PI.toFloat()
        val r = d * s
        when (trickKind) {
            0 -> { // loop-the-loop: right, up and over, back down
                val a = e * 2f * pi
                trickOX = sin(a) * 46f * r
                trickOY = -(1f - cos(a)) * 46f * r
            }
            1 -> { // figure eight
                val a = e * 2f * pi
                trickOX = sin(a) * 82f * r
                trickOY = sin(2f * a) * 26f * r
            }
            2 -> { // spiral up, then drop back
                val up = sin(pi * e)
                val a = e * 6f * pi
                trickOX = sin(a) * 24f * r * up
                trickOY = -up * 92f * r
            }
            3 -> { // pirouette: two tight, fast circles with a ring of sparkles
                if (trickT - dt <= 0f) burst(x, y, 14, 0.6f)
                val a = e * 4f * pi
                val rr = sin(pi * e) * 20f * r
                trickOX = sin(a) * rr
                trickOY = -(1f - cos(a)) * rr * 0.6f
            }
            else -> { // off into the distance and back: she shrinks while rising
                val k = sin(pi * e)
                trickS = 1f - 0.55f * k
                trickOX = sin(e * 2f * pi) * 34f * r
                trickOY = -k * 54f * r
            }
        }
        if (p >= 1f) {
            trickKind = -1; trickOX = 0f; trickOY = 0f; trickS = 1f
            trickPause = 5f + rnd() * 4f
        }
    }

    /**
     * Gone: a short bright twinkle and a streak like a shooting star where she vanished ([flash]); then nothing is
     * drawn until the next key. With [flash] false (TV switched to another input) she simply disappears.
     */
    private fun vanish(flash: Boolean) {
        gone = true
        exiting = false
        quickExit = false
        if (flash) {
            onEvent?.invoke("fairy_out")
            spawnStar(x, y, 2.6f, 0.5f)
            val dx = -0.86f
            val dy = 0.5f
            for (i in 0 until 9) {
                val sp = (420f + rnd() * 360f) * d
                val off = rnd() * 10f * d
                spawn(x + dx * off, y + dy * off, dx * sp, dy * sp, 0.35f + rnd() * 0.45f, 0.22f + rnd() * 0.3f)
            }
        }
        vis = 0f
        applyPose()
    }

    /** A sparkle that is guaranteed to use the four-pointed star sprite (every fourth pool slot). */
    private fun spawnStar(px: Float, py: Float, size: Float, life: Float) {
        for (k in 0 until n / 4) {
            val i = (k * 4 + (pNext / 4) * 4) % n
            if (pAlive[i]) continue
            pAlive[i] = true
            aliveCount++
            pX[i] = px; pY[i] = py; pVX[i] = 0f; pVY[i] = 0f
            pLife[i] = 0f; pMax[i] = life; pSize[i] = size
            pTw[i] = 1.57f; pTwF[i] = 0f
            return
        }
    }

    private var isBehind = false

    /** Draw between the background and the UI (z below the screens, above the dimmed background). */
    private fun behind(b: Boolean) {
        if (b == isBehind) return
        isBehind = b
        translationZ = if (b) -1f else 0f
        alpha = if (b) 0.8f else 1f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        wake()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    // ---- loop ----------------------------------------------------------------------------------------------

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dt = if (lastFrameNanos == 0L) 0.02f else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0.001f, 0.05f)
        lastFrameNanos = frameTimeNanos
        val now = SystemClock.uptimeMillis()
        if (now < sayUntil) lastInputMs = now // stay while talking
        val idle = now - lastInputMs
        step(dt, idle)
        updateBubble(dt, now)
        // Full rate only while she really moves; sparkles drift slowly and look the same at the half rate.
        val fast = moving || exiting || dashTimer > 0f || trickKind >= 0
        when {
            gone && aliveCount == 0 && bubbleA < 0.01f -> { running = false; lastFrameNanos = 0L }
            fast -> choreographer.postFrameCallback(this)                // every vsync (50 fps)
            else -> choreographer.postFrameCallbackDelayed(this, 25)    // every 2nd vsync (25 fps)
        }
    }

    /**
     * Fast motion, or a flight until the spring has caught up with its target. [flying] itself clears only close to
     * the anchor, which the wander and a decaying hop can delay by seconds; that part is hover motion.
     */
    private var moving = false
    private var away = false

    private fun offScreen(): Boolean {
        val m = 70f * d * scale
        return x - m > Ui.screenW || x + m < 0 || y + m < 0 || y - m > Ui.screenH
    }

    private fun step(dt: Float, idleMs: Long) {
        time += dt
        moving = false
        away = idleMs > awayMs
        if (!away && (gone || exiting)) {
            // A key brought her back: she flies in from the side, normal size, in front of the UI.
            if (gone) { x = Ui.screenW + 90f * d; y = homeY; vx = 0f; vy = 0f; scale = homeScale; vis = 1f; onEvent?.invoke("fairy_in") }
            gone = false; exiting = false; quickExit = false
            lastAx = Float.NaN
        }
        if (gone) { updateParticles(dt); return }
        if (away && quickExit) { vanish(flash = false); updateParticles(dt); return }

        // Target: the focused view's anchor, or home.
        var ax = homeX
        var ay = homeY
        var aScale = homeScale
        val t = target
        val r = anchorResolver
        if (t != null && r != null && t.isAttachedToWindow && t.isShown && r(t, anchor)) {
            ax = anchor[0]; ay = anchor[1]; aScale = anchor[2]
        }

        // Away: after AWAY_MS without input she shrinks where she is, behind the UI, rising a little, and flashes.
        if (away) {
            trickKind = -1
            hopX = 0f; hopY = 0f
            if (!exiting) { exiting = true; exitT = 0f; exitAtX = x; exitAtY = y; flying = false }
            exitT += dt
            ax = exitAtX
            ay = exitAtY - 24f * d * exitT
            aScale = EXIT_SCALE + (1f - EXIT_SCALE) * maxOf(0f, 1f - exitT / 0.5f)
            if (exitT > 0.5f) { vanish(flash = true); updateParticles(dt); return }
        }
        energy += (1f - energy) * min(1f, dt * 5f)

        if (lastAx.isNaN() || abs(ax - lastAx) + abs(ay - lastAy) > 24f * d) {
            flightDist = hypot(ax - x, ay - y)
            flying = !exiting && flightDist > 30f * d
        }
        lastAx = ax; lastAy = ay

        // Wander (never visibly repeats) plus an occasional curious hop.
        val live = liveliness
        val wantWander = if (exiting) 0f else energy * live * if (flying) 0.2f else 1f
        wanderGain += (wantWander - wanderGain) * min(1f, dt * 2.5f)
        val s = scale
        val wx = (sin(time * 0.73f) * 0.6f + sin(time * 1.37f + 1.3f) * 0.3f + sin(time * 2.11f + 0.4f) * 0.1f) * 24f * d * s * wanderGain
        val wy = (sin(time * 0.91f + 2.0f) * 0.6f + sin(time * 1.73f) * 0.3f + sin(time * 2.93f + 1.1f) * 0.1f) * 13f * d * s * wanderGain +
            sin(time * 5.1f) * 2.5f * d * s * energy
        hopTimer -= dt
        if (hopTimer <= 0f) {
            hopTimer = 4f + rnd() * 6f
            if (!flying && energy > 0.5f && live > 0.4f) {
                hopX = (rnd() - 0.5f) * 110f * d * s
                hopY = (rnd() - 0.65f) * 60f * d * s
            }
        }
        val hopDecay = exp(-dt * 1.4f)
        hopX *= hopDecay; hopY *= hopDecay

        // Arc on long flights.
        var arc = 0f
        if (flying && !exiting) {
            val dist = hypot(ax - x, ay - y)
            val p = (1f - dist / flightDist).coerceIn(0f, 1f)
            arc = -sin(PI.toFloat() * p) * min(110f * d, flightDist * 0.28f)
            if (p > 0.97f || dist < 6f * d) flying = false
        }
        // Bored: a trick every 6-10 s (offsets on top of the hover point).
        val bored = !away && idleMs > boredMs && !flying && dashTimer <= 0f
        if (bored || trickKind >= 0) stepTrick(dt, bored, s) else { trickPause = 2f; trickOX = 0f; trickOY = 0f; trickS = 1f }
        var tx = ax + wx + hopX + trickOX
        var ty = ay + wy + hopY + arc + trickOY
        if (dashTimer > 0f) {
            dashTimer -= dt
            tx = dashX; ty = dashY
        }

        // SmoothDamp (critically damped spring), frame-rate independent.
        val st = if (dashTimer > 0f) 0.10f else if (trickKind >= 0) 0.11f else if (exiting) 0.13f else if (flying) 0.24f else 0.42f
        val omega = 2f / st
        val k = omega * dt
        val e = 1f / (1f + k + 0.48f * k * k + 0.235f * k * k * k)
        var cx = x - tx
        var tmp = (vx + omega * cx) * dt
        vx = (vx - omega * tmp) * e
        x = tx + (cx + tmp) * e
        cx = y - ty
        tmp = (vy + omega * cx) * dt
        vy = (vy - omega * tmp) * e
        y = ty + (cx + tmp) * e

        val wantScale = aScale * trickS
        scale += (wantScale - scale) * min(1f, dt * if (exiting) 12f else 5f)
        behind(exiting)
        val speed = finishFrame(dt)
        // Hovering (wander, hops) stays below this speed and keeps up with its target: half the frame rate suffices.
        moving = speed > 120f * d || (flying && hypot(tx - x, ty - y) > 6f * d)
    }

    /** Tilt, wing beat, pose and sparkles: shared by the hover/flight path and the far-away pass. Returns her speed. */
    private fun finishFrame(dt: Float): Float {
        val live = liveliness
        val speed = sqrt(vx * vx + vy * vy)
        tilt += ((vx / d * 0.012f).coerceIn(-24f, 24f) - tilt) * min(1f, dt * 8f)
        // A calm beat: ~2.2 Hz hovering (11 frames per beat at 25 fps), up to ~4 Hz in flight at 50 fps (12 frames).
        val flapHz = (2.2f + min(speed / (500f * d), 1f) * 1.8f) * (0.4f + 0.6f * energy)
        wingPhase += dt * 2f * PI.toFloat() * flapHz
        if (wingPhase > 1000f) wingPhase -= (2 * PI * 150).toFloat()

        applyPose(speed)

        // Sparkles: emission follows speed.
        val rate = if (offScreen()) 0f else (6f + min(speed / (9f * d), 46f)) * energy * (0.4f + 0.6f * live)
        emitAcc += rate * dt
        while (emitAcc >= 1f) {
            emitAcc -= 1f
            val a = rnd() * 2f * PI.toFloat()
            val rr = rnd() * 6f * d * scale
            spawn(
                x + cos(a) * rr, y + sin(a) * rr,
                -vx * 0.10f + ((rnd() - 0.5f) * 22f - 10f) * d * scale, -vy * 0.10f + ((rnd() - 0.5f) * 16f + 10f) * d * scale,
                // Long-lived trail while hovering; short in flight, because HWUI repaints the bounding box of all
                // moving sparkles, and a trail along the whole flight path made that box (and the frame) huge.
                (0.4f + rnd() * 0.6f) * scale, if (speed > 260f * d) 0.4f + rnd() * 0.35f else 1.2f + rnd() * 1.0f,
            )
        }
        updateParticles(dt)
        return speed
    }

    private fun applyPose(speed: Float = 0f) {
        val s = scale
        val e = energy
        val rest = 1f - e
        val pulse = sin(time * 3.1f) * e
        val boost = min(speed / (1500f * d), 0.25f)
        val hs = s * (1f + 0.05f * pulse + boost)
        halo.place(x, y, hs, hs, 0f, (0.86f + 0.10f * pulse) * (0.6f + 0.4f * e) * vis)
        // Smooth beat: only sines (no |cos| kinks); the ghost wings trail by 0.75 rad.
        wingPose(0, wingPhase, 1f, s, e, rest)
        wingPose(4, wingPhase - 0.75f, 0.5f, s, e, rest)
        val cs = s * (1f + 0.03f * sin(time * 5.3f) * e)
        core.place(x, y, cs, cs, 0f, vis)
    }

    /** Places one set of four wings for [phase]; [alpha] < 1 for the motion-blur ghosts. */
    private fun wingPose(base: Int, phase: Float, alpha: Float, s: Float, e: Float, rest: Float) {
        val f = sin(phase) * e
        val fl = sin(phase + 0.6f) * e
        val width = (0.82f + 0.18f * cos(phase)) * e + 0.9f * rest   // foreshortening: the wing turns in depth
        // Seen at three quarters like the mockup: the right wings open wider than the left ones.
        val upperL = 26f - 10f * rest
        val upperR = 50f - 24f * rest
        val lowerL = 100f + 18f * rest
        val lowerR = 146f + 4f * rest
        val wa = (0.82f - 0.2f * rest) * alpha * vis
        wings[base].place(x, y, s * width, s, tilt - (upperL + 15f * f), wa)
        wings[base + 1].place(x, y, s * width, s, tilt + (upperR + 15f * f), wa)
        wings[base + 2].place(x, y, s * width, s, tilt - (lowerL - 9f * fl), wa * 0.85f)
        wings[base + 3].place(x, y, s * width, s, tilt + (lowerR - 9f * fl), wa * 0.85f)
    }

    private fun updateBubble(dt: Float, now: Long) {
        val want = if (now < sayUntil) 1f else 0f
        bubbleA += (want - bubbleA) * min(1f, dt * 7f)
        if (bubbleA < 0.01f && want == 0f) { bubble.alpha = 0f; return }
        val bw = bubble.measuredWidth.toFloat()
        val bh = bubble.measuredHeight.toFloat()
        var bx = x + 26f * d * scale
        var by = y - 34f * d * scale - bh
        if (bx + bw > Ui.screenW - 24f * d) bx = x - 26f * d * scale - bw
        if (by < 16f * d) by = y + 30f * d * scale
        bubble.translationX = bx.coerceIn(16f * d, Ui.screenW - bw - 16f * d)
        bubble.translationY = by.coerceIn(16f * d, Ui.screenH - bh - 16f * d)
        bubble.alpha = bubbleA
    }

    private fun spawn(px: Float, py: Float, vx0: Float, vy0: Float, size: Float, life: Float) {
        var i = pNext
        var tries = 0
        while (pAlive[i] && tries < n) { i = (i + 1) % n; tries++ }
        if (pAlive[i]) return
        pNext = (i + 1) % n
        pAlive[i] = true
        aliveCount++
        pX[i] = px; pY[i] = py; pVX[i] = vx0; pVY[i] = vy0
        pLife[i] = 0f; pMax[i] = life; pSize[i] = size
        pTw[i] = rnd() * 6.283f; pTwF[i] = 8f + rnd() * 10f
    }

    private fun updateParticles(dt: Float) {
        val g = 12f * d
        val damp = 1f - 0.9f * dt
        for (i in 0 until n) {
            if (!pAlive[i]) continue
            val life = pLife[i] + dt
            if (life >= pMax[i]) {
                pAlive[i] = false
                aliveCount--
                park(sparks[i])
                continue
            }
            pLife[i] = life
            pVY[i] += g * dt
            pVX[i] *= damp
            pVY[i] *= damp
            pX[i] += pVX[i] * dt
            pY[i] += pVY[i] * dt
            val k = life / pMax[i]
            val fade = (1f - k)
            val a = fade * sqrt(fade) * (0.6f + 0.4f * sin(pTw[i] + life * pTwF[i]))
            val sc = pSize[i] * (1f - 0.45f * k)
            sparks[i].place(pX[i], pY[i], sc, sc, 0f, a.coerceIn(0f, 1f))
        }
    }

    /** Dead sparkle: invisible and outside the screen, so Skia rejects it against the damage clip for free. */
    private fun park(v: SpriteView) {
        v.alpha = 0f
        v.translationX = -400f * d
        v.translationY = -400f * d
    }

    /** xorshift32 in [0, 1). */
    private fun rnd(): Float {
        var v = rng
        v = v xor (v shl 13)
        v = v xor (v ushr 17)
        v = v xor (v shl 5)
        rng = v
        return (v ushr 8) * (1f / 16777216f)
    }

    companion object {
        const val BORED_MS = 60_000L
        const val AWAY_MS = 120_000L
        /** Her size when she vanishes. */
        private const val EXIT_SCALE = 0.12f
        /** Durations of the tricks: loop, figure eight, spiral, pirouette, into the distance. */
        private val TRICK_DUR = floatArrayOf(1.5f, 2.4f, 2.0f, 1.1f, 2.6f)
    }
}
