package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.Pairing
import ch.pburkhalter.navitv.api.ShareApk
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.PageLayout
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.SetupPanel
import ch.pburkhalter.navitv.ui.pages.BaselineText
import ch.pburkhalter.navitv.ui.pages.FixedLayer
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.textPaint
import ch.pburkhalter.navitv.ui.subpages.SubpageScreen

/**
 * Fokus's subpages (docs/designs/fokus/handy.png, koppeln.png): the phone page, sharing and a plugin's setup as text at
 * the left and the flow's panel (PIN, QR code, choices) at the right; a pairing request as a quiet dialog. The flows and
 * their logic are the ones of [ch.pburkhalter.navitv.host.Subpages]; the wizard stays Klar's screen in its Fokus layout.
 * Null: no Fokus page for [key] (the wizard, an unknown key).
 */
internal fun focusSubpage(act: PageActivity, th: Theme, key: String): Screen? = when (val r = Routes.parse(key)) {
    is Routes.Route.PairRequest -> FocusPairScreen(act, th, r.id)
    is Routes.Route.Phone -> when (r.anchor) {
        WebSetup.ANCHOR_SEARCH -> FocusSetupScreen(act, th, key, t("phone.search.title"), t("phone.search.subtitle")) { WebSetup.searchFlow(act) }
        WebSetup.ANCHOR_NOTE -> FocusSetupScreen(act, th, key, t("phone.note.title"), t("phone.note.subtitle")) { WebSetup.noteFlow(act) }
        else -> FocusSetupScreen(act, th, key, t("phone.title"), t("phone.subtitle")) { WebSetup.flow(act, r.anchor) }
    }
    is Routes.Route.Setup -> PluginRegistry.get(r.pluginId)?.let { p ->
        FocusSetupScreen(act, th, Routes.flow(p.id), t("setup.plugin_title", p.name), p.description) { p.setup() }
    }
    is Routes.Route.Page -> when (key) {
        Routes.PHONE -> FocusSetupScreen(act, th, key, t("phone.title"), t("phone.subtitle")) { WebSetup.flow(act) }
        Routes.SHARE -> FocusSetupScreen(act, th, key, t("share.title"), t("share.subtitle")) { ShareApk.flow(act) }
        else -> null
    }
    else -> null
}

/**
 * A [SetupFlow] in Fokus (handy.png): the title big and what it is at the left with „Nochmals“, the flow's panel (its
 * PIN, QR code and address, a code, choices) at the right half on the colour field.
 */
class FocusSetupScreen(
    act: PageActivity, private val th: Theme, override val key: String, title: String, subtitle: String,
    private val flow: () -> SetupFlow?,
) : SubpageScreen(act) {
    override val oneShot = key.startsWith("phone:")
    override val pathTitle: String = title
    private val layer = FixedLayer(act)
    private val panel = SetupPanel(act) { act.fairy.wake() }
    private val again = FButton(act, th, t("common.again"), R.drawable.ic_refresh)

    override val root: View = PageLayout(act).apply {
        addView(layer, FrameLayout.LayoutParams(-1, -1))
        addView(panel, FrameLayout.LayoutParams(th.px(PANEL_W).toInt(), -2).apply {
            leftMargin = th.px(PANEL_X).toInt(); topMargin = th.px(170f).toInt()
        })
    }

    init {
        val m = th.margin
        layer.text(textPaint(th.px(60f), th.ink, 700), m, th.px(236f), th.px(760f), maxLines = 2, text = title)
        layer.text(textPaint(th.px(24f), th.muted, 300), m, th.px(300f), th.px(700f), maxLines = 4, text = subtitle)
        val w = again.wantedWidth(th.px(56f)) - 2 * again.pad
        layer.item(again, m, th.px(440f), w, th.px(56f))
        again.onClick = { start() }
    }

    override fun defaultFocus(): View = panel.choiceFocus() ?: again

    override fun onShow() = start()

    /** Left: the flow stops; the PIN and the share code it showed stop working (new ones when it shows again). */
    override fun onHide() {
        panel.cancel()
        WebSetup.close()
        ShareApk.close()
    }

    private fun start() {
        val f = flow() ?: return
        panel.run(f) { again.requestFocus() }
    }

    private companion object {
        const val PANEL_X = 860f
        const val PANEL_W = 1000f
    }
}

/**
 * A pairing request in Fokus (koppeln.png): a quiet dialog in the middle — the link sign, who asks, the code it shows,
 * Zulassen / Ablehnen, the hint where access is taken back. The logic is [ch.pburkhalter.navitv.ui.subpages.PairScreen]'s:
 * the token is written on a worker, Back or Ablehnen denies.
 */
class FocusPairScreen(act: PageActivity, private val th: Theme, private val id: String) : SubpageScreen(act) {
    override val key = Routes.pair(id)
    override val oneShot = true
    override val pathTitle: String get() = t("pair.title")
    private val req = Pairing.get(id)
    private val layer = FixedLayer(act)
    private val allow = FButton(act, th, t("pair.allow"))
    private val deny = FButton(act, th, t("pair.deny"))

    override val root: View = PageLayout(act).apply { addView(layer, FrameLayout.LayoutParams(-1, -1)) }

    init {
        val w = th.px(DIALOG_W)
        val h = th.px(DIALOG_H)
        val x = (th.canvasW * th.scale - w) / 2
        val y = th.px(250f)
        layer.put(Dialog(act, th), x, y, w, h)
        val ix = x + th.px(54f)
        val sign = act.getDrawable(R.drawable.ic_link)?.mutate()?.apply { setTint(th.ink) }
        layer.put(SignView(act, sign), ix, y + th.px(48f), th.px(44f), th.px(44f))
        layer.text(textPaint(th.px(40f), th.ink, 700), ix, y + th.px(150f), w - th.px(108f), text = t("pair.title"))
        layer.text(textPaint(th.px(23f), th.muted, 300), ix, y + th.px(196f), w - th.px(108f), maxLines = 2,
            text = if (req == null) t("pair.expired") else t("pair.request", req.name, req.remote))
        if (req != null) layer.text(textPaint(th.px(56f), th.ink, 700), ix, y + th.px(300f), w - th.px(108f), text = req.code)
            .apply { paint.letterSpacing = 0.18f }
        var bx = ix
        if (req != null) {
            val aw = allow.wantedWidth(th.px(56f)) - 2 * allow.pad
            layer.item(allow, bx, y + th.px(350f), aw, th.px(56f))
            bx += aw + th.px(16f)
        }
        layer.item(deny, bx, y + th.px(350f), deny.wantedWidth(th.px(56f)) - 2 * deny.pad, th.px(56f))
        layer.text(textPaint(th.px(19f), th.muted), ix, y + th.px(456f), w - th.px(108f), maxLines = 2, text = t("pair.hint"))
        allow.onClick = {
            val app = act.applicationContext
            val name = req?.name
            Bg.cpu.execute {
                val ok = Pairing.approve(app, id)
                Bg.main.post { act.say(if (ok) t("pair.done", name) else t("pair.failed"), 4) }
            }
            act.back()
        }
        deny.onClick = { Pairing.deny(id); act.back() }
    }

    override fun defaultFocus(): View = if (req == null) deny else allow

    override fun onBack(): Boolean { Pairing.deny(id); return false }

    /** The dialog's surface: a calm dark fill, rounded. */
    @SuppressLint("ViewConstructor")
    private class Dialog(ctx: Context, th: Theme) : View(ctx) {
        private val fill = fillPaint(th.sheetTop)
        private val r = th.px(18f)
        override fun onDraw(canvas: Canvas) = canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, fill)
    }

    /** The link sign. */
    @SuppressLint("ViewConstructor")
    private class SignView(ctx: Context, private val d: android.graphics.drawable.Drawable?) : View(ctx) {
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { d?.setBounds(0, 0, w, h) }
        override fun onDraw(canvas: Canvas) { d?.draw(canvas) }
    }

    private companion object {
        const val DIALOG_W = 780f
        const val DIALOG_H = 520f
    }
}
