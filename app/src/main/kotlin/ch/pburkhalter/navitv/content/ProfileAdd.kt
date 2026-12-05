package ch.pburkhalter.navitv.content

import android.util.Log
import ch.pburkhalter.navitv.core.AccountLogin
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t

/**
 * „Profil hinzufügen“ (owner 2026-12-05: the profile picker's tile; docs/design.md → Profile): two ways side by side —
 * a code approved in the library's own app ([MediaLibrary.beginAccountLogin]: Jellyfin's Quick Connect) and the phone
 * page's Profile section (account and password, [MediaLibrary.signIn]). [run] is the sheet's one flow thread while it is
 * open: it asks for the code, looks every [POLL_MS] whether it was approved and every [TICK_MS] whether the phone page
 * saved something ([phoneSaves], then a new account among [MediaLibrary.accounts]). The first account added (or renewed
 * by the code) ends it with [Listener.added]; [cancel] ends it without (Back). A code lives [LIFE_MS], then
 * [State.EXPIRED] until [renew]. Every listener call goes through [post] (the main thread).
 */
class ProfileAdd(
    private val lib: MediaLibrary,
    private val listener: Listener,
    private val post: (() -> Unit) -> Unit,
    private val phoneSaves: () -> Int,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    /** The code way's states; [NONE]: the library has no code way (the phone only). */
    enum class State { REQUESTING, WAITING, EXPIRED, UNAVAILABLE, FAILED, NONE }

    interface Listener {
        /** The code way's [state] with its [code] (null: none to show) and its words ([text]: the hint or why not). */
        fun state(state: State, code: String?, text: String)
        /** [accountId] was added (or its login renewed): the picker shows and focuses it. */
        fun added(accountId: String)
    }

    @Volatile private var cancelled = false
    @Volatile private var again = false

    /** The sheet closed: the flow ends at its next look (a poll under way is dropped). */
    fun cancel() { cancelled = true }

    /** A new code (after [State.EXPIRED] or [State.FAILED]). */
    fun renew() { again = true }

    /** Blocking, on a flow thread ([ch.pburkhalter.navitv.core.Bg.flows]). */
    fun run() {
        val before = ids() ?: emptySet()
        var seen = phoneSaves()
        var login = begin()
        var until = clock() + LIFE_MS
        var nextPoll = clock() + POLL_MS
        while (!cancelled) {
            sleep(TICK_MS)
            if (cancelled) return
            val saves = phoneSaves()
            if (saves != seen) {
                seen = saves
                ids()?.firstOrNull { it !in before }?.let { return done(it) }
            }
            if (again) {
                again = false
                login = begin()
                until = clock() + LIFE_MS
                nextPoll = clock() + POLL_MS
                continue
            }
            val l = login ?: continue
            if (clock() >= until) { login = null; expired(); continue }
            if (clock() < nextPoll) continue
            nextPoll = clock() + POLL_MS
            val account = try { l.poll() } catch (e: AccountLogin.Expired) {
                login = null; expired(); continue
            } catch (e: Exception) {
                // A look that failed (the Wi-Fi a moment away): the next one tries again until the code's time is over.
                Log.w(TAG, "poll: ${e.message}"); null
            }
            if (account != null && !cancelled) return done(account.id)
        }
    }

    private fun begin(): AccountLogin? {
        say(State.REQUESTING, null, t("profiles.add.requesting"))
        return try {
            lib.beginAccountLogin().also { l ->
                if (l == null) say(State.NONE, null, t("profiles.add.phone_only"))
                else say(State.WAITING, l.code, l.hint)
            }
        } catch (e: AccountLogin.Unavailable) {
            say(State.UNAVAILABLE, null, e.message ?: t("profiles.add.phone_only")); null
        } catch (e: Exception) {
            Log.w(TAG, "begin: ${e.message}")
            say(State.FAILED, null, Errors.text(e)); null
        }
    }

    private fun expired() = say(State.EXPIRED, null, t("profiles.add.expired"))

    private fun ids(): Set<String>? = try { lib.accounts().map { it.id }.toSet() } catch (e: Exception) { null }

    private fun say(state: State, code: String?, text: String) {
        if (cancelled) return
        post { if (!cancelled) listener.state(state, code, text) }
    }

    private fun done(id: String) {
        if (cancelled) return
        post { if (!cancelled) listener.added(id) }
    }

    companion object {
        private const val TAG = "NaviProfileAdd"
        const val TICK_MS = 500L
        const val POLL_MS = 2000L
        /** A code's life on the TV (the setup flow's too); Jellyfin keeps one for 10 minutes. */
        const val LIFE_MS = 5 * 60_000L
    }
}
