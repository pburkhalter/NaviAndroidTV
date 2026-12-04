package ch.pburkhalter.navitv.summary

/**
 * What Start shows live for one destination (its live cards and the art cards' line, docs/navigation.md → Start): a
 * status line and the live content behind it (continue watching, what is playing, the console, the home). UI-free:
 * the card decides how it looks; a summary only says what there is. Built by [Summaries] from the content repositories (no
 * plugin knows it). A data class: an answer equal to the one shown is not drawn again.
 */
data class DestinationSummary(
    /** The line under the card's title, e.g. "Weiterschauen", "Aktuelles Album", "Konsole bereit". */
    val status: String,
    /** Main line of the content (series, album, game, the temperature "18°"). */
    val title: String = "",
    /** Second line (episode, artist, "Zuletzt gespielt · gestern", "Bern · Sonnig"). */
    val detail: String = "",
    /** Artwork: an http(s) or content:// URL, or `asset:<path>` for an image shipped with the launcher; null = none. */
    val image: String? = null,
    val imageShape: ArtShape = ArtShape.WIDE,
    /** Which part of a wider picture a narrow stage keeps: 0 its left edge, 0.5 its middle, 1 its right edge. */
    val imageAlignX: Float = 0.5f,
    /** 0..1 (watched, played), or < 0 for none. */
    val progress: Float = -1f,
    /** Controls inside the card, in order (reachable with Down from the card): buttons or mini tiles. */
    val actions: List<SummaryAction> = emptyList(),
    /** Position in the library’s latest unfinished titles, when known. */
    val resumeRank: Int = Int.MAX_VALUE,
)

/** WIDE: a banner across the card (backdrop, console art); SQUARE: a cover beside the text (album). */
enum class ArtShape { WIDE, SQUARE }

/**
 * A control inside a card. [id] goes back to the summary that made it. A button shows [icon] ([label] is its
 * description); a mini tile ([tile]) shows [icon], [label] and [state] and glows warm while [active]. [opens]: OK opens
 * what it shows (Zuhause's favourites: the device's control page) instead of switching it, so nothing is shown
 * switched in advance.
 */
data class SummaryAction(
    val id: String,
    val label: String,
    val icon: String,
    val state: String = "",
    val active: Boolean = false,
    val tile: Boolean = false,
    val opens: Boolean = false,
)
