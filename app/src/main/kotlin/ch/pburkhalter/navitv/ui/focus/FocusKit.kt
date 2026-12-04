package ch.pburkhalter.navitv.ui.focus

import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.Ticker
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.DesignKit
import ch.pburkhalter.navitv.theme.Designs
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.ClearKit
import ch.pburkhalter.navitv.ui.pages.StartScreen
import ch.pburkhalter.navitv.ui.pages.initialOf
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.start.StartStyles
import ch.pburkhalter.navitv.ui.subpages.SubpageScreen

/**
 * The design „Fokus“ (owner 2026-12-01: „absolut minimal, content steht im Fokus“; docs/designs.md → Fokus): dark and
 * light, the content's own pictures large, little chrome. Its chrome is its own: one header line with the path from Home
 * ([FocusHeader]) instead of the views' „‹ Zurück“ and Klar's tools, and behind every page the colour field of what it
 * shows (baked by [ch.pburkhalter.navitv.theme.ThemeArt]). Its pages come here one by one (`ui/focus`); until a page has
 * its own, Klar's page is shown, drawn with Fokus's tokens.
 */
class FocusKit private constructor(override val theme: Theme, private val base: ClearKit) : DesignKit by base {
    constructor(theme: Theme) : this(theme, ClearKit(theme))

    private var header: FocusHeader? = null
    private var bell: ch.pburkhalter.navitv.ui.kit.NotifyBell? = null
    override val notifications get() = bell
    private var act: PageActivity? = null

    override val pageBack: Boolean get() = false

    /** Start in the configured layout: Fokus's live cards ([FocusHomeScreen]); the art cards are Klar's. */
    override fun start(act: PageActivity): Screen =
        StartStyles(act, theme, liveCards = { FocusHomeScreen(act, theme) }, artCards = { StartScreen(act, theme) })

    override fun screen(act: PageActivity, key: String): Screen? = FocusPages.screen(act, theme, key) ?: base.screen(act, key)

    /** Dark mode: every page is dark, the fairy glows (additive); light mode as Klar's pages say. */
    override fun isBright(key: String?): Boolean = theme.mode == Designs.LIGHT && base.isBright(key)

    override fun decorate(act: PageActivity, root: FrameLayout, ticker: Ticker) {
        this.act = act
        // The subpages' glass buttons (wizard, phone page, setup, pairing) in Fokus's flat look.
        ch.pburkhalter.navitv.ui.GlassCard.flat = true
        val h = FocusHeader(act, theme)
        root.addView(h, root.indexOfChild(act.fairy), FrameLayout.LayoutParams(-1, theme.px(FocusHeader.HEIGHT).toInt()))
        ticker.listen { h.clock.update() }
        h.clock.update()
        h.search.onClick = { if (act.current?.key != "search") act.open("search") }
        h.settings.onClick = { act.navigate("settings") }
        // The profiles: the picker; without a media library the accounts in Dienste & Zugänge.
        h.profile.onClick = {
            if (!MediaRepo.ready(act)) openServices(act)
            else if (act.current?.key != "profile") act.open("profile")
        }
        h.down = { act.current?.let { it.headerDown() ?: it.defaultFocus() } }
        header = h
        // The bell (owner 2026-12-04): its list is Fokus's sheet under the header.
        bell = ch.pburkhalter.navitv.ui.kit.NotifyBell.attach(act, root, h, h.bell, ticker) { FocusNotifyPanel(act, theme) }
        profileInitial()
        Config.get(act).onChange(act) { profileInitial() }
        // Without a focus the fairy hovers in the free space right of the path.
        act.fairy.homeX = theme.px(1330f)
        act.fairy.homeY = theme.px(150f)
        act.fairy.homeScale = ClearKit.HOME_SCALE
    }

    /** [s] is shown (or its top view changed): the path follows; no header over full-screen views and the subpages. */
    override fun onShow(s: Screen) {
        val h = header ?: return
        val a = act ?: return
        bell?.onShow(s)
        // The subpages keep the path (it names them and leads back); full-screen views (players, HDMI) have none.
        val v = if (s.fullscreen && s !is SubpageScreen) View.INVISIBLE else View.VISIBLE
        if (h.visibility != v) h.visibility = v
        val home = Crumb(t("path.home")) { a.goHome() }
        val selection = s.sections()
        val path = if (s.key == Nav.START) emptyList() else s.crumbs()
        h.show(home, if (selection == null) path else path.take(1), s.views(), selection)
        profileInitial()
    }

    override fun sectionHasFocus(): Boolean = header?.let { FocusHeader.sectionHasFocus(it) } == true

    override fun sectionPart(): View? = header?.let { FocusHeader.sectionPart(it) }

    override fun openItem(host: StackHost, item: MediaItem): Boolean = focusOpenItem(host, item)

    override fun openAll(host: StackHost, kind: MediaKind): Boolean = focusOpenAll(host, kind)

    override fun openEpisodes(host: StackHost, series: MediaItem): Boolean = focusOpenEpisodes(host, series)

    /** Fokus's own subpages are laid out on the design's canvas (no widening); Klar's keep their margin. */
    override fun pageInset(s: Screen): Int = if (s is FocusSetupScreen || s is FocusPairScreen) 0 else base.pageInset(s)

    override fun openRequestTitle(host: StackHost, title: RequestTitle): Boolean = focusOpenRequestTitle(host, title)

    override fun profileInitial() {
        val h = header ?: return
        val p = Profiles.refreshNames(h.context)
        val active = Profiles.active(h.context)
        h.profile.initial = if (p.size < 2) "" else p.firstOrNull { it.id == active }?.let { initialOf(it) }.orEmpty()
        bell?.profileMaybeChanged()
    }
}
