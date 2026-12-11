package ch.pburkhalter.navitv.content

import android.content.Context
import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.BuildConfig
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.JsonFiles
import ch.pburkhalter.navitv.update.Updater
import ch.pburkhalter.navitv.util.Idle
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The bell (owner 2026-12-04, docs/design/benachrichtigungen; both designs draw it, the API reads it): requested
 * titles now in the library ([RequestsSource]) and problems of configured services ([ServiceProblems]), with the read
 * state, the filter and the titles kept per Navi profile (the library account; [NotifyModel]) in
 * `files/notifications.json` (written on [Bg.cpu], [JsonFiles]). Polled at the start, after a profile switch, when the
 * list opens and every [POLL_MS] while Navi is in front and not idle ([tick]); never in the background (the activity's
 * ticker stops with it). Nothing pops up: the bell's dot and its list only. Main thread unless said otherwise.
 */
object Notifications {
    private const val TAG = "NaviNotify"
    private const val FILE = "notifications.json"
    /** A poll at most this often by itself (the bell opening or a profile switch asks at once). */
    const val POLL_MS = 5 * 60_000L
    /** The key of the bell without any profile (no media library). */
    const val NO_PROFILE = "_"

    /**
     * What a list shows: [update] on top (a new Navi), [problems], [available] (filtered), the profile's [filter] and
     * whether [seesAll].
     */
    class Snapshot(val profile: String, val problems: List<ServiceProblem>, val available: List<NotifyEntry>, val total: Int,
                   val filter: NotifyFilter, val seesAll: Boolean, val unread: Int, val all: List<NotifyEntry> = available,
                   val update: UpdateNote? = null)

    /**
     * A newer Navi (the sideload build's self-update, update/Updater): its [version], the row's second [line] (what
     * happens now, else the installed version), [unread] until the list was opened after it was found.
     */
    class UpdateNote(val version: String, val line: String, val unread: Boolean)

    private var loaded = false
    private val waiting = ArrayList<() -> Unit>()
    private val profiles = HashMap<String, ProfileNotes>()
    private val problemSince = HashMap<String, Long>()
    private var problems: List<ServiceProblem> = emptyList()
    private val seesAll = HashMap<String, Boolean>()
    private var running = false
    private var again = false
    /** Uptime of the last poll's start (0: none yet). */
    private var lastPoll = 0L
    private var lastProfile: String? = null
    private val listeners = ArrayList<Pair<Any, () -> Unit>>(2)

    /** [cb] runs after every change (a poll's answer, read, cleared, the filter, a new Navi) until [unlisten]. */
    fun listen(owner: Any, cb: () -> Unit) {
        unlisten(owner)
        listeners += owner to cb
        Updater.listen(this) { changed() }
    }

    fun unlisten(owner: Any) { listeners.removeAll { it.first === owner } }

    private fun changed() { for (l in listeners.toList()) l.second() }

    /** The active profile's key: its library account, else [NO_PROFILE]. Cheap. */
    fun profileId(ctx: Context): String = Profiles.active(ctx)?.takeIf { it.isNotEmpty() } ?: NO_PROFILE

    private fun notes(profile: String) = profiles.getOrPut(profile) { ProfileNotes() }

    // ---- the file ---------------------------------------------------------------------------------------------------

    /** Runs [then] once the file was read (at once after the first time). */
    private fun ensureLoaded(ctx: Context, then: () -> Unit) {
        if (loaded) return then()
        waiting += then
        if (waiting.size > 1) return
        val app = ctx.applicationContext
        // filesDir checks the directory on disk: on the worker too.
        Bg.cpu.execute {
            val o = try { JsonFiles.read(File(app.filesDir, FILE)) } catch (e: Exception) { Log.w(TAG, "read: ${e.message}"); null }
            Bg.main.post {
                if (!loaded) { NotifyModel.fromJson(o, profiles, problemSince); loaded = true }
                val w = waiting.toList()
                waiting.clear()
                w.forEach { it() }
            }
        }
    }

    private fun save(ctx: Context) {
        val text = NotifyModel.toJson(profiles, problemSince).toString()
        val app = ctx.applicationContext
        Bg.cpu.execute { try { JsonFiles.write(File(app.filesDir, FILE), text) } catch (e: Exception) { Log.w(TAG, "write: ${e.message}") } }
    }

    // ---- polling ---------------------------------------------------------------------------------------------------

    /** Asks the services now ([why] for the log): at the start, the list opened, „Erneut versuchen“. */
    fun refresh(ctx: Context, why: String) {
        val app = ctx.applicationContext
        ensureLoaded(app) { poll(app, why) }
    }

    /**
     * The activity's minute (only while Navi is in front): a poll when [POLL_MS] passed and someone is there; while
     * idle the next key brings it ([Idle.onWake]). A profile switch asks at once.
     */
    fun tick(ctx: Context) {
        if (profileId(ctx) != lastProfile) return refresh(ctx, if (lastProfile == null) "start" else "profile")
        if (SystemClock.uptimeMillis() - lastPoll < POLL_MS) return
        if (Idle.isIdle()) Idle.onWake(this) { refresh(ctx, "wake") } else refresh(ctx, "timer")
    }

    /** Another profile may be active (the header's initial follows a switch): its bell is asked for at once. */
    fun profileMaybeChanged(ctx: Context): Boolean {
        if (lastProfile == null || profileId(ctx) == lastProfile) return false
        refresh(ctx, "profile")
        return true
    }

    private fun poll(ctx: Context, why: String) {
        if (running) { again = true; return }
        running = true
        lastPoll = SystemClock.uptimeMillis()
        val profile = profileId(ctx)
        lastProfile = profile
        val p = notes(profile)
        val baseline = p.baselineAt == 0L
        val seen = HashSet(p.seen)
        val probes = try { ServiceProblems.collect(ctx) } catch (e: Exception) { Log.w(TAG, "services: ${e.message}"); emptyList() }
        val service = RequestsRepo.service(ctx)
        Log.i(TAG, "poll ($why): ${probes.size} services, requests ${if (service != null) "yes" else "no"}")
        Bg.io.execute {
            val down = ServiceProblems.check(probes)
            val found = service?.let { s -> RequestsSource.fetch(s) { id -> !baseline && id !in seen } }
            Bg.main.post {
                running = false
                val now = System.currentTimeMillis()
                applyProblems(down, now)
                if (found?.requests != null) {
                    seesAll[profile] = found.seesAll
                    NotifyModel.merge(p, found.requests, now, found.seesAll)
                } else NotifyModel.prune(p, now)
                save(ctx)
                changed()
                if (again) { again = false; poll(ctx, "again") }
            }
        }
    }

    private fun applyProblems(down: List<ServiceProblems.Probe>, now: Long) {
        val ids = down.map { it.id }.toSet()
        problemSince.keys.retainAll(ids)
        problems = down.map { d ->
            val since = problemSince.getOrPut(d.id) { now }
            ServiceProblem(d.id, d.kind ?: ProblemKind.UNREACHABLE, d.service, d.area, since, d.setupRoute, d.library)
        }
    }

    // ---- what the bell and the API show ---------------------------------------------------------------------------

    /** The bell's mark: anything unread for the active profile (0 until the file was read). */
    fun unread(ctx: Context): Int = if (!loaded) 0 else notes(profileId(ctx)).let { p ->
        NotifyModel.unread(p, problems, seesAll[profileId(ctx)] == true) + (if (update(p)?.unread == true) 1 else 0)
    }

    /** A newer Navi for [p]'s list (its dot until the list was opened since it was found). */
    private fun update(p: ProfileNotes): UpdateNote? = Updater.available?.let { v ->
        UpdateNote(v, Updater.progress() ?: t("notify.update_line", BuildConfig.VERSION_NAME), Updater.foundAt > p.readAt)
    }

    /** The list for [profile] (null: the active one). Main thread; empty until the file was read. */
    fun snapshot(ctx: Context, profile: String? = null): Snapshot {
        val id = profile ?: profileId(ctx)
        val p = profiles[id] ?: ProfileNotes()
        val all = seesAll[id] == true
        val update = update(p)
        return Snapshot(id, problems, NotifyModel.shown(p, p.filter, all), p.entries.size, p.filter, all,
            NotifyModel.unread(p, problems, all) + (if (update?.unread == true) 1 else 0), p.entries.sortedByDescending { it.at }, update)
    }

    /** The list was opened: everything in it is read (its rows keep their dots while it shows). */
    fun markRead(ctx: Context) {
        if (!loaded) return
        val p = notes(profileId(ctx))
        val news = update(p)?.unread == true
        if (NotifyModel.markRead(p, System.currentTimeMillis()) || news) { save(ctx); changed() }
    }

    /** „Meine · Alle“ for the active profile. */
    fun setFilter(ctx: Context, f: NotifyFilter) {
        val p = notes(profileId(ctx))
        if (p.filter == f) return
        p.filter = f
        save(ctx)
        changed()
    }

    /** „Alle löschen“: [profile]'s titles (null: the active one's) go; problems stay until their service is back. */
    fun clear(ctx: Context, profile: String? = null): Int {
        val p = profiles[profile ?: profileId(ctx)] ?: return 0
        val n = NotifyModel.clear(p)
        if (n > 0) { save(ctx); changed() }
        return n
    }

    // ---- blocking, for the API (a worker thread) ---------------------------------------------------------------------

    /** Waits (≤ 3 s) until the file was read, so the API never answers an empty list for a full one. */
    fun awaitLoaded(ctx: Context) {
        val done = CountDownLatch(1)
        Bg.main.post { ensureLoaded(ctx) { done.countDown() } }
        done.await(3, TimeUnit.SECONDS)
    }
}
