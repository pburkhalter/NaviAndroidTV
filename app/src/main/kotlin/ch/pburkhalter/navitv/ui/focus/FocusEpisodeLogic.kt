package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.pages.MediaText

/*
 * The pure rules of the details' Folgen tab (owner 2026-12-06, variant E; docs/designs.md → Fokus → Details): which
 * episodes show in which order with the seasons' heads between, what a mark changes and when it asks, and the words of
 * a season's state ([SeasonWords]). No views (JVM-tested in EpisodeLogicTest).
 */

/** One line of Folgen's Liste: a season's head or one of its episodes ([group] the season's place in [EpisodeLogic.group]'s list). */
internal sealed class EpisodeEntry {
    abstract val group: Int

    class Head(val season: Season, override val group: Int) : EpisodeEntry()
    class Episode(val item: MediaItem, override val group: Int) : EpisodeEntry()
}

/** A season with its episodes in the series' order. */
internal class SeasonGroup(val season: Season, val episodes: List<MediaItem>) {
    val watched: Int get() = episodes.count { it.played }
    val total: Int get() = episodes.size.takeIf { it > 0 } ?: season.episodeCount
    /** Every episode watched (a season the library knows without its episodes: its own word). */
    val complete: Boolean get() = if (episodes.isEmpty()) season.played else episodes.all { it.played }
    /** The episode started and not finished, if any (its number goes into the head: „F4 angefangen“). */
    val started: MediaItem? get() = episodes.firstOrNull { EpisodeLogic.started(it) }
}

internal object EpisodeLogic {
    /** Started and not finished: a bar on its still, „noch 18 Min.“, a position a mark would forget. */
    fun started(it: MediaItem): Boolean = !it.played && it.progress in 0.01f..0.95f

    /**
     * The episodes by season, the seasons in the library's order; an episode of a season the list does not know joins
     * the season with its number made up (Jellyfin's specials without their season); no seasons at all: none.
     */
    fun group(seasons: List<Season>, episodes: List<MediaItem>): List<SeasonGroup> {
        val known = seasons.associateBy { it.number }
        val extra = episodes.map { it.seasonNumber }.distinct().filter { it !in known }
            .map { n -> Season("", seasons.firstOrNull()?.seriesId.orEmpty(), n, "") }
        val all = (seasons + extra).sortedBy { s -> seasons.indexOf(s).takeIf { it >= 0 } ?: (seasons.size + s.number) }
        return all.map { s -> SeasonGroup(s, episodes.filter { it.seasonNumber == s.number }) }
    }

    /**
     * Liste's lines: each season's head before its episodes. [hideSeen] leaves out the watched episodes and a season
     * with none left; [newestFirst] turns the seasons and their episodes round (the newest season on top, its last
     * episode first).
     */
    fun arrange(groups: List<SeasonGroup>, hideSeen: Boolean, newestFirst: Boolean): List<EpisodeEntry> {
        val out = ArrayList<EpisodeEntry>()
        val order = if (newestFirst) groups.indices.reversed() else groups.indices
        for (g in order) {
            var eps = groups[g].episodes
            if (hideSeen) eps = eps.filter { !it.played }
            if (hideSeen && eps.isEmpty()) continue
            if (newestFirst) eps = eps.reversed()
            out += EpisodeEntry.Head(groups[g].season, g)
            for (e in eps) out += EpisodeEntry.Episode(e, g)
        }
        return out
    }

    /** A season's episodes as Bilder and Staffeln show them: [hideSeen] and [newestFirst] as in [arrange]. */
    fun shown(group: SeasonGroup, hideSeen: Boolean, newestFirst: Boolean): List<MediaItem> {
        var eps = group.episodes
        if (hideSeen) eps = eps.filter { !it.played }
        return if (newestFirst) eps.reversed() else eps
    }

    /** The line of [entries] with [id]'s episode, -1 when it is not shown. */
    fun indexOf(entries: List<EpisodeEntry>, id: String?): Int =
        if (id == null) -1 else entries.indexOfFirst { it is EpisodeEntry.Episode && it.item.id == id }

    /** The line of season [group]'s head, -1 when the season is not shown. */
    fun headOf(entries: List<EpisodeEntry>, group: Int): Int = entries.indexOfFirst { it is EpisodeEntry.Head && it.group == group }

    /**
     * Left/Right in Liste (owner 2026-12-06: „springt zur vorigen/nächsten Staffel“): from line [at] to the first
     * episode of the season shown before ([dir] −1) or after (+1) its own (its head when none of its episodes shows);
     * -1 at the ends.
     */
    fun seasonJump(entries: List<EpisodeEntry>, at: Int, dir: Int): Int {
        val here = entries.getOrNull(at)?.group ?: return -1
        val heads = entries.indices.filter { entries[it] is EpisodeEntry.Head }
        val mine = heads.indexOfFirst { entries[it].group == here }
        val head = heads.getOrNull(mine + dir) ?: return -1
        return if (entries.getOrNull(head + 1) is EpisodeEntry.Episode && entries[head + 1].group == entries[head].group) head + 1 else head
    }

    /**
     * Where Folgen starts (owner 2026-12-06: „auf die nächste Folge“): [next]'s line, else the first episode not watched,
     * else the first episode, else the first line.
     */
    fun startLine(entries: List<EpisodeEntry>, next: MediaItem?): Int {
        indexOf(entries, next?.id).takeIf { it >= 0 }?.let { return it }
        entries.indexOfFirst { it is EpisodeEntry.Episode && !it.item.played }.takeIf { it >= 0 }?.let { return it }
        return entries.indexOfFirst { it is EpisodeEntry.Episode }.takeIf { it >= 0 } ?: 0
    }

    /** What a mark changes: the episodes whose state differs from [played], and how many of them lose a position. */
    class Change(val episodes: List<MediaItem>, val positions: List<MediaItem>) {
        /** Asked first only when more than one episode or a saved position changes (owner 2026-12-06). */
        val asks: Boolean get() = episodes.size > 1 || positions.isNotEmpty()
        val empty: Boolean get() = episodes.isEmpty()
    }

    /** Marking [items] [played]: those that change (a watched mark forgets a started one's position, Jellyfin does). */
    fun change(items: List<MediaItem>, played: Boolean): Change {
        val changing = items.filter { it.played != played }
        return Change(changing, if (played) changing.filter { started(it) } else emptyList())
    }

    /**
     * „Bis hier gesehen“ (owner 2026-12-06): [target] and every episode before it in the series' order ([all]: the
     * series' episodes in that order), those not watched yet. Empty when [target] is not among them.
     */
    fun upTo(all: List<MediaItem>, target: MediaItem): Change {
        val at = all.indexOfFirst { it.id == target.id }
        if (at < 0) return Change(emptyList(), emptyList())
        return change(all.subList(0, at + 1), played = true)
    }

    /**
     * The library calls for marking [change]'s episodes watched with as few requests as it takes: a season every one of
     * whose episodes is not watched yet goes as the season (one call), the others one by one.
     */
    fun calls(groups: List<SeasonGroup>, change: Change): List<String> {
        val ids = change.episodes.map { it.id }.toSet()
        val out = ArrayList<String>()
        val done = HashSet<String>()
        for (g in groups) {
            if (g.season.id.isNotEmpty() && g.episodes.isNotEmpty() && g.episodes.all { it.id in ids }) {
                out += g.season.id
                g.episodes.forEach { done += it.id }
            }
        }
        for (e in change.episodes) if (e.id !in done) out += e.id
        return out
    }

    /**
     * The episode to watch after marking [marked] watched (the toast's „Weiter mit S3 F1“): the first not watched after
     * the last marked one in [all]'s order, null when none is left.
     */
    fun nextAfter(all: List<MediaItem>, marked: Collection<String>): MediaItem? {
        val last = all.indexOfLast { it.id in marked }
        if (last < 0) return null
        return all.drop(last + 1).firstOrNull { !it.played && it.id !in marked }
    }

    /**
     * How far season [g] is, 0 … 1 (Staffeln's bar, owner 2026-12-06: „Liste (mit Fortschrittsbalken)“): its watched
     * episodes plus the started one's part, 1 when every episode is watched, 0 without episodes.
     */
    fun seasonProgress(g: SeasonGroup): Float {
        if (g.complete) return 1f
        val total = g.total
        if (total <= 0) return 0f
        return ((g.watched + (g.started?.progress ?: 0f)) / total).coerceIn(0f, 1f)
    }

    /**
     * Staffeln's grid of cards (owner 2026-12-06: „so verkleinern, dass mindestens 6 sichtbar sind“): how many cards of
     * [cellW] fit in [width] at least [gap] apart, and the gap that makes the last one end on [width]'s edge.
     */
    fun columns(width: Float, cellW: Float, gap: Float): Pair<Int, Float> {
        val n = ((width + gap) / (cellW + gap)).toInt().coerceAtLeast(1)
        return n to if (n < 2) 0f else (width - n * cellW) / (n - 1)
    }

    /**
     * Staffeln's cards for [count] seasons in [width] (screen px; [unit] = one design px): as many [CARD_W] cards a row as
     * fit, spread to end on [width]'s edge ([columns]); fewer seasons than that fill the row with larger cards instead
     * (owner 2026-12-06: „volle Breite … aber da muss ja immer noch die Staffel etc. angeschrieben sein“), [CARD_GAP]
     * apart and at most [CARD_BIG_W] wide (the earlier large card), so two or three seasons are no small covers in a
     * corner. The picture is 2:3, the two lines under it grow with it ([cardGrow]).
     */
    fun cardShape(width: Float, count: Int, unit: Float = 1f): CardShape {
        val base = CARD_W * unit
        val gap = CARD_GAP * unit
        val (n, spread) = columns(width, base, gap)
        if (count !in 1 until n) return shapeOf(n, base, spread, unit)
        val w = ((width - (count - 1) * gap) / count).coerceIn(base, CARD_BIG_W * unit)
        return shapeOf(count, w, gap, unit)
    }

    private fun shapeOf(columns: Int, picW: Float, gap: Float, unit: Float): CardShape {
        val picH = picW * CARD_RATIO
        return CardShape(columns, picW, picH, picH + lerp(LABEL_H, LABEL_BIG_H, cardGrow(picW / unit)) * unit, gap)
    }

    /** How far a card of [picW] design px is from the dense card (0) to the large one (1): its lines and marks follow. */
    fun cardGrow(picW: Float): Float = ((picW - CARD_W) / (CARD_BIG_W - CARD_W)).coerceIn(0f, 1f)

    fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f

    /** The dense card (design px; six and more seen at once, owner 2026-12-06) and the largest one. */
    const val CARD_W = 168f
    const val CARD_BIG_W = 280f
    const val CARD_RATIO = 1.5f
    const val CARD_GAP = 24f
    /** The two lines under a card (name, state) with their room: the dense card's and the large one's. */
    const val LABEL_H = 72f
    const val LABEL_BIG_H = 86f

    /** A run of episode numbers „4 bis 8“ when [items] are one season's consecutive episodes; null otherwise. */
    fun run(items: List<MediaItem>): IntRange? {
        if (items.size < 2 || items.map { it.seasonNumber }.distinct().size != 1) return null
        val n = items.map { it.episodeNumber }.sorted()
        if (n.first() <= 0) return null
        return if (n.zipWithNext().all { (a, b) -> b == a + 1 }) n.first()..n.last() else null
    }
}

/** Staffeln's cards ([EpisodeLogic.cardShape]): [columns] a row of [picW] × [picH] with their lines ([cellH]), [gap] apart. */
internal data class CardShape(val columns: Int, val picW: Float, val picH: Float, val cellH: Float, val gap: Float)

/** A season's state in words (the heads of Liste, the cards and rows of Staffeln, its options). */
internal object SeasonWords {
    /**
     * A season's name, never empty: the library's, else „Staffel 3“, season 0 „Specials“ (Jellyfin's specials without a
     * name, or their episodes without a season the list knows).
     */
    fun name(s: Season): String = s.title.trim().ifEmpty { if (s.number == 0) t("media.specials") else t("media.season", s.number) }

    /** „3 von 8 gesehen · F4 angefangen“, „8 von 8 gesehen“, „6 Folgen · neu“ (a head of Liste, a row of Staffeln). */
    fun state(g: SeasonGroup): String {
        val started = g.started?.let { t("focus.season.started", it.episodeNumber) }.orEmpty()
        return if (g.watched == 0 && started.isEmpty()) MediaText.join(MediaText.episodes(g.total), t("media.new"))
        else MediaText.join(t("focus.season.watched_of", g.watched, g.total), started)
    }

    /** A card's line (short, under a small picture): „8 Folgen · gesehen“, „3 von 8 gesehen“, „6 Folgen · neu“. */
    fun card(g: SeasonGroup): String = when {
        g.complete -> MediaText.join(MediaText.episodes(g.total), t("media.watched"))
        g.watched == 0 && g.started == null -> MediaText.join(MediaText.episodes(g.total), t("media.new"))
        else -> t("focus.season.watched_of", g.watched, g.total)
    }

    /** The details column's and the options' line: „8 Folgen · 3 gesehen · F4 angefangen“. */
    fun info(g: SeasonGroup): String = MediaText.join(MediaText.episodes(g.total),
        if (g.watched > 0) t("focus.season.watched_n", g.watched) else "", g.started?.let { t("focus.season.started", it.episodeNumber) }.orEmpty())
}
