package ch.pburkhalter.navitv.host

import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.ShareApk
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.ui.subpages.PairScreen
import ch.pburkhalter.navitv.ui.subpages.GoneScreen
import ch.pburkhalter.navitv.ui.subpages.SetupScreen
import ch.pburkhalter.navitv.ui.subpages.WizardScreen

/**
 * The subpages ([Routes]: the wizard, the phone page, sharing, a pairing request, a plugin's setup; docs/design.md →
 * Pages: on the dark gradient at the design's margin). A key that is neither a page of the kit nor one of these leads
 * to Start with the fairy saying so ([GoneScreen]).
 */
object Subpages {
    fun create(act: PageActivity, key: String): Screen = when (val r = Routes.parse(key)) {
        is Routes.Route.PairRequest -> PairScreen(act, r.id)
        is Routes.Route.Phone -> if (r.anchor == WebSetup.ANCHOR_SEARCH)
            SetupScreen(act, key, t("phone.search.title"), t("phone.search.subtitle"), R.drawable.ic_link) { WebSetup.searchFlow(act) }
        else if (r.anchor == WebSetup.ANCHOR_NOTE)
            SetupScreen(act, key, t("phone.note.title"), t("phone.note.subtitle"), R.drawable.ic_link) { WebSetup.noteFlow(act) }
        else SetupScreen(act, key, t("phone.title"), t("phone.subtitle"), R.drawable.ic_link) {
            WebSetup.flow(act, r.anchor)
        }
        is Routes.Route.Setup -> PluginRegistry.get(r.pluginId)?.let { SetupScreen(act, it) }
        is Routes.Route.Page -> when (key) {
            Routes.WIZARD -> WizardScreen(act)
            Routes.PHONE -> SetupScreen(act, key, t("phone.title"), t("phone.subtitle"), R.drawable.ic_link) {
                WebSetup.flow(act)
            }
            Routes.SHARE -> SetupScreen(act, key, t("share.title"), t("share.subtitle"), R.drawable.ic_tv) {
                ShareApk.flow(act)
            }
            else -> null
        }
    } ?: GoneScreen(act, key)
}
