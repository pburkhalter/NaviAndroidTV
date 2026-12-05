package ch.pburkhalter.navitv.ui.kit

import ch.pburkhalter.navitv.theme.Theme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The arithmetic of cover grids (docs/design.md → Overview views): cell shapes, whole rows above the content's bottom. */
class CoverSizeTest {
    private val th = Theme(JSONObject("""{ "tokens": { "margin": 112, "card_gap": 24, "canvas_width": 1920 } }"""), 1920)
    private val contentW = 1920f - 2 * 112f

    @Test fun fiveIsTheDesignsGrid() {
        // render.py "grid": five 320 × 200 cards, 24 px apart, across the 1696 px content.
        assertEquals(320f, CoverSize.cellWidth(contentW, th.cardGap, 5), 0f)
        assertEquals(200f, CoverSize.cellHeight(contentW, th.cardGap, 5, 200f), 0f)
    }

    @Test fun otherColumnsKeepTheAspectAndTheContentWidth() {
        for (cols in listOf(4, 6)) {
            val w = CoverSize.cellWidth(contentW, th.cardGap, cols)
            val h = CoverSize.cellHeight(contentW, th.cardGap, cols, 200f)
            assertEquals(contentW, cols * w + (cols - 1) * th.cardGap, 0.01f)
            assertEquals(1.6f, w / h, 0.0001f)
        }
        assertEquals(406f, CoverSize.cellWidth(contentW, th.cardGap, 4), 0f)
    }

    @Test fun gridsReachTheContentBottomWhereTheNextRowFades() {
        // The view starts a rim above the first row and ends on the line, whatever its rows (a row cut there fades).
        assertEquals(CONTENT_BOTTOM - 350f + rimPad(th), rowsHeight(th, 350f), 0.001f)
    }
}
