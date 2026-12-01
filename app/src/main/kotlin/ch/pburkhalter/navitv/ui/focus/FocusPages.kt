package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme

/**
 * Fokus's own pages (docs/designs.md → Fokus): the one place [FocusKit] asks. A page Fokus does not have yet answers
 * null, and Klar's page shows in Fokus's tokens. Each area keeps its pages in its own files (FocusHome*, FocusWatch*,
 * FocusMusic*, FocusPlay*, FocusZuhause*, FocusSettings, FocusSearch, FocusProfile).
 */
internal object FocusPages {
    fun start(act: PageActivity, th: Theme): Screen? = focusHome(act, th)

    fun screen(act: PageActivity, th: Theme, key: String): Screen? = when (key) {
        "watch" -> focusWatch(act, th)
        "music" -> focusMusic(act, th)
        "play" -> focusPlay(act, th)
        "home" -> focusZuhause(act, th)
        "settings" -> focusSettings(act, th)
        "search" -> focusSearch(act, th)
        "profile" -> focusProfile(act, th)
        else -> focusSubpage(act, th, key)
    }
}
