package ch.pburkhalter.navitv.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The typed accessors own each default and check (review 2026-11-28, structure 27: the Tizen app's ConfigChecks have
 * the same cases). Only reads: a setter schedules a write.
 */
class ConfigTest {
    private fun cfg(s: String) = Config.of(JSONObject(s))

    @Test fun defaultsOfAnEmptyFile() {
        val c = cfg("{}")
        assertEquals(Config.START_CARDS, c.startStyle)
        assertEquals(listOf("watch", "music", "play", "apps", "home"), c.startPages)
        assertTrue(c.fairyEnabled)
        assertTrue(c.fairyLively)
        assertEquals(60_000L, c.fairyBoredMs)
        assertEquals(120_000L, c.fairyAwayMs)
        assertEquals("navi", c.watchPlayer)
        assertEquals("default", c.subtitleMode)
        assertEquals("medium", c.subtitleSize)
        assertEquals("none", c.subtitleBackground)
        assertEquals("bottom", c.subtitlePosition)
        assertTrue(c.rememberPerSeries)
        assertTrue(c.soundEffects)
        assertEquals(5, c.soundVolume)
        assertTrue(c.soundTick)
        assertTrue(c.soundCall)
        assertFalse(c.music)
        assertEquals(10, c.musicVolume)
        assertNull(c.musicName)
        assertFalse(c.menuKey)
        assertTrue(c.showBoxOnOpen)
        assertEquals(8765, c.apiPort)
        assertTrue(c.apiEnabled)
        assertTrue(c.apiRest)
        assertTrue(c.apiMcp)
        assertTrue(c.apiTls)
        assertEquals(47.37, c.locationLat, 0.0)
        assertTrue(c.sources.isEmpty())
        assertEquals("", c.homeWeather)
        assertTrue(c.homeScenes.isEmpty())
        assertTrue(c.homeFavorites.isEmpty())
        assertFalse(c.demo)
    }

    /** A fresh install gets the preset (owner 2026-12-11: like the owner's box, without live TV, the fairy off). */
    @Test fun freshInstall() {
        val c = Config.of(Config.defaults())
        assertEquals("focus", c.design)
        assertEquals("dark", c.designMode)
        assertEquals(Config.START_FULLSCREEN, c.startStyle)
        assertFalse(c.fairyEnabled)
        assertEquals(10, c.soundVolume)
        assertEquals(20, c.musicVolume)
        assertTrue(c.soundTick)
        assertTrue(c.music)
        assertEquals(listOf("watch", "music", "play", "home"), c.startPages)
        assertEquals("off", c.subtitleMode)
        assertEquals(c.audioLanguage, c.subtitleLanguage)
        for (k in listOf("movies", "series")) {
            val v = c.libraryView(k)!!
            assertEquals("compact", v.getString("view"))
            assertEquals("name", v.getString("sort"))
            assertEquals("row", v.getString("genres"))
            assertFalse(v.has("genre"))
        }
        assertEquals("seasons", Config.defaults().getJSONObject("watch").getJSONObject("episodes").getString("look"))
        assertEquals("", c.watchLiveTv)
        assertEquals(Config.DEFAULT_KEYS.toSet(), Config.defaults().keys().asSequence().toSet())
    }

    @Test fun designAndItsFairy() {
        val c = cfg("{}")
        assertEquals("clear", c.design)
        assertEquals("", c.designMode)
        assertEquals("clear", cfg("""{"ui":{"design":"navi"}}""").design)
        // Fokus: dark unless light is chosen, the fairy off unless switched on.
        val f = cfg("""{"ui":{"design":"focus","designMode":"sepia"}}""")
        assertEquals("dark", f.designMode)
        assertFalse(f.fairyEnabled)
        assertTrue(cfg("""{"ui":{"design":"focus"},"fairy":{"enabled":true}}""").fairyEnabled)
        assertEquals("light", cfg("""{"ui":{"design":"focus","designMode":"light"}}""").designMode)
    }

    @Test fun valuesAreChecked() {
        val c = cfg("""{"ui":{"startStyle":"pills"},"watch":{"player":"moonfin","subtitleMode":"sometimes","subtitleSize":"huge",
            "subtitleBackground":"box","subtitlePosition":"top"},"sound":{"volume":250,"musicVolume":-3},
            "fairy":{"boredAfter":1,"awayAfter":2},"api":{"port":80}}""")
        // An old style of the first design reads as the design's art cards.
        assertEquals(Config.START_DESIGN, c.startStyle)
        assertEquals("navi", c.watchPlayer)
        assertEquals("default", c.subtitleMode)
        assertEquals("medium", c.subtitleSize)
        assertEquals("box", c.subtitleBackground)
        assertEquals("bottom", c.subtitlePosition)
        assertEquals(100, c.soundVolume)
        assertEquals(0, c.musicVolume)
        assertEquals(5_000L, c.fairyBoredMs)
        assertEquals(10_000L, c.fairyAwayMs)
        // A port of the system's range, or beyond 65535, is the default (the Tizen app's rule).
        assertEquals(8765, c.apiPort)
        assertEquals(8765, cfg("""{"api":{"port":70000}}""").apiPort)
        assertEquals(9000, cfg("""{"api":{"port":9000}}""").apiPort)
        assertEquals("external", cfg("""{"watch":{"player":"external"}}""").watchPlayer)
    }

    @Test fun homeLists() {
        val c = cfg("""{"home":{"weather":"weather.home",
            "scenes":[{"label":"Nacht","entity":"script.nacht"},{"label":"nothing"},{"service":"script.turn_on","entity":"script.x"}],
            "favorites":["light.a","scene.b","light.a"]}}""")
        assertEquals("weather.home", c.homeWeather)
        assertEquals(listOf("script.nacht", "script.x"), c.homeScenes.map { it.entity })
        assertEquals("", c.homeScenes[0].action)
        assertEquals("script.turn_on", c.homeScenes[1].action)
        // A chosen scene is a favourite by its entity, one without by its action (HomeRepo.chosenScene).
        assertEquals("script.nacht", c.homeScenes[0].id)
        assertEquals("script.wake", HomeScene("Weck", "", "script.wake", "", false).id)
        assertEquals(listOf("light.a", "scene.b"), c.homeFavorites)
        assertEquals(listOf("watch", "home"), cfg("""{"start":["watch","home"]}""").startPages)
    }

    /** Owner 2026-11-28: the tiles go; an old file's first weather tile becomes Start's weather once. */
    @Test fun tilesSeedTheWeather() {
        val old = JSONObject("""{"home":{"tiles":[{"entity":"light.a","icon":"lightbulb"},{"entity":"weather.forecast_home"},
            {"entity":"weather.other"}],"scenes":[]}}""")
        assertTrue(Config.seedFromTiles(old))
        assertEquals("weather.forecast_home", old.getJSONObject("home").optString("weather"))
        assertFalse(old.getJSONObject("home").has("tiles"))
        assertFalse(Config.seedFromTiles(old))
        // A weather chosen already stays; tiles without a weather leave none.
        val chosen = JSONObject("""{"home":{"weather":"weather.x","tiles":[{"entity":"weather.y"}]}}""")
        assertTrue(Config.seedFromTiles(chosen))
        assertEquals("weather.x", chosen.getJSONObject("home").optString("weather"))
        val none = JSONObject("""{"home":{"tiles":[{"entity":"light.a"}]}}""")
        assertTrue(Config.seedFromTiles(none))
        assertFalse(none.getJSONObject("home").has("weather"))
        assertFalse(Config.seedFromTiles(JSONObject("{}")))
    }

    /** Owner 2026-12-04: Apps left Ansehen; its chosen apps seed the Apps page's order once and go. */
    @Test fun appsOrderSeededOnceFromAnsehensApps() {
        val old = JSONObject("""{"watch":{"apps":[{"pkg":"tv.a","label":"A"},{"pkg":"tv.b"},{"pkg":"tv.a"}]}}""")
        assertTrue(Config.seedApps(old))
        assertEquals(listOf("tv.a", "tv.b"), Config.of(old).appsOrder)
        assertEquals(emptyList<String>(), Config.of(old).appsHidden)
        assertFalse(old.getJSONObject("watch").has("apps"))
        assertFalse(Config.seedApps(old))
        // A fresh config: an empty order; one with `apps` keeps its own.
        val fresh = JSONObject("{}")
        assertTrue(Config.seedApps(fresh))
        assertEquals(emptyList<String>(), Config.of(fresh).appsOrder)
        val own = JSONObject("""{"apps":{"order":["x"],"hidden":["y"]},"watch":{"apps":[{"pkg":"z"}]}}""")
        assertFalse(Config.seedApps(own))
        assertEquals(listOf("x"), Config.of(own).appsOrder)
        assertEquals(listOf("y"), Config.of(own).appsHidden)
    }

    /** Owner 2026-11-28 („da waren doch buttons vorgesehen“): without favourites the other tiles become them, in order. */
    @Test fun tilesSeedTheFavorites() {
        val tiles = """[{"entity":"light.licht","icon":"lightbulb"},{"entity":"weather.home","icon":"partly_cloudy_day"},
            {"entity":"light.mood"},{"entity":"climate.ac"},{"entity":"input_boolean.away"},{"entity":"light.licht"},
            {"label":"no entity"},{"entity":"switch.a"},{"entity":"switch.b"},{"entity":"switch.c"}]"""
        val old = JSONObject("""{"home":{"tiles":$tiles,"scenes":[]}}""")
        assertTrue(Config.seedFromTiles(old))
        assertEquals(listOf("light.licht", "light.mood", "climate.ac", "input_boolean.away", "switch.a", "switch.b"),
            Config.of(old).homeFavorites)
        assertEquals("weather.home", Config.of(old).homeWeather)
        // An empty list counts as none.
        val empty = JSONObject("""{"home":{"tiles":[{"entity":"light.a"}],"favorites":[]}}""")
        assertTrue(Config.seedFromTiles(empty))
        assertEquals(listOf("light.a"), Config.of(empty).homeFavorites)
        // Favourites chosen already stay as they are.
        val chosen = JSONObject("""{"home":{"tiles":[{"entity":"light.a"},{"entity":"light.b"}],"favorites":["scene.x"]}}""")
        assertTrue(Config.seedFromTiles(chosen))
        assertEquals(listOf("scene.x"), Config.of(chosen).homeFavorites)
        // Only a weather tile: no favourites; no tiles: nothing changes.
        val weatherOnly = JSONObject("""{"home":{"tiles":[{"entity":"weather.home"}]}}""")
        assertTrue(Config.seedFromTiles(weatherOnly))
        assertFalse(weatherOnly.getJSONObject("home").has("favorites"))
        val noTiles = JSONObject("""{"home":{"scenes":[],"favorites":[]}}""")
        assertFalse(Config.seedFromTiles(noTiles))
        assertEquals(listOf("favorites", "scenes"), noTiles.getJSONObject("home").keys().asSequence().sorted().toList())
        assertEquals(0, noTiles.getJSONObject("home").getJSONArray("favorites").length())
    }
}
