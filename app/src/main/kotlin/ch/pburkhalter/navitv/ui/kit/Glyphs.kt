package ch.pburkhalter.navitv.ui.kit

import android.graphics.Paint
import android.graphics.Path
import ch.pburkhalter.navitv.core.t

/** The design's line icons (24-unit outlines, 2 units wide, round ends), added to a [Path] at a size and place. */
internal object Glyphs {
    const val WIDE = 0
    const val POSTER = 1
    const val LIST = 2
    const val COMPACT = 3
    const val SORT = 4
    const val FILTER = 5
    const val STAR = 6
    const val CHECK = 7
    // Ansehen's actions (owner 2026-11-29, drafts c1/c2/d1: the header tools' clean lines).
    const val PLAY = 8
    const val START = 9
    const val REMOVE = 10
    const val CHEVRON = 11
    const val DOWN = 12
    const val UP = 13
    const val BOOKMARK = 14
    const val TRAILER = 15
    const val SHUFFLE = 16
    const val CALENDAR = 17
    const val TICK = 18
    const val RING = 19
    const val UPDOWN = 20
    const val STACK = 21
    // Requests (owner 2026-11-29, H2, drafts s1–s4).
    const val PLUS = 22
    const val WARN = 23
    /** A circle whose left half [addFill] fills (◐ „Teilweise verfügbar“). */
    const val HALF = 24
    const val CLOCK = 25
    const val DOWNLOAD = 26
    const val SEARCH = 27
    const val PHONE = 28
    // Musik (owner 2026-11-29, variant A + C + D).
    const val PREVIOUS = 29
    const val NEXT = 30
    const val PAUSE = 31
    /** ⛶ „Player öffnen“: two diagonal arrows apart. */
    const val EXPAND = 32
    const val SPEAKER = 33
    const val PEOPLE = 34
    const val WIFI = 35
    /** ≡ with dots: a container's tracks („Album öffnen“). */
    const val LINES = 36
    const val MINUS = 37

    /** Adds [kind] scaled to [size] px with its box's top left at [x], [y]. */
    fun add(out: Path, kind: Int, x: Float, y: Float, size: Float) {
        val s = size / 24f
        fun rr(l: Float, t: Float, w: Float, h: Float, r: Float) =
            out.addRoundRect(x + l * s, y + t * s, x + (l + w) * s, y + (t + h) * s, r * s, r * s, Path.Direction.CW)
        fun poly(vararg p: Float) {
            out.moveTo(x + p[0] * s, y + p[1] * s)
            var i = 2
            while (i < p.size) { out.lineTo(x + p[i] * s, y + p[i + 1] * s); i += 2 }
        }
        fun curve(vararg p: Float) = out.curveTo24(x, y, s, *p)
        when (kind) {
            WIDE -> { rr(2.5f, 4.5f, 8.5f, 6.2f, 1.4f); rr(13f, 4.5f, 8.5f, 6.2f, 1.4f); rr(2.5f, 13.3f, 8.5f, 6.2f, 1.4f); rr(13f, 13.3f, 8.5f, 6.2f, 1.4f) }
            POSTER -> { rr(2.2f, 3.5f, 5.4f, 17f, 1.3f); rr(9.3f, 3.5f, 5.4f, 17f, 1.3f); rr(16.4f, 3.5f, 5.4f, 17f, 1.3f) }
            LIST -> {
                rr(2.5f, 4f, 5f, 4f, 1f); rr(2.5f, 10f, 5f, 4f, 1f); rr(2.5f, 16f, 5f, 4f, 1f)
                poly(11f, 6f, 21.5f, 6f); poly(11f, 12f, 21.5f, 12f); poly(11f, 18f, 21.5f, 18f)
            }
            COMPACT -> for (ty in floatArrayOf(3.5f, 13.1f)) for (tx in floatArrayOf(2.5f, 7.8f, 13.1f, 18.4f)) rr(tx, ty, 4f, 7.4f, 0.9f)
            SORT -> { poly(7f, 20f, 7f, 4f); poly(3.5f, 7.5f, 7f, 4f, 10.5f, 7.5f); poly(17f, 4f, 17f, 20f); poly(13.5f, 16.5f, 17f, 20f, 20.5f, 16.5f) }
            FILTER -> { poly(3f, 6f, 21f, 6f); poly(6.5f, 12f, 17.5f, 12f); poly(10f, 18f, 14f, 18f) }
            STAR -> { poly(12f, 3.2f, 14.7f, 8.7f, 20.7f, 9.6f, 16.35f, 13.85f, 17.35f, 19.85f, 12f, 17f, 6.65f, 19.85f, 7.65f, 13.85f, 3.3f, 9.6f, 9.3f, 8.7f); out.close() }
            CHECK -> poly(5f, 12.5f, 9.5f, 17f, 19f, 7.5f)
            PLAY -> { poly(6f, 3f, 20f, 12f, 6f, 21f); out.close() }
            START -> { poly(4f, 4f, 4f, 20f); poly(20f, 4f, 9f, 12f, 20f, 20f); out.close() }
            REMOVE -> { poly(5f, 5f, 19f, 19f); poly(19f, 5f, 5f, 19f) }
            CHEVRON -> poly(8.5f, 4f, 16.5f, 12f, 8.5f, 20f)
            DOWN -> poly(5f, 8.5f, 12f, 15.5f, 19f, 8.5f)
            UP -> poly(5f, 15.5f, 12f, 8.5f, 19f, 15.5f)
            BOOKMARK -> { poly(5.5f, 2f, 18.5f, 2f, 18.5f, 22f, 12f, 16.5f, 5.5f, 22f); out.close() }
            TRAILER -> {
                poly(2f, 3.5f, 22f, 3.5f, 22f, 20.5f, 2f, 20.5f); out.close()
                poly(6.5f, 3.5f, 6.5f, 20.5f); poly(17.5f, 3.5f, 17.5f, 20.5f)
                poly(2f, 9f, 6.5f, 9f); poly(2f, 15f, 6.5f, 15f); poly(17.5f, 9f, 22f, 9f); poly(17.5f, 15f, 22f, 15f)
            }
            SHUFFLE -> {
                poly(2f, 6f, 5.5f, 6f); curve(11f, 6f, 13f, 18f, 18.5f, 18f); out.lineTo(x + 22f * s, y + 18f * s)
                poly(2f, 18f, 5.5f, 18f); curve(11f, 18f, 13f, 6f, 18.5f, 6f); out.lineTo(x + 22f * s, y + 6f * s)
                poly(18.5f, 2.5f, 22f, 6f, 18.5f, 9.5f); poly(18.5f, 14.5f, 22f, 18f, 18.5f, 21.5f)
            }
            CALENDAR -> {
                poly(3f, 5.5f, 21f, 5.5f, 21f, 21f, 3f, 21f); out.close()
                poly(3f, 10.5f, 21f, 10.5f); poly(7.5f, 2.5f, 7.5f, 7.5f); poly(16.5f, 2.5f, 16.5f, 7.5f)
            }
            TICK -> poly(3.5f, 12.5f, 9.5f, 18.5f, 21f, 5f)
            RING -> out.addCircle(x + 12f * s, y + 12f * s, 9.5f * s, Path.Direction.CW)
            UPDOWN -> { poly(6.5f, 9f, 12f, 3.5f, 17.5f, 9f); poly(6.5f, 15f, 12f, 20.5f, 17.5f, 15f) }
            STACK -> { poly(2.5f, 7.5f, 16.5f, 7.5f, 16.5f, 20.5f, 2.5f, 20.5f); out.close(); poly(7f, 3f, 21.5f, 3f, 21.5f, 16.5f) }
            PLUS -> { poly(12f, 4.5f, 12f, 19.5f); poly(4.5f, 12f, 19.5f, 12f) }
            WARN -> {
                poly(12f, 3f, 22f, 20.5f, 2f, 20.5f); out.close()
                poly(12f, 9.5f, 12f, 14f); out.addCircle(x + 12f * s, y + 17.2f * s, 0.4f * s, Path.Direction.CW)
            }
            HALF -> out.addCircle(x + 12f * s, y + 12f * s, 9f * s, Path.Direction.CW)
            CLOCK -> { out.addCircle(x + 12f * s, y + 12f * s, 9.5f * s, Path.Direction.CW); poly(12f, 6.5f, 12f, 12f, 15.5f, 14.5f) }
            DOWNLOAD -> { poly(12f, 3f, 12f, 15f); poly(6.5f, 10f, 12f, 15.5f, 17.5f, 10f); poly(4f, 20.5f, 20f, 20.5f) }
            SEARCH -> { out.addCircle(x + 10.5f * s, y + 10.5f * s, 6.5f * s, Path.Direction.CW); poly(15.5f, 15.5f, 20.5f, 20.5f) }
            PHONE -> { rr(6f, 2.5f, 12f, 19f, 2.5f); poly(10.5f, 18f, 13.5f, 18f) }
            PREVIOUS -> { poly(5f, 5f, 5f, 19f); poly(19f, 5f, 9f, 12f, 19f, 19f); out.close() }
            NEXT -> { poly(19f, 5f, 19f, 19f); poly(5f, 5f, 15f, 12f, 5f, 19f); out.close() }
            PAUSE -> { poly(8f, 5f, 8f, 19f); poly(16f, 5f, 16f, 19f) }
            EXPAND -> { poly(14f, 3.5f, 20.5f, 3.5f, 20.5f, 10f); poly(20.5f, 3.5f, 14f, 10f); poly(10f, 20.5f, 3.5f, 20.5f, 3.5f, 14f); poly(3.5f, 20.5f, 10f, 14f) }
            SPEAKER -> {
                poly(3.5f, 9f, 7.5f, 9f, 12.5f, 4.5f, 12.5f, 19.5f, 7.5f, 15f, 3.5f, 15f); out.close()
                out.addArc(x + 9f * s, y + 8f * s, x + 17f * s, y + 16f * s, -50f, 100f)
                out.addArc(x + 8f * s, y + 4.5f * s, x + 21f * s, y + 19.5f * s, -50f, 100f)
            }
            PEOPLE -> {
                out.addCircle(x + 9f * s, y + 8f * s, 3.5f * s, Path.Direction.CW)
                poly(2.5f, 20f); curve(2.5f, 15.5f, 5.5f, 13.5f, 9f, 13.5f); curve(12.5f, 13.5f, 15.5f, 15.5f, 15.5f, 20f)
                out.addArc(x + 13.5f * s, y + 4.5f * s, x + 20.5f * s, y + 11.5f * s, -100f, 200f)
                poly(17f, 13.6f); curve(19.8f, 14.2f, 21.5f, 16.2f, 21.5f, 20f)
            }
            WIFI -> {
                out.addArc(x + 2f * s, y + 5f * s, x + 22f * s, y + 25f * s, -135f, 90f)
                out.addArc(x + 5.5f * s, y + 8.5f * s, x + 18.5f * s, y + 21.5f * s, -135f, 90f)
                out.addArc(x + 9f * s, y + 12f * s, x + 15f * s, y + 18f * s, -135f, 90f)
                out.addCircle(x + 12f * s, y + 19.5f * s, 0.6f * s, Path.Direction.CW)
            }
            MINUS -> poly(5f, 12f, 19f, 12f)
            LINES -> {
                for (ly in floatArrayOf(6f, 12f, 18f)) { out.addCircle(x + 4f * s, y + ly * s, 0.5f * s, Path.Direction.CW); poly(8.5f, ly, 20.5f, ly) }
            }
        }
    }

    /** The filled part of [kind] (only [HALF]: its left half), for a paint that fills; nothing for the others. */
    fun addFill(out: Path, kind: Int, x: Float, y: Float, size: Float) {
        if (kind != HALF) return
        val s = size / 24f
        out.arcTo(x + 3f * s, y + 3f * s, x + 21f * s, y + 21f * s, 90f, 180f, true)
        out.close()
    }

    /** One cubic from the path's current point (24-unit coordinates, see [add]). */
    private fun Path.curveTo24(x: Float, y: Float, s: Float, vararg p: Float) =
        cubicTo(x + p[0] * s, y + p[1] * s, x + p[2] * s, y + p[3] * s, x + p[4] * s, y + p[5] * s)

    /** The paint for icons of [size] px: the design's 2-unit stroke; [fill] for the star. */
    fun paint(size: Float, color: Int, fill: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = if (fill) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        strokeWidth = 2f * size / 24f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
}

/** [color] at [alpha] (0..255). */
internal fun withAlpha(color: Int, alpha: Int): Int = (color and 0xFFFFFF) or (alpha shl 24)
