package ch.pburkhalter.navitv.ui.pages

import android.view.View
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen
import ch.pburkhalter.navitv.ui.kit.loadPicture

/**
 * Musik (docs/design.md → Musik; design views 03 Alben, 04 Interpreten, 25 Playlists, 26 Radio, 27/28 all,
 * 13 album, 52 playlist, 14 artist, 08/38/44/53 player; owner 2026-11-29 variant A: Für dich first): Für dich
 * ([MusicForYouPage]), the library (tabs for what some service offers, a service switch when more than one is ready),
 * grids, track lists, the artist page, the Audioausgabe and the full-screen player. Data only through [MusicRepo]
 * (and [ch.pburkhalter.navitv.content.HomeRepo] for the home's speakers); ▷ plays on the service's device.
 */
open class MusicScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "music"
    /** Musik's first view ([MusicViews.start]); a design's Musik page asks which one it is. */
    protected val forYou = MusicViews.start(this)

    init { begin(forYou) }

    override fun prepare() {
        MusicRepo.checkAccounts(act)
        (forYou as? MusicStart)?.load()
    }

    override fun onShow() {
        // Another music account (a new Spotify login): its lists, not the old ones. The services get their players
        // ready now (Spotify wakes its app), so the first ▷ does not wait.
        MusicRepo.checkAccounts(act)
        MusicRepo.warmUp(act)
        super.onShow()
        (forYou as? MusicStart)?.load()
    }

    override fun showSection(section: String) { popToFirst() }
}

/** Musik's first view loads its data (when Musik shows, and ahead in idle time). */
internal interface MusicStart {
    fun load()
}

/** Plays [e] and shows the player (the design: a track, an album, a playlist or a station opens 08 / 53). */
internal fun playAndShow(host: StackHost, e: MusicEntry) {
    MusicRepo.play(e) { err -> if (!err.isNullOrEmpty()) host.main.say(err, 5) }
    showPlayer(host, e.item)
}

internal fun showPlayer(host: StackHost, hint: MusicItem? = null) = MusicViews.player(host, hint)

/**
 * Musik's views a design draws its own way (Fokus: the player and the album page, `ui/focus/FocusMusic*`); Klar's
 * otherwise. Set once per process by the design's Musik page, before any of them opens.
 */
internal object MusicViews {
    /** Musik's first view (Für dich). */
    var start: (StackHost) -> StackPage = { MusicForYouPage(it) }
    /** An artist's page. */
    var artist: (StackHost, MusicEntry) -> Unit = { host, e ->
        host.push(host.page(ArtistMusicPage::class.java) { ArtistMusicPage(host) }.also { it.bind(e) })
    }
    /** A library grid ([MusicFeature]) and a list as it is (Für dich's rows). */
    var grid: (StackHost, MusicFeature) -> Unit = { host, f ->
        host.push(host.page(MusicGridPage::class.java) { MusicGridPage(host) }.also { it.show(f) })
    }
    var list: (StackHost, String, List<MusicEntry>) -> Unit = { host, title, l ->
        host.push(host.page(MusicGridPage::class.java) { MusicGridPage(host) }.also { it.showList(title, l) })
    }
    /** An artist's „Alle Titel“. */
    var allTracks: (StackHost, String, MusicEntry, List<MusicEntry>) -> Unit = { host, title, artist, list ->
        host.push(host.page(TrackListPage::class.java) { TrackListPage(host) }.also { it.bindTracks(title, artist, list) })
    }
    /** The Audioausgabe. */
    var output: (StackHost) -> Unit = { host ->
        host.push(host.page(MusicOutputPage::class.java) { MusicOutputPage(host) }.also { it.bind() })
    }
    var player: (StackHost, MusicItem?) -> Unit = { host, hint ->
        host.push(host.page(MusicPlayerPage::class.java) { MusicPlayerPage(host) }.also { it.expect(hint) })
    }
    var trackList: (StackHost, MusicEntry) -> Unit = { host, e ->
        host.push(host.page(TrackListPage::class.java) { TrackListPage(host) }.also { it.bind(e) })
    }
}

/** An album, playlist, station or artist opens its view. */
internal fun openMusic(host: StackHost, e: MusicEntry) {
    when (e.item.kind) {
        MusicKind.ARTIST -> MusicViews.artist(host, e)
        MusicKind.STATION, MusicKind.TRACK -> playAndShow(host, e)
        else -> MusicViews.trackList(host, e)
    }
}

/** A card for a music item: square-ish cover with title and second line, or round for artists. */
internal fun bindMusicCard(c: MediaCard, e: MusicEntry?, w: Int, h: Int) {
    c.payload = e
    c.visibility = if (e == null) View.INVISIBLE else View.VISIBLE
    e ?: return
    c.title = e.item.title
    c.subtitle = if (e.item.kind == MusicKind.ARTIST) "" else e.item.subtitle
    c.loadPicture(e.item.imageUrl, w, h) { c.image = it }
}

/** „1 Titel“, „5 Titel“ (en "1 track", "5 tracks"). */
internal fun trackCount(n: Int) = if (n == 1) t("music.track_count_one", n) else t("music.track_count", n)

/** A row title with the library's count: "Deine Alben · 42" (the title names what is counted). */
internal fun withCount(title: String, n: Int): String = title + " · " + java.text.NumberFormat.getIntegerInstance(I18n.locale).format(n)

/** The library kind a grid or tab counts. */
internal fun kindOf(f: MusicFeature): MusicKind? = when (f) {
    MusicFeature.ALBUMS -> MusicKind.ALBUM
    MusicFeature.ARTISTS -> MusicKind.ARTIST
    MusicFeature.PLAYLISTS -> MusicKind.PLAYLIST
    else -> null
}
