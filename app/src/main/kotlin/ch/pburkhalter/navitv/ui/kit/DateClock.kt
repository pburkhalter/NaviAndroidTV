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
 * The time (big) over the date (small, muted), right-aligned: Fokus's header and the full-screen Start. Its texts are made
 * in [update] (once a minute); nothing allocates while drawing.
 */
@SuppressLint("ViewConstructor")
class DateClock(ctx: Context, private val th: Theme) : View(ctx) {
    private val time = textPaint(th.px(26f), th.ink, 400, Paint.Align.RIGHT)
    private val date = textPaint(th.px(18f), th.muted, 400, Paint.Align.RIGHT)
    private val cal = Calendar.getInstance()
    private val chars = CharArray(5)
    private var day = ""
    private var dayKey = -1

    /** Wide enough for the longest date of the year and the time (measured once). */
    fun wantedWidth(): Float = maxOf(time.measureText("00:00"), date.measureText(LONGEST_DATE)) + th.px(2f)

    /** Told the text's width (time or today's date, the wider) when the day changes. */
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
            // „Mo., 1. Dezember“ in the UI language (the locale's own order for weekday, day and month).
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, "EEEdMMMM")
            day = java.text.SimpleDateFormat(pattern, I18n.locale).format(cal.time)
            onWidth?.invoke(maxOf(time.measureText("00:00"), date.measureText(day)))
        }
        contentDescription = String(chars)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawText(chars, 0, 5, width.toFloat(), th.px(28f), time)
        canvas.drawText(day, width.toFloat(), th.px(54f), date)
    }

    override fun hasOverlappingRendering() = false

    private companion object {
        /** The widest date the clock shows (German: weekday, day, month). */
        const val LONGEST_DATE = "Mi., 30. September"
    }
}
