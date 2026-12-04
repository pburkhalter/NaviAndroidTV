package ch.pburkhalter.navitv.ui.subpages.wizard

import android.view.View
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Discoverable
import ch.pburkhalter.navitv.core.HomeControl
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.ui.dp

/**
 * A service the phone sets up (drafts e14, e15): Spotify (its own flow: the QR code and its four steps), Zuhause (Home
 * Assistant: the address found at home when it can be, the token on the phone), Anfragen (Seerr: the address on the
 * phone, then its own login). The TV follows the phone and moves on by itself when the service is ready.
 */
class ServiceStep private constructor(
    h: WizardHost,
    override val key: String,
    private val plugin: Plugin,
    private val names: () -> Pair<String, String>,
    override val icon: Int,
    private val flow: ServiceStep.() -> SetupFlow,
) : Step(h) {
    override val name get() = names().first
    override val hint get() = t("wizard.hint.phone")
    override val phoneAnchor get() = plugin.id
    override val phoneDriven get() = true

    override fun title() = name
    override fun text() = names().second
    override fun done() = plugin.status().ready
    override fun summary() = plugin.status().short ?: plugin.status().text

    override fun build() { body.addView(flowPanel(), LinearLayout.LayoutParams(-1, -2)) }

    override fun enter(forward: Boolean) = runFlow(flow())

    /** The phone page's section of the plugin until it is ready, or until it has a flow of its own (Seerr's login). */
    private fun phoneThenSetup(title: String, hint: () -> String) = SetupFlow { ui ->
        val had = plugin.hasSetup
        if (!plugin.status().ready && !had) {
            val url = WebSetup.urlFor(act, plugin.id)
            ui.show(title, WebSetup.pin, hint())
            ui.link(url, t("wizard.phone.scan"))
            while (!ui.cancelled && !plugin.status().ready && !plugin.hasSetup) Thread.sleep(700)
        }
        if (!ui.cancelled && !plugin.status().ready) plugin.setup()?.run(ui)
        if (!ui.cancelled && plugin.status().ready) ui.show(t("wizard.service.done", plugin.name), "✓", plugin.status().text)
    }

    /** Home Assistant: its address found at home first (when it has none), then the token on the phone. */
    private fun homeFlow() = SetupFlow { ui ->
        var found = ""
        if (!plugin.status().ready && plugin is Discoverable) {
            ui.show(t("wizard.home.searching"))
            val f = plugin.discover(3000).firstOrNull()
            if (f != null && plugin.useFound(f) == null) {
                found = t("wizard.home.found", f.address)
                Bg.onMain { cfg.changed() }
            }
        }
        phoneThenSetup(t("wizard.home.phone_title")) { listOf(found, t("wizard.home.phone_hint")).filter { it.isNotEmpty() }.joinToString("\n") }.run(ui)
    }

    companion object {
        fun music(h: WizardHost, key: String, m: MusicService) = ServiceStep(h, key, m, { m.name to t("wizard.music.text", m.name) },
            R.drawable.ic_music_note) { m.setup() ?: phoneThenSetup(m.name) { t("wizard.phone.hint") } }

        fun home(h: WizardHost) = ServiceStep(h, WizardSteps.HOME, PluginRegistry.all().first { it is HomeControl },
            { t("wizard.home.name") to t("wizard.home.text") }, R.drawable.ic_home) { homeFlow() }

        fun requests(h: WizardHost) = ServiceStep(h, WizardSteps.REQUESTS, PluginRegistry.realRequests()!!,
            { t("wizard.requests.name") to t("wizard.requests.text") }, R.drawable.ic_add) {
            phoneThenSetup(t("wizard.requests.phone_title")) { t("wizard.requests.phone_hint") }
        }
    }
}

/** Konsolen (owner 2026-12-04): PlayStation and Nintendo, each its own login on the phone (their flows' QR codes). */
class ConsolesStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.CONSOLES
    override val name get() = t("wizard.consoles.name")
    override val hint get() = t("wizard.hint.phone")
    override val icon get() = R.drawable.ic_sports_esports
    private val rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
    private var running: Plugin? = null
    private var firstRow: View? = null

    override val phoneAnchor get() = running?.id ?: PluginRegistry.games().firstOrNull()?.id.orEmpty()
    override fun title() = t("wizard.consoles.title")
    override fun text() = t("wizard.consoles.text")
    override fun done() = PluginRegistry.games().any { it.status().ready }
    override fun summary() = PluginRegistry.games().filter { it.status().ready }.joinToString { it.name }

    override fun build() {
        body.addView(rows)
        body.addView(flowPanel(), LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp })
    }

    override fun enter(forward: Boolean) { running = null; showRows(); flowPanel().clear() }

    override fun focus(): View? = firstRow

    private fun showRows() {
        val had = rows.hasFocus()
        rows.removeAllViews()
        firstRow = null
        var focusRow: View? = null
        for (p in PluginRegistry.games()) {
            val st = p.status()
            val r = RowCard(act, 40)
            r.icon = act.getDrawable(R.drawable.ic_sports_esports)
            r.title = p.name
            r.subtitle = st.short ?: st.text
            r.trail = if (st.ready) "✓" else if (running === p) t("wizard.consoles.running") else t("wizard.consoles.set_up")
            r.trailColor = if (st.ready) h.green else 0xFFFFFFFF.toInt()
            r.chevron = !st.ready
            r.onClick = { start(p) }
            rows.addRow(r, firstRow == null, r.glowPad)
            if (firstRow == null) firstRow = r
            if (running === p) focusRow = r
        }
        // The rows are new: the focus stays on the service that runs (or the first one).
        if (had || running != null) (focusRow ?: firstRow)?.requestFocus()
    }

    private fun start(p: Plugin) {
        val f = p.setup() ?: return
        running = p
        showRows()
        runFlow(f) { running = null; showRows() }
    }
}

/** Profile (owner 2026-12-04): the library's accounts on this TV, whether Navi asks who watches, more on the phone. */
class ProfilesStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.PROFILES
    override val name get() = t("wizard.profiles.name")
    override val hint get() = t("wizard.profiles.hint")
    override val icon get() = R.drawable.ic_home_star
    override val phoneAnchor get() = WebSetup.ANCHOR_PROFILES
    private val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val ask = RowCard(act, 38)

    override fun title() = t("wizard.profiles.title")
    override fun text() = t("wizard.profiles.text")
    /** Done once seen (nothing to fill in: the accounts come from the library, the rest is optional). */
    private var visited = false
    override fun done() = visited
    private var accounts = 0
    override fun summary() = if (accounts == 1) t("wizard.profiles.summary_one") else t("wizard.profiles.summary", accounts)

    override fun build() {
        body.addView(caption(act, t("wizard.profiles.caption")))
        body.addView(list, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4.dp })
        val holder = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        holder.addRow(ask, true, ask.glowPad)
        body.addView(holder, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp })
        body.addView(flowPanel(), LinearLayout.LayoutParams(-1, -2))
        ask.title = t("wizard.profiles.ask")
        ask.subtitle = t("wizard.profiles.ask_hint")
        ask.onCycle = { _ -> cfg.profilesAsk = !cfg.profilesAsk; askTrail() }
        ask.onClick = { cfg.profilesAsk = !cfg.profilesAsk; askTrail() }
    }

    private fun askTrail() { ask.trail = if (cfg.profilesAsk) t("wizard.yes") else t("wizard.no") }

    override fun focus(): View = ask

    override fun enter(forward: Boolean) {
        visited = true
        askTrail()
        list.removeAllViews()
        val lib = PluginRegistry.realMedia()
        background({ lib?.accounts().orEmpty().map { ch.pburkhalter.navitv.content.Profiles.displayName(act, it) } }) { a ->
            accounts = a.orEmpty().size
            a.orEmpty().forEach { n -> list.addView(MarkRow(act, h.accent, h.green).apply { mark = MarkRow.DONE; text = n }) }
            if (a.isNullOrEmpty()) list.addView(MarkRow(act, h.accent, h.green).apply { text = t("wizard.profiles.none") })
        }
        runFlow(phoneFlow(WebSetup.ANCHOR_PROFILES, t("wizard.profiles.phone_title"), t("wizard.profiles.phone_hint")) { false })
    }
}
