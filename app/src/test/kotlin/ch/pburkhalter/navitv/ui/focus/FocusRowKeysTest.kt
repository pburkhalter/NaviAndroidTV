package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.ui.focus.FocusRowKeys.Key
import ch.pburkhalter.navitv.ui.focus.FocusRowKeys.Move
import ch.pburkhalter.navitv.ui.focus.FocusRowKeys.Row
import ch.pburkhalter.navitv.ui.kit.RowMath
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Für dich's keys (Weiterschauen without a heading, Filme › and Serien › with one), Musik's Für dich (every row with its
 * heading, covers above round artists) and the nearest card.
 */
class FocusRowKeysTest {
    private val all = listOf(Row(true, heading = false), Row(true, heading = true), Row(true, heading = true))

    @Test fun musikEveryRowWithItsHeading() {
        // Zuletzt gehört, Deine Top-Künstler, Deine Playlists: each heading a link.
        val musik = listOf(Row(true, heading = true), Row(true, heading = true), Row(true, heading = true))
        assertEquals(Move.Heading(0), FocusRowKeys.fromCard(musik, 0, 3, Key.UP))
        // Above the first heading: the page's Header move (Musik: the playback controls, else the header's sections).
        assertEquals(Move.Header, FocusRowKeys.fromHeading(musik, 0, Key.UP))
        assertEquals(Move.Card(1, nearest = true), FocusRowKeys.fromCard(musik, 0, 0, Key.DOWN))
        assertEquals(Move.Card(0, nearest = false), FocusRowKeys.fromHeading(musik, 1, Key.UP))
        assertEquals(Move.Stay, FocusRowKeys.fromHeading(musik, 1, Key.RIGHT))
        assertEquals(Move.Stay, FocusRowKeys.fromCard(musik, 1, 0, Key.LEFT))
        // No artists: the covers' Down goes on to the playlists.
        val noArtists = listOf(Row(true, heading = true), Row(false, heading = false), Row(true, heading = true))
        assertEquals(Move.Card(2, nearest = true), FocusRowKeys.fromCard(noArtists, 0, 2, Key.DOWN))
    }

    @Test fun nearestBetweenCoversAndRoundArtists() {
        // Musik: 7 covers 224.57 wide above 8 artists 193.25 wide, 26 apart (1728 px of content).
        val cover = 224.57f
        val artist = 193.25f
        val covers = (0 until 7).map { (cover + 26f) * it + cover / 2 }
        assertEquals(listOf(0, 1, 2, 3, 5, 6, 7), covers.map { RowMath.nearest(it, 0, 8, 20, artist + 26f, artist) })
        val artists = (0 until 8).map { (artist + 26f) * it + artist / 2 }
        assertEquals(listOf(0, 1, 2, 3, 3, 4, 5, 6), artists.map { RowMath.nearest(it, 0, 7, 20, cover + 26f, cover) })
    }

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
