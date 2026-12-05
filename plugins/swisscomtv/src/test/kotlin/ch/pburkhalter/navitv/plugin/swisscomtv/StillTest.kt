package ch.pburkhalter.navitv.plugin.swisscomtv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A broadcast's still from the guide's `level=minimal` answer (shape as served 2026-12-05). */
class StillTest {
    private val base = "https://guide.example.com"

    private fun broadcast(vararg images: Pair<String, String>) = JSONObject().put("Content", JSONObject().put("Nodes",
        JSONObject().put("Items", org.json.JSONArray().apply {
            for ((role, path) in images) put(JSONObject().put("Kind", "Image").put("Role", role).put("ContentPath", path))
        })))

    @Test fun stageFirst() {
        val b = broadcast("Lane" to "tv/program/1/p1_BannerL2", "Landscape" to "tv/program/1/p1_Backdrop", "Stage" to "tv/program/p1_Backdrop")
        assertEquals("$base/content/images/tv/program/p1_Backdrop_W1920.jpg", Epg.still(base, b))
    }

    @Test fun landscapeWithoutStage() {
        assertEquals("$base/content/images/tv/program/1/p1_Backdrop_W1920.jpg", Epg.still(base, broadcast("Landscape" to "tv/program/1/p1_Backdrop")))
    }

    @Test fun noPicture() {
        assertNull(Epg.still(base, broadcast("Lane" to "tv/program/1/p1_BannerL2")))
        assertNull(Epg.still(base, JSONObject().put("Content", JSONObject())))
    }
}
