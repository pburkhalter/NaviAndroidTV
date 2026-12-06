package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import ch.pburkhalter.navitv.core.SeriesStatus
import org.junit.Test

class JfParseTest {
    @Test fun moviePageWithFactsAndTotal() {
        val page = JfParse.page(JSONObject(fixture("items_movies.json")), BASE)
        assertEquals(142, page.total)
        assertEquals(2, page.items.size)
        val m = page.items[0] as JfItem
        assertEquals("a0000000000000000000000000000001", m.id)
        assertEquals("Das Leuchtfeuer", m.title)
        assertEquals(MediaKind.MOVIE, m.kind)
        assertEquals(2021, m.year)
        assertEquals(156, m.runtimeMinutes)
        assertEquals(117, m.remainingMinutes)
        assertEquals(0.25f, m.progress, 0.0001f)
        assertTrue(m.favorite)
        assertFalse(m.played)
        assertEquals("2021", m.subtitle)
        assertEquals(23_400_000_000L, m.positionTicks)
        assertEquals(java.time.Instant.parse("2026-11-23T20:15:00.123Z").toEpochMilli(), m.lastPlayedAt)
        val n = page.items[1]
        assertTrue(n.played)
        assertEquals(0L, n.lastPlayedAt)
        assertNull(n.overview)
        assertEquals(0f, n.progress, 0f)
    }

    @Test fun imagesAskTheServerToScale() {
        val m = JfParse.page(JSONObject(fixture("items_movies.json")), BASE).items[0]
        assertEquals("$BASE/Items/a0000000000000000000000000000001/Images/Backdrop?maxWidth=1280&quality=85&tag=b0001", m.image(ImageKind.BACKDROP, 1280))
        assertEquals("$BASE/Items/a0000000000000000000000000000001/Images/Thumb?maxWidth=400&quality=85&tag=t0001", m.image(ImageKind.CARD, 400))
        assertEquals("$BASE/Items/a0000000000000000000000000000001/Images/Logo?maxWidth=500&quality=90&tag=l0001", m.image(ImageKind.LOGO, 500))
        assertEquals("$BASE/Items/a0000000000000000000000000000001/Images/Primary?maxWidth=300&quality=85&tag=p0001", m.image(ImageKind.POSTER, 300))
        // No backdrop: the primary image stands in; no logo: none.
        val n = JfParse.page(JSONObject(fixture("items_movies.json")), BASE).items[1]
        assertEquals("$BASE/Items/a0000000000000000000000000000002/Images/Primary?maxWidth=800&quality=85&tag=p0002", n.image(ImageKind.BACKDROP, 800))
        assertNull(n.image(ImageKind.LOGO, 500))
    }

    @Test fun episodesCarrySeriesFactsAndParentImages() {
        english()
        val eps = JfParse.items(fixture("episodes.json"), BASE)
        assertEquals(3, eps.size)
        val e = eps[1]
        assertEquals(MediaKind.EPISODE, e.kind)
        assertEquals("Hafenstadt", e.title)
        assertEquals("Nebelhorn", e.name)
        assertEquals("b0000000000000000000000000000001", e.seriesId)
        assertEquals("Hafenstadt", e.seriesName)
        assertEquals("c0000000000000000000000000000001", e.seasonId)
        assertEquals(1, e.seasonNumber)
        assertEquals(2, e.episodeNumber)
        assertEquals(51, e.runtimeMinutes)
        assertEquals(30, e.remainingMinutes)
        assertEquals("S1 · E2 · Nebelhorn", e.subtitle)
        assertEquals("$BASE/Items/d0000000000000000000000000000102/Images/Primary?maxWidth=400&quality=85&tag=ep102", e.image(ImageKind.CARD, 400))
        assertEquals("$BASE/Items/b0000000000000000000000000000001/Images/Backdrop?maxWidth=1920&quality=85&tag=sb1", e.image(ImageKind.BACKDROP, 1920))
        assertEquals("$BASE/Items/b0000000000000000000000000000001/Images/Primary?maxWidth=300&quality=85&tag=sp1", e.image(ImageKind.POSTER, 300))
        assertEquals("$BASE/Items/b0000000000000000000000000000001/Images/Logo?maxWidth=500&quality=90&tag=sl1", e.image(ImageKind.LOGO, 500))
        // An episode without a still: the series' thumb.
        assertEquals("$BASE/Items/b0000000000000000000000000000001/Images/Thumb?maxWidth=400&quality=85&tag=st1", eps[2].image(ImageKind.CARD, 400))
        assertTrue(eps[0].played)
    }

    @Test fun bareArrayFromLatest() {
        val arr = JSONObject(fixture("items_movies.json")).getJSONArray("Items").toString()
        assertEquals(2, JfParse.items(arr, BASE).size)
    }

    @Test fun genresGetDistinctPictures() {
        val g = JfParse.genres(JSONObject(fixture("genres.json")), JSONObject(fixture("genre_sample.json")), BASE, 640)
        assertEquals(listOf("Abenteuer", "Drama", "Komödie", "Western"), g.map { it.name })
        assertEquals("e0000000000000000000000000000003", g[0].id)
        assertEquals("$BASE/Items/a0000000000000000000000000000001/Images/Backdrop?maxWidth=640&quality=85&tag=b0001", g[0].image)
        // Drama's best item is already Abenteuer's picture: the next one.
        assertEquals("$BASE/Items/a0000000000000000000000000000003/Images/Backdrop?maxWidth=640&quality=85&tag=b0003", g[1].image)
        assertTrue(g[2].image!!.contains("a0000000000000000000000000000004"))
        assertNull(g[3].image)
    }

    @Test fun movieDetails() {
        val o = JSONObject(fixture("details_movie.json")).getJSONArray("Items").getJSONObject(0)
        val similar = JfParse.items(fixture("similar.json"), BASE)
        val d = JfParse.details(o, similar, emptyList(), BASE)
        assertEquals("Das Leuchtfeuer", d.item.title)
        assertEquals(listOf("Drama", "Abenteuer"), d.genres)
        assertEquals(2, d.similar.size)
        assertTrue(d.seasons.isEmpty())
        assertTrue(d.item.favorite)
    }

    @Test fun seasons() {
        val s = JfParse.seasons(JSONObject(fixture("seasons.json")), "b0000000000000000000000000000001", BASE)
        assertEquals(3, s.size)
        assertEquals(1, s[0].number)
        assertEquals("Staffel 1", s[0].title)
        assertEquals("b0000000000000000000000000000001", s[1].seriesId)
        // The episodes without the missing ones and the unwatched; without RecursiveItemCount the children stand in.
        assertEquals(8, s[0].episodeCount)
        assertEquals(3, s[0].unplayedCount)
        assertEquals(6, s[1].episodeCount)
        assertEquals(0, s[1].unplayedCount)
        assertTrue(s[1].played)
        // A season's own description, empty without one.
        assertEquals("Die erste Saison am Hafen.", s[0].overview)
        assertEquals("", s[1].overview)
        // Card pictures (2:3): the season's poster before its thumb, else the series' backdrop.
        assertEquals("$BASE/Items/c0000000000000000000000000000001/Images/Primary?maxWidth=640&quality=85&tag=p1", s[0].image)
        assertEquals("$BASE/Items/c0000000000000000000000000000002/Images/Primary?maxWidth=640&quality=85&tag=p2", s[1].image)
        assertEquals("$BASE/Items/b0000000000000000000000000000001/Images/Backdrop?maxWidth=640&quality=85&tag=sb1", s[2].image)
        // Without a poster of its own a season shows the series' poster before any landscape picture.
        val o = JSONObject(fixture("seasons.json"))
        o.getJSONArray("Items").getJSONObject(2).put("SeriesPrimaryImageTag", "sp1").put("ImageTags", JSONObject().put("Thumb", "t3"))
        assertEquals("$BASE/Items/b0000000000000000000000000000001/Images/Primary?maxWidth=640&quality=85&tag=sp1",
            JfParse.seasons(o, "b0000000000000000000000000000001", BASE)[2].image)
    }

    @Test fun seriesFacts() {
        val o = JSONObject(fixture("details_series.json")).getJSONArray("Items").getJSONObject(0)
        val i = JfItem.from(o, BASE)
        assertEquals("FSK-16", i.ageRating)
        assertEquals(SeriesStatus.CONTINUING, i.status)
        // A running series has no last year, even with an EndDate (Jellyfin keeps its latest episode there).
        assertEquals(0, i.endYear)
        assertEquals(0, i.trailerCount)
        val ended = JfItem.from(JSONObject(o.toString()).put("Status", "Ended").put("EndDate", "2024-05-02T00:00:00.0000000Z")
            .put("LocalTrailerCount", 2), BASE)
        assertEquals(SeriesStatus.ENDED, ended.status)
        assertEquals(2024, ended.endYear)
        assertEquals(2, ended.trailerCount)
    }

    @Test fun resumePositionAndPremiere() {
        val o = JSONObject().put("Id", "a01").put("Name", "Film").put("Type", "Movie").put("RunTimeTicks", 60L * 60_000 * 10_000)
            .put("PremiereDate", "2026-12-02T23:00:00.0000000Z")
            .put("UserData", JSONObject().put("PlaybackPositionTicks", 2_350_000_000L * 10))
        val i = JfItem.from(o, BASE)
        assertEquals(2_350_000L, i.positionMs)
        assertEquals(java.time.Instant.parse("2026-12-02T23:00:00Z").toEpochMilli(), i.premiereAt)
    }

    @Test fun overviewCardsCarryCountsRatingAddedAndGenres() {
        val page = JfParse.page(JSONObject(fixture("items_series_cards.json")), BASE)
        assertEquals(22, page.total)
        val a = page.items[0]
        assertEquals(MediaKind.SERIES, a.kind)
        assertEquals(3, a.seasonCount)
        assertEquals(6, a.unplayedCount)
        assertEquals(8.1f, a.rating, 0.0001f)
        assertEquals(0.4f, a.progress, 0.0001f)
        assertEquals(java.time.Instant.parse("2026-11-20T14:33:12.1234567Z").toEpochMilli(), a.addedAt)
        assertEquals(listOf("Drama", "Krimi"), a.genres)
        // No rating, a date that does not parse, no genres: unknown.
        val b = page.items[1]
        assertEquals(0f, b.rating, 0f)
        assertEquals(0L, b.addedAt)
        assertTrue(b.genres.isEmpty())
        assertTrue(b.played)
        assertTrue(b.favorite)
        assertEquals(1, b.seasonCount)
    }

    @Test fun yearsNewestFirstWithoutDuplicates() {
        assertEquals(listOf(2024, 2021, 2019), JfParse.years(JSONObject(fixture("filters_legacy.json"))))
        assertTrue(JfParse.years(JSONObject("{}")).isEmpty())
        // Several libraries' answers merged.
        assertEquals(listOf(2025, 2024, 2021, 2019), JfParse.years(JSONObject(fixture("filters_legacy.json")), JSONObject("""{"Years":[2025,2021]}""")))
    }

    @Test fun librariesOfAKind() {
        val views = JSONObject(fixture("views.json"))
        assertEquals(listOf("f0000000000000000000000000000001", "f0000000000000000000000000000004"), JfParse.libraries(views, setOf("movies")))
        assertEquals(listOf("f0000000000000000000000000000002"), JfParse.libraries(views, setOf("tvshows")))
        assertEquals(3, JfParse.libraries(views, setOf("movies", "tvshows")).size)
        assertTrue(JfParse.libraries(JSONObject(fixture("empty.json")), setOf("movies")).isEmpty())
    }

    @Test fun segmentsSortedWithoutUnknown() {
        val s = JfParse.segments(JSONObject(fixture("segments.json")))
        assertEquals(listOf("intro", "outro"), s.map { it.kind })
        assertEquals(1_200L, s[0].startMs)
        assertEquals(91_200L, s[0].endMs)
        assertEquals(2_900_000L, s[1].startMs)
        assertEquals(3_060_000L, s[1].endMs)
    }

    @Test fun peopleTrailersAndPlayCount() {
        val o = JSONObject().put("Id", "a01").put("Name", "Film").put("Type", "Movie")
            .put("UserData", JSONObject().put("PlayCount", 2).put("Played", true))
            .put("People", JSONArray()
                .put(JSONObject().put("Id", "p01").put("Name", "Lena Varga").put("Role", "Mara Venn").put("Type", "Actor").put("PrimaryImageTag", "pt"))
                .put(JSONObject().put("Id", "p02").put("Name", "Ida Kessler").put("Type", "Director"))
                .put(JSONObject().put("Name", "Ohne Id").put("Type", "Actor")))
            .put("RemoteTrailers", JSONArray().put(JSONObject().put("Url", "https://www.youtube.com/watch?v=x"))
                .put(JSONObject().put("Url", "http://insecure.test/t")))
        val d = JfParse.details(o, emptyList(), emptyList(), BASE)
        assertEquals(2, d.item.playCount)
        assertEquals(listOf("Lena Varga", "Ida Kessler"), d.people.map { it.name })
        assertEquals("Mara Venn", d.people[0].role)
        assertEquals(ch.pburkhalter.navitv.core.PersonKind.ACTOR, d.people[0].kind)
        assertEquals(ch.pburkhalter.navitv.core.PersonKind.DIRECTOR, d.people[1].kind)
        assertEquals("$BASE/Items/p01/Images/Primary?maxWidth=320&quality=85&tag=pt", d.people[0].image)
        assertNull(d.people[1].image)
        assertEquals(listOf("https://www.youtube.com/watch?v=x"), d.trailerUrls)
    }

    @Test fun aPersonsPage() {
        val o = JSONObject().put("Id", "p01").put("Name", "Lena Varga").put("Overview", "Vom Theater.")
            .put("PremiereDate", "1988-03-02T00:00:00.0000000Z").put("ProductionLocations", JSONArray().put("Bern"))
            .put("ImageTags", JSONObject().put("Primary", "pt"))
        val title = JfItem.from(JSONObject().put("Id", "s01").put("Name", "Aurora").put("Type", "Series")
            .put("People", JSONArray().put(JSONObject().put("Id", "p01").put("Name", "Lena Varga").put("Role", "Mara Venn").put("Type", "Actor"))), BASE)
        val p = JfParse.person(o, listOf(title), BASE, null)
        assertEquals("Lena Varga", p.person.name)
        assertEquals("Vom Theater.", p.overview)
        assertEquals(java.time.Instant.parse("1988-03-02T00:00:00Z").toEpochMilli(), p.born)
        assertEquals("Bern", p.birthPlace)
        assertEquals(mapOf("s01" to "Mara Venn"), p.roles)
        assertTrue(p.person.image!!.contains("/Items/p01/Images/Primary"))
    }

    @Test fun studiosByCountWithStills() {
        val list = JSONObject().put("Items", JSONArray()
            .put(JSONObject().put("Id", "f01").put("Name", "Alpenfilm").put("MovieCount", 2))
            .put(JSONObject().put("Id", "f02").put("Name", "Studio Seeland").put("MovieCount", 5))
            .put(JSONObject().put("Id", "f03").put("Name", "Leer").put("MovieCount", 0)))
        val sample = JSONObject().put("Items", JSONArray()
            .put(JSONObject().put("Id", "a01").put("BackdropImageTags", JSONArray().put("b1")).put("Studios", JSONArray().put(JSONObject().put("Id", "f02"))))
            .put(JSONObject().put("Id", "a02").put("BackdropImageTags", JSONArray()).put("Studios", JSONArray().put(JSONObject().put("Id", "f01")))))
        val s = JfParse.studios(list, sample, MediaKind.MOVIE, BASE, 160)
        assertEquals(listOf("Studio Seeland", "Alpenfilm"), s.map { it.name })
        assertEquals(5, s[0].count)
        assertEquals(listOf("$BASE/Items/a01/Images/Backdrop?maxWidth=160&quality=80&tag=b1"), s[0].images)
        assertTrue(s[1].images.isEmpty())
    }

    @Test fun ratingsMergedPerLibrary() {
        val a = JSONObject().put("OfficialRatings", JSONArray().put("CH-12").put("NR"))
        val b = JSONObject().put("OfficialRatings", JSONArray().put("CH-12").put("TV-MA"))
        assertEquals(listOf("CH-12", "NR", "TV-MA"), JfParse.ratings(a, b))
    }
}
