package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.RequestsRepo
import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.RequestDetails
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.MetaPart
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.metaLine
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.RequestSheet
import ch.pburkhalter.navitv.ui.pages.RequestText
import ch.pburkhalter.navitv.ui.pages.openMine
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/** A title only the request service knows, in Fokus ([ch.pburkhalter.navitv.theme.DesignKit.openRequestTitle]). */
internal fun focusOpenRequestTitle(host: StackHost, r: RequestTitle): Boolean {
    host.push(host.page(FocusRequestTitlePage::class.java) { FocusRequestTitlePage(host) }.also { it.bind(r) })
    return true
}

/**
 * A title at the request service in Fokus (mockup `anfragen_titel.png`), the details' layout: the poster at the left
 * with the one action under it, as wide as the poster („+ Anfragen“, a series with seasons missing „Fehlende Staffeln
 * anfragen“, else „Meine Anfragen ›“); at the right the title, „Serie · 2023“ with its state's chip, „Noch nicht in der
 * Bibliothek.“ and the overview; „▶ Trailer“ under the action when the service knows one (owner 2026-12-05: the
 * display language's, else the original's or English; YouTube's app). Klar's logic ([ch.pburkhalter.navitv.ui.pages.RequestTitlePage]): the service's
 * details, the request sheet; asked anew when a request changed meanwhile.
 */
@SuppressLint("ViewConstructor")
internal class FocusRequestTitlePage(host: StackHost) : StackPage(host) {
    private val poster = item(MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(10f) },
        px(176f), px(170f), px(POSTER_W), px(630f))
    private val action = item(FButton(context, th, "", R.drawable.ic_add, centred = true), px(176f), px(840f), px(POSTER_W), px(60f))
    private val trailerButton = item(FButton(context, th, t("action.trailer"), R.drawable.ic_play_arrow, centred = true),
        px(176f), px(916f), px(POSTER_W), px(60f))
    private var trailer: String? = null
    private val title = text(textPaint(px(76f), th.ink, 700), px(COL), px(228f), right - px(COL))
    private val meta = metaLine(th, px(COL), px(285f), right - px(COL), px(22f), th.muted)
    private val note = text(textPaint(px(24f), th.ink, 500), px(COL), px(372f), right - px(COL))
    private val overview = text(textPaint(px(23f), th.ink, 300), px(COL), px(424f), px(1000f), maxLines = 5)
    private var r: RequestTitle? = null
    private var details: RequestDetails? = null
    private var req = 0
    private var askedChanges = -1

    override val crumb: String? get() = r?.title
    override val art: String? get() = r?.let { ThemeArt.artOf(th, it.backdrop ?: it.poster) }

    init {
        keys(action) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (trailerButton.visibility == VISIBLE) trailerButton.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        }
        keys(trailerButton) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> action.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        }
        trailerButton.onClick = { trailer?.let { url ->
            act.startIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK), trailerButton)
        } }
        trailerButton.visibility = GONE
    }

    override fun defaultFocus(): View = action

    override fun onShown() { if (askedChanges != RequestsRepo.changes) r?.let { load(it) } }

    fun bind(t0: RequestTitle) {
        r = t0
        details = null
        trailer = null
        if (trailerButton.isFocused) action.requestFocus()
        trailerButton.visibility = GONE
        title.text = t0.title
        overview.text = t0.overview.orEmpty()
        facts(t0)
        actions()
        poster.loadPicture(t0.poster, px(POSTER_W).toInt(), px(630f).toInt()) { poster.image = it }
        host.artChanged(this)
        load(t0)
        RequestsRepo.trailer(act, t0.kind, t0.tmdbId) { url ->
            if (r?.key != t0.key || url == null) return@trailer
            trailer = url
            trailerButton.visibility = VISIBLE
        }
    }

    private fun load(t0: RequestTitle) {
        val k = ++req
        askedChanges = RequestsRepo.changes
        RequestsRepo.details(act, t0.kind, t0.tmdbId) { d ->
            if (k != req || d == null) return@details
            details = d
            r = d.title
            title.text = d.title.title
            d.title.overview?.let { overview.text = it }
            facts(d.title)
            actions()
        }
    }

    private fun facts(x: RequestTitle) {
        val chip = RequestText.chip(x)
        meta.set(listOfNotNull(MetaPart.Text(RequestText.kindYear(x)), if (chip.action) null else MetaPart.Chip(chip.label, chip.icon)))
        note.text = if (x.status == Availability.AVAILABLE) "" else t("focus.requests.not_in_library")
    }

    private fun actions() {
        val x = r ?: return
        val missing = details?.seasons?.any { it.status == Availability.UNKNOWN } == true
        when {
            x.kind == MediaKind.SERIES && missing && x.status != Availability.UNKNOWN -> set(t("requests.action.ask_missing"), R.drawable.ic_add) { ask() }
            x.status == Availability.UNKNOWN -> set(t("requests.action.request"), R.drawable.ic_add) { ask() }
            else -> set(t("requests.action.mine") + "  ›", 0) { openMine(act) }
        }
    }

    private fun set(label: String, icon: Int, run: () -> Unit) {
        action.label = label
        action.icon = icon
        action.onClick = run
    }

    private fun ask() {
        val d = details ?: return act.say(t("requests.loading"), 3)
        openSheet(RequestSheet(this, action, d) { r?.let { load(it) } })
    }

    private companion object {
        const val POSTER_W = 420f
        const val COL = 720f
    }
}
