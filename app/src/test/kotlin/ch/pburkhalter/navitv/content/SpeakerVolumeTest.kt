package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.SpeakerMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerVolumeTest {
    @Test fun stepsSnapToMultiplesOfFive() {
        // From an odd value to the next multiple of 5 that way; from a multiple of 5 by 5.
        assertEquals(5, SpeakerVolume.step(1, up = true))
        assertEquals(0, SpeakerVolume.step(1, up = false))
        assertEquals(10, SpeakerVolume.step(7, up = true))
        assertEquals(5, SpeakerVolume.step(7, up = false))
        assertEquals(15, SpeakerVolume.step(10, up = true))
        assertEquals(5, SpeakerVolume.step(10, up = false))
        assertEquals(5, SpeakerVolume.step(0, up = true))
        // The ends stay.
        assertEquals(0, SpeakerVolume.step(0, up = false))
        assertEquals(100, SpeakerVolume.step(100, up = true))
        assertEquals(100, SpeakerVolume.step(98, up = true))
        assertEquals(95, SpeakerVolume.step(98, up = false))
    }

    private fun st(id: String, level: Int?, playing: Boolean = false, grouped: List<String> = emptyList()) =
        EntityState(id, "", active = playing, available = true, level = level, kind = DeviceKind.MEDIA, media = SpeakerMedia(playing, grouped = grouped))

    private val living = Speaker("media_player.a", "Wohnzimmer")
    private val office = Speaker("media_player.b", "Büro")
    private val bedroom = Speaker("media_player.c", "Schlafzimmer")
    private val flat = Speaker("media_player.flat", "Wohnung", group = true, members = listOf(living.id, office.id, bedroom.id))

    @Test fun aGroupShowsItsQuietestMemberAndPlaysWhenAnyDoes() {
        val states = mapOf(living.id to st(living.id, 5), office.id to st(office.id, 1, playing = true), bedroom.id to st(bedroom.id, 5),
            flat.id to st(flat.id, 30))
        val ids = SpeakerVolume.members(flat, states)
        assertEquals(flat.members, ids)
        assertEquals(1, SpeakerVolume.of(ids, states))
        assertTrue(SpeakerVolume.playing(flat, states))
        assertEquals(office.id, SpeakerVolume.state(flat, states)?.id)
        // Its next step: every member to 5 (1 → 5), then 10.
        assertEquals(5, SpeakerVolume.step(SpeakerVolume.of(ids, states)!!, up = true))
        assertFalse(SpeakerVolume.playing(flat, mapOf(living.id to st(living.id, 5))))
        assertNull(SpeakerVolume.of(listOf("media_player.x"), states))
    }

    @Test fun aSpeakerAloneOrTogether() {
        val states = mapOf(living.id to st(living.id, 20, playing = true, grouped = listOf(living.id, bedroom.id)), bedroom.id to st(bedroom.id, 10))
        assertEquals(listOf(living.id), SpeakerVolume.members(living, states))
        assertEquals(listOf(living.id, bedroom.id), SpeakerVolume.members(living, states, together = true))
        assertEquals(10, SpeakerVolume.of(SpeakerVolume.members(living, states, together = true), states))
        assertEquals(listOf(office.id), SpeakerVolume.members(office, states, together = true))
    }
}
