package ch.pburkhalter.navitv.ui.focus

import android.view.KeyEvent

/**
 * The keys of a page of rows whose headings are links („Filme ›“; Ansehen's Für dich, [FocusAnsehenPage], and Musik's
 * Für dich, [FocusMusicHomePage]): explicit rules, never the geometric search — a heading lies between two rows, so the
 * search took it from a row's first card on Down and went back up to the row above from it on Right (2026-12-06).
 * Tizen's FocusAnsehenPage keeps the same order.
 *
 * - A card: Down → the next row's card nearest under it (a shorter row: its last card); Up → its row's heading, a row
 *   without one (Weiterschauen) the previous row's nearest card, the first row the header's sections; Left on the first
 *   card stays, Left/Right otherwise along the row (which stays on its last card itself).
 * - A heading: Down → its row's current card; Up → the previous row's current card (the one the person left there), the
 *   first row the header's sections; Left/Right stay.
 *
 * Rows without cards (empty, hidden) are passed over. Pure, so the JVM tests it.
 */
internal object FocusRowKeys {
    enum class Key { UP, DOWN, LEFT, RIGHT }

    /** The D-pad key of [code], null for any other key. */
    fun key(code: Int): Key? = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> Key.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> Key.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> Key.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> Key.RIGHT
        else -> null
    }

    /** One row: whether it shows (has cards) and whether its heading is a link that takes the focus. */
    data class Row(val shown: Boolean, val heading: Boolean)

    sealed interface Move {
        /** Taken, the focus stays. */
        data object Stay : Move
        /** Not taken here: the row moves along itself. */
        data object Along : Move
        /** The header's sections (the page's switch). */
        data object Header : Move
        data class Heading(val row: Int) : Move
        /** A card of [row]: [nearest] the one nearest the card left, else the row's current one. */
        data class Card(val row: Int, val nearest: Boolean) : Move
    }

    fun fromCard(rows: List<Row>, row: Int, index: Int, key: Key): Move = when (key) {
        Key.DOWN -> below(rows, row)?.let { Move.Card(it, nearest = true) } ?: Move.Stay
        Key.UP -> when {
            rows[row].heading -> Move.Heading(row)
            else -> above(rows, row)?.let { Move.Card(it, nearest = true) } ?: Move.Header
        }
        Key.LEFT -> if (index <= 0) Move.Stay else Move.Along
        Key.RIGHT -> Move.Along
    }

    fun fromHeading(rows: List<Row>, row: Int, key: Key): Move = when (key) {
        Key.DOWN -> (if (rows[row].shown) row else below(rows, row))?.let { Move.Card(it, nearest = false) } ?: Move.Stay
        Key.UP -> above(rows, row)?.let { Move.Card(it, nearest = false) } ?: Move.Header
        Key.LEFT, Key.RIGHT -> Move.Stay
    }

    private fun below(rows: List<Row>, row: Int) = (row + 1 until rows.size).firstOrNull { rows[it].shown }
    private fun above(rows: List<Row>, row: Int) = (row - 1 downTo 0).firstOrNull { rows[it].shown }
}
