package ch.pburkhalter.navitv.ui.subpages.wizard

import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.keys.KeyCapture
import ch.pburkhalter.navitv.keys.KeyGuardian
import ch.pburkhalter.navitv.keys.KeyRule
import ch.pburkhalter.navitv.keys.KeyRules
import ch.pburkhalter.navitv.keys.KeyService
import ch.pburkhalter.navitv.keys.PressClassifier
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.system.HomeApp
import ch.pburkhalter.navitv.ui.Colors
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.label

/**
 * Fernbedienung (drafts e3–e5): „Drücke die Taste, die Navi öffnen soll“. Navi listens 25 s for one key: the Menu/Home
 * key reaches only the accessibility key filter ([KeyService.capture]; switched on first, with the box permission just
 * in time: „Menü-Taste nehmen“), any other key also the screen ([WizardHost.keyListener]). Then what a short, a long
 * and a double press do (Live-TV only with a live TV, the box's system menu only on the Swisscom box), „Testen“ writes
 * the rule to `keys.map` ([KeyRules.withRule]) and the test shows what each press would do ([PressClassifier]), without
 * doing it.
 */
class RemoteStep(h: WizardHost) : Step(h) {
    override val key = WizardSteps.REMOTE
    override val name get() = t("wizard.remote.name")
    override val hint get() = t("wizard.remote.hint")
    override val later get() = t("wizard.later.general")
    override val icon get() = R.drawable.ic_home

    private enum class Phase { LISTEN, CHOSEN, TEST }
    private var phase = Phase.LISTEN
    private var code = 0
    private val actions = arrayOf("navi", "none", "none")
    private var saved = false
    private var homeDefault = false
    private var deadline = 0L
    private var warning = ""

    private val takeMenu = WizButton(act, t("wizard.remote.take_menu"), R.drawable.ic_home)
    private val asHome = WizButton(act, t("wizard.remote.as_home"))
    private val listenAgain = WizButton(act, t("wizard.remote.listen_again"), R.drawable.ic_refresh)
    private val otherKey = WizButton(act, t("wizard.remote.other_key"))
    private val leftNote = para(act, "", 11f)
    private val art = RemoteArt(act, h.accent)
    private val listenStatus = MarkRow(act, h.accent, h.green)
    private val rows = Array(3) { RowCard(act, 40) }
    private val checks = Array(3) { MarkRow(act, h.accent, h.green) }
    private val testNote = para(act, "", 11f)
    private var classifier: PressClassifier? = null
    private val tick = object : Runnable {
        override fun run() {
            when (phase) {
                Phase.LISTEN -> {
                    val left = ((deadline - SystemClock.uptimeMillis()) / 1000).toInt()
                    if (left <= 0) { stopListening(); showPanel(); return }
                    listenStatus.text = t("wizard.remote.listening", left)
                    panel.postDelayed(this, 1000)
                }
                Phase.TEST -> { classifier?.tick(SystemClock.uptimeMillis())?.let { pressed(it) }; panel.postDelayed(this, 80) }
                else -> {}
            }
        }
    }

    override fun title() = if (phase == Phase.TEST) t("wizard.remote.test_title") else t("wizard.remote.title")
    override fun text() = when (phase) {
        Phase.LISTEN -> t("wizard.remote.text")
        Phase.CHOSEN -> t("wizard.remote.chosen_text")
        Phase.TEST -> t("wizard.remote.test_text")
    }

    override fun done() = saved || homeDefault || (cfg.menuKey && KeyService.live && phase == Phase.LISTEN)
    override fun nextLabel(): String? = if (phase == Phase.CHOSEN) t("wizard.remote.test") else null
    override fun nextEnabled() = phase != Phase.LISTEN || done()

    override fun summary(): String {
        val r = KeyRules.ruleFor(cfg.obj("keys").opt("map"), code.takeIf { it != 0 } ?: KeyCapture.HOME) ?: return t("wizard.summary.done")
        return t("wizard.remote.summary", keyName(r.code), actionName(r.short), actionName(r.long), actionName(r.double))
    }

    override fun build() {
        takeMenu.onClick = { takeMenuKey() }
        asHome.onClick = { HomeApp.offer(act) }
        listenAgain.onClick = { startListening(); showPanel() }
        otherKey.onClick = { phase = Phase.LISTEN; startListening(); showPanel() }
        listOf(takeMenu, asHome, listenAgain, otherKey).forEach { it.layoutParams = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = (-8).dp } }
        rows.forEachIndexed { i, r ->
            r.onCycle = { d -> cycle(i, d) }
            r.onClick = { cycle(i, 1) }
        }
    }

    override fun enter(forward: Boolean) {
        val app = act.applicationContext
        Bg.cpu.execute {
            val d = !HomeApp.lockedByVendor(app) && HomeApp.isDefault(app)
            Bg.main.post { if (d != homeDefault) { homeDefault = d; h.changed(this) } }
        }
        if (phase == Phase.LISTEN) startListening()
        if (phase == Phase.TEST) startTest()
        showPanel()
    }

    override fun exit() {
        stopListening()
        panel.removeCallbacks(tick)
        super.exit()
    }

    override fun focus(): View? = when (phase) {
        Phase.LISTEN -> if (needsBoxForMenu()) takeMenu else null
        Phase.CHOSEN -> rows[0]
        Phase.TEST -> null
    }

    override fun onBack(): Boolean = when (phase) {
        Phase.TEST -> { stopListening(); phase = Phase.CHOSEN; showPanel(); rows[0].requestFocus(); true }
        Phase.CHOSEN -> { phase = Phase.LISTEN; startListening(); showPanel(); true }
        Phase.LISTEN -> false
    }

    /** „Testen“: the rule written, the key service on (the box permission asked just in time), then the test. */
    override fun onNext(): Boolean {
        if (phase != Phase.CHOSEN) return false
        val rule = KeyRule(code, actions[0], actions[1].takeIf { it != "none" }, 600, actions[2].takeIf { it != "none" })
        cfg.obj("keys").put("map", KeyRules.withRule(cfg.obj("keys").opt("map"), rule))
        cfg.menuKey = true
        saved = true
        warning = ""
        phase = Phase.TEST
        startTest()
        showPanel()
        if (!KeyService.live) {
            testNote.text = t("wizard.box.asking")
            background({ KeyGuardian.enableBlocking(act); true }) { ok ->
                warning = if (ok == true) "" else t("wizard.remote.no_service", error)
                showPanel()
            }
        }
        return true
    }

    // ---- listening -------------------------------------------------------------------------------------------

    private fun needsBoxForMenu() = !KeyService.live && HomeApp.lockedByVendor(act)

    private fun startListening() {
        deadline = SystemClock.uptimeMillis() + LISTEN_MS
        KeyService.capture = { e -> onKey(e) }
        h.keyListener = { e -> if (KeyCapture.passes(e.keyCode)) false else { onKey(e); true } }
        panel.removeCallbacks(tick)
        panel.post(tick)
    }

    private fun stopListening() {
        KeyService.capture = null
        h.keyListener = null
        deadline = 0
    }

    private fun onKey(e: KeyEvent) {
        when (phase) {
            Phase.LISTEN -> if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) chosen(e.keyCode)
            Phase.TEST -> if (e.keyCode == code) {
                val c = classifier ?: return
                val p = if (e.action == KeyEvent.ACTION_DOWN) c.down(e.eventTime, e.repeatCount) else c.up(e.eventTime)
                p?.let { pressed(it) }
            }
            else -> {}
        }
    }

    /** „Menü-Taste nehmen“: the Menu key without pressing it; the key service on first (box permission just in time). */
    private fun takeMenuKey() {
        if (KeyService.live) { chosen(KeyCapture.HOME); return }
        warning = t("wizard.box.asking")
        showPanel()
        background({
            KeyGuardian.enableBlocking(act)
            var waited = 0
            while (!KeyService.live && waited < 30) { Thread.sleep(100); waited++ }
            true
        }) { ok ->
            if (ok == true) { warning = ""; chosen(KeyCapture.HOME) }
            else { warning = error; showPanel() }
        }
    }

    private fun chosen(c: Int) {
        code = c
        val old = KeyRules.ruleFor(cfg.obj("keys").opt("map"), c)
        val opts = options()
        actions[0] = old?.short?.takeIf { it in opts } ?: "navi"
        // The key's rule as it is, else the defaults: long → Live-TV, double → the box's system menu, where they exist.
        actions[1] = if (old != null) old.long?.takeIf { it in opts } ?: "none" else if ("live" in opts) "live" else "none"
        actions[2] = if (old != null) old.double?.takeIf { it in opts } ?: "none" else if ("system" in opts) "system" else "none"
        stopListening()
        phase = Phase.CHOSEN
        showPanel()
        h.changed(this)
        rows[0].requestFocus()
    }

    /** The actions a press may have here: Live-TV only with a live TV, the system menu only where Navi is not home. */
    private fun options(): List<String> {
        val o = ArrayList<String>()
        o += "navi"
        if (PluginRegistry.liveTvReady() != null) o += "live"
        o += listOf("navi:watch", "navi:music", "navi:home")
        if (HomeApp.lockedByVendor(act)) o += "system"
        o += "none"
        return o
    }

    private fun cycle(i: Int, d: Int) {
        val o = options().let { if (i == 0) it - "none" else it }
        actions[i] = o[((o.indexOf(actions[i]).coerceAtLeast(0)) + d).mod(o.size)]
        rows[i].trail = actionName(actions[i])
    }

    private fun startTest() {
        classifier = PressClassifier(600, PressClassifier.DOUBLE_MS, actions[1] != "none", actions[2] != "none")
        for (i in 0..2) checks[i].mark = MarkRow.OPEN
        KeyService.capture = { e -> onKey(e) }
        h.keyListener = { e -> if (e.keyCode == code) { onKey(e); true } else false }
        panel.removeCallbacks(tick)
        panel.post(tick)
    }

    private fun pressed(p: PressClassifier.Press) {
        checks[p.ordinal].mark = MarkRow.DONE
        checks[p.ordinal].hint = t("wizard.remote.seen")
        art.listening = false
        art.postDelayed({ art.listening = true }, 300)
        nextHint()
    }

    private fun nextHint() {
        val first = (0..2).firstOrNull { checks[it].visibility == View.VISIBLE && checks[it].mark != MarkRow.DONE }
        for (i in 0..2) if (checks[i].mark != MarkRow.DONE) {
            checks[i].mark = if (i == first) MarkRow.WAIT else MarkRow.OPEN
            checks[i].hint = if (i == first) pressHint(i) else ""
        }
    }

    // ---- the panel and the left part by phase -----------------------------------------------------------------

    private fun showPanel() {
        body.removeAllViews()
        left.removeAllViews()
        (listOf<View>(takeMenu, asHome, listenAgain, otherKey, listenStatus, testNote, art) + checks).forEach { v ->
            (v.parent as? android.view.ViewGroup)?.removeView(v)
        }
        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
        when (phase) {
            Phase.LISTEN -> {
                buttons.addView(takeMenu)
                if (!HomeApp.lockedByVendor(act)) buttons.addView(asHome)
                if (deadline == 0L) buttons.addView(listenAgain)
                leftNote.text = warning.ifEmpty {
                    when {
                        needsBoxForMenu() -> t("wizard.remote.menu_needs_box")
                        done() -> t("wizard.remote.current", summary())
                        else -> ""
                    }
                }
                listenStatus.mark = if (deadline == 0L) MarkRow.OPEN else MarkRow.WAIT
                if (deadline == 0L) listenStatus.text = t("wizard.remote.nothing_heard")
                art.listening = deadline != 0L
                val col = LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(act, t("wizard.remote.press"), 19f, Fonts.bold).apply { setSingleLine(false); maxLines = 2 })
                    addView(para(act, t("wizard.remote.press_hint"), 11.5f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp })
                    addView(listenStatus, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 14.dp })
                }
                body.addView(row(art, col))
            }
            Phase.CHOSEN -> {
                buttons.addView(otherKey)
                leftNote.text = ""
                body.addView(keyHeader())
                val titles = listOf(t("wizard.remote.short"), t("wizard.remote.long"), t("wizard.remote.double"))
                val subs = listOf(t("wizard.remote.short_hint"), t("wizard.remote.long_hint"), t("wizard.remote.double_hint"))
                rows.forEachIndexed { i, r ->
                    r.title = titles[i]; r.subtitle = subs[i]; r.trail = actionName(actions[i])
                    body.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (i == 0) 6.dp else (-14).dp; leftMargin = -r.glowPad; rightMargin = -r.glowPad })
                }
                body.addView(para(act, t("wizard.remote.choices", options().joinToString(" · ") { actionName(it) }), 10.5f),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = 4.dp })
            }
            Phase.TEST -> {
                leftNote.text = ""
                val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
                col.addView(caption(act, t("wizard.remote.probe")))
                val words = listOf(t("wizard.remote.short_word"), t("wizard.remote.long_word"), t("wizard.remote.double_word"))
                for (i in 0..2) {
                    checks[i].text = "${words[i]} · ${actionName(actions[i])}"
                    checks[i].visibility = if (i == 0 || actions[i] != "none") View.VISIBLE else View.GONE
                    col.addView(checks[i], LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp })
                }
                nextHint()
                testNote.text = warning.ifEmpty { t("wizard.remote.test_note") }
                col.addView(testNote, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 18.dp })
                art.listening = true
                body.addView(row(art, col))
            }
        }
        left.addView(buttons, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = -takeMenu.glowPad })
        left.addView(leftNote, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 8.dp })
        h.changed(this)
    }

    private fun row(art: View, col: View) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(art, LinearLayout.LayoutParams(110.dp, 250.dp))
        addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = 28.dp })
    }

    private fun keyHeader() = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val disc = ImageView(act).apply {
            setImageResource(if (code == KeyCapture.HOME) R.drawable.ic_home else R.drawable.ic_input)
            setColorFilter(0xFF0E1A30.toInt())
            setPadding(11.dp, 11.dp, 11.dp, 11.dp)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(h.accent) }
        }
        addView(disc, LinearLayout.LayoutParams(42.dp, 42.dp))
        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(act, keyName(code), 16f, Fonts.semibold))
            addView(label(act, keyDetail(code), 10.5f, Fonts.regular, Colors.TEXT_DIM), LinearLayout.LayoutParams(-2, -2).apply { topMargin = 3.dp })
        }
        addView(col, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = 14.dp })
    }

    private fun pressHint(i: Int) = when (i) {
        0 -> t("wizard.remote.press_short")
        1 -> t("wizard.remote.press_long")
        else -> t("wizard.remote.press_double")
    }

    private fun keyName(c: Int) = if (c == KeyCapture.HOME) t("wizard.remote.key_menu") else t("wizard.remote.key_other", rawName(c))
    private fun keyDetail(c: Int) = if (c == KeyCapture.HOME) t("wizard.remote.key_menu_detail") else KeyEvent.keyCodeToString(c)
    private fun rawName(c: Int) = KeyEvent.keyCodeToString(c).removePrefix("KEYCODE_").replace('_', ' ')

    private fun actionName(a: String?): String = when (a) {
        "navi" -> t("wizard.remote.action.navi")
        "live" -> t("wizard.remote.action.live")
        "navi:watch" -> t("wizard.remote.action.watch")
        "navi:music" -> t("wizard.remote.action.music")
        "navi:home" -> t("wizard.remote.action.home")
        "system" -> t("wizard.remote.action.system")
        null, "none" -> t("wizard.remote.action.none")
        else -> a
    }

    private companion object {
        const val LISTEN_MS = 25_000L
    }
}
