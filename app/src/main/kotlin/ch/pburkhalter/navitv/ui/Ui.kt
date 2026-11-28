package ch.pburkhalter.navitv.ui

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Screen metrics. The box renders 1920x1080 at density 2 (960x540 dp). */
object Ui {
    var density = 2f
        private set
    var screenW = 1920
        private set
    var screenH = 1080
        private set

    fun init(ctx: Context) {
        val m = ctx.resources.displayMetrics
        density = m.density
        screenW = maxOf(m.widthPixels, m.heightPixels)
        screenH = minOf(m.widthPixels, m.heightPixels)
    }

    /** Re-records [v] and everything in it (what samples the background drew with the old one). */
    fun invalidateAll(v: View) {
        v.invalidate()
        if (v is ViewGroup) for (i in 0 until v.childCount) invalidateAll(v.getChildAt(i))
    }

    /** Whether [v] and all its parents are VISIBLE: like isShown, but also before the window is attached (onCreate). */
    fun visibleChain(v: View): Boolean {
        var p: Any? = v
        while (p is View) {
            if (p.visibility != View.VISIBLE) return false
            p = p.parent
        }
        return true
    }

    /** Whether [v] is [group] or inside it. */
    fun contains(group: View, v: View): Boolean {
        var p: Any? = v
        while (p is View) {
            if (p === group) return true
            p = p.parent
        }
        return false
    }

    /**
     * Position of [v] in window coordinates from layout and scroll only, ignoring translation and scale. This is the
     * resting place of a view, so targets do not jump while a screen slides in or a tile scales on focus.
     */
    fun layoutPos(v: View, out: IntArray) {
        var x = v.left
        var y = v.top
        var p = v.parent
        while (p is ViewGroup) {
            x += p.left - p.scrollX
            y += p.top - p.scrollY
            p = p.parent
        }
        out[0] = x
        out[1] = y
    }
}

val Int.dp: Int get() = (this * Ui.density + 0.5f).toInt()
val Float.dp: Float get() = this * Ui.density

object Fonts {
    // Android 12's Roboto is a variable font, so any weight renders natively.
    val regular: Typeface = Typeface.create(Typeface.SANS_SERIF, 400, false)
    val medium: Typeface = Typeface.create(Typeface.SANS_SERIF, 500, false)
    val semibold: Typeface = Typeface.create(Typeface.SANS_SERIF, 600, false)
    val bold: Typeface = Typeface.create(Typeface.SANS_SERIF, 700, false)
}

object Colors {
    const val TEXT = 0xFFFFFFFF.toInt()
    const val TEXT_DIM = 0xFFC6CEE4.toInt()
    // Transparent frosted glass like the mockup: a light veil over the blurred background, barely darkened.
    const val GLASS_TINT = 0x17FFFFFF
    const val GLASS_TINT_FOCUS = 0x1FFFFFFF
    const val GLASS_SHADE = 0x1A0A0E1E
    const val FOCUS_BORDER = 0xFAFFFFFF.toInt()
    const val GLOW = 0xFFDCE8FF.toInt()
}

fun label(
    ctx: Context,
    text: CharSequence,
    sizeSp: Float,
    face: Typeface = Fonts.regular,
    color: Int = Colors.TEXT,
): TextView = TextView(ctx).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    typeface = face
    setTextColor(color)
    includeFontPadding = false
    isFocusable = false
    setSingleLine(true)
}
