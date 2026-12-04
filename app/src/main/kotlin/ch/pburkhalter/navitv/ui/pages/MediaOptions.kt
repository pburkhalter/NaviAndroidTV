package ch.pburkhalter.navitv.ui.pages

import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/** Where a card's options were asked: its row's own entry („Aus Weiterschauen entfernen“, „Aus „Als Nächstes“ entfernen“). */
enum class OptionsRow { NONE, CONTINUE, NEXT_UP }

/**
 * The options of a media card or row on a long OK (owner 2026-11-29, D1, draft d1): Abspielen (with „ab 39:10“ when
 * it resumes) · Von vorne (when started) · Als gesehen / ungesehen markieren · Merken / Nicht mehr merken (an episode:
 * its series) · the row's „Aus … entfernen“ · Zur Serie › (an episode) · Details ›. A change asks the library, then
 * [changed] lets the page show it; a failure is said by the fairy.
 */
internal fun showOptions(page: StackPage, from: View?, item: MediaItem, row: OptionsRow = OptionsRow.NONE, changed: () -> Unit) {
    val host = page.host
    val act = host.main
    val actions = ArrayList<SheetEntry>()
    val links = ArrayList<SheetEntry>()
    val series = item.kind == MediaKind.SERIES
    val resumes = !series && item.progress in 0.01f..0.95f && !item.played
    fun done(ok: Boolean) { if (ok) changed() else act.say(t("action.failed"), 4) }

    actions += SheetEntry(Glyphs.PLAY, t("action.play"), if (resumes && item.positionMs > 0) t("action.play_from", MediaText.clock(item.positionMs)) else "") {
        playItem(page, item, from, Player.RESUME)
    }
    if (resumes) actions += SheetEntry(Glyphs.START, t("action.from_start")) { act.playMedia(item.id, from, 0L) }
    actions += SheetEntry(Glyphs.TICK, t(if (item.played) "action.mark_unplayed" else "action.mark_played")) {
        MediaRepo.setPlayed(act, item.id, !item.played, ::done)
    }
    // „Merken“ is the person's list of movies and series: on an episode it is its series' (its state comes with the
    // series' details, usually cached; the label follows when they answer).
    val listId = if (item.kind == MediaKind.EPISODE) item.seriesId else item.id
    var saved = item.kind != MediaKind.EPISODE && item.favorite
    val save = listId?.let { id ->
        SheetEntry(Glyphs.BOOKMARK, t(if (saved) "action.unsave" else "action.save")) { MediaRepo.setFavorite(act, id, !saved, ::done) }
            .also { actions += it }
    }
    when (row) {
        OptionsRow.CONTINUE -> actions += SheetEntry(Glyphs.REMOVE, t("action.remove_continue")) { MediaRepo.resetProgress(act, item.id, ::done) }
        OptionsRow.NEXT_UP -> item.seriesId?.let { sid ->
            actions += SheetEntry(Glyphs.REMOVE, t("action.remove_next_up")) { MediaRepo.hideNextUp(act, sid, item.id, ::done) }
        }
        OptionsRow.NONE -> {}
    }
    if (item.kind == MediaKind.EPISODE && item.seriesId != null) links += SheetEntry(-1, t("action.to_series"), link = true) { openSeries(host, item) }
    links += SheetEntry(-1, t("action.details"), link = true) { openDetails(host, item) }

    val title = if (item.kind == MediaKind.EPISODE) item.name else item.title
    val sheet = OptionsSheet(page, from, title, optionsMeta(item), actions, links)
    page.openSheet(sheet)
    if (item.kind == MediaKind.EPISODE && save != null && listId != null) MediaRepo.details(act, listId) { d ->
        val fav = d?.item?.favorite ?: return@details
        saved = fav
        if (page.sheet === sheet) sheet.rows.firstOrNull { it.entry === save }?.relabel(t(if (fav) "action.unsave" else "action.save"))
    }
}

/** The sheet's line about [item]: „Aurora · Staffel 2, Folge 4 · noch 12 Min.“, „2025 · 2 Std. 36 Min.“, „2023– · 3 Staffeln“. */
private fun optionsMeta(item: MediaItem): String = when (item.kind) {
    MediaKind.EPISODE -> MediaText.join(item.seriesName.orEmpty(),
        if (item.seasonNumber > 0 && item.episodeNumber > 0) t("media.episode_long", item.seasonNumber, item.episodeNumber) else "",
        MediaText.left(item).ifEmpty { MediaText.runtime(item.runtimeMinutes) })
    MediaKind.SERIES -> MediaText.join(MediaText.years(item), MediaText.seasons(item.seasonCount))
    else -> MediaText.join(if (item.year > 0) item.year.toString() else "", MediaText.left(item).ifEmpty { MediaText.runtime(item.runtimeMinutes) })
}

/**
 * Plays [item]: a movie or an episode itself, a series its next episode (the first when none is next); [startMs] as
 * [Player.play] takes it (the options and the action bar resume without the „Fortsetzen ab …“ question: „Von vorne“
 * stands beside them).
 */
internal fun playItem(page: StackPage, item: MediaItem, from: View?, startMs: Long) {
    val act = page.host.main
    if (item.kind != MediaKind.SERIES) { act.playMedia(item.id, from, startMs); return }
    MediaRepo.nextUp(act, item.id) { ep ->
        if (!page.isShown) return@nextUp
        if (ep != null) act.playMedia(ep.id, from, startMs)
        else MediaRepo.episodes(act, item.id, null) { all -> all?.firstOrNull()?.let { if (page.isShown) act.playMedia(it.id, from, 0L) } }
    }
}

/** An item's details: a movie's (11), a series' (c1), an episode's place in its series' episodes (12). */
internal fun openDetails(host: StackHost, item: MediaItem) {
    if (host.openItem(item)) return
    when (item.kind) {
        MediaKind.SERIES -> openSeries(host, item)
        MediaKind.EPISODE -> host.push(host.page(EpisodesPage::class.java) { EpisodesPage(host) }.also { it.bind(item, focus = item) })
        else -> host.push(host.page(DetailsPage::class.java) { DetailsPage(host) }.also { it.bind(item) })
    }
}

/** The series' details (c1) of a series, or of an episode's series. */
internal fun openSeries(host: StackHost, item: MediaItem) {
    if (item.kind == MediaKind.SERIES && host.openItem(item)) return
    host.push(host.page(SeriesPage::class.java) { SeriesPage(host) }.also { it.bind(item) })
}

/**
 * A season's watched state on a long OK (owner 2026-11-29, B3): „Staffel 2 als gesehen markieren?“ (or ungesehen, when
 * every episode is watched), „Aurora · 5 Folgen“, then the library marks all its episodes ([changed] on success).
 */
internal fun confirmSeason(page: StackPage, from: View?, season: Season, seriesName: String, changed: () -> Unit) {
    val act = page.host.main
    val mark = !season.played
    val question = t(if (mark) "season.confirm_played" else "season.confirm_unplayed", season.number)
    val meta = MediaText.join(seriesName, if (season.episodeCount > 0) MediaText.episodes(season.episodeCount) else "")
    page.openSheet(ConfirmSheet(page, from, question, meta, t("action.mark")) {
        MediaRepo.setPlayed(act, season.id, mark) { ok -> if (ok) changed() else act.say(t("action.failed"), 4) }
    })
}
