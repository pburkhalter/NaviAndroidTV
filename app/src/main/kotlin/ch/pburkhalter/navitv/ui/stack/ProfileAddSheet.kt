package ch.pburkhalter.navitv.ui.stack

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.ProfileAdd
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.QrCode
import ch.pburkhalter.navitv.ui.QrView
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * „Profil hinzufügen“ (owner 2026-12-05; docs/design.md → Profile): a centred sheet over the dimmed picker with the two
 * ways side by side — left „Hier am Fernseher“: the library's code, large, and where to approve it ([ProfileAdd]:
 * Jellyfin's Quick Connect, approved with the account that is to come); right „Am Handy“: the QR code to the phone
 * page's Profile section (account and password). The first account added closes it and [onAdded] gets its id (the picker
 * focuses it); Back closes it, ends the flow and puts the focus back on [from] (the tile). Built ahead by the picker and kept: [start] only binds and starts the
 * flow thread; the QR code is made on a worker. A design gives its type and buttons ([Look]).
 */
@SuppressLint("ViewConstructor")
open class ProfileAddSheet(page: StackPage, from: View?, look: Look, private val onAdded: (String) -> Unit) : Sheet(page, from) {
    /**
     * A design's sizes (page px) and its buttons: [button] makes one for a label ([primary]: the one that acts) and
     * answers it with its shape's width at [buttonH].
     */
    class Look(
        val title: Float, val head: Float, val body: Float, val caption: Float, val code: Float, val titleY: Float,
        val buttonH: Float, val button: (label: String, primary: Boolean) -> Pair<FocusItem, Float>,
    )

    override val centred: Boolean get() = true
    override val lit: Boolean get() = false

    private val act = page.host.main
    private val codeText: BaselineText
    private val hint: BaselineText
    private val waiting: BaselineText
    private val qr = QrView(context)
    private val renew: FocusItem
    private val close: FocusItem
    private val divider = RectF()
    private val line = fillPaint(th.divider)
    private val codeBase: Float
    private val hintBase: Float
    private val hintHigh: Float
    private var flow: ProfileAdd? = null

    init {
        val colGap = px(80f)
        val inner = px(W - 2 * PAD)
        val colW = (inner - colGap) / 2
        val qrSize = px(QR)
        place(px(W), px(look.titleY + 160f + QR + 40f + PAD) + look.buttonH)
        val x0 = box.left + px(PAD)
        val x1 = x0 + colW + colGap
        val top = box.top
        text(textPaint(look.title, th.ink, 700), x0, top + px(look.titleY), inner, text = t("profiles.add.title"))
        text(textPaint(look.body, th.mutedSurface), x0, top + px(look.titleY + 48f), inner, text = t("profiles.add.text"))
        val colTop = top + px(look.titleY + 120f)
        divider.set(x0 + colW + colGap / 2, colTop - px(30f), x0 + colW + colGap / 2 + px(1f), colTop + px(40f) + qrSize)

        text(textPaint(look.head, th.ink, 700), x0, colTop, colW, text = t("profiles.add.tv"))
        codeBase = colTop + px(40f) + look.code
        codeText = text(textPaint(look.code, th.ink, 700).apply { letterSpacing = 0.12f }, x0, codeBase, colW)
        hintBase = codeBase + px(56f)
        hintHigh = colTop + px(40f) + look.body
        hint = text(textPaint(look.body, th.mutedSurface), x0, hintBase, colW, maxLines = 4)

        text(textPaint(look.head, th.ink, 700), x1, colTop, colW, text = t("profiles.add.phone"))
        put(qr, x1, colTop + px(40f), qrSize, qrSize)
        val sx = x1 + qrSize + px(32f)
        text(textPaint(look.body, th.mutedSurface), sx, colTop + px(40f) + look.body, x1 + colW - sx, maxLines = 6,
            text = t("profiles.add.phone_hint"))

        val by = box.bottom - px(PAD) - look.buttonH
        // „Warte auf die Bestätigung …“ on the buttons' line, at the left.
        waiting = text(textPaint(look.caption, th.mutedSurface), x0, by + look.buttonH / 2 + look.caption * .36f, colW)
        val (c, cw) = look.button(t("action.close"), false)
        close = item(c, box.right - px(PAD) - cw, by, cw, look.buttonH)
        val (r, rw) = look.button(t("profiles.add.renew"), true)
        renew = item(r, box.right - px(PAD) - cw - px(20f) - rw, by, rw, look.buttonH)
        close.onClick = { page.closeSheet() }
        renew.onClick = { flow?.renew() }
        show(renew, false)
    }

    /** Binds the sheet afresh and starts the flow (the picker opens it right after). */
    fun start() {
        flow?.cancel()
        bind(ProfileAdd.State.REQUESTING, null, t("profiles.add.requesting"))
        qr.code = null
        val lib = MediaRepo.library(act) ?: return
        val app = act.applicationContext
        val f = ProfileAdd(lib, object : ProfileAdd.Listener {
            override fun state(state: ProfileAdd.State, code: String?, text: String) { if (flow != null) bind(state, code, text) }
            override fun added(accountId: String) {
                if (flow == null) return
                page.closeSheet(focusBack = false)
                onAdded(accountId)
            }
        }, { r -> Bg.main.post(r) }, { WebSetup.saves })
        flow = f
        Bg.flows.execute { f.run() }
        Bg.cpu.execute {
            val code = try { QrCode.encode(WebSetup.urlFor(app, WebSetup.ANCHOR_PROFILES)) } catch (e: Exception) { null }
            Bg.main.post { if (flow === f) qr.code = code }
        }
    }

    private fun bind(s: ProfileAdd.State, code: String?, text: String) {
        codeText.text = code.orEmpty()
        hint.text = text
        moveY(hint, (if (code != null) hintBase else hintHigh) - hint.ascent)
        waiting.text = if (s == ProfileAdd.State.WAITING) t("profiles.add.waiting") else ""
        val again = s == ProfileAdd.State.EXPIRED || s == ProfileAdd.State.FAILED
        val had = renew.isFocused
        show(renew, again)
        if (had && !again) close.requestFocus()
        if (again && close.isFocused) renew.requestFocus()
    }

    private fun show(v: FocusItem, on: Boolean) {
        v.visibility = if (on) VISIBLE else GONE
        v.isFocusable = on
    }

    override fun first(): View = if (renew.visibility == VISIBLE) renew else close

    override fun onClosed() {
        flow?.cancel()
        flow = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(divider, line)
    }

    private companion object {
        const val W = 1240f
        const val PAD = 56f
        const val QR = 240f
    }
}
