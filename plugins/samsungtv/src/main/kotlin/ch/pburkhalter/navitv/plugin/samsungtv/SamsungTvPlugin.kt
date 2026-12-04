package ch.pburkhalter.navitv.plugin.samsungtv

import android.util.Base64
import ch.pburkhalter.navitv.core.Discoverable
import ch.pburkhalter.navitv.core.Field
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.SourceControl
import ch.pburkhalter.navitv.core.SourceInfo
import ch.pburkhalter.navitv.core.Tool
import ch.pburkhalter.navitv.core.ToolError
import ch.pburkhalter.navitv.core.ToolParam
import ch.pburkhalter.navitv.core.TvRemote
import ch.pburkhalter.navitv.core.TvState
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.net.WebSocket
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import java.io.IOException

/**
 * Samsung Tizen TV over two local APIs:
 * - **IP Control** (JSON-RPC over HTTPS, port 1515 up to 2019 / 1516 from 2020, [IpControl]): input source
 *   (`inputSourceControl` HDMI1..4/TV) and state (`getTVStates`). This is how Navi switches inputs.
 * - **Remote WebSocket** (wss :8002): remote keys (volume, mute, power, …).
 * Both are paired once on the TV ("Allow"); certificates are pinned on first use. A TV whose IP Control answers on
 * neither port (IP Remote off, or a model without it; the 2023 Frame: 1515 and 1516 closed, only the remote's
 * :8001/:8002 open) pairs the remote alone: keys and volume work, an input switch says what to turn on.
 *
 * Settings (`plugins.samsungtv`): host, certSha256, ipPort (0 = no IP Control answered at the last pairing),
 * ipCertSha256.
 * Secrets: `samsungtv.token` (WebSocket), `samsungtv.ipcontrol` (IP Control AccessToken).
 */
class SamsungTvPlugin : TvRemote, SourceControl, Discoverable {
    override val id = "samsungtv"
    override val name get() = t("samsungtv.name")
    override val description get() = t("samsungtv.description")
    override val secretNames = listOf("token", "ipcontrol")
    override val fields get() = listOf(Field("host", t("samsungtv.field.host"), hint = t("samsungtv.field.host_hint"), address = true))
    override val protectedKeys = setOf("host", "certSha256", "ipPort", "ipCertSha256")

    private lateinit var host: PluginHost
    private val s get() = host.settings(id)

    /** No default address (2026-11-27): the household enters its TV's on the phone page; a stored one stays. */
    override fun init(host: PluginHost) {
        this.host = host
    }

    private val token get() = host.secret("$id.token")
    private val ipToken get() = host.secret("$id.ipcontrol")

    /** The IP Control ports tried when pairing: 1516 (2020+), then 1515 (2019 and older); the tests use local ones. */
    internal var ipPorts = listOf(1516, 1515)

    /** Neither port answered at the last pairing: no inputs on this TV until IP Remote is on and it is paired again. */
    private val noIpControl get() = s.optInt("ipPort", 1515) == 0

    override fun status() = when {
        ipToken.isNotEmpty() && token.isNotEmpty() -> PluginStatus(true, t("samsungtv.status.paired", s.optString("host")))
        ipToken.isNotEmpty() -> PluginStatus(true, t("samsungtv.status.inputs_only"))
        token.isNotEmpty() && noIpControl -> PluginStatus(true, t("samsungtv.status.keys_no_inputs", s.optString("host")))
        token.isNotEmpty() -> PluginStatus(false, t("samsungtv.status.keys_only"), t("samsungtv.status.short_keys_only"))
        else -> PluginStatus(false, t("samsungtv.status.not_paired"), t("plugin.short.not_paired"))
    }

    /**
     * Where „IP Remote“ is in this TV's menu: from 2022 under Verbindung, before under Allgemein (Samsung's IP Control
     * worksheet). The year from the TV's device API; unknown: the newer menu. Blocking (one short request).
     */
    private fun ipRemoteMenu(): String {
        val year = try {
            modelYear(Http.requireOk(Http.get("http://${s.optString("host")}:8001/api/v2/", timeoutMs = 3000), "TV device API").text())
        } catch (e: Exception) { 0 }
        return if (year in 1 until 2022) t("samsungtv.menu.ip_remote_2021") else t("samsungtv.menu.ip_remote")
    }

    // ---- IP Control: inputs and state ---------------------------------------------------------------------------

    /** The last IP Control client, kept while host, port and pin stay (its TLS sessions resume). */
    @Volatile private var ipc: IpControl? = null

    /** Pins the certificate seen first (checked and written in one step: two first calls may race). */
    private fun ip(port: Int = s.optInt("ipPort", 1515)): IpControl {
        val addr = s.optString("host")
        val pin = s.optString("ipCertSha256").ifEmpty { null }
        ipc?.takeIf { it.host == addr && it.port == port && it.pin == pin }?.let { return it }
        return IpControl(addr, port, pin) { fp ->
            if (s.optString("ipCertSha256").isEmpty()) host.editSettings(id) { if (it.optString("ipCertSha256").isEmpty()) it.put("ipCertSha256", fp) }
        }.also { ipc = it }
    }

    override fun sources() = INPUTS.map { SourceInfo(it, if (it == "TV") "TV" else "HDMI ${it.removePrefix("HDMI")}") }

    /** Switches the TV input (HDMI1..4, TV). */
    override fun activate(sourceId: String) {
        val src = sourceId.uppercase()
        if (src !in INPUTS) throw IOException(t("samsungtv.error.unknown_input", sourceId))
        if (ipToken.isEmpty()) throw IOException(if (noIpControl) t("samsungtv.error.no_inputs", ipRemoteMenu()) else t("samsungtv.error.not_paired"))
        ip().call("inputSourceControl", ipToken, mapOf("inputSource" to src))
    }

    /** Current input (e.g. "HDMI3"), or null when unknown. Blocking. */
    override fun current(): String? = if (ipToken.isEmpty()) null else ip().call("getTVStates", ipToken).str("inputSource")

    // ---- power, volume, state (the control API; IP Control first, the remote's keys where a method is missing) ----

    /**
     * IP Control's `powerControl` (`powerOn` / `powerOff`). Off falls back to KEY_POWER where the TV lacks the method
     * (it answered, so it is on). On fails while the TV's network is asleep: the launcher then wakes it over HDMI-CEC.
     */
    override fun power(on: Boolean): Boolean {
        if (ipToken.isEmpty()) {
            if (on || token.isEmpty()) return false
            keys("KEY_POWER")
            return true
        }
        try {
            ip().call("powerControl", ipToken, mapOf("power" to if (on) "powerOn" else "powerOff"))
        } catch (e: IpControl.RpcError) {
            if (on || token.isEmpty()) throw e
            keys("KEY_POWER")
        }
        return true
    }

    /** IP Control's `directVolumeControl`; else the volume keys from the volume the TV reports. */
    override fun setVolume(level: Int): Boolean {
        val v = level.coerceIn(0, 100)
        if (ipToken.isEmpty()) return false
        try {
            ip().call("directVolumeControl", ipToken, mapOf("volume" to v))
        } catch (e: IpControl.RpcError) {
            val now = state()?.volume ?: throw e
            if (!volumeKeys(v - now)) throw e
        }
        return true
    }

    /** From the volume the TV reports ([setVolume]); without IP Control, the remote's volume keys. */
    override fun stepVolume(delta: Int): Boolean {
        if (delta == 0) return true
        val now = if (ipToken.isEmpty()) null else state()?.volume
        if (now != null) return setVolume(now + delta)
        return volumeKeys(delta)
    }

    /** KEY_VOLUP / KEY_VOLDOWN [delta] times (at most [MAX_KEY_STEPS]); false without the remote's pairing. */
    private fun volumeKeys(delta: Int): Boolean {
        if (token.isEmpty()) return false
        if (delta == 0) return true
        val k = if (delta > 0) "KEY_VOLUP" else "KEY_VOLDOWN"
        keys(*Array(minOf(kotlin.math.abs(delta), MAX_KEY_STEPS)) { k })
        return true
    }

    /** IP Control's `muteControl`; else KEY_MUTE when the reported state differs. */
    override fun setMuted(muted: Boolean): Boolean {
        if (ipToken.isEmpty()) return false
        try {
            ip().call("muteControl", ipToken, mapOf("mute" to if (muted) "muteOn" else "muteOff"))
        } catch (e: IpControl.RpcError) {
            val now = state()?.muted ?: throw e
            if (now != muted) { if (token.isEmpty()) throw e; keys("KEY_MUTE") }
        }
        return true
    }

    /**
     * `getTVStates` (input, volume, mute). Power is inferred: IP Control runs only while the TV is on, so an answer
     * means on and a TV that cannot be reached (refused, no route, timeout) counts as off; a refused token is an error.
     */
    override fun state(): TvState? {
        if (ipToken.isEmpty()) return null
        val o = try { ip().call("getTVStates", ipToken, timeoutMs = 4000) } catch (e: IOException) {
            if (e is IpControl.Unreachable || e is java.net.SocketTimeoutException) {
                return TvState(power = false, input = null, volume = null, muted = null)
            }
            throw e
        }
        return parseState(o)
    }

    /**
     * Pairs IP Control: tries 1516 (2020+) then 1515 (2019 and older); the TV shows "Allow". False when no port answers
     * at all (IP Remote off, or a TV without it): ipPort 0, the remote is paired alone. Any other failure (a refusal, a
     * broken answer) ends the setup as before.
     */
    internal fun pairIpControl(): Boolean {
        var last: Exception? = null
        var answered = false
        for (port in ipPorts) {
            try {
                val r = ip(port).call("createAccessToken", null, timeoutMs = 40_000)
                answered = true
                val t = r.str("AccessToken")
                if (t != null) {
                    host.setSecret("$id.ipcontrol", t)
                    host.editSettings(id) { it.put("ipPort", port) }
                    return true
                }
            } catch (e: IpControl.Unreachable) {
                last = e
            } catch (e: Exception) { last = e; answered = true }
        }
        if (!answered) {
            host.editSettings(id) { it.put("ipPort", 0) }
            return false
        }
        throw IOException(t("samsungtv.error.ip_control", last?.let { Errors.text(it) } ?: t("samsungtv.error.no_answer")))
    }

    private fun url(): String {
        // The client name the TV paired with (its token belongs to it): keep it unchanged in every language.
        val n = Base64.encodeToString("Navi TV-Box".toByteArray(), Base64.NO_WRAP)
        return "wss://${s.optString("host")}:8002/api/v2/channels/samsung.remote.control?name=$n" + if (token.isNotEmpty()) "&token=$token" else ""
    }

    /** The remote channel once the TV accepted it; the socket is closed on every other outcome. */
    private fun connect(waitMs: Int): WebSocket {
        var seen = ""
        val pin = s.optString("certSha256").ifEmpty { null }
        val ws = WebSocket.connect(url(), 5000, pin) { seen = it }
        try {
            val deadline = System.currentTimeMillis() + waitMs
            while (System.currentTimeMillis() < deadline) {
                val msg = JSONObject(ws.readText((deadline - System.currentTimeMillis()).toInt().coerceAtLeast(500)))
                when (msg.optString("event")) {
                    "ms.channel.connect" -> {
                        val t = msg.optJSONObject("data").str("token").orEmpty()
                        if (t.isNotEmpty() && t != token) host.setSecret("$id.token", t)
                        if (pin == null && seen.isNotEmpty()) host.editSettings(id) { if (it.optString("certSha256").isEmpty()) it.put("certSha256", seen) }
                        return ws
                    }
                    "ms.channel.unauthorized" -> throw IOException(t("samsungtv.error.denied"))
                    "ms.channel.timeOut" -> throw IOException(t("samsungtv.error.no_answer_tv"))
                }
            }
            throw IOException(t("samsungtv.error.timeout"))
        } catch (e: Throwable) {
            ws.close()
            throw e
        }
    }

    /** Sends remote keys; "WAIT:<ms>" pauses. */
    override fun keys(vararg keys: String) {
        if (token.isEmpty()) throw IOException(t("samsungtv.status.not_paired"))
        val ws = connect(8000)
        try {
            for (k in keys) {
                if (k.startsWith("WAIT:")) { Thread.sleep(k.removePrefix("WAIT:").toLongOrNull()?.coerceIn(0, 10_000) ?: 500); continue }
                ws.sendText(
                    JSONObject().put("method", "ms.remote.control").put(
                        "params",
                        JSONObject().put("Cmd", "Click").put("DataOfCmd", k).put("Option", "false").put("TypeOfRemote", "SendRemoteKey"),
                    ).toString(),
                )
                Thread.sleep(200)
            }
        } finally {
            ws.close()
        }
    }

    override fun setup() = SetupFlow { ui ->
        if (s.optString("host").isEmpty()) {
            ui.show(t("samsungtv.setup.no_host"), null, t("samsungtv.setup.no_host_hint"))
            return@SetupFlow
        }
        ui.show(t("samsungtv.setup.inputs"), null, t("samsungtv.setup.inputs_hint"))
        val inputs = pairIpControl()
        ui.show(t("samsungtv.setup.keys"), null, t("samsungtv.setup.keys_hint"))
        connect(30_000).close()
        ui.show(t("samsungtv.setup.done"), "✓", if (inputs) t("samsungtv.setup.done_hint") else t("samsungtv.setup.done_no_inputs", ipRemoteMenu()))
    }

    /** Samsung TVs that answer SSDP and their device API ([SamsungDiscovery]); blocking. */
    override fun discover(timeoutMs: Long): List<Found> =
        SamsungDiscovery.find(if (::host.isInitialized) host.context else null, timeoutMs)

    /**
     * [found]'s address as the TV's, like the phone page's field. Another TV drops the pairing: its tokens, the pinned
     * certificates and the IP Control port belong to the old one.
     */
    override fun useFound(found: Found): String? {
        val addr = found.address.trim()
        if (!HOST.matches(addr)) return t("samsungtv.discovery.bad_address")
        var moved = false
        host.editSettings(id) { st ->
            moved = st.optString("host") != addr
            st.put("host", addr)
            if (moved) { st.remove("certSha256"); st.remove("ipCertSha256"); st.remove("ipPort") }
        }
        if (moved) { secretNames.forEach { host.setSecret("$id.$it", null) }; ipc = null }
        return phoneInput("host", addr)
    }

    override fun tools() = listOf(
        Tool("tv_input", "Switches the Samsung TV directly to an input (HDMI1–HDMI4 or TV).",
            listOf(ToolParam("input", "Input", options = INPUTS))) { a -> activate(a.getString("input")); "TV switched to ${a.getString("input")}." },
        Tool("tv_state", "Current input, volume and mute state of the Samsung TV.", emptyList()) { _ ->
            if (ipToken.isEmpty()) throw ToolError("TV not paired") else ip().call("getTVStates", ipToken)
        },
        Tool("tv_key", "Sends a key to the Samsung TV: KEY_VOLUP, KEY_VOLDOWN, KEY_MUTE, KEY_POWER …",
            listOf(ToolParam("key", "Samsung key code"))) { a ->
            val k = a.getString("key").uppercase()
            if (!k.startsWith("KEY_")) throw ToolError("Key codes start with KEY_")
            keys(k)
            "Key $k sent."
        },
    )

    companion object {
        val INPUTS = listOf("HDMI1", "HDMI2", "HDMI3", "HDMI4", "TV")
        /** A TV's address as discovery gives it: an IPv4 address or a host name (no scheme, no port). */
        private val HOST = Regex("^(?:(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}|[A-Za-z0-9](?:[A-Za-z0-9-]{0,62}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,62}[A-Za-z0-9])?)*)$")

        /** The model year from the TV's /api/v2/ answer (device.model "23_KANTSU2E_FTV_OS80" → 2023), 0 = unknown. */
        fun modelYear(json: String): Int {
            // The answer may carry control characters, which JSON forbids.
            val m = try { JSONObject(json.filter { it >= ' ' }).optJSONObject("device")?.str("model") } catch (e: Exception) { null }.orEmpty()
            return if (m.length > 2 && m[0].isDigit() && m[1].isDigit() && m[2] == '_') 2000 + (m[0] - '0') * 10 + (m[1] - '0') else 0
        }
        /** Volume keys sent for one change at most (each takes ≈ 200 ms on the remote channel). */
        const val MAX_KEY_STEPS = 25

        /**
         * `getTVStates`' answer as [TvState] (it answered: the TV is on). Lenient where TVs differ: the volume as number
         * or text, mute as "muteOn"/"muteOff", "on"/"off" or a boolean.
         */
        fun parseState(o: JSONObject): TvState {
            val volume = when (val v = o.opt("volume")) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            }?.takeIf { it in 0..100 }
            val muted = when (val m = o.opt("mute")) {
                is Boolean -> m
                is String -> when (m.trim().lowercase()) { "muteon", "on", "true", "1" -> true; "muteoff", "off", "false", "0" -> false; else -> null }
                else -> null
            }
            val input = o.optString("inputSource").trim().ifEmpty { null }
            return TvState(power = true, input = input, volume = volume, muted = muted)
        }
    }
}
