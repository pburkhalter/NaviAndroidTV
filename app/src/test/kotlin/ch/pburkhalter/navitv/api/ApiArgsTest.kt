package ch.pburkhalter.navitv.api

import android.view.KeyEvent
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.player.Fit
import ch.pburkhalter.navitv.player.Quality
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ApiArgsTest {
    private fun j(s: String) = JSONObject(s)

    /** [block] is refused with 400 and a message naming [hint]. */
    private fun refused(hint: String, block: () -> Unit) {
        try {
            block()
            fail("accepted, expected a 400 about '$hint'")
        } catch (e: ApiError) {
            assertEquals(400, e.status)
            assertTrue("'${e.message}' should mention '$hint'", e.message.orEmpty().contains(hint))
        }
    }

    @Test fun omniAcceptsTypedSearchOrALibraryId() {
        val music = ApiArgs.omni(j("""{"kind":"music","query":"Self Control","play":true}"""))
        assertEquals("music", music.kind)
        assertEquals("Self Control", music.query)
        assertTrue(music.play)
        assertFalse(ApiArgs.omni(j("""{"itemId":"demo:movie"}""")).play)
        assertEquals("omni", ApiArgs.navigate(j("""{"screen":"omni","itemId":"demo:movie"}"""), emptyList()).screen)
        assertNull(ApiArgs.navigate(j("""{"itemId":"demo:movie"}"""), emptyList()).screen)
        refused("kind") { ApiArgs.omni(j("""{"query":"Dune"}""")) }
        refused("exactly one") { ApiArgs.omni(j("""{"kind":"movie","query":"Dune","itemId":"demo:movie"}""")) }
        refused("music uses query") { ApiArgs.omni(j("""{"kind":"music","itemId":"demo:movie"}""")) }
    }

    // ---- play -------------------------------------------------------------------------------------------------------

    @Test fun playTargets() {
        assertEquals(PlayTarget.Query("Dune"), ApiArgs.play(j("""{"query":"  Dune "}""")).target)
        assertEquals(PlayTarget.Item("demo:movie"), ApiArgs.play(j("""{"itemId":"demo:movie"}""")).target)
        assertEquals(PlayTarget.Continue, ApiArgs.play(j("""{"continue":true}""")).target)
        assertEquals(PlayTarget.SeriesNext("Slow Horses"), ApiArgs.play(j("""{"series":"Slow Horses","next":true}""")).target)
        // next is optional with series; Home Assistant's templates send booleans as text.
        assertEquals(PlayTarget.SeriesNext("Slow Horses"), ApiArgs.play(j("""{"series":"Slow Horses"}""")).target)
        assertEquals(PlayTarget.Continue, ApiArgs.play(j("""{"continue":"true"}""")).target)
    }

    @Test fun playOptions() {
        val a = ApiArgs.play(j("""{"continue":true,"fromStart":true,"audio":"DE","subtitle":"off"}"""))
        assertTrue(a.fromStart)
        assertEquals(TrackArg.Language("de"), a.audio)
        assertEquals(TrackArg.Off, a.subtitle)
        assertTrue(a.autoPlay)
        val b = ApiArgs.play(j("""{"query":"x","audio":2,"subtitle":"3","autoPlay":false}"""))
        assertFalse(b.fromStart)
        assertEquals(TrackArg.Index(2), b.audio)
        assertEquals(TrackArg.Index(3), b.subtitle)
        assertFalse(b.autoPlay)
    }

    @Test fun playRefusals() {
        refused("one of") { ApiArgs.play(j("{}")) }
        refused("one of") { ApiArgs.play(j("""{"query":"a","itemId":"b"}""")) }
        refused("continue") { ApiArgs.play(j("""{"continue":false}""")) }
        refused("next needs series") { ApiArgs.play(j("""{"next":true}""")) }
        refused("itemId") { ApiArgs.play(j("""{"itemId":"../../etc"}""")) }
        refused("at most") { ApiArgs.play(j("""{"query":"${"x".repeat(201)}"}""")) }
        refused("audio") { ApiArgs.play(j("""{"query":"x","audio":"off"}""")) }
        refused("subtitle") { ApiArgs.play(j("""{"query":"x","subtitle":"deutsch"}""")) }
        refused("unknown argument") { ApiArgs.play(j("""{"query":"x","volume":3}""")) }
        refused("fromStart") { ApiArgs.play(j("""{"query":"x","fromStart":"yes"}""")) }
    }

    // ---- player -----------------------------------------------------------------------------------------------------

    @Test fun playerActions() {
        assertEquals(PlayerCommand.Act(PlayerAction.PAUSE), ApiArgs.player(j("""{"action":"pause"}""")))
        assertEquals(PlayerCommand.Act(PlayerAction.FORWARD, 30), ApiArgs.player(j("""{"action":"forward"}""")))
        assertEquals(PlayerCommand.Act(PlayerAction.BACK, 10), ApiArgs.player(j("""{"action":"back"}""")))
        assertEquals(PlayerCommand.Act(PlayerAction.FORWARD, 90), ApiArgs.player(j("""{"action":"forward","seconds":"90"}""")))
        refused("action") { ApiArgs.player(j("""{"action":"jump"}""")) }
        refused("seconds") { ApiArgs.player(j("""{"action":"pause","seconds":5}""")) }
        refused("seconds") { ApiArgs.player(j("""{"action":"forward","seconds":0}""")) }
        refused("seconds") { ApiArgs.player(j("""{"action":"back","seconds":7200}""")) }
    }

    @Test fun playerValues() {
        assertEquals(PlayerCommand.SeekTo(120_000), ApiArgs.player(j("""{"seekMs":120000}""")))
        assertEquals(PlayerCommand.SeekPercent(50.0), ApiArgs.player(j("""{"seekPercent":50}""")))
        assertEquals(PlayerCommand.Audio(TrackArg.Index(1)), ApiArgs.player(j("""{"audio":1}""")))
        assertEquals(PlayerCommand.Audio(TrackArg.Language("de")), ApiArgs.player(j("""{"audio":"de"}""")))
        assertEquals(PlayerCommand.Subtitle(TrackArg.Off), ApiArgs.player(j("""{"subtitle":"off"}""")))
        assertEquals(PlayerCommand.Speed(1.5f), ApiArgs.player(j("""{"speed":1.5}""")))
        assertEquals(PlayerCommand.Speed(1f), ApiArgs.player(j("""{"speed":1}""")))
        assertEquals(PlayerCommand.SetQuality(Quality.ORIGINAL), ApiArgs.player(j("""{"quality":"original"}""")))
        assertEquals(PlayerCommand.SetQuality(Quality.AUTO), ApiArgs.player(j("""{"quality":"Auto"}""")))
        assertEquals(PlayerCommand.SetQuality(10_000_000), ApiArgs.player(j("""{"quality":10}""")))
        assertEquals(PlayerCommand.SetFit(Fit.FILL), ApiArgs.player(j("""{"fit":"fill"}""")))
    }

    @Test fun playerRefusals() {
        refused("exactly one") { ApiArgs.player(j("{}")) }
        refused("exactly one") { ApiArgs.player(j("""{"action":"pause","speed":1}""")) }
        refused("seekMs") { ApiArgs.player(j("""{"seekMs":-1}""")) }
        refused("seekMs") { ApiArgs.player(j("""{"seekMs":"soon"}""")) }
        refused("seekPercent") { ApiArgs.player(j("""{"seekPercent":101}""")) }
        refused("speed") { ApiArgs.player(j("""{"speed":3}""")) }
        refused("quality") { ApiArgs.player(j("""{"quality":8}""")) }
        refused("quality") { ApiArgs.player(j("""{"quality":"best"}""")) }
        refused("fit") { ApiArgs.player(j("""{"fit":"zoom"}""")) }
        refused("audio") { ApiArgs.player(j("""{"audio":-1}""")) }
        refused("audio") { ApiArgs.player(j("""{"audio":true}""")) }
    }

    // ---- navigate ---------------------------------------------------------------------------------------------------

    private val cats = listOf("general", "look", "watch")

    @Test fun navigate() {
        assertEquals("start", ApiArgs.navigate(j("{}"), cats).screen)
        assertEquals("series", ApiArgs.navigate(j("""{"screen":"Series"}"""), cats).screen)
        ApiArgs.navigate(j("""{"screen":"series","view":"poster"}"""), cats).let { assertEquals("series", it.screen); assertEquals("poster", it.view) }
        assertEquals("all", ApiArgs.navigate(j("""{"screen":"home","view":"all"}"""), cats).view)
        assertEquals("look", ApiArgs.navigate(j("""{"screen":"settings","category":"look"}"""), cats).category)
        ApiArgs.navigate(j("""{"itemId":"demo:movie"}"""), cats).let { assertEquals("demo:movie", it.itemId); assertNull(it.screen) }
        assertTrue(ApiArgs.navigate(j("""{"back":true}"""), cats).back)
        assertTrue(ApiArgs.navigate(j("""{"home":true}"""), cats).home)
    }

    @Test fun navigateRefusals() {
        refused("view for series") { ApiArgs.navigate(j("""{"screen":"series","view":"all"}"""), cats) }
        refused("view goes with") { ApiArgs.navigate(j("""{"screen":"music","view":"poster"}"""), cats) }
        refused("need a screen") { ApiArgs.navigate(j("""{"view":"poster"}"""), cats) }
        refused("category goes with") { ApiArgs.navigate(j("""{"screen":"watch","category":"look"}"""), cats) }
        refused("category: one of") { ApiArgs.navigate(j("""{"screen":"settings","category":"secret"}"""), cats) }
        refused("stand alone") { ApiArgs.navigate(j("""{"back":true,"screen":"start"}"""), cats) }
        refused("stand alone") { ApiArgs.navigate(j("""{"back":true,"home":true}"""), cats) }
        refused("itemId stands alone") { ApiArgs.navigate(j("""{"itemId":"x","screen":"home"}"""), cats) }
        refused("unknown argument") { ApiArgs.navigate(j("""{"page":"start"}"""), cats) }
    }

    // ---- keys, TV, clients ------------------------------------------------------------------------------------------

    @Test fun keys() {
        val k = ApiArgs.keys(j("""{"keys":["up","OK","back","menu","play_pause"]}"""))
        assertEquals(listOf("up", "ok", "back", "menu", "play_pause"), k.map { it.name })
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, k[0].code)
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, k[1].code)
        assertEquals(KeyEvent.KEYCODE_BACK, k[2].code)
        assertEquals(ApiArgs.MENU, k[3].code)
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, k[4].code)
        assertEquals(1, ApiArgs.keys(j("""{"key":"down"}""")).size)
        refused("unknown key") { ApiArgs.keys(j("""{"keys":["home"]}""")) }
        refused("1 to") { ApiArgs.keys(j("""{"keys":[]}""")) }
        refused("1 to") { ApiArgs.keys(j("""{"keys":[${(1..17).joinToString { "\"up\"" }}]}""")) }
        refused("key names") { ApiArgs.keys(j("""{"keys":[1]}""")) }
    }

    @Test fun tv() {
        assertTrue(ApiArgs.power(j("""{"on":true}""")))
        assertFalse(ApiArgs.power(j("""{"on":"false"}""")))
        refused("on") { ApiArgs.power(j("{}")) }
        assertEquals(30, ApiArgs.volume(j("""{"level":30}""")).level)
        // JSON's "+2" as Home Assistant may write it, and as text.
        assertEquals(2, ApiArgs.volume(j("""{"step":+2}""")).step)
        assertEquals(2, ApiArgs.volume(j("""{"step":"+2"}""")).step)
        assertEquals(-3, ApiArgs.volume(j("""{"step":-3}""")).step)
        assertEquals(true, ApiArgs.volume(j("""{"mute":true}""")).muted)
        refused("level") { ApiArgs.volume(j("""{"level":101}""")) }
        refused("step") { ApiArgs.volume(j("""{"step":0}""")) }
        refused("step") { ApiArgs.volume(j("""{"step":50}""")) }
        refused("exactly one") { ApiArgs.volume(j("""{"level":3,"mute":true}""")) }
    }

    @Test fun clients() {
        assertEquals("Home Assistant", ApiArgs.clientName(j("""{"name":" Home Assistant "}""")))
        refused("name") { ApiArgs.clientName(j("{}")) }
        refused("name") { ApiArgs.clientName(j("""{"name":"${"x".repeat(41)}"}""")) }
        refused("name") { ApiArgs.clientName(j("""{"name":"a\u0007b"}""")) }
        assertEquals("abc_DEF-1", ApiArgs.clientId("abc_DEF-1"))
        refused("client id") { ApiArgs.clientId("../x") }
    }

    // ---- library ----------------------------------------------------------------------------------------------------

    @Test fun libraryDefaultsAndTheQueryItAsks() {
        val a = ApiArgs.library(j("{}"))
        assertNull(a.kind)
        assertEquals(MediaSort.NAME, a.sort)
        assertEquals(ApiArgs.LIBRARY_DEFAULT, a.limit)
        val q = a.mediaQuery(null)
        // Without kind: movies and series together; only the facts the answer shows, the smallest picture.
        assertEquals(MediaKind.OTHER, q.kind)
        assertEquals(setOf(MediaFact.OVERVIEW, MediaFact.GENRES, MediaFact.LAST_PLAYED), q.facts)
        assertEquals(ImageKind.POSTER, q.image)
        assertEquals(0, q.start)
        assertNull(q.search)
        assertNull(q.genre)
    }

    @Test fun libraryArgumentsMapToTheQuery() {
        val a = ApiArgs.library(j("""{"kind":"Series","query":" Aurora ","genre":"Komödie","unplayed":true,"resumable":"true",
            "sort":"played","reversed":"false","year":"2021","limit":30}"""))
        assertEquals("Komödie", a.genre)
        val q = a.mediaQuery("g17")
        assertEquals(MediaKind.SERIES, q.kind)
        assertEquals("Aurora", q.search)
        assertEquals("g17", q.genre)
        assertTrue(q.unplayed)
        assertTrue(q.resumable)
        assertEquals(MediaSort.PLAYED, q.sort)
        assertFalse(q.reversed)
        assertEquals(2021, q.year)
        assertEquals(30, q.limit)
        assertEquals(MediaKind.MOVIE, ApiArgs.library(j("""{"kind":"movie"}""")).mediaQuery(null).kind)
        for (s in ApiArgs.SORTS) assertEquals(s, ApiArgs.library(j("""{"kind":"movie","sort":"$s"}""")).sort.name.lowercase())
    }

    @Test fun libraryQueryParametersAsHomeAssistantSendsThem() {
        // REST: every value a text; an empty one is "not given".
        val a = ApiArgs.library(JSONObject(mapOf("kind" to "", "query" to "", "genre" to "", "unplayed" to "", "sort" to "",
            "year" to "", "limit" to "5")))
        assertNull(a.kind)
        assertNull(a.text)
        assertNull(a.genre)
        assertFalse(a.unplayed)
        assertEquals(MediaSort.NAME, a.sort)
        assertEquals(0, a.year)
        assertEquals(5, a.limit)
        assertNull(ApiArgs.libraryKind(JSONObject(mapOf("kind" to ""))))
        assertEquals(MediaKind.SERIES, ApiArgs.libraryKind(JSONObject(mapOf("kind" to "series"))))
        assertEquals(ApiArgs.LIBRARY_DEFAULT, ApiArgs.continueLimit(j("{}")))
        assertEquals(3, ApiArgs.continueLimit(JSONObject(mapOf("limit" to "3"))))
    }

    @Test fun libraryRefusals() {
        refused("unknown argument 'genres'") { ApiArgs.library(j("""{"genres":"Drama"}""")) }
        refused("kind") { ApiArgs.library(j("""{"kind":"episode"}""")) }
        refused("sort") { ApiArgs.library(j("""{"sort":"random"}""")) }
        refused("limit") { ApiArgs.library(j("""{"limit":31}""")) }
        refused("limit") { ApiArgs.library(j("""{"limit":0}""")) }
        refused("limit") { ApiArgs.continueLimit(j("""{"limit":"lots"}""")) }
        refused("year") { ApiArgs.library(j("""{"year":21}""")) }
        refused("unplayed") { ApiArgs.library(j("""{"unplayed":"yes"}""")) }
        refused("at most") { ApiArgs.library(j("""{"query":"${"x".repeat(201)}"}""")) }
        // A movie's progress and a series' are different things: these two need the kind.
        refused("resumable needs kind") { ApiArgs.library(j("""{"resumable":true}""")) }
        refused("sort played needs kind") { ApiArgs.library(j("""{"sort":"played"}""")) }
        refused("unknown argument") { ApiArgs.libraryKind(j("""{"kind":"movie","limit":3}""")) }
    }

    @Test fun libraryItemIds() {
        assertEquals("0f3c0000000000000000000000000001", ApiArgs.libraryItem(j("""{"itemId":"0f3c0000000000000000000000000001"}""")))
        assertEquals("s0e2.4", ApiArgs.libraryItem(j("""{"itemId":"s0e2.4"}""")))
        refused("itemId") { ApiArgs.libraryItem(j("{}")) }
        refused("itemId") { ApiArgs.libraryItem(j("""{"itemId":"../../Users"}""")) }
        refused("itemId") { ApiArgs.libraryItem(j("""{"itemId":"a b"}""")) }
    }

    @Test fun playedAndFavorite() {
        assertEquals("s0" to true, ApiArgs.itemFlag(j("""{"itemId":"s0","played":true}"""), "played"))
        assertEquals("s0:2" to false, ApiArgs.itemFlag(j("""{"itemId":"s0:2","played":"false"}"""), "played"))
        assertEquals("m1" to true, ApiArgs.itemFlag(j("""{"itemId":"m1","favorite":true}"""), "favorite"))
        refused("played") { ApiArgs.itemFlag(j("""{"itemId":"s0"}"""), "played") }
        refused("played") { ApiArgs.itemFlag(j("""{"itemId":"s0","played":"ja"}"""), "played") }
        refused("itemId") { ApiArgs.itemFlag(j("""{"played":true}"""), "played") }
        refused("itemId") { ApiArgs.itemFlag(j("""{"itemId":"../x","played":true}"""), "played") }
        refused("unknown") { ApiArgs.itemFlag(j("""{"itemId":"s0","favorite":true}"""), "played") }
    }

    @Test fun genresByIdOrNameUmlautsAsTheyCome() {
        val genres = listOf(Genre("g1", "Drama"), Genre("g2", "Komödie"), Genre("g3", "Science-Fiction"), Genre("g4", "Abenteuer"))
        assertEquals("g2", ApiArgs.genreOf("g2", genres)?.id)
        for (n in listOf("Komödie", "komödie", "KOMÖDIE", "Komoedie", "komodie", " Komödie ")) assertEquals(n, "g2", ApiArgs.genreOf(n, genres)?.id)
        assertEquals("g3", ApiArgs.genreOf("science-fiction", genres)?.id)
        assertEquals("g4", ApiArgs.genreOf("abenteuer", genres)?.id)
        assertNull(ApiArgs.genreOf("Western", genres))
        // Movies and series together: each name once.
        val union = ApiArgs.genreUnion(listOf(Genre("g1", "Drama"), Genre("g2", "Komödie")), listOf(Genre("g1", "Drama"), Genre("g9", "Krimi")))
        assertEquals(listOf("Drama", "Komödie", "Krimi"), union.map { it.name })
    }

    // ---- the routes that used to read their own arguments (review 2026-11-28: structure 2, 7; parity 4, 7) ------------

    @Test fun emptyTargetsAreRefused() {
        assertEquals("Netflix", ApiArgs.launch(j("""{"app":" Netflix "}""")))
        assertEquals("com.netflix.ninja", ApiArgs.launch(j("""{"package":"com.netflix.ninja"}""")))
        refused("app missing") { ApiArgs.launch(j("""{}""")) }
        refused("app missing") { ApiArgs.launch(j("""{"app":"  "}""")) }
        assertEquals("ps5", ApiArgs.tvSource(j("""{"target":"ps5"}""")))
        refused("target missing") { ApiArgs.tvSource(j("""{}""")) }
        refused("target missing") { ApiArgs.tvSource(j("""{"target":""}""")) }
        assertEquals("Gute Nacht", ApiArgs.homeScene(j("""{"name":"Gute Nacht"}""")))
        refused("name missing") { ApiArgs.homeScene(j("""{"name":""}""")) }
        assertEquals("light.kitchen", ApiArgs.homeEntity(j("""{"entity":"light.kitchen"}""")))
        refused("entity missing") { ApiArgs.homeEntity(j("""{}""")) }
        refused("unknown argument") { ApiArgs.tvSource(j("""{"target":"ps5","x":1}""")) }
    }

    @Test fun tvKeys() {
        assertEquals(listOf("KEY_HOME", "WAIT:500", "KEY_ENTER"), ApiArgs.tvKeys(j("""{"keys":["KEY_HOME"," WAIT:500 ","KEY_ENTER",""]}""")))
        assertEquals(listOf("KEY_MUTE"), ApiArgs.tvKeys(j("""{"key":"KEY_MUTE"}""")))
        refused("keys missing") { ApiArgs.tvKeys(j("""{}""")) }
        refused("keys missing") { ApiArgs.tvKeys(j("""{"keys":[]}""")) }
        refused("at most 20 keys") { ApiArgs.tvKeys(j("""{"keys":[${(1..21).joinToString { "\"KEY_UP\"" }}]}""")) }
        refused("Not a Samsung key: key_up") { ApiArgs.tvKeys(j("""{"keys":["key_up"]}""")) }
        refused("Not a Samsung key: WAIT:99999") { ApiArgs.tvKeys(j("""{"keys":["WAIT:99999"]}""")) }
    }

    /** `seconds` is checked for REST as for MCP: a bubble of a day kept a 25 fps fairy alive (structure 7). */
    @Test fun fairySay() {
        assertEquals("Hallo" to 6, ApiArgs.fairySay(j("""{"text":"Hallo"}""")))
        assertEquals("Hallo" to 60, ApiArgs.fairySay(j("""{"text":"Hallo","seconds":"60"}""")))
        refused("text missing") { ApiArgs.fairySay(j("""{"text":" "}""")) }
        refused("seconds: 1 to 60") { ApiArgs.fairySay(j("""{"text":"Hallo","seconds":86400}""")) }
        refused("seconds: 1 to 60") { ApiArgs.fairySay(j("""{"text":"Hallo","seconds":0}""")) }
        refused("at most 200") { ApiArgs.fairySay(j("""{"text":"${"x".repeat(201)}"}""")) }
    }

    @Test fun guide() {
        val g = ApiArgs.guide(j("""{"from":"1700000000000","hours":"4"}"""))
        assertEquals(1700000000000L, g.from)
        assertEquals(4, g.hours)
        assertNull(ApiArgs.guide(j("""{"from":"","hours":""}""")).from)
        refused("hours: 1 to 6") { ApiArgs.guide(j("""{"hours":"12"}""")) }
        refused("hours: a whole number") { ApiArgs.guide(j("""{"hours":"abc"}""")) }
    }

    @Test fun music() {
        val a = ApiArgs.musicItem(j("""{"uri":"spotify:album:x","title":"X","device":"d1"}"""))
        assertEquals("spotify:album:x", a.item.uri)
        assertEquals("d1", a.device)
        assertNull(a.service)
        refused("uri missing") { ApiArgs.musicItem(j("""{"title":"X"}""")) }
        assertEquals(ch.pburkhalter.navitv.core.MusicControl.NEXT, ApiArgs.musicControl(j("""{"action":"next"}""")).first)
        refused("action: one of") { ApiArgs.musicControl(j("""{"action":"louder"}""")) }
        refused("action missing") { ApiArgs.musicControl(j("""{}""")) }
        refused("device missing") { ApiArgs.musicTransfer(j("""{"service":"spotify"}""")) }
    }

    @Test fun speaker() {
        val send = ApiArgs.speaker(j("""{"speaker":"media_player.living","action":"send"}"""))
        assertEquals("media_player.living", send.speaker)
        assertEquals("send", send.action)
        assertNull(send.uri)
        assertEquals("spotify:album:x", ApiArgs.speaker(j("""{"speaker":"media_player.living","action":"send","uri":"spotify:album:x"}""")).uri)
        assertEquals(35, ApiArgs.speaker(j("""{"speaker":"media_player.living","action":"volume","volume":35}""")).volume)
        assertEquals(listOf("media_player.kitchen"), ApiArgs.speaker(j("""{"speaker":"media_player.living","action":"group","members":["media_player.kitchen"]}""")).members)
        assertEquals("next", ApiArgs.speaker(j("""{"speaker":"media_player.living","action":"NEXT"}""")).action)
        refused("speaker missing") { ApiArgs.speaker(j("""{"action":"play"}""")) }
        refused("speaker: letters") { ApiArgs.speaker(j("""{"speaker":"a b","action":"play"}""")) }
        refused("action: one of") { ApiArgs.speaker(j("""{"speaker":"media_player.x","action":"louder"}""")) }
        refused("volume: 0 to 100") { ApiArgs.speaker(j("""{"speaker":"media_player.x","action":"volume","volume":120}""")) }
        refused("volume: 0 to 100") { ApiArgs.speaker(j("""{"speaker":"media_player.x","action":"volume"}""")) }
        refused("members missing") { ApiArgs.speaker(j("""{"speaker":"media_player.x","action":"group"}""")) }
        refused("members: speaker ids") { ApiArgs.speaker(j("""{"speaker":"media_player.x","action":"group","members":["a b"]}""")) }
        refused("uri only with send") { ApiArgs.speaker(j("""{"speaker":"media_player.x","action":"play","uri":"spotify:album:x"}""")) }
        refused("unknown") { ApiArgs.speaker(j("""{"speaker":"media_player.x","action":"play","room":"x"}""")) }
    }

    @Test fun setupInput() {
        assertEquals(Triple("jellyfin", "url", "http://x:8096"), ApiArgs.setupInput(j("""{"plugin":"jellyfin","key":"url","value":" http://x:8096 "}""")))
        assertEquals(Triple("jellyfin", "sign_out", ""), ApiArgs.setupInput(j("""{"plugin":"jellyfin","key":"sign_out"}""")))
        // Tokens are long (a Nintendo session token is several hundred characters).
        assertEquals(900, ApiArgs.setupInput(j("""{"plugin":"nintendo","key":"session","value":"${"a".repeat(900)}"}""")).third.length)
        refused("plugin missing") { ApiArgs.setupInput(j("""{"key":"url"}""")) }
        refused("key missing") { ApiArgs.setupInput(j("""{"plugin":"jellyfin"}""")) }
        refused("value: a text") { ApiArgs.setupInput(j("""{"plugin":"jellyfin","key":"url","value":5}""")) }
    }

    // ---- requests (H2) --------------------------------------------------------------------------------------------------

    @Test fun requestTitles() {
        val q = ApiArgs.request(j("""{"query":" Dune ","kind":"movie"}"""))
        assertEquals("Dune", q.query)
        assertEquals(MediaKind.MOVIE, q.kind)
        assertNull(q.seasons)
        assertFalse(q.is4k)
        val s = ApiArgs.request(j("""{"tmdbId":1399,"kind":"series","seasons":[3,"2",3],"is4k":"true"}"""))
        assertEquals(1399, s.tmdbId)
        assertEquals(listOf(2, 3), s.seasons)
        assertTrue(s.is4k)
        refused("query or tmdbId") { ApiArgs.request(j("{}")) }
        refused("query or tmdbId") { ApiArgs.request(j("""{"query":"x","tmdbId":1,"kind":"movie"}""")) }
        refused("needs kind") { ApiArgs.request(j("""{"tmdbId":5}""")) }
        refused("tmdbId") { ApiArgs.request(j("""{"tmdbId":-5,"kind":"movie"}""")) }
        refused("only for a series") { ApiArgs.request(j("""{"tmdbId":5,"kind":"movie","seasons":[1]}""")) }
        refused("seasons") { ApiArgs.request(j("""{"tmdbId":5,"kind":"series","seasons":[0]}""")) }
        refused("seasons") { ApiArgs.request(j("""{"tmdbId":5,"kind":"series","seasons":[]}""")) }
        refused("unknown argument") { ApiArgs.request(j("""{"query":"x","season":1}""")) }
    }
}
