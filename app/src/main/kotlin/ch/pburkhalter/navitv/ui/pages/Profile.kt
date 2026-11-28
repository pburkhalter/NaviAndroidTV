package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.View
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.settings.SettingsModel
import ch.pburkhalter.navitv.theme.Theme

/**
 * Profil (design 51, render.py `choice`; the header's profile tool opens it): Navi has no viewer
 * profiles, so the page lists its accounts ([SettingsModel.accounts], the same as Dienste & Zugänge) with their state in
 * a few words; a ready one carries the ✓ (and when its login runs out). OK sets one up by the same rule as Einstellungen
 * ([Routes.setupOrNull]: its guided setup, else the phone page at its section). The last row opens the phone page for
 * all of them.
 */
class ProfileScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "profile"

    init { begin(ProfilePage(this)) }
}

@SuppressLint("ViewConstructor")
class ProfilePage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("profile"), t("profile.subtitle"))
    private val hero = text(textPaint(th.displaySmall, th.ink, 700), m, px(332f), px(1400f), text = t("profile.hero"))
    private val description = text(textPaint(th.body, th.muted), m, px(382f), px(1400f), text = t("profile.text"))
    private val list = ScrollList(context)
    private val pad = rimPad(th)
    private val rows = ArrayList<ListRow>()
    private val phone = row().apply { title = t("phone.title"); link = true; onClick = { act.open(Routes.PHONE) } }

    init {
        put(list, m - pad, px(435f) - pad, px(1000f) + 2 * pad, px(CONTENT_BOTTOM - 435f) + 2 * pad)
    }

    override val art: String? get() = th.pages["profile"] ?: th.pages["settings"]

    override fun defaultFocus(): View? = list.first() ?: backItem

    /** The statuses are read each time the page shows (a setup may just have finished). */
    override fun onShown() {
        val items = SettingsModel.accounts().mapIndexed { i, a ->
            val r = rows.getOrNull(i) ?: row().also { rows += it }
            bind(r, a)
            r to px(100f).toInt()
        }
        list.set(items + (phone to px(100f).toInt()), keepScroll = true)
    }

    private fun row() = ListRow(context, th, th.calm).also { r ->
        r.layoutParams = android.view.ViewGroup.LayoutParams(px(1000f).toInt() + 2 * pad, px(80f).toInt() + 2 * pad)
    }

    /**
     * render.py `choice`: the chosen entry's ✓ — here: the account is set up; the value is its state in a few words
     * (when its login runs out, „Nicht eingerichtet“ …; the whole text is in Einstellungen → Dienste & Zugänge). OK only
     * where there is something to set up (the rule of Dienste & Zugänge).
     */
    private fun bind(r: ListRow, a: SettingsModel.Account) {
        r.payload = a.id
        r.title = a.name
        r.checked = a.ready
        r.value = a.short
        r.link = !a.ready && a.route != null
        r.onClick = a.route?.let { k -> { act.open(k) } }
    }
}
