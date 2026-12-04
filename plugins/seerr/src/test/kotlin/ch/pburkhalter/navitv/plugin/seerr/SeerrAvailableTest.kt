package ch.pburkhalter.navitv.plugin.seerr

import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.net.Http
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The bell's calls (owner 2026-12-04): requests in the library now, whose they are, and who may see everyone's. */
class SeerrAvailableTest {
    private lateinit var host: FakeHost
    private lateinit var seerr: FakeSeerr
    private lateinit var p: SeerrPlugin
    private var permissions = 0L

    @Before fun setUp() {
        host = FakeHost()
        seerr = FakeSeerr()
        p = SeerrPlugin().apply {
            init(host)
            // `/auth/me` with the account's permission bits.
            transport = { m, u, h, b ->
                val r = seerr.handle(m, u, h, b)
                if (u.substringBefore('?').endsWith("/auth/me") && r.ok) Http.Response(200, JSONObject(r.text()).put("permissions", permissions).toString().toByteArray())
                else r
            }
            clock = { 1_790_000_000_000L }
        }
    }

    private fun media(id: Int, tmdb: Int, type: String, status: Int, seasons: JSONArray? = null) = JSONObject().put("id", id)
        .put("mediaType", type).put("tmdbId", tmdb).put("status", status).put("mediaAddedAt", "2026-09-01T10:00:00.000Z")
        .apply { if (seasons != null) put("seasons", seasons) }

    private fun season(n: Int, status: Int, at: String = "2026-09-20T08:00:00.000Z") =
        JSONObject().put("seasonNumber", n).put("status", status).put("updatedAt", at)

    private fun request(id: Int, status: Int, media: JSONObject, by: Int, seasons: List<Int> = emptyList()) = JSONObject().put("id", id)
        .put("status", status).put("media", media)
        .put("requestedBy", JSONObject().put("id", by).put("displayName", if (by == 7) "Patrik" else "Leo").put("jellyfinUserId", "AB-CD$by"))
        .put("seasons", JSONArray().apply { for (s in seasons) put(JSONObject().put("seasonNumber", s)) })

    @Test fun onlyRequestsInTheLibraryComeAndOnlyNewOnesAreNamed() {
        seerr.on("GET", "/request", JSONObject().put("results", JSONArray()
            // A film Seerr marked completed.
            .put(request(1, 5, media(11, 603, "movie", 5), 7))
            // Still downloading.
            .put(request(2, 2, media(12, 604, "movie", 3), 7))
            // A series' season 2 is there, season 3 not: the request for 2 is available, the one for 2 and 3 is not.
            .put(request(3, 2, media(13, 1399, "tv", 4, JSONArray().put(season(2, 5)).put(season(3, 3))), 9, listOf(2)))
            .put(request(4, 2, media(13, 1399, "tv", 4, JSONArray().put(season(2, 5)).put(season(3, 3))), 7, listOf(2, 3)))))
        seerr.on("GET", "/movie/603", JSONObject().put("id", 603).put("mediaType", "movie").put("title", "Matrix"))
        seerr.on("GET", "/tv/1399", JSONObject().put("id", 1399).put("name", "Drachen"))
        val got = p.availableRequests(everyone = true) { it == 1 }
        assertEquals(listOf(1, 3), got.map { it.id })
        assertEquals("Matrix", got[0].title.title)
        // Request 3 was not to be named: its number alone, no lookup.
        assertEquals("#1399", got[1].title.title)
        assertFalse(seerr.requests.any { it.path == "/tv/1399" })
        assertTrue(got.all { it.title.status == Availability.AVAILABLE })
        assertTrue(got[0].mine)
        assertFalse(got[1].mine)
        assertEquals("Leo", got[1].requestedBy)
        assertEquals("abcd9", got[1].requesterAccount)
        assertEquals(listOf(2), got[1].seasons)
        // The season's own change is when it got there.
        assertEquals(ch.pburkhalter.navitv.core.net.isoMillis("2026-09-20T08:00:00.000Z"), got[1].availableAt)
        // Everyone's: no requestedBy; the latest changes first.
        val q = seerr.requests.last { it.path == "/request" }.query
        assertFalse(q.contains("requestedBy"))
        assertTrue(q.contains("sort=modified"))
        p.availableRequests(everyone = false) { false }
        assertTrue(seerr.requests.last { it.path == "/request" }.query.contains("requestedBy=7"))
    }

    @Test fun everyonesRequestsNeedAnAdminOrTheRightToSeeThem() {
        permissions = 32L // REQUEST only
        assertFalse(p.seesAllRequests())
        val p2 = SeerrPlugin().apply { init(host); transport = p.transport; clock = { 1_790_000_000_000L } }
        permissions = 16384L // REQUEST_VIEW
        assertTrue(p2.seesAllRequests())
        assertTrue(SeerrParse.seesAll(2L))
        assertTrue(SeerrParse.seesAll(16L or 32L))
        assertFalse(SeerrParse.seesAll(0L))
        // Asked once per account for a while.
        val asked = seerr.requests.count { it.path == "/auth/me" }
        p2.seesAllRequests()
        assertEquals(asked, seerr.requests.count { it.path == "/auth/me" })
    }

    @Test fun a4kRequestNeedsThe4kVersion() {
        val m = media(20, 700, "movie", 5).put("status4k", 3)
        val r = request(5, 2, m, 7).put("is4k", true)
        assertFalse(SeerrParse.requestAvailable(r))
        m.put("status4k", 5)
        assertTrue(SeerrParse.requestAvailable(r))
        assertEquals(MediaKind.MOVIE, SeerrParse.request(r, 0L, { _, _ -> null }, 7, available = true)!!.title.kind)
    }
}
