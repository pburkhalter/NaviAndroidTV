package ch.pburkhalter.navitv.ui.subpages

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.core.SourceControl
import ch.pburkhalter.navitv.data.ExternalSource
import ch.pburkhalter.navitv.keys.KeyGuardian
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.system.BoxShell
import ch.pburkhalter.navitv.system.TvRouting
import ch.pburkhalter.navitv.ui.Colors
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.PillButton
import ch.pburkhalter.navitv.ui.SetupPanel
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.label
import java.io.IOException
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.PageLayout

/**
 * First-start setup wizard (also from Settings → Setup): box permission, Menu key, TV type and pairing,
 * external sources,
 * media library (with the remote access when its server cannot be reached), Spotify, addresses and tokens via phone,
 * done. Every step can be skipped; done steps show ✓.
 */
class WizardScreen(act: PageActivity) : SubpageScreen(act) {
    override val key = "wizard"
    override val pathTitle: String get() = t("path.wizard")

    private companion object {
        fun preset(cat: String, id: String, name: String, short: String, color: Int) =
            ExternalSource(id, name, short, 0, color, true, "", "", short, cat)

        /** New sources to pick from; names in the UI language (stored as typed, changeable through the API). */
        /** The panel's place under the step's text (dp), and its least distance to the text and the buttons. */
        const val PANEL_TOP = 240
        const val PANEL_GAP = 16

        fun presets() = listOf(
            preset(ExternalSource.CONSOLE, "ps5", "PlayStation 5", "PS5", 0xFF1E3F9A.toInt()),
            preset(ExternalSource.CONSOLE, "switch", "Nintendo Switch", "Switch", 0xFFC0283A.toInt()),
            preset(ExternalSource.CONSOLE, "xbox", "Xbox", "Xbox", 0xFF1F7A34.toInt()),
            preset(ExternalSource.CONSOLE, "pc", t("wizard.preset.pc"), "PC", 0xFF4A3A8C.toInt()),
            preset(ExternalSource.CONSOLE, "console", t("wizard.preset.console"), t("wizard.preset.console_short"), 0xFF3A4A6A.toInt()),
            preset(ExternalSource.PLAYER, "appletv", "Apple TV", "Apple TV", 0xFF3A3A44.toInt()),
            preset(ExternalSource.PLAYER, "bluray", t("wizard.preset.bluray"), t("wizard.preset.bluray_short"), 0xFF1B4F9C.toInt()),
            preset(ExternalSource.PLAYER, "streaming", t("wizard.preset.streaming"), t("wizard.preset.streaming_short"), 0xFF6A3A8C.toInt()),
            preset(ExternalSource.PLAYER, "player", t("wizard.preset.player"), t("wizard.preset.player_short"), 0xFF3A5A6A.toInt()),
            preset(ExternalSource.OTHER, "camera", t("wizard.preset.camera"), t("wizard.preset.camera_short"), 0xFF5A4A3A.toInt()),
            preset(ExternalSource.OTHER, "laptop", t("wizard.preset.laptop"), t("wizard.preset.laptop_short"), 0xFF3A4A5A.toInt()),
            preset(ExternalSource.OTHER, "other", t("wizard.preset.other"), t("wizard.preset.other_short"), 0xFF4A4A5A.toInt()),
            preset(ExternalSource.LIVE, "live", t("source.category.live"), t("source.category.live"), 0xFF2E4A78.toInt()),
        )
    }

    private class Step(val title: String, val text: String, val action: String?, val done: () -> Boolean, val flow: (() -> SetupFlow)?)

    private val steps: List<Step> by lazy { buildSteps() }
    private var index = 0

    private val stepLabel = label(act, "", 15f, Fonts.medium, Colors.TEXT_DIM)
    /** A design with a path of its own (Fokus): the steps as a bar, text and buttons at the left, the panel beside them. */
    private val pathLayout = act.kit.pageBack == false
    private val bar = StepBar(act)
    private val title = label(act, "", 34f, Fonts.semibold)
    private val text = label(act, "", 17f, Fonts.regular, Colors.TEXT_DIM).apply { setSingleLine(false); maxLines = 4 }
    private val panel = SetupPanel(act, compact = true) { act.fairy.wake() }
    private val primary = PillButton(act, "", R.drawable.ic_check, 54, 17f)
    private val next = PillButton(act, t("wizard.skip"), R.drawable.ic_arrow_forward, 54, 17f)
    private val head = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        if (pathLayout) {
            val line = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(bar, LinearLayout.LayoutParams(-2, 6.dp))
                addView(stepLabel, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = 14.dp })
            }
            addView(line, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = 18.dp })
        } else addView(stepLabel)
        addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 6.dp })
        addView(text, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp })
    }
    private val buttons = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = if (pathLayout) Gravity.START else Gravity.CENTER
        addView(primary)
        addView(next, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (-10).dp })
    }

    override val root: View = object : PageLayout(act) {
        /**
         * The panel at its place under the step's text; a tall one (the phone step's QR code, choices in several
         * lines) moves up just enough to end above the buttons' visible pills, never into the step's text.
         */
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (pathLayout) return
            val end = buttons.top + primary.glowPad - PANEL_GAP.dp
            val top = minOf(PANEL_TOP.dp, end - panel.height).coerceAtLeast(head.bottom + PANEL_GAP.dp)
            panel.offsetTopAndBottom(top - panel.top)
        }
    }.apply {
        if (pathLayout) {
            // Fokus (assistent.png): the bar, the step's text and its buttons at the left half, the panel at the right.
            head.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { topMargin = 24.dp; leftMargin = -primary.glowPad })
            addView(head, FrameLayout.LayoutParams(ch.pburkhalter.navitv.ui.Ui.screenW / 2, -2).apply { leftMargin = ch.pburkhalter.navitv.ui.Grid.EDGE.dp; topMargin = 70.dp })
            addView(panel, FrameLayout.LayoutParams(ch.pburkhalter.navitv.ui.Ui.screenW * 2 / 5, -2).apply { leftMargin = ch.pburkhalter.navitv.ui.Ui.screenW * 11 / 20; topMargin = 110.dp })
        } else {
            addView(head, FrameLayout.LayoutParams(-1, -2).apply { leftMargin = ch.pburkhalter.navitv.ui.Grid.EDGE.dp; rightMargin = 140.dp; topMargin = 70.dp })
            addView(panel, FrameLayout.LayoutParams(-1, -2).apply { topMargin = PANEL_TOP.dp })
            addView(buttons, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = 40.dp })
        }
    }

    init {
        for (b in listOf(primary, next)) { b.fairyAnchorX = 1f; b.fairyAnchorY = 0f; b.fairyScale = 0.5f }
        primary.onClick = { runStep() }
        next.onClick = { go(index + 1) }
    }

    override fun defaultFocus(): View = primary

    /** Opened (first start, Einstellungen → Assistent starten): from step 1. */
    override fun onOpen() { index = 0 }

    /** Back in front (after the box's settings, another app): the same step, its ✓ when it got done meanwhile. */
    override fun onShow() = go(index)

    override fun onHide() {
        panel.cancel()
        WebSetup.close()
    }

    override fun onBack(): Boolean {
        if (index > 0) { go(index - 1); return true }
        return false
    }

    private fun go(i: Int) {
        panel.cancel()
        WebSetup.close()
        if (i >= steps.size) { finish(); return }
        index = i.coerceAtLeast(0)
        panel.clear()
        focusStep(steps[index], showStep())
    }

    /**
     * The current step's texts and buttons (its ✓ and „Nochmals“ once done); the panel keeps what it shows. Whether it
     * is done, which it answers, is asked once (some checks ask the system: a binder call).
     */
    private fun showStep(): Boolean {
        val s = steps[index]
        val done = s.flow != null && s.done()
        stepLabel.text = if (pathLayout) t("wizard.step_short", index + 1, steps.size) else t("wizard.step", index + 1, steps.size)
        bar.set(index, steps.size)
        title.text = s.title + if (done) "  ✓" else ""
        text.text = s.text
        primary.visibility = if (s.action != null) View.VISIBLE else View.GONE
        // A step without a task (welcome) has one button only.
        next.visibility = if (s.flow == null && s.action != null) View.GONE else View.VISIBLE
        primary.text = if (done) t("common.again") else s.action.orEmpty()
        next.text = when {
            index == steps.size - 1 -> t("wizard.finish")
            s.flow == null || done -> t("common.next")
            else -> t("wizard.skip")
        }
        return done
    }

    /** A done step offers the next one, else its action. */
    private fun focusStep(s: Step, done: Boolean) = (if (done) next else if (s.action != null) primary else next).requestFocus()

    private fun runStep() {
        val s = steps[index]
        val f = s.flow ?: run { go(index + 1); return }
        primary.visibility = View.GONE
        next.text = t("wizard.skip")
        // The flow's last words stay on the panel (an error, „nicht erkannt“, ✓); the step's ✓ and buttons follow.
        panel.run(f()) { focusStep(steps[index], showStep()) }
        panel.postDelayed({ panel.choiceFocus()?.requestFocus() }, 400)
    }

    private fun finish() {
        Config.get(act).setupDone = true
        act.say(t("wizard.done_message"), 5)
        act.goHome()
    }

    // ---- steps -------------------------------------------------------------------------------------------------

    private fun buildSteps(): List<Step> {
        val list = ArrayList<Step>()
        list += Step(t("wizard.welcome.title"), t("wizard.welcome.text"), t("wizard.welcome.action"), { true }, null)
        list += Step(t("wizard.box.title"), t("wizard.box.text"), t("wizard.box.action"), { BoxShell.ready }) {
            SetupFlow { ui ->
                ui.show(t("wizard.box.waiting"))
                Thread.sleep(800)
                if (BoxShell.run("echo ok", 90_000).trim() != "ok") throw IOException(t("wizard.box.denied"))
                // Overlay for fairy messages over other apps, and app starts from the background (API).
                BoxShell.run("appops set ${act.packageName} SYSTEM_ALERT_WINDOW allow")
                ui.show(t("wizard.box.done"), "✓")
            }
        }
        if (!ch.pburkhalter.navitv.system.HomeApp.lockedByVendor(act)) {
            // Other Android TV boxes: Navi can be the real home screen (Home key → Navi), no key service needed.
            list += Step(t("wizard.home_app.title"), t("wizard.home_app.text"), t("wizard.home_app.action"), { ch.pburkhalter.navitv.system.HomeApp.isDefault(act) }) {
                SetupFlow { ui ->
                    act.runOnUiThread { ch.pburkhalter.navitv.system.HomeApp.offer(act) }
                    ui.show(t("wizard.home_app.choose"))
                    var waited = 0
                    while (!ui.cancelled && !ch.pburkhalter.navitv.system.HomeApp.isDefault(act) && waited < 120) { Thread.sleep(500); waited++ }
                    if (ch.pburkhalter.navitv.system.HomeApp.isDefault(act)) ui.show(t("wizard.home_app.done"), "✓")
                    else ui.show(t("wizard.home_app.not_chosen"), null)
                }
            }
        }
        list += Step(t("wizard.menu_key.title"), if (ch.pburkhalter.navitv.system.HomeApp.lockedByVendor(act))
                t("wizard.menu_key.text")
            else t("wizard.menu_key.text_optional"),
            t("wizard.menu_key.action"), { KeyGuardian.wanted(act) && KeyGuardian.isEnabled(act) }) { KeyGuardian.setupFlow(act) }
        list += Step(t("wizard.tv.title"), t("wizard.tv.text"), t("wizard.tv.action"), { tvDone() }) { tvFlow() }
        list += Step(t("wizard.sources.title"), t("wizard.sources.text"), t("wizard.sources.action"),
            { Config.get(act).sources.filter { it.enabled }.all { it.source.isNotEmpty() } }) { sourcesFlow() }
        PluginRegistry.media()?.let { lib ->
            lib.setup()?.let { flow -> list += Step(lib.name, lib.description, t("wizard.media.action"), { lib.status().ready }) { libraryFlow(flow) } }
        }
        // Seerr (H2, owner 2026-11-29): after the media library, only when its address is given (no discovery); it signs
        // the active profile in by itself (Quick Connect), else the phone page's login.
        PluginRegistry.realRequests()?.takeIf { it.hasSetup }?.let { rq ->
            rq.setup()?.let { flow -> list += Step(rq.name, rq.description, t("wizard.media.action"), { rq.status().ready }) { flow } }
        }
        // Spotify (owner 2026-11-27: the wizard leads through it): the QR code to its part of the phone page and its steps
        // in short, which follow the phone.
        for (m in PluginRegistry.musicServices()) {
            m.setup()?.let { list += Step(m.name, m.description, t("wizard.media.action"), { m.status().ready }) { it } }
        }
        list += Step(t("wizard.phone.title"), t("wizard.phone.text"), t("wizard.phone.action"),
            { PluginRegistry.toSetUp().filter { p -> p.fields.any { it.secret } }.all { it.status().ready } }) { phoneFlow() }
        list += Step(t("wizard.done.title"), t("wizard.done.text"), null, { true }, null)
        return list
    }

    /**
     * The media library's own flow. Its server not answering at all, while the remote access is not set up and could
     * carry the address (a name or a tailnet address, never a LAN one), may be a friend's TV outside the owner's home:
     * the panel then offers „Nochmals versuchen“ first and „Fernzugang einrichten“ (Tailscale's flow, then the library's
     * again); the wizard's „Überspringen“ stays. A TV at home reaching its server never sees it (docs/plugins.md →
     * Tailscale).
     */
    private fun libraryFlow(lib: SetupFlow) = SetupFlow { ui ->
        while (!ui.cancelled) {
            try {
                lib.run(ui)
                return@SetupFlow
            } catch (e: IOException) {
                val tunnel = PluginRegistry.tunnel()
                if (ui.cancelled || tunnel == null || tunnel.status().ready || !Errors.unreachable(e) ||
                    PluginRegistry.libraryAddresses().none(tunnel::mayCarry)) throw e
                ui.show(Errors.text(e), null, t("wizard.tunnel.offer"))
                when (ui.choose(Errors.text(e), listOf(t("wizard.tunnel.retry"), t("wizard.tunnel.set_up")))) {
                    0 -> {}
                    1 -> tunnel.setup()?.run(ui)
                    else -> return@SetupFlow
                }
            }
        }
    }

    private fun tvDone(): Boolean {
        val want = Config.get(act).tvPlugin
        if (want == Config.TV_NONE) return true
        return want.isNotEmpty() && PluginRegistry.tv()?.status()?.ready == true
    }

    /** TV type (one plugin per make, or none = HDMI-CEC only), then that plugin's pairing. */
    private fun tvFlow() = SetupFlow { ui ->
        val cfg = Config.get(act)
        val tvs = PluginRegistry.tvs()
        val i = ui.choose(t("wizard.tv.which"), tvs.map { it.name } + t("wizard.tv.other"))
        if (i < 0 || ui.cancelled) return@SetupFlow
        if (i >= tvs.size) {
            Bg.onMain { cfg.tvPlugin = Config.TV_NONE }
            ui.show(t("wizard.tv.no_pairing"), "✓", t("wizard.tv.no_pairing_hint"))
            return@SetupFlow
        }
        val tv = tvs[i]
        Bg.onMain { cfg.tvPlugin = tv.id }
        tv.setup()?.run(ui)
        if (ui.cancelled) return@SetupFlow
        // Navi is on screen right now, so the TV's current input is the one the box is on.
        val cur = (tv as? SourceControl)?.let { try { it.current() } catch (e: Exception) { null } }
        if (cur != null) Bg.onMain { cfg.boxSource = "${tv.id}:$cur" }
        ui.show(t("wizard.tv.paired", tv.name), "✓", if (cur != null) t("wizard.tv.box_input", cur) else "")
    }

    /** External sources: detect inputs, change category, show/hide, add new ones from presets. */
    private fun sourcesFlow() = SetupFlow { ui ->
        val cfg = Config.get(act)
        val boxRef = cfg.boxSource
        while (!ui.cancelled) {
            val cs = cfg.sources
            val opts = cs.map { c ->
                "${c.short} · ${ExternalSource.categoryName(c.category)}: " +
                    when { !c.enabled -> t("wizard.sources.off"); c.source.isNotEmpty() -> c.source.substringAfter(':'); else -> "?" }
            } + t("wizard.sources.new") + t("wizard.finish")
            val i = ui.choose(t("wizard.sources.which"), opts)
            if (i < 0 || i > cs.size) { ui.show(t("wizard.sources.done"), "✓"); return@SetupFlow }
            val c = if (i == cs.size) addSource(ui, cfg) ?: continue else cs[i]
            val cats = ExternalSource.CATEGORIES
            val nextCat = cats[(cats.indexOf(c.category) + 1).mod(cats.size)]
            val a = if (i == cs.size) 0 else ui.choose(c.name, listOf(t("wizard.sources.detect"),
                t("wizard.sources.category", ExternalSource.categoryName(c.category), ExternalSource.categoryName(nextCat)),
                if (c.enabled) t("wizard.sources.hide") else t("wizard.sources.show"), t("common.back")))
            when (a) {
                1 -> { Bg.onMain { cfg.setSources(cfg.sources.map { if (it.id == c.id) it.copy(category = nextCat) else it }) }; continue }
                2 -> { Bg.onMain { cfg.setSources(cfg.sources.map { if (it.id == c.id) it.copy(enabled = !it.enabled) else it }) }; continue }
                0 -> {}
                else -> continue
            }
            if (TvRouting.currentRef() == null) throw IOException(t("wizard.sources.pair_first"))
            ui.show(t("wizard.sources.switch_now", c.name), null, t("wizard.sources.switch_hint"))
            val until = System.currentTimeMillis() + 120_000
            var found: String? = null
            while (!ui.cancelled && System.currentTimeMillis() < until) {
                Thread.sleep(1500)
                val cur = TvRouting.currentRef() ?: continue
                if (cur != boxRef) { found = cur; break }
            }
            val ref = found ?: continue
            val hdmi = ref.substringAfter("HDMI", "0").toIntOrNull() ?: 0
            Bg.onMain { cfg.setSources(cfg.sources.map { if (it.id == c.id) it.copy(source = ref, hdmi = hdmi, enabled = true, hint = "") else it }) }
            Thread.sleep(1500)
            TvRouting.showBoxQuietly(act)
            ui.show(t("wizard.sources.found", c.name, ref.substringAfter(':')), "✓")
            Thread.sleep(1800)
        }
    }

    /** New source from presets per category (no typing with the remote; names can be changed via the API). */
    private fun addSource(ui: ch.pburkhalter.navitv.core.SetupUi, cfg: Config): ExternalSource? {
        val cats = ExternalSource.CATEGORIES
        val ci = ui.choose(t("wizard.sources.kind"), cats.map { ExternalSource.categoryName(it) } + t("common.back"))
        if (ci < 0 || ci >= cats.size) return null
        val cat = cats[ci]
        val presets = presets().filter { it.category == cat }
        val pi = ui.choose(ExternalSource.categoryName(cat), presets.map { it.name } + t("common.back"))
        if (pi < 0 || pi >= presets.size) return null
        val p = presets[pi]
        val ids = cfg.sources.map { it.id }.toSet()
        var id = p.id
        var n = 2
        while (id in ids) id = "${p.id}${n++}"
        val src = p.copy(id = id, enabled = true)
        Bg.onMain { cfg.setSources(cfg.sources + src) }
        return src
    }

    private fun phoneFlow() = WebSetup.flow(act)
}

/** The wizard's steps as short segments (Fokus): done ones light, the current one in the accent, the others faint. */
private class StepBar(ctx: android.content.Context) : View(ctx) {
    private var index = 0
    private var count = 0
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val seg = 22.dp
    private val gap = 7.dp

    fun set(i: Int, n: Int) {
        if (i == index && n == count) return
        val grow = n != count
        index = i; count = n
        if (grow) requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(maxOf(0, count * seg + (count - 1) * gap), MeasureSpec.getSize(heightMeasureSpec))

    override fun onDraw(canvas: android.graphics.Canvas) {
        val h = height.toFloat()
        for (i in 0 until count) {
            paint.color = when { i < index -> 0xFFF2F3F5.toInt(); i == index -> ACCENT; else -> 0x33FFFFFF }
            val x = (i * (seg + gap)).toFloat()
            canvas.drawRoundRect(x, 0f, x + seg, h, h / 2, h / 2, paint)
        }
    }

    companion object { const val ACCENT = 0xFFF5C46B.toInt() }
}
