package ch.pburkhalter.navitv.plugin.tailscale

/**
 * The Go node (plugins/tailscale/go, libnavitailnet.so): JSON strings in and out. Loaded only in the `:tailnet`
 * process ([TailnetService]); Navi's own process never maps the library (nor the Go runtime it starts).
 */
internal object TailnetNative {
    init { System.loadLibrary("navitailnet") }

    /** Starts the node with a config (dir, hostname, authKey, controlUrl, verbose); returns the status. */
    @JvmStatic external fun start(config: String): String

    @JvmStatic external fun status(): String

    /** Blocks until the status version is above [after] or [timeoutMs] passed; returns the status. */
    @JvmStatic external fun await(after: Long, timeoutMs: Long): String

    /** The SOCKS5 proxy: addr, user, pass (empty while stopped). Never logged. */
    @JvmStatic external fun proxy(): String

    @JvmStatic external fun stop()

    /** The default network changed: its interface name ("" = none); the node looks at the network again at once. */
    @JvmStatic external fun network(ifName: String)

    /** Signs the node out of the tailnet and removes its state dir; returns the status. */
    @JvmStatic external fun logout(config: String): String
}
