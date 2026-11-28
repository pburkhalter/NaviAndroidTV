package ch.pburkhalter.navitv.plugin.tailscale

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import org.json.JSONObject
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Navi's end of the `:tailnet` process ([TailnetService]): binds it while the node should run ([up]) and lets go
 * ([down]: the node stops and the process ends). Binding again after the process died (killed, crashed) is the
 * system's job (BIND_AUTO_CREATE); every new connection starts the node again with the last config. Status changes
 * arrive pushed ([onStatus], any thread); calls run on the link's own thread, never on [ch.pburkhalter.navitv.core.Bg]'s
 * workers, which may be the very ones waiting for the proxy in the router. That thread ends after a minute without work.
 */
internal class TailnetLink(private val app: Context, private val onStatus: (TailnetStatus) -> Unit) {
    /** The proxy of the running node: address, user, password. */
    class Socks(val address: InetSocketAddress, val user: String, val pass: String)

    @Volatile var socks: Socks? = null
        private set
    @Volatile var connected = false
        private set

    private val worker = ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "navi-tailnet").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = java.lang.Object()
    private var bound = false
    private var service: IBinder? = null
    /** The config the node runs with (sent on every new connection). */
    @Volatile private var config: String? = null

    private val callback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != Ipc.PUSH) return super.onTransact(code, data, reply, flags)
            val st = TailnetStatus.parse(data.readString().orEmpty())
            // In order, on the link's thread; the proxy first, then the news: whoever waits for the node finds its address.
            worker.execute {
                if (socks == null && st.state != TailnetStatus.OFF) fetchProxy()
                onStatus(st)
            }
            return true
        }
    }

    /** Runs [block] on the link's thread (blocking calls of the plugin: status checks, a logout). */
    fun run(block: () -> Unit) = worker.execute(block)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            synchronized(lock) { service = binder; connected = binder != null; lock.notifyAll() }
            worker.execute {
                call(Ipc.WATCH) { it.writeStrongBinder(callback) }
                config?.let { start(it) }
            }
        }

        /** The process died (killed, crashed): the system binds again once it restarted it. */
        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(lock) { service = null; connected = false }
            socks = null
            Log.i(TAG, "tailnet process gone")
            worker.execute { onStatus(TailnetStatus.NONE) }
        }

        override fun onBindingDied(name: ComponentName?) {
            Log.i(TAG, "tailnet binding died, binding again")
            worker.execute { synchronized(lock) { unbindLocked(); bindLocked() } }
        }
    }

    /** Runs the node with [cfg] (JSON for node.go's Config): binds the process, or sends a changed config. Any thread. */
    fun up(cfg: String) {
        val changed = cfg != config
        config = cfg
        synchronized(lock) {
            if (!bound) { bindLocked(); return }
        }
        if (changed && connected) worker.execute { start(cfg) }
    }

    /** Stops the node: the binding goes, the process ends. Any thread. */
    fun down() {
        config = null
        synchronized(lock) { unbindLocked() }
        socks = null
    }

    /** Whether the process is bound (the node runs or comes up). */
    val isUp: Boolean get() = synchronized(lock) { bound }

    /**
     * Blocking (a worker thread). Signs the node out and removes its state, binding the process for it when needed
     * (up to [waitMs] for the connection). The status afterwards.
     */
    fun logout(cfg: String, waitMs: Long): TailnetStatus {
        val wasBound = isUp
        synchronized(lock) { if (!bound) bindLocked() }
        if (!awaitConnected(waitMs)) return TailnetStatus(-1, TailnetStatus.ERROR, error = "tailnet process did not start")
        socks = null
        val st = TailnetStatus.parse(call(Ipc.LOGOUT, reply = true) { it.writeString(cfg) } ?: "")
        // The node is stopped now: a later up() starts it again, even with the same config.
        config = null
        if (!wasBound) down()
        return st
    }

    /** Blocking: the node's status with its counters now (null while the process is not connected). */
    fun status(): TailnetStatus? = call(Ipc.STATUS, reply = true)?.let { TailnetStatus.parse(it) }

    private fun awaitConnected(ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        synchronized(lock) {
            while (!connected) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) return false
                lock.wait(left)
            }
        }
        return true
    }

    private fun start(cfg: String) {
        val json = call(Ipc.START, reply = true) { it.writeString(cfg) } ?: return
        fetchProxy()
        onStatus(TailnetStatus.parse(json))
    }

    private fun fetchProxy() {
        val json = call(Ipc.PROXY, reply = true) ?: return
        socks = try {
            val o = JSONObject(json)
            val addr = o.optString("addr")
            if (addr.isEmpty()) null else {
                val port = addr.substringAfterLast(':').toInt()
                Socks(InetSocketAddress(addr.substringBeforeLast(':'), port), o.optString("user"), o.optString("pass"))
            }
        } catch (e: Exception) { null }
    }

    private fun bindLocked() {
        bound = app.bindService(Intent(app, TailnetService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (!bound) Log.w(TAG, "cannot bind the tailnet service")
    }

    private fun unbindLocked() {
        if (!bound) return
        bound = false
        service = null
        connected = false
        try { app.unbindService(connection) } catch (e: IllegalArgumentException) {}
    }

    /** One transaction; null when the process is not there (or went away meanwhile). */
    private fun call(code: Int, reply: Boolean = false, write: (Parcel) -> Unit = {}): String? {
        val b = synchronized(lock) { service } ?: return null
        val data = Parcel.obtain()
        val answer = if (reply) Parcel.obtain() else null
        return try {
            write(data)
            b.transact(code, data, answer, 0)
            answer?.readString()
        } catch (e: Exception) {
            Log.d(TAG, "tailnet call $code: ${e.message}")
            null
        } finally {
            data.recycle()
            answer?.recycle()
        }
    }

    private companion object {
        const val TAG = "NaviTailnet"
    }
}
