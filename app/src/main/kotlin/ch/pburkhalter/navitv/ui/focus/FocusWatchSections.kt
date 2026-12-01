package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.AppCard
import ch.pburkhalter.navitv.ui.pages.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.pages.CoverGrid
import ch.pburkhalter.navitv.ui.pages.FocusItem
import ch.pburkhalter.navitv.ui.pages.LiveSection
import ch.pburkhalter.navitv.ui.pages.Recycling
import ch.pburkhalter.navitv.ui.pages.RequestsSection
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.keys
import ch.pburkhalter.navitv.ui.pages.textPaint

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
        addView(live, FrameLayout.LayoutParams(-1, (px(CONTENT_BOTTOM) - px(TOP)).toInt()).apply { topMargin = px(TOP).toInt() })
    }

    override fun defaultFocus(): View = live.guide

    override fun onShown() { live.start() }

    override fun onHidden() {
        live.stop()
        super.onHidden()
    }

    private companion object { const val TOP = 150f }
}

/** Ansehen's Apps in Fokus (mockup `apps.png`, path „Home · Apps“): the apps as 16:9 tiles, five a row. */
@SuppressLint("ViewConstructor")
internal class FocusAppsPage(host: StackHost) : StackPage(host) {
    private var apps: List<AppEntry> = emptyList()
    private val grid = CoverGrid(this, th, px(150f), (contentW - 4 * th.cardGap) / 5 * 9 / 16, px(24f), { AppCard(context, th) }) { c, i ->
        val e = apps.getOrNull(i)
        c.entry = e
        c.onClick = { e?.let { act.launch(it.ref, c) } }
    }.grid

    override val crumb: String? get() = Nav.get(FocusWatchScreen.APPS)?.title?.invoke()
    override val content: Recycling get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)

    override fun onShown() {
        Apps.all(act) { all ->
            apps = all
            grid.setCount(all.size)
            grid.rebind()
        }
    }
}

/**
 * Ansehen's Anfragen in Fokus (mockups `anfragen_entdecken`, `anfragen_meine`, path „Home · Anfragen“): the tabs
 * Entdecken · Meine Anfragen as text tabs under the header, the section's content from Klar's [RequestsSection]
 * (Seerr's titles, the request and problem sheets) in Fokus's tokens.
 */
@SuppressLint("ViewConstructor")
internal class FocusRequestsPage(host: StackHost) : StackPage(host) {
    private val section = RequestsSection(this)
    private val tabs = ArrayList<TextTab>()

    override val crumb: String? get() = Nav.get(FocusWatchScreen.REQUESTS)?.title?.invoke()

    init {
        addView(section, FrameLayout.LayoutParams(-1, -1))
        var x = m - px(16f)
        listOf(t("requests.tab.discover"), t("requests.tab.mine")).forEachIndexed { i, l ->
            val tab = TextTab(context, th, l)
            item(tab, x, px(136f), tab.wantedWidth, px(56f))
            tab.onClick = { choose(i) }
            keys(tab) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && section.first()?.requestFocus() == true }
            tabs += tab
            x += tab.wantedWidth + px(12f)
        }
        section.onUp = { tabs.getOrNull(section.tab)?.requestFocus() == true }
        tabs[0].chosen = true
    }

    private fun choose(i: Int) {
        tabs.forEachIndexed { j, t -> t.chosen = j == i }
        if (section.tab == i) return
        section.show(i)
        section.load(force = i == RequestsSection.MINE)
    }

    override fun defaultFocus(): View? = section.first() ?: tabs.firstOrNull()

    override fun onShown() {
        // „Meine Anfragen ›“ elsewhere (a title's page): this tab first.
        RequestsSection.nextTab.takeIf { it >= 0 }?.let { tab -> RequestsSection.nextTab = -1; tabs.forEachIndexed { j, t -> t.chosen = j == tab }; section.show(tab) }
        section.load(force = section.tab == RequestsSection.MINE)
    }
}

/** A text tab (the seasons', the requests'): muted; chosen in ink with a line under it; focused a white pill. */
@SuppressLint("ViewConstructor")
internal class TextTab(ctx: Context, th: Theme, private val label: String) : FocusItem(ctx, th) {
    private val idle = textPaint(th.px(26f), th.muted, 500)
    private val on = textPaint(th.px(26f), th.ink, 500)
    private val lit = textPaint(th.px(26f), FocusHeader.FOCUS_INK, 500)
    private val fill = fillPaint(th.focusSolid ?: th.ink)
    val wantedWidth = idle.measureText(label) + th.px(32f)
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }

    init { contentDescription = label }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, fill)
        val p = if (f) lit else if (chosen) on else idle
        canvas.drawText(label, box.left + th.px(16f), box.centerY() - (p.ascent() + p.descent()) / 2, p)
        if (chosen && !f) canvas.drawRoundRect(box.left + th.px(16f), box.bottom - th.px(4f), box.right - th.px(16f), box.bottom - th.px(1f),
            th.px(2f), th.px(2f), on)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}
