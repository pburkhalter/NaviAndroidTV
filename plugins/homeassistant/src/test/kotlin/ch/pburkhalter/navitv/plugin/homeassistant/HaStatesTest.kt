package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature.ACTIVATE
import ch.pburkhalter.navitv.core.HomeFeature.LEVEL
import ch.pburkhalter.navitv.core.HomeFeature.TARGET
import ch.pburkhalter.navitv.core.HomeFeature.TOGGLE
import ch.pburkhalter.navitv.core.WeatherCondition
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class HaStatesTest {
    companion object {
        @BeforeClass @JvmStatic fun texts() = Fixtures.english()
    }

    private val raws = Fixtures.states()

    private fun map(id: String, area: String? = null): EntityState {
        val raw = raws.getValue(id)
        return HaStates.map(id, raw, HaStates.membersOn(id, raw, raws), "°C", area)
    }

    @Test fun dimmableLightOnWithColourTemperature() {
        val s = map("light.stube_deckenlicht", area = "Stube")
        assertEquals("Deckenlicht", s.name)  // the room's name cut off
        assertEquals(75, s.level)  // 191 / 255
        assertEquals("75%", s.display)
        assertEquals("Warm white", s.detail)
        assertEquals(setOf(TOGGLE, LEVEL), s.controls)
        assertTrue(s.active)
        assertTrue(s.available)
        assertNull(s.target)
    }

    @Test fun dimmableLightOffHasLevelZero() {
        val s = map("light.leselampe")
        assertEquals("Leselampe", s.name)
        assertEquals(0, s.level)
        assertEquals("off", s.display)
        assertNull(s.detail)
        assertEquals(setOf(TOGGLE, LEVEL), s.controls)
        assertFalse(s.active)
    }

    @Test fun onOffLightHasNoLevel() {
        val s = map("light.nachtlicht")
        assertEquals(setOf(TOGGLE), s.controls)
        assertNull(s.level)
        assertEquals("on", s.display)
    }

    @Test fun colourLight() {
        assertEquals("Colour", map("light.farbband").detail)
        assertEquals(100, map("light.farbband").level)
    }

    @Test fun lightGroupCountsMembersOn() {
        val s = map("light.stube_alle")
        assertEquals("1 on", s.display)  // the ceiling light is on, the reading lamp off
        assertEquals(75, s.level)
        assertEquals(listOf("light.stube_deckenlicht", "light.leselampe"), HaStates.groupMembers("light.stube_alle", raws["light.stube_alle"]))
    }

    @Test fun coverWithPosition() {
        val s = map("cover.stube_jalousie", area = "Stube")
        assertEquals("Jalousie", s.name)
        assertEquals(40, s.level)
        assertEquals("40%", s.display)
        assertEquals("Position", s.detail)
        assertEquals(setOf(TOGGLE, LEVEL), s.controls)
        assertTrue(s.active)  // open
    }

    @Test fun coverWithoutPosition() {
        val s = map("cover.garagentor")
        assertEquals("closed", s.display)
        assertEquals(setOf(TOGGLE), s.controls)
        assertNull(s.level)
        assertNull(s.detail)
        assertFalse(s.active)
    }

    @Test fun climate() {
        val s = map("climate.stube_thermostat")
        assertEquals(21.0, s.target)
        assertEquals(20.4, s.current)
        assertEquals(5.0, s.min)
        assertEquals(25.0, s.max)
        assertEquals(0.5, s.step)
        assertEquals("°C", s.unit)
        assertEquals("Heat", s.detail)
        assertEquals("20.4 °C", s.display)
        assertEquals("20°", s.value)
        assertEquals(setOf(TOGGLE, TARGET), s.controls)
        assertTrue(s.active)
        assertNull(s.level)
    }

    @Test fun climateStepDefaultsByUnit() {
        val raw = RawState("heat", JSONObject().put("temperature", 70).put("supported_features", 1))
        assertEquals(1.0, HaStates.map("climate.x", raw, unit = "°F").step)
        assertEquals(0.5, HaStates.map("climate.x", raw, unit = "°C").step)
        assertEquals(setOf(TARGET), HaStates.map("climate.x", raw).controls)
    }

    @Test fun unavailableClimateKeepsItsControlsButNoValues() {
        val s = map("climate.klimaanlage")
        assertFalse(s.available)
        assertFalse(s.active)
        assertEquals("not connected", s.display)
        assertNull(s.target)
        assertNull(s.detail)
        assertEquals(setOf(TOGGLE, TARGET), s.controls)
    }

    @Test fun fan() {
        val s = map("fan.ventilator")
        assertEquals(66, s.level)
        assertEquals("66%", s.display)
        assertEquals(setOf(TOGGLE, LEVEL), s.controls)
    }

    @Test fun mediaPlayer() {
        val s = map("media_player.fernseher")
        assertEquals(25, s.level)
        assertEquals("playing", s.display)
        assertEquals("Abendnachrichten", s.detail)
        assertEquals(setOf(TOGGLE, LEVEL), s.controls)
        assertTrue(s.active)
    }

    @Test fun scenesAndScriptsAreAvailableAlthoughUnknown() {
        val scene = map("scene.alles_aus")
        assertTrue(scene.available)
        assertEquals("", scene.display)
        assertEquals(setOf(ACTIVATE), scene.controls)
        val script = map("script.guten_morgen")
        assertTrue(script.available)
        assertEquals(setOf(ACTIVATE), script.controls)
        // A scene's entity_id attribute lists what it sets; it is no light group.
        assertNull(HaStates.membersOn("scene.alles_aus", raws.getValue("scene.alles_aus"), raws))
    }

    @Test fun sceneMembersOnlyForScenes() {
        assertEquals(listOf("light.stube_deckenlicht", "cover.stube_jalousie"), HaStates.sceneMembers("scene.stube_filmabend", raws["scene.stube_filmabend"]))
        assertEquals(emptyList<String>(), HaStates.sceneMembers("scene.stube_entspannen", raws["scene.stube_entspannen"]))
        // A light group's entity_id lists members, but it is no scene; scripts carry no steps.
        assertEquals(emptyList<String>(), HaStates.sceneMembers("light.stube_alle", raws["light.stube_alle"]))
        assertEquals(emptyList<String>(), HaStates.sceneMembers("script.guten_morgen", raws["script.guten_morgen"]))
        assertEquals(emptyList<String>(), HaStates.sceneMembers("scene.missing", null))
    }

    @Test fun weather() {
        val s = map("weather.zuhause")
        assertEquals(t("homeassistant.weather.partly_cloudy"), s.display.substringAfter(" · "))
        assertEquals("12°", s.value)
        assertEquals("partly_cloudy_day", s.icon)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, s.weather)
        assertEquals("the condition on its own, for Start's card", t("homeassistant.weather.partly_cloudy"), s.weatherText)
        assertFalse(s.weatherNight)
        assertEquals(emptySet<Any>(), s.controls)
    }

    @Test fun weatherConditions() {
        val all = mapOf(
            "sunny" to WeatherCondition.CLEAR, "clear-night" to WeatherCondition.CLEAR,
            "partlycloudy" to WeatherCondition.PARTLY_CLOUDY, "windy" to WeatherCondition.PARTLY_CLOUDY,
            "cloudy" to WeatherCondition.CLOUDY, "windy-variant" to WeatherCondition.CLOUDY, "exceptional" to WeatherCondition.CLOUDY,
            "fog" to WeatherCondition.FOG, "rainy" to WeatherCondition.RAIN, "pouring" to WeatherCondition.RAIN,
            "snowy-rainy" to WeatherCondition.SLEET, "hail" to WeatherCondition.SLEET, "snowy" to WeatherCondition.SNOW,
            "lightning" to WeatherCondition.THUNDER, "lightning-rainy" to WeatherCondition.THUNDER, "tornado" to WeatherCondition.CLOUDY,
        )
        for ((state, c) in all) assertEquals(state, c, HaStates.condition(state))
        val night = HaStates.map("weather.x", RawState("clear-night", JSONObject().put("temperature", 4.2)))
        assertEquals(WeatherCondition.CLEAR, night.weather)
        assertTrue(night.weatherNight)
        // Unavailable: no condition (the card shows Zuhause's own art).
        assertNull(HaStates.map("weather.x", RawState("unavailable", JSONObject())).weather)
        assertNull(HaStates.map("weather.x", RawState("unavailable", JSONObject())).weatherText)
        assertNull(HaStates.map("light.x", RawState("on", JSONObject())).weatherText)
        assertNull(map("light.stube_deckenlicht").weather)
    }

    @Test fun switchOff() {
        val s = map("switch.steckdose")
        assertEquals("off", s.display)
        assertEquals(setOf(TOGGLE), s.controls)
        assertFalse(s.active)
    }

    @Test fun stripPrefix() {
        assertEquals("Deckenlicht", HaStates.stripPrefix("Stube Deckenlicht", "Stube"))
        assertEquals("Deckenlicht", HaStates.stripPrefix("Stube: Deckenlicht", "Stube"))
        assertEquals("Deckenlicht", HaStates.stripPrefix("stube deckenlicht", "Stube"))
        assertEquals("Stubenlicht", HaStates.stripPrefix("Stubenlicht", "Stube"))  // no word boundary
        assertEquals("Stube", HaStates.stripPrefix("Stube", "Stube"))  // nothing would remain
        assertEquals("Stube ", HaStates.stripPrefix("Stube ", "Stube"))
    }

    @Test fun validIds() {
        assertTrue(HaStates.validId("light.stube_deckenlicht"))
        assertTrue(HaStates.validId("sensor.temp_2"))
        assertFalse(HaStates.validId("light"))
        assertFalse(HaStates.validId("Light.Stube"))
        assertFalse(HaStates.validId("light.stube__licht"))
        assertFalse(HaStates.validId("light._stube"))
        assertFalse(HaStates.validId("light.stube_"))
        assertFalse(HaStates.validId("light.stube licht"))
    }

    @Test fun kindsFromTheDomain() {
        // Every state carries its kind; the launcher never reads the domain from the id.
        val expected = mapOf(
            "light.stube_deckenlicht" to DeviceKind.LIGHT, "cover.stube_jalousie" to DeviceKind.COVER,
            "climate.stube_thermostat" to DeviceKind.CLIMATE, "fan.ventilator" to DeviceKind.FAN,
            "media_player.fernseher" to DeviceKind.MEDIA, "switch.steckdose" to DeviceKind.SWITCH,
            "weather.zuhause" to DeviceKind.WEATHER, "scene.alles_aus" to DeviceKind.SCENE,
            "script.guten_morgen" to DeviceKind.SCRIPT,
        )
        for ((id, kind) in expected) assertEquals(id, kind, map(id).kind)
        assertEquals(DeviceKind.SWITCH, HaStates.kind("input_boolean.night_mode"))
        assertEquals(DeviceKind.SWITCH, HaStates.kind("group.lights"))
        assertEquals(DeviceKind.SENSOR, HaStates.kind("binary_sensor.presence"))
        assertEquals(DeviceKind.SENSOR, HaStates.kind("sensor.temperature"))
        assertEquals(DeviceKind.BUTTON, HaStates.kind("input_button.ring"))
        assertEquals(DeviceKind.CLIMATE, HaStates.kind("water_heater.boiler"))
        assertEquals(DeviceKind.OTHER, HaStates.kind("vacuum.robi"))
        assertEquals(DeviceKind.OTHER, HaStates.kind("nodomain"))
    }

    @Test fun anOptimisticCopyKeepsEverythingElse() {
        val a = map("light.stube_deckenlicht", area = "Stube")
        val b = a.copy(active = false, level = 0)
        assertEquals(a.copy(active = b.active, level = b.level), b)
        assertEquals(a.name, b.name)
        assertEquals(a.kind, b.kind)
        assertEquals(a.controls, b.controls)
        assertFalse(HaStates.same(a, b))
    }

    @Test fun sameIgnoresNothingTheLauncherShows() {
        val a = map("light.stube_deckenlicht")
        assertTrue(HaStates.same(a, map("light.stube_deckenlicht")))
        assertFalse(HaStates.same(null, a))
        assertFalse(HaStates.same(a, map("light.stube_deckenlicht", area = "Stube")))  // the name differs
    }

    @Test fun jsonNullAttributesCountAsMissing() {
        // Diffs carry JSON nulls ("brightness": null when a light goes off).
        val raw = RawState("on", JSONObject().put("brightness", JSONObject.NULL).put("supported_color_modes", org.json.JSONArray().put("brightness")).put("friendly_name", JSONObject.NULL))
        val s = HaStates.map("light.x", raw)
        assertNull(s.level)
        assertNull(s.name)
        assertEquals("on", s.display)
    }
}
