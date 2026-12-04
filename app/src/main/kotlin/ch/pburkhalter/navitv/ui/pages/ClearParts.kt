package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackPage

/*
 * Klar's parts of the page stack ([ch.pburkhalter.navitv.ui.stack.StackPage]): the tabs' capsule, the status and the
 * loading view, drawn in Klar's look (its pills, buttons and cards).
 */

/** A right-aligned group of tabs ([StackPage.tabGroup]): its capsule and its pills, left to right. */
class TabGroup(private val back: View, val pills: List<ChoicePill>, private val layout: () -> Unit = {}) {
    /** The capsule and its tabs. */
    val views: List<View> get() = listOf(back) + pills

    /** Renames tab [i] (Ansehen's „Studios“ / „Sender“) and lays the capsule out again. */
    fun relabel(i: Int, label: String) {
        if (pills[i].label == label) return
        pills[i].label = label
        layout()
    }

    /** Shows or hides the capsule with its tabs. */
    fun show(on: Boolean) {
        val v = if (on) View.VISIBLE else View.GONE
        back.visibility = v
        pills.forEach { it.visibility = v }
    }

    /** Takes the capsule and its tabs off [parent] (the tabs are built anew). */
    fun remove(parent: ViewGroup) {
        parent.removeView(back)
        pills.forEach { parent.removeView(it) }
    }
}

/**
 * The design's status view (19 empty list, 20 no connection): a big line, a muted line, a sentence, the primary and a
 * secondary action, and a row of plain cards to go on from. Built once per page; [bind] only changes texts.
 */
@SuppressLint("ViewConstructor")
class StatusBlock(page: StackPage, private val th: Theme) : FixedLayer(page.context) {
    private val m = th.margin
    private val hero = text(textPaint(th.title, th.ink, 700), m, th.px(372f), th.px(1400f))
    private val meta = text(textPaint(th.bodyLarge, th.muted), m, th.px(423f), th.px(1400f))
    private val description = text(textPaint(th.body, th.ink), m, th.px(470f), th.px(1400f))
    val primary = TextButton(context, th, "", primary = true)
    val secondary = TextButton(context, th, "", primary = false)
    private val row = text(textPaint(th.section, th.ink, 700), m, th.px(725f), th.px(1400f))
    val cards = List(4) { i -> item(MediaCard(context, th, MediaCard.PLAIN).apply { radius = th.statusRadius }, m + i * th.px(355f), th.px(760f), th.px(330f), th.px(120f)) }

    init {
        item(primary, m, th.px(530f), th.px(160f), th.buttonHeight)
        item(secondary, m + th.px(180f), th.px(530f), th.px(160f), th.buttonHeight)
    }

    /** Texts and actions; an empty [secondaryLabel] or card label hides that element. */
    fun bind(hero: String, meta: String, description: String, primaryLabel: String, onPrimary: () -> Unit,
             secondaryLabel: String = "", onSecondary: () -> Unit = {}, row: String = "", cards: List<Pair<String, () -> Unit>> = emptyList()) {
        this.hero.text = hero
        this.meta.text = meta
        this.description.text = description
        primary.label = primaryLabel
        primary.onClick = onPrimary
        val w = primary.widthFor()
        resize(primary, w)
        secondary.visibility = if (secondaryLabel.isEmpty()) View.INVISIBLE else View.VISIBLE
        secondary.label = secondaryLabel
        secondary.onClick = onSecondary
        resize(secondary, secondary.widthFor())
        move(secondary, m + w + th.px(20f), th.px(530f))
        this.row.text = row
        this.cards.forEachIndexed { i, c ->
            val e = cards.getOrNull(i)
            c.visibility = if (e == null) View.GONE else View.VISIBLE
            c.title = e?.first.orEmpty()
            c.onClick = e?.second
        }
    }

    /**
     * No connection (20): the service [name] is not reachable, [reason] why (the repository's last error, in the UI
     * language), „Erneut versuchen“ runs [retry].
     */
    fun bindUnreachable(name: String, reason: String?, retry: () -> Unit) =
        bind(t("error.hero"), t("status.unreachable", name), reason ?: t("status.unreachable_text"), t("action.retry"), retry)
}

/** The design's loading view (43): what is being loaded, "Einen Moment bitte." and five calm placeholder cards. */
@SuppressLint("ViewConstructor")
class LoadingBlock(page: StackPage, th: Theme) : FixedLayer(page.context) {
    private val hero = text(textPaint(th.symbol, th.ink, 600), th.margin, th.px(360f), th.px(1400f))

    init {
        text(textPaint(th.body, th.muted), th.margin, th.px(407f), th.px(1400f), text = t("loading.wait"))
        // One view for the five placeholders (render.py: y 520, 200 high, the five card columns).
        val w = (th.canvasW * th.scale - 2 * th.margin - 4 * th.cardGap) / 5
        put(object : View(context) {
            private val p = fillPaint(th.calm)
            private val r = RectF()
            override fun onDraw(canvas: Canvas) {
                for (i in 0 until 5) {
                    r.set(i * (w + th.cardGap), 0f, i * (w + th.cardGap) + w, height.toFloat())
                    canvas.drawRoundRect(r, th.cardRadius, th.cardRadius, p)
                }
            }
        }, th.margin, th.px(520f), th.canvasW * th.scale - 2 * th.margin, th.px(200f))
    }

    fun bind(hero: String) { this.hero.text = hero }
}
