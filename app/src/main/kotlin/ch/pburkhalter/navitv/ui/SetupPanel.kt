package ch.pburkhalter.navitv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.SetupUi
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Renders a [SetupFlow] (status line, big code, hint, text prompt, choice buttons). Used by the per-plugin setup
 * page and by the setup wizard. The flow runs on a worker thread; [cancel] ends waits.
 *
 * [compact] (the wizard: its step text and buttons share the screen with the panel): a QR code stands beside the code
 * instead of below it, the code a size smaller next to it, so the panel fits between the step's text and its buttons.
 */
@SuppressLint("ViewConstructor")
class SetupPanel(
    ctx: Context, private val compact: Boolean = false,
    /** Room at each side of the choices (px; −1: the page grid's edge). The wizard's panel is narrower than a page. */
    choiceInset: Int = -1,
    /** Its texts smaller (the wizard's panel shares the screen with the step's words), 1 = the setup pages' size. */
    private val textScale: Float = 1f,
    private val onActivity: () -> Unit = {},
) : LinearLayout(ctx) {
    private val status = label(ctx, "", 22f * textScale, Fonts.medium).apply { gravity = Gravity.CENTER; setSingleLine(false); maxLines = 2 }
    private val code = label(ctx, "", CODE_SP * textScale, Fonts.bold).apply { letterSpacing = 0.14f; gravity = Gravity.CENTER }
    private val hint = label(ctx, "", 15f * textScale, Fonts.regular, Colors.TEXT_DIM).apply { gravity = Gravity.CENTER; setSingleLine(false); maxLines = 4 }
    private val input = EditText(ctx).apply {
        setTextColor(Colors.TEXT)
        textSize = 26f
        gravity = Gravity.CENTER
        visibility = GONE
        imeOptions = EditorInfo.IME_ACTION_DONE
    }
    // A long list of choices wraps into further lines instead of running off the screen (pills overlap by their glow).
    private val choices = WrapRow(ctx, (-14).dp, (-14).dp).apply { visibility = GONE }
    // QR code (phone login / phone setup page) with the URL as text beside it.
    private val qr = QrView(ctx)
    private val qrUrl = label(ctx, "", 15f * textScale, Fonts.medium).apply { setSingleLine(false); maxLines = 3 }
    private val qrCaption = label(ctx, "", 15f * textScale, Fonts.regular, Colors.TEXT_DIM).apply { setSingleLine(false); maxLines = 4 }
    private val qrText = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val qrRow = LinearLayout(ctx).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        addView(qr, LayoutParams(132.dp, 132.dp))
    }

    @Volatile private var session = 0
    private var latch: CountDownLatch? = null
    private var answer: String? = null
    private var choice = -1

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(status, LayoutParams(-1, -2))
        if (compact) {
            // One row: the QR code (while a flow links one) and beside it the code, the caption and the URL.
            qrText.addView(code, LayoutParams(-2, -2))
            qrText.addView(qrCaption, LayoutParams(-2, -2).apply { topMargin = 4.dp })
            qrText.addView(qrUrl, LayoutParams(-2, -2).apply { topMargin = 6.dp })
            for (l in listOf(qrCaption, qrUrl)) l.maxWidth = 440.dp
            qrRow.addView(qrText, LayoutParams(-2, -2))
            addView(qrRow, LayoutParams(-2, -2).apply { topMargin = 6.dp })
            addView(input, LayoutParams(320.dp, -2).apply { topMargin = 6.dp })
            addView(hint, LayoutParams(-1, -2).apply { topMargin = 10.dp; leftMargin = 80.dp; rightMargin = 80.dp })
        } else {
            addView(code, LayoutParams(-1, -2).apply { topMargin = 6.dp })
            addView(input, LayoutParams(320.dp, -2).apply { topMargin = 6.dp })
            addView(hint, LayoutParams(-1, -2).apply { topMargin = 8.dp; leftMargin = 80.dp; rightMargin = 80.dp })
            qrText.addView(qrCaption)
            qrText.addView(qrUrl, LayoutParams(-2, -2).apply { topMargin = 6.dp })
            qrRow.addView(qrText, LayoutParams(340.dp, -2).apply { leftMargin = 20.dp })
        }
        // On the page grid: the pills' visible edges stay between the page's edges.
        val inset = if (choiceInset >= 0) choiceInset else Grid.EDGE.dp - GLOW_PAD.dp
        addView(choices, LayoutParams(-1, -2).apply {
            topMargin = 14.dp
            leftMargin = inset
            rightMargin = inset
        })
        if (!compact) addView(qrRow, LayoutParams(-2, -2).apply { topMargin = 12.dp })
    }

    override fun hasOverlappingRendering() = false

    /** First focusable element of an open choice, if any. */
    fun choiceFocus(): View? = if (choices.visibility == VISIBLE) choices.getChildAt(0) else null

    fun cancel() {
        session++
        latch?.countDown()
    }

    fun clear() {
        status.text = ""; hint.text = ""
        setCode(null)
        input.visibility = GONE; choices.visibility = GONE
        showQr(false)
    }

    /** The big code (null or "": none). */
    private fun setCode(c: String?) {
        code.text = c.orEmpty()
        code.visibility = if (c.isNullOrEmpty()) GONE else VISIBLE
        if (compact) qrRow.visibility = if (code.visibility == VISIBLE || qr.visibility == VISIBLE) VISIBLE else GONE
    }

    /** Shows or hides the QR code with its caption and URL ([compact]: the code beside it a size smaller). */
    private fun showQr(on: Boolean) {
        if (!compact) { qrRow.visibility = if (on) VISIBLE else GONE; return }
        val v = if (on) VISIBLE else GONE
        qr.visibility = v; qrCaption.visibility = v; qrUrl.visibility = v
        (qrText.layoutParams as LayoutParams).leftMargin = if (on) 24.dp else 0
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, (if (on) CODE_BESIDE_QR_SP else CODE_SP) * textScale)
        code.gravity = if (on) Gravity.START else Gravity.CENTER
        qrRow.visibility = if (on || code.visibility == VISIBLE) VISIBLE else GONE
        qrText.requestLayout()
    }

    /** Runs [flow]; [done] is called on the main thread afterwards (ok = no exception, not cancelled). */
    fun run(flow: SetupFlow, done: (Boolean) -> Unit = {}) {
        cancel()
        val my = ++session
        clear()
        status.text = "…"
        val ui = object : SetupUi {
            override val cancelled get() = my != session

            override fun show(status: String, code: String?, hint: String) {
                Bg.main.post {
                    if (my != session) return@post
                    this@SetupPanel.status.text = status
                    setCode(code)
                    this@SetupPanel.hint.text = hint
                    // SetupUi.link's contract: the QR code stays until the next show or link (a flow shows it again
                    // after the status when it still applies).
                    showQr(false)
                    onActivity()
                }
            }

            override fun link(url: String, caption: String) {
                val q = try { QrCode.encode(url) } catch (e: Exception) { null }
                Bg.main.post {
                    if (my != session) return@post
                    qr.code = q
                    qrUrl.text = url
                    qrCaption.text = caption
                    showQr(true)
                    if (q == null) qr.visibility = GONE
                    onActivity()
                }
            }

            override fun ask(prompt: String, numeric: Boolean): String? {
                val l = CountDownLatch(1)
                Bg.main.post {
                    // Cancelled meanwhile: the next session's panel is not touched; the flow stops waiting.
                    if (my != session) { l.countDown(); return@post }
                    latch = l; answer = null
                    status.text = prompt
                    input.setText("")
                    input.inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
                    input.visibility = VISIBLE
                    input.setOnEditorActionListener { _, _, _ -> answer = input.text.toString(); l.countDown(); true }
                    input.requestFocus()
                }
                l.await(10, TimeUnit.MINUTES)
                Bg.main.post { if (my == session) input.visibility = GONE }
                return if (my == session) answer else null
            }

            override fun choose(prompt: String, options: List<String>): Int {
                val l = CountDownLatch(1)
                Bg.main.post {
                    if (my != session) { l.countDown(); return@post }
                    latch = l; choice = -1
                    status.text = prompt
                    setCode(null)
                    choices.removeAllViews()
                    options.forEachIndexed { i, o ->
                        choices.addView(PillButton(context, o, 0, maxOf(34, (48 * textScale).toInt()), 16f * maxOf(textScale, 0.8f)).apply {
                            minWidthDp = 120
                            fairyAnchorX = 1f; fairyAnchorY = 0f; fairyScale = 0.42f
                            onClick = { choice = i; l.countDown() }
                        })
                    }
                    choices.visibility = VISIBLE
                    choices.getChildAt(0)?.requestFocus()
                }
                l.await(10, TimeUnit.MINUTES)
                Bg.main.post { if (my == session) { choices.visibility = GONE; choices.removeAllViews() } }
                return if (my == session) choice else -1
            }
        }
        Bg.flows.execute {
            var ok = true
            try {
                flow.run(ui)
            } catch (e: Exception) {
                ok = false
                // The person reads what went wrong in their words (Errors); the technical message goes to the log.
                Log.w(TAG, "setup failed: ${e.javaClass.simpleName}: ${e.message}")
                ui.show(t("common.error"), null, Errors.text(e))
            }
            Bg.main.post { if (my == session) done(ok && my == session) }
        }
    }

    private companion object {
        const val TAG = "NaviSetup"
        const val CODE_SP = 64f
        /** The code beside a QR code ([compact]): about as tall as the QR code with its caption and URL. */
        const val CODE_BESIDE_QR_SP = 46f
        /** A [PillButton]'s glow pad (GlassCard's default) in dp: the choices' visible pills start on the page edge. */
        const val GLOW_PAD = 18
    }
}

/**
 * Children in lines that fit the width, each line centred; [gapX] between two in a line and [gapY] between lines
 * (negative: the pills' glow pads overlap). For a setup flow's choices, whose number and labels are not known ahead.
 */
private class WrapRow(ctx: Context, private val gapX: Int, private val gapY: Int) : ViewGroup(ctx) {
    /** Index of the first child of each line, from the last measure. */
    private val starts = ArrayList<Int>()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val maxW = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val childW = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST)
        val childH = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        starts.clear()
        var lineW = 0
        var lineH = 0
        var h = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            c.measure(childW, childH)
            if (starts.isEmpty() || lineW + gapX + c.measuredWidth > maxW) {
                if (starts.isNotEmpty()) h += lineH + gapY
                starts += i
                lineW = c.measuredWidth
                lineH = c.measuredHeight
            } else {
                lineW += gapX + c.measuredWidth
                lineH = maxOf(lineH, c.measuredHeight)
            }
        }
        if (starts.isNotEmpty()) h += lineH
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), resolveSize(h + paddingTop + paddingBottom, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val inner = r - l - paddingLeft - paddingRight
        var y = paddingTop
        for (n in starts.indices) {
            val from: Int = starts[n]
            val to: Int = if (n + 1 < starts.size) starts[n + 1] else childCount
            var w = -gapX
            var h = 0
            for (i in from until to) {
                val c = getChildAt(i)
                if (c.visibility == GONE) continue
                w += gapX + c.measuredWidth
                h = maxOf(h, c.measuredHeight)
            }
            var x = paddingLeft + (inner - w) / 2
            for (i in from until to) {
                val c = getChildAt(i)
                if (c.visibility == GONE) continue
                c.layout(x, y + (h - c.measuredHeight) / 2, x + c.measuredWidth, y + (h + c.measuredHeight) / 2)
                x += c.measuredWidth + gapX
            }
            y += h + gapY
        }
    }

    override fun hasOverlappingRendering() = false
}
