package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * A row of media cards on [page] (render.py library: five 16:10 cards from y 735, more scroll sideways): a
 * [RecyclingRow] over [items], each card with its title, [line] under it, the progress of a started title, the ✓ of a
 * watched one and its picture. [barRoom]: the row's texts stay clear of the bars (a1/a2); [setup] a new card (its long OK,
 * explicit paths).
 */
internal fun mediaRow(
    page: StackPage, layer: FixedLayer, items: () -> List<MediaItem>, y: Float = 735f, barRoom: Boolean = false,
    line: (MediaItem) -> String = { "" }, name: ((MediaItem) -> String)? = null, setup: (MediaCard) -> Unit = {},
    click: (MediaCard) -> Unit,
): RecyclingRow<MediaCard> {
    val th = page.host.th
    val m = th.margin
    val contentW = th.canvasW * th.scale - 2 * m
    val w = (contentW - 4 * th.cardGap) / 5
    val h = th.px(200f)
    val pad = rimPad(th)
    val row = RecyclingRow(page.context, w, h, th.cardGap, {
        MediaCard(page.context, th, row = true).also { c -> c.barRoom = barRoom; c.onClick = { click(c) }; setup(c) }
    }) { c, i ->
        val item = items().getOrNull(i)
        c.payload = item
        item ?: return@RecyclingRow
        c.title = name?.invoke(item) ?: item.seriesName ?: item.title
        c.subtitle = line(item)
        c.progress = if (item.progress in 0.01f..0.95f && !item.played && item.kind != MediaKind.SERIES) item.progress else -1f
        c.watched = item.played
        c.loadPicture(item.image(ImageKind.CARD, w.toInt()), w.toInt(), h.toInt()) { c.image = it }
    }
    layer.put(row, m - pad, th.px(y) - pad, contentW + 2 * pad, h + 2 * pad)
    return row
}
