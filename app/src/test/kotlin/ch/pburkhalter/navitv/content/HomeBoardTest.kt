package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.content.HomeBoard.Sort
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.Room
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Collator
import java.util.Locale

/** "Alle Geräte" (07): what counts as on, and the columns by room, name and kind. */
class HomeBoardTest {
    private val toggle = setOf(HomeFeature.TOGGLE)

    private fun st(id: String, kind: DeviceKind, on: Boolean, name: String, available: Boolean = true) =
        EntityState(id, "x", on, available, name = name, controls = toggle, kind = kind)

    private val states = listOf(
        st("light.decke", DeviceKind.LIGHT, true, "Deckenlicht"),
        st("light.stehlampe", DeviceKind.LIGHT, false, "Stehlampe"),
        st("cover.jalousie", DeviceKind.COVER, true, "Jalousien"),
        st("climate.heizung", DeviceKind.CLIMATE, true, "Heizung"),
        st("climate.klima", DeviceKind.CLIMATE, true, "Klimaanlage", available = false),
        st("light.esstisch", DeviceKind.LIGHT, true, "Esstisch"),
        st("switch.kaffee", DeviceKind.SWITCH, false, "Kaffeemaschine"),
        st("light.arbeit", DeviceKind.LIGHT, true, "Arbeitslicht"),
        st("light.bad", DeviceKind.LIGHT, false, "Badlicht"),
    ).associateBy { it.id }

    private fun room(id: String, name: String, vararg ids: String) = Room(id, name, ids.toList(), ids.associateWith { states.getValue(it).kind })

    private val rooms = listOf(
        room("living", "Wohnzimmer", "light.decke", "light.stehlampe", "cover.jalousie", "climate.heizung", "climate.klima"),
        room("kitchen", "Küche", "light.esstisch", "switch.kaffee", "light.arbeit"),
        room("bath", "Bad", "light.bad"),
    )

    private val collator = Collator.getInstance(Locale.GERMAN).let { c -> Comparator<String> { a, b -> c.compare(a, b) } }
    private val devices = HomeBoard.devices(rooms, { states[it] }, { it })

    private fun groups(sort: Sort, onlyOn: Boolean = false, per: Int = 8) =
        HomeBoard.groups(devices, sort, onlyOn, per, { it.name }, collator)

    @Test fun whatCountsAsOn() {
        assertTrue(HomeBoard.isOn(states["light.decke"]))
        assertFalse(HomeBoard.isOn(states["light.stehlampe"]))
        // A cover that is open is not "an", nor is a device that cannot be reached, nor one not known yet.
        assertFalse(HomeBoard.isOn(states["cover.jalousie"]))
        assertFalse(HomeBoard.isOn(states["climate.klima"]))
        assertFalse(HomeBoard.isOn(null))
        assertTrue(HomeBoard.isOn(states["climate.heizung"]))
    }

    @Test fun devicesKeepTheHomesOrderOnce() {
        val twice = rooms + room("again", "Nochmals", "light.decke")
        val list = HomeBoard.devices(twice, { states[it] }, { it })
        assertEquals(9, list.size)
        assertEquals(listOf("Deckenlicht", "Stehlampe", "Jalousien"), list.take(3).map { it.name })
        // A device without a state yet: its room's kind and the home's name for it.
        val unknown = HomeBoard.devices(listOf(Room("r", "R", listOf("fan.x"), mapOf("fan.x" to DeviceKind.FAN))), { null }) { "Fan X" }
        assertEquals(DeviceKind.FAN, unknown.single().kind)
        assertEquals("Fan X", unknown.single().name)
        assertFalse(unknown.single().on)
    }

    @Test fun byRoomInTheHomesOrder() {
        val g = groups(Sort.ROOM)
        assertEquals(listOf("Wohnzimmer", "Küche", "Bad"), g.map { it.title })
        assertEquals(listOf("light.decke", "light.stehlampe", "cover.jalousie", "climate.heizung", "climate.klima"), g[0].devices.map { it.id })
    }

    @Test fun onlyOnDropsEmptyColumns() {
        val g = groups(Sort.ROOM, onlyOn = true)
        assertEquals(listOf("Wohnzimmer", "Küche"), g.map { it.title })
        assertEquals(listOf("light.decke", "climate.heizung"), g[0].devices.map { it.id })
        assertEquals(listOf("light.esstisch", "light.arbeit"), g[1].devices.map { it.id })
    }

    @Test fun byNameInColumnsTitledByInitials() {
        val g = groups(Sort.NAME, per = 4)
        assertEquals(listOf("Arbeitslicht", "Badlicht", "Deckenlicht", "Esstisch"), g[0].devices.map { it.name })
        assertEquals("A – E", g[0].title)
        assertEquals(listOf("Heizung", "Jalousien", "Kaffeemaschine", "Klimaanlage"), g[1].devices.map { it.name })
        assertEquals("H – K", g[1].title)
        assertEquals("S", g[2].title)
        assertEquals(3, g.size)
    }

    @Test fun byKindLightsFirstThenByName() {
        val g = groups(Sort.KIND)
        assertEquals(listOf("LIGHT", "COVER", "CLIMATE", "SWITCH"), g.map { it.title })
        assertEquals(listOf("Arbeitslicht", "Badlicht", "Deckenlicht", "Esstisch", "Stehlampe"), g[0].devices.map { it.name })
        assertEquals(listOf("Heizung", "Klimaanlage"), g[2].devices.map { it.name })
    }
}
