package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.AppItem
import ch.pburkhalter.navitv.content.AppsRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.summary.AppsSummary
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.kit.AppTile
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.StageCopy
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.AppsBase
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackScreen
import ch.pburkhalter.navitv.util.TimeText

/** Fokus's Apps (owner 2026-12-04, variant B „Bühne“). */
internal fun focusApps(act: PageActivity, th: Theme): Screen = FocusAppsScreen(act, th)

internal class FocusAppsScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = Nav.APPS
    private val page = FocusAppsPage(this)

    init { begin(page) }

    override fun prepare() = page.load()
}

/**
 * Fokus's Apps page (drafts `docs/design/apps/` b1–b4, generator `docs/designs/fokus/pages_apps.py`): the focused app's
 * stage over the page — the operator's TV app with what runs on the channel watched last (b1, baked into the page's
 * background, [ThemeArt.STAGE]); any other app its banner sharp as a card at the right near its own size, over the
 * colour field of its colours (b7, owner 2026-12-04: apps bring 320–480 px banners, blown up they looked pixelated) — its
 * words and buttons, then „Deine Apps“: one row of banners 300 × 169, the focused one lifted 3.5 % with the white rim, its name
 * under it, and the keys' hint at the bottom.
 */
@SuppressLint("ViewConstructor")
internal class FocusAppsPage(host: StackHost) : AppsBase(host) {
    override var art: String? = null
        private set
    private val copy = StageCopy(context, th, StageCopy.Style(
        chip = px(52f), chipText = px(24f), chipGap = px(16f),
        kind = px(22f), kindTop = px(34f),
        title = px(84f), titleTop = px(96f), titleTopAfterKind = px(124f), titleLine = px(86f),
        meta = px(22f), metaGap = px(18f),
        barW = px(420f), barH = px(4f), barGap = px(22f),
        next = px(21f), nextGap = px(16f),
        actionsGap = px(40f),
        ink = th.ink, soft = th.ink and 0x00FFFFFF or 0xD6000000.toInt(), muted = th.muted, accent = th.on, track = th.track,
        chipFill = th.calm, arrangeTitle = px(72f), paragraph = px(26f),
    ))
    private val primary = FButton(context, th, "", R.drawable.ic_play_fill)
    private val guide = FButton(context, th, t("apps.guide"), R.drawable.ic_list)
    private val more = FRound(context, th, R.drawable.ic_more_horiz, t("apps.more"))
    private val buttons = listOf(primary, guide, more)
    override val row = makeRow(px(TILE_W), px(TILE_H), px(TILE_GAP), LIFT, px(ROOM).toInt())
    private val name = text(textPaint(px(22f), th.ink, 500), m, px(990f), px(600f))
    private val kindText = text(textPaint(px(20f), th.muted), m, px(990f), px(400f))
    private var shownPkg: String? = null
    /** b7: the app's banner, sharp, rounded, with a soft shadow (clipped by its outline: no layer, no mask). */
    private val card = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, px(CARD_RADIUS))
        }
        clipToOutline = true
        elevation = px(CARD_SHADOW)
        alpha = 0f
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var cardPkg: String? = null
    private var cardReq: Images.Request? = null

    override val crumb: String? get() = Nav.get(Nav.APPS)?.title?.invoke()

    init {
        put(copy, m, px(COPY_TOP), px(1100f), px(460f))
        // At the right content edge, its top on the chip's (b7).
        put(card, th.canvasW * th.scale - m - px(CARD_W), px(COPY_TOP), px(CARD_W), px(CARD_H))
        text(textPaint(px(22f), th.muted), m, px(762f), px(600f), text = t("apps.yours"))
        text(textPaint(px(19f), th.muted and 0x00FFFFFF or 0xA6000000.toInt()), m, px(1029f), px(1200f), text = t("apps.hint"))
        val pad = row.inset + AppTile(context, th).pad
        put(row, m - pad, px(ROW_TOP) - pad, th.canvasW * th.scale - m + pad, px(TILE_H) + 2 * pad)
        for (b in buttons) {
            item(b, m, px(COPY_TOP), px(200f), px(BUTTON_H))
            keys(b) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && toRow() }
            b.visibility = INVISIBLE
        }
        primary.onClick = { current()?.let { open(it, primary) } }
        guide.onClick = { openGuide() }
        more.onClick = { current()?.let { options(it, more) } }
    }

    override fun stageFirst(): View? = primary.takeIf { it.visibility == VISIBLE }

    override fun showStage(item: AppItem?) {
        if (item == null) {
            copy.bind(StageCopy.Model(chip = "", title = t("apps.none")))
            buttons.forEach { it.visibility = INVISIBLE }
            name.text = ""; kindText.text = ""
            bindCard(null)
            return
        }
        if (item.live) askLive(item)
        val l = live.takeIf { item.live }
        val p = l?.now
        val opened = AppsRepo.openedParts(item.pkg)
        copy.bind(if (item.live && l != null) StageCopy.Model(
            chip = item.label,
            kind = p?.let { t("apps.live_now", l.channel.name, TimeText.clock(it.start), TimeText.clock(it.end)) }
                ?: t("apps.live_on", l.channel.name),
            kindLive = true,
            title = p?.title ?: l.channel.name,
            meta = listOfNotNull(p?.subtitle?.takeIf { it.isNotBlank() }, p?.let { t("apps.live_left", ((it.end - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)) }) + opened.take(1),
            progress = p?.let { (System.currentTimeMillis() - it.start).toFloat() / (it.end - it.start) } ?: -1f,
            next = l.next?.let { t("apps.live_next", it.title, TimeText.clock(it.start)) }.orEmpty(),
        ) else StageCopy.Model(chip = AppsRepo.kind(item), title = item.label, meta = opened))
        primary.label = if (item.live && l != null) t("apps.live_resume", l.channel.name) else t("apps.open")
        primary.icon = if (item.live) R.drawable.ic_play_fill else R.drawable.ic_arrow_forward
        guide.visibility = if (item.live) VISIBLE else GONE
        layoutButtons()
        chip(item)
        caption(item)
        stageArt(item)
    }

    override fun showArrange(item: AppItem, place: Int, total: Int) {
        copy.bind(StageCopy.Model(chip = item.label, title = t("apps.arrange"), paragraph = t("apps.place", place, total),
            keys = listOf(listOf("‹", "›") to t("apps.keys.move"), listOf("OK") to t("apps.keys.drop"), listOf(t("apps.keys.back")) to t("apps.keys.cancel"))))
        buttons.forEach { it.visibility = INVISIBLE }
        name.text = ""; kindText.text = ""
        chip(item)
        stageArt(item)
    }

    /** The buttons under the words (their row moves with the words' height: b1 at 556, b2 at 461). */
    private fun layoutButtons() {
        val top = px(COPY_TOP) + copy.actionsTop
        var x = m
        for (b in buttons) {
            if (b !== primary && b.visibility == GONE) continue
            b.visibility = VISIBLE
            val w = if (b === more) px(BUTTON_H) else b.wantedWidth(px(BUTTON_H)) - 2 * b.pad
            move(b, x, top)
            resize(b, w)
            x += w + px(16f)
        }
    }

    private fun chip(item: AppItem) {
        if (shownPkg == item.pkg) return
        shownPkg = item.pkg
        copy.icon = null
        copy.glyph = context.getDrawable(if (item.live) R.drawable.ic_tv else R.drawable.ic_apps)?.mutate()
        Apps.icon(act, item.pkg, px(52f).toInt()) { b -> if (shownPkg == item.pkg && b != null) copy.icon = b }
    }

    /** The app's name and kind under its tile (b1: „Live-TV  Fernsehen“), once the row stands still. */
    private fun caption(item: AppItem) {
        name.text = item.label
        kindText.text = AppsRepo.kind(item)
        placeCaption()
        removeCallbacks(placeLater)
        postDelayed(placeLater, 220)
    }

    private val placeLater = Runnable { placeCaption() }

    private fun placeCaption() {
        val c = row.cellFor(row.focusIndex) ?: return
        val at = IntArray(2)
        val me = IntArray(2)
        Ui.layoutPos(c, at)
        Ui.layoutPos(this, me)
        val x = at[0] - me[0] + c.pad.toFloat()
        name.translationX = x - m
        kindText.translationX = x - m + name.paint.measureText(name.text) + px(10f)
    }

    /** The stage behind the page: after the focus rests ([ART_REST_MS]); the neighbours' are baked ahead. */
    private fun stageArt(item: AppItem) {
        pending = artOf(item)
        removeCallbacks(showArt)
        if (pending != art) postDelayed(showArt, if (art == null) 0L else ART_REST_MS)
    }

    private var pending: String? = null
    private val showArt = Runnable {
        val a = pending ?: return@Runnable
        if (a == art) return@Runnable
        art = a
        host.artChanged(this)
        bindCard(current())
        val i = row.focusIndex
        for (j in listOf(i + 1, i - 1)) apps.getOrNull(j)?.let { n ->
            act.warmBackground(artOf(n))
            if (!n.live) Images.load(Images.APP + n.pkg, px(CARD_W).toInt(), px(CARD_H).toInt()) {}
        }
    }

    /** The live TV app's stage picture (the broadcast's still, once known), else the app's banner as the page's colour field (soft by nature). */
    private fun artOf(item: AppItem): String =
        if (item.live) ThemeArt.STAGE + (live?.now?.image ?: AppsSummary.LIVE_PICTURE) else ThemeArt.IMG + Images.APP + item.pkg

    /** b7: [item]'s banner as the card (none for the live TV app, whose stage is its programme); fades in once decoded. */
    private fun bindCard(item: AppItem?) {
        val pkg = item?.takeIf { !it.live }?.pkg
        if (pkg == cardPkg) return
        cardPkg = pkg
        cardReq?.cancel(); cardReq = null
        card.animate().cancel()
        if (pkg == null) { card.animate().alpha(0f).setDuration(FADE_MS).start(); return }
        card.alpha = 0f
        cardReq = Images.load(Images.APP + pkg, px(CARD_W).toInt(), px(CARD_H).toInt()) { b ->
            if (cardPkg != pkg) return@load
            cardReq = null
            card.setImageBitmap(b)
            card.animate().alpha(1f).setDuration(FADE_MS).start()
        }
    }

    private companion object {
        const val COPY_TOP = 196f
        const val BUTTON_H = 60f
        const val ROW_TOP = 780f
        const val TILE_W = 300f
        const val TILE_H = 169f
        const val TILE_GAP = 30f
        /** pages_apps.py `.ban.focus`: scale(1.035). */
        const val LIFT = 1.035f
        /** Room around the row's tiles for the lift and for arranging (the tile rises 32 px). */
        const val ROOM = 44f
        const val ART_REST_MS = 250L
        /** b7: the banner card (pages_apps.py `.card-stage`: 560 × 315, radius 22) and its shadow's height. */
        const val CARD_W = 560f
        const val CARD_H = 315f
        const val CARD_RADIUS = 22f
        const val CARD_SHADOW = 24f
        const val FADE_MS = 200L
    }
}
