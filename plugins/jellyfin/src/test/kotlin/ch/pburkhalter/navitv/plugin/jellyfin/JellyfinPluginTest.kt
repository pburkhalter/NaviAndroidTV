package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.SetupUi
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Whole calls against recorded answers: which requests, how many, and what comes out. */
class JellyfinPluginTest {
    private val movie = "a0000000000000000000000000000001"
    private val series = "b0000000000000000000000000000001"
    private val episode = "d0000000000000000000000000000102"

    @Test fun everyRequestCarriesTheTokenHeader() {
        val server = FakeServer().on("GET", "/Items", "items_movies.json")
        plugin(server).items(MediaQuery(MediaKind.MOVIE))
        val auth = server.requests.single().headers["Authorization"]!!
        assertTrue(auth.startsWith("MediaBrowser Client=\"Navi\""))
        assertTrue(auth.contains("DeviceId=\"$DEVICE\""))
        assertTrue(auth.endsWith("Token=\"$TOKEN\""))
        assertFalse(server.requests.single().url.contains(TOKEN))
    }

    @Test fun itemsIsOneRequest() {
        val server = FakeServer().on("GET", "/Items", "items_movies.json")
        val page = plugin(server).items(MediaQuery(MediaKind.MOVIE, MediaSort.RATING, start = 60, limit = 2))
        assertEquals(1, server.requests.size)
        assertEquals(142, page.total)
        assertEquals("CommunityRating,SortName", server.requests[0].params["sortBy"])
        assertTrue(server.requests[0].url.startsWith("$BASE/Items?userId=$USER&"))
    }

    @Test fun genresAreTwoRequests() {
        // Both requests go to /Items and /Genres; the sample is told apart by its imageTypes filter.
        val server = FakeServer().on("GET", "/Genres", "genres.json").on("GET", "/Items", "genre_sample.json")
        val g = plugin(server).genres(MediaKind.MOVIE)
        assertEquals(2, server.requests.size)
        assertEquals("Backdrop", server.only("GET", "/Items").params["imageTypes"])
        assertEquals(4, g.size)
        assertTrue(g[0].image!!.contains("tag=b0001"))
    }

    @Test fun genresSurviveFailedPictures() {
        // The picture sample (/Items) fails; /Genres answered, so the genres still show, without pictures.
        val server = FakeServer().on("GET", "/Genres", "genres.json")
        val g = plugin(server).genres(MediaKind.MOVIE)
        assertEquals(4, g.size)
        assertTrue(g.all { it.image == null })
    }

    @Test fun movieDetailsAskItemSimilarAndTheCollections() {
        val server = FakeServer().on("GET", "/Items", "details_movie.json").on("GET", "/Items/$movie/Similar", "similar.json")
            .onParam("GET", "/Items", "includeItemTypes", "BoxSet", "empty.json")
        val d = plugin(server).details(movie)!!
        assertEquals(3, server.requests.size)
        assertEquals(movie, server.requests.single { it.path == "/Items" && it.params["ids"] != null }.params["ids"])
        assertNull(d.collection)
        assertEquals(listOf("Drama", "Abenteuer"), d.genres)
        assertEquals(2, d.similar.size)
        assertTrue(d.seasons.isEmpty())
    }

    @Test fun seriesDetailsAddSeasonsAndTheNextUnairedEpisode() {
        val server = FakeServer().on("GET", "/Items", "details_series.json").onParam("GET", "/Items", "isUnaired", "true", "upcoming.json")
            .on("GET", "/Items/$series/Similar", "similar.json").on("GET", "/Shows/$series/Seasons", "seasons.json")
        val d = plugin(server).details(series)!!
        assertEquals(4, server.requests.size)
        assertEquals(MediaKind.SERIES, d.item.kind)
        assertEquals(listOf(1, 2, 3), d.seasons.map { it.number })
        val u = d.upcoming!!
        assertEquals(3, u.seasonNumber)
        assertEquals(1, u.episodeNumber)
        assertEquals(java.time.Instant.parse("2027-01-14T00:00:00Z").toEpochMilli(), u.premiereAt)
        // No trailers on the item: none asked.
        assertTrue(server.requests.none { it.path.endsWith("/LocalTrailers") })
        assertTrue(d.trailers.isEmpty())
    }

    @Test fun seriesDetailsSurviveAFailedUpcoming() {
        val server = FakeServer().on("GET", "/Items", "details_series.json").onParam("GET", "/Items", "isUnaired", "true", null, code = 500)
            .on("GET", "/Items/$series/Similar", "similar.json").on("GET", "/Shows/$series/Seasons", "seasons.json")
        val d = plugin(server).details(series)!!
        assertNull(d.upcoming)
        assertEquals(3, d.seasons.size)
    }

    @Test fun trailersOnlyWhenTheItemHasSome() {
        val item = JSONObject(fixture("details_movie.json"))
        item.getJSONArray("Items").getJSONObject(0).put("LocalTrailerCount", 1)
        val trailer = JSONArray().put(JSONObject().put("Id", "a0000000000000000000000000000009").put("Name", "Trailer").put("Type", "Trailer"))
        val server = FakeServer().onBody("GET", "/Items", item.toString()).on("GET", "/Items/$movie/Similar", "similar.json")
            .onBody("GET", "/Items/$movie/LocalTrailers", trailer.toString())
        val d = plugin(server).details(movie)!!
        assertEquals(1, d.item.trailerCount)
        assertEquals(listOf("a0000000000000000000000000000009"), d.trailers.map { it.id })
    }

    @Test fun playedIsOneCallForAnyItem() {
        val server = FakeServer().on("POST", "/UserPlayedItems/$series", null).on("DELETE", "/UserPlayedItems/$series", null)
        val p = plugin(server)
        p.setPlayed(series, true)
        p.setPlayed(series, false)
        assertEquals(listOf("POST", "DELETE"), server.requests.map { it.method })
        assertTrue(server.requests.all { it.params["userId"] == USER })
    }

    @Test fun resetProgressForgetsOnlyThePosition() {
        val server = FakeServer().on("POST", "/UserItems/$movie/UserData", null)
        plugin(server).resetProgress(movie)
        val r = server.only("POST", "/UserItems/$movie/UserData")
        assertEquals(USER, r.params["userId"])
        assertEquals(0, r.json.getLong("PlaybackPositionTicks"))
        assertEquals(1, r.json.length())
    }

    @Test fun hiddenSeriesLeaveNextUpUntilAnotherEpisodeIsNext() {
        val host = FakeHost()
        val server = FakeServer().on("GET", "/Shows/NextUp", "next_episode.json")
        val p = plugin(server, host)
        val all = p.nextUpList(100)
        assertEquals("100", server.requests.single().params["limit"])
        val shown = all.first()
        p.hideNextUp(shown.seriesId!!, shown.id)
        assertTrue(p.nextUpList(100).none { it.id == shown.id })
        assertEquals(shown.id, host.config.getJSONObject("nextUpHidden").getString(shown.seriesId!!))
        // Another episode is next now: the series is back and its entry gone.
        host.config.getJSONObject("nextUpHidden").put(shown.seriesId!!, episode.replace('2', '9'))
        assertEquals(all.map { it.id }, p.nextUpList(100).map { it.id })
        assertFalse(host.config.getJSONObject("nextUpHidden").has(shown.seriesId!!))
    }

    @Test fun hideNextUpRefusesForeignIds() {
        val host = FakeHost()
        try { plugin(FakeServer(), host).hideNextUp("../x", episode); fail() } catch (e: IllegalArgumentException) {}
        assertFalse(host.config.has("nextUpHidden"))
    }

    @Test fun detailsSurviveAFailedSimilar() {
        val server = FakeServer().on("GET", "/Items", "details_movie.json").on("GET", "/Items/$movie/Similar", null, code = 500)
            .onParam("GET", "/Items", "includeItemTypes", "BoxSet", "empty.json")
        val d = plugin(server).details(movie)!!
        assertTrue(d.similar.isEmpty())
    }

    @Test fun unknownDetails() {
        val server = FakeServer().on("GET", "/Items", "empty.json")
        assertNull(plugin(server).details("ffffffffffffffffffffffffffffffff"))
    }

    @Test fun idsThatAreNoJellyfinIdsAskNothing() {
        val server = FakeServer().on("GET", "/Items", "empty.json")
        val p = plugin(server)
        for (bad in listOf("x", "../Users", "A0000000000000000000000000000001", "a0000000000000000000000000000001/Similar")) {
            for (call in listOf<() -> Unit>({ p.details(bad) }, { p.seasons(bad) }, { p.episodes(series, bad) },
                { p.setFavorite(bad, true) }, { p.playback(bad, boxDevice) })) {
                try { call(); fail("accepted $bad") } catch (e: IllegalArgumentException) {}
            }
        }
        assertTrue(server.requests.isEmpty())
    }

    @Test fun aRefusedTokenNeedsALogin() {
        val host = FakeHost()
        val p = plugin(FakeServer().on("POST", "/UserFavoriteItems/$movie", null, code = 401), host)
        assertTrue(p.status().ready)
        try { p.setFavorite(movie, true); fail("expected AuthExpired") } catch (e: AuthExpired) {}
        assertFalse(p.status().ready)
        assertEquals(t("jellyfin.status.login_expired"), p.status().text)
        host.setSecret("jellyfin.token", "a-new-token")
        assertTrue("a new token is a new login", p.status().ready)
    }

    @Test fun withoutAnAddressNothingIsAskedAndNoneIsMadeUp() {
        val server = FakeServer()
        val host = FakeHost().apply { config.remove("url") }
        val p = plugin(server, host)
        assertFalse("no default address is written", host.config.has("url"))
        assertFalse(p.status().ready)
        assertEquals(t("jellyfin.status.no_address"), p.status().text)
        val shown = ArrayList<String>()
        p.setup().run(object : SetupUi {
            override fun show(status: String, code: String?, hint: String) { shown += status }
            override fun ask(prompt: String, numeric: Boolean): String? = null
            override fun choose(prompt: String, options: List<String>) = -1
            override val cancelled = false
        })
        assertEquals(listOf(t("jellyfin.setup.no_address")), shown)
        assertTrue("Quick Connect is not started without an address", server.requests.isEmpty())
    }

    @Test fun aStoredAddressStays() {
        val host = FakeHost()
        assertTrue(plugin(FakeServer(), host).status().ready)
        assertEquals("$BASE/", host.config.getString("url"))
        assertEquals(0, host.saves)
    }

    @Test fun episodesSeasonsNextUp() {
        val server = FakeServer().on("GET", "/Shows/$series/Episodes", "episodes.json")
            .on("GET", "/Shows/$series/Seasons", "seasons.json").on("GET", "/Shows/NextUp", "next_episode.json")
        val p = plugin(server)
        val eps = p.episodes(series, "c0000000000000000000000000000001")
        assertEquals(3, eps.size)
        assertEquals(MediaKind.EPISODE, eps[0].kind)
        assertEquals(3, p.seasons(series).size)
        val next = p.nextUp(series)!!
        assertEquals(episode, next.id)
        assertEquals(series, server.only("GET", "/Shows/NextUp").params["seriesId"])
    }

    @Test fun startedSeriesAreThoseWithANextEpisode() {
        // "Angefangen" for series: Next Up names them (one id per series), then one page of exactly those.
        val server = FakeServer().on("GET", "/Shows/NextUp", "nextup_series.json").on("GET", "/Items", "items_series_cards.json")
        val page = plugin(server).items(MediaQuery(MediaKind.SERIES, MediaSort.ADDED, resumable = true, limit = 30))
        assertEquals(2, server.requests.size)
        assertEquals("$series,b0000000000000000000000000000003", server.only("GET", "/Items").params["ids"])
        assertNull(server.only("GET", "/Items").params["filters"])
        assertEquals(22, page.total)
        // Movies filter on the server directly.
        val movies = FakeServer().on("GET", "/Items", "items_movies.json")
        plugin(movies).items(MediaQuery(MediaKind.MOVIE, resumable = true))
        assertEquals("IsResumable", movies.requests.single().params["filters"])
    }

    @Test fun noSeriesStartedIsAnEmptyPage() {
        val server = FakeServer().on("GET", "/Shows/NextUp", "empty.json")
        val page = plugin(server).items(MediaQuery(MediaKind.SERIES, resumable = true))
        assertEquals(1, server.requests.size)
        assertEquals(0, page.total)
    }

    @Test fun yearsFromTheLegacyFiltersPerLibrary() {
        // 12.4 answers no years without a library: the filters of each movie library (two here), merged newest first.
        val server = FakeServer().on("GET", "/UserViews", "views.json")
        val p = plugin(server)
        p.transport = { m, url, h, b, t ->
            if (!url.contains("/Items/Filters")) server.transport(m, url, h, b, t) else {
                server.requests += Req(m, url, h, null)
                val years = if (url.contains("parentId=f0000000000000000000000000000004")) "[2025, 2021]" else "[2019, 2024, 0, 2021, 2024]"
                Http.Response(200, """{"Genres":[],"Years":$years}""".toByteArray())
            }
        }
        assertEquals(listOf(2025, 2024, 2021, 2019), p.years(MediaKind.MOVIE))
        // The libraries first, then their filters (side by side).
        assertEquals("/UserViews", server.requests.first().path)
        assertEquals(3, server.requests.size)
        val asked = server.requests.filter { it.path == "/Items/Filters" }
        assertEquals(setOf("f0000000000000000000000000000001", "f0000000000000000000000000000004"), asked.map { it.params["parentId"] }.toSet())
        assertTrue(asked.all { it.params["includeItemTypes"] == "Movie" })
        // Series: the one shows library.
        server.requests.clear()
        p.years(MediaKind.SERIES)
        assertEquals("f0000000000000000000000000000002", server.only("GET", "/Items/Filters").params["parentId"])
        assertEquals("Series", server.only("GET", "/Items/Filters").params["includeItemTypes"])
    }

    @Test fun yearsWithoutALibraryOfTheKindAskTheWholeServer() {
        val server = FakeServer().on("GET", "/UserViews", "empty.json").on("GET", "/Items/Filters", "filters_legacy.json")
        assertEquals(listOf(2024, 2021, 2019), plugin(server).years(MediaKind.MOVIE))
        assertEquals(listOf("/UserViews", "/Items/Filters"), server.requests.map { it.path })
        assertNull(server.only("GET", "/Items/Filters").params["parentId"])
    }

    @Test fun favorite() {
        val server = FakeServer().on("POST", "/UserFavoriteItems/$movie", null).on("DELETE", "/UserFavoriteItems/$movie", null)
        val p = plugin(server)
        p.setFavorite(movie, true)
        p.setFavorite(movie, false)
        assertEquals(listOf("POST", "DELETE"), server.requests.map { it.method })
        assertTrue(server.requests.all { it.params["userId"] == USER })
    }

    @Test(expected = IOException::class)
    fun failuresThrow() {
        plugin(FakeServer().on("POST", "/UserFavoriteItems/$movie", null, code = 401)).setFavorite(movie, true)
    }

    @Test fun playbackResumesFromUserData() {
        val server = FakeServer().on("GET", "/Items", "items_movies.json")
            .on("POST", "/Items/$movie/PlaybackInfo", "playbackinfo_directplay.json")
            .on("GET", "/MediaSegments/$movie", null, code = 404)
        val s = plugin(server).playback(movie, boxDevice)!!
        // Item, segments, PlaybackInfo; no next episode for a movie.
        assertEquals(3, server.requests.size)
        val body = server.only("POST", "/Items/$movie/PlaybackInfo").json
        assertEquals(23_400_000_000L, body.getLong("StartTimeTicks"))
        assertEquals(USER, body.getString("UserId"))
        assertEquals("ts", body.getJSONObject("DeviceProfile").getJSONArray("TranscodingProfiles").getJSONObject(0).getString("Container"))
        // Only the chapters (the player's Kapitel) and the previews' tiles (G3), no overview or genres.
        assertEquals("Chapters,Trickplay", server.only("GET", "/Items").params["fields"])
        assertEquals(PlayMethod.DIRECT_PLAY, s.method)
        assertEquals(2_340_000L, s.startMs)
        assertTrue(s.headers["Authorization"]!!.contains("Token=\"$TOKEN\""))
        assertFalse(s.url.contains(TOKEN))
        assertTrue(s.segments.isEmpty())
        assertNull(s.next)
    }

    @Test fun aKnownStartDoesNotWaitForTheItem() {
        val server = FakeServer().on("GET", "/Items", "items_movies.json")
            .on("POST", "/Items/$movie/PlaybackInfo", "playbackinfo_directplay.json")
            .on("GET", "/MediaSegments/$movie", null, code = 404)
        val s = plugin(server).playback(movie, boxDevice, startMs = 60_000)!!
        assertEquals(600_000_000L, server.only("POST", "/Items/$movie/PlaybackInfo").json.getLong("StartTimeTicks"))
        assertEquals(60_000L, s.startMs)
        assertEquals("the title still comes from the item", 3, server.requests.size)
        assertTrue(s.title.isNotEmpty())
    }

    @Test fun playbackOfAnEpisode() {
        val server = FakeServer().on("GET", "/Items", "next_episode.json")
            .on("POST", "/Items/$episode/PlaybackInfo", "playbackinfo_transcode.json")
            .on("GET", "/MediaSegments/$episode", "segments.json")
            .on("GET", "/Shows/$series/Episodes", "next_episode.json")
        val host = FakeHost().apply { config.put("hlsVideoCodecs", "h264, HEVC") }
        val s = plugin(server, host).playback(episode, boxDevice, startMs = 0, audioIndex = 1, subtitleIndex = 2)!!
        assertEquals(4, server.requests.size)
        val body = server.only("POST", "/Items/$episode/PlaybackInfo").json
        assertEquals(0L, body.getLong("StartTimeTicks"))
        assertEquals(1, body.getInt("AudioStreamIndex"))
        assertEquals(2, body.getInt("SubtitleStreamIndex"))
        assertEquals("h264,hevc", body.getJSONObject("DeviceProfile").getJSONArray("TranscodingProfiles").getJSONObject(0).getString("VideoCodec"))
        assertEquals(episode, server.only("GET", "/Shows/$series/Episodes").params["startItemId"])
        assertEquals(PlayMethod.TRANSCODE, s.method)
        assertEquals(listOf("intro", "outro"), s.segments.map { it.kind })
        assertEquals("d0000000000000000000000000000201", s.next!!.id)
        assertEquals(0L, s.startMs)
    }

    @Test fun canStreamOnceLoggedIn() {
        assertTrue(plugin(FakeServer()).canStream)
        assertFalse(plugin(FakeServer(), FakeHost(mutableMapOf())).canStream)
    }

    @Test fun aPictureDefaultSubtitleIsSwappedForItsTextTwin() {
        val info = org.json.JSONObject(fixture("playbackinfo_directplay.json"))
        val ms = info.getJSONArray("MediaSources").getJSONObject(0)
        ms.put("DefaultSubtitleStreamIndex", 4)
        ms.getJSONArray("MediaStreams").getJSONObject(3).put("Language", "eng")
        val server = FakeServer().on("GET", "/Items", "items_movies.json").onBody("POST", "/Items/$movie/PlaybackInfo", info.toString())
        val s = plugin(server).playback(movie, boxDevice)!!
        val asked = server.requests.filter { it.path == "/Items/$movie/PlaybackInfo" }.map { it.json }
        assertEquals(2, asked.size)
        assertFalse(asked[0].has("SubtitleStreamIndex"))
        assertEquals(3, asked[1].getInt("SubtitleStreamIndex"))
        assertEquals(3, s.subtitleIndex)
        assertTrue(3 in s.subtitles)
    }

    @Test fun aChosenSubtitleIsNeverSwapped() {
        val info = org.json.JSONObject(fixture("playbackinfo_directplay.json"))
        info.getJSONArray("MediaSources").getJSONObject(0).put("DefaultSubtitleStreamIndex", 4)
            .getJSONArray("MediaStreams").getJSONObject(3).put("Language", "eng")
        val server = FakeServer().on("GET", "/Items", "items_movies.json").onBody("POST", "/Items/$movie/PlaybackInfo", info.toString())
        val s = plugin(server).playback(movie, boxDevice, subtitleIndex = 4)!!
        assertEquals(1, server.requests.count { it.path == "/Items/$movie/PlaybackInfo" })
        assertEquals(4, s.subtitleIndex)
    }

    @Test fun aFallbackAsksForTheServersStreamAtTheSamePlace() {
        // What the player sends after a direct play that did not play: its position and tracks, direct play off.
        val server = FakeServer().on("GET", "/Items", "next_episode.json")
            .on("POST", "/Items/$episode/PlaybackInfo", "playbackinfo_transcode.json")
            .on("GET", "/MediaSegments/$episode", "segments.json")
            .on("GET", "/Shows/$series/Episodes", "next_episode.json")
        val s = plugin(server).playback(episode, boxDevice, startMs = 734_400, audioIndex = 1, subtitleIndex = 2,
            fallback = PlaybackFallback.REMUX)!!
        val body = server.only("POST", "/Items/$episode/PlaybackInfo").json
        assertFalse(body.getBoolean("EnableDirectPlay"))
        assertFalse(body.getBoolean("EnableDirectStream"))
        assertTrue(body.getBoolean("AllowAudioStreamCopy"))
        assertEquals(7_344_000_000L, body.getLong("StartTimeTicks"))
        assertEquals(1, body.getInt("AudioStreamIndex"))
        assertEquals(2, body.getInt("SubtitleStreamIndex"))
        assertEquals(PlayMethod.TRANSCODE, s.method)
        assertEquals(734_400L, s.startMs)
        // The last step: nothing copied.
        server.requests.clear()
        val encoded = plugin(server).playback(episode, boxDevice, startMs = 734_400, audioIndex = 1, subtitleIndex = 2,
            fallback = PlaybackFallback.TRANSCODE)!!
        assertFalse(server.only("POST", "/Items/$episode/PlaybackInfo").json.getBoolean("AllowVideoStreamCopy"))
        assertTrue(encoded.url.contains("allowVideoStreamCopy=false"))
    }

    @Test fun playbackWithoutStream() {
        val server = FakeServer().on("GET", "/Items", "items_movies.json")
            .on("POST", "/Items/$movie/PlaybackInfo", "playbackinfo_error.json")
        assertNull(plugin(server).playback(movie, boxDevice))
    }

    @Test fun reportsGoToTheSessionsApi() {
        val server = FakeServer().on("GET", "/Items", "items_movies.json")
            .on("POST", "/Items/$movie/PlaybackInfo", "playbackinfo_directplay.json")
            .on("POST", "/Sessions/Playing", null, code = 204).on("POST", "/Sessions/Playing/Progress", null, code = 204)
        val p = plugin(server)
        val s = p.playback(movie, boxDevice, startMs = 0)!!
        server.requests.clear()
        p.report(PlaybackReport(PlaybackEvent.START, s, 0, false))
        p.report(PlaybackReport(PlaybackEvent.PROGRESS, s, 10_000, false))
        // Stopped answers 404 here: a failed report is logged, never thrown into the player.
        p.report(PlaybackReport(PlaybackEvent.STOP, s, 20_000, false))
        assertEquals(listOf("/Sessions/Playing", "/Sessions/Playing/Progress", "/Sessions/Playing/Stopped"), server.requests.map { it.path })
        assertEquals(200_000_000L, server.requests[2].json.getLong("PositionTicks"))
    }

    @Test fun seriesTakeTheirEpisodesLastPlayedDate() {
        // A series' own user data has no date: the episodes played last tell it (one request more, only when asked).
        val server = FakeServer().on("GET", "/Items", "items_series_cards.json")
        val played = """{"Items":[
            {"Id":"d01","Name":"x","Type":"Episode","SeriesId":"$series","UserData":{"LastPlayedDate":"2026-11-23T20:15:00.0000000Z","Played":true}},
            {"Id":"d02","Name":"y","Type":"Episode","SeriesId":"$series","UserData":{"LastPlayedDate":"2026-11-20T10:00:00.0000000Z"}},
            {"Id":"d03","Name":"z","Type":"Episode","SeriesId":"b0000000000000000000000000000009","UserData":{}}]}"""
        val p = plugin(server)
        var playedCode = 200
        p.transport = { m, url, h, b, t ->
            if (url.contains("sortBy=DatePlayed")) {
                server.requests += Req(m, url, h, null)
                Http.Response(playedCode, played.toByteArray())
            } else server.transport(m, url, h, b, t)
        }
        val page = p.items(MediaQuery(MediaKind.SERIES, facts = setOf(MediaFact.OVERVIEW, MediaFact.LAST_PLAYED)))
        assertEquals(2, server.requests.size)
        assertEquals("Episode", server.requests[1].params["includeItemTypes"])
        assertEquals(java.time.Instant.parse("2026-11-23T20:15:00Z").toEpochMilli(), page.items[0].lastPlayedAt)
        assertEquals("the rest of the item stays", "Leuchtfeuer", page.items[0].title)
        assertEquals(6, page.items[0].unplayedCount)
        assertEquals(0L, page.items[1].lastPlayedAt)
        assertEquals(22, page.total)
        // Not asked for: one request, as before; the dates failing: the page without them.
        server.requests.clear()
        p.items(MediaQuery(MediaKind.SERIES))
        assertEquals(1, server.requests.size)
        playedCode = 500
        assertEquals(0L, p.items(MediaQuery(MediaKind.SERIES, facts = setOf(MediaFact.LAST_PLAYED))).items[0].lastPlayedAt)
    }

    @Test fun lastFinishedSeriesIsTheSeriesOfTheEpisodeFinishedLast() {
        val server = FakeServer().onParam("GET", "/Items", "includeItemTypes", "Episode", "next_episode.json")
            .onParam("GET", "/Items", "ids", series, "details_series.json")
        val s = plugin(server).lastFinished(MediaKind.SERIES)!!
        assertEquals(series, s.id)
        assertEquals(2, server.requests.size)
        assertEquals("IsPlayed", server.requests[0].params["filters"])
    }

    @Test fun aMoviesCollectionFromTheCollectionsChildren() {
        val boxSets = JSONObject().put("Items", JSONArray().put(JSONObject().put("Id", "e0000000000000000000000000000099").put("Name", "Die Reihe").put("Type", "BoxSet")))
        val children = JSONObject().put("Items", JSONArray()
            .put(JSONObject().put("Id", "a0000000000000000000000000000007").put("Name", "Teil 1").put("Type", "Movie"))
            .put(JSONObject().put("Id", movie).put("Name", "Teil 2").put("Type", "Movie")))
        val server = FakeServer().on("GET", "/Items", "details_movie.json").on("GET", "/Items/$movie/Similar", "similar.json")
            .onParam("GET", "/Items", "includeItemTypes", "BoxSet", null).also { it.onBodyParam("GET", "/Items", "includeItemTypes", "BoxSet", boxSets.toString()) }
            .also { it.onBodyParam("GET", "/Items", "parentId", "e0000000000000000000000000000099", children.toString()) }
        val p = plugin(server)
        val c = p.details(movie)!!.collection!!
        assertEquals("Die Reihe", c.name)
        assertEquals(2, c.index)
        assertEquals(2, c.count)
        // Kept: the next details ask no collection again.
        val before = server.requests.count { it.params["includeItemTypes"] == "BoxSet" }
        p.details(movie)
        assertEquals(before, server.requests.count { it.params["includeItemTypes"] == "BoxSet" })
    }
}
