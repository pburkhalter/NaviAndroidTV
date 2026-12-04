package ch.pburkhalter.navitv.ui.subpages

import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.PageLayout
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.ui.Colors
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.Grid
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.label
import ch.pburkhalter.navitv.ui.subpages.wizard.Step
import ch.pburkhalter.navitv.ui.subpages.wizard.StepRail
import ch.pburkhalter.navitv.ui.subpages.wizard.StepState
import ch.pburkhalter.navitv.ui.subpages.wizard.WizButton
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardHost
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps
import ch.pburkhalter.navitv.ui.subpages.wizard.badge
import ch.pburkhalter.navitv.ui.subpages.wizard.buildSteps
import ch.pburkhalter.navitv.ui.subpages.wizard.para

/**
 * The setup wizard (first start, Einstellungen → Allgemein → Assistent starten; drafts docs/design/einrichtung e1–e16,
 * docs/navigation.md → Setup wizard): the rail with every step by name, the step's words at the left and its live
 * panel at the right, one bar at the bottom („‹ Zurück“ · „Überspringen“ · „Weiter ›“). The steps themselves live in
 * [ch.pburkhalter.navitv.ui.subpages.wizard]; this screen only lays them out and moves between them. Shared by every
 * design (its colours from the design's tokens, the glass flat in Fokus).
 */
class WizardScreen(act: PageActivity) : SubpageScreen(act), WizardHost {
    override val key = Routes.WIZARD
    override val pathTitle: String get() = t("path.wizard")
    override val accent: Int = act.kit.theme.on
    override val green: Int = act.kit.theme.ready
    override lateinit var steps: WizardSteps
    override var all: List<Step> = emptyList()
    override var foundLibraries: List<Found>? = null
    override var keyListener: ((KeyEvent) -> Boolean)? = null

    /** Fokus draws its path over the subpages: everything a little lower. */
    private val shift = if (act.kit.pageBack) 0 else 30.dp
    private var forward = true

    private val rail = StepRail(act, accent)
    private val stepLine = label(act, "", 11f, Fonts.medium, Colors.TEXT_DIM)
    private val badgeView = badge(act)
    private val titleView = label(act, "", 30f, Fonts.bold).apply { setSingleLine(false); maxLines = 2 }
    private val textView = para(act)
    private val leftHolder = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
    private val panelHolder = FrameLayout(act).apply { clipChildren = false; clipToPadding = false }
    private val back = WizButton(act, t("common.back"), R.drawable.ic_arrow_back_ios_new)
    private val skip = WizButton(act, t("wizard.skip"))
    private val next = WizButton(act, t("common.next"), R.drawable.ic_arrow_forward, trailing = true)
    private val needHint = label(act, t("wizard.library.required"), 11f, Fonts.regular, Colors.TEXT_DIM)
    private val note = label(act, "", 11f, Fonts.regular, Colors.TEXT).apply {
        setPadding(14.dp, 9.dp, 14.dp, 9.dp)
        background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 8f.dp; setColor(0xCC0B1226.toInt()) }
        visibility = View.GONE
    }
    private val hideNote = Runnable { note.visibility = View.GONE }
    private val moveOn = Runnable { val s = cur(); if (s.done()) next() }
    private val poll = object : Runnable {
        override fun run() {
            val s = cur()
            val was = steps.state(s.key) == StepState.DONE
            if (s.done() != was) changed(s, s.phoneDriven)
            root.postDelayed(this, 1000)
        }
    }

    override val root: View = object : PageLayout(act) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = keyListener?.invoke(event) == true || super.dispatchKeyEvent(event)
    }.apply {
        clipChildren = false
        addView(rail, FrameLayout.LayoutParams(-1, -2).apply {
            leftMargin = Grid.EDGE.dp; rightMargin = Grid.EDGE.dp; topMargin = 24.dp + shift
        })
        val leftCol = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setPadding(0, 0, 40.dp, 0)
            val line = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(stepLine)
                addView(badgeView, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = 8.dp })
            }
            addView(line)
            addView(titleView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp })
            addView(textView, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 12.dp })
            addView(leftHolder, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 16.dp })
        }
        val body = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
            addView(leftCol, LinearLayout.LayoutParams(0, -2, 1f))
            addView(panelHolder, LinearLayout.LayoutParams(0, -2, 1f))
        }
        addView(body, FrameLayout.LayoutParams(-1, -2).apply {
            leftMargin = Grid.EDGE.dp; rightMargin = Grid.EDGE.dp; topMargin = 108.dp + shift
        })
        addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM).apply { leftMargin = Grid.EDGE.dp; bottomMargin = 80.dp })
        val bar = FrameLayout(act).apply {
            clipChildren = false
            addView(back, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
            val right = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                addView(needHint, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = 4.dp })
                addView(skip)
                addView(next, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (-4).dp })
            }
            addView(right, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
        }
        addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            val g = back.glowPad
            leftMargin = Grid.EDGE.dp - g; rightMargin = Grid.EDGE.dp - g; bottomMargin = 32.dp - g
        })
    }

    init {
        back.onClick = { goBack() }
        skip.onClick = { skipStep() }
        next.onClick = { next() }
        // The bar's ends hold the focus (Right from „Überspringen“ beside a dimmed „Weiter“ found Fokus's header tools).
        ch.pburkhalter.navitv.ui.kit.keys(back) { it == KeyEvent.KEYCODE_DPAD_LEFT || it == KeyEvent.KEYCODE_DPAD_DOWN }
        ch.pburkhalter.navitv.ui.kit.keys(skip) {
            it == KeyEvent.KEYCODE_DPAD_DOWN || (it == KeyEvent.KEYCODE_DPAD_RIGHT && (next.dim || next.visibility != View.VISIBLE))
        }
        ch.pburkhalter.navitv.ui.kit.keys(next) { it == KeyEvent.KEYCODE_DPAD_RIGHT || it == KeyEvent.KEYCODE_DPAD_DOWN }
    }

    private fun cur(): Step = all[steps.index]

    override fun defaultFocus(): View {
        val s = cur()
        s.focus()?.takeIf { it.isFocusable && it.isShown }?.let { return it }
        return when {
            next.visibility == View.VISIBLE && !next.dim -> next
            skip.visibility == View.VISIBLE -> skip
            else -> back
        }
    }

    /** Opened (first start, Einstellungen → Assistent starten): the steps anew, from the first (or where a restart left it). */
    override fun onOpen() {
        val built = buildSteps(this)
        all = built.first
        steps = built.second
        foundLibraries = null
        val resume = Config.get(act).setupResume
        if (resume.isNotEmpty()) { steps.resume(resume); Config.get(act).setupResume = "" } else steps.go(0)
        forward = true
    }

    /** Back in front (after another app, the box's settings): the same step, checked anew. */
    override fun onShow() {
        if (all.isEmpty()) onOpen()
        show(steps.index, forward)
        root.removeCallbacks(poll)
        root.postDelayed(poll, 1000)
    }

    override fun onHide() {
        root.removeCallbacks(poll)
        root.removeCallbacks(moveOn)
        if (all.isNotEmpty()) cur().exit()
        keyListener = null
        WebSetup.tvStep = null
        WebSetup.close()
    }

    override fun onBack(): Boolean = goBack()

    private fun goBack(): Boolean {
        if (cur().onBack()) { refresh(); return true }
        val p = steps.prevIndex()
        if (p < 0) return false
        show(p, false)
        return true
    }

    private fun show(i: Int, fwd: Boolean) {
        if (all.isNotEmpty() && i != steps.index) cur().exit()
        root.removeCallbacks(moveOn)
        forward = fwd
        steps.go(i)
        val s = cur()
        s.ensureBuilt()
        swap(leftHolder, s.left)
        swap(panelHolder, if (s.hasPanel) s.panel else null)
        WebSetup.tvStep = WebSetup.TvStep(s.phoneAnchor, i + 1, steps.count, s.name)
        refresh()
        s.enter(fwd)
        // enter may have passed the step over (not needed): then another step shows already.
        if (cur() === s) { refresh(); defaultFocus().requestFocus() }
    }

    private fun swap(holder: FrameLayout, v: View?) {
        if (holder.childCount == 1 && holder.getChildAt(0) === v) return
        holder.removeAllViews()
        if (v == null) return
        (v.parent as? android.view.ViewGroup)?.removeView(v)
        holder.addView(v, FrameLayout.LayoutParams(-1, -2))
    }

    /** The rail, the texts and the bar as the current step stands now. */
    private fun refresh() {
        val s = cur()
        val i = steps.index
        val done = s.done()
        if (steps.isTask(s.key)) steps.setDone(s.key, done)
        rail.set(all.map { it.name }, steps.keys.map { steps.state(it) }, i, steps.keys.map { steps.isRequired(it) },
            t("wizard.badge.required")) { st -> if (st == StepState.NOT_NEEDED) t("wizard.rail.not_needed") else t("wizard.rail.skipped") }
        val task = steps.isTask(s.key)
        stepLine.text = t("wizard.step_of", i + 1, steps.count)
        badgeView.text = s.badge
        badgeView.visibility = if (task) View.VISIBLE else View.GONE
        if (steps.isRequired(s.key)) badgeView.setTextColor(accent) else badgeView.setTextColor(Colors.TEXT_DIM)
        titleView.text = s.title()
        textView.text = s.text()
        back.visibility = if (i > 0) View.VISIBLE else View.INVISIBLE
        val hadFocus = skip.isFocused
        skip.visibility = if (task && steps.canSkip(s.key) && !done) View.VISIBLE else View.GONE
        next.visibility = if (task) View.VISIBLE else View.GONE
        next.text = s.nextLabel() ?: t("common.next")
        next.dim = !s.nextEnabled()
        needHint.visibility = if (task && steps.isRequired(s.key) && !done) View.VISIBLE else View.GONE
        if (hadFocus && skip.visibility != View.VISIBLE) (if (!next.dim) next else defaultFocus()).requestFocus()
    }

    override fun changed(s: Step, auto: Boolean) {
        if (all.isEmpty() || s !== cur()) return
        val before = steps.state(s.key) == StepState.DONE
        refresh()
        val now = s.done()
        if (now && !before) {
            // Done: „Weiter“ takes the focus (a phone-driven step moves on by itself after 2 s of ✓).
            if (!next.dim && (root.findFocus() == null || root.findFocus() === skip || auto)) next.requestFocus()
            if (auto) root.postDelayed(moveOn, 2000)
        }
    }

    override fun refocus() { defaultFocus().requestFocus() }

    override fun next() {
        val s = cur()
        if (s.onNext()) { refresh(); return }
        // „Weiter“ is dimmed (not focusable) until the step is done; a required step never goes on without it.
        if (!s.nextEnabled() || !steps.mayLeave(s.key, s.done() || !steps.isTask(s.key))) return
        // Willkommen counts as done once left forward (its ✓ on the rail).
        steps.setDone(s.key, s.done() || !steps.isTask(s.key))
        show(steps.nextIndex(), true)
    }

    private fun skipStep() {
        val s = cur()
        if (!steps.skip(s.key)) return
        note.text = t("wizard.skipped_note", s.name, s.later)
        note.visibility = View.VISIBLE
        root.removeCallbacks(hideNote)
        root.postDelayed(hideNote, 5000)
        show(steps.nextIndex(), true)
    }

    override fun notNeeded(s: Step) {
        if (s !== cur()) return
        steps.notNeeded(s.key)
        val p = steps.prevIndex()
        if (forward || p < 0) show(steps.nextIndex(), true) else show(p, false)
    }

    override fun goTo(key: String) {
        val i = steps.keys.indexOf(key)
        if (i >= 0) show(i, i > steps.index)
    }

    override fun finish() {
        Config.get(act).setupDone = true
        WebSetup.tvStep = null
        act.say(t("wizard.done_message"), 5)
        act.goHome()
    }
}
