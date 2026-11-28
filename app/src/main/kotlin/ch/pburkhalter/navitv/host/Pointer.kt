package ch.pburkhalter.navitv.host

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup

/**
 * A mouse (or the emulator's touch screen) on a remote-control UI (owner 2026-11-25: „Maus geht gar nicht, Absicht?“):
 * the pointer drives the same focus as the D-pad, so every page and the fairy keep working unchanged.
 * Pointing at an item focuses it, a click (or a tap) is OK on the item under the pointer, the right button is Back, the
 * wheel moves the focus up and down (and sideways with a horizontal wheel). Hit tests use each item's focus rectangle
 * ([View.getFocusedRect]: the controls draw their glow in a larger room, which overlaps their neighbours).
 *
 * The activity hands it its pointer events ([hover], [touch], [scroll]); [keys] sends the synthetic keys through the
 * activity's own key path, [back] is the remote's Back. Nothing runs without a pointer.
 */
class Pointer(
    private val root: () -> View,
    private val keys: (KeyEvent) -> Unit,
    private val back: () -> Unit,
    /** A view that never takes the pointer's focus (Start's 1 px parking view). */
    private val skip: () -> View?,
) {
    private val rect = Rect()
    /** The item a press began on: OK only when it is released over the same one. */
    private var pressed: View? = null
    private var backPress = false

    /** The mouse moved: the item under it takes the focus (no change while it stays on the same item). */
    fun hover(e: MotionEvent) {
        val v = itemAt(e.x, e.y) ?: return
        if (!v.isFocused) v.requestFocus()
    }

    /** A press or tap (mouse buttons or touch screen); true: handled, the views get none of it. */
    fun touch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                backPress = e.isFromSource(InputDevice.SOURCE_MOUSE) && e.buttonState and MotionEvent.BUTTON_SECONDARY != 0
                pressed = if (backPress) null else itemAt(e.x, e.y)
            }
            MotionEvent.ACTION_UP -> {
                if (backPress) { backPress = false; back(); return true }
                val v = pressed ?: return true
                pressed = null
                if (itemAt(e.x, e.y) !== v) return true
                // A tap put the window into touch mode, where these views give up the focus: take it back with them.
                if (v.isInTouchMode) v.requestFocusFromTouch() else if (!v.isFocused) v.requestFocus()
                press(KeyEvent.KEYCODE_DPAD_CENTER)
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; backPress = false }
        }
        return true
    }

    /** The wheel: one notch is one D-pad step (vertical first). */
    fun scroll(e: MotionEvent): Boolean {
        val v = e.getAxisValue(MotionEvent.AXIS_VSCROLL)
        val h = e.getAxisValue(MotionEvent.AXIS_HSCROLL)
        when {
            v > 0f -> press(KeyEvent.KEYCODE_DPAD_UP)
            v < 0f -> press(KeyEvent.KEYCODE_DPAD_DOWN)
            h > 0f -> press(KeyEvent.KEYCODE_DPAD_RIGHT)
            h < 0f -> press(KeyEvent.KEYCODE_DPAD_LEFT)
            else -> return false
        }
        return true
    }

    private fun press(code: Int) {
        val t = SystemClock.uptimeMillis()
        keys(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        keys(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    /** The topmost focusable item whose focus rectangle holds x, y (window coordinates). */
    private fun itemAt(x: Float, y: Float): View? = find(root(), x, y)

    private fun find(v: View, x: Float, y: Float): View? {
        if (v.visibility != View.VISIBLE || v.alpha == 0f) return null
        if (v is ViewGroup && v.descendantFocusability != ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
            // Children drawn last lie on top: they are asked first.
            for (i in v.childCount - 1 downTo 0) {
                val c = v.getChildAt(i)
                find(c, x + v.scrollX - c.left - c.translationX, y + v.scrollY - c.top - c.translationY)?.let { return it }
            }
        }
        if (!v.isFocusable || !v.isEnabled || v === skip()) return null
        v.getFocusedRect(rect)
        return v.takeIf { rect.contains(x.toInt() + v.scrollX, y.toInt() + v.scrollY) }
    }
}
