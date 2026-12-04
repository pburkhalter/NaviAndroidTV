package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.Ticker
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.Grid
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.subpages.SubpageScreen
import kotlin.math.roundToInt

/**
 * Navi's pages (docs/design.md → Pages): which page a key is (every destination, plus search and profile; anything else
 * is a subpage, [ch.pburkhalter.navitv.host.Subpages]), the background behind each, and the header's tools (search,
 * settings, profile, clock) as one row over the pages. The subpages (wizard, phone page, setup, pairing) are on the
 * design's dark gradient, so their light text stays readable, placed on the design's margin; they read as a mode of
 * their own (no header tools). One per activity (it holds that activity's header).
 */
class PageKit(val theme: Theme) {
    private var tools: HeaderTools? = null

    fun start(act: PageActivity): Screen = StartScreen(act, theme)

    /** The page for [key], or null: a subpage. */
    fun screen(act: PageActivity, key: String): Screen? = when (key) {
        "watch" -> WatchScreen(act, theme)
        "home" -> HomeScreen(act, theme)
        "settings" -> SettingsScreen(act, theme)
        "music" -> MusicScreen(act, theme)
        Routes.OMNI -> OmniScreen(act, theme)
        "play" -> PlayScreen(act, theme)
        "search" -> SearchScreen(act, theme)
        "profile" -> ProfilesScreen(act, theme)
        else -> null
    }

    /** The background behind [s] (null: Start's): its view's art (an item's picture or the page's), baked at 24 %. */
    fun backgroundKey(s: Screen?): String = ThemeArt.key(s?.art ?: theme.pages[s?.key ?: "start"])

    /** Over the light pages the fairy is drawn normally, over the dark ones additively (she glows). */
    fun isBright(key: String?): Boolean = !ThemeArt.isDark(key)

    /** Adds the header's tools above the pages, below the fairy; their clock follows the activity's [Ticker]. */
    fun decorate(act: PageActivity, root: FrameLayout, ticker: Ticker) {
        val t = HeaderTools(act, theme)
        root.addView(t, root.indexOfChild(act.fairy), FrameLayout.LayoutParams(-1, (theme.px(112f)).toInt()))
        ticker.listen { t.clock.update() }
        // Search (16) and the accounts (51) are pages of their own; Back returns to the page they were opened on.
        t.search.onClick = { if (act.current?.key != "search") act.open("search") }
        t.settings.onClick = { act.navigate("settings") }
        // The profiles (I1, owner 2026-11-29): the picker; without a media library the accounts in Dienste & Zugänge.
        t.profile.onClick = {
            if (!MediaRepo.ready(act)) openServices(act)
            else if (act.current?.key != "profile") act.open("profile")
        }
        // Down goes to the page's chosen pill under the tools, not whichever pill the geometry finds (V6).
        for (tool in listOf(t.search, t.settings, t.profile)) keys(tool) { code ->
            code == KeyEvent.KEYCODE_DPAD_DOWN && act.current?.headerDown()?.requestFocus() == true
        }
        tools = t
        profileInitial()
        // A profile renamed on the phone page (`profiles.names`): its initial follows.
        ch.pburkhalter.navitv.data.Config.get(act).onChange(act) { profileInitial() }
        // Without a focus the fairy hovers in the free sky right of Start's title, not over the cards, a quarter smaller
        // than at full size (owner 2026-11-27: she looked big there).
        act.fairy.homeX = theme.px(1330f)
        act.fairy.homeY = theme.px(150f)
        act.fairy.homeScale = HOME_SCALE
    }

    /** [s] is shown: the tools hide over full-screen views (player, HDMI) and the subpages (their own Back, G7). */
    fun onShow(s: Screen) {
        val t = tools ?: return
        val v = if (s.fullscreen) View.INVISIBLE else View.VISIBLE
        if (t.visibility != v) t.visibility = v
        profileInitial()
    }

    /** Einstellungen at Dienste & Zugänge: the accounts (the picker's „Konten und Dienste“, the tool without a library). */
    fun openServices(act: PageActivity) {
        if (act.navigate("settings")) act.current?.showSection("services")
    }

    /** The profile tool: the active profile's initial while there are several (I1), else the person glyph. */
    fun profileInitial() {
        val t = tools ?: return
        val p = Profiles.refreshNames(t.context)
        val active = Profiles.active(t.context)
        t.profile.initial = if (p.size < 2) "" else p.firstOrNull { it.id == active }?.let { initialOf(it) }.orEmpty()
    }

    /** [s] shows over [loaded]: a subpage's glass samples it (the design's pages sample no glass, D9). */
    fun onBackground(s: Screen, loaded: Backgrounds.Loaded) {
        (s as? SubpageScreen)?.glassOver(loaded)
    }

    /** The subpages on the design's margin (112 px instead of their 72 dp edge; G7); the pages fill the screen. */
    fun pageInset(s: Screen): Int = if (s is SubpageScreen) (theme.margin - Grid.EDGE.dp).roundToInt() else 0

    companion object {
        /** The fairy's size at her home spot on Start, without a focus (full size = 1). */
        const val HOME_SCALE = 0.75f

        /**
         * The background art for an item's picture [url]: the design's own art name when the picture is one of its arts
         * (demo data names them, [Images.ART]; or one of its assets: no second copy in the cache), else `img:<url>`;
         * null without a picture.
         */
        fun artOf(th: Theme, url: String?): String? {
            url ?: return null
            if (url.startsWith(Images.ART)) th.artName(url.removePrefix(Images.ART))?.let { return it }
            if (url.startsWith(Images.ASSET)) {
                val path = url.removePrefix(Images.ASSET)
                th.art.entries.firstOrNull { it.value == path }?.let { return it.key }
            }
            return ThemeArt.IMG + url
        }
    }
}

/**
 * The header's tools (render.py header, right end): search, settings, profile, a divider and the clock, in ink over the
 * light pages. Up from a page's top row reaches them.
 */
@SuppressLint("ViewConstructor")
class HeaderTools(ctx: Context, th: Theme) : FixedLayer(ctx) {
    val search = HeaderTool(ctx, th, HeaderTool.SEARCH, t("topbar.search"))
    val settings = HeaderTool(ctx, th, HeaderTool.SETTINGS, t("settings.title"))
    val profile = HeaderTool(ctx, th, HeaderTool.PROFILE, t("profile"))
    val clock = HeaderClock(ctx, th)

    init {
        // The icons' centres in the design (1920 px canvas, margin 112): search 1602.5/70.5, settings 1651/68,
        // profile 1702/68; the divider at 1730, the clock ending at 1808 (baseline 80). Shifted with the margin, and the
        // icons [ICONS_LEFT] further left: the focused profile's light circle touched the divider (owner 2026-11-25).
        // The three boxes share one centre line (68): Android's focus search sees one row (with the search box 2.5 px
        // lower, Up from it went to Einstellungen); the magnifier is drawn lower inside its box ([HeaderTool.SEARCH]).
        val shift = th.canvasW * th.scale - th.margin - th.px(1808f) - th.px(ICONS_LEFT)
        val r = th.px(24f)
        fun at(v: HeaderTool, cx: Float, cy: Float) = item(v, th.px(cx) + shift - r, th.px(cy) - r, 2 * r, 2 * r)
        at(search, 1602.5f, 68f)
        at(settings, 1651f, 68f)
        at(profile, 1702f, 68f)
        put(clock, th.px(1726f) + shift + th.px(ICONS_LEFT), th.px(46f), th.px(82f), th.px(44f))
    }

    companion object {
        /** Design px the three icons sit left of the design's places: room between the focused circle and the divider. */
        private const val ICONS_LEFT = 14f
    }
}
