package ch.pburkhalter.navitv.host

import android.graphics.Bitmap
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.fairy.FairyLayer
import ch.pburkhalter.navitv.ui.BackgroundView
import ch.pburkhalter.navitv.ui.Glass
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.theme.DesignKit
import ch.pburkhalter.navitv.theme.ThemeArt

/**
 * The picture behind the pages: which one the kit wants for the shown page ([DesignKit.backgroundKey]), the crossfade to
 * it and the fairy's blending (normal over the light pages, additive over the dark ones). A subpage's glass follows
 * through the kit ([DesignKit.onBackground]). Main thread.
 */
class BackgroundController(
    private val act: PageActivity,
    private val view: BackgroundView,
    private val kit: DesignKit,
    private val fairy: FairyLayer,
    /** The page shown now. */
    private val page: () -> Screen?,
) {
    /** The background shown (or being baked for the shown page). */
    var key: String? = null
        private set

    /**
     * Whether a bitmap is still drawn ([Backgrounds.inUse]: this activity's, see [detach]): on the view (shown or fading
     * out) or the blurred copy a subpage's glass samples.
     */
    private val inUse: (Bitmap) -> Boolean = { view.shows(it) || it === Glass.current }

    fun attach() { Backgrounds.inUse = inUse }

    /** A new activity may have set its own already: only this one is taken back. */
    fun detach() { if (Backgrounds.inUse === inUse) Backgrounds.inUse = GLASS_ONLY }

    private fun keyFor(s: Screen?): String = kit.backgroundKey(s)

    /** Bakes [s]'s background ahead of its first showing; [cb] on the main thread. */
    fun decode(s: Screen, cb: (Backgrounds.Loaded) -> Unit) = Backgrounds.load(act, keyFor(s), Ui.screenW, Ui.screenH, cb)

    /** Bakes the background of [art] ahead (it stays cached for its first showing). */
    fun warm(art: String) = Backgrounds.load(act, ThemeArt.key(art), Ui.screenW, Ui.screenH) {}

    /** [s]'s glass right away when its background is baked already (no re-record mid-transition). */
    fun glassNow(s: Screen) {
        Backgrounds.cached(keyFor(s))?.let { kit.onBackground(s, it) }
    }

    /** Shows the background for the current page, crossfading on page switches ([fade]). */
    fun load(fade: Boolean) {
        val k = keyFor(page())
        if (k == key) return
        val first = key == null
        key = k
        Backgrounds.load(act, k, Ui.screenW, Ui.screenH) { loaded ->
            if (act.isDestroyed || loaded.key != key) return@load
            view.setBitmap(loaded.full, fade) {
                fairy.brightBackdrop = kit.isBright(loaded.key)
                page()?.let { kit.onBackground(it, loaded) }
            }
            // The opaque background covers the window; drop the window background to save one full-screen fill.
            if (first) view.postDelayed({ act.window.setBackgroundDrawable(null) }, 300)
        }
    }

    /** Memory: every background goes but the shown one and [start]'s (the Menu key stays instant). */
    fun trim(start: Screen) = Backgrounds.trim(listOfNotNull(key, keyFor(start)))

    private companion object {
        /** Between two activities: the glass's blurred copy may still be sampled by the next one. */
        val GLASS_ONLY: (Bitmap) -> Boolean = { it === Glass.current }
    }
}
