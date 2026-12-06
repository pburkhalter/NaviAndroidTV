package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.theme.Theme
import java.util.Calendar

/**
 * The time (big) over the date (small, muted), right-aligned: the full-screen Start. [oneLine] (Fokus's header, owner
 * 2026-12-06: „in Kurzform auf eine Zeile hinter die Zeit, z.B. ‚11:18  So. 06.12'“): the time, then the short date
 * ([shortPattern]: weekday and day.month in the UI language's order) on the same baseline in the lighter muted style,
 * centred in the view's height. Its texts are made in [update] (once a minute); nothing allocates while drawing.
 */
@SuppressLint("ViewConstructor")
class DateClock(ctx: Context, private val th: Theme, private val oneLine: Boolean = false) : View(ctx) {
    private val time = textPaint(th.px(26f), th.ink, 400, Paint.Align.RIGHT)
    private val date = textPaint(th.px(if (oneLine) 20f else 18f), th.muted, 400, Paint.Align.RIGHT)
    private val cal = Calendar.getInstance()
    private val chars = CharArray(5)
    private var day = ""
    private var dayKey = -1
    /** One line: the date's width plus the gap (the time ends there). */
    private var dayW = 0f
    private val gap = th.px(12f)

    /** Wide enough for the longest date of the year and the time (measured once). */
    fun wantedWidth(): Float = (if (oneLine) time.measureText("00:00") + gap + longestShort()
        else maxOf(time.measureText("00:00"), date.measureText(LONGEST_DATE))) + th.px(2f)

    /** Told the text's width (time or today's date, the wider; one line: both) when the day changes. */
    var onWidth: ((Float) -> Unit)? = null

    init { isFocusable = false }

    /** Shows the time now (the date's text only when the day changed). */
    fun update() {
        cal.timeInMillis = System.currentTimeMillis()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        chars[0] = '0' + h / 10; chars[1] = '0' + h % 10; chars[2] = ':'; chars[3] = '0' + m / 10; chars[4] = '0' + m % 10
        val d = cal.get(Calendar.DAY_OF_YEAR)
        if (d != dayKey) {
            dayKey = d
            day = format(cal.time)
            dayW = date.measureText(day) + gap
            onWidth?.invoke(if (oneLine) time.measureText("00:00") + dayW else maxOf(time.measureText("00:00"), date.measureText(day)))
        }
        contentDescription = "${String(chars)} $day"
        invalidate()
    }

    /** „Mo., 1. Dezember“ (two lines) or „Mo. 01.12“ (one line), in the UI language. */
    private fun format(at: java.util.Date): String {
        val skeleton = if (oneLine) "EEEddMM" else "EEEdMMMM"
        var pattern = android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, skeleton)
        if (oneLine) pattern = shortPattern(pattern)
        return java.text.SimpleDateFormat(pattern, I18n.locale).format(at)
    }

    /** The widest short date of a week's days (one line's room; the digits are as wide as each other). */
    private fun longestShort(): Float {
        val c = Calendar.getInstance()
        c.set(2026, Calendar.SEPTEMBER, 21)
        return (0 until 7).maxOf { if (it > 0) c.add(Calendar.DAY_OF_MONTH, 1); date.measureText(format(c.time)) }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        if (oneLine) {
            val base = height / 2f - (time.ascent() + time.descent()) / 2
            canvas.drawText(day, w, base, date)
            canvas.drawText(chars, 0, 5, w - dayW, base, time)
            return
        }
        canvas.drawText(chars, 0, 5, w, th.px(28f), time)
        canvas.drawText(day, w, th.px(54f), date)
    }

    override fun hasOverlappingRendering() = false

    private companion object {
        /** The widest date the two lines show (German: weekday, day, month). */
        const val LONGEST_DATE = "Mi., 30. September"
    }
}

/**
 * The locale's best pattern for weekday, day and month („EEE, dd.MM.“, „EEE, MM/dd“) made short for [DateClock]'s one
 * line: no commas, single spaces, no closing dot („EEE dd.MM“, „EEE MM/dd“ → „So. 06.12“, „Sun 12/06“). Pure.
 */
fun shortPattern(best: String): String = best.replace(",", "").replace(Regex("\\s+"), " ").trim().trimEnd('.').trim()
