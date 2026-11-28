package ch.pburkhalter.navitv.plugin.tailscale

import ch.pburkhalter.navitv.core.t
import org.json.JSONObject

/**
 * The node's status as the Go side reports it (node.go `Status`): [state] one of the STATE_* names, the own tailnet
 * address, the tailnet's name, peers, a login URL while an interactive login waits, the last error; and the proxy's
 * counters (open connections, bytes, the last use) for the idle rule. [version] grows with every change of the rest.
 */
internal class TailnetStatus(
    val version: Long,
    val state: String,
    val ip: String? = null,
    val tailnet: String? = null,
    val dnsSuffix: String? = null,
    val peers: Int = 0,
    /** Peers connected to the coordination server now (the rest are offline or logged out). */
    val online: Int = 0,
    val authUrl: String? = null,
    val error: String? = null,
    val health: String? = null,
    val conns: Int = 0,
    val rx: Long = 0,
    val tx: Long = 0,
    val lastUse: Long = 0,
) {
    val running: Boolean get() = state == RUNNING

    companion object {
        const val OFF = "off"
        const val STARTING = "starting"
        const val NEEDS_LOGIN = "needsLogin"
        const val NEEDS_APPROVAL = "needsApproval"
        const val RUNNING = "running"
        const val STOPPED = "stopped"
        const val ERROR = "error"

        val NONE = TailnetStatus(-1, OFF)

        fun parse(json: String): TailnetStatus = try {
            val o = JSONObject(json)
            fun str(k: String) = o.optString(k).takeIf { it.isNotEmpty() }
            TailnetStatus(
                o.optLong("v", -1), o.optString("state", OFF), str("ip"), str("tailnet"), str("dnsSuffix"),
                o.optInt("peers"), o.optInt("online"), str("authUrl"), str("error"), str("health"),
                o.optInt("conns"), o.optLong("rx"), o.optLong("tx"), o.optLong("lastUse"),
            )
        } catch (e: Exception) { TailnetStatus(-1, ERROR, error = e.message) }

        /**
         * The status line of Einstellungen and the wizard: off, not signed in, connecting, connected with the address and
         * tailnet, waiting for the browser or an admin, or the error. [signedIn]: seen connected and not signed out (an idle
         * node is "ready, connects when needed").
         */
        fun line(enabled: Boolean, signedIn: Boolean, keyPending: Boolean, st: TailnetStatus): String = when {
            !enabled -> t("tailscale.status.off")
            st.state == RUNNING -> listOfNotNull(t("tailscale.status.connected"), st.ip, st.tailnet).joinToString(" · ")
            st.state == NEEDS_LOGIN -> t("tailscale.status.needs_login")
            st.state == NEEDS_APPROVAL -> t("tailscale.status.needs_approval")
            st.state == STOPPED -> t("tailscale.status.stopped")
            // A key login the coordination server refused stays "starting" in the node, with the reason.
            st.state == ERROR || (st.state == STARTING && st.error != null) -> t("tailscale.status.error", st.error ?: "?")
            st.state == STARTING -> t("tailscale.status.connecting")
            signedIn -> t("tailscale.status.idle")
            keyPending -> t("tailscale.status.connecting")
            else -> t("tailscale.status.signed_out")
        }

        /** Whether the tunnel is usable: on, signed in, neither failed nor waiting for an admin's approval. */
        fun ready(enabled: Boolean, signedIn: Boolean, st: TailnetStatus) = enabled && signedIn && st.state != ERROR && st.state != NEEDS_APPROVAL

        /** The not-ready state alone for a list row ([ch.pburkhalter.navitv.core.PluginStatus.short]); null = [line] is short. */
        fun short(enabled: Boolean, signedIn: Boolean, st: TailnetStatus): String? = when {
            !enabled || ready(enabled, signedIn, st) -> null
            st.state == NEEDS_APPROVAL -> t("tailscale.status.short_approval")
            st.state == ERROR || st.error != null -> t("common.error")
            !signedIn -> t("plugin.short.signed_out")
            else -> null
        }
    }
}
