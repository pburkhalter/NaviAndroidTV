package ch.pburkhalter.navitv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Programme guide like a classic TV guide, in the design's colours ([GuidePalette]): channels as rows (logo and number
 * in a fixed column on the left), a time ruler with half-hour ticks on top, broadcasts as translucent blocks as wide as
 * they last, the running ones lighter with their progress, and a "now" line across all rows behind the titles.
 *
 * Performance (the box's A53 cores and its GPU, measured): no child view per broadcast. Two layers: [grid] draws the
 * guide, only the visible rows and blocks (≈ 6 × 5, flat fills that batch, titles ellipsized once per block and
 * width), and is redrawn only when it scrolls (two offsets, time and row; a scroll jumps, see [ensureVisible]) or its
 * data or the minute changes. [ring], a strip as wide as the guide and one row high, draws the focus (lighter fill, the
 * design's rim with its dark edge, no square edges) and moves with the focused row. So a focus move that does not
 * scroll damages one or two row strips, not the whole guide. Focus is a block index; the fairy sits on it through
 * [FairyAnchored].
 *
 * Keys: Up/Down change the channel row and keep the time position, Left/Right go to the previous/next broadcast, OK
 * on a running (or past, or unknown) broadcast plays the channel ([onPlay]), on a later one asks [onLater].
 */
class GuideView(ctx: Context, private val palette: GuidePalette) : FrameLayout(ctx), FairyAnchored {

    /** A drawn block: a broadcast, or the whole row when the channel has no guide data. */
    private class Block(val program: TvProgram?, val start: Long, val end: Long, val title: String, val line2: String) {
        // Ellipsized text for one width bucket (re-made only when the visible width changes).
        var cacheW = -1
        var title1 = ""
        var line21 = ""
    }

    private class Row(val channel: TvChannel, var blocks: List<Block>) {
        /** The channel's number as drawn ("" without one), and its name fitted to [nameW] (a channel without a logo). */
        val number = if (channel.number > 0) channel.number.toString() else ""
        var nameW = -1f
        var name1 = ""
    }

    var onPlay: ((TvChannel) -> Unit)? = null
    var onLater: ((TvChannel, TvProgram) -> Unit)? = null
    /** The focus moved inside the guide (sound, fairy). */
    var onMoved: (() -> Unit)? = null
    /** The focus is near the end of the loaded hours: load up to this time (epoch ms). */
    var onNeedMore: ((Long) -> Unit)? = null
    /** Text of a row without guide data ("no programme information" / "loading"). */
    var emptyText = ""

    private var rows: List<Row> = emptyList()
    private val logos = HashMap<String, Bitmap>()

    /** First time of the guide (left limit), loaded end and the most the guide may load. */
    private var windowStart = 0L
    private var loadedEnd = 0L
    private var maxEnd = 0L

    // Focus and scroll targets; the drawn values follow them animated.
    private var focusRow = 0
    private var focusIdx = 0
    private var focusTime = 0L
    private var visFrom = 0L
    private var topRow = 0
    private var drawFrom = 0.0
    private var drawTop = 0f

    // Layout (px), set in onSizeChanged.
    private val edge = palette.edge
    private val colW = 132.dp
    private val colGap = 12.dp
    private val rulerH = 30.dp
    private val rowH = 50.dp
    private val pitch = rowH + 8.dp
    private val radius = 10f.dp
    private val focusRoom = palette.focusRoom
    private val GAP_HALF = 2f.dp
    private var cLeft = 0f
    private var cRight = 0f
    private var rowsTop = 0f
    private var rowsBottom = 0f
    private var pxPerMs = 0.0
    private var visibleRows = 1
    private val spanMs = SPAN_MIN * 60_000L

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val focusRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = palette.focusWidth; color = palette.focusRim }
    /** The dark outer edge of the focus rim. */
    private val focusOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = focusRim.strokeWidth + 4f; color = palette.focusOuter }
    private val nowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.nowLine; strokeWidth = 2f.dp }
    /** The now dot on the ruler keeps the now colour (the line is calmer, [GuidePalette.nowLine]). */
    private val dotPaint = Paint(nowPaint).apply { color = palette.now }
    private val tickPaint = Paint().apply { color = palette.tick; strokeWidth = 1f.dp }
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val titlePaint = paint(palette.titleSize, Fonts.semibold, palette.text)
    private val linePaint = paint(palette.lineSize, Fonts.regular, palette.textDim)
    private val pastPaint = paint(palette.titleSize, Fonts.semibold, palette.textFaint)
    private val rulerPaint = paint(palette.lineSize, Fonts.medium, palette.textDim)
    private val numPaint = paint(palette.lineSize, Fonts.semibold, palette.textDim)
    private val namePaint = paint(palette.titleSize, Fonts.medium, palette.text)
    private val r = RectF()
    private val f = RectF()
    private val pos = IntArray(2)
    private val tickLabels = HashMap<Long, String>()

    /** The guide without focus: redrawn on scroll, data and the minute. */
    private val grid = object : View(ctx) {
        override fun onDraw(canvas: Canvas) = drawGrid(canvas)
        override fun hasOverlappingRendering() = false
    }

    /** The focus, one row high and as wide as the guide; placed on the focused row with translationY. */
    private val ring = object : View(ctx) {
        override fun onDraw(canvas: Canvas) = drawRing(canvas)
        override fun hasOverlappingRendering() = false
    }

    init {
        isFocusable = true
        defaultFocusHighlightEnabled = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        contentDescription = "guide"
        addView(grid, LayoutParams(-1, -1))
        addView(ring, LayoutParams(-1, rowH + 2 * focusRoom))
    }

    override fun hasOverlappingRendering() = false

    /** Redraws the guide (scroll, data, clock) and the focus with it. */
    private fun redraw() {
        grid.invalidate()
        placeRing()
    }

    /** Moves the focus strip to the focused row (drawn position) and redraws it. */
    private fun placeRing() {
        ring.translationY = rowsTop + (focusRow - drawTop) * pitch - focusRoom
        ring.invalidate()
    }

    // ---- data -------------------------------------------------------------------------------------------------------

    /** A channel to focus once the rows are there ([focusChannel] before [setChannels]). */
    private var wanted: String? = null

    /**
     * The focus on channel [id]'s row (what runs now there), scrolled into view: the channel watched last when the
     * guide is shown (owner 2026-12-04: „zeigt immer den ersten Sender, nicht den zuletzt gesehenen“). Before the rows
     * are there it waits for them; a channel that is not shown changes nothing.
     */
    fun focusChannel(id: String) {
        val r = rows.indexOfFirst { it.channel.id == id }
        if (r < 0) { wanted = id; return }
        wanted = null
        if (r == focusRow) return
        pickInRow(r)
        ensureVisible()
        placeRing()
        updateDescription()
    }

    /** The channels (rows). Keeps the focused channel when it is still there (or the one [focusChannel] asked for). */
    fun setChannels(list: List<TvChannel>) {
        val keep = wanted?.takeIf { w -> list.any { it.id == w } }?.also { wanted = null } ?: rows.getOrNull(focusRow)?.channel?.id
        rows = list.map { c -> Row(c, rows.firstOrNull { it.channel.id == c.id }?.blocks ?: emptyList()) }
        focusRow = rows.indexOfFirst { it.channel.id == keep }.coerceAtLeast(0)
        rebuildEmpty()
        clampFocus()
        redraw()
    }

    fun setLogo(id: String, b: Bitmap) { logos[id] = b; grid.invalidate() }

    /**
     * The hours [start] … [end] (loaded so far, at most [max]) with the broadcasts per channel id. A new [start]
     * (Watch opened again later) moves the focus back to what runs now on the focused channel.
     */
    fun setGuide(start: Long, end: Long, max: Long, programs: Map<String, List<TvProgram>>) {
        val restart = start != windowStart
        windowStart = start
        loadedEnd = end
        maxEnd = max
        for (row in rows) {
            val list = programs[row.channel.id].orEmpty().filter { it.end > start && it.start < max }
            row.blocks = if (list.isEmpty()) emptyList() else withGaps(list.map { p ->
                val time = "${hm(p.start)}–${hm(p.end)}"
                Block(p, p.start, p.end, p.title, if (p.subtitle.isNullOrEmpty()) time else "$time · ${p.subtitle}")
            }, start, maxOf(end, list.last().end))
        }
        rebuildEmpty()
        if (restart) {
            val now = System.currentTimeMillis()
            focusTime = now
            visFrom = floorHalf(now).coerceAtLeast(start)
            drawFrom = visFrom.toDouble()
        }
        clampFocus()
        pickInRow(focusRow)
        ensureVisible()
        updateDescription()
        redraw()
    }

    /** Rows without any broadcast get one block over the whole window (OK plays the channel). */
    private fun rebuildEmpty() {
        val end = if (maxEnd > windowStart) maxEnd else windowStart + 6 * HOUR
        for (row in rows) if (row.blocks.none { it.program != null })
            row.blocks = listOf(Block(null, windowStart, end, emptyText, ""))
    }

    /**
     * The broadcasts with an empty block (no programme information) in every hole of at least [MIN_GAP] between
     * [from] and [to], so a row is continuous: Up/Down always find a block at the kept time and never jump ahead.
     */
    private fun withGaps(list: List<Block>, from: Long, to: Long): List<Block> {
        val out = ArrayList<Block>(list.size + 2)
        var t = from
        for (b in list) {
            if (b.start - t >= MIN_GAP) out += Block(null, t, b.start, emptyText, "")
            out += b
            t = maxOf(t, b.end)
        }
        if (to - t >= MIN_GAP) out += Block(null, t, to, emptyText, "")
        return out
    }

    /** Called every minute: the now line and the running highlight follow the clock. */
    fun tick() = redraw()

    private fun hm(ms: Long): String = ch.pburkhalter.navitv.util.TimeText.clock(ms)

    // ---- focus and scrolling ----------------------------------------------------------------------------------------

    private fun clampFocus() {
        focusRow = focusRow.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
        val n = rows.getOrNull(focusRow)?.blocks?.size ?: 0
        focusIdx = focusIdx.coerceIn(0, (n - 1).coerceAtLeast(0))
    }

    /**
     * In row [r]: the block at [focusTime], else the nearest one (rows are continuous, see [withGaps], so that is a
     * small hole away; the time position stays and the view does not jump).
     */
    private fun pickInRow(r: Int) {
        val blocks = rows.getOrNull(r)?.blocks ?: return
        var i = blocks.indexOfFirst { it.start <= focusTime && focusTime < it.end }
        if (i < 0) i = blocks.indices.minByOrNull { j ->
            val b = blocks[j]
            if (focusTime < b.start) b.start - focusTime else focusTime - b.end
        } ?: 0
        focusRow = r
        focusIdx = i.coerceAtLeast(0)
    }

    private val focused: Block? get() = rows.getOrNull(focusRow)?.blocks?.getOrNull(focusIdx)

    /** "SRF 1 · Tagesschau" (the API's state shows the focused view's description). */
    private fun updateDescription() {
        val row = rows.getOrNull(focusRow) ?: return
        contentDescription = row.channel.name + (focused?.program?.let { " · ${it.title}" } ?: "")
    }

    private fun moveRow(d: Int): Boolean {
        val n = focusRow + d
        if (n !in rows.indices) return false
        pickInRow(n)
        moved(rowChange = true)
        return true
    }

    private fun moveBlock(d: Int): Boolean {
        val blocks = rows.getOrNull(focusRow)?.blocks ?: return false
        val n = focusIdx + d
        if (n !in blocks.indices) {
            // Past the loaded hours: load more (the focus moves on once they are there).
            if (d > 0 && loadedEnd < maxEnd) onNeedMore?.invoke(minOf(maxEnd, loadedEnd + 3 * HOUR))
            return false
        }
        focusIdx = n
        // The time position for Up/Down: the block's visible start (a long block may start left of the view).
        val b = blocks[n]
        focusTime = maxOf(b.start, windowStart, if (b.start < visFrom && b.end > visFrom) visFrom else 0L)
        if (d > 0 && blocks[n].end > loadedEnd - HOUR && loadedEnd < maxEnd) onNeedMore?.invoke(minOf(maxEnd, loadedEnd + 3 * HOUR))
        moved()
        return true
    }

    private fun moved(rowChange: Boolean = false) {
        updateDescription()
        ensureVisible(rowChange) // scrolls (and redraws the grid) only when the block is not in view
        placeRing()
        onMoved?.invoke()
    }

    /**
     * Scrolls so the focused block's start and its row are in view: in half-hour steps with half an hour of context,
     * and by pages of rows with one row of context. Scrolling jumps (one redraw): a full redraw of the guide costs this
     * box's GPU ≈ 15 ms, so an animated scroll (9 such frames) would drop frames; the fairy's flight carries the motion.
     */
    private fun ensureVisible(rowChange: Boolean = false) {
        val b = focused ?: return
        var vf = visFrom
        if (b.start >= vf + spanMs - 25 * MIN) vf = floorHalf(b.start) - 30 * MIN
        if (b.end <= vf + 10 * MIN || b.start < vf && b.end <= vf + 30 * MIN) vf = floorHalf(maxOf(b.start, windowStart))
        // Up/Down never move the time by more than the visible width (a hole in a channel's data must not jump ahead).
        if (rowChange) vf = vf.coerceIn(visFrom - spanMs, visFrom + spanMs)
        vf = vf.coerceIn(windowStart, maxOf(windowStart, loadedEnd - spanMs))
        var top = topRow
        if (focusRow < top) top = maxOf(0, focusRow - visibleRows + 2)
        if (focusRow >= top + visibleRows) top = focusRow - 1
        top = top.coerceIn(0, maxOf(0, rows.size - visibleRows))
        if (vf == visFrom && top == topRow && drawFrom == vf.toDouble() && drawTop == top.toFloat()) return
        visFrom = vf
        topRow = top
        drawFrom = vf.toDouble()
        drawTop = top.toFloat()
        grid.invalidate()
    }

    /** Left on a row's first block leaves the guide instead of staying. */
    var leftExits = false

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> return moveRow(-1) // at the top: the tab bar takes the focus
            KeyEvent.KEYCODE_DPAD_DOWN -> { moveRow(1); return true }
            KeyEvent.KEYCODE_DPAD_LEFT -> return moveBlock(-1) || !leftExits
            KeyEvent.KEYCODE_DPAD_RIGHT -> { moveBlock(1); return true }
        }
        if (GlassCard.isConfirm(keyCode)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (GlassCard.isConfirm(keyCode)) {
            val row = rows.getOrNull(focusRow) ?: return true
            val b = focused ?: return true
            val p = b.program
            Sounds.play("select")
            if (p == null || p.start <= System.currentTimeMillis()) onPlay?.invoke(row.channel) else onLater?.invoke(row.channel, p)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        ring.invalidate()
    }

    /** The focused block (at its resting scroll position), for focus search out of the guide (Up → tab bar). */
    override fun getFocusedRect(out: Rect) {
        if (focusRect(visFrom.toDouble(), topRow.toFloat(), f)) out.set(f.left.toInt(), f.top.toInt(), f.right.toInt(), f.bottom.toInt())
        else super.getFocusedRect(out)
    }

    override fun fairyAnchor(pos: IntArray, out: FloatArray) {
        Ui.layoutPos(this, pos)
        if (!focusRect(visFrom.toDouble(), topRow.toFloat(), f)) f.set(cLeft, rowsTop, cLeft + 80.dp, rowsTop + rowH)
        out[0] = pos[0] + f.right - 8f.dp
        out[1] = pos[1] + f.top + 2f.dp
        out[2] = 0.42f
    }

    /** The focused block's rect for scroll position ([from], [top]), cut to the visible content; false when none. */
    private fun focusRect(from: Double, top: Float, out: RectF): Boolean {
        val b = focused ?: return false
        val y = rowsTop + (focusRow - top) * pitch
        val l = maxOf(x(b.start, from) + GAP_HALF, cLeft + 1f)
        val rr = minOf(x(b.end, from) - GAP_HALF, cRight - 1f)
        if (rr <= l) return false
        out.set(l, y, rr, y + rowH)
        return true
    }

    // ---- drawing ----------------------------------------------------------------------------------------------------

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // (The layers fill the guide; [ring] is one row high and placed by translationY.)
        cLeft = (edge + colW + colGap).toFloat()
        cRight = (w - edge).toFloat()
        rowsTop = (rulerH + 6.dp).toFloat()
        rowsBottom = h.toFloat()
        pxPerMs = (cRight - cLeft) / spanMs.toDouble()
        // The final row needs room for its focus rim, but no gap below it.
        val rowGap = pitch - rowH
        visibleRows = maxOf(1, floor((rowsBottom - rowsTop - focusRoom + rowGap) / pitch).toInt())
        // Only whole rows: the content (and the now line) ends with the last row that fits (none shows cut at the bottom).
        rowsBottom = minOf(rowsBottom, rowsTop + visibleRows * pitch - rowGap)
        ensureVisible()
    }

    private fun x(t: Long, from: Double): Float = (cLeft + (t - from) * pxPerMs).toFloat()

    private fun drawGrid(canvas: Canvas) {
        if (rows.isEmpty() || pxPerMs <= 0.0) return
        val from = drawFrom
        val to = from + spanMs
        val now = System.currentTimeMillis()
        val firstRow = floor(drawTop).toInt().coerceAtLeast(0)
        val lastRow = minOf(rows.size - 1, ceil(drawTop + (rowsBottom - rowsTop) / pitch).toInt())

        // Ruler: half-hour ticks and labels.
        canvas.save()
        canvas.clipRect(cLeft, 0f, cRight, rowsTop)
        var t = floorHalf(from.toLong())
        while (t <= to) {
            val tx = x(t, from)
            canvas.drawLine(tx, rulerH - 7f.dp, tx, rulerH.toFloat(), tickPaint)
            val label = tickLabels.getOrPut(t) { hm(t) }
            canvas.drawText(label, tx + 6f.dp, rulerH - 10f.dp, rulerPaint)
            t += 30 * MIN
        }
        canvas.restore()

        // Channel column.
        canvas.save()
        canvas.clipRect(0f, rowsTop - focusRoom, cLeft, rowsBottom)
        for (ri in firstRow..lastRow) {
            val row = rows[ri]
            val y = rowsTop + (ri - drawTop) * pitch
            r.set(edge.toFloat(), y, (edge + colW).toFloat(), y + rowH)
            fill.color = palette.cell
            canvas.drawRoundRect(r, radius, radius, fill)
            val c = row.channel
            if (row.number.isNotEmpty()) canvas.drawText(row.number, r.left + 10f.dp, r.centerY() - (numPaint.ascent() + numPaint.descent()) / 2, numPaint)
            val logo = logos[c.id]
            val bx = r.left + 36f.dp
            val bw = r.right - 10f.dp - bx
            val bh = rowH - 16f.dp
            if (logo != null) {
                val s = minOf(bw / logo.width, bh / logo.height)
                val lw = logo.width * s
                val lh = logo.height * s
                f.set(bx + (bw - lw) / 2, r.centerY() - lh / 2, bx + (bw + lw) / 2, r.centerY() + lh / 2)
                canvas.drawBitmap(logo, null, f, logoPaint)
            } else {
                if (row.nameW != bw) { row.name1 = TextUtils.ellipsize(c.name, namePaint, bw, TextUtils.TruncateAt.END).toString(); row.nameW = bw }
                canvas.drawText(row.name1, bx, r.centerY() - (namePaint.ascent() + namePaint.descent()) / 2, namePaint)
            }
        }
        canvas.restore()

        // Broadcasts (only the visible ones) and the now line.
        canvas.save()
        canvas.clipRect(cLeft, rowsTop - 2f.dp, cRight, rowsBottom)
        val nowX = x(now, from)
        val nowShown = nowX >= cLeft && nowX <= cRight
        // The now line behind the titles: the blocks' fills, the line, then their texts.
        for (part in PARTS) {
            if (part == TEXT && nowShown) canvas.drawLine(nowX, rowsTop - 2f.dp, nowX, rowsBottom, nowPaint)
            for (ri in firstRow..lastRow) {
                val row = rows[ri]
                val y = rowsTop + (ri - drawTop) * pitch
                for (b in row.blocks) {
                    if (b.end <= from) continue
                    if (b.start >= to) break
                    drawBlock(canvas, b, y, from, now, part)
                }
            }
        }
        canvas.restore()
        if (nowX >= cLeft && nowX <= cRight) canvas.drawCircle(nowX, rulerH.toFloat() + 1f.dp, 3.5f.dp, dotPaint)
    }

    /**
     * The focus (only while the guide has it): the focused row's channel cell a little lighter, and the visible part of
     * the focused block with a lighter fill and the rim centred on its edge, with the dark outer edge. In guide
     * coordinates (the strip is moved down by its translationY), drawn without the content clip.
     */
    private fun drawRing(canvas: Canvas) {
        if (!isFocused || rows.isEmpty()) return
        canvas.save()
        canvas.translate(0f, -ring.translationY)
        val y = rowsTop + (focusRow - drawTop) * pitch
        fill.color = palette.cellFocus
        r.set(edge.toFloat(), y, (edge + colW).toFloat(), y + rowH)
        canvas.drawRoundRect(r, radius, radius, fill)
        if (focusRect(drawFrom, drawTop, f)) {
            canvas.drawRoundRect(f, radius, radius, focusOuter)
            fill.color = palette.blockFocus
            canvas.drawRoundRect(f, radius, radius, fill)
            canvas.save()
            canvas.clipRect(f)
            val now = System.currentTimeMillis()
            val nowX = x(now, drawFrom)
            if (nowX in f.left..f.right) canvas.drawLine(nowX, f.top, nowX, f.bottom, nowPaint)
            focused?.let { drawBlock(canvas, it, y, drawFrom, now, TEXT) }
            canvas.restore()
            canvas.drawRoundRect(f, radius, radius, focusRim)
        }
        canvas.restore()
    }

    /** One broadcast: a flat translucent block (batches on the GPU), the running one lighter with its progress; [part] the fill or the texts. */
    private fun drawBlock(canvas: Canvas, b: Block, y: Float, from: Double, now: Long, part: Int) {
        val l = x(b.start, from) + GAP_HALF
        val rr = x(b.end, from) - GAP_HALF
        if (rr - l < 2f) return
        r.set(l, y, rr, y + rowH)
        val running = b.program != null && b.start <= now && now < b.end
        val past = b.program != null && b.end <= now
        if (part != TEXT) {
            fill.color = when { running -> palette.blockRunning; past || b.program == null -> palette.blockPast; else -> palette.block }
            canvas.drawRoundRect(r, radius, radius, fill)
            if (running) {
                val px = x(now, from).coerceIn(l, rr)
                fill.color = palette.progress
                canvas.drawRect(l + 4f.dp, r.bottom - 3f.dp, maxOf(l + 4f.dp, px - 1f.dp), r.bottom - 1.5f.dp, fill)
            }
            if (part == FILL) return
        }
        // Text sticks to the visible left edge, so a long broadcast keeps its title in view.
        val tx = maxOf(l, cLeft) + 10f.dp
        val avail = rr - tx - 8f.dp
        if (avail < 18f.dp) return
        val bucket = (avail / 8f.dp).toInt()
        if (b.cacheW != bucket) {
            val w = bucket * 8f.dp
            b.title1 = TextUtils.ellipsize(b.title, titlePaint, w, TextUtils.TruncateAt.END).toString()
            b.line21 = if (b.line2.isEmpty()) "" else TextUtils.ellipsize(b.line2, linePaint, w, TextUtils.TruncateAt.END).toString()
            b.cacheW = bucket
        }
        if (b.line21.isEmpty()) {
            canvas.drawText(b.title1, tx, r.centerY() - (titlePaint.ascent() + titlePaint.descent()) / 2, if (past) pastPaint else titlePaint)
        } else {
            canvas.drawText(b.title1, tx, y + 21f.dp, if (past) pastPaint else titlePaint)
            canvas.drawText(b.line21, tx, y + 38f.dp, linePaint)
        }
    }

    companion object {
        /** Visible time span. */
        const val SPAN_MIN = 120
        private const val MIN = 60_000L
        const val HOUR = 3600_000L
        /** Holes in a channel's data at least this long get an empty block. */
        private const val MIN_GAP = 10 * MIN
        /** What [drawBlock] draws. */
        private const val FILL = 1
        private const val TEXT = 2
        /** The two passes of the broadcasts: fills, then (over the now line) the texts. */
        private val PARTS = intArrayOf(FILL, TEXT)

        /** A text paint of the palette's [size] (px). */
        private fun paint(size: Float, face: android.graphics.Typeface, color: Int) =
            android.text.TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                textSize = size
                typeface = face
                this.color = color
            }

        /** The half hour at or before [t] (local time; all Swiss offsets are whole hours). */
        fun floorHalf(t: Long): Long = t - Math.floorMod(t, 30 * MIN)
    }
}

/**
 * The guide's colours and sizes in the design's tokens (docs/design.md → Live-TV): channel cells [cell], the
 * blocks, the focus rim [focusRim] with its dark edge [focusOuter]; [edge] the guide's left/right edge (px); the type
 * scale [titleSize] (titles, channel names) and [lineSize] (times, the ruler, numbers) in px; [focusRoom] the room the
 * focus needs around a row (px); [nowLine] the now line's own (calmer) colour while the ruler's dot keeps [now] (a dark
 * line over dark titles cuts them).
 */
class GuidePalette(
    val cell: Int,
    val cellFocus: Int,
    val block: Int,
    val blockRunning: Int,
    val blockPast: Int,
    val blockFocus: Int,
    val progress: Int,
    val now: Int,
    val tick: Int,
    val text: Int,
    val textDim: Int,
    val textFaint: Int,
    val focusRim: Int,
    val focusWidth: Float,
    val focusOuter: Int,
    val edge: Int,
    val titleSize: Float,
    val lineSize: Float,
    val focusRoom: Int,
    val nowLine: Int,
)
