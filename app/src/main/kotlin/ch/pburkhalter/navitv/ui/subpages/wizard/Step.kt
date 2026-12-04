package ch.pburkhalter.navitv.ui.subpages.wizard

import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.ui.SetupPanel
import ch.pburkhalter.navitv.ui.dp

/** What a step may ask of the wizard ([ch.pburkhalter.navitv.ui.subpages.WizardScreen]). */
interface WizardHost {
    val act: PageActivity
    /** The design's accent (the current step, a key that listens) and its green (✓). */
    val accent: Int
    val green: Int
    val steps: WizardSteps
    /** Every step, in [steps]' order. */
    val all: List<Step>
    /** Servers the media library found at home, kept between Fernzugang and Mediathek (null: not asked yet). */
    var foundLibraries: List<ch.pburkhalter.navitv.core.Found>?

    /** [s] changed (done, its title, its buttons); [auto]: the phone finished it, the wizard moves on after 2 s of ✓. */
    fun changed(s: Step, auto: Boolean = false)
    /** „Weiter“: the next needed step. */
    fun next()
    /** [s] is not needed here: passed over in the direction the person was going. */
    fun notNeeded(s: Step)
    fun goTo(key: String)
    /** The step's own focus again (its focused view went away: a list became a flow). */
    fun refocus()
    fun finish()
    /** Every key the screen gets first while set (the remote step listens); true = taken. */
    var keyListener: ((KeyEvent) -> Boolean)?
}

/**
 * One step of the setup wizard: its words at the left ([title], [text], then its own [left] part: actions, notes) and
 * its live [panel] at the right (drafts e1–e16). Built when it first shows ([build]), then kept; [enter] each time it
 * shows, [exit] when it goes (flows stop there). [done] is asked often (the rail, „Weiter“): cheap, main thread.
 */
abstract class Step(val h: WizardHost) {
    val act: PageActivity get() = h.act
    val cfg: Config get() = Config.get(act)

    abstract val key: String
    /** The step's name on the rail and in the summary. */
    abstract val name: String
    /** What it is about, in two words (Willkommen's list: „Taste wählen“, „am Handy“). */
    open val hint: String get() = ""
    /** Where Fertig says it can be done later. */
    open val later: String get() = t("wizard.later.services")
    /** The icon of its summary line. */
    open val icon: Int get() = ch.pburkhalter.navitv.R.drawable.ic_settings
    /** The phone page's section for this step (WebSetup.tvStep); "" = none. */
    open val phoneAnchor: String get() = ""
    /** The phone drives it: the focus rests on „Überspringen“ and the TV moves on by itself when it is done. */
    open val phoneDriven: Boolean get() = false
    /** The label beside „Schritt n von m“. */
    open val badge: String get() = if (h.steps.isRequired(key)) t("wizard.badge.required") else t("wizard.badge.optional")

    abstract fun title(): String
    abstract fun text(): String

    val left = LinearLayout(h.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    val panel = PanelFrame(h.act)
    /** The panel's content column (inside its padding). */
    protected val body = LinearLayout(h.act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
    private var built = false

    fun ensureBuilt() {
        if (built) return
        built = true
        panel.addView(body, FrameLayout.LayoutParams(-1, -2).apply { setMargins(PAD.dp, PAD.dp - 4.dp, PAD.dp, PAD.dp - 4.dp) })
        build()
    }

    protected abstract fun build()

    open fun done(): Boolean = false
    open fun enter(forward: Boolean) {}
    open fun exit() { flowPanel?.cancel() }
    /** The step's own action to focus first; null: „Weiter“ when done, else „Überspringen“. */
    open fun focus(): View? = null
    /** A label for „Weiter“ while the step has a move of its own („Testen“); null = „Weiter“. */
    open fun nextLabel(): String? = null
    open fun nextEnabled(): Boolean = done()
    /** „Weiter“ pressed: true when the step took it (a phase of its own). */
    open fun onNext(): Boolean = false
    /** Back pressed: true when the step went back inside itself. */
    open fun onBack(): Boolean = false
    /** Fertig's line for this step once done („Wohnzimmer-TV gekoppelt“). */
    open fun summary(): String = t("wizard.summary.done")
    /** The panel shows (false: the step has none; the text uses the whole width). */
    open val hasPanel: Boolean get() = true

    // ---- a setup flow in the panel -----------------------------------------------------------------------------

    private var flowPanel: SetupPanel? = null

    /** A [SetupPanel] for the plugins' flows (pairing, Quick Connect, logins with QR codes); made once, in [body]. */
    protected fun flowPanel(): SetupPanel = flowPanel ?: SetupPanel(act, compact = true, choiceInset = 0, textScale = 0.72f, onActivity = { act.fairy.wake() }).also {
        flowPanel = it
    }

    /** Runs [flow] in the flow panel; [then] on the main thread when it ends (ok: no error, not cancelled). */
    protected fun runFlow(flow: SetupFlow, then: (Boolean) -> Unit = {}) {
        flowPanel().run(flow) { ok -> then(ok); h.changed(this) }
    }

    protected fun cancelFlow() { flowPanel?.cancel() }

    /** The phone page for [anchor] as a flow: its QR code and PIN, until [until] holds (polled; a worker). */
    protected fun phoneFlow(anchor: String, title: String, hint: String, until: () -> Boolean) = SetupFlow { ui ->
        val url = WebSetup.urlFor(act, anchor)
        ui.show(title, WebSetup.pin, hint)
        ui.link(url, t("wizard.phone.scan"))
        while (!ui.cancelled && !until()) Thread.sleep(700)
    }

    /**
     * Runs [work] on a worker, then [ui] with its answer (null when it threw; [error] its words) on the main thread while
     * this step still shows.
     */
    protected fun <T : Any> background(work: () -> T, ui: (T?) -> Unit) {
        Bg.flows.execute {
            val r = try { work() } catch (e: Exception) { error = ch.pburkhalter.navitv.core.net.Errors.text(e); null }
            Bg.main.post { if (h.all.getOrNull(h.steps.index) === this) ui(r) }
        }
    }

    /** The words of the last failure of [background]. */
    @Volatile protected var error: String = ""

    companion object {
        /** The panel's inner margin (dp). */
        const val PAD = 24
    }
}
