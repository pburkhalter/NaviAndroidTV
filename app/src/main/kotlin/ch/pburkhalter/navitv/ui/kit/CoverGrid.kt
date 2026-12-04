package ch.pburkhalter.navitv.ui.kit

import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import ch.pburkhalter.navitv.theme.Theme

/**
 * The arithmetic of cover grids that share the content width (JVM-tested): the overview grids in their sizes
 * ([ch.pburkhalter.navitv.ui.pages.LibraryView.shape]) and the fixed grids of five ([CoverGrid]).
 */
object CoverSize {
    /** A cell's width when [columns] cells share [width], [gap] apart. */
    fun cellWidth(width: Float, gap: Float, columns: Int): Float = (width - (columns - 1) * gap) / columns

    /**
     * A cell's height at [columns] a row: the aspect the design's cell has at five ([heightAtFive] high), so five a row
     * is exactly the design's.
     */
    fun cellHeight(width: Float, gap: Float, columns: Int, heightAtFive: Float): Float =
        if (columns == 5) heightAtFive else cellWidth(width, gap, columns) * heightAtFive / cellWidth(width, gap, 5)
}

/**
 * A grid of covers across [layer]'s content width like the design's (five a row, [Theme.cardGap] apart, [heightAtFive]
 * high): the music grids, the search hits, the scenes, the apps. Rows [rowGap] apart under each other from [top] (the
 * first row's shapes), only whole rows above [CONTENT_BOTTOM] (the rest scrolls in). Ansehen's overview grids have
 * views and sizes of their own (`OverviewPage`).
 */
internal class CoverGrid<C : FocusItem>(
    layer: FixedLayer, th: Theme, top: Float, heightAtFive: Float, rowGap: Float,
    make: () -> C, fitViewport: Boolean = false, bind: (C, Int) -> Unit,
) {
    val grid: RecyclingGrid<C>
    /** A cell's shape (a picture is decoded at this size). */
    val cellW: Float get() = grid.cellW
    val cellH: Float get() = grid.cellH

    init {
        val contentW = th.canvasW * th.scale - 2 * th.margin
        grid = RecyclingGrid(layer.context, COLUMNS, CoverSize.cellWidth(contentW, th.cardGap, COLUMNS), heightAtFive, th.cardGap,
            heightAtFive + rowGap, make, bind)
        val pad = rimPad(th)
        val width = contentW + 2 * pad
        if (fitViewport) {
            layer.putTvContent(grid, top - pad, th.margin - pad, width.toInt(), WRAP_CONTENT)
        } else {
            layer.put(grid, th.margin - pad, top - pad, width, rowsHeight(th, top, heightAtFive, heightAtFive + rowGap))
        }
    }

    companion object {
        /** The design's five a row. */
        const val COLUMNS = 5
    }
}
