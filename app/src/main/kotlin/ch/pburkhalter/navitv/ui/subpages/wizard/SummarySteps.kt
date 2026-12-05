package ch.pburkhalter.navitv.ui.subpages.wizard

import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.HomeControl
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.LiveTv
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.system.BoxShell
import ch.pburkhalter.navitv.system.HomeApp
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.label

/** The steps this box has, in the owner's order ([WizardSteps.order]); the media library is required but in the demo. */
fun buildSteps(h: WizardHost): Pair<List<Step>, WizardSteps> {
    val avail = HashSet<String>()
    // The Menu key's accessibility service is not in the Play build.
    if (!ch.pburkhalter.navitv.BuildConfig.PLAY) avail += WizardSteps.REMOTE
    if (PluginRegistry.tvs().isNotEmpty()) { avail += WizardSteps.TV; avail += WizardSteps.SOURCES }
    if (PluginRegistry.tunnel() != null) avail += WizardSteps.TUNNEL
    val lib = PluginRegistry.realMedia()
    if (lib != null) { avail += WizardSteps.LIBRARY; avail += WizardSteps.PROFILES }
    if (PluginRegistry.all().any { it is HomeControl }) avail += WizardSteps.HOME
    if (PluginRegistry.realRequests() != null) avail += WizardSteps.REQUESTS
    if (PluginRegistry.games().isNotEmpty()) avail += WizardSteps.CONSOLES
    val music = PluginRegistry.all().filterIsInstance<MusicService>()
    val keys = WizardSteps.order(avail, music.map { it.id })
    val demo = ch.pburkhalter.navitv.data.Config.get(h.act).demo
    val model = WizardSteps(keys, if (demo) emptySet() else setOf(WizardSteps.LIBRARY))
    val steps = keys.map { k ->
        when {
            k == WizardSteps.WELCOME -> WelcomeStep(h)
            k == WizardSteps.REMOTE -> RemoteStep(h)
            k == WizardSteps.TV -> TvStep(h)
            k == WizardSteps.SOURCES -> SourcesStep(h)
            k == WizardSteps.TUNNEL -> TunnelStep(h)
            k == WizardSteps.LIBRARY -> LibraryStep(h)
            k.startsWith(WizardSteps.MUSIC + ":") -> ServiceStep.music(h, k, music.first { "${WizardSteps.MUSIC}:${it.id}" == k })
            k == WizardSteps.HOME -> ServiceStep.home(h)
            k == WizardSteps.REQUESTS -> ServiceStep.requests(h)
            k == WizardSteps.CONSOLES -> ConsolesStep(h)
            k == WizardSteps.PROFILES -> ProfilesStep(h)
            else -> DoneStep(h)
        }
    }
    return steps to model
}

/** Willkommen (e1): the language (a change restarts Navi and comes back at step 2) and what comes. */
class WelcomeStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.WELCOME
    override val name get() = t("wizard.welcome.name")
    override fun title() = t("wizard.welcome.title")
    override fun text() = t("wizard.welcome.text")
    override fun nextEnabled() = true

    private val go = WizButton(act, t("wizard.welcome.action"), R.drawable.ic_arrow_forward, trailing = true)
    /** The Play build's way past the required media library: the demo's made-up content (docs/release/play-store.md). */
    private val demo = if (ch.pburkhalter.navitv.BuildConfig.PLAY) WizButton(act, t("wizard.welcome.demo")) else null
    private val langs = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }

    override fun build() {
        left.addView(label(act, t("wizard.welcome.language"), 11f, Fonts.medium), LinearLayout.LayoutParams(-2, -2).apply { topMargin = 8.dp })
        left.addView(langs, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 6.dp; leftMargin = -go.glowPad })
        if (demo == null) left.addView(go, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 14.dp; leftMargin = -go.glowPad })
        else {
            val line = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
            line.addView(go)
            line.addView(demo, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (-8).dp })
            left.addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 14.dp; leftMargin = -go.glowPad })
            demo.onClick = { cfg.demo = true; h.finish() }
        }
        go.onClick = { h.next() }
        val codes = I18n.languages + ""
        val chosen = cfg.language.takeIf { it in I18n.languages } ?: ""
        val buttons = codes.map { c ->
            WizButton(act, if (c.isEmpty()) t("wizard.welcome.auto") else c, if (c == chosen) R.drawable.ic_check else 0).also { b ->
                b.onClick = { choose(c) }
                langs.addView(b, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = (-16).dp })
            }
        }
        // The languages' own names are in their bundles: read on a worker.
        Bg.cpu.execute {
            val names = codes.map { if (it.isEmpty()) "" else I18n.nameOf(it) }
            Bg.main.post { buttons.forEachIndexed { i, b -> if (names[i].isNotEmpty()) b.text = names[i] } }
        }
        caption(act, t("wizard.welcome.panel")).let { body.addView(it, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = 8.dp }) }
        h.all.filter { h.steps.isTask(it.key) }.forEach { s ->
            val i = h.steps.keys.indexOf(s.key)
            body.addView(MarkRow(act, h.accent, h.green).apply {
                mark = MarkRow.NUMBER; number = "${i + 1}"; text = s.name
                hint = if (h.steps.isRequired(s.key)) t("wizard.badge.required") else s.hint
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    override fun focus(): View = go

    /** Another language: stored, then Navi starts anew in it and the wizard goes on with the step after this one. */
    private fun choose(code: String) {
        if (code == (cfg.language.takeIf { it in I18n.languages } ?: "")) return
        cfg.language = code
        cfg.setupResume = h.steps.keys.getOrElse(1) { "" }
        cfg.flush()
        act.startActivity(Intent(act, act.javaClass).setAction(Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}

/**
 * Fertig (e16): every step with ✓, „später“ (skipped, and where to catch up) or „–“ (not needed); „Zu Navi“ sets
 * `setup.done`. On the Swisscom box with its live TV ready and no box permission yet (both steps that ask it were
 * skipped), one more line offers it: the live TV's cold start and the last channel need the box shell.
 */
class DoneStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.DONE
    override val name get() = t("wizard.done.name")
    override fun title() = t("wizard.done.title")
    override fun text() = t("wizard.done.text")

    private val toNavi = WizButton(act, t("wizard.done.go"), R.drawable.ic_arrow_forward, trailing = true)
    private val again = WizButton(act, t("wizard.done.skipped"))
    private val rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }

    override fun build() {
        val line = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
        line.addView(toNavi)
        line.addView(again, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (-8).dp })
        left.addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 8.dp; leftMargin = -toNavi.glowPad })
        toNavi.onClick = { h.finish() }
        again.onClick = { h.steps.firstSkipped().takeIf { it >= 0 }?.let { h.goTo(h.steps.keys[it]) } }
        body.addView(caption(act, t("wizard.done.panel")))
        body.addView(rows, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4.dp })
    }

    override fun focus(): View = toNavi

    override fun enter(forward: Boolean) {
        rows.removeAllViews()
        again.visibility = if (h.steps.firstSkipped() >= 0) View.VISIBLE else View.GONE
        val lang = I18n.nameOf(I18n.language)
        add(line(t("wizard.done.language"), lang, R.drawable.ic_settings, StepState.DONE))
        for (s in h.all) {
            if (!h.steps.isTask(s.key)) continue
            // A step not touched in this run may be done from before (a library connected earlier).
            val st = h.steps.state(s.key).let { if (it == StepState.OPEN && s.done()) StepState.DONE else it }
            val sub = when (st) {
                StepState.DONE -> s.summary()
                StepState.NOT_NEEDED -> t("wizard.rail.not_needed")
                StepState.SKIPPED -> t("wizard.done.later_where", s.later)
                StepState.OPEN -> t("wizard.done.open_where", s.later)
            }
            add(line(s.name, sub, s.icon, st))
        }
        if (liveNeedsBox()) add(boxRow())
    }

    private fun add(r: RowCard) = rows.addRow(r, rows.childCount == 0, r.glowPad, gap = 3)

    private fun line(title: String, sub: String, icon: Int, st: StepState) = RowCard(act, 26, info = true).also {
        it.icon = act.getDrawable(icon)
        it.title = title
        it.subtitle = sub
        it.trail = when (st) { StepState.DONE -> "✓"; StepState.NOT_NEEDED -> "–"; else -> t("wizard.done.later") }
        it.trailColor = if (st == StepState.DONE) h.green else 0xB3FFFFFF.toInt()
        it.faint = st != StepState.DONE
    }

    /** The Swisscom box's live TV is there and ready but Navi has no shell on the box (owner 2026-12-04). */
    private fun liveNeedsBox(): Boolean = HomeApp.lockedByVendor(act) && !BoxShell.ready &&
        PluginRegistry.all().filterIsInstance<LiveTv>().any { it.status().ready }

    private fun boxRow() = RowCard(act, 26).also { r ->
        r.icon = act.getDrawable(R.drawable.ic_tv)
        r.title = t("wizard.done.live_box")
        r.subtitle = t("wizard.done.live_box_hint")
        r.trail = t("wizard.done.live_box_action")
        r.chevron = true
        r.onClick = {
            r.subtitle = t("wizard.box.waiting")
            background({ BoxGrant.grant(act); true }) { ok ->
                r.subtitle = if (ok == true) t("wizard.box.done") else t("wizard.box.denied")
                if (ok == true) { r.trail = "✓"; r.trailColor = h.green; r.chevron = false }
            }
        }
    }
}
