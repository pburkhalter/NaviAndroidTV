package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class JfApiTest {
    private val api = JfApi(USER)

    private fun req(path: String) = Req("GET", BASE + path, emptyMap(), null)

    @Test fun itemsPage() {
        val r = req(api.items(MediaQuery(MediaKind.MOVIE, MediaSort.ADDED, genre = "e01", favorites = true, start = 60, limit = 30)))
        assertEquals("/Items", r.path)
        val p = r.params
        assertEquals(USER, p["userId"])
        assertEquals("Movie", p["includeItemTypes"])
        assertEquals("true", p["recursive"])
        assertEquals("DateCreated,SortName", p["sortBy"])
        assertEquals("Descending,Ascending", p["sortOrder"])
        assertEquals("e01", p["genreIds"])
        assertEquals("IsFavorite", p["filters"])
        assertEquals("false", p["collapseBoxSetItems"])
        assertEquals("60", p["startIndex"])
        assertEquals("30", p["limit"])
        assertEquals("true", p["enableTotalRecordCount"])
        assertEquals("Overview", p["fields"])
        assertEquals("Primary,Backdrop,Thumb,Logo", p["enableImageTypes"])
        assertEquals("1", p["imageTypeLimit"])
        assertEquals("true", p["enableUserData"])
        assertFalse(r.url.contains("%2C"))
    }

    @Test fun itemsLeaveOutUnsetFilters() {
        val p = req(api.items(MediaQuery(MediaKind.SERIES))).params
        assertEquals("Series", p["includeItemTypes"])
        assertEquals("SortName", p["sortBy"])
        assertNull(p["genreIds"])
        assertNull(p["filters"])
        assertNull(p["years"])
        assertNull(p["nameLessThan"])
        assertNull(p["searchTerm"])
        assertNull(p["ids"])
        assertNull(p["isMissing"])
    }

    @Test fun sortOrders() {
        assertEquals("SeriesDatePlayed,SortName" to "Descending,Ascending", JfApi.sort(MediaSort.PLAYED, MediaKind.SERIES))
        assertEquals("DatePlayed,SortName" to "Descending,Ascending", JfApi.sort(MediaSort.PLAYED, MediaKind.MOVIE))
        assertEquals("CommunityRating,SortName" to "Descending,Ascending", JfApi.sort(MediaSort.RATING, MediaKind.MOVIE))
        assertEquals("PremiereDate,ProductionYear,SortName", JfApi.sort(MediaSort.RELEASED, MediaKind.MOVIE).first)
    }

    @Test fun reversedOrdersKeepTheNameAsAnAscendingTieBreaker() {
        assertEquals("SortName" to "Descending", JfApi.sort(MediaSort.NAME, MediaKind.MOVIE, reversed = true))
        assertEquals("DateCreated,SortName" to "Ascending,Ascending", JfApi.sort(MediaSort.ADDED, MediaKind.MOVIE, reversed = true))
        assertEquals("Ascending,Ascending,Ascending", JfApi.sort(MediaSort.RELEASED, MediaKind.SERIES, reversed = true).second)
        assertEquals("CommunityRating,SortName" to "Ascending,Ascending", JfApi.sort(MediaSort.RATING, MediaKind.SERIES, reversed = true))
    }

    @Test fun overviewQueryFiltersSortsAndAsksOnlyWhatTheViewShows() {
        // Poster view of the series, Z–A, unwatched favourites of 2021: the seasons and "Neu", the poster only.
        val q = MediaQuery(MediaKind.SERIES, MediaSort.NAME, reversed = true, unplayed = true, favorites = true, year = 2021,
            facts = setOf(MediaFact.SEASONS, MediaFact.ADDED), image = ImageKind.POSTER)
        val p = req(api.items(q)).params
        assertEquals("SortName", p["sortBy"])
        assertEquals("Descending", p["sortOrder"])
        assertEquals("IsUnplayed,IsFavorite", p["filters"])
        assertEquals("2021", p["years"])
        assertEquals("ChildCount,DateCreated", p["fields"])
        assertEquals("Primary", p["enableImageTypes"])
        // The list view: genres for its column, the landscape picture.
        val l = req(api.items(MediaQuery(MediaKind.MOVIE, facts = setOf(MediaFact.GENRES, MediaFact.ADDED), image = ImageKind.CARD, resumable = true))).params
        assertEquals("DateCreated,Genres", l["fields"])
        assertEquals("Primary,Backdrop,Thumb", l["enableImageTypes"])
        assertEquals("IsResumable", l["filters"])
        // Nothing beyond the title: no fields at all.
        assertNull(req(api.items(MediaQuery(MediaKind.MOVIE, facts = emptySet()))).params["fields"])
    }

    @Test fun theLetterJumpCountsWhatComesBefore() {
        val p = req(api.items(MediaQuery(MediaKind.MOVIE, nameLessThan = "h", limit = 0))).params
        assertEquals("h", p["nameLessThan"])
        assertEquals("0", p["limit"])
        assertEquals("true", p["enableTotalRecordCount"])
    }

    @Test fun watchedSeriesByIdsAndTheYears() {
        val n = req(api.watchingSeries())
        assertEquals("/Shows/NextUp", n.path)
        assertEquals("true", n.params["enableResumable"])
        assertEquals("false", n.params["enableRewatching"])
        assertEquals("100", n.params["limit"])
        // The series being watched by id; Jellyfin's own IsResumable (which no series passes) is left out.
        val q = MediaQuery(MediaKind.SERIES, resumable = true, unplayed = true)
        val p = req(api.items(q, listOf("b01", "b02"))).params
        assertEquals("b01,b02", p["ids"])
        assertEquals("IsUnplayed", p["filters"])
        val f = req(api.filters(MediaKind.SERIES, "f02"))
        assertEquals("/Items/Filters", f.path)
        assertEquals("Series", f.params["includeItemTypes"])
        assertEquals("f02", f.params["parentId"])
        assertEquals(USER, f.params["userId"])
        assertNull(req(api.filters(MediaKind.SERIES)).params["parentId"])
        val v = req(api.views())
        assertEquals("/UserViews", v.path)
        assertEquals(USER, v.params["userId"])
        assertEquals("false", v.params["includeExternalContent"])
        assertEquals(setOf("movies"), JfApi.collectionTypes(MediaKind.MOVIE))
        assertEquals(setOf("tvshows"), JfApi.collectionTypes(MediaKind.SERIES))
        assertEquals(setOf("movies", "tvshows"), JfApi.collectionTypes(MediaKind.OTHER))
    }

    @Test fun genresAndTheirSample() {
        val g = req(api.genres(MediaKind.SERIES))
        assertEquals("/Genres", g.path)
        assertEquals("Series", g.params["includeItemTypes"])
        assertEquals("false", g.params["enableImages"])
        val s = req(api.genreSample(MediaKind.MOVIE))
        assertEquals("/Items", s.path)
        assertEquals("Backdrop", s.params["imageTypes"])
        assertEquals("Genres", s.params["fields"])
        assertEquals("Backdrop", s.params["enableImageTypes"])
        assertEquals("false", s.params["enableUserData"])
        assertEquals("200", s.params["limit"])
    }

    @Test fun detailsSeasonsEpisodes() {
        val i = req(api.item("a01"))
        assertEquals("/Items", i.path)
        assertEquals("a01", i.params["ids"])
        assertEquals("Overview,Genres,LocalTrailerCount,People,RemoteTrailers,SpecialFeatureCount,ProviderIds", i.params["fields"])
        assertNull(req(api.item("a01", fields = null)).params["fields"])
        assertEquals("/Items/a01/Similar", req(api.similar("a01")).path)
        val se = req(api.seasons("b01"))
        assertEquals("/Shows/b01/Seasons", se.path)
        assertEquals("Overview,RecursiveItemCount", se.params["fields"])
        assertEquals("true", se.params["enableUserData"])
        assertEquals("Primary,Thumb,Backdrop", se.params["enableImageTypes"])
        assertEquals("1", se.params["imageTypeLimit"])
        val ep = req(api.episodes("b01", "c01"))
        assertEquals("/Shows/b01/Episodes", ep.path)
        assertEquals("c01", ep.params["seasonId"])
        assertEquals("false", ep.params["isMissing"])
        assertNull(req(api.episodes("b01", null)).params["seasonId"])
        val nx = req(api.nextEpisode("b01", "d02"))
        assertEquals("d02", nx.params["startItemId"])
        assertEquals("2", nx.params["limit"])
        val nu = req(api.nextUp("b01"))
        assertEquals("/Shows/NextUp", nu.path)
        assertEquals("b01", nu.params["seriesId"])
        assertEquals("1", nu.params["limit"])
    }

    @Test fun userDataAndPlayback() {
        assertEquals("/UserFavoriteItems/a01?userId=$USER", api.favorite("a01"))
        assertEquals("/UserPlayedItems/a01?userId=$USER", api.played("a01"))
        assertEquals("/UserItems/a01/UserData?userId=$USER", api.userData("a01"))
        assertEquals("/Items/a01/LocalTrailers?userId=$USER", api.localTrailers("a01"))
        assertEquals("/Items/a01/PlaybackInfo?userId=$USER", api.playbackInfo("a01"))
        assertEquals("/MediaSegments/a01", api.segments("a01"))
    }

    @Test fun itemsSearchWithTheFilters() {
        // The agents' library search: a text over movies and series, unwatched, a genre.
        val p = req(api.items(MediaQuery(MediaKind.OTHER, search = "Ärger & Co", unplayed = true, genre = "e01", limit = 10))).params
        assertEquals("Ärger & Co", p["searchTerm"])
        assertEquals("Movie,Series", p["includeItemTypes"])
        assertEquals("IsUnplayed", p["filters"])
        assertEquals("e01", p["genreIds"])
        assertEquals("10", p["limit"])
    }

    @Test fun playedEpisodesTheLatestFirstWithoutPictures() {
        val r = req(api.playedEpisodes())
        assertEquals("/Items", r.path)
        assertEquals("Episode", r.params["includeItemTypes"])
        assertEquals("DatePlayed", r.params["sortBy"])
        assertEquals("Descending", r.params["sortOrder"])
        assertEquals("200", r.params["limit"])
        assertEquals("false", r.params["enableImages"])
        assertEquals("true", r.params["enableUserData"])
        // The fact is no field of the server's.
        assertNull(JfApi.fields(setOf(MediaFact.LAST_PLAYED)))
    }

    @Test fun searchEncodesTheTerm() {
        val r = req(api.search("Ärger & Co", 5))
        assertEquals("Ärger & Co", r.params["searchTerm"])
        assertEquals("Movie,Series,Episode", r.params["includeItemTypes"])
    }

    @Test fun nextUpOfEverySeriesWithCards() {
        val r = req(api.nextUpList(100))
        assertEquals("/Shows/NextUp", r.path)
        assertEquals("100", r.params["limit"])
        assertEquals("true", r.params["enableResumable"])
        assertEquals("false", r.params["enableRewatching"])
        assertNull(r.params["seriesId"])
        assertEquals("true", r.params["enableUserData"])
        assertEquals("Primary,Backdrop,Thumb,Logo", r.params["enableImageTypes"])
    }

    @Test fun theNextUnairedEpisodeOfASeries() {
        val r = req(api.upcoming("b01"))
        assertEquals("/Items", r.path)
        assertEquals("b01", r.params["parentId"])
        assertEquals("true", r.params["recursive"])
        assertEquals("Episode", r.params["includeItemTypes"])
        assertEquals("true", r.params["isUnaired"])
        assertEquals("PremiereDate,SortName", r.params["sortBy"])
        assertEquals("Ascending,Ascending", r.params["sortOrder"])
        assertEquals("1", r.params["limit"])
        assertEquals("false", r.params["enableImages"])
    }

    @Test fun newSeriesAreThoseWithNewEpisodes() {
        assertEquals("DateLastContentAdded,SortName" to "Descending,Ascending", JfApi.sort(MediaSort.ADDED, MediaKind.SERIES))
        assertEquals("DateCreated,SortName" to "Descending,Ascending", JfApi.sort(MediaSort.ADDED, MediaKind.MOVIE))
    }

    @Test fun phaseTwoFilters() {
        val p = req(api.items(MediaQuery(MediaKind.MOVIE, played = true, studio = "f01", uhd = true, subtitles = true,
            audioLanguage = "ger", ageRatings = listOf("CH-12", "CH-6")))).params
        assertEquals("IsPlayed", p["filters"])
        assertEquals("f01", p["studioIds"])
        assertEquals("true", p["is4K"])
        assertEquals("true", p["hasSubtitles"])
        assertEquals("ger,deu", p["audioLanguages"])
        assertEquals("CH-12|CH-6", p["officialRatings"])
        assertEquals("eng", req(api.items(MediaQuery(MediaKind.MOVIE, audioLanguage = "eng"))).params["audioLanguages"])
        val none = req(api.items(MediaQuery(MediaKind.MOVIE))).params
        for (k in listOf("studioIds", "is4K", "hasSubtitles", "audioLanguages", "officialRatings")) assertNull(k, none[k])
    }

    @Test fun phaseTwoPaths() {
        val last = req(api.lastFinished("Episode"))
        assertEquals("/Items", last.path)
        assertEquals("IsPlayed", last.params["filters"])
        assertEquals("DatePlayed", last.params["sortBy"])
        assertEquals("Descending", last.params["sortOrder"])
        assertEquals("1", last.params["limit"])
        val sim = req(api.similarCards("a01", 20))
        assertEquals("/Items/a01/Similar", sim.path)
        assertEquals("ChildCount,Genres", sim.params["fields"])
        assertEquals(USER, sim.params["userId"])
        assertEquals("/Items/p01", req(api.person("p01")).path)
        val titles = req(api.personTitles("p01"))
        assertEquals("p01", titles.params["personIds"])
        assertEquals("Movie,Series", titles.params["includeItemTypes"])
        assertEquals("People", titles.params["fields"])
        val c = req(api.collectionItems("b01"))
        assertEquals("b01", c.params["parentId"])
        assertEquals("PremiereDate,ProductionYear,SortName", c.params["sortBy"])
        assertEquals("BoxSet", req(api.boxSets()).params["includeItemTypes"])
        assertEquals("/Items/a01/SpecialFeatures", req(api.specialFeatures("a01")).path)
        val st = req(api.studios(MediaKind.SERIES))
        assertEquals("/Studios", st.path)
        assertEquals("Series", st.params["includeItemTypes"])
        assertEquals("ItemCounts", st.params["fields"])
        assertEquals("Studios", req(api.studioSample(MediaKind.MOVIE)).params["fields"])
    }
}
