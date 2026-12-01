package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.ConsoleState
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.Fitted
import ch.pburkhalter.navitv.ui.pages.FocusItem
import ch.pburkhalter.navitv.ui.pages.Recycling
import ch.pburkhalter.navitv.ui.pages.RecyclingGrid
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.rimPad
import ch.pburkhalter.navitv.ui.pages.rowsHeight
import ch.pburkhalter.navitv.ui.pages.startConsole
import ch.pburkhalter.navitv.ui.pages.stateText
import ch.pburkhalter.navitv.ui.pages.textPaint

/**
 * Fokus's „Quellen“ (docs/designs/fokus/spielen_quellen.png): the TV's inputs as calm full-width rows — the input, the
 * source's name with its note, its state at the right (in the accent while it is on). OK starts the source like Klar's
 * „Konsole starten“ (wakes it, switches the TV). Path „Home · Spielen · Quellen“.
 */
@SuppressLint("ViewConstructor")
class FocusSourcesPage(host: StackHost) : StackPage(host) {
    private val grid: RecyclingGrid<Row>
    private var all: List<Console> = emptyList()

    init {
        val pad = rimPad(th)
        grid = RecyclingGrid(context, 1, contentW, px(ROW_H), px(ROW_GAP), px(ROW_H + ROW_GAP), {
            Row(context, th).also { r -> r.onClick = { r.console?.let { startConsole(host, it) } } }
        }) { r, i -> r.console = all.getOrNull(i) }
        put(grid, m - pad, px(TOP) - pad, contentW + 2 * pad, rowsHeight(th, px(TOP), px(ROW_H), px(ROW_H + ROW_GAP)))
    }

    override val crumb: String get() = t("play.sources")

    override val art: String? get() = th.pages["play"]

    override val content: Recycling get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() } ?: grid

    /** The inputs; asked again with the same ones, the focus stays where it is. */
    fun bind(list: List<Console>) {
        val same = all.map { it.id } == list.map { it.id }
        all = list
        grid.setCount(list.size, keepFocus = same)
        grid.rebind()
        if (isShown && !same) grid.focusCurrent(0)
    }

    /** One input: drawn texts only (nothing allocated while drawing; the texts are fitted once per value and width). */
    @SuppressLint("ViewConstructor")
    class Row(ctx: Context, th: Theme) : FocusItem(ctx, th) {
        private val inputPaint = textPaint(th.px(22f), th.muted, 500)
        private val namePaint = textPaint(th.px(28f), th.ink, 500)
        private val notePaint = textPaint(th.px(21f), th.muted)
        private val statePaint = textPaint(th.px(21f), th.muted, 400, Paint.Align.RIGHT)
        private val nameFit = Fitted(namePaint)
        private val noteFit = Fitted(notePaint)
        private val lit = fillPaint(FocusHeader.FOCUS_INK)
        private val fill = fillPaint(th.focusSolid ?: th.ink)
        private var input = ""
        private var name = ""
        private var note = ""
        private var state = ""
        private var on = false
        /** The source's card art (when it has one), cropped to the picture's size and drawn through a shader made once. */
        private val picPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val picRect = RectF()
        private val picMatrix = android.graphics.Matrix()
        private var pic: android.graphics.Bitmap? = null
        private var picReq: ch.pburkhalter.navitv.data.Images.Request? = null

        var console: Console? = null
            set(v) {
                if (v?.id != field?.id) {
                    picReq?.cancel(); picReq = null
                    pic = null; picPaint.shader = null
                    val url = v?.let { ch.pburkhalter.navitv.content.GamesRepo.artUrl(context, it.id) }
                    if (url != null) picReq = ch.pburkhalter.navitv.data.Images.load(url, th.px(PIC_W).toInt(), th.px(PIC_H).toInt()) { b ->
                        picReq = null
                        if (field?.id == v.id && b != null) { pic = b; shade(); invalidate() }
                    }
                }
                field = v
                input = v?.input.orEmpty()
                name = v?.name.orEmpty()
                note = v?.hint.orEmpty()
                state = v?.let { stateText(it) }.orEmpty()
                on = v?.state == ConsoleState.READY || v?.state == ConsoleState.ONLINE
                contentDescription = listOf(input, name).filter { it.isNotEmpty() }.joinToString(" · ")
                invalidate()
            }

        init { radius = th.px(14f) }

        override fun sized() = shade()

        /** The picture's place in the row and its shader (on a new picture or size, never while drawing). */
        private fun shade() {
            val b = pic ?: return
            val left = box.left + th.px(28f + INPUT_W)
            val top = box.centerY() - th.px(PIC_H) / 2
            picRect.set(left, top, left + th.px(PIC_W), top + th.px(PIC_H))
            val shader = android.graphics.BitmapShader(b, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
            picMatrix.setTranslate(left, top)
            shader.setLocalMatrix(picMatrix)
            picPaint.shader = shader
        }

        override fun onDraw(canvas: Canvas) {
            val f = isFocused
            if (f) canvas.drawRoundRect(box, radius, radius, fill)
            val ink = if (f) FocusHeader.FOCUS_INK else th.ink
            val soft = if (f) 0xFF3A3D44.toInt() else th.muted
            inputPaint.color = soft
            namePaint.color = ink
            notePaint.color = soft
            statePaint.color = if (f) soft else if (on) th.on else th.muted
            val x = box.left + th.px(28f)
            val cy = box.centerY()
            canvas.drawText(input, x, cy + th.px(8f), inputPaint)
            if (pic != null) canvas.drawRoundRect(picRect, th.px(8f), th.px(8f), picPaint)
            val nx = x + th.px(INPUT_W) + (if (pic != null) th.px(PIC_W + 28f) else 0f)
            val room = box.right - th.px(260f) - nx
            // Without a note the name sits in the middle of the row.
            val nameBase = if (note.isEmpty()) cy + th.px(10f) else cy - th.px(4f)
            canvas.drawText(nameFit.of(name, room), nx, nameBase, namePaint)
            if (note.isNotEmpty()) canvas.drawText(noteFit.of(note, room), nx, cy + th.px(28f), notePaint)
            canvas.drawText(state, box.right - th.px(28f), cy + th.px(8f), statePaint)
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
    }

    companion object {
        /** The input's column and the picture's size in a row (canvas px). */
        private const val INPUT_W = 130f
        private const val PIC_W = 168f
        private const val PIC_H = 94f
        private const val TOP = 170f
        private const val ROW_H = 124f
        private const val ROW_GAP = 10f
    }
}
