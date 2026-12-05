package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.Section
import ch.pburkhalter.navitv.host.Sections
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.MusicScreen
import ch.pburkhalter.navitv.ui.pages.MusicViews

/**
 * Fokus's Musik (docs/designs.md → Fokus): Klar's Musik page with Fokus's own views wherever Musik opens them (Für dich,
 * the library, Suche): Für dich ([FocusMusicHomePage]), the player ([FocusPlayerPage]), album or playlist
 * ([FocusAlbumPage]), the artist ([FocusArtistPage]) and the Audioausgabe ([FocusOutputPage]); the library's grids, the
 * speaker grouping and Gäste stay Klar's views in Fokus's tokens.
 */
internal fun focusMusic(act: PageActivity, th: Theme): Screen {
    MusicViews.player = { host, hint ->
        host.push(host.page(FocusPlayerPage::class.java) { FocusPlayerPage(host) }.also { it.expect(hint) })
    }
    MusicViews.trackList = { host, e ->
        host.push(host.page(FocusAlbumPage::class.java) { FocusAlbumPage(host) }.also { it.bind(e) })
    }
    MusicViews.start = { host -> FocusMusicHomePage(host) }
    MusicViews.allTracks = { host, title, artist, list ->
        host.push(host.page(FocusAlbumPage::class.java) { FocusAlbumPage(host) }.also { it.bindTracks(title, artist, list) })
    }
    MusicViews.grid = { host, f -> host.push(host.page(FocusMusicGridPage::class.java) { FocusMusicGridPage(host) }.also { it.show(f) }) }
    MusicViews.list = { host, title, l -> host.push(host.page(FocusMusicGridPage::class.java) { FocusMusicGridPage(host) }.also { it.showList(title, l) }) }
    MusicViews.artist = { host, e ->
        host.push(host.page(FocusArtistPage::class.java) { FocusArtistPage(host) }.also { it.bind(e) })
    }
    MusicViews.output = { host ->
        host.push(host.page(FocusOutputPage::class.java) { FocusOutputPage(host) }.also { it.bind() })
    }
    return FocusMusicScreen(act, th)
}

/**
 * Musik in Fokus: Klar's Musik page whose header switches between Für dich, the library's tabs the services offer
 * (Alben, Interpreten, Playlists, Radio) and Gäste, shown over Für dich and the library grids ([sections]).
 */
internal class FocusMusicScreen(act: PageActivity, th: Theme) : MusicScreen(act, th) {
    /** The switch over Für dich and a library grid; none over the other views (album, player, …). */
    override fun sections(): Sections? {
        if (forYou !is FocusMusicHomePage) return null
        val feature = when (val page = top) {
            is FocusMusicHomePage -> null
            is FocusMusicGridPage -> page.libraryFeature ?: return null
            else -> return null
        }
        val available = MusicRepo.features(act)
        val labels = listOf(
            MusicFeature.ALBUMS to "music.albums",
            MusicFeature.ARTISTS to "music.artists",
            MusicFeature.PLAYLISTS to "music.playlists",
            MusicFeature.STATIONS to "music.radio",
        ).filter { it.first in available }
        val tabs = listOf(Section(t("music.for_you")) {
            popToFirst()
            top.focusDefault()
        }) + labels.map { (key, label) ->
            Section(t(label)) {
                val grid = top as? FocusMusicGridPage
                if (top === forYou) MusicViews.grid(this, key)
                // The grid on top shows the other section itself (replace takes the same view), as Ansehen's Filme ↔ Serien.
                else if (grid != null && grid.libraryFeature != key) replace(grid.also { it.show(key) })
                else top.focusDefault()
            }
        } + Section(t("music.guests")) { trigger ->
            top.openSheet(FocusGuestSheet(top, FocusHeader.sectionPart(act.root) ?: trigger))
        }
        return Sections(tabs, labels.indexOfFirst { it.first == feature } + 1)
    }
}
