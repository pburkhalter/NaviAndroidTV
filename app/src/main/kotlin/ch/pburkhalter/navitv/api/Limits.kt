package ch.pburkhalter.navitv.api

/** At most [max] events per sliding [windowMs] (pure, tested on the JVM). */
internal class RateWindow(private val max: Int, private val windowMs: Long) {
    private val times = ArrayDeque<Long>()

    /** Counts an event at [now] and true, or false (not counted) when [max] happened within the window already. */
    @Synchronized
    fun take(now: Long): Boolean {
        drop(now)
        if (times.size >= max) return false
        times.addLast(now)
        return true
    }

    /** Whether [max] events happened within the window (nothing is counted). */
    @Synchronized
    fun full(now: Long): Boolean {
        drop(now)
        return times.size >= max
    }

    private fun drop(now: Long) {
        while (times.isNotEmpty() && now - times.first() >= windowMs) times.removeFirst()
    }
}

/**
 * A [RateWindow] per client address (the Tizen app's limits): requests per address ([REQUESTS] per 10 s) and failed
 * logins per address ([FAILED_LOGINS] per minute, then every request of that address is refused until the window
 * passes). At most [MAX_ADDRESSES] addresses are kept; more start over (a LAN has a few dozen).
 */
internal class AddressLimits(private val max: Int, private val windowMs: Long) {
    private val windows = HashMap<String, RateWindow>()

    private fun of(address: String): RateWindow = synchronized(windows) {
        if (windows.size >= MAX_ADDRESSES && address !in windows) windows.clear()
        windows.getOrPut(address) { RateWindow(max, windowMs) }
    }

    /** Counts an event of [address]; false when the address is over its limit (the event is not counted). */
    fun take(address: String, now: Long): Boolean = of(address).take(now)

    /** Whether [address] is over its limit (nothing is counted). */
    fun full(address: String, now: Long): Boolean = synchronized(windows) { windows[address] }?.full(now) ?: false

    companion object {
        const val MAX_ADDRESSES = 256
        const val REQUESTS = 60
        const val REQUESTS_MS = 10_000L
        const val FAILED_LOGINS = 20
        const val FAILED_LOGINS_MS = 60_000L
    }
}
