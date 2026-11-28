package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.I18n
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File

/** How devices read, from [EntityState]'s fields (English texts; tests run in the module directory). */
class HomeTextTest {
    @Before fun english() {
        val texts = HashMap<String, String>()
        for (path in listOf("src/main/assets/i18n/en.json", "../core/src/main/assets/i18n/core/en.json")) {
            val o = JSONObject(File(path).readText())
            for (k in o.keys()) texts[k] = o.getString(k)
        }
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
    }

    private val dimmable = setOf(HomeFeature.TOGGLE, HomeFeature.LEVEL)
    private fun light(on: Boolean, level: Int?, available: Boolean = true) =
        EntityState("light.a", "x", on, available, name = "Deckenlicht", level = level, controls = dimmable, kind = DeviceKind.LIGHT)

    @Test fun values() {
        assertEquals("…", HomeText.value(null))
        assertEquals("–", HomeText.value(light(true, 75, available = false)))
        assertEquals("75%", HomeText.value(light(true, 75)))
        assertEquals("Off", HomeText.value(light(false, 0)))
        val cover = EntityState("cover.a", "x", false, true, level = 0, controls = dimmable, kind = DeviceKind.COVER)
        assertEquals("0%", HomeText.value(cover))
        val heating = EntityState("climate.a", "x", true, true, target = 21.5, current = 20.0, unit = "°C",
            controls = setOf(HomeFeature.TOGGLE, HomeFeature.TARGET), kind = DeviceKind.CLIMATE)
        assertEquals("21.5 °C", HomeText.value(heating))
        assertEquals("Off", HomeText.value(heating.copy(active = false)))
        val sensor = EntityState("sensor.a", "12 °C · Cloudy", true, true, kind = DeviceKind.SENSOR)
        assertEquals("12 °C · Cloudy", HomeText.value(sensor))
    }

    @Test fun temperaturesWithoutNeedlessDecimals() {
        assertEquals("21 °C", HomeText.temperature(21.0, null))
        assertEquals("21 °C", HomeText.temperature(21.02, "°C"))
        assertEquals("21.5 °C", HomeText.temperature(21.5, "°C"))
        assertEquals("70 °F", HomeText.temperature(70.0, "°F"))
    }

    @Test fun stateWords() {
        assertEquals("", HomeText.stateWord(null))
        assertEquals("Not reachable", HomeText.stateWord(light(true, 50, available = false)))
        assertEquals("On", HomeText.stateWord(light(true, 50)))
        val cover = EntityState("cover.a", "x", true, true, level = 40, controls = dimmable, kind = DeviceKind.COVER)
        assertEquals("Position", HomeText.stateWord(cover))
        assertEquals("Closed", HomeText.stateWord(cover.copy(level = 0)))
        val heating = EntityState("climate.a", "x", true, true, controls = setOf(HomeFeature.TOGGLE, HomeFeature.TARGET), kind = DeviceKind.CLIMATE)
        assertEquals("Target temperature", HomeText.stateWord(heating))
        assertEquals("Off", HomeText.stateWord(heating.copy(active = false)))
    }

    @Test fun namesWithoutTheirKind() {
        assertEquals("Deckenlicht", HomeText.name(light(true, 10), DeviceKind.LIGHT))
        assertNull(HomeText.name(light(true, 10).copy(name = "light"), DeviceKind.LIGHT))
        assertNull(HomeText.name(light(true, 10).copy(name = " "), DeviceKind.LIGHT))
        assertNull(HomeText.name(null, DeviceKind.LIGHT))
    }
}
