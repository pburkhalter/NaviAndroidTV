package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.ProfilePickerPage
import ch.pburkhalter.navitv.ui.pages.StackScreen

/** Fokus's profiles (docs/designs/fokus/profil.png, profil_pin.png). */
internal fun focusProfile(act: PageActivity, th: Theme): Screen = FocusProfilesScreen(act, th)

/**
 * „Wer sieht gerade fern?“ in Fokus (owner 2026-12-01: „minimal, ganz ohne Konten unten, Profile stehen im Mittelpunkt“):
 * Klar's picker without its accounts row, under Fokus's header with the path „Home · Profil“ (Klar shows it full screen).
 * The choice, the PIN sheet and the switch of the library's account are Klar's.
 */
class FocusProfilesScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "profile"

    init { begin(ProfilePickerPage(this, accountsRow = false)) }

    override fun crumbs(): List<Crumb> = listOf(Crumb(t("profile")) {})
}
