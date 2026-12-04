package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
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
    return MusicScreen(act, th)
}
