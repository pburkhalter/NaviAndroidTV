package ch.pburkhalter.navitv.ui.focus

import android.view.View
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.pages.ProfilePickerPage
import ch.pburkhalter.navitv.ui.stack.ProfileAddSheet
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

/** Fokus's profiles (docs/designs/fokus/profil.png, profil_pin.png). */
internal fun focusProfile(act: PageActivity, th: Theme): Screen = FocusProfilesScreen(act, th)

/**
 * „Wer sieht gerade fern?“ in Fokus (owner 2026-12-01: „minimal, ganz ohne Konten unten, Profile stehen im Mittelpunkt“):
 * Klar's picker without its accounts row, under Fokus's header with the path „Home · Profil“ (Klar shows it full screen).
 * The choice, the PIN sheet and the switch of the library's account are Klar's; „Profil hinzufügen“ opens its sheet in
 * Fokus's type and pills ([focusProfileAdd]).
 */
class FocusProfilesScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "profile"

    init { begin(ProfilePickerPage(this, accountsRow = false, addSheet = ::focusProfileAdd)) }

    override fun crumbs(): List<Crumb> = listOf(Crumb(t("profile")) {})
}

/** Fokus's „Profil hinzufügen“ ([ProfileAddSheet]): the guests sheet's sizes, its centred pills ([FButton]). */
internal fun focusProfileAdd(page: StackPage, from: View, added: (String) -> Unit): ProfileAddSheet {
    val th = page.host.th
    val h = th.px(52f)
    return ProfileAddSheet(page, from, ProfileAddSheet.Look(
        title = th.px(38f), head = th.px(26f), body = th.px(22f), caption = th.px(20f), code = th.px(80f), titleY = 70f,
        buttonH = h,
    ) { label, _ -> FButton(page.context, th, label, centred = true).let { b -> b to b.wantedWidth(h) - 2 * b.pad } }, added)
}
