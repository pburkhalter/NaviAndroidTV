package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.content.RequestsRepo
import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.RequestState
import ch.pburkhalter.navitv.core.RequestTitle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class RequestJsonTest {
    private val zone = ZoneId.of("Europe/Zurich")

    @Test fun aRequestNamesItsTitleStateAndDownload() {
        val t = RequestTitle(MediaKind.SERIES, 1399, "Nordstern", 2023, status = Availability.PROCESSING, progress = 0.624f)
        val o = RequestJson.mine(RequestsRepo.Mine(listOf(MediaRequest(7, t, listOf(2), requestedAt = 1_790_000_000_000L,
            state = RequestState.APPROVED, progress = 0.624f, minutesLeft = 14)),
            listOf(MediaIssue(3, RequestTitle(MediaKind.MOVIE, 603, "Matrix", libraryId = "m1", status = Availability.AVAILABLE),
                IssueKind.SUBTITLES, createdAt = 1_790_000_000_000L))), zone)
        val r = o.getJSONArray("requests").getJSONObject(0)
        assertEquals("series", r.getJSONObject("title").getString("kind"))
        assertEquals(1399, r.getJSONObject("title").getInt("tmdbId"))
        assertEquals("processing", r.getJSONObject("title").getString("status"))
        assertTrue(r.getJSONObject("title").isNull("itemId"))
        assertEquals("[2]", r.getJSONArray("seasons").toString())
        assertEquals("approved", r.getString("state"))
        assertTrue(r.getBoolean("running"))
        assertEquals(62, r.getInt("progressPercent"))
        assertEquals(14, r.getInt("minutesLeft"))
        assertEquals("2026-09-21T16:13:20+02:00", r.getString("requestedAt"))
        assertTrue(r.isNull("availableAt"))
        val i = o.getJSONArray("issues").getJSONObject(0)
        assertEquals("subtitles", i.getString("kind"))
        assertEquals("m1", i.getJSONObject("title").getString("itemId"))
        assertTrue(i.isNull("season"))
        assertTrue(i.getBoolean("open"))
        assertFalse(JSONObject(o.toString()).toString().contains("http"))
    }
}
