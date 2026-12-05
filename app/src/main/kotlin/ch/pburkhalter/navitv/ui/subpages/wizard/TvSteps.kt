package ch.pburkhalter.navitv.ui.subpages.wizard

import android.view.View
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Discoverable
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.SourceControl
import ch.pburkhalter.navitv.core.TvRemote
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.ui.dp
import java.io.IOException

/** Rows in a panel: their glow pads overlap, the visible cards stand [gap] dp apart, on the panel's inner edge. */
internal fun LinearLayout.addRow(r: View, first: Boolean, glowPad: Int, gap: Int = 6) =
    addView(r, LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = if (first) 4.dp - glowPad else gap.dp - 2 * glowPad
        leftMargin = -glowPad; rightMargin = -glowPad
    })

/**
 * Fernseher (drafts e6, e7): the TVs the TV plugins find at home ([Discoverable]), „Anderer Fernseher (nur HDMI-CEC)“
 * (the box permission just in time: CEC runs through the box shell) and „Nicht dabei?“ (the address on the phone);
 * then the plugin's own pairing, and the TV's current input as the box's.
 */
class TvStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.TV
    override val name get() = t("wizard.tv.name")
    override val hint get() = t("wizard.tv.hint")
    override val icon get() = R.drawable.ic_tv
    override val phoneAnchor get() = PluginRegistry.tvs().firstOrNull()?.id.orEmpty()

    private var found: List<Pair<TvRemote, Found>>? = null
    private var pairing: String? = null
    private val rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
    private var firstRow: View? = null
    private val which by lazy { caption(act, t("wizard.tv.which")) }

    override fun title() = pairing?.let { t("wizard.tv.pair_title", it) } ?: t("wizard.tv.title")
    override fun text() = t("wizard.tv.text")

    override fun done(): Boolean {
        val want = cfg.tvPlugin
        if (want == Config.TV_NONE) return true
        return want.isNotEmpty() && PluginRegistry.tv()?.status()?.ready == true
    }

    override fun summary(): String = if (cfg.tvPlugin == Config.TV_NONE) t("wizard.tv.summary_cec") else {
        val input = cfg.boxSource.substringAfter(':', "")
        t("wizard.tv.summary", PluginRegistry.tv()?.name.orEmpty(), input.ifEmpty { "?" })
    }

    override fun build() {
        body.addView(which)
        body.addView(rows)
        body.addView(flowPanel(), LinearLayout.LayoutParams(-1, -2))
    }

    override fun enter(forward: Boolean) {
        pairing = null
        showList()
        if (found == null) background({
            PluginRegistry.tvs().flatMap { tv -> (tv as? Discoverable)?.discover(4000)?.map { tv to it }.orEmpty() }
        }) { found = it ?: emptyList(); if (pairing == null) { showList(); if (!done()) firstRow?.requestFocus() } }
    }

    override fun focus(): View? = if (done() || pairing != null) null else firstRow

    override fun onBack(): Boolean {
        if (pairing == null) return false
        cancelFlow()
        pairing = null
        showList()
        firstRow?.requestFocus()
        return true
    }

    private fun showList() {
        rows.removeAllViews()
        rows.visibility = View.VISIBLE
        which.visibility = View.VISIBLE
        flowPanel().visibility = View.GONE
        flowPanel().clear()
        firstRow = null
        val f = found
        if (f == null) rows.addView(MarkRow(act, h.accent, h.green).apply { mark = MarkRow.WAIT; text = t("wizard.tv.searching") },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp; bottomMargin = 8.dp })
        f?.forEach { (tv, d) ->
            add(d.name, listOf(tv.name, d.address, t("wizard.found")).joinToString(" · "), R.drawable.ic_tv, t("wizard.tv.pair")) { pair(tv, d) }
        }
        // HDMI-CEC runs through the box shell, which the Play build does not have.
        if (!ch.pburkhalter.navitv.BuildConfig.PLAY) add(t("wizard.tv.other"), t("wizard.tv.other_hint"), R.drawable.ic_input, "") { cecOnly() }
        add(t("wizard.tv.missing"), if (f?.isEmpty() == true) t("wizard.tv.none_found") else t("wizard.tv.missing_hint"), R.drawable.ic_link, "") { phone() }
    }

    private fun add(title: String, sub: String, icon: Int, trail: String, go: () -> Unit) {
        val r = RowCard(act, 40)
        r.icon = act.getDrawable(icon); r.title = title; r.subtitle = sub; r.trail = trail; r.chevron = true
        r.onClick = go
        rows.addRow(r, rows.childCount == 0, r.glowPad)
        if (firstRow == null) firstRow = r
    }

    private fun flowMode(name: String, flow: SetupFlow) {
        pairing = name
        rows.visibility = View.GONE
        which.visibility = View.GONE
        flowPanel().visibility = View.VISIBLE
        h.changed(this)
        h.refocus()
        runFlow(flow) { ok -> if (ok && done()) h.changed(this) }
    }

    private fun pair(tv: TvRemote, f: Found) = flowMode(f.name, SetupFlow { ui ->
        ui.show(t("wizard.tv.connecting", f.name))
        (tv as Discoverable).useFound(f)?.let { throw IOException(it) }
        Bg.onMain { cfg.tvPlugin = tv.id; cfg.changed() }
        pairFlow(tv).run(ui)
    })

    /** The address typed on the phone: the pairing follows each save there until the TV answers. */
    private fun phone() {
        val tv = PluginRegistry.tvs().firstOrNull() ?: return
        flowMode(tv.name, SetupFlow { ui ->
            val url = WebSetup.urlFor(act, tv.id)
            var seen = WebSetup.saves
            while (!ui.cancelled) {
                ui.show(t("wizard.tv.phone_title"), WebSetup.pin, t("wizard.tv.phone_hint"))
                ui.link(url, t("wizard.phone.scan"))
                while (!ui.cancelled && WebSetup.saves == seen) Thread.sleep(600)
                seen = WebSetup.saves
                if (ui.cancelled) return@SetupFlow
                Bg.onMain { cfg.tvPlugin = tv.id }
                pairFlow(tv).run(ui)
                if (tv.status().ready) return@SetupFlow
                Thread.sleep(2500)
            }
        })
    }

    private fun cecOnly() = flowMode(t("wizard.tv.other"), SetupFlow { ui ->
        BoxGrant.flow(act).run(ui)
        Bg.onMain { cfg.tvPlugin = Config.TV_NONE }
        ui.show(t("wizard.tv.no_pairing"), "✓", t("wizard.tv.no_pairing_hint"))
    })

    /** The plugin's pairing, then the box's input: Navi is on screen now, so the TV's current input is the box's. */
    private fun pairFlow(tv: TvRemote) = SetupFlow { ui ->
        tv.setup()?.run(ui)
        if (ui.cancelled || !tv.status().ready) return@SetupFlow
        val cur = (tv as? SourceControl)?.let { try { it.current() } catch (e: Exception) { null } }
        if (cur != null) Bg.onMain { cfg.boxSource = "${tv.id}:$cur" }
        ui.show(t("wizard.tv.paired", tv.name), "✓", if (cur != null) t("wizard.tv.box_input", cur) else "")
    }
}
