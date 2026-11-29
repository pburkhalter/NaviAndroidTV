package ch.pburkhalter.navitv.plugin.spotify

import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * The plugin against recorded-shape Web API answers (invented values). Texts come back as their i18n keys: the JVM
 * has no assets, so `t()` falls back to the key.
 */
class SpotifyPluginTest {
    private lateinit var host: FakeHost
    private lateinit var net: FakeNet
    private var now = 1_795_000_000_000L
    private val slept = ArrayList<Long>()
    private lateinit var spotify: SpotifyPlugin

    @Before
    fun setUp() {
        host = FakeHost()
        host.settings("spotify").put("clientId", "test-client").put("userId", "navi-test-user")
        host.secrets["spotify.refresh"] = "refresh-test"
        net = FakeNet()
        net.on("POST", "/api/token", ok("token.json"))
        spotify = SpotifyPlugin(net, { now }, { slept += it; now += it })
        spotify.init(host)
    }

    private fun item(uri: String, kind: MusicKind, title: String = "", image: String? = null) =
        MusicItem(uri.substringAfterLast(':'), title, "", image, uri, kind = kind)

    // ---- features --------------------------------------------------------------------------------------------------

    @Test
    fun featuresWithoutStations() {
        assertEquals(setOf(MusicFeature.ALBUMS, MusicFeature.ARTISTS, MusicFeature.PLAYLISTS, MusicFeature.QUEUE, MusicFeature.SEEK,
            MusicFeature.SHUFFLE), spotify.features)
        assertFalse(MusicFeature.STATIONS in spotify.features)
        assertTrue(spotify.stations().isEmpty())
        assertTrue("features need no network", net.calls.isEmpty())
    }

    @Test
    fun noFeaturesWhenSignedOut() {
        host.secrets.clear()
        assertTrue(spotify.features.isEmpty())
    }

    @Test
    fun loginExpiresSixMonthsAfterTheLogin() {
        assertNull("a login from before Navi stored the time", spotify.loginExpires())
        val at = java.util.Calendar.getInstance().apply { set(2026, java.util.Calendar.JANUARY, 15, 20, 0, 0) }
        host.settings("spotify").put("loginAt", at.timeInMillis)
        at.add(java.util.Calendar.MONTH, 6)
        assertEquals(at.timeInMillis, spotify.loginExpires())
    }

    // ---- albums ----------------------------------------------------------------------------------------------------

    @Test
    fun savedAlbums() {
        net.on("GET", "/v1/me/albums", ok("me_albums.json"))
        val albums = spotify.albums()
        assertEquals(2, albums.size)
        val a = albums[0]
        assertEquals(MusicKind.ALBUM, a.kind)
        assertEquals("alb1", a.id)
        assertEquals("Nordlicht", a.title)
        assertEquals("Invented Band, Guest Singer", a.subtitle)
        assertEquals("https://img.example/alb1-300", a.imageUrl)
        assertEquals("spotify:album:alb1", a.uri)
        assertEquals("2021 · spotify.tracks", a.detail)
        assertEquals("spotify:artist:art1", a.artistUri)
        assertEquals("https://img.example/alb1-640", a.largeImageUrl)
        assertEquals("1999 · spotify.tracks", albums[1].detail)
        assertNull("a single cover is not repeated as the large one", albums[1].largeImageUrl)
        val c = net.calls("GET", "/v1/me/albums").single()
        assertEquals(mapOf("limit" to "50", "offset" to "0", "market" to "from_token"), c.query)
        assertEquals("Bearer access-test-1", c.headers["Authorization"])
    }

    @Test
    fun savedAlbumTracksNeedNoRequest() {
        net.on("GET", "/v1/me/albums", ok("me_albums.json"))
        val album = spotify.albums()[0]
        val before = net.calls.size
        val tracks = spotify.tracks(album)
        assertEquals("the album came with all its tracks", before, net.calls.size)
        assertEquals(listOf("Erstes Licht", "Polarnacht"), tracks.map { it.title }) // t2 is not playable here
        tracks.forEach {
            assertEquals(MusicKind.TRACK, it.kind)
            assertEquals("spotify:album:alb1", it.contextUri)
            assertEquals("Nordlicht", it.detail)
            assertEquals("https://img.example/alb1-300", it.imageUrl)
            assertEquals("https://img.example/alb1-640", it.largeImageUrl)
            assertEquals("spotify:artist:art1", it.artistUri)
        }
        assertEquals(245_000L, tracks[1].durationMs)
        assertEquals("Invented Band, Guest Singer", tracks[1].subtitle)
    }

    @Test
    fun albumTracksArePaged() {
        net.on("GET", "/v1/me/albums", ok("me_albums.json"))
        net.on("GET", "/v1/albums/alb2/tracks", ok(trackPage("lt", 0, 50, 60)), ok(trackPage("lt", 50, 10, 60)))
        val album = spotify.albums()[1] // came with 1 of 60 tracks
        val tracks = spotify.tracks(album, 0, 100)
        assertEquals(60, tracks.size)
        assertEquals("lt59", tracks.last().id)
        val calls = net.calls("GET", "/v1/albums/alb2/tracks")
        assertEquals(listOf("0", "50"), calls.map { it.query["offset"] })
        assertEquals(listOf("50", "50"), calls.map { it.query["limit"] })
        assertTrue(calls.all { it.query["market"] == "from_token" })
        assertTrue(tracks.all { it.contextUri == "spotify:album:alb2" && it.imageUrl == "https://img.example/alb2-640" && it.detail == "Long Album" })
        assertEquals("spotify:artist:art2", tracks[0].artistUri) // built from the artist's id
        // The whole album came: later pages from memory.
        assertEquals(listOf("lt50", "lt51"), spotify.tracks(album, 50, 2).map { it.id })
        assertEquals(50, spotify.tracks(album).size)
        assertEquals(2, net.calls("GET", "/v1/albums/alb2/tracks").size)
    }

    @Test
    fun firstPageIsOneRequest() {
        net.on("GET", "/v1/albums/big/tracks", ok(trackPage("b", 0, 50, 1000)), ok(trackPage("b", 50, 50, 1000)))
        val big = item("spotify:album:big", MusicKind.ALBUM)
        assertEquals(SpotifyPlugin.PAGE, spotify.tracks(big).size)
        assertEquals(1, net.calls("GET", "/v1/albums/big/tracks").size)
        // No cap any more: the next page continues where the first ended.
        assertEquals("b50", spotify.tracks(big, 50, 50).first().id)
        assertEquals("50", net.calls("GET", "/v1/albums/big/tracks")[1].query["offset"])
    }

    @Test
    fun albumsPageBeyondFifty() {
        net.on("GET", "/v1/me/albums", ok(albumPage(0, 50, 70)), ok(albumPage(50, 20, 70)))
        val albums = spotify.albums(0, 80)
        assertEquals(70, albums.size)
        val calls = net.calls("GET", "/v1/me/albums")
        assertEquals(listOf("0" to "50", "50" to "30"), calls.map { it.query["offset"] to it.query["limit"] })
    }

    @Test
    fun albumsFromAnOffset() {
        net.on("GET", "/v1/me/albums", ok(albumPage(20, 5, 25)))
        assertEquals(5, spotify.albums(20, 10).size)
        val c = net.calls("GET", "/v1/me/albums").single()
        assertEquals("20", c.query["offset"])
        assertEquals("10", c.query["limit"])
    }

    // ---- playlists -------------------------------------------------------------------------------------------------

    @Test
    fun playlists() {
        net.on("GET", "/v1/me/playlists", ok("me_playlists.json"))
        val list = spotify.playlists()
        assertEquals(listOf("Abendrunde", "Gemeinsam", "Fremde Liste"), list.map { it.title })
        assertTrue(list.all { it.kind == MusicKind.PLAYLIST })
        assertEquals("spotify.tracks", list[0].subtitle)
        assertEquals("spotify.tracks_one", list[1].subtitle)
        assertEquals("spotify.playlist", list[2].subtitle) // someone else's: Spotify tells no count
        assertEquals("Another Curator", list[2].detail)
        assertEquals("https://img.example/pl-foreign-300", list[2].imageUrl)
        assertEquals("https://img.example/pl-foreign-640", list[2].largeImageUrl)
        assertEquals("https://img.example/pl-own", list[0].imageUrl) // own covers come without a size
        assertNull(list[0].largeImageUrl)
        assertTrue(list.all { it.artistUri == null })
    }

    @Test
    fun ownPlaylistTracks() {
        net.on("GET", "/v1/me/playlists", ok("me_playlists.json"))
        net.on("GET", "/v1/playlists/pl-own/items", ok("playlist_items.json"))
        val own = spotify.playlists()[0]
        val tracks = spotify.tracks(own)
        // Left out: a local file, an episode, a vanished track, one not playable in the account's country.
        assertEquals(listOf("p1", "p6"), tracks.map { it.id })
        assertTrue(tracks.all { it.contextUri == "spotify:playlist:pl-own" && it.kind == MusicKind.TRACK })
        assertEquals("Nordlicht", tracks[0].detail)
        assertEquals("https://img.example/alb1-300", tracks[0].imageUrl)
        assertEquals(199_000L, tracks[0].durationMs)
        assertEquals("Guest Singer", tracks[1].subtitle) // the deprecated "track" key still reads
        assertEquals("spotify:artist:art1", tracks[0].artistUri)
        assertEquals("https://img.example/alb1-640", tracks[0].largeImageUrl)
        assertNull(tracks[1].artistUri) // its artist came without uri or id
        val c = net.calls("GET", "/v1/playlists/pl-own/items").single()
        assertEquals("from_token", c.query["market"])
        assertTrue(c.query["fields"]!!.startsWith("total,items(is_local,item("))
        assertTrue(c.query["fields"]!!.contains("artists(name,uri)"))
    }

    @Test
    fun foreignPlaylistAsksNothing() {
        net.on("GET", "/v1/me/playlists", ok("me_playlists.json"))
        val list = spotify.playlists()
        assertEquals(listOf(false, false, true), list.map { it.tracksHidden })
        val foreign = list[2]
        val before = net.calls.size
        assertTrue(spotify.tracks(foreign).isEmpty())
        assertEquals(before, net.calls.size)
    }

    @Test
    fun hiddenTracksAreNeverAsked() {
        // A fresh plugin that never listed the playlist: the item's own flag suffices.
        val p = MusicItem("pl-x", "X", "", null, "spotify:playlist:pl-x", kind = MusicKind.PLAYLIST, tracksHidden = true)
        assertTrue(spotify.tracks(p, 0, 20).isEmpty())
        assertTrue(net.calls.isEmpty())
    }

    @Test
    fun playlistPagesFollowEachOtherDespiteLeftOutEntries() {
        val local = { i: Int -> i % 7 == 3 } // 17 of 120 entries are local files
        net.serve("GET", "/v1/playlists/pl-long/items", playlistServer(120, local))
        val p = item("spotify:playlist:pl-long", MusicKind.PLAYLIST)
        val expected = (0 until 120).filter { !local(it) }.map { "pl$it" }
        assertEquals(103, expected.size)
        assertEquals(expected.take(SpotifyPlugin.PAGE), spotify.tracks(p).map { it.id })

        val got = ArrayList<String>()
        var pageCalls = net.calls.size
        while (true) {
            val page = spotify.tracks(p, got.size, 40)
            val calls = net.calls.drop(pageCalls).filter { it.path == "/v1/playlists/pl-long/items" }
            if (got.isNotEmpty() && calls.isNotEmpty()) {
                // Each page starts where the previous one ended (Spotify offsets count the local files too).
                val last = net.calls.take(pageCalls).last { it.path == "/v1/playlists/pl-long/items" }
                assertEquals(last.query["offset"]!!.toInt() + last.query["limit"]!!.toInt(), calls.first().query["offset"]!!.toInt())
            }
            pageCalls = net.calls.size
            got += page.map { it.id }
            if (page.size < 40) break
        }
        assertEquals(expected, got)
        assertTrue(got.size == got.toSet().size)
        assertTrue(net.calls("GET", "/v1/playlists/pl-long/items").all { it.query["limit"]!!.toInt() <= SpotifyPlugin.PAGE })
    }

    @Test
    fun playlistPageFromAnUnreadStartWalksThere() {
        val local = { i: Int -> i % 7 == 3 }
        net.serve("GET", "/v1/playlists/pl-long/items", playlistServer(120, local))
        val expected = (0 until 120).filter { !local(it) }.map { "pl$it" }
        val page = spotify.tracks(item("spotify:playlist:pl-long", MusicKind.PLAYLIST), 50, 10)
        assertEquals(expected.subList(50, 60), page.map { it.id })
        assertEquals("0", net.calls("GET", "/v1/playlists/pl-long/items").first().query["offset"])
        assertTrue(page.all { it.artistUri == "spotify:artist:art1" && it.contextUri == "spotify:playlist:pl-long" })
    }

    @Test
    fun refusedPlaylistIsEmptyAndRemembered() {
        net.on("GET", "/v1/playlists/zz/items", status(403))
        val p = item("spotify:playlist:zz", MusicKind.PLAYLIST)
        assertTrue(spotify.tracks(p).isEmpty())
        assertTrue(spotify.tracks(p).isEmpty())
        assertEquals(1, net.calls("GET", "/v1/playlists/zz/items").size)
    }

    @Test
    fun unknownUserIdIsAskedOnce() {
        host.settings("spotify").remove("userId")
        net.on("GET", "/v1/me", ok("me.json"))
        net.on("GET", "/v1/me/playlists", ok("me_playlists.json"))
        spotify.playlists()
        spotify.playlists()
        assertEquals(1, net.calls("GET", "/v1/me").size)
        assertEquals("navi-test-user", host.settings("spotify").optString("userId"))
    }

    // ---- artists ---------------------------------------------------------------------------------------------------

    @Test
    fun followedArtistsPageByCursor() {
        net.on("GET", "/v1/me/following", ok("following_page1.json"), ok("following_page2.json"))
        val first = spotify.artists(0, 2)
        assertEquals(listOf("Invented Band", "Various Inventions"), first.map { it.title })
        assertTrue(first.all { it.kind == MusicKind.ARTIST && it.subtitle == "spotify.artist" })
        assertEquals("https://img.example/art1-320", first[0].imageUrl)
        assertEquals("https://img.example/art1-640", first[0].largeImageUrl)
        assertNull(first[1].imageUrl)
        assertNull(first[1].largeImageUrl)
        val second = spotify.artists(2, 2)
        assertEquals(listOf("art9"), second.map { it.id })
        val calls = net.calls("GET", "/v1/me/following")
        assertEquals(listOf(null, "art2"), calls.map { it.query["after"] })
        assertTrue(calls.all { it.query["type"] == "artist" })
        assertTrue(net.calls("GET", "/v1/me/top/artists").isEmpty())
    }

    @Test
    fun followedArtistsWalkToAnUnreadOffset() {
        net.on("GET", "/v1/me/following", ok("following_page1.json"), ok("following_page2.json"))
        val list = spotify.artists(2, 5) // page 0..1 never read: walk there first
        assertEquals(listOf("art9"), list.map { it.id })
        val calls = net.calls("GET", "/v1/me/following")
        assertEquals(listOf("2", "5"), calls.map { it.query["limit"] })
        assertEquals(listOf(null, "art2"), calls.map { it.query["after"] })
    }

    @Test
    fun withoutFollowPermissionTopArtistsStandIn() {
        net.on("POST", "/api/token", ok("token_no_follow.json"))
        net.on("GET", "/v1/me/top/artists", ok("top_artists.json"))
        net.on("GET", "/v1/me/player/recently-played", ok("recently_played.json"))
        spotify.recentlyPlayed(1) // any call: learns the granted scopes
        val list = spotify.artists()
        assertEquals(listOf("Most Played", "Second Favourite"), list.map { it.title })
        assertTrue(net.calls("GET", "/v1/me/following").isEmpty())
        assertEquals("medium_term", net.calls("GET", "/v1/me/top/artists").single().query["time_range"])
        assertTrue(spotify.phoneSteps().any { it is ch.pburkhalter.navitv.core.PhoneStep.Text && it.text == "spotify.phone.follow_scope" })
    }

    @Test
    fun followingNoneTopArtistsStandIn() {
        net.on("GET", "/v1/me/player/recently-played", ok("recently_played.json"))
        spotify.recentlyPlayed(1) // learns the scopes (incl. user-follow-read)
        net.on("GET", "/v1/me/following", ok("following_empty.json"))
        net.on("GET", "/v1/me/top/artists", ok("top_artists.json"))
        assertEquals(2, spotify.artists().size)
        assertEquals(1, net.calls("GET", "/v1/me/following").size)
        assertFalse(spotify.phoneSteps().any { it is ch.pburkhalter.navitv.core.PhoneStep.Text && it.text == "spotify.phone.follow_scope" })
    }

    @Test
    fun artistPage() {
        net.on("GET", "/v1/artists/art1/albums", ok("artist_albums.json"))
        net.on("GET", "/v1/search", ok("search_artist_tracks.json"))
        val artist = item("spotify:artist:art1", MusicKind.ARTIST, "Invented Band", "https://img.example/art1-320")
        val page = spotify.artist(artist)!!
        assertEquals(artist, page.artist)
        assertEquals(listOf("Nordlicht", "Funke"), page.albums.map { it.title })
        assertEquals("2024 · spotify.tracks_one", page.albums[1].detail)
        assertEquals(listOf("t3", "s1"), page.topTracks.map { it.id }) // the tribute band's cover is not theirs
        assertTrue(page.topTracks.all { it.contextUri == null })
        assertTrue(page.related.isEmpty())
        val albums = net.calls("GET", "/v1/artists/art1/albums").single()
        assertEquals("album,single", albums.query["include_groups"])
        assertEquals("10", albums.query["limit"])
        val search = net.calls("GET", "/v1/search").single()
        assertEquals("artist:\"Invented Band\"", search.query["q"])
        assertEquals("track", search.query["type"])
        assertEquals("10", search.query["limit"])
    }

    @Test
    fun artistPageSurvivesRemovedEndpoints() {
        net.on("GET", "/v1/artists/art1/albums", status(404))
        net.on("GET", "/v1/search", status(403))
        val page = spotify.artist(item("spotify:artist:art1", MusicKind.ARTIST, "Invented Band"))
        assertNotNull(page)
        assertTrue(page!!.albums.isEmpty() && page.topTracks.isEmpty())
    }

    @Test
    fun artistOfATrack() {
        net.on("GET", "/v1/tracks/t1", ok("track.json"))
        net.on("GET", "/v1/artists/art1", ok("artist.json"))
        net.on("GET", "/v1/artists/art1/albums", ok("artist_albums.json"))
        net.on("GET", "/v1/search", ok("search_artist_tracks.json"))
        val page = spotify.artist(item("spotify:track:t1", MusicKind.TRACK, "Erstes Licht"))!!
        assertEquals("spotify:artist:art1", page.artist.uri)
        assertEquals(MusicKind.ARTIST, page.artist.kind)
        assertEquals("https://img.example/art1-320", page.artist.imageUrl)
        assertEquals(2, page.albums.size)
    }

    @Test
    fun artistOfATrackInOneRequest() {
        net.on("GET", "/v1/artists/art1", ok("artist.json"))
        net.on("GET", "/v1/artists/art1/albums", ok("artist_albums.json"))
        net.on("GET", "/v1/search", ok("search_artist_tracks.json"))
        net.on("GET", "/v1/me/player/queue", ok("queue.json"))
        val queued = spotify.queue().last() // Polarnacht by art1, as the player shows it
        assertEquals("spotify:artist:art1", queued.artistUri)
        val page = spotify.artist(queued)!!
        assertEquals("Invented Band", page.artist.title)
        assertTrue("no request for the track itself", net.calls("GET", "/v1/tracks/t3").isEmpty())
        assertEquals(1, net.calls("GET", "/v1/artists/art1").size)
    }

    @Test
    fun unknownArtistIsNull() {
        net.on("GET", "/v1/tracks/gone", status(404))
        assertNull(spotify.artist(item("spotify:track:gone", MusicKind.TRACK)))
        assertNull("the uri decides, not the kind", spotify.artist(item("spotify:show:x", MusicKind.TRACK)))
    }

    // ---- player ----------------------------------------------------------------------------------------------------

    @Test
    fun nowPlayingAndQueue() {
        net.on("GET", "/v1/me/player", ok("player.json"))
        net.on("GET", "/v1/me/player/queue", ok("queue.json"))
        val np = spotify.nowPlaying()!!
        assertEquals("Dämmerung", np.title)
        assertEquals("Invented Band", np.artist)
        assertEquals("Nordlicht", np.album)
        assertEquals("spotify:track:p1", np.trackUri)
        assertEquals("spotify:playlist:pl-own", np.contextUri)
        assertEquals(61_000L, np.progressMs)
        assertEquals(199_000L, np.durationMs)
        assertEquals(42, np.volume)
        assertEquals("dev-box", np.deviceId)
        assertEquals(false, np.shuffle)
        assertEquals("https://img.example/alb1-640", np.largeImageUrl)
        val q = spotify.queue()
        assertEquals(listOf("p6", "t3"), q.map { it.id }) // no episode
        assertTrue(q.all { it.contextUri == "spotify:playlist:pl-own" && it.kind == MusicKind.TRACK })
        assertEquals("Solo", q[0].detail)
        assertEquals(210_000L, q[0].durationMs)
    }

    @Test
    fun nothingPlaying() {
        net.on("GET", "/v1/me/player", NO_CONTENT)
        net.on("GET", "/v1/me/player/queue", NO_CONTENT)
        assertNull(spotify.nowPlaying())
        assertTrue(spotify.queue().isEmpty())
    }

    @Test
    fun queueWithoutDeviceIsEmpty() {
        net.on("GET", "/v1/me/player/queue", status(404))
        assertTrue(spotify.queue().isEmpty())
    }

    @Test
    fun controlsGoToTheirEndpoints() {
        for (p in listOf("play", "pause")) net.on("PUT", "/v1/me/player/$p", NO_CONTENT)
        for (p in listOf("next", "previous")) net.on("POST", "/v1/me/player/$p", NO_CONTENT)
        spotify.control(MusicControl.PLAY)
        spotify.control(MusicControl.PAUSE)
        spotify.control(MusicControl.NEXT)
        spotify.control(MusicControl.PREVIOUS)
        assertEquals(listOf("PUT /v1/me/player/play", "PUT /v1/me/player/pause", "POST /v1/me/player/next", "POST /v1/me/player/previous"),
            net.calls.filter { it.path.startsWith("/v1/me/player/") }.map { "${it.method} ${it.path}" })
    }

    @Test
    fun toggleAsksWhatPlaysFirst() {
        // player.json plays: toggle pauses.
        net.on("GET", "/v1/me/player", ok("player.json"))
        net.on("PUT", "/v1/me/player/pause", NO_CONTENT)
        spotify.control(MusicControl.TOGGLE)
        assertEquals(1, net.calls("PUT", "/v1/me/player/pause").size)
        assertTrue(net.calls("PUT", "/v1/me/player/play").isEmpty())
    }

    @Test
    fun controlIdsRoundTrip() {
        // The API, MCP and Start's card name controls by id; an unknown name is no control.
        for (c in MusicControl.entries) assertEquals(c, MusicControl.of(c.id))
        assertEquals(listOf("toggle", "play", "pause", "next", "previous"), MusicControl.entries.map { it.id })
        assertNull(MusicControl.of("stop"))
        assertNull(MusicControl.of(null))
    }

    @Test
    fun theControlToolRefusesUnknownActions() {
        val tool = spotify.tools().first { it.name == "music_control" }
        net.on("POST", "/v1/me/player/next", NO_CONTENT)
        assertEquals("ok", tool.run(org.json.JSONObject().put("action", "next")))
        try { tool.run(org.json.JSONObject().put("action", "rewind")); fail("accepted rewind") } catch (e: ch.pburkhalter.navitv.core.ToolError) {}
        assertEquals(1, net.calls.count { it.path.startsWith("/v1/me/player/") })
    }

    @Test
    fun seek() {
        net.on("PUT", "/v1/me/player/seek", NO_CONTENT)
        spotify.seek(83_000)
        spotify.seek(-5)
        assertEquals(listOf("83000", "0"), net.calls("PUT", "/v1/me/player/seek").map { it.query["position_ms"] })
    }

    @Test
    fun shuffle() {
        net.on("PUT", "/v1/me/player/shuffle", NO_CONTENT)
        spotify.shuffle(true)
        spotify.shuffle(false)
        assertEquals(listOf("true", "false"), net.calls("PUT", "/v1/me/player/shuffle").map { it.query["state"] })
        val on = org.json.JSONObject(String(fixture("player.json"))).put("shuffle_state", true)
        net.on("GET", "/v1/me/player", ok(on))
        assertEquals(true, spotify.nowPlaying()!!.shuffle)
        on.remove("shuffle_state")
        net.on("GET", "/v1/me/player", ok(on))
        assertNull("unknown", spotify.nowPlaying()!!.shuffle)
    }

    // ---- counts ----------------------------------------------------------------------------------------------------

    @Test
    fun countsComeWithThePagesRead() {
        net.on("GET", "/v1/me/albums", ok("me_albums.json"))
        net.on("GET", "/v1/me/playlists", ok("me_playlists.json"))
        net.on("GET", "/v1/me/following", ok("following_page1.json"))
        spotify.albums()
        spotify.playlists()
        spotify.artists(0, 2)
        val before = net.calls.size
        assertEquals(2, spotify.count(MusicKind.ALBUM))
        assertEquals(3, spotify.count(MusicKind.PLAYLIST))
        assertEquals(3, spotify.count(MusicKind.ARTIST)) // the followed total, not the page's two
        assertEquals("no extra request", before, net.calls.size)
        assertEquals(-1, spotify.count(MusicKind.TRACK))
        assertEquals(-1, spotify.count(MusicKind.STATION))
        assertEquals(before, net.calls.size)
    }

    @Test
    fun countAloneAsksForOneEntry() {
        net.on("GET", "/v1/me/albums", ok(albumPage(0, 1, 42)))
        net.on("GET", "/v1/me/playlists", ok("me_playlists.json"))
        net.on("GET", "/v1/me/following", ok("following_page1.json"))
        assertEquals(42, spotify.count(MusicKind.ALBUM))
        assertEquals(3, spotify.count(MusicKind.PLAYLIST))
        assertEquals(3, spotify.count(MusicKind.ARTIST))
        assertEquals("1", net.calls("GET", "/v1/me/albums").single().query["limit"])
        assertEquals("1", net.calls("GET", "/v1/me/playlists").single().query["limit"])
        assertEquals("1", net.calls("GET", "/v1/me/following").single().query["limit"])
        // Within ten minutes from memory, then asked again.
        spotify.count(MusicKind.ALBUM)
        assertEquals(1, net.calls("GET", "/v1/me/albums").size)
        now += 11 * 60_000L
        spotify.count(MusicKind.ALBUM)
        assertEquals(2, net.calls("GET", "/v1/me/albums").size)
    }

    @Test
    fun artistCountFollowsTheListShown() {
        // No follow permission: the top artists are shown, so they are counted.
        net.on("POST", "/api/token", ok("token_no_follow.json"))
        net.on("GET", "/v1/me/top/artists", ok("top_artists.json"))
        assertEquals(2, spotify.count(MusicKind.ARTIST))
        assertTrue(net.calls("GET", "/v1/me/following").isEmpty())
    }

    @Test
    fun followingNoneCountsTheTopArtists() {
        net.on("GET", "/v1/me/following", ok("following_empty.json"))
        net.on("GET", "/v1/me/top/artists", ok("top_artists.json"))
        assertEquals(2, spotify.count(MusicKind.ARTIST))
        spotify.artists()
        assertEquals(2, spotify.count(MusicKind.ARTIST))
    }

    @Test
    fun countErrorsAreUnknown() {
        net.on("GET", "/v1/me/albums", status(500))
        net.on("GET", "/v1/me/playlists", status(403))
        net.on("GET", "/v1/me/following", status(429, retryAfterS = 120))
        assertEquals(-1, spotify.count(MusicKind.ALBUM))
        assertEquals(-1, spotify.count(MusicKind.PLAYLIST))
        assertEquals(-1, spotify.count(MusicKind.ARTIST))
        // Signed out: no token, no request.
        host.secrets.clear()
        val fresh = SpotifyPlugin(net, { now }, { }).also { it.init(host) }
        val before = net.calls.size
        assertEquals(-1, fresh.count(MusicKind.ALBUM))
        assertEquals(before, net.calls.size)
    }

    @Test
    fun playTrackInItsContext() {
        net.on("PUT", "/v1/me/player/play", NO_CONTENT)
        spotify.play(MusicItem("p1", "Dämmerung", "", null, "spotify:track:p1", "spotify:playlist:pl-own"), "dev-box")
        val c = net.calls("PUT", "/v1/me/player/play").single()
        assertEquals("dev-box", c.query["device_id"])
        assertEquals("spotify:playlist:pl-own", c.json().getString("context_uri"))
        assertEquals("spotify:track:p1", c.json().getJSONObject("offset").getString("uri"))
    }

    @Test
    fun queuedTrackOutsideTheContextPlaysAlone() {
        net.on("PUT", "/v1/me/player/play", status(404), NO_CONTENT)
        spotify.play(MusicItem("x", "Queued", "", null, "spotify:track:x", "spotify:album:alb1"), "dev-box")
        val calls = net.calls("PUT", "/v1/me/player/play")
        assertEquals(2, calls.size)
        assertEquals("spotify:track:x", calls[1].json().getJSONArray("uris").getString(0))
        assertFalse(calls[1].json().has("context_uri"))
    }

    @Test
    fun playContainersAsAWhole() {
        net.on("PUT", "/v1/me/player/play", NO_CONTENT)
        for (uri in listOf("spotify:album:alb1", "spotify:playlist:pl-foreign", "spotify:artist:art1"))
            spotify.play(item(uri, MusicKind.ALBUM), "dev-box")
        assertEquals(listOf("spotify:album:alb1", "spotify:playlist:pl-foreign", "spotify:artist:art1"),
            net.calls("PUT", "/v1/me/player/play").map { it.json().getString("context_uri") })
    }

    // ---- browsing (unchanged shelves, new fields) ------------------------------------------------------------------

    @Test
    fun recentlyPlayedKeepsOnlyOffsetContexts() {
        net.on("GET", "/v1/me/player/recently-played", ok("recently_played.json"))
        val r = spotify.recentlyPlayed(2)
        assertEquals("spotify:album:alb1", r[0].contextUri)
        assertNull("an artist context takes no offset", r[1].contextUri)
        assertEquals("Nordlicht", r[0].detail)
        assertEquals(245_000L, r[0].durationMs)
    }

    // ---- Für dich (owner 2026-11-29) --------------------------------------------------------------------------------

    private fun played(at: String, track: String, album: String?, context: String?) = JSONObject().put("played_at", at)
        .put("track", JSONObject().put("id", track).put("name", "Titel $track").put("uri", "spotify:track:$track").put("duration_ms", 200_000)
            .put("artists", org.json.JSONArray().put(JSONObject().put("name", "Lena Merten").put("uri", "spotify:artist:art9")))
            .apply { if (album != null) put("album", JSONObject().put("id", album).put("name", "Album $album").put("uri", "spotify:album:$album")
                .put("artists", org.json.JSONArray().put(JSONObject().put("name", "Lena Merten").put("uri", "spotify:artist:art9")))) })
        .apply { if (context != null) put("context", JSONObject().put("uri", context)) }

    private fun recent(vararg items: JSONObject) = ok(JSONObject().put("items", org.json.JSONArray(items.toList())))

    @Test
    fun recentContextsAreTheContainersEachOnce() {
        net.on("GET", "/v1/me/player/recently-played", recent(
            played("2026-11-29T10:05:00Z", "t1", "alb1", "spotify:album:alb1"),
            played("2026-11-29T10:00:00Z", "t2", "alb1", "spotify:album:alb1"),
            played("2026-11-29T09:00:00Z", "t3", "alb2", "spotify:playlist:pl1"),
            played("2026-11-29T08:00:00Z", "t4", "alb3", "spotify:artist:art9"),
            played("2026-11-29T07:00:00Z", "t5", "alb4", null),
        ))
        net.on("GET", "/v1/playlists/pl1", ok(JSONObject().put("id", "pl1").put("name", "Abendruhe").put("uri", "spotify:playlist:pl1")
            .put("owner", JSONObject().put("id", "navi-test-user").put("display_name", "Navi")).put("items", JSONObject().put("total", 24))))
        net.on("GET", "/v1/artists/art9", ok(JSONObject().put("id", "art9").put("name", "Lena Merten").put("uri", "spotify:artist:art9")))
        val r = spotify.recentContexts(10)
        assertEquals(listOf("spotify:album:alb1", "spotify:playlist:pl1", "spotify:artist:art9", "spotify:album:alb4"), r.map { it.uri })
        assertEquals(listOf(MusicKind.ALBUM, MusicKind.PLAYLIST, MusicKind.ARTIST, MusicKind.ALBUM), r.map { it.kind })
        assertEquals(t("spotify.playlist_count", 24), r[1].subtitle)
        assertEquals("the album comes from the track itself", 0, net.calls("GET", "/v1/albums/alb1").size)
        assertEquals("50", net.calls("GET", "/v1/me/player/recently-played").single().query["limit"])
        // The lookups are kept: a second round reads only the history.
        spotify.recentContexts(10)
        assertEquals(1, net.calls("GET", "/v1/playlists/pl1").size)
        assertEquals(2, spotify.recentContexts(2).size)
    }

    @Test
    fun aContainerThatCannotBeReadIsLeftOut() {
        net.on("GET", "/v1/me/player/recently-played", recent(
            played("2026-11-29T10:00:00Z", "t1", "alb1", "spotify:playlist:gone"),
            played("2026-11-29T09:00:00Z", "t2", "alb2", "spotify:album:alb2"),
        ))
        net.on("GET", "/v1/playlists/gone", status(404))
        assertEquals(listOf("spotify:album:alb2"), spotify.recentContexts(10).map { it.uri })
    }

    @Test
    fun topArtistsFromTheirEndpoint() {
        net.on("GET", "/v1/me/top/artists", ok("top_artists.json"))
        val a = spotify.topArtists(12)
        assertTrue(a.isNotEmpty())
        assertTrue(a.all { it.kind == MusicKind.ARTIST })
        assertEquals("12", net.calls("GET", "/v1/me/top/artists").single().query["limit"])
    }

    @Test
    fun lastPlayedWithWhereItStopped() {
        net.on("GET", "/v1/me/player/recently-played", recent(played("2026-11-28T20:00:00Z", "t1", "alb1", "spotify:album:alb1")))
        net.on("GET", "/v1/me/player", ok(JSONObject().put("is_playing", false).put("progress_ms", 134_000)
            .put("item", JSONObject().put("uri", "spotify:track:t1"))))
        val last = spotify.lastPlayed()!!
        assertEquals("spotify:album:alb1", last.context.uri)
        assertEquals("spotify:track:t1", last.track.uri)
        assertEquals(134_000L, last.positionMs)
        assertEquals(java.time.Instant.parse("2026-11-28T20:00:00Z").toEpochMilli(), last.playedAt)
        // Another track in the player: from the start.
        net.on("GET", "/v1/me/player", ok(JSONObject().put("is_playing", false).put("progress_ms", 5_000)
            .put("item", JSONObject().put("uri", "spotify:track:other"))))
        assertEquals(0L, spotify.lastPlayed()!!.positionMs)
        // Resume: the album at the track and its position.
        net.on("PUT", "/v1/me/player/play", NO_CONTENT)
        spotify.resume(last, "dev-box")
        val body = net.calls("PUT", "/v1/me/player/play").last().json()
        assertEquals("spotify:album:alb1", body.getString("context_uri"))
        assertEquals("spotify:track:t1", body.getJSONObject("offset").getString("uri"))
        assertEquals(134_000, body.getInt("position_ms"))
    }

    @Test
    fun shareLinks() {
        assertEquals("https://open.spotify.com/album/abc123", spotify.shareLink("spotify:album:abc123"))
        assertEquals("https://open.spotify.com/playlist/P1", spotify.shareLink("spotify:user:someone:playlist:P1"))
        assertNull(spotify.shareLink("spotify:album:../x"))
        assertNull(spotify.shareLink("https://example.com"))
        assertNull(spotify.shareLink("spotify:collection:tracks"))
    }

    @Test
    fun searchHasKinds() {
        net.on("GET", "/v1/search", ok("search.json"))
        val hits = spotify.search("nord")
        assertEquals(listOf(MusicKind.PLAYLIST, MusicKind.ALBUM, MusicKind.TRACK, MusicKind.ARTIST), hits.map { it.kind })
        assertTrue("someone else's playlist", hits[0].tracksHidden)
        assertEquals("spotify:artist:art1", hits[1].artistUri)
        assertEquals("spotify:artist:art1", hits[2].artistUri)
        val c = net.calls("GET", "/v1/search").single()
        assertEquals("5", c.query["limit"])
        assertEquals("track,playlist,album,artist", c.query["type"])
    }

    // ---- errors ----------------------------------------------------------------------------------------------------

    @Test
    fun unauthorizedRenewsTheTokenOnce() {
        net.on("GET", "/v1/me/albums", status(401), ok("me_albums.json"))
        assertEquals(2, spotify.albums().size)
        val refreshes = net.calls("POST", "/api/token")
        assertEquals(2, refreshes.size) // the first token, then the renewal after the 401
        assertTrue(refreshes.all { "grant_type=refresh_token" in it.body!! && "client_id=test-client" in it.body!! })
        assertTrue(host.settings("spotify").optString("scopes").contains("user-follow-read"))
    }

    @Test
    fun tokenIsReusedUntilItExpires() {
        net.on("GET", "/v1/me/player", NO_CONTENT)
        spotify.nowPlaying()
        now += 30 * 60_000L
        spotify.nowPlaying()
        assertEquals(1, net.calls("POST", "/api/token").size)
        now += 31 * 60_000L
        spotify.nowPlaying()
        assertEquals(2, net.calls("POST", "/api/token").size)
    }

    @Test
    fun expiredLoginSignsOut() {
        host.settings("spotify").put("loginAt", now - 1000).put("scopes", "user-follow-read")
        net.on("POST", "/api/token", Reply(400, """{"error":"invalid_grant","error_description":"Refresh token expired"}""".toByteArray()))
        try {
            spotify.albums()
            fail("expected an error")
        } catch (e: IOException) {
            assertEquals("spotify.error.login_expired", e.message)
        }
        assertEquals("", host.secret("spotify.refresh"))
        assertFalse(spotify.status().ready)
        assertFalse(host.settings("spotify").has("loginAt"))
        assertTrue(net.api.isEmpty())
    }

    @Test
    fun shortRateLimitIsWaitedOut() {
        net.on("GET", "/v1/me/albums", status(429, retryAfterS = 1), ok("me_albums.json"))
        assertEquals(2, spotify.albums().size)
        assertEquals(listOf(1000L), slept)
    }

    @Test
    fun longRateLimitFailsFastUntilOver() {
        net.on("GET", "/v1/me/albums", status(429, retryAfterS = 120), ok("me_albums.json"))
        expectRateLimited { spotify.albums() }
        assertTrue(slept.isEmpty())
        now += 60_000
        expectRateLimited { spotify.albums() }
        assertEquals("no request while the wait lasts", 1, net.calls("GET", "/v1/me/albums").size)
        now += 61_000
        assertEquals(2, spotify.albums().size)
    }

    @Test
    fun rateLimitWithoutRetryAfterWaitsThirtySeconds() {
        net.on("GET", "/v1/me/player", status(429), NO_CONTENT)
        expectRateLimited { spotify.nowPlaying() }
        now += 29_000
        expectRateLimited { spotify.nowPlaying() }
        now += 2_000
        assertNull(spotify.nowPlaying())
    }

    @Test
    fun otherErrorsAreNotHidden() {
        net.on("GET", "/v1/me/albums", status(500))
        try {
            spotify.albums()
            fail("expected an error")
        } catch (e: IOException) {
            assertEquals("worded like core's Errors, never platform English", t("net.server_error", 500), e.message)
        }
    }

    @Test
    fun shelvesFailWhenNoneAnswered() {
        for (path in listOf("/v1/me/player/recently-played", "/v1/me/playlists", "/v1/me/top/tracks", "/v1/me/tracks"))
            net.on("GET", path, status(502))
        try {
            spotify.shelves()
            fail("the page must learn why it has nothing")
        } catch (e: IOException) {
            assertEquals(t("net.server_error", 502), e.message)
        }
        // One shelf answered (with nothing): no failure, just no shelves.
        net.on("GET", "/v1/me/tracks", ok(JSONObject().put("items", org.json.JSONArray())))
        assertTrue(spotify.shelves().isEmpty())
    }

    @Test
    fun refusedLibraryEndpointsAreEmpty() {
        net.on("GET", "/v1/me/albums", status(403))
        net.on("GET", "/v1/me/playlists", status(404))
        assertTrue(spotify.albums().isEmpty())
        assertTrue(spotify.playlists().isEmpty())
    }

    // ---- login ------------------------------------------------------------------------------------------------------

    /** A login on the phone: the link's state comes back with Spotify's code. */
    private fun logIn(): String {
        val link = spotify.phoneSteps().filterIsInstance<ch.pburkhalter.navitv.core.PhoneStep.Link>().last { it.url.contains("state=") }
        val state = link.url.substringAfter("state=").substringBefore('&')
        return spotify.onCallback(mapOf("state" to state, "code" to "code-test"))
    }

    private fun me(id: String, name: String) =
        ok(org.json.JSONObject(String(fixture("me.json"))).put("id", id).put("display_name", name))

    @Test
    fun loginWithAnotherAccountForgetsTheOldOne() {
        host.settings("spotify").put("user", "Test Person").put("boxDevice", "box-old").put("boxDeviceName", "Wohnzimmer TV")
        net.on("GET", "/v1/me/albums", ok("me_albums.json"))
        assertEquals(2, spotify.count(MusicKind.ALBUM))
        net.on("GET", "/v1/me", me("someone-else", "Other Person"))
        assertEquals("spotify.callback.done", logIn())
        val st = host.settings("spotify")
        assertEquals("someone-else", st.optString("userId"))
        assertEquals("Other Person", st.optString("user"))
        assertFalse("the old account's box device", st.has("boxDevice") || st.has("boxDeviceName"))
        assertTrue(st.optLong("loginAt") > 0)
        spotify.count(MusicKind.ALBUM)
        assertEquals("the old account's count is not reused", 2, net.calls("GET", "/v1/me/albums").size)
    }

    @Test
    fun loginAgainWithTheSameAccountKeepsTheBoxDevice() {
        host.settings("spotify").put("boxDevice", "box-1").put("boxDeviceName", "Wohnzimmer TV")
        net.on("GET", "/v1/me/albums", ok("me_albums.json"))
        spotify.count(MusicKind.ALBUM)
        net.on("GET", "/v1/me", ok("me.json"))
        assertEquals("spotify.callback.done", logIn())
        assertEquals("box-1", host.settings("spotify").optString("boxDevice"))
        spotify.count(MusicKind.ALBUM)
        assertEquals("cached for the same account", 1, net.calls("GET", "/v1/me/albums").size)
    }

    @Test
    fun loginWhoseAccountCannotBeToldForgetsTheOldOne() {
        host.settings("spotify").put("boxDevice", "box-1")
        net.on("GET", "/v1/me", status(500))
        assertEquals("spotify.callback.done", logIn())
        assertFalse(host.settings("spotify").has("boxDevice"))
        assertFalse(host.settings("spotify").has("userId"))
        assertTrue("signed in all the same", host.settings("spotify").optLong("loginAt") > 0)
    }

    // ---- the setup step by step (owner 2026-11-27: Spotify takes no LAN address, only https or a loopback IP) --------

    @Test
    fun theRedirectIsTheLoopbackWithoutAPublicAddress() {
        host.baseUrl = LAN
        host.secrets.clear()
        assertEquals("a box in the home: the same URI for every box", LOOPBACK, spotify.phoneSteps().filterIsInstance<PhoneStep.Copy>().single().value)
        assertEquals("http://127.0.0.1:8765/callback/spotify", SpotifyPlugin.redirectFor("https://192.168.1.50:8765/"))
        assertEquals("http://127.0.0.1:9000/callback/spotify", SpotifyPlugin.redirectFor("https://[fd00::10]:9000"))
        assertEquals("no address found (\"tv-box\")", LOOPBACK, SpotifyPlugin.redirectFor("https://tv-box:8765"))
        assertEquals("plain http under a name", LOOPBACK, SpotifyPlugin.redirectFor("http://navi.example"))
        assertEquals("localhost (Spotify refuses it)", LOOPBACK, SpotifyPlugin.redirectFor("https://localhost:8765"))
        assertEquals(LOOPBACK, SpotifyPlugin.redirectFor(""))
        // A box behind a reverse proxy (config api.url) keeps its redirect, the phone comes back by itself.
        assertEquals("https://navi.example.com/callback/spotify", SpotifyPlugin.redirectFor("https://navi.example.com"))
        assertEquals("https://navi.example/tv/callback/spotify", SpotifyPlugin.redirectFor("https://navi.example/tv/"))
    }

    @Test
    fun thePhonePageLeadsStepByStep() {
        host.baseUrl = LAN
        host.secrets.clear()
        host.settings("spotify").remove("clientId")
        var steps = spotify.phoneSteps()
        val dash = steps.filterIsInstance<PhoneStep.Link>().single()
        assertEquals("① the developer portal", "https://developer.spotify.com/dashboard", dash.url)
        assertEquals(LOOPBACK, steps.filterIsInstance<PhoneStep.Copy>().single().value)
        assertTrue("Web API, terms, save, Client ID", steps.any { it is PhoneStep.Text && it.text == "spotify.phone.create_app_save" })
        val id = steps.filterIsInstance<PhoneStep.Input>().single()
        assertEquals("② the client id", "clientId", id.key)
        assertTrue("the portal before the field", steps.indexOf(dash) < steps.indexOf(id))
        host.settings("spotify").put("clientId", "test-client")
        steps = spotify.phoneSteps()
        val login = steps.filterIsInstance<PhoneStep.Link>().single()
        assertTrue("③ the login to the loopback", login.url.startsWith("https://accounts.spotify.com/authorize?") &&
            login.url.contains("redirect_uri=" + java.net.URLEncoder.encode(LOOPBACK, "UTF-8")))
        val paste = steps.filterIsInstance<PhoneStep.Input>().first()
        assertEquals("④ the address field first", "callback", paste.key)
        assertEquals("④ „Verbinden“", "spotify.phone.connect", paste.button)
        assertEquals("the client id stays changeable", "clientId", steps.filterIsInstance<PhoneStep.Input>().last().key)
        host.baseUrl = "https://navi.example.com"
        assertFalse("behind the proxy the phone comes back by itself: no ④", spotify.phoneSteps().any { it is PhoneStep.Input && it.key == "callback" })
    }

    @Test
    fun pastedAddressFinishesTheLogin() {
        host.baseUrl = LAN
        host.secrets.clear()
        net.on("POST", "/api/token", ok(org.json.JSONObject(String(fixture("token.json"))).put("refresh_token", "refresh-new")))
        net.on("GET", "/v1/me", ok("me.json"))
        assertEquals("spotify.error.wrong_address", spotify.phoneInput("callback", "https://example.com/"))
        val state = state()
        // As copied on a phone: no scheme, wrapped in two, with spaces around.
        assertNull(spotify.phoneInput("callback", "  127.0.0.1:8765/callback/spotify?code=code-\n test&state=$state \n"))
        assertEquals("refresh-new", host.secret("spotify.refresh"))
        assertTrue(spotify.status().ready)
        val grant = net.calls("POST", "/api/token").single().body.orEmpty()
        assertTrue("the code exchanged", grant.contains("grant_type=authorization_code") && grant.contains("code=code-test"))
        assertTrue("the login's redirect URI", grant.contains("redirect_uri=" + java.net.URLEncoder.encode(LOOPBACK, "UTF-8")))
        assertEquals("one attempt per state", "spotify.callback.expired", spotify.phoneInput("callback", "$LOOPBACK?code=code-test&state=$state"))
    }

    @Test
    fun pastedAddressesInPlainWords() {
        host.baseUrl = LAN
        host.secrets.clear()
        fun why(pasted: String) = SpotifyPlugin.parseReturn(pasted, LOOPBACK).problem
        assertEquals("garbage", "spotify.error.wrong_address", why("hello"))
        assertEquals("nothing", "spotify.error.wrong_address", why(""))
        assertEquals("a code without its state", "spotify.error.wrong_address", why("$LOOPBACK?code=abc"))
        assertEquals("a state without its code", "spotify.error.no_code", why("$LOOPBACK?state=abc"))
        assertEquals("an empty code", "spotify.error.no_code", why("$LOOPBACK?code=&state=abc"))
        // Spotify's error page for a wrong redirect URI or client id stays on its authorize address.
        assertEquals("spotify.error.spotify_page", why("https://accounts.spotify.com/authorize?response_type=code&client_id=x&redirect_uri=" +
            java.net.URLEncoder.encode("https://192.168.1.50:8765/callback/spotify", "UTF-8") + "&state=s1"))
        assertEquals("spotify.error.spotify_page", why("accounts.spotify.com/de/login?continue=https%3A%2F%2Faccounts.spotify.com%2Fauthorize%3Fstate%3Ds1"))
        val q = SpotifyPlugin.parseReturn("„$LOOPBACK?code=a%2Bb&state=s1#_=_“", LOOPBACK)
        assertNull("quotes around it, a fragment after it", q.problem)
        assertEquals("a+b", q.params["code"])
        assertEquals("s1", q.params["state"])
        assertEquals("only the query", "c1", SpotifyPlugin.parseReturn("code=c1&state=s1", LOOPBACK).params["code"])
        // Through the plugin: Spotify's answers in the person's words.
        val state = state()
        assertEquals("„Abbrechen“ at Spotify", "spotify.callback.cancelled", spotify.phoneInput("callback", "$LOOPBACK?error=access_denied&state=$state"))
        assertEquals("that attempt is over", "spotify.callback.expired", spotify.phoneInput("callback", "$LOOPBACK?code=c1&state=$state"))
        assertEquals("spotify.callback.denied", spotify.phoneInput("callback", "$LOOPBACK?error=server_error&state=${state()}"))
        assertEquals("a state Navi did not hand out", "spotify.callback.expired", spotify.phoneInput("callback", "$LOOPBACK?code=c1&state=from-yesterday"))
        net.on("POST", "/api/token", Reply(400, """{"error":"invalid_grant"}""".toByteArray()))
        assertEquals("a code Spotify no longer takes", "spotify.callback.code_used", spotify.phoneInput("callback", "$LOOPBACK?code=old&state=${state()}"))
        net.on("POST", "/api/token", status(500))
        assertEquals("spotify.callback.failed", spotify.phoneInput("callback", "$LOOPBACK?code=c2&state=${state()}"))
        assertFalse("nothing stored", spotify.status().ready)
        assertEquals("", host.secret("spotify.refresh"))
    }

    @Test
    fun theTvFollowsThePhone() {
        host.baseUrl = LAN
        host.secrets.clear()
        host.settings("spotify").remove("clientId")
        val ui = FlowUi()
        val run = Thread { spotify.setup().run(ui) }.apply { start() }
        ui.until(1)
        assertEquals("spotify.setup.title", ui.shows[0].first)
        assertEquals("the steps in short", "spotify.step · spotify.step · spotify.step · spotify.step", ui.shows[0].third)
        assertEquals("the QR code to Spotify's part of the phone page", listOf(host.phoneSetupUrl("spotify")), ui.links.toList())
        host.settings("spotify").put("clientId", "test-client")
        ui.until(2)
        assertEquals("client id saved: sign in now", "spotify.setup.title_login", ui.shows[1].first)
        assertEquals("the QR code stays", 2, ui.links.size)
        host.settings("spotify").put("user", "Test Person")
        host.secrets["spotify.refresh"] = "refresh-new"
        run.join(5000)
        assertEquals("signed in: done with the account", Triple("spotify.setup.done", "✓", "spotify.phone.signed_in_as"), ui.shows.last())
    }

    /** The state of the phone page's login link (a fresh one per page). */
    private fun state(): String {
        val link = spotify.phoneSteps().filterIsInstance<PhoneStep.Link>().last { it.url.contains("state=") }
        return link.url.substringAfter("state=").substringBefore('&')
    }

    /** The TV's side of a setup flow: what it shows and links. */
    private class FlowUi : ch.pburkhalter.navitv.core.SetupUi {
        val shows = java.util.Collections.synchronizedList(ArrayList<Triple<String, String?, String>>())
        val links = java.util.Collections.synchronizedList(ArrayList<String>())
        override fun show(status: String, code: String?, hint: String) { shows += Triple(status, code, hint) }
        override fun link(url: String, caption: String) { links += url }
        override fun ask(prompt: String, numeric: Boolean): String? = null
        override fun choose(prompt: String, options: List<String>) = -1
        override val cancelled get() = false
        fun until(n: Int) { val end = System.currentTimeMillis() + 5000; while (shows.size < n && System.currentTimeMillis() < end) Thread.sleep(20) }
    }

    // ---- login state, ids, JSON null --------------------------------------------------------------------------------

    @Test
    fun aRefusedRefreshTokenSaysExpiredUntilTheNextLogin() {
        net.on("POST", "/api/token", Reply(400, """{"error":"invalid_grant"}""".toByteArray()))
        try { spotify.albums(); fail("expected AuthExpired") } catch (e: AuthExpired) {}
        assertFalse(spotify.status().ready)
        assertEquals("spotify.status.login_expired", spotify.status().text)
        net.on("POST", "/api/token", ok(org.json.JSONObject(String(fixture("token.json"))).put("refresh_token", "refresh-new")))
        net.on("GET", "/v1/me", ok("me.json"))
        assertEquals("spotify.callback.done", logIn())
        assertTrue(spotify.status().ready)
    }

    @Test
    fun aLoginRefusedWithAFreshTokenNeedsANewOne() {
        net.on("GET", "/v1/me/player", status(401))
        try { spotify.nowPlaying(); fail("expected AuthExpired") } catch (e: AuthExpired) {}
        assertEquals("spotify.status.login_expired", spotify.status().text)
        assertEquals("the refresh token stays (the phone page offers a new login)", "refresh-test", host.secret("spotify.refresh"))
    }

    @Test
    fun aJsonNullRefreshTokenIsNotStored() {
        net.on("POST", "/api/token", ok(org.json.JSONObject(String(fixture("token.json"))).put("refresh_token", org.json.JSONObject.NULL)))
        net.on("GET", "/v1/me/player", NO_CONTENT)
        spotify.nowPlaying()
        assertEquals("refresh-test", host.secret("spotify.refresh"))
    }

    @Test
    fun devicesWithoutAnIdAreLeftOut() {
        val devices = org.json.JSONArray()
            .put(org.json.JSONObject().put("id", "dev-box").put("name", "Box").put("type", "TV").put("is_active", true).put("volume_percent", 40))
            .put(org.json.JSONObject().put("id", org.json.JSONObject.NULL).put("name", "Restricted").put("type", "Speaker").put("is_active", false)
                .put("volume_percent", org.json.JSONObject.NULL))
        net.on("GET", "/v1/me/player/devices", ok(org.json.JSONObject().put("devices", devices)))
        val list = spotify.devices()
        assertEquals(listOf("dev-box"), list.map { it.id })
        assertEquals(40, list[0].volume)
    }

    private fun devicesReply(vararg d: Triple<String, String, String>) = ok(org.json.JSONObject().put("devices",
        org.json.JSONArray().also { a -> d.forEach { (id, name, type) -> a.put(org.json.JSONObject().put("id", id).put("name", name).put("type", type).put("is_active", false)) } }))

    @Test
    fun theRunningBoxAppIsFoundByTheBoxsNameAndRemembered() {
        // Owner 2026-11-25: the app ran as "TV-Box 1" (the box's name), Navi had no id for it and opened the app.
        spotify.boxName = { "TV-Box 1" }
        net.on("GET", "/v1/me/player/devices", devicesReply(Triple("phone-1", "Phone", "Smartphone"), Triple("box-new", "TV-Box 1", "TV")))
        net.on("PUT", "/v1/me/player/play", NO_CONTENT)
        spotify.play(item("spotify:album:alb1", MusicKind.ALBUM))
        assertTrue(net.calls("PUT", "/v1/me/player/play").single().url.endsWith("device_id=box-new"))
        assertEquals("box-new", host.settings("spotify").optString("boxDevice"))
        assertEquals("TV-Box 1", host.settings("spotify").optString("boxDeviceName"))
    }

    @Test
    fun aNewIdUnderTheRememberedNameIsTheBox() {
        spotify.boxName = { null }
        host.settings("spotify").put("boxDevice", "box-old").put("boxDeviceName", "Wohnzimmer TV")
        net.on("GET", "/v1/me/player/devices", devicesReply(Triple("tv-other", "Samsung Q60R", "TV"), Triple("box-2", "Wohnzimmer TV", "TV")))
        net.on("PUT", "/v1/me/player/play", NO_CONTENT)
        spotify.play(item("spotify:album:alb1", MusicKind.ALBUM))
        assertTrue(net.calls("PUT", "/v1/me/player/play").single().url.endsWith("device_id=box-2"))
        assertEquals("box-2", host.settings("spotify").optString("boxDevice"))
    }

    @Test
    fun idsThatCouldChangeAPathAskNothing() {
        for (uri in listOf("spotify:album:../me", "spotify:playlist:a/b", "spotify:album:x?y=1")) {
            try { spotify.tracks(item(uri, MusicKind.ALBUM)); fail("accepted $uri") } catch (e: IllegalArgumentException) {}
        }
        try { spotify.artist(item("spotify:artist:a%2Fb", MusicKind.ARTIST)); fail("accepted a bad artist") } catch (e: IllegalArgumentException) {}
        assertTrue(net.api.isEmpty())
    }

    private companion object {
        /** A box in the home (the API's own address) and the redirect it gets. */
        const val LAN = "https://192.168.1.50:8765"
        const val LOOPBACK = "http://127.0.0.1:8765/callback/spotify"
    }

    private fun expectRateLimited(block: () -> Unit) {
        try {
            block()
            fail("expected a rate limit")
        } catch (e: IOException) {
            assertEquals("spotify.error.rate_limited", e.message)
        }
    }
}
