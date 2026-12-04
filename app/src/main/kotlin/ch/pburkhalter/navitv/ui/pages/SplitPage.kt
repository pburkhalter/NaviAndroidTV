package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * The design's split view (render.py layout "split-list": 13 album, 52 playlist, 15/45/46 console details): a calm
 * panel on the left (a big line, a muted line, two lines of text, the primary action) and a list on the right under
 * its label (rows with ›, 82 px, 100 apart, a [RecyclingGrid] of one column, so long track lists stay cheap).
 * Right from the action enters the list at its focused row, Left from a row returns to the action.
 */
@SuppressLint("ViewConstructor")
abstract class SplitPage(host: StackHost, playIcon: Boolean) : StackPage(host) {
    protected val backItem = back()
    protected val head = heading("", "")
    protected val hero: BaselineText
    protected val meta: BaselineText
    protected val desc: BaselineText
    protected val action = TextButton(context, th, "", primary = true, play = playIcon)
    /** A second action under the first one ("Zufallswiedergabe"), hidden unless a page gives it a label. */
    protected val second = TextButton(context, th, "", primary = false)
    protected val listX = m + px(646f)
    protected val listLabel: BaselineText
    /** A line in place of the list (a playlist that plays as a whole, nothing found). */
    protected val note: BaselineText
    protected val list: RecyclingGrid<ListRow>

    init {
        // The panel (render.py: x margin, y 278, 570 × 540, '#ffffff44', radius 28): one calm view.
        put(PanelSurface(context, th.panel, th.panelRadius), m, px(278f), px(570f), px(540f))
        val x = m + px(36f)
        hero = text(textPaint(th.displaySmall, th.ink, 700), x, px(350f), px(498f))
        meta = text(textPaint(th.body, th.muted), x, px(398f), px(498f))
        desc = text(textPaint(th.body, th.ink), x, px(453f), px(498f), maxLines = 2)
        item(action, x, px(520f), px(160f), th.buttonHeight)
        // Under the primary action inside the panel (the design's 13 names it; render.py's split list draws one action).
        item(second, x, px(604f), px(160f), th.buttonHeight)
        second.visibility = INVISIBLE
        listLabel = text(textPaint(th.section, th.ink, 700), listX, px(302f), right - listX)
        note = text(textPaint(th.body, th.muted), listX, px(372f), right - listX, maxLines = 2)
        val pad = rimPad(th)
        list = RecyclingGrid(context, 1, right - listX, px(82f), 0f, px(100f), {
            ListRow(context, th, valueRight = true).also { r ->
                r.link = true
                r.onClick = { rowClicked(r) }
                keys(r) { code -> code == KeyEvent.KEYCODE_DPAD_LEFT && action.visibility == VISIBLE && action.requestFocus() }
            }
        }) { c, i -> bindRow(c, i) }
        put(list, listX - pad, px(332f) - pad, right - listX + 2 * pad, rowsHeight(th, px(332f), px(82f), px(100f)))
        // Right, and Down from the lowest action, go to the list's row (the first on a new page), never to whichever
        // row the geometry finds beside the button.
        keys(action) { code ->
            (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN && second.visibility != VISIBLE) &&
                list.count > 0 && list.focusCurrent()
        }
        keys(second) { code -> (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_DOWN) && list.count > 0 && list.focusCurrent() }
    }

    /** Sets the second action's label ("" hides it) and what it does. */
    protected fun secondLabel(label: String, onClick: () -> Unit = {}) {
        if (label.isEmpty() && second.isFocused && action.visibility == VISIBLE) action.requestFocus()
        second.label = label
        second.onClick = onClick
        resize(second, second.widthFor())
        second.visibility = if (label.isEmpty()) INVISIBLE else VISIBLE
    }

    /** Sets the action's label and fits its pill to it. */
    protected fun actionLabel(label: String) {
        action.label = label
        resize(action, action.widthFor())
        action.visibility = if (label.isEmpty()) INVISIBLE else VISIBLE
    }

    override fun defaultFocus(): View? =
        list.cellFor(list.focusIndex)?.takeIf { list.ready() } ?: action.takeIf { it.visibility == VISIBLE } ?: backItem

    protected abstract fun bindRow(c: ListRow, i: Int)

    protected abstract fun rowClicked(c: ListRow)
}
