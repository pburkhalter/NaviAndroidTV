package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.MusicControl
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Musik page's speakers (owner 2026-11-29): Sonos players and groups of them, their media, the actions. */
class HaSpeakersTest {
    private fun device(id: String, name: String, area: String) = JSONObject().put("id", id).put("name", name).put("area_id", area)
        .put("name_by_user", JSONObject.NULL)
    private fun entity(id: String, platform: String, device: String? = null, hidden: Boolean = false) =
        JSONObject().put("ei", id).put("pl", platform).apply { if (device != null) put("di", device); if (hidden) put("hb", true) }

    private val registry = HaRegistry.parse(
        JSONArray().put(JSONObject().put("area_id", "living").put("name", "Wohnzimmer")).put(JSONObject().put("area_id", "office").put("name", "Büro")),
        null,
        JSONArray().put(device("d1", "Lautsprecher Büro", "office")).put(device("d2", "Lautsprecher Wohnzimmer", "living"))
            .put(device("d3", "HomePod Küche", "living")).put(device("d4", "Echo Dot Küche", "living")).put(device("d5", "Fernseher", "living")),
        JSONObject().put("entities", JSONArray()
            .put(entity("media_player.lautsprecher_buro", "sonos", "d1"))
            .put(entity("media_player.lautsprecher_wohnzimmer", "sonos", "d2", hidden = true))
            .put(entity("media_player.homepod_kuche", "apple_tv", "d3"))
            .put(entity("media_player.echo_kuche", "esphome", "d4"))
            .put(entity("media_player.fernseher", "samsungtv", "d5"))
            .put(entity("media_player.wohnung", "group"))
            .put(entity("media_player.halb", "group"))),
    )

    private fun raw(state: String, attrs: JSONObject) = RawState(state, attrs)

    @Test fun sonosAndTheirGroupsAreTheSpeakers() {
        val raws = mapOf(
            "media_player.wohnung" to raw("idle", JSONObject().put("friendly_name", "Wohnung")
                .put("entity_id", JSONArray().put("media_player.lautsprecher_wohnzimmer").put("media_player.lautsprecher_buro"))),
            // A group with a TV in it plays no Spotify link: none.
            "media_player.halb" to raw("idle", JSONObject().put("friendly_name", "Halb")
                .put("entity_id", JSONArray().put("media_player.lautsprecher_buro").put("media_player.fernseher"))),
        )
        val list = HaStates.speakers(registry.players, raws) { it }
        // The room order (Wohnzimmer before Büro), the device's name (a hidden entity too); HomePod, Echo and TV are none.
        assertEquals(listOf("Lautsprecher Wohnzimmer", "Lautsprecher Büro", "Wohnung"), list.map { it.name })
        val g = list.last()
        assertTrue(g.group)
        assertEquals(listOf("media_player.lautsprecher_wohnzimmer", "media_player.lautsprecher_buro"), g.members)
        assertFalse(list.first().group)
    }

    @Test fun aPlayersMediaWithItsPictureAndGroup() {
        val m = HaStates.media("playing", JSONObject().put("media_title", "Lichtung").put("media_artist", "Lena Merten")
            .put("media_album_name", "Waldlicht").put("entity_picture", "/api/media_player_proxy/media_player.x?token=abc")
            .put("media_position", 134.5).put("media_duration", 245).put("media_position_updated_at", "2026-11-29T10:00:00+00:00")
            .put("group_members", JSONArray().put("media_player.a").put("media_player.b")), "http://ha.test:8123")
        assertTrue(m.playing)
        assertEquals("Lichtung", m.title)
        assertEquals("http://ha.test:8123/api/media_player_proxy/media_player.x?token=abc", m.image)
        assertEquals(134_500L, m.positionMs)
        assertEquals(245_000L, m.durationMs)
        assertTrue(m.at > 0)
        assertEquals(listOf("media_player.a", "media_player.b"), m.grouped)
        // Alone: no group; a picture that is no address: none.
        val alone = HaStates.media("idle", JSONObject().put("group_members", JSONArray().put("media_player.a")).put("entity_picture", "x"), "")
        assertFalse(alone.playing)
        assertTrue(alone.grouped.isEmpty())
        assertNull(alone.image)
    }

    @Test fun theSpeakersActions() {
        val p = HaServices.playLink("media_player.lautsprecher_buro", "https://open.spotify.com/album/abc")
        assertEquals("/api/services/media_player/play_media", p.path)
        assertEquals("https://open.spotify.com/album/abc", p.data.getString("media_content_id"))
        assertEquals("music", p.data.getString("media_content_type"))
        assertEquals("replace", p.data.getString("enqueue"))
        assertEquals("/api/services/media_player/media_play_pause", HaServices.transport("media_player.x", MusicControl.TOGGLE).path)
        assertEquals("/api/services/media_player/media_next_track", HaServices.transport("media_player.x", MusicControl.NEXT).path)
        val j = HaServices.join("media_player.a", listOf("media_player.b"))
        assertEquals("/api/services/media_player/join", j.path)
        assertEquals("[\"media_player.b\"]", j.data.getJSONArray("group_members").toString())
        assertEquals("/api/services/media_player/unjoin", HaServices.unjoin("media_player.b").path)
    }
}
