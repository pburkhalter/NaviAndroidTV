package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.ui.focus.FocusRowKeys.Key
import ch.pburkhalter.navitv.ui.focus.FocusRowKeys.Move
import ch.pburkhalter.navitv.ui.focus.FocusRowKeys.Row
import ch.pburkhalter.navitv.ui.kit.RowMath
import org.junit.Assert.assertEquals
import org.junit.Test

/** Für dich's keys (Weiterschauen without a heading, Filme › and Serien › with one) and the nearest card. */
class FocusRowKeysTest {
    private val all = listOf(Row(true, heading = false), Row(true, heading = true), Row(true, heading = true))

    @Test fun downFromACardGoesToTheNearestCardBelowNeverTheHeading() {
        assertEquals(Move.Card(1, nearest = true), FocusRowKeys.fromCard(all, 0, 0, Key.DOWN))
        assertEquals(Move.Card(2, nearest = true), FocusRowKeys.fromCard(all, 1, 5, Key.DOWN))
        assertEquals(Move.Stay, FocusRowKeys.fromCard(all, 2, 3, Key.DOWN))
    }

    @Test fun upFromACardGoesToItsHeadingThenTheCardLeftAbove() {
        assertEquals(Move.Heading(2), FocusRowKeys.fromCard(all, 2, 4, Key.UP))
        assertEquals(Move.Card(1, nearest = false), FocusRowKeys.fromHeading(all, 2, Key.UP))
        assertEquals(Move.Heading(1), FocusRowKeys.fromCard(all, 1, 0, Key.UP))
        assertEquals(Move.Card(0, nearest = false), FocusRowKeys.fromHeading(all, 1, Key.UP))
        // The first row (no heading): the header's sections.
        assertEquals(Move.Header, FocusRowKeys.fromCard(all, 0, 2, Key.UP))
    }

    @Test fun aHeadingNeverGoesSidewaysAndDownToItsOwnRow() {
        for (row in 1..2) {
            assertEquals(Move.Stay, FocusRowKeys.fromHeading(all, row, Key.LEFT))
            assertEquals(Move.Stay, FocusRowKeys.fromHeading(all, row, Key.RIGHT))
            assertEquals(Move.Card(row, nearest = false), FocusRowKeys.fromHeading(all, row, Key.DOWN))
        }
    }

    @Test fun leftOnTheFirstCardStaysElseTheRowMovesAlong() {
        assertEquals(Move.Stay, FocusRowKeys.fromCard(all, 1, 0, Key.LEFT))
        assertEquals(Move.Along, FocusRowKeys.fromCard(all, 1, 1, Key.LEFT))
        assertEquals(Move.Along, FocusRowKeys.fromCard(all, 1, 9, Key.RIGHT))
    }

    @Test fun emptyRowsArePassedOver() {
        // No Weiterschauen: Filme is the first row, its heading goes up to the header.
        val noContinue = listOf(Row(false, heading = false), Row(true, heading = true), Row(true, heading = true))
        assertEquals(Move.Header, FocusRowKeys.fromHeading(noContinue, 1, Key.UP))
        // Filme empty: Weiterschauen's Down goes to Serien, Serien's heading Up to Weiterschauen.
        val noFilms = listOf(Row(true, heading = false), Row(false, heading = true), Row(true, heading = true))
        assertEquals(Move.Card(2, nearest = true), FocusRowKeys.fromCard(noFilms, 0, 1, Key.DOWN))
        assertEquals(Move.Card(0, nearest = false), FocusRowKeys.fromHeading(noFilms, 2, Key.UP))
    }

    @Test fun nearestCardByPlace() {
        // Für dich: wide cards 402 wide 442 apart above posters 212 wide 252 apart, 7 of 20 on screen.
        val centres = (0 until 4).map { 442f * it + 201f }
        assertEquals(listOf(0, 2, 4, 6), centres.map { RowMath.nearest(it, 0, 7, 20, 252f, 212f) })
        // The row below shorter than the place: its last card.
        assertEquals(2, RowMath.nearest(centres[3], 0, 7, 3, 252f, 212f))
        // Scrolled: the place counts from the first card on screen.
        assertEquals(10, RowMath.nearest(centres[0], 10, 7, 20, 252f, 212f))
        assertEquals(16, RowMath.nearest(1700f, 10, 7, 20, 252f, 212f))
        assertEquals(-1, RowMath.nearest(100f, 0, 7, 0, 252f, 212f))
        // Not laid out yet (one fits): its first card.
        assertEquals(0, RowMath.nearest(900f, 0, 1, 20, 252f, 212f))
    }
}
