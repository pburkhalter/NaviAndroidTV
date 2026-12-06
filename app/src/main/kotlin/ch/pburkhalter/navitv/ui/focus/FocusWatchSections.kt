package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.LiveSection
import ch.pburkhalter.navitv.ui.pages.RequestsSection
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * Ansehen's Live-TV in Fokus (mockup `live_tv.png`, path „Home · Live-TV“): the programme guide over the page's width
 * under the header, Klar's guide ([LiveSection]: one view group, a grid layer redrawn only on scroll/data/minute) in
 * Fokus's tokens; it runs only while the view shows.
 */
@SuppressLint("ViewConstructor")
internal class FocusLivePage(host: StackHost) : StackPage(host) {
    private val live = LiveSection(this)

    override val crumb: String? get() = Nav.get(FocusWatchScreen.LIVE)?.title?.invoke()

    init {
        putTvContent(live, px(FocusHeader.HEIGHT + 22f))
    }

    override fun defaultFocus(): View = live.guide

    override fun onShown() { live.start() }

    override fun onHidden() {
        live.stop()
        super.onHidden()
    }
}

/**
 * Ansehen's Anfragen in Fokus (mockups `anfragen_entdecken`, `anfragen_meine`, path „Home · Anfragen“): the tabs
 * Entdecken · Meine Anfragen as text tabs under the header, the section's content from Klar's [RequestsSection]
 * (Seerr's titles, the request and problem sheets) in Fokus's tokens.
 */
@SuppressLint("ViewConstructor")
internal class FocusRequestsPage(host: StackHost) : StackPage(host) {
    private val section = RequestsSection(this, inlineSearch = false)
    private val tabs = ArrayList<TextTab>()
    private var pendingArt: String? = null
    private val settle = Runnable {
        if (art != pendingArt) {
            art = pendingArt
            host.artChanged(this)
        }
    }

    override var art: String? = null
        private set

    override val crumb: String? get() = Nav.get(FocusWatchScreen.REQUESTS)?.title?.invoke()

    init {
        addView(section, FrameLayout.LayoutParams(-1, -1))
        var x = m - px(16f)
        listOf(t("requests.tab.discover"), t("requests.tab.mine")).forEachIndexed { i, l ->
            val tab = TextTab(context, th, l)
            item(tab, x, px(136f), tab.wantedWidth, px(56f))
            tab.onClick = { choose(i) }
            keys(tab) { code ->
                when (code) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> section.focusFirst()
                    KeyEvent.KEYCODE_DPAD_UP -> FocusHeader.sectionPart(act.root)?.requestFocus() == true
                    else -> false
                }
            }
            tabs += tab
            x += tab.wantedWidth + px(12f)
        }
        section.onUp = { tabs.getOrNull(section.tab)?.requestFocus() == true }
        section.onTitleFocus = { title ->
            pendingArt = ThemeArt.artOf(th, title.backdrop ?: title.poster)
            removeCallbacks(settle)
            if (pendingArt != art) postDelayed(settle, 300L)
        }
        tabs[0].chosen = true
    }

    private fun choose(i: Int) {
        tabs.forEachIndexed { j, t -> t.chosen = j == i }
        if (section.tab == i) return
        section.show(i)
        section.load(force = i == RequestsSection.MINE)
    }

    override fun defaultFocus(): View? = section.first() ?: headerDown()

    override fun headerDown(): View? = tabs.getOrNull(section.tab)

    override fun onShown() {
        // „Meine Anfragen ›“ elsewhere (a title's page): this tab first.
        RequestsSection.nextTab.takeIf { it >= 0 }?.let { tab -> RequestsSection.nextTab = -1; tabs.forEachIndexed { j, t -> t.chosen = j == tab }; section.show(tab) }
        section.load(force = section.tab == RequestsSection.MINE)
    }

    override fun onHidden() { removeCallbacks(settle) }
}

/**
 * A text tab (the seasons', the requests', the genre row's, the details' tabs): muted; chosen in ink with a line under
 * it; focused a white pill. A pool's tab gets its [label] when it is bound; a [count] after it in small muted figures
 * (the details' „Folgen 22“, „Extras 4“; owner 2026-12-06), under the same line.
 */
@SuppressLint("ViewConstructor")
internal class TextTab(ctx: Context, th: Theme, label: String) : FocusItem(ctx, th) {
    private val idle = textPaint(th.px(26f), th.muted, 500)
    private val on = textPaint(th.px(26f), th.ink, 500)
    private val lit = textPaint(th.px(26f), FocusHeader.FOCUS_INK, 500)
    private val small = textPaint(th.px(20f), th.muted, 400)
    private val smallLit = textPaint(th.px(20f), 0xFF3A3D44.toInt(), 400)
    private val fill = fillPaint(th.focusSolid ?: th.ink)
    private var labelW = 0f
    var label: String = ""
        set(v) {
            if (v == field) return
            field = v
            measure()
            contentDescription = v
            invalidate()
        }
    var count: String = ""
        set(v) { if (v == field) return; field = v; measure(); invalidate() }
    var wantedWidth = 0f
        private set
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }

    init { this.label = label; measure() }

    private fun measure() {
        labelW = idle.measureText(label)
        wantedWidth = labelW + th.px(32f) + if (count.isEmpty()) 0f else th.px(10f) + small.measureText(count)
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, fill)
        val p = if (f) lit else if (chosen) on else idle
        val base = box.centerY() - (p.ascent() + p.descent()) / 2
        canvas.drawText(label, box.left + th.px(16f), base, p)
        if (count.isNotEmpty()) canvas.drawText(count, box.left + th.px(26f) + labelW, base, if (f) smallLit else small)
        if (chosen && !f) canvas.drawRoundRect(box.left + th.px(16f), box.bottom - th.px(4f), box.right - th.px(16f), box.bottom - th.px(1f),
            th.px(2f), th.px(2f), on)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}
