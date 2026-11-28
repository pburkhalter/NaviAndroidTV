package ch.pburkhalter.navitv.plugin.homeassistant

import android.util.Log
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.net.forEachObject
import ch.pburkhalter.navitv.core.net.str
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException

/** A text-message transport (a WebSocket); tests use a fake. */
internal interface HaWire {
    fun send(text: String)

    /** The next message; [SocketTimeoutException] after [timeoutMs] without one, another [IOException] once closed. */
    fun read(timeoutMs: Int): String

    fun close()
}

/**
 * One shared connection to Home Assistant's WebSocket API (`/api/websocket`) for everything that is not a single
 * action: live states ([watch], `subscribe_entities` with compact diffs), one-shot states ([snapshot]) and registry
 * lists ([call]).
 *
 * It opens on demand on its own thread ("navi-ha"), authenticates with the token and re-subscribes every open watch
 * after a reconnect (backoff 1 s … 60 s). After the last watch closes it lingers [Timing.watchLingerMs] (a page that
 * is hidden and shown again, or the next page, reuses it), after one-shot calls [Timing.lingerMs] (a page that polls);
 * then the socket thread closes it and nothing runs. Only that thread decides to close, under [lock] together with
 * clearing [wire], so a watch that attaches meanwhile either keeps the socket or starts a new one at once. A refused
 * token is not retried until it changes (Home Assistant bans addresses after repeated failed logins).
 *
 * Callbacks ([watch]'s onChange) run on the socket thread and must not block; blocking calls from that thread fail.
 */
internal class HaSocket(
    private val endpoint: () -> Endpoint?,
    private val open: (Endpoint) -> HaWire,
    /** Maps an entity (with every raw state the watch holds, e.g. a light group's members) for the launcher. */
    private val mapper: (String, Map<String, RawState>) -> EntityState?,
    private val timing: Timing = Timing(),
) {
    class Endpoint(val url: String, val token: String)

    class Timing(
        val connectMs: Int = 5_000,
        val readMs: Int = 10_000,
        val idlePingMs: Long = 50_000,
        val pongMs: Long = 15_000,
        val lingerMs: Long = 30_000,
        val watchLingerMs: Long = 3_000,
        val backoffMs: (Int) -> Long = { n -> minOf(60_000L, 1_000L shl minOf(n - 1, 6)) },
    )

    /** A command's answer: its `result`, or the error text. */
    class Reply(val result: Any?, val error: String?)

    /** The token was refused; nothing is retried until it changes. */
    class AuthRejected : IOException("auth_invalid")

    private val lock = Object()
    private val sendLock = Object()
    private var wire: HaWire? = null
    private var gen = 0
    @Volatile private var thread: Thread? = null
    private var nextId = 1
    private val replies = HashMap<Int, (Reply) -> Unit>()
    private val events = HashMap<Int, (JSONObject) -> Unit>()
    private val watches = LinkedHashSet<Watch>()
    private var waiting = 0
    /** Until then the socket stays open without users (see [Timing.lingerMs], [Timing.watchLingerMs]). */
    private var lingerUntil = Long.MIN_VALUE
    private var failedAttempts = 0
    private var backingOff = false
    private var kick = false
    private var lastError: IOException? = null
    /** Written under [lock]; read without it by [refused] (status, main thread). */
    @Volatile private var rejectedToken: String? = null
    @Volatile private var unitKnown = false

    /** The home's temperature unit (`get_config` → unit_system.temperature), asked on connecting until known. */
    @Volatile var unit = "°C"
        private set

    val onSocketThread get() = Thread.currentThread() === thread

    /** Connected and authenticated (for tests and status). */
    val connected get() = synchronized(lock) { wire != null }

    /** Whether Home Assistant refused [token] (`auth_invalid`); it is not tried again until the token changes. */
    fun refused(token: String) = rejectedToken == token

    // ---- public operations --------------------------------------------------------------------------------------

    /** Pushes every change of [ids] to [onChange] (socket thread) until the handle is closed. Never blocks. */
    fun watch(ids: Collection<String>, onChange: (EntityState) -> Unit): AutoCloseable = Watch(ids.toSet(), onChange).also { attach(it, wake = true) }

    /**
     * Blocking. The raw states of [ids] (plus the members of light groups among them) from one short subscription.
     * Throws [IOException] when Home Assistant cannot be reached in [timeoutMs] (fails at once while reconnecting).
     */
    fun snapshot(ids: Collection<String>, timeoutMs: Int): Map<String, RawState> {
        if (onSocketThread) throw IOException("blocking call on the socket thread")
        return session(timeoutMs) { _, deadline ->
            val x = Watch(ids.toSet(), null)
            attach(x, wake = false)
            try {
                synchronized(lock) {
                    while (!x.ready) {
                        x.error?.let { throw IOException("Home Assistant: $it") }
                        if (wire == null) throw lastError ?: IOException("Home Assistant: connection lost")
                        val rem = deadline - now()
                        if (rem <= 0) throw IOException("Home Assistant: no answer")
                        lock.wait(rem)
                    }
                }
            } finally { x.close() }
            x.copy()
        }
    }

    /** States the open watches already hold for all of [ids] (no network), else null. */
    fun cached(ids: Collection<String>): Map<String, EntityState>? {
        val live = synchronized(lock) { if (wire == null) return null; watches.filter { it.ready && it.subscribedGen == gen } }
        val out = HashMap<String, EntityState>(ids.size)
        for (id in ids) out[id] = live.firstNotNullOfOrNull { it.last(id) } ?: return null
        return out
    }

    /** The raw state of [id] if an open watch holds it (a copy), else null. */
    fun cachedRaw(id: String): RawState? {
        val live = synchronized(lock) { if (wire == null) return null; watches.filter { it.ready && it.subscribedGen == gen } }
        return live.firstNotNullOfOrNull { it.raw(id) }
    }

    /** Blocking. Sends [msgs] together (each gets its id) and waits for all their results. */
    fun call(msgs: List<JSONObject>, timeoutMs: Int): List<Reply> {
        if (onSocketThread) throw IOException("blocking call on the socket thread")
        return session(timeoutMs) { w, deadline ->
            val out = arrayOfNulls<Reply>(msgs.size)
            val ids = ArrayList<Int>(msgs.size)
            try {
                for ((i, m) in msgs.withIndex()) ids += post(w, m, onReply = { r -> synchronized(lock) { out[i] = r; lock.notifyAll() } })
                synchronized(lock) {
                    while (out.any { it == null }) {
                        val rem = deadline - now()
                        if (rem <= 0) throw IOException("Home Assistant: no answer")
                        lock.wait(rem)
                    }
                }
            } finally { synchronized(lock) { for (id in ids) replies.remove(id) } }
            out.map { it!! }
        }
    }

    // ---- connection ---------------------------------------------------------------------------------------------

    private fun now() = System.nanoTime() / 1_000_000

    /** Whether anybody needs the socket (under [lock]). */
    private fun wanted() = watches.isNotEmpty() || waiting > 0 || now() < lingerUntil

    /** Under [lock]: keeps the socket at least [ms] from now. */
    private fun linger(ms: Long) { lingerUntil = maxOf(lingerUntil, now() + ms) }

    private fun ensureThread() {
        if (thread != null) return
        thread = Thread({ run() }, "navi-ha").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1  // Android: background (nice 10), like Bg.io
            start()
        }
    }

    /** Runs [block] with a connected wire; counts as a user of the socket meanwhile. */
    private fun <T> session(timeoutMs: Int, block: (HaWire, Long) -> T): T {
        val deadline = now() + timeoutMs
        val w: HaWire
        synchronized(lock) {
            waiting++
            linger(timing.lingerMs)
            try {
                w = awaitWire(deadline)
            } catch (e: Exception) {
                waiting--
                throw e
            }
        }
        try {
            return block(w, deadline)
        } finally {
            synchronized(lock) { waiting--; linger(timing.lingerMs) }
        }
    }

    /** Under [lock]: the connected wire, waiting until [deadline]; fails at once while the socket backs off. */
    private fun awaitWire(deadline: Long): HaWire {
        ensureThread()
        if (wire == null && backingOff) throw lastError ?: IOException("Home Assistant: not connected")
        val failed = failedAttempts
        while (true) {
            wire?.let { return it }
            if (failedAttempts != failed) throw lastError ?: IOException("Home Assistant: not connected")
            val rem = deadline - now()
            if (rem <= 0) throw IOException("Home Assistant: timeout")
            lock.wait(rem)
        }
    }

    private fun attach(x: Watch, wake: Boolean) {
        val w: HaWire?
        val g: Int
        synchronized(lock) {
            watches += x
            ensureThread()
            if (wake && wire == null) { kick = true; lock.notifyAll() }
            w = wire
            g = gen
        }
        if (w != null) x.subscribe(w, g)
    }

    private fun run() {
        var attempt = 0
        while (true) {
            val ep: Endpoint
            synchronized(lock) {
                backingOff = false
                kick = false  // this attempt is what a kick asked for
                if (!wanted()) { thread = null; lock.notifyAll(); return }
                val e = endpoint()
                if (e == null || e.token == rejectedToken) {
                    lastError = if (e == null) IOException("Home Assistant is not set up") else AuthRejected()
                    failedAttempts++
                    thread = null
                    lock.notifyAll()
                    return
                }
                ep = e
            }
            var w: HaWire? = null
            var error: IOException? = null
            var authed = false
            var idle = false
            try {
                w = open(ep)
                authenticate(w, ep.token)
                authed = true
                val list: List<Watch>
                val g: Int
                synchronized(lock) {
                    wire = w
                    g = ++gen
                    attempt = 0
                    lastError = null
                    list = watches.toList()
                    lock.notifyAll()
                }
                Log.i(TAG, "connected, ${list.size} watches")
                // Answered before the subscriptions' first events (Home Assistant answers in order).
                if (!unitKnown) postQuietly(w, JSONObject().put("type", "get_config"), onReply = { r ->
                    (r.result as? JSONObject)?.optJSONObject("unit_system")?.str("temperature")?.let { unit = it; unitKnown = true }
                })
                for (x in list) x.subscribe(w, g)
                readLoop(w)
                idle = true
            } catch (e: AuthRejected) {
                error = e
                synchronized(lock) { rejectedToken = ep.token }
                Log.w(TAG, "token refused")
            } catch (e: IOException) {
                error = e
            } catch (e: JSONException) {
                error = IOException("bad message: ${e.message}")
            } catch (e: RuntimeException) {
                error = IOException(e.toString())
            } finally {
                w?.close()
                val pending: List<(Reply) -> Unit>
                synchronized(lock) {
                    if (wire === w) wire = null
                    if (error != null) lastError = error
                    if (!authed) failedAttempts++
                    pending = replies.values.toList()
                    replies.clear()
                    events.clear()
                    lock.notifyAll()
                }
                val lost = Reply(null, error?.message ?: "connection closed")
                for (cb in pending) cb(lost)
            }
            // Closed because nobody needed it: no failure, no wait (a watch that came meanwhile reconnects at once).
            if (error is AuthRejected || idle) continue
            synchronized(lock) {
                if (!wanted()) return@synchronized
                attempt++
                Log.d(TAG, "${error?.message ?: "closed"}; retry #$attempt")
                backingOff = true
                // A newly opened watch (a page) cuts the wait short.
                val until = now() + timing.backoffMs(attempt)
                while (!kick && wanted()) {
                    val rem = until - now()
                    if (rem <= 0) break
                    lock.wait(rem)
                }
                kick = false
            }
        }
    }

    private fun authenticate(w: HaWire, token: String) {
        val hello = JSONObject(w.read(timing.connectMs))
        if (hello.str("type") != "auth_required") throw IOException("unexpected ${hello.str("type")}")
        w.send(JSONObject().put("type", "auth").put("access_token", token).toString())
        val r = JSONObject(w.read(timing.connectMs))
        when (r.str("type")) {
            "auth_ok" -> return
            "auth_invalid" -> throw AuthRejected()
            else -> throw IOException("unexpected ${r.str("type")}")
        }
    }

    /**
     * Reads until the connection breaks or nobody needs it (returns; [wire] is cleared in the same step, under [lock]);
     * pings Home Assistant when it has been quiet.
     */
    private fun readLoop(w: HaWire) {
        var lastMessage = now()
        var pingAt = 0L
        while (true) {
            val wait = synchronized(lock) {
                if (!wanted()) { if (wire === w) wire = null; lock.notifyAll(); return }
                // Lingering: wake when the linger ends (a frame that has begun is never cut off, see WebSocket).
                if (watches.isNotEmpty() || waiting > 0) timing.readMs
                else (lingerUntil - now()).coerceIn(1L, timing.readMs.toLong()).toInt()
            }
            val text = try {
                w.read(wait)
            } catch (e: SocketTimeoutException) {
                val t = now()
                if (pingAt != 0L) {
                    if (t - pingAt > timing.pongMs) throw IOException("no answer to ping")
                } else if (t - lastMessage > timing.idlePingMs) {
                    pingAt = t
                    post(w, JSONObject().put("type", "ping"))
                }
                continue
            }
            lastMessage = now()
            pingAt = 0L
            val s = text.trimStart()
            // Coalesced messages ("[…]") only come when a client asks for them; handled anyway.
            if (s.startsWith("[")) JSONArray(s).forEachObject(::dispatch)
            else dispatch(JSONObject(s))
        }
    }

    private fun dispatch(m: JSONObject) {
        val id = m.optInt("id", -1)
        when (m.str("type")) {
            "result" -> {
                val cb = synchronized(lock) { replies.remove(id) } ?: return
                val error = if (m.optBoolean("success")) null
                else m.optJSONObject("error")?.let { "${it.str("code")}: ${it.str("message")}" } ?: "failed"
                cb(Reply(if (m.isNull("result")) null else m.opt("result"), error))
            }
            "event" -> {
                val cb = synchronized(lock) { events[id] } ?: return
                m.optJSONObject("event")?.let(cb)
            }
        }
    }

    /**
     * Sends [msg] with the next id (Home Assistant wants increasing ids, so numbering and sending happen together).
     * [onReply] gets its result, [onEvent] the events of a subscription. Throws when [w] is no longer the connection.
     */
    private fun post(w: HaWire, msg: JSONObject, onReply: ((Reply) -> Unit)? = null, onEvent: ((JSONObject) -> Unit)? = null): Int {
        synchronized(sendLock) {
            val id = nextId++
            msg.put("id", id)
            synchronized(lock) {
                if (wire !== w) throw IOException("Home Assistant: connection lost")
                if (onReply != null) replies[id] = onReply
                if (onEvent != null) events[id] = onEvent
            }
            try {
                w.send(msg.toString())
            } catch (e: IOException) {
                synchronized(lock) { replies.remove(id); events.remove(id) }
                throw e
            }
            return id
        }
    }

    private fun postQuietly(w: HaWire, msg: JSONObject, onReply: ((Reply) -> Unit)? = null, onEvent: ((JSONObject) -> Unit)? = null): Int =
        try { post(w, msg, onReply, onEvent) } catch (e: IOException) { -1 }

    private fun wireOf(g: Int): HaWire? = synchronized(lock) { if (gen == g) wire else null }

    private fun subscribeMsg(ids: Collection<String>) =
        JSONObject().put("type", "subscribe_entities").put("entity_ids", JSONArray(ids.sorted()))

    // ---- watches ------------------------------------------------------------------------------------------------

    /**
     * A subscription to [ids] (and, in a second one, to the members of the light groups among them). Diffs go into
     * its own raw states; [onChange] gets an entity only when what the launcher shows changed. Null [onChange]: a
     * one-shot for [snapshot].
     */
    inner class Watch(val ids: Set<String>, private val onChange: ((EntityState) -> Unit)?) : AutoCloseable {
        private val raws = HashMap<String, RawState>()
        private val last = HashMap<String, EntityState>()
        @Volatile var subscribedGen = -1
            private set
        /** The first full state arrived (members included). */
        @Volatile var ready = false
            private set
        @Volatile var error: String? = null
            private set
        private var closed = false
        private var mainSub = -1
        private var memberSub = -1
        private var members: Set<String> = emptySet()
        private var mainLoaded = false
        private var membersLoaded = true

        fun subscribe(w: HaWire, g: Int) {
            synchronized(this) {
                if (closed || g <= subscribedGen) return
                subscribedGen = g
                // A new connection sends every state again; entities deleted meanwhile must not keep their old one.
                raws.clear()
                ready = false
                error = null
                mainLoaded = false
                membersLoaded = true
                members = emptySet()
                mainSub = -1
                memberSub = -1
                if (ids.isEmpty()) ready = true
            }
            if (ids.isEmpty()) { synchronized(lock) { lock.notifyAll() }; return }
            val id = postQuietly(w, subscribeMsg(ids),
                onReply = { r -> r.error?.let { fail(g, it) } },
                onEvent = { ev -> onEvent(g, ev, main = true) })
            keep(g, id) { mainSub = it }
        }

        /** Stores the subscription [id] posted for [g] with [store]; one its watch closed (or replaced) meanwhile ends. */
        private inline fun keep(g: Int, id: Int, store: (Int) -> Unit) {
            val stale = synchronized(this) { if (closed || subscribedGen != g) true else { store(id); false } }
            if (stale && id > 0) unsubscribe(g, id)
        }

        fun last(id: String): EntityState? = synchronized(this) { last[id] }

        fun raw(id: String): RawState? = synchronized(this) { raws[id]?.let { RawState(it.state, JSONObject(it.attrs.toString())) } }

        /** A copy of the raw states (call after [close], when no more diffs arrive). */
        fun copy(): Map<String, RawState> = synchronized(this) { HashMap(raws) }

        private fun fail(g: Int, message: String) {
            synchronized(this) { if (subscribedGen != g || closed) return; error = message }
            Log.w(TAG, "subscribe_entities: $message")
            synchronized(lock) { lock.notifyAll() }
        }

        private fun onEvent(g: Int, ev: JSONObject, main: Boolean) {
            var out: List<EntityState> = emptyList()
            var subscribeMembers: Set<String>? = null
            var oldMemberSub = -1
            var becameReady = false
            synchronized(this) {
                if (closed || subscribedGen != g) return
                val ch = HaDiff.apply(ev, raws)
                if (main) mainLoaded = true else membersLoaded = true
                // Light groups show how many members are on ("3 an"): their members are watched too.
                val need = ids.flatMapTo(HashSet()) { HaStates.groupMembers(it, raws[it]) }.apply { removeAll(ids) }
                if (!members.containsAll(need)) {
                    subscribeMembers = need
                    oldMemberSub = memberSub
                    memberSub = -1
                    members = need
                    membersLoaded = false
                }
                if (mainLoaded && membersLoaded) {
                    becameReady = !ready
                    ready = true
                    // After a reconnect: what was shown before and is missing now was deleted meanwhile.
                    out = if (becameReady) changes(ids, ch.removed + ids.filter { it !in raws && it in last })
                    else changes(affected(ch), ch.removed)
                }
            }
            if (oldMemberSub > 0) unsubscribe(g, oldMemberSub)
            subscribeMembers?.let { need ->
                val w = wireOf(g)
                val id = if (w == null) -1 else postQuietly(w, subscribeMsg(need),
                    onReply = { r -> if (r.error != null) membersFailed(g) },
                    onEvent = { e -> onEvent(g, e, main = false) })
                keep(g, id) { memberSub = it }
            }
            if (becameReady) synchronized(lock) { lock.notifyAll() }
            deliver(out)
        }

        /** The member subscription failed (e.g. a malformed member id): count the members that are known. */
        private fun membersFailed(g: Int) {
            var out: List<EntityState> = emptyList()
            var becameReady = false
            synchronized(this) {
                if (closed || subscribedGen != g || membersLoaded) return
                membersLoaded = true
                if (mainLoaded) { becameReady = !ready; ready = true; out = changes(ids, emptySet()) }
            }
            if (becameReady) synchronized(lock) { lock.notifyAll() }
            deliver(out)
        }

        /** Watched entities touched by [ch]: directly, or a light group whose member changed. */
        private fun affected(ch: HaDiff.Changes): Set<String> {
            if (ch.changed.isEmpty() && ch.removed.isEmpty()) return emptySet()
            val out = LinkedHashSet<String>()
            for (id in ids) {
                if (id in ch.changed || id in ch.removed || HaStates.groupMembers(id, raws[id]).any { it in ch.changed || it in ch.removed }) out += id
            }
            return out
        }

        /** Under the monitor: the states of [affected] that differ from what was pushed last. */
        private fun changes(affected: Collection<String>, removed: Set<String>): List<EntityState> {
            val out = ArrayList<EntityState>()
            for (id in affected) {
                // One odd entity must not break the connection (an exception here would end the read loop).
                val st = try {
                    when {
                        raws[id] != null -> mapper(id, raws)
                        id in removed -> mapper(id, mapOf(id to RawState("unavailable", JSONObject())))
                        else -> null
                    }
                } catch (e: RuntimeException) {
                    Log.w(TAG, "map $id: $e")
                    null
                } ?: continue
                if (!HaStates.same(last[id], st)) { last[id] = st; out += st }
            }
            return out
        }

        private fun deliver(states: List<EntityState>) {
            val cb = onChange ?: return
            for (s in states) try { cb(s) } catch (e: Exception) { Log.w(TAG, "onChange ${s.id}: $e") }
        }

        private fun unsubscribe(g: Int, sub: Int) {
            synchronized(lock) { events.remove(sub) }
            val w = wireOf(g) ?: return
            postQuietly(w, JSONObject().put("type", "unsubscribe_events").put("subscription", sub))
        }

        override fun close() {
            val subs: List<Int>
            val g: Int
            synchronized(this) {
                if (closed) return
                closed = true
                subs = listOf(mainSub, memberSub).filter { it > 0 }
                g = subscribedGen
            }
            val w: HaWire?
            synchronized(lock) {
                watches.remove(this)
                for (s in subs) events.remove(s)
                // The last watch: the socket lingers (the socket thread closes it when nobody came back).
                if (watches.isEmpty() && onChange != null) linger(timing.watchLingerMs)
                w = if (gen == g) wire else null
                lock.notifyAll()
            }
            if (w != null) for (s in subs) postQuietly(w, JSONObject().put("type", "unsubscribe_events").put("subscription", s))
        }
    }

    companion object {
        private const val TAG = "NaviHA"
    }
}
