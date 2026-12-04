package ch.pburkhalter.navitv.ui.start

import android.view.View
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.PageLayout
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme

/**
 * Start as one page whatever its layout (config `ui.startStyle`): it keeps Start's navigation entry and swaps the layout
 * when the config changes; layouts not shown do not poll. The full-screen layout is shared ([SpotlightStart]); the live
 * cards ([liveCards]) and the art cards ([artCards]) are the design's own, supplied by its kit, so this package names no
 * design's pages.
 */
internal class StartStyles(
    act: PageActivity,
    private val theme: Theme,
    private val liveCards: () -> Screen,
    private val artCards: () -> Screen,
) : Screen(act) {
    override val key = Nav.START
    override val root = PageLayout(act)
    private val config = Config.get(act)
    private val layouts = mutableMapOf<String, Screen>()
    private var style = ""
    private lateinit var page: Screen
    private var visible = false

    override val fullscreen: Boolean get() = config.startStyle == Config.START_FULLSCREEN
    override val startFocused: Boolean get() = fullscreen
    override val art: String? get() = page.art

    init {
        select()
        config.onChange(act) {
            if (visible && select()) {
                act.kit.onShow(this)
                act.refreshBackground()
                defaultFocus()?.requestFocus()
            }
        }
    }

    private fun select(): Boolean {
        val wanted = config.startStyle
        if (style == wanted) return false
        if (style.isNotEmpty()) {
            if (visible) page.onHide()
            root.removeView(page.root)
            lastFocus = null
        }
        page = layouts.getOrPut(wanted) {
            when (wanted) {
                Config.START_FULLSCREEN -> SpotlightStart(act, theme)
                Config.START_DESIGN -> artCards()
                else -> liveCards()
            }
        }
        style = wanted
        root.addView(page.root, -1, -1)
        if (visible) page.onShow()
        return true
    }

    override fun onOpen() {
        select()
        page.onOpen()
    }

    override fun onShow() {
        select()
        visible = true
        page.onShow()
    }

    override fun onHide() {
        visible = false
        page.onHide()
    }

    override fun onHour(hour: Int) = page.onHour(hour)
    override fun defaultFocus(): View? = page.defaultFocus()
    override fun onBack(): Boolean = page.onBack()
    override fun loading(whenLoaded: () -> Unit): Boolean = page.loading(whenLoaded)
    override fun dropPictures() = layouts.values.forEach { it.dropPictures() }
}
