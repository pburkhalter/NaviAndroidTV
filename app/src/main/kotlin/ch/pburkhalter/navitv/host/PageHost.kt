package ch.pburkhalter.navitv.host

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.data.AppRef
import ch.pburkhalter.navitv.fairy.FairyLayer
import ch.pburkhalter.navitv.theme.DesignKit

/**
 * What pages and the settings use of the launcher: going places, Back, the fairy, messages, starting apps and
 * playback. Everything else of the activity (its page stack, background, prebuilding,
 * keys and lifecycle) stays behind it.
 */
interface PageHost {
    /** The view tree's root (pages ask it where the focus is). */
    val root: FrameLayout
    /** The page shown now (also while Navi is behind another app). */
    val current: Screen?
    /** Navi is in front (between onStart and onStop). */
    val isVisible: Boolean
    /** The design's kit ([ch.pburkhalter.navitv.theme.Designs]): which page a key is, their backgrounds, the header. */
    val kit: DesignKit
    val fairy: FairyLayer

    /** Opens a page or subpage; Back returns to the page it was opened on. */
    fun open(key: String)
    /** Goes to a destination of the navigation model; false when [key] is none (subpages: [open]). */
    fun navigate(key: String, focus: Navigator.Focus = Navigator.Focus.DEFAULT): Boolean
    fun goHome()
    /** One page back, without asking the page (its own "leave" buttons). */
    fun back()
    /** What the remote's Back does: the page's own Back first, then one page back. */
    fun goBack()
    /** The shown page wants another background (it follows its selected item). */
    fun refreshBackground()
    /**
     * Bakes the background of [art] ([ch.pburkhalter.navitv.theme.ThemeArt.artOf]) ahead, so a page that follows its
     * selection (Fokus's Start) fades to it at once on the first focus instead of waiting for the bake.
     */
    fun warmBackground(art: String)

    /** A short message from the fairy (a bubble in Navi, the overlay over other apps). */
    fun say(text: String, seconds: Int)
    fun toast(msg: String)
    /** Starts an app; the fairy dashes into [from]. */
    fun launch(ref: AppRef, from: View?)
    /** Starts live TV channel [c] in the operator's app (TV on the box first); the fairy dashes into [from]. */
    fun playChannel(c: TvChannel, from: View?)
    /**
     * Plays a library item in Navi's player (or the library's own app); [startMs], [audio] and [subtitle] as
     * [ch.pburkhalter.navitv.player.Player.play] takes them (the pages: at the saved position, asking).
     */
    fun playMedia(itemId: String, from: View?, startMs: Long = ch.pburkhalter.navitv.player.Player.ASK,
                  audio: String? = null, subtitle: String? = null)
    fun startIntent(intent: Intent, from: View?)
    /** Asks the person for [permission] (the system's question); [cb] hears whether it was granted. */
    fun askPermission(permission: String, cb: (Boolean) -> Unit)
}

/**
 * The activity pages are built in: a context for their views plus the [PageHost], nothing else of the launcher's
 * activity, so a page, the kit or the settings cannot reach into its page stack or background.
 */
abstract class PageActivity : Activity(), PageHost
