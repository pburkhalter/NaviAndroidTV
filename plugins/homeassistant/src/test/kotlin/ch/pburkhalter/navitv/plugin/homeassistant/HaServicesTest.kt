package ch.pburkhalter.navitv.plugin.homeassistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HaServicesTest {
    private fun assertCall(c: ServiceCall?, path: String, body: String) {
        requireNotNull(c)
        assertEquals(path, c.path)
        // Compare as parsed JSON (key order does not matter), exactly as it goes over the wire.
        assertEquals(canon(JSONObject(body)), canon(JSONObject(c.data.toString())))
    }

    private fun canon(o: JSONObject) = o.keys().asSequence().sorted().joinToString(",") { "$it=${o.get(it)}" }

    @Test fun aSceneRunsOnlyASceneLikeEntityItsNaturalWay() {
        assertCall(HaServices.scene("", "script.mood_light"), "/api/services/script/turn_on", """{"entity_id":"script.mood_light"}""")
        assertCall(HaServices.scene("", "scene.abend"), "/api/services/scene/turn_on", """{"entity_id":"scene.abend"}""")
        assertCall(HaServices.scene("", "automation.gute_nacht"), "/api/services/automation/trigger", """{"entity_id":"automation.gute_nacht"}""")
        assertCall(HaServices.scene("", "input_button.klingel"), "/api/services/input_button/press", """{"entity_id":"input_button.klingel"}""")
        assertCall(HaServices.scene("", "light.a"), "/api/services/light/toggle", """{"entity_id":"light.a"}""")
        assertCall(HaServices.scene("input_boolean.turn_on", "input_boolean.night_mode"), "/api/services/input_boolean/turn_on",
            """{"entity_id":"input_boolean.night_mode"}""")
        assertCall(HaServices.scene("script.turn_on", "script.a"), "/api/services/script/turn_on", """{"entity_id":"script.a"}""")
        assertCall(HaServices.scene("switch.turn_off", "switch.a"), "/api/services/switch/turn_off", """{"entity_id":"switch.a"}""")
        // Never through a scene: other domains, other services, a service of another domain, no entity.
        assertNull(HaServices.scene("", "lock.haustuer"))
        assertNull(HaServices.scene("lock.unlock", "lock.haustuer"))
        assertNull(HaServices.scene("", "cover.garage"))
        assertNull(HaServices.scene("", "alarm_control_panel.home"))
        assertNull(HaServices.scene("homeassistant.restart", ""))
        assertNull(HaServices.scene("homeassistant.restart", "script.a"))
        assertNull(HaServices.scene("shell_command.wipe", "script.a"))
        assertNull(HaServices.scene("script.turn_off", "script.a"))
        assertNull(HaServices.scene("light.turn_on", "switch.a"))
        assertNull(HaServices.scene("scene.turn_on", "scene."))
    }

    @Test fun turnByDomain() {
        assertCall(HaServices.turn("light.a", true), "/api/services/light/turn_on", """{"entity_id":"light.a"}""")
        assertCall(HaServices.turn("switch.a", false), "/api/services/switch/turn_off", """{"entity_id":"switch.a"}""")
        assertCall(HaServices.turn("fan.a", true), "/api/services/fan/turn_on", """{"entity_id":"fan.a"}""")
        assertCall(HaServices.turn("media_player.tv", false), "/api/services/media_player/turn_off", """{"entity_id":"media_player.tv"}""")
        assertCall(HaServices.turn("cover.a", true), "/api/services/cover/open_cover", """{"entity_id":"cover.a"}""")
        assertCall(HaServices.turn("cover.a", false), "/api/services/cover/close_cover", """{"entity_id":"cover.a"}""")
        assertCall(HaServices.turn("script.a", false), "/api/services/script/turn_off", """{"entity_id":"script.a"}""")
        assertCall(HaServices.turn("scene.a", true), "/api/services/scene/turn_on", """{"entity_id":"scene.a"}""")
        assertCall(HaServices.turn("button.a", true), "/api/services/button/press", """{"entity_id":"button.a"}""")
        assertNull(HaServices.turn("scene.a", false))
        assertNull(HaServices.turn("sensor.a", true))
    }

    @Test fun climateTurnUsesHvacModesWithoutTurnOnSupport() {
        val full = JSONObject().put("supported_features", 385).put("hvac_modes", JSONArray(listOf("off", "heat")))
        assertCall(HaServices.turn("climate.a", true, full), "/api/services/climate/turn_on", """{"entity_id":"climate.a"}""")
        assertCall(HaServices.turn("climate.a", false, full), "/api/services/climate/turn_off", """{"entity_id":"climate.a"}""")
        val old = JSONObject().put("supported_features", 1).put("hvac_modes", JSONArray(listOf("off", "cool", "heat")))
        assertCall(HaServices.turn("climate.a", true, old), "/api/services/climate/set_hvac_mode", """{"entity_id":"climate.a","hvac_mode":"heat"}""")
        assertCall(HaServices.turn("climate.a", false, old), "/api/services/climate/set_hvac_mode", """{"entity_id":"climate.a","hvac_mode":"off"}""")
        assertCall(HaServices.turn("climate.a", true, null), "/api/services/climate/turn_on", """{"entity_id":"climate.a"}""")
    }

    @Test fun levelByDomain() {
        assertCall(HaServices.level("light.a", 55), "/api/services/light/turn_on", """{"entity_id":"light.a","brightness_pct":55}""")
        assertCall(HaServices.level("light.a", 0), "/api/services/light/turn_off", """{"entity_id":"light.a"}""")
        assertCall(HaServices.level("light.a", 150), "/api/services/light/turn_on", """{"entity_id":"light.a","brightness_pct":100}""")
        assertCall(HaServices.level("cover.a", 30), "/api/services/cover/set_cover_position", """{"entity_id":"cover.a","position":30}""")
        assertCall(HaServices.level("cover.a", -5), "/api/services/cover/set_cover_position", """{"entity_id":"cover.a","position":0}""")
        assertCall(HaServices.level("fan.a", 40), "/api/services/fan/set_percentage", """{"entity_id":"fan.a","percentage":40}""")
        assertCall(HaServices.level("fan.a", 0), "/api/services/fan/turn_off", """{"entity_id":"fan.a"}""")
        assertCall(HaServices.level("media_player.tv", 25), "/api/services/media_player/volume_set", """{"entity_id":"media_player.tv","volume_level":0.25}""")
        assertNull(HaServices.level("switch.a", 50))
    }

    @Test fun target() {
        assertCall(HaServices.target("climate.a", 21.5), "/api/services/climate/set_temperature", """{"entity_id":"climate.a","temperature":21.5}""")
        assertNull(HaServices.target("light.a", 21.5))
    }
}
