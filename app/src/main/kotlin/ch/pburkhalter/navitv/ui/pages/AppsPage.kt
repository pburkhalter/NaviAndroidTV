package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.AppItem
import ch.pburkhalter.navitv.content.AppsRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.summary.AppsSummary
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.kit.AppTile
import ch.pburkhalter.navitv.ui.kit.HoldsPictures
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.StageCopy
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackScreen
import ch.pburkhalter.navitv.util.TimeText

/** Klar's Apps (owner 2026-12-04, draft b6): one view, [AppsPage]. */
class AppsScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = Nav.APPS
    private val page = AppsPage(this)

    init { begin(page) }

    override fun prepare() = page.load()
}

/**
 * Klar's Apps page (draft `docs/design/apps/b6-klar.jpg`): „‹ Zurück“, „Apps · Wähle eine App.“, the stage as a rounded
 * picture card (the live TV app: the page art with what runs; any other app: its banner, softened, as the card's
 * picture), its words and buttons on the card, then „Deine Apps“ in Klar's rim, the focused app's name under it.
 */
@SuppressLint("ViewConstructor")
class AppsPage(host: StackHost) : AppsBase(host) {
    private val backItem = back()
    private val head = heading(t("nav.apps"), t("apps.subtitle"))
    private val card = StageCard(context, th)
    private val copy = StageCopy(context, th, StageCopy.Style(
        chip = px(44f), chipText = px(22f), chipGap = px(14f),
        kind = px(22f), kindTop = px(24f),
        title = px(62f), titleTop = px(60f), titleTopAfterKind = px(96f), titleLine = px(74f),
        meta = px(23f), metaGap = px(8f),
        barW = px(380f), barH = px(5f), barGap = px(18f),
        next = px(21f), nextGap = px(12f),
        actionsGap = px(30f),
        ink = th.light, soft = 0xE6FFFFFF.toInt(), muted = 0xB3FFFFFF.toInt(), accent = th.on, track = 0x59FFFFFF,
        chipFill = 0x33FFFFFF, arrangeTitle = px(58f), paragraph = px(24f),
    ))
    private val primary = TextButton(context, th, "", primary = false, play = true, inverse = true)
    private val guide = TextButton(context, th, t("apps.guide"), primary = false, inverse = true)
    override val row = makeRow(px(TILE_W), px(TILE_H), px(TILE_GAP), 1f, px(ROOM).toInt())
    private val name = text(textPaint(px(22f), th.ink, 700), m, px(973f), px(600f))
    private var shownPkg: String? = null

    override val crumb: String? get() = Nav.get(Nav.APPS)?.title?.invoke()

    init {
        put(card, m, px(CARD_TOP), contentW, px(CARD_H))
        put(copy, m + px(56f), px(CARD_TOP + 46f), contentW - px(112f), px(330f))
        text(textPaint(px(24f), th.ink, 700), m, px(750f), px(600f), text = t("apps.yours"))
        val pad = row.inset + AppTile(context, th).pad
        put(row, m - pad, px(ROW_TOP) - pad, th.canvasW * th.scale - m + pad, px(TILE_H) + 2 * pad)
        for (b in listOf(primary, guide)) {
            item(b, m, px(CARD_TOP), px(200f), th.buttonHeight)
            keys(b) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && toRow() }
            b.visibility = INVISIBLE
        }
        primary.onClick = { current()?.let { open(it, primary) } }
        guide.onClick = { openGuide() }
    }

    override fun defaultFocus(): View? = super.defaultFocus() ?: backItem

    override fun stageFirst(): View? = primary.takeIf { it.visibility == VISIBLE }

    override fun showStage(item: AppItem?) {
        if (item == null) {
            copy.bind(StageCopy.Model(chip = "", title = t("apps.none")))
            primary.visibility = INVISIBLE; guide.visibility = INVISIBLE
            name.text = ""
            return
        }
        if (item.live) askLive(item)
        val l = live.takeIf { item.live }
        val p = l?.now
        copy.bind(if (l != null) StageCopy.Model(
            chip = t("apps.live_chip", item.label, l.channel.name), chipLive = true,
            title = p?.title ?: l.channel.name,
            meta = listOf(listOfNotNull(p?.subtitle?.takeIf { it.isNotBlank() },
                p?.let { "${TimeText.clock(it.start)} – ${TimeText.clock(it.end)}" },
                p?.let { t("apps.live_left", ((it.end - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)) }).joinToString(" · ")),
            progress = p?.let { (System.currentTimeMillis() - it.start).toFloat() / (it.end - it.start) } ?: -1f,
        ) else StageCopy.Model(chip = AppsRepo.kind(item), title = item.label, meta = listOf(AppsRepo.openedParts(item.pkg).joinToString(" · "))))
        primary.label = if (l != null) t("apps.live_resume", l.channel.name) else t("apps.open")
        guide.visibility = if (item.live) VISIBLE else GONE
        val top = px(CARD_TOP + 46f) + copy.actionsTop
        primary.visibility = VISIBLE
        move(primary, m + px(56f), top)
        resize(primary, primary.widthFor())
        move(guide, m + px(56f) + primary.widthFor() + px(16f), top)
        resize(guide, guide.widthFor())
        card.show(item, p?.image)
        chip(item)
        name.text = item.label
        placeName()
        removeCallbacks(placeLater)
        postDelayed(placeLater, 220)
    }

    override fun showArrange(item: AppItem, place: Int, total: Int) {
        copy.bind(StageCopy.Model(chip = item.label, title = t("apps.arrange"), paragraph = t("apps.place", place, total),
            keys = listOf(listOf("‹", "›") to t("apps.keys.move"), listOf("OK") to t("apps.keys.drop"), listOf(t("apps.keys.back")) to t("apps.keys.cancel"))))
        primary.visibility = INVISIBLE
        guide.visibility = INVISIBLE
        name.text = ""
        chip(item)
        card.show(item, live.takeIf { item.live }?.now?.image)
    }

    private fun chip(item: AppItem) {
        if (shownPkg == item.pkg) return
        shownPkg = item.pkg
        copy.icon = null
        copy.glyph = context.getDrawable(if (item.live) R.drawable.ic_tv else R.drawable.ic_apps)?.mutate()
        Apps.icon(act, item.pkg, px(44f).toInt()) { b -> if (shownPkg == item.pkg && b != null) copy.icon = b }
    }

    private val placeLater = Runnable { placeName() }

    /** The focused app's name under its tile (b6: „Live-TV“). */
    private fun placeName() {
        val c = row.cellFor(row.focusIndex) ?: return
        val at = IntArray(2)
        val me = IntArray(2)
        Ui.layoutPos(c, at)
        Ui.layoutPos(this, me)
        name.translationX = at[0] - me[0] + c.pad - m
    }

    /**
     * The stage card (b6: radius 30): its picture covering it — the live TV app's landscape, any other app's banner
     * blurred with the banner itself at the right — under a shade from the left, so the light words stay readable.
     */
    @SuppressLint("ViewConstructor")
    private class StageCard(ctx: Context, private val th: Theme) : View(ctx), HoldsPictures {
        private val round = RoundImage()
        private val markRound = RoundImage()
        private val placeholder = fillPaint(th.placeholderBottom)
        private val shade = Paint()
        private val box = RectF()
        private val markBox = RectF()
        private var field: Bitmap? = null
        private var mark: Bitmap? = null
        private var url: String? = null
        /** [url] is an app's banner (softened, its mark over it), not a picture of its own. */
        private var app = false
        private var requests = ArrayList<Images.Request>(2)
        private val radius = th.px(30f)

        init { isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            box.set(0f, 0f, w.toFloat(), h.toFloat())
            shade.shader = LinearGradient(0f, 0f, w * .62f, 0f, 0xD91B1446.toInt(), 0x001B1446, Shader.TileMode.CLAMP)
            val mh = h * .56f
            markBox.set(w * .58f, (h - mh) / 2, w * .58f + mh * 16 / 9, (h + mh) / 2)
            url?.let { u -> url = null; load(u, app) }
        }

        /** [item]'s picture: the live TV app's [still] of what runs (else the landscape), any other app's banner. */
        fun show(item: AppItem, still: String?) {
            val u = if (item.live) still ?: AppsSummary.LIVE_PICTURE else Images.APP + item.pkg
            if (u == url) return
            load(u, !item.live)
        }

        private fun load(u: String, app: Boolean) {
            url = u
            this.app = app
            requests.forEach { it.cancel() }
            requests.clear()
            if (width == 0) return
            Images.load(u, width / 2, height / 2, blur = app) { b -> if (url == u) { field = b; invalidate() } }?.let { requests += it }
            mark = null
            if (app) Images.load(u, markBox.width().toInt(), markBox.height().toInt(), fit = true) { b -> if (url == u) { mark = b; invalidate() } }?.let { requests += it }
        }

        /** Its pictures go (the page left the screen for long); [show] loads them again. */
        override fun dropPicture() { requests.forEach { it.cancel() }; requests.clear(); field = null; mark = null; url = null }

        override fun onDraw(canvas: Canvas) {
            round.drawOr(canvas, field, box, radius, placeholder)
            mark?.let { markRound.draw(canvas, it, markBox, th.px(18f), 150) }
            canvas.drawRoundRect(box, radius, radius, shade)
        }

        override fun hasOverlappingRendering() = false
    }

    private companion object {
        /** pages_apps.py klar(): the stage 400 tall from 262, the row 290 × 163 from 772, 26 apart. */
        const val CARD_TOP = 262f
        const val CARD_H = 400f
        const val ROW_TOP = 772f
        const val TILE_W = 290f
        const val TILE_H = 163f
        const val TILE_GAP = 26f
        const val ROOM = 40f
    }
}
