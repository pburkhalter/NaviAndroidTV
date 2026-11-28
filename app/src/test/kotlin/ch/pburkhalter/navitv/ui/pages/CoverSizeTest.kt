package ch.pburkhalter.navitv.ui.pages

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

    @Test fun rowsEndWithWholeRowsAboveTheContentBottom() {
        val pad = rimPad(th)
        for ((cols, rows) in listOf(4 to 2, 5 to 2, 6 to 3)) {
            val h = CoverSize.cellHeight(contentW, th.cardGap, cols, 200f)
            val pitch = h + 70f
            val view = rowsHeight(th, 350f, h, pitch)
            assertEquals("rows at $cols a row", (rows - 1) * pitch + h + 2 * pad, view, 0.001f)
            // The last whole row ends above the line, the next one would not.
            assertEquals(true, 350f + (rows - 1) * pitch + h <= CONTENT_BOTTOM)
            assertEquals(true, 350f + rows * pitch + h > CONTENT_BOTTOM)
        }
    }
}
