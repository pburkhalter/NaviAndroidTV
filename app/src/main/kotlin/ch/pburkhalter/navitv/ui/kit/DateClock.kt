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
 * The clock of Fokus's header and the full-screen Start, one and the same (owner 2026-12-06: „in Kurzform auf eine
 * Zeile hinter die Zeit, z.B. ‚11:18  So. 06.12'“; „Start analog Seiten“): the time, then the short date ([shortPattern]:
 * weekday and day.month in the UI language's order) on the same baseline in the lighter muted style, right-aligned and
 * centred in the view's height. Its texts are made in [update] (once a minute); nothing allocates while drawing.
 */
@SuppressLint("ViewConstructor")
class DateClock(ctx: Context, private val th: Theme) : View(ctx) {
    private val time = textPaint(th.px(26f), th.ink, 400, Paint.Align.RIGHT)
    private val date = textPaint(th.px(20f), th.muted, 400, Paint.Align.RIGHT)
    private val cal = Calendar.getInstance()
    private val chars = CharArray(5)
    private var day = ""
    private var dayKey = -1
    /** The date's width plus the gap (the time ends there). */
    private var dayW = 0f
    private val gap = th.px(12f)

    /** Wide enough for the time and the longest short date of a week (measured once). */
    fun wantedWidth(): Float = time.measureText("00:00") + gap + longestShort() + th.px(2f)

    /** Told the text's width (the time and today's date) when the day changes. */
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
            onWidth?.invoke(time.measureText("00:00") + dayW)
        }
        contentDescription = "${String(chars)} $day"
        invalidate()
    }

    /** „So. 06.12“ in the UI language. */
    private fun format(at: java.util.Date): String {
        val pattern = shortPattern(android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, "EEEddMM"))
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
        val base = height / 2f - (time.ascent() + time.descent()) / 2
        canvas.drawText(day, w, base, date)
        canvas.drawText(chars, 0, 5, w - dayW, base, time)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * The locale's best pattern for weekday, day and month („EEE, dd.MM.“, „EEE, MM/dd“) made short for [DateClock]'s one
 * line: no commas, single spaces, no closing dot („EEE dd.MM“, „EEE MM/dd“ → „So. 06.12“, „Sun 12/06“). Pure.
 */
fun shortPattern(best: String): String = best.replace(",", "").replace(Regex("\\s+"), " ").trim().trimEnd('.').trim()
