package ch.pburkhalter.navitv.plugin.tailscale

import android.app.Service
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * The tailnet node's home: a bound service in its own process (`:tailnet`, manifest), so the Go runtime's memory
 * and any crash in it stay out of Navi's process. Navi's process binds it while Tailscale should run ([TailnetLink])
 * and talks to it through [Binder] transactions with JSON strings; the proxied traffic itself goes through the node's
 * SOCKS5 port on the loopback. Bound by a process with a foreground service (Navi's API), the system keeps it at
 * that importance. The last unbind stops the node and ends the process: the Go heap goes with it.
 */
class TailnetService : Service() {
    @Volatile private var callback: IBinder? = null
    @Volatile private var ending = false
    private var watcher: Thread? = null
    private var network: ConnectivityManager.NetworkCallback? = null

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            // Not exported, so only Navi can bind; the uid check keeps it so if that ever changes.
            if (Binder.getCallingUid() != Process.myUid()) return false
            when (code) {
                Ipc.START -> reply?.writeString(TailnetNative.start(data.readString().orEmpty()))
                Ipc.STATUS -> reply?.writeString(TailnetNative.status())
                Ipc.PROXY -> reply?.writeString(TailnetNative.proxy())
                Ipc.STOP -> TailnetNative.stop()
                Ipc.LOGOUT -> reply?.writeString(TailnetNative.logout(data.readString().orEmpty()))
                Ipc.WATCH -> { callback = data.readStrongBinder(); watch() }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    override fun onCreate() {
        super.onCreate()
        alive.incrementAndGet()
        Log.i(TAG, "tailnet process up (pid ${Process.myPid()})")
        followNetwork()
    }

    override fun onBind(intent: Intent): IBinder = binder

    /** Navi let go (Tailscale off, idle): the node stops; nothing binds again, so the service and its process end. */
    override fun onUnbind(intent: Intent): Boolean {
        TailnetNative.stop()
        stopSelf()
        return false
    }

    override fun onDestroy() {
        ending = true
        network?.let { cb -> try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) } catch (_: Exception) {} }
        TailnetNative.stop()
        super.onDestroy()
        alive.decrementAndGet()
        // The Go runtime keeps its heap and threads until the process ends; this process exists only for the node. An
        // unbind and a quick bind again (Fernzugang „Erneut versuchen“) make a new instance here first: it lives on.
        Handler(Looper.getMainLooper()).postDelayed({ if (alive.get() == 0) Process.killProcess(Process.myPid()) }, 300)
    }

    /** One thread waits in the node for changes ([TailnetNative.await], no polling) and passes them to Navi. */
    private fun watch() {
        synchronized(this) {
            if (watcher != null) return
            watcher = Thread({
                var seen = -1L
                while (!ending) {
                    val json = TailnetNative.await(seen, 60_000)
                    val v = try { JSONObject(json).optLong("v", seen) } catch (e: Exception) { seen }
                    if (v != seen) { seen = v; push(json) }
                }
            }, "tailnet-watch").apply { isDaemon = true; start() }
        }
    }

    private fun push(status: String) {
        val cb = callback ?: return
        val p = Parcel.obtain()
        try {
            p.writeString(status)
            cb.transact(Ipc.PUSH, p, null, IBinder.FLAG_ONEWAY)
        } catch (e: Exception) {
            callback = null  // Navi's process is gone; it registers again when it binds anew
        } finally {
            p.recycle()
        }
    }

    /**
     * Android tells apps about network changes (the node, denied the netlink socket, would only look again every ten
     * minutes): the default network's interface goes to the node, which re-checks its paths at once.
     */
    private fun followNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            private var last: String? = null
            private fun tell(name: String) {
                if (name == last) return
                last = name
                TailnetNative.network(name)
            }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { tell(lp.interfaceName.orEmpty()) }
            override fun onLost(network: Network) { tell("") }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            network = cb
        } catch (e: Exception) { Log.w(TAG, "no network callback: ${e.message}") }
    }

    private companion object {
        const val TAG = "NaviTailnet"
        /** The service's instances alive in this process: the delayed kill waits for the last one. */
        val alive = AtomicInteger()
    }
}

/** The transactions between Navi's process ([TailnetLink]) and [TailnetService]. */
internal object Ipc {
    const val START = IBinder.FIRST_CALL_TRANSACTION
    const val STATUS = START + 1
    const val PROXY = START + 2
    const val STOP = START + 3
    const val LOGOUT = START + 4
    const val WATCH = START + 5
    /** Service → Navi (one way): a new status. */
    const val PUSH = START + 10
}
