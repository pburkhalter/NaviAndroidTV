package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.ui.pages.LibraryView.Look
import ch.pburkhalter.navitv.ui.pages.LibraryView.Size
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The overview views (docs/design.md → Overview views): the per-library look, its query, the geometry, the A–Z jump. */
class LibraryViewTest {
    private val contentW = 1920f - 2 * 112f

    @Test fun nothingSetIsPosterMediumByNameWithoutFilters() {
        val v = LibraryView.from(null)
        assertEquals(Look.POSTER, v.look)
        assertEquals(Size.MEDIUM, v.size)
        assertEquals(MediaSort.NAME, v.sort)
        assertFalse(v.reversed)
        assertEquals(0, v.filterCount(genrePage = false, listPage = false))
        assertEquals(v, LibraryView.from(JSONObject("{}")))
    }

    @Test fun jsonKeepsEverything() {
        val v = LibraryView(Look.COMPACT, Size.SMALL, MediaSort.RATING, reversed = true, unplayed = true, favorites = true,
            resumable = true, genreId = "g7", genreName = "Krimi", year = 2021)
        val o = v.toJson()
        assertEquals("compact", o.getString("view"))
        assertEquals("small", o.getString("size"))
        assertEquals("rating", o.getString("sort"))
        assertEquals(3, o.getJSONArray("filters").length())
        assertEquals(v, LibraryView.from(JSONObject(o.toString())))
    }

    @Test fun theGenreRowIsKeptAndSurvivesAReset() {
        assertFalse(LibraryView.from(null).genreRow)
        val v = LibraryView(genreRow = true, genreId = "g7", genreName = "Krimi")
        val o = v.toJson()
        assertEquals("row", o.getString("genres"))
        assertEquals(v, LibraryView.from(JSONObject(o.toString())))
        assertFalse(LibraryView().toJson().has("genres"))
        // „Filter zurücksetzen“ drops the chosen genre, not the row.
        assertEquals(LibraryView(genreRow = true), v.unfiltered())
    }

    @Test fun theLettersBarIsKeptPerLibrary() {
        assertEquals(LibraryView.BarSide.RIGHT, LibraryView.from(null).letters)
        val off = LibraryView(letters = LibraryView.BarSide.OFF)
        assertEquals("off", off.toJson().getString("letters"))
        assertEquals(off, LibraryView.from(JSONObject(off.toJson().toString())))
        assertFalse(LibraryView().toJson().has("letters"))
        assertEquals(LibraryView.BarSide.RIGHT, LibraryView.from(JSONObject("""{"letters":"diagonal"}""")).letters)
        // Not a filter: „Zurücksetzen“ keeps it.
        assertEquals(off, off.unfiltered())
    }

    /** Fokus at 1080p: the content from 96 to 1824, cards 20 apart (Kompakt's own 20 too), the bar 56 + 24. */
    @Test fun withoutTheBarTheGapsWidenToTheRightEdge() {
        val m = 96f
        val w = 1728f
        fun end(f: LibraryView.GridFit, cols: Int) = f.x + cols * f.cellW + (cols - 1) * f.gapX
        for (look in Look.entries) for (size in Size.entries) {
            val list = look == Look.LIST
            val cols = if (list) 1 else LibraryView.columns(look, size)
            val gap = LibraryView.shape(look, size, w, 20f, 1f).gapX
            val on = LibraryView.fit(LibraryView.BarSide.RIGHT, cols, m, w, gap, 1f, list)
            val off = LibraryView.fit(LibraryView.BarSide.OFF, cols, m, w, gap, 1f, list)
            // Beside the bar: up to its gap (the bar at 1768); without it: the content's right edge.
            assertEquals("$look $size on", 1744f, end(on, cols), 0.01f)
            assertEquals("$look $size off", 1824f, end(off, cols), 0.01f)
            assertEquals(1768f, on.barX, 0.01f)
            assertEquals(m, on.x, 0.01f)
            assertEquals(m, off.x, 0.01f)
            // The cells keep their size; a list row gets wider.
            if (list) assertEquals(1728f, off.cellW, 0.01f) else {
                assertEquals(on.cellW, off.cellW, 0.01f)
                assertEquals(gap, on.gapX, 0.01f)
                assertTrue(off.gapX > on.gapX)
            }
        }
        // Medium sizes: Poster 7 × 218.29, 20 → 33.33 apart; Breitbild 5 × 313.6, 20 → 40; Kompakt 10 × 146.8, 20 → 28.89.
        assertEquals(33.33f, LibraryView.fit(LibraryView.BarSide.OFF, 7, m, w, 20f, 1f, false).gapX, 0.01f)
        assertEquals(40f, LibraryView.fit(LibraryView.BarSide.OFF, 5, m, w, 20f, 1f, false).gapX, 0.01f)
        assertEquals(28.89f, LibraryView.fit(LibraryView.BarSide.OFF, 10, m, w, 20f, 1f, false).gapX, 0.01f)
    }

    @Test fun unknownValuesKeepTheDefaults() {
        val v = LibraryView.from(JSONObject("""{"view":"huge","size":"giant","sort":"loudness","year":-3,"filters":["nope"],"genre":{"id":""},"genres":"wall"}"""))
        assertEquals(LibraryView(), v)
    }

    @Test fun theQueryAsksOnlyWhatTheViewShows() {
        val v = LibraryView(Look.POSTER, sort = MediaSort.NAME, reversed = true, unplayed = true, genreId = "g7", genreName = "Krimi", year = 2021)
        val q = v.query(MediaKind.SERIES, 60, 60)
        assertEquals(MediaSort.NAME, q.sort)
        assertTrue(q.reversed)
        assertTrue(q.unplayed)
        assertFalse(q.favorites)
        assertEquals("g7", q.genre)
        assertEquals(2021, q.year)
        assertEquals(60, q.start)
        assertEquals(setOf(MediaFact.SEASONS, MediaFact.ADDED), q.facts)
        assertEquals(ImageKind.POSTER, q.image)
        // Movies have no seasons; the list and the compact view show genres; the wide view nothing beyond the title.
        assertEquals(setOf(MediaFact.ADDED, MediaFact.GENRES), v.copy(look = Look.LIST).query(MediaKind.MOVIE, 0, 60).facts)
        assertEquals(ImageKind.CARD, v.copy(look = Look.LIST).query(MediaKind.MOVIE, 0, 60).image)
        assertEquals(ImageKind.POSTER, v.copy(look = Look.COMPACT).query(MediaKind.MOVIE, 0, 60).image)
        assertTrue(v.copy(look = Look.WIDE).query(MediaKind.MOVIE, 0, 60).facts.isEmpty())
    }

    @Test fun aGenresPageAndTheListBringTheirOwn() {
        val v = LibraryView(genreId = "g7", genreName = "Krimi", favorites = true, unplayed = true)
        // The page's genre wins over the filter's; Liste is the favourites.
        assertEquals("g1", v.query(MediaKind.MOVIE, 0, 60, genre = "g1").genre)
        assertTrue(LibraryView().query(MediaKind.MOVIE, 0, 60, list = true).favorites)
        // What the toolbar counts: not the page's own genre, not Liste's favourites.
        assertEquals(3, v.filterCount(genrePage = false, listPage = false))
        assertEquals(2, v.filterCount(genrePage = true, listPage = false))
        assertEquals(2, v.filterCount(genrePage = false, listPage = true))
        assertEquals(0, v.unfiltered().filterCount(genrePage = false, listPage = false))
    }

    @Test fun phaseTwoFiltersKeepAndAsk() {
        val v = LibraryView(uhd = true, subtitles = true, audio = "ger", ageMax = 12, studioId = "s3", studioName = "Nordlicht")
        assertEquals(v, LibraryView.from(JSONObject(v.toJson().toString())))
        assertEquals(5, v.filterCount(genrePage = false, listPage = false))
        assertEquals(LibraryView(), v.unfiltered())
        val q = v.query(MediaKind.MOVIE, 0, 60, ratings = listOf("CH-12", "CH-16", "FSK 6", "PG", "PG-13", "TV-MA", "Approved"))
        assertTrue(q.uhd)
        assertTrue(q.subtitles)
        assertEquals("ger", q.audioLanguage)
        assertEquals("s3", q.studio)
        // „bis 12“: the ratings up to 12; PG counts as 12, PG-13 and an unknown rating never pass a limit.
        assertEquals(listOf("CH-12", "FSK 6", "PG"), q.ageRatings)
        assertNull(LibraryView().query(MediaKind.MOVIE, 0, 60, ratings = listOf("CH-12")).ageRatings)
        // No rating up to the limit: an empty list (the library answers nothing), never "no limit".
        assertEquals(emptyList<String>(), LibraryView(ageMax = 0).query(MediaKind.MOVIE, 0, 60, ratings = listOf("CH-12")).ageRatings)
        // Unknown languages and ages are dropped.
        assertEquals(LibraryView(), LibraryView.from(JSONObject("""{"audio":"xx","age":99}""")))
    }

    @Test fun agesOfRatings() {
        assertEquals(listOf(0, 6, 12, 16, 17), LibraryView.ages(listOf("CH-12", "FSK-16", "0", "6+", "R", "Unrated", "ab 12")))
        assertEquals(12, LibraryView.ageOf("de/12"))
        assertNull(LibraryView.ageOf("NR"))
    }

    @Test fun columnsPerViewAndSize() {
        assertEquals(listOf(4, 5, 6), Size.entries.map { LibraryView.columns(Look.WIDE, it) })
        assertEquals(listOf(6, 7, 8), Size.entries.map { LibraryView.columns(Look.POSTER, it) })
        assertEquals(listOf(8, 10, 12), Size.entries.map { LibraryView.columns(Look.COMPACT, it) })
        assertEquals(listOf(1, 1, 1), Size.entries.map { LibraryView.columns(Look.LIST, it) })
    }

    @Test fun theRenderingsGeometry() {
        // 01: render.py's grid, five 320 × 200 cards from y 350, rows 270 apart (two whole rows, the third peeks in).
        val w = LibraryView.shape(Look.WIDE, Size.MEDIUM, contentW, 24f, 1f)
        assertEquals(5, w.columns)
        assertEquals(320f, w.cellW, 0f)
        assertEquals(200f, w.cellH, 0f)
        assertEquals(270f, w.pitch, 0f)
        assertEquals(350f, w.top, 0f)
        assertEquals(2, w.wholeRows)
        // 02: seven 2:3 posters 24 apart from y 270, the title 36 and the line 66 under each, rows h + 96 apart.
        val p = LibraryView.shape(Look.POSTER, Size.MEDIUM, contentW, 24f, 1f)
        assertEquals((1696f - 6 * 24f) / 7, p.cellW, 0.001f)
        assertEquals(p.cellW * 1.5f, p.pictureH, 0.001f)
        assertEquals(p.pictureH + 96f, p.pitch, 0.001f)
        assertEquals(270f, p.top, 0f)
        assertTrue(p.cellH >= p.pictureH + 66f)
        // 03: rows of 68 from y 266, 78 apart: nine whole above the content's bottom line, the tenth peeks in.
        val l = LibraryView.shape(Look.LIST, Size.MEDIUM, contentW, 24f, 1f)
        assertEquals(1696f, l.cellW, 0f)
        assertEquals(68f, l.cellH, 0f)
        assertEquals(78f, l.pitch, 0f)
        assertEquals(9, l.wholeRows)
        // 04: ten posters 20 apart beside the A–Z bar (56 + 24) from y 328; without the bar across the whole width.
        val c = LibraryView.shape(Look.COMPACT, Size.MEDIUM, contentW, 24f, 1f, bar = true)
        assertEquals(1616f, c.width, 0f)
        assertEquals(143.6f, c.cellW, 0.001f)
        assertEquals(20f, c.gapX, 0f)
        assertEquals(c.cellH + 20f, c.pitch, 0f)
        assertEquals(328f, c.top, 0f)
        assertEquals(3, c.wholeRows)
        assertEquals(1696f, LibraryView.shape(Look.COMPACT, Size.MEDIUM, contentW, 24f, 1f).width, 0f)
        // Every size fills the content width exactly.
        for (look in listOf(Look.WIDE, Look.POSTER)) for (size in Size.entries) {
            val s = LibraryView.shape(look, size, contentW, 24f, 1f)
            assertEquals("$look $size", contentW, s.columns * s.cellW + (s.columns - 1) * s.gapX, 0.01f)
        }
        // The box's plane is the canvas; a smaller screen scales every length.
        assertEquals(133f, LibraryView.shape(Look.LIST, Size.MEDIUM, contentW / 2, 12f, 0.5f).top, 0f)
    }

    @Test fun lettersOfTitles() {
        assertEquals('H', Letters.of("Horizont"))
        assertEquals('B', Letters.of("The Batman"))
        assertEquals('A', Letters.of("A"))
        assertEquals('A', Letters.of("An Affair"))
        assertEquals('U', Letters.of("Über den Wolken"))
        assertEquals('E', Letters.of("été"))
        assertEquals('#', Letters.of("2001"))
        assertEquals('#', Letters.of(""))
        assertEquals(27, Letters.ALL.size)
        assertEquals(8, Letters.position('H'))
    }

    @Test fun theJumpsBounds() {
        assertNull(Letters.bound('#', reversed = false))
        assertEquals("a", Letters.bound('A', reversed = false))
        assertEquals("h", Letters.bound('H', reversed = false))
        // Z–A: what comes after the letter comes first, so the count goes below the next letter.
        assertEquals("i", Letters.bound('H', reversed = true))
        assertEquals("{", Letters.bound('Z', reversed = true))
        assertEquals("a", Letters.bound('#', reversed = true))
        assertEquals(5, Letters.index(5, 40, reversed = false))
        assertEquals(28, Letters.index(12, 40, reversed = true))
    }

    @Test fun eachLibraryKeepsItsOwnLookAcrossARestart() {
        val cfg = config(JSONObject("""{"version":6,"watch":{"player":"navi"}}"""))
        assertNull(cfg.libraryView("movies"))
        cfg.setLibraryView("movies", LibraryView(Look.LIST, Size.LARGE, MediaSort.ADDED).toJson())
        cfg.setLibraryView("series", LibraryView(Look.COMPACT, unplayed = true).toJson())
        assertEquals(Look.LIST, LibraryView.from(cfg.libraryView("movies")).look)
        assertEquals(Look.COMPACT, LibraryView.from(cfg.libraryView("series")).look)
        // The other keys of `watch` stay; a reader gets a copy (changing it changes nothing).
        assertEquals("navi", cfg.watchPlayer)
        cfg.libraryView("movies")!!.put("view", "wide")
        assertEquals(Look.LIST, LibraryView.from(cfg.libraryView("movies")).look)
        // What the file holds (the document) reads the same after a restart.
        val again = config(JSONObject(cfg.json.toString()))
        assertEquals(LibraryView(Look.LIST, Size.LARGE, MediaSort.ADDED), LibraryView.from(again.libraryView("movies")))
        assertEquals(LibraryView(Look.COMPACT, unplayed = true), LibraryView.from(again.libraryView("series")))
    }

    /** A config over [doc] (the private constructor: no Android context; its writes go to a temporary file). */
    private fun config(doc: JSONObject): Config {
        val c = Config::class.java.getDeclaredConstructor(File::class.java, JSONObject::class.java)
        c.isAccessible = true
        return c.newInstance(File.createTempFile("config", ".json").apply { deleteOnExit() }, doc)
    }
}
