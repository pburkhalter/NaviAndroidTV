package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.RequestTitle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** The bell (owner 2026-12-04): what a profile keeps, what counts as unread, what „Alle löschen“ does, the words. */
class NotificationsTest {
    @Before fun english() {
        val texts = HashMap<String, String>()
        for (path in listOf("src/main/assets/i18n/en.json", "../core/src/main/assets/i18n/core/en.json")) {
            val o = JSONObject(File(path).readText())
            for (k in o.keys()) texts[k] = o.getString(k)
        }
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
    }

    private val day = 24 * 3600_000L
    private val t0 = 1_790_000_000_000L

    private fun req(id: Int, title: String, mine: Boolean = true, at: Long = 0L, kind: MediaKind = MediaKind.MOVIE, seasons: List<Int> = emptyList()) =
        MediaRequest(id, RequestTitle(kind, 100 + id, title, status = Availability.AVAILABLE, libraryId = "lib$id"), seasons,
            availableAt = at, requestedBy = if (mine) "Me" else "Leo", requesterAccount = if (mine) "me" else "leo", mine = mine)

    @Test fun theFirstSyncTakesWhatIsThereAsKnown() {
        val p = ProfileNotes()
        assertTrue(NotifyModel.merge(p, listOf(req(1, "Old"), req(2, "Older")), t0, everyone = false))
        assertTrue(p.entries.isEmpty())
        assertEquals(t0, p.baselineAt)
        // The next poll: only what came since.
        NotifyModel.merge(p, listOf(req(3, "Sternenpfad", at = t0 + 60_000), req(1, "Old")), t0 + 300_000, everyone = false)
        assertEquals(listOf("Sternenpfad"), p.entries.map { it.title })
        assertEquals(t0 + 60_000, p.entries[0].at)
        assertEquals(1, NotifyModel.unread(p, emptyList()))
        // Seen once, never twice.
        assertFalse(NotifyModel.merge(p, listOf(req(3, "Sternenpfad")), t0 + 600_000, everyone = false))
        assertEquals(1, p.entries.size)
    }

    @Test fun aTimeIsNeverBeforeTheBaselineNorAfterNow() {
        assertEquals(t0, NotifyModel.dated(t0 - 400 * day, t0, t0 + 1000))
        assertEquals(t0 + 1000, NotifyModel.dated(t0 + 99 * day, t0, t0 + 1000))
        assertEquals(t0 + 1000, NotifyModel.dated(0L, t0, t0 + 1000))
        assertEquals(t0 + 500, NotifyModel.dated(t0 + 500, t0, t0 + 1000))
    }

    @Test fun otherPeoplesTitlesShowAndCountOnlyUnderAll() {
        val p = ProfileNotes()
        NotifyModel.merge(p, emptyList(), t0, everyone = true)
        NotifyModel.merge(p, listOf(req(5, "Mine", at = t0 + 10), req(6, "Leo's", mine = false, at = t0 + 20)), t0 + 100, everyone = true)
        assertEquals(1, NotifyModel.unread(p, emptyList(), seesAll = true))
        // Under „Alle“ the bell counts what the list shows; without the right to see everyone's, the own ones.
        p.filter = NotifyFilter.ALL
        assertEquals(2, NotifyModel.unread(p, emptyList(), seesAll = true))
        assertEquals(1, NotifyModel.unread(p, emptyList(), seesAll = false))
        p.filter = NotifyFilter.MINE
        assertEquals(listOf("Mine"), NotifyModel.shown(p, NotifyFilter.MINE, seesAll = true).map { it.title })
        assertEquals(listOf("Leo's", "Mine"), NotifyModel.shown(p, NotifyFilter.ALL, seesAll = true).map { it.title })
        // „Alle“ without the right to see everyone's is the profile's own.
        assertEquals(listOf("Mine"), NotifyModel.shown(p, NotifyFilter.ALL, seesAll = false).map { it.title })
    }

    @Test fun everyonesOldRequestsDoNotFloodWhenTheRightComesLater() {
        val p = ProfileNotes()
        NotifyModel.merge(p, listOf(req(1, "Mine")), t0, everyone = false)
        NotifyModel.merge(p, listOf(req(1, "Mine"), req(7, "Leo's old", mine = false), req(8, "New of mine")), t0 + 100, everyone = true)
        assertEquals(listOf("New of mine"), p.entries.map { it.title })
        NotifyModel.merge(p, listOf(req(9, "Leo's new", mine = false)), t0 + 200, everyone = true)
        assertEquals(2, p.entries.size)
    }

    @Test fun openingReadsClearingKeepsThemSeenAndProblemsStay() {
        val p = ProfileNotes()
        NotifyModel.merge(p, emptyList(), t0, everyone = false)
        NotifyModel.merge(p, listOf(req(3, "A"), req(4, "B")), t0 + 10, everyone = false)
        val down = listOf(ServiceProblem("homeassistant", ProblemKind.UNREACHABLE, "Home Assistant", "Home", since = t0 + 5))
        assertEquals(3, NotifyModel.unread(p, down))
        NotifyModel.markRead(p, t0 + 20)
        assertEquals(0, NotifyModel.unread(p, down))
        // A problem that came after the list was opened is unread again.
        assertEquals(1, NotifyModel.unread(p, down + ServiceProblem("spotify", ProblemKind.LOGIN, "Spotify", "Music", since = t0 + 30)))
        assertEquals(2, NotifyModel.clear(p))
        assertTrue(p.entries.isEmpty())
        NotifyModel.merge(p, listOf(req(3, "A")), t0 + 40, everyone = false)
        assertTrue(p.entries.isEmpty())
    }

    @Test fun entriesAreKeptThirtyDays() {
        val p = ProfileNotes()
        NotifyModel.merge(p, emptyList(), t0, everyone = false)
        NotifyModel.merge(p, listOf(req(3, "A", at = t0 + 1)), t0 + 1, everyone = false)
        assertFalse(NotifyModel.prune(p, t0 + 29 * day))
        assertTrue(NotifyModel.prune(p, t0 + 31 * day))
        assertTrue(p.entries.isEmpty())
    }

    @Test fun theFileKeepsEveryProfileApart() {
        val a = ProfileNotes().apply { NotifyModel.merge(this, listOf(req(1, "X")), t0, false); filter = NotifyFilter.ALL }
        NotifyModel.merge(a, listOf(req(2, "Hochland", kind = MediaKind.SERIES, seasons = listOf(2))), t0 + 5, false)
        val b = ProfileNotes()
        val json = NotifyModel.toJson(mapOf("acc-a" to a, "acc-b" to b), mapOf("homeassistant" to t0))
        val profiles = HashMap<String, ProfileNotes>()
        val since = HashMap<String, Long>()
        NotifyModel.fromJson(JSONObject(json.toString()), profiles, since)
        assertEquals(setOf("acc-a", "acc-b"), profiles.keys)
        val back = profiles.getValue("acc-a")
        assertEquals(NotifyFilter.ALL, back.filter)
        assertEquals(setOf(1, 2), back.seen)
        assertEquals(listOf(2), back.entries[0].seasons)
        assertEquals("lib2", back.entries[0].libraryId)
        assertEquals(MediaKind.SERIES, back.entries[0].kind)
        assertEquals(t0, since["homeassistant"])
        // A broken file is a fresh bell, never a failure.
        NotifyModel.fromJson(JSONObject("{\"profiles\":{\"x\":\"nope\"}}"), HashMap(), HashMap())
    }

    @Test fun theWords() {
        val e = NotifyModel.entryOf(req(2, "Hochland", kind = MediaKind.SERIES, seasons = listOf(2)), t0)
        assertEquals("Hochland · Season 2 is available.", NotifyText.title(e))
        assertEquals("Sternenpfad is available.", NotifyText.title(NotifyModel.entryOf(req(3, "Sternenpfad"), t0)))
        assertEquals("Series · requested by you · 12 min ago", NotifyText.line(e, { null }, t0 + 12 * 60_000))
        val leo = NotifyModel.entryOf(req(4, "Nebel", mine = false), t0)
        assertEquals("requested by Leo", NotifyText.by(leo) { null })
        assertEquals("requested by Leonie", NotifyText.by(leo) { if (it == "leo") "Leonie" else null })
        assertEquals("just now", NotifyText.ago(t0, t0 + 10_000))
        assertEquals("Media library unreachable", NotifyText.title(ServiceProblem("jellyfin", ProblemKind.UNREACHABLE, "Jellyfin", "Watch", t0, library = true)))
        val login = ServiceProblem("spotify", ProblemKind.LOGIN, "Spotify", "Music", t0, setupRoute = "setup:spotify")
        assertEquals("Spotify sign-in expired", NotifyText.title(login))
        assertEquals("Set up ›", NotifyText.action(login))
        assertEquals("Try again", NotifyText.action(ServiceProblem("t", ProblemKind.DISCONNECTED, "Tailscale", "Remote access", t0)))
        assertEquals("Music · since yesterday", NotifyText.line(login, t0 + day))
    }
}
