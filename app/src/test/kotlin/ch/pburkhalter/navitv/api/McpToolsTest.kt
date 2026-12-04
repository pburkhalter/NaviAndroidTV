package ch.pburkhalter.navitv.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolsTest {
    private val tools = McpTools.base(listOf("start", "watch", "series", "home", "settings", "phone"), listOf("general", "look"))
    private fun tool(name: String) = tools.first { it.name == name }
    private fun props(name: String) = tool(name).schema.getJSONObject("properties")
    private fun JSONArray.strings() = (0 until length()).map { get(it).toString() }

    @Test fun theContract() {
        val names = tools.map { it.name }
        assertEquals("names are unique", names.size, names.toSet().size)
        for (n in listOf("navi_get_state", "navi_open_screen", "navi_play_media", "navi_player_state", "navi_player_control",
            "navi_keys", "navi_tv_power", "navi_tv_volume", "navi_tv_state", "navi_tv_source", "navi_launch_app", "navi_list_apps",
            "navi_fairy_say", "navi_home_scene", "navi_tv_guide", "navi_setup_list", "navi_setup_input",
            "navi_library_search", "navi_library_genres", "navi_continue_watching", "navi_item_details", "navi_set_played",
            "navi_set_favorite", "navi_profiles", "navi_switch_profile")) {
            assertTrue("$n is offered", n in names)
        }
        for (t in tools) assertTrue("${t.name} starts with navi_", t.name.startsWith("navi_"))
    }

    @Test fun schemasAreWellFormed() {
        for (t in tools) {
            val s = t.schema
            assertEquals(t.name, "object", s.getString("type"))
            assertEquals(t.name, false, s.getBoolean("additionalProperties"))
            assertTrue("${t.name} says what it does", t.description.length > 20)
            val p = s.getJSONObject("properties")
            for (r in s.getJSONArray("required").strings()) assertTrue("${t.name}: required $r is a property", p.has(r))
            for (k in p.keys()) {
                val o = p.getJSONObject(k)
                assertTrue("${t.name}.$k has a description", o.optString("description").isNotEmpty())
                assertTrue("${t.name}.$k has a type", o.has("type") || o.has("anyOf"))
            }
        }
    }

    @Test fun argumentsMatchTheParser() {
        // Every argument a schema names is one ApiArgs takes (it refuses unknown ones).
        val samples = mapOf(
            "navi_play_media" to { o: JSONObject -> ApiArgs.play(o.put("query", "x")) },
            "navi_player_control" to { o: JSONObject -> ApiArgs.player(o) },
            "navi_omni" to { o: JSONObject -> ApiArgs.omni(o) },
            "navi_open_screen" to { o: JSONObject -> ApiArgs.navigate(o, listOf("general")) },
            "navi_tv_volume" to { o: JSONObject -> ApiArgs.volume(o) },
            "navi_library_search" to { o: JSONObject -> ApiArgs.library(o) },
            "navi_library_genres" to { o: JSONObject -> ApiArgs.libraryKind(o) },
            "navi_continue_watching" to { o: JSONObject -> ApiArgs.continueLimit(o) },
            "navi_item_details" to { o: JSONObject -> ApiArgs.libraryItem(o) },
            "navi_set_played" to { o: JSONObject -> ApiArgs.itemFlag(o, "played") },
            "navi_set_favorite" to { o: JSONObject -> ApiArgs.itemFlag(o, "favorite") },
            "navi_switch_profile" to { o: JSONObject -> ApiArgs.profileId(o) },
        )
        for ((name, parse) in samples) for (k in props(name).keys()) {
            try { parse(JSONObject().put(k, JSONObject.NULL)) } catch (e: ApiError) {
                assertTrue("$name: '$k' is known to the parser (${e.message})", !e.message.orEmpty().contains("unknown argument"))
            }
        }
    }

    @Test fun enumsFollowThePlayer() {
        val pc = props("navi_player_control")
        assertEquals(PlayerAction.entries.map { it.id }, pc.getJSONObject("action").getJSONArray("enum").strings())
        assertEquals(listOf("fit", "fill", "stretch"), pc.getJSONObject("fit").getJSONArray("enum").strings())
        assertEquals(6, pc.getJSONObject("speed").getJSONArray("enum").length())
        val quality = pc.getJSONObject("quality").getJSONArray("anyOf")
        assertEquals(listOf("original", "auto"), quality.getJSONObject(0).getJSONArray("enum").strings())
        assertEquals(listOf("40", "20", "10", "6", "4", "2"), quality.getJSONObject(1).getJSONArray("enum").strings())
        assertEquals(ApiArgs.KEYS.keys.toList(), props("navi_keys").getJSONObject("keys").getJSONObject("items").getJSONArray("enum").strings())
        assertEquals(listOf("general", "look"), props("navi_open_screen").getJSONObject("category").getJSONArray("enum").strings())
        assertEquals(listOf("on"), tool("navi_tv_power").schema.getJSONArray("required").strings())
    }

    @Test fun libraryToolsSayWhatTheParserTakes() {
        val ls = props("navi_library_search")
        assertEquals(setOf("kind", "query", "genre", "unplayed", "resumable", "sort", "reversed", "year", "limit"), ls.keys().asSequence().toSet())
        assertEquals(listOf("movie", "series"), ls.getJSONObject("kind").getJSONArray("enum").strings())
        assertEquals(listOf("name", "added", "released", "rating", "played"), ls.getJSONObject("sort").getJSONArray("enum").strings())
        assertEquals(ApiArgs.LIBRARY_MAX, ls.getJSONObject("limit").getInt("maximum"))
        assertEquals(1, ls.getJSONObject("limit").getInt("minimum"))
        assertEquals(0, tool("navi_library_search").schema.getJSONArray("required").length())
        assertEquals(listOf("movie", "series"), props("navi_library_genres").getJSONObject("kind").getJSONArray("enum").strings())
        assertEquals(ApiArgs.LIBRARY_MAX, props("navi_continue_watching").getJSONObject("limit").getInt("maximum"))
        assertEquals(listOf("itemId"), tool("navi_item_details").schema.getJSONArray("required").strings())
        // Every value the schema offers, the parser takes.
        for (k in ApiArgs.KINDS) for (s in ApiArgs.SORTS) ApiArgs.library(JSONObject().put("kind", k).put("sort", s).put("limit", ApiArgs.LIBRARY_MAX))
    }
}
