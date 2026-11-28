package ch.pburkhalter.navitv.core.net

import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicReference

/**
 * The service refused the stored login (HTTP 401, a refused refresh token or session): the person has to sign in
 * again. The one way plugins say it, so callers can tell it from a network error; [Http.requireOk] throws it on 401.
 * The plugin's `status()` then reports "needs login" through a [LoginState].
 */
open class AuthExpired(message: String) : IOException(message)

/**
 * Remembers which login a service refused, for a plugin's `status()` (cheap, any thread). A plugin runs its calls
 * through [watch] with the login they use (its token): an [AuthExpired] marks that login as refused, a successful call
 * clears the mark. A new login clears it as well, because [refused] compares the login it is given now.
 */
class LoginState {
    @Volatile private var refusedLogin: String? = null
    /** Counts [refuse] calls: a mark set inside [watch] (e.g. `refuse("")` after deleting a token) is kept. */
    @Volatile private var marks = 0

    /** Whether [login] (the stored token now) is the one the service refused. */
    fun refused(login: String): Boolean = refusedLogin == login

    /**
     * Marks [login] as refused. `refuse("")` after deleting a refused token: the status says "expired", not "never
     * signed in", until a new login is stored.
     */
    fun refuse(login: String) {
        refusedLogin = login
        marks++
    }

    /** Runs [block], a call made with [login]; see the class. */
    fun <T> watch(login: String, block: () -> T): T {
        val before = marks
        val r = try { block() } catch (e: AuthExpired) {
            if (marks == before) refuse(login)
            throw e
        }
        succeeded()
        return r
    }

    /** A call went through or a new login was stored: nothing is refused any more. */
    fun succeeded() { if (refusedLogin != null) refusedLogin = null }
}

/**
 * One renewal of an access token, shared by everyone who needs a token while it runs, and its failure too (the Tizen
 * app's `Net.Renewal`): a caller that waited for a renewal that failed gets that failure instead of trying again, so an
 * unreachable service costs one time limit, not one per caller (Spotify's Musik page asks four shelves at once). A
 * renewal asked for after one has ended runs again. Blocking; any thread.
 */
class Renewal {
    private val lock = Any()
    private var running: FutureTask<String>? = null

    /** The token of the renewal under way, else of [renew] run now on this thread; the failure of either is thrown. */
    fun run(renew: () -> String): String {
        val task: FutureTask<String>
        val mine: Boolean
        synchronized(lock) {
            val r = running
            if (r != null && !r.isDone) { task = r; mine = false }
            else { task = FutureTask(renew); running = task; mine = true }
        }
        if (mine) task.run()
        return try { task.get() } catch (e: ExecutionException) { throw e.cause ?: e }
    }
}

/**
 * An OAuth access token kept until shortly before it runs out, renewed once for every caller at a time ([Renewal]):
 * Spotify's, PlayStation's and Nintendo's. A token the service refused is dropped only while it is still the kept one
 * ([refused]), so a parallel 401 cannot drop the token another call has just renewed; [get] answers the token it got,
 * never a field another thread may have cleared meanwhile.
 */
class AccessToken(private val clock: () -> Long = System::currentTimeMillis) {
    private class Kept(val token: String, val until: Long)
    private val kept = AtomicReference<Kept?>()
    private val renewal = Renewal()

    /** The kept token while valid, else [renew]'s (it stores what it gets with [keep] and returns it). */
    fun get(renew: () -> String): String = valid() ?: renewal.run { valid() ?: renew() }

    /** The kept token while it is valid, else null. */
    fun valid(): String? = kept.get()?.takeIf { clock() < it.until }?.token

    /** Keeps [token] for [seconds] less a minute (it must not run out during a call); returns it. */
    fun keep(token: String, seconds: Long): String {
        kept.set(Kept(token, clock() + (seconds - 60) * 1000))
        return token
    }

    /** The service refused [token]: the next [get] renews, unless another call has replaced it already. */
    fun refused(token: String) { kept.updateAndGet { if (it?.token == token) null else it } }
}
