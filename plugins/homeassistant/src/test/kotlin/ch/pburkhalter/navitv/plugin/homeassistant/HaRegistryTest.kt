package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.DeviceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaRegistryTest {
    private fun parse(withFloors: Boolean = true) = HaRegistry.parse(
        Fixtures.array("areas.json"), if (withFloors) Fixtures.array("floors.json") else null,
        Fixtures.array("devices.json"), Fixtures.obj("entities_display.json"), loadedAt = 42,
    )

    @Test fun roomsFollowFloorsThenAreaOrder() {
        // Floors: upper before ground; areas keep the registry order inside a floor (Stube before Küche, not by
        // name); Büro has no floor and comes last; Estrich has nothing to show and is left out.
        assertEquals(listOf("bedroom", "lounge", "kitchen", "office"), parse().rooms.map { it.id })
        assertEquals(listOf("Schlafzimmer", "Stube", "Küche", "Büro"), parse().rooms.map { it.name })
    }

    @Test fun roomsTellTheKindOfEveryEntity() {
        val lounge = parse().rooms.first { it.id == "lounge" }
        assertEquals(lounge.entityIds.toSet(), lounge.kinds.keys)
        assertEquals(DeviceKind.LIGHT, lounge.kind("light.stube_alle"))
        assertEquals(DeviceKind.COVER, lounge.kind("cover.stube_jalousie"))
        assertEquals(DeviceKind.CLIMATE, lounge.kind("climate.stube_thermostat"))
        assertEquals(DeviceKind.MEDIA, lounge.kind("media_player.fernseher"))
        assertEquals(DeviceKind.OTHER, lounge.kind("light.not_in_this_room"))
    }

    @Test fun withoutFloorsTheAreaOrderStays() {
        assertEquals(listOf("lounge", "kitchen", "bedroom", "office"), parse(withFloors = false).rooms.map { it.id })
    }

    @Test fun entitiesByDomainThenName() {
        val lounge = parse().rooms.first { it.id == "lounge" }
        // Lights by their name in the room ("Alle Lichter", "Deckenlicht" from the device "Stube Deckenlicht",
        // "Leselampe" from the device's user name), then cover, climate, media player. The thermostat's config
        // switch (entity category) and its sensor (no room domain) are left out.
        assertEquals(
            listOf("light.stube_alle", "light.stube_deckenlicht", "light.leselampe", "cover.stube_jalousie",
                "climate.stube_thermostat", "media_player.fernseher"),
            lounge.entityIds,
        )
    }

    @Test fun entityAreaWinsOverDeviceAreaAndHiddenOrUnknownAreasAreLeftOut() {
        val r = parse()
        // The plug's device has no area, the entity has its own.
        assertEquals(listOf("fan.ventilator", "switch.steckdose"), r.rooms.first { it.id == "bedroom" }.entityIds)
        // Hidden coffee machine left out.
        assertEquals(listOf("light.kuchenlicht"), r.rooms.first { it.id == "kitchen" }.entityIds)
        // Area "ghost" does not exist; no area at all.
        assertNull(r.area("light.geister"))
        assertNull(r.area("input_boolean.gaestemodus"))
        assertTrue(r.rooms.none { "light.geister" in it.entityIds || "input_boolean.gaestemodus" in it.entityIds })
    }

    @Test fun roomWithOnlyScenesIsListedWithoutDevices() {
        assertEquals(emptyList<String>(), parse().rooms.first { it.id == "office" }.entityIds)
    }

    @Test fun scenesInRoomOrderThenHomeWide() {
        val r = parse()
        assertEquals(
            listOf("scene.stube_entspannen" to "lounge", "scene.stube_filmabend" to "lounge", "scene.buero_konzentriert" to "office",
                "scene.alles_aus" to null, "script.guten_morgen" to null),
            r.scenes,
        )
        assertFalse(r.scenes.any { it.first == "scene.versteckt" })
    }

    @Test fun scenesForARoomComeFirstThenHomeWide() {
        val r = parse()
        assertEquals(listOf("scene.stube_entspannen", "scene.stube_filmabend", "scene.alles_aus", "script.guten_morgen"), r.scenesFor("lounge"))
        // No room, an unknown room, a room without scenes: all, in the rooms' order / only the home-wide ones.
        assertEquals(r.scenes.map { it.first }, r.scenesFor(null))
        assertEquals(r.scenes.map { it.first }, r.scenesFor("ghost"))
        assertEquals(listOf("scene.alles_aus", "script.guten_morgen"), r.scenesFor("bedroom"))
    }

    @Test fun sceneInfosCarryRoomAndMembers() {
        Fixtures.english()
        val r = parse()
        val infos = r.sceneInfos("lounge", Fixtures.states())
        assertEquals(listOf("scene.stube_entspannen", "scene.stube_filmabend", "scene.alles_aus", "script.guten_morgen"), infos.map { it.id })
        // In the room the room's name goes: "Stube Entspannen" → "Entspannen".
        assertEquals(listOf("Entspannen", "Filmabend", "Alles aus", "Guten Morgen"), infos.map { it.name })
        assertEquals(listOf("lounge", "lounge", null, null), infos.map { it.roomId })
        // A Hue scene does not list what it sets; Home Assistant's scenes do; scripts never.
        assertEquals(emptyList<String>(), infos[0].members)
        assertEquals(listOf("light.stube_deckenlicht", "cover.stube_jalousie"), infos[1].members)
        assertEquals(listOf("light.stube_deckenlicht"), infos[2].members)
        assertEquals(emptyList<String>(), infos[3].members)
        assertEquals(listOf(DeviceKind.SCENE, DeviceKind.SCENE, DeviceKind.SCENE, DeviceKind.SCRIPT), infos.map { it.kind })
    }

    @Test fun allScenesKeepFullNamesAndLeaveOutUnavailable() {
        Fixtures.english()
        val infos = parse().sceneInfos(null, Fixtures.states())
        // The office scene is unavailable; without a room context names stay whole.
        assertEquals(listOf("scene.stube_entspannen", "scene.stube_filmabend", "scene.alles_aus", "script.guten_morgen"), infos.map { it.id })
        assertEquals("Stube Entspannen", infos[0].name)
        assertEquals("lounge", infos[0].roomId)
        // Without a state (not delivered) a scene is left out too.
        assertEquals(listOf("scene.alles_aus"), parse().sceneInfos("lounge", Fixtures.states().filterKeys { it == "scene.alles_aus" }).map { it.id })
    }

    @Test fun areaNamesForEntities() {
        val r = parse()
        assertEquals("Stube", r.areaName("light.stube_deckenlicht"))
        assertEquals("Stube", r.areaName("scene.stube_entspannen"))
        assertNull(r.areaName("scene.alles_aus"))
        assertTrue(r.hasRoom("attic"))
        assertFalse(r.hasRoom("ghost"))
        assertEquals(42, r.loadedAt)
    }
}
