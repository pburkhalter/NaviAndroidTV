package ch.pburkhalter.navitv.data

import ch.pburkhalter.navitv.core.I18n
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConfigPatchTest {
    private fun problem(s: String) = ConfigPatch.problem(JSONObject(s))

    @Test fun patchesThatMayBeApplied() {
        assertNull(problem("""{"ui":{"startStyle":"design"}}"""))
        assertNull(problem("""{"keys":{"enabled":true}}"""))
        assertNull(problem("""{"keys":{"map":null}}"""))
        assertNull(problem("""{"keys":{"map":[{"code":3,"short":"navi:live","long":"live"}]}}"""))
        assertNull(problem("""{"keys":null}"""))
        assertNull(problem("""{"start":["watch","music","play","home","settings"]}"""))
        assertNull(problem("""{"start":[]}"""))
        assertNull(problem("""{"start":null}"""))
    }

    /** Start shows pages only: a section (`live`) or an unknown key would be dropped without a word. */
    @Test fun startListsPagesOnly() {
        assertEquals("start: 'live' is not a page Start can show (sections but movies and series open from Ansehen); possible: " +
            "watch, movies, series, music, play, apps, home, settings", problem("""{"start":["watch","live"]}"""))
        // Filme and Serien may be cards of their own (owner 2026-11-29).
        assertNull(problem("""{"start":["watch","movies","series","music"]}"""))
        assertNotNull(problem("""{"start":["start"]}"""))
        assertNotNull(problem("""{"start":["nope"]}"""))
        assertNotNull(problem("""{"start":"watch"}"""))
        assertNotNull(problem("""{"start":[1]}"""))
    }

    /** C2: a map that would break the key filter, or a version that would put the config aside, never gets stored. */
    @Test fun refusedPatches() {
        assertNotNull(problem("""{"keys":{"map":[{"code":"x"}]}}"""))
        assertNotNull(problem("""{"keys":{"map":"navi"}}"""))
        assertNotNull(problem("""{"keys":{"map":[1]}}"""))
        assertNotNull(problem("""{"version":1}"""))
        assertNotNull(problem("""{"version":null}"""))
    }

    @Test fun mergeKeepsWhatThePatchDoesNotName() {
        val dst = JSONObject("""{"ui":{"startStyle":"cards","language":"de"},"start":["watch"],"plugins":{"jellyfin":{"url":"u","userId":"x"}}}""")
        var wrapped = 0
        ConfigPatch.merge(dst, JSONObject("""{"ui":{"startStyle":"design"},"start":["music","play"],"plugins":{"jellyfin":{"userId":null}},"home":{"tiles":[]}}""")) {
            wrapped++; it
        }
        assertEquals("design", dst.getJSONObject("ui").getString("startStyle"))
        assertEquals("de", dst.getJSONObject("ui").getString("language"))
        assertEquals(2, dst.getJSONArray("start").length())
        assertEquals("u", dst.getJSONObject("plugins").getJSONObject("jellyfin").getString("url"))
        assertFalse(dst.getJSONObject("plugins").getJSONObject("jellyfin").has("userId"))
        assertTrue(dst.has("home"))
        // Only objects new to the document are wrapped (guarded by the config's lock).
        assertEquals(1, wrapped)
    }

    /** The defaults are built only when a key is missing: the list of their keys must match them. */
    @Test fun defaultKeysMatchTheDefaults() {
        val texts = HashMap<String, String>()
        for (path in listOf("src/main/assets/i18n/en.json", "../core/src/main/assets/i18n/core/en.json")) {
            val o = JSONObject(File(path).readText())
            for (k in o.keys()) texts[k] = o.getString(k)
        }
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
        val d = Config.defaults()
        assertEquals(Config.DEFAULT_KEYS.toSet(), d.keys().asSequence().toSet())
        assertEquals(Config.VERSION, d.getInt("version"))
        assertTrue(d.getJSONObject("box").getBoolean("showOnOpen"))
        assertFalse(d.getJSONObject("plugins").has("cec"))
        // Nothing of one household (2026-11-27): no inputs, box input, Zuhause weather or scenes, service addresses; and
        // no tiles any more (2026-11-28).
        assertEquals(0, d.getJSONArray("sources").length())
        assertEquals("", d.getJSONObject("box").getString("source"))
        assertFalse(d.getJSONObject("home").has("tiles"))
        assertFalse(d.getJSONObject("home").has("weather"))
        assertEquals(0, d.getJSONObject("home").getJSONArray("scenes").length())
        assertEquals(0, d.getJSONObject("plugins").length())
    }

    /** Review 2026-11-28 (security S2): a scene is what the home plugin lets run as one; an entity is required. */
    @Test fun scenesFollowTheHomeRule() {
        val rule = { action: String, entity: String -> if (action == "lock.unlock") "'$action' is not a scene action for '$entity'" else null }
        assertNull(ConfigPatch.sceneProblem(JSONObject("""{"home":{"scenes":[{"label":"Nacht","service":"","entity":"script.nacht"}]}}"""), rule))
        assertNull(ConfigPatch.sceneProblem(JSONObject("""{"ui":{"startStyle":"design"}}"""), rule))
        assertNull(ConfigPatch.sceneProblem(JSONObject("""{"home":{"scenes":null}}"""), rule))
        assertEquals("home.scenes[1]: 'lock.unlock' is not a scene action for 'lock.door'", ConfigPatch.sceneProblem(JSONObject(
            """{"home":{"scenes":[{"label":"a","entity":"scene.a"},{"label":"x","service":"lock.unlock","entity":"lock.door"}]}}"""), rule))
        assertEquals("home.scenes[0]: entity missing",
            ConfigPatch.sceneProblem(JSONObject("""{"home":{"scenes":[{"label":"x","service":"homeassistant.restart"}]}}"""), rule))
        assertEquals("home.scenes: must be a list of scenes", ConfigPatch.sceneProblem(JSONObject("""{"home":{"scenes":"x"}}"""), rule))
    }
}
