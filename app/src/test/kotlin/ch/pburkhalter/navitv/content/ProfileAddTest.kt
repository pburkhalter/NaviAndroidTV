package ch.pburkhalter.navitv.content

import android.content.Intent
import ch.pburkhalter.navitv.core.AccountLogin
import ch.pburkhalter.navitv.core.LibraryAccount
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * „Profil hinzufügen“ (owner 2026-12-05): the code way and the phone way side by side; the first account added ends
 * the flow, an expired code waits for „Neuer Code“, Back ends it without a word more.
 */
class ProfileAddTest {
    /** A library whose code ways are [logins] in order (null: none; an exception: thrown by beginAccountLogin). */
    private class Lib(vararg logins: Any?) : MediaLibrary {
        override val id = "fake"
        override val name = "Fake"
        override val description = "Fake"
        override fun status() = PluginStatus(true, "ready")
        override fun search(query: String, limit: Int): List<MediaItem> = emptyList()
        override fun playIntent(itemId: String, autoPlay: Boolean): Intent = throw UnsupportedOperationException()
        val accounts = mutableListOf(LibraryAccount("anna", "Anna"))
        private val queue = ArrayDeque(logins.toList())
        var begun = 0
        override fun accounts() = accounts.toList()
        override val addsAccounts = true
        override fun beginAccountLogin(): AccountLogin? {
            begun++
            return when (val next = queue.removeFirst()) {
                is Exception -> throw next
                else -> next as AccountLogin?
            }
        }
    }

    /** A code approved at its [approvedAt]th look (0: never), or expired at [expiresAt]. */
    private class Code(override val code: String, val approvedAt: Int = 0, val expiresAt: Int = 0, val account: LibraryAccount? = null) : AccountLogin {
        override val hint = "approve it"
        var looks = 0
        override fun poll(): LibraryAccount? {
            looks++
            if (looks == expiresAt) throw AccountLogin.Expired()
            if (looks == approvedAt) return account
            return null
        }
    }

    private class Seen : ProfileAdd.Listener {
        val states = ArrayList<Triple<ProfileAdd.State, String?, String>>()
        val added = ArrayList<String>()
        var onState: (ProfileAdd.State) -> Unit = {}
        override fun state(state: ProfileAdd.State, code: String?, text: String) { states += Triple(state, code, text); onState(state) }
        override fun added(accountId: String) { added += accountId }
    }

    private class Clock {
        var now = 0L
        var ticks = 0
        var onTick: (Int) -> Unit = {}
        fun sleep(ms: Long) { now += ms; ticks++; onTick(ticks) }
    }

    private fun flow(lib: Lib, seen: Seen, clock: Clock, saves: () -> Int = { 0 }) =
        ProfileAdd(lib, seen, { it() }, saves, clock::sleep, { clock.now })

    @Test fun anApprovedCodeAddsItsAccount() {
        val ben = LibraryAccount("ben", "Ben")
        val lib = Lib(Code("123456", approvedAt = 2, account = ben))
        val seen = Seen()
        val clock = Clock()
        flow(lib, seen, clock).run()
        assertEquals(listOf(ProfileAdd.State.REQUESTING, ProfileAdd.State.WAITING), seen.states.map { it.first })
        assertEquals("123456", seen.states[1].second)
        assertEquals("approve it", seen.states[1].third)
        assertEquals(listOf("ben"), seen.added)
        // One look every two seconds, not every tick.
        assertEquals(2 * ProfileAdd.POLL_MS, clock.now)
    }

    @Test fun theAccountAddedOnThePhoneEndsItToo() {
        val lib = Lib(Code("123456"))
        val seen = Seen()
        val clock = Clock()
        var saves = 0
        clock.onTick = { n ->
            // The phone page saves a PIN first (nothing new), then signs Ben in.
            if (n == 3) saves++
            if (n == 6) { lib.accounts += LibraryAccount("ben", "Ben"); saves++ }
        }
        flow(lib, seen, clock) { saves }.run()
        assertEquals(listOf("ben"), seen.added)
        assertEquals(6, clock.ticks)
    }

    @Test fun anExpiredCodeWaitsForANewOne() {
        val ben = LibraryAccount("ben", "Ben")
        val lib = Lib(Code("111111", expiresAt = 1), Code("222222", approvedAt = 1, account = ben))
        val seen = Seen()
        lateinit var f: ProfileAdd
        val clock = Clock()
        seen.onState = { s -> if (s == ProfileAdd.State.EXPIRED) clock.onTick = { f.renew(); clock.onTick = {} } }
        f = flow(lib, seen, clock)
        f.run()
        assertEquals(listOf(ProfileAdd.State.REQUESTING, ProfileAdd.State.WAITING, ProfileAdd.State.EXPIRED,
            ProfileAdd.State.REQUESTING, ProfileAdd.State.WAITING), seen.states.map { it.first })
        assertEquals(t("profiles.add.expired"), seen.states[2].third)
        assertEquals("222222", seen.states[4].second)
        assertEquals(2, lib.begun)
        assertEquals(listOf("ben"), seen.added)
    }

    @Test fun aCodeOlderThanItsLifeExpiresWithoutAsking() {
        val code = Code("123456")
        val lib = Lib(code)
        val seen = Seen()
        val clock = Clock()
        lateinit var f: ProfileAdd
        seen.onState = { s -> if (s == ProfileAdd.State.EXPIRED) f.cancel() }
        f = flow(lib, seen, clock)
        f.run()
        assertEquals(ProfileAdd.State.EXPIRED, seen.states.last().first)
        assertTrue(clock.now >= ProfileAdd.LIFE_MS)
        assertEquals((ProfileAdd.LIFE_MS / ProfileAdd.POLL_MS - 1).toInt(), code.looks)
    }

    @Test fun quickConnectOffLeavesThePhone() {
        val lib = Lib(AccountLogin.Unavailable("Quick Connect is off"))
        val seen = Seen()
        val clock = Clock()
        var saves = 0
        clock.onTick = { n -> if (n == 2) { lib.accounts += LibraryAccount("ben", "Ben"); saves++ } }
        flow(lib, seen, clock) { saves }.run()
        assertEquals(ProfileAdd.State.UNAVAILABLE, seen.states.last().first)
        assertEquals("Quick Connect is off", seen.states.last().third)
        assertEquals(listOf("ben"), seen.added)
    }

    @Test fun aLibraryWithoutACodeWayAndOneThatFailed() {
        val none = Seen()
        val clock = Clock()
        lateinit var f: ProfileAdd
        clock.onTick = { f.cancel() }
        f = flow(Lib(null), none, clock)
        f.run()
        assertEquals(ProfileAdd.State.NONE, none.states.last().first)

        val failed = Seen()
        f = flow(Lib(IOException("down")), failed, clock)
        f.run()
        assertEquals(ProfileAdd.State.FAILED, failed.states.last().first)
        assertEquals("down", failed.states.last().third)
    }

    @Test fun backEndsItWithoutAWordMore() {
        val ben = LibraryAccount("ben", "Ben")
        val lib = Lib(Code("123456", approvedAt = 3, account = ben))
        val seen = Seen()
        val clock = Clock()
        lateinit var f: ProfileAdd
        clock.onTick = { n -> if (n == 2) f.cancel() }
        f = flow(lib, seen, clock)
        f.run()
        assertTrue(seen.added.isEmpty())
        assertEquals(2, clock.ticks)
    }
}
