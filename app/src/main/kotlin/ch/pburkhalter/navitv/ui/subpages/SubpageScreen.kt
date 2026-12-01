package ch.pburkhalter.navitv.ui.subpages

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.PageLayout
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.ChipButton
import ch.pburkhalter.navitv.ui.Colors
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.Glass
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.label

/**
 * A subpage (the wizard, the phone page, sharing, a pairing request, a plugin's setup; [ch.pburkhalter.navitv.host.Subpages]):
 * on the design's dark gradient with light text, glass cards that sample it, and a [SubHeader] with its Back chip; it
 * reads as a mode of its own (no header tools). Built on first show, then kept.
 */
abstract class SubpageScreen(act: PageActivity) : Screen(act) {
    override val art: String get() = ThemeArt.DARK
    override val fullscreen = true

    /** The page's name in a path (a design that shows one over the subpages: Fokus); "" = none. */
    open val pathTitle: String get() = ""

    override fun crumbs(): List<Crumb> = pathTitle.takeIf { it.isNotEmpty() }?.let { listOf(Crumb(it) {}) }.orEmpty()

    /**
     * The blurred copy this page's glass was recorded with (re-record only when it changes). The bitmap, not the
     * background's key: a trim frees a page's background, and baking it again on return gives the same key a new
     * blurred copy.
     */
    private var glassBlur: Bitmap? = null

    /** Points the glass at [loaded]'s blurred copy; records the page again only when it was recorded over another one. */
    fun glassOver(loaded: Backgrounds.Loaded) {
        Glass.set(loaded.blurred)
        if (glassBlur !== loaded.blurred) {
            Ui.invalidateAll(root)
            glassBlur = loaded.blurred
        }
    }
}

/** Subpage header: "‹ Back" chip, icon + title, subtitle. */
class SubHeader(ctx: Context, title: String, subtitle: String, iconRes: Int, onBack: () -> Unit) : LinearLayout(ctx) {
    val back = ChipButton(ctx, t("common.back"), R.drawable.ic_arrow_back_ios_new, 13f, BACK_H)
    private val icon = ImageView(ctx).apply { setImageResource(iconRes) }
    private val titleView = label(ctx, title, TITLE_SP, Fonts.semibold)
    private val subtitleView = label(ctx, subtitle, 16f, Fonts.regular, Colors.TEXT_DIM)

    init {
        orientation = VERTICAL
        back.onClick = onBack
        addView(back, LayoutParams(-2, -2).apply { leftMargin = -10.dp })
        val titleRow = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // Icon as tall as the title's capitals (owner: "as big as the text"): 30 dp box ≈ 24 dp glyph.
            addView(icon, LayoutParams(28.dp, 28.dp).apply { leftMargin = (-2).dp; rightMargin = 11.dp })
            addView(titleView)
        }
        addView(titleRow, LayoutParams(-2, -2).apply { topMargin = TITLE_GAP.dp })
        addView(subtitleView, LayoutParams(-2, -2).apply { topMargin = 4.dp; leftMargin = 2.dp })
        // A design with a path of its own (Fokus) names the page there and leads back; the header keeps its room.
        if ((ctx as? PageActivity)?.kit?.pageBack == false) { visibility = INVISIBLE; back.isFocusable = false }
    }

    companion object {
        /** The header's top margin on every page (dp), the Back chip's height, the gap to the title row. */
        const val TOP = 16
        const val BACK_H = 28
        const val TITLE_GAP = 6
        const val TITLE_SP = 31f
    }
}

/**
 * A page key Navi does not know (an old Menu-key mapping, an API client's typo): never a page titled with the key; Start
 * instead, and the fairy says the page is gone (a toast with her off). Empty on Start's background, left at once.
 */
class GoneScreen(act: PageActivity, override val key: String) : Screen(act) {
    override val oneShot = true
    override val art: String? get() = act.kit.theme.pages["start"]
    override val root: View = PageLayout(act)

    override fun defaultFocus(): View? = null

    override fun onShow() {
        root.post {
            if (act.current !== this) return@post
            act.goHome()
            act.say(t("nav.page_gone"), 4)
        }
    }
}
