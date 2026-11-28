package ch.pburkhalter.navitv.plugin.tailscale

import android.app.Activity
import android.app.Application
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Field
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.SetupUi
import ch.pburkhalter.navitv.core.Tool
import ch.pburkhalter.navitv.core.ToolError
import ch.pburkhalter.navitv.core.ToolParam
import ch.pburkhalter.navitv.core.Tunnel
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL

/**
 * Tailscale for Navi's own connections (docs/plugins.md → Tailscale): friends' TVs outside the home reach the owner's
 * media library through that tailnet without the Tailscale app. A tsnet node (Go, plugins/tailscale/go) runs in Navi's
 * `:tailnet` process ([TailnetService], [TailnetLink]); Navi's process only routes ([TunnelRouter]: tailnet hosts
 * through the node's SOCKS5 proxy, the rest as before).
 *
 * Not in use (not signed in: every TV at home) nothing of it runs: no routing, no link, no thread, no process, the
 * library is never loaded; the plugin only counts Navi's activities. Signing in (a key, the browser) installs the
 * routing, switching off or signing out removes it again.
 *
 * Login: a pre-approved, tagged auth key typed on the phone page (the owner's admin console; used once, then dropped),
 * or the person's account in the browser (the login URL as a QR code on the TV). Optional `controlUrl` for Headscale.
 *
 * When it runs: on and signed in, while a Navi page is in front, while a tailnet connection is open (the player), and
 * for [idleMs] after the last one; then the node stops and its process ends (the box's RAM, no wake-ups while the TV
 * sleeps). A tailnet request brings it back (the request waits the 1–3 s).
 *
 * Config `plugins.tailscale`: `active` (default on), `signedIn` (set by the plugin), `controlUrl`, `hosts` (more hosts
 * through the tunnel; the media library's server always is), `hostname`, `idleMinutes` (default 10), `verbose`
 * (tsnet's log). Secret `authKey`.
 */
class TailscalePlugin : Tunnel {
    override val id = "tailscale"
    override val name = "Tailscale"
    override val description get() = t("tailscale.description")
    override val secretNames = listOf(KEY)
    override val fields get() = listOf(Field(KEY, t("tailscale.phone.key"), secret = true, hint = t("tailscale.phone.key_hint")))
    /** Where the key goes and which hosts the tunnel carries: only on the TV, the phone page or adb. */
    override val protectedKeys = setOf("controlUrl", "hosts", "hostname", "signedIn")
    override val hasSetup get() = true
    override val licenses get() = listOf(t("tailscale.licenses"))

    private lateinit var host: PluginHost
    /** Made when the tunnel is first used ([evaluateNow]) and kept; unbound, it holds nothing (no thread, no process). */
    private val linkMade = lazy { TailnetLink(host.context.applicationContext, ::onStatus) }
    private val link by linkMade
    private val linkOrNull: TailnetLink? get() = if (linkMade.isInitialized()) link else null
    /** Installed while on and in use (main thread). */
    @Volatile private var router: TunnelRouter? = null
    private val s get() = host.settings(id)

    @Volatile private var st: TailnetStatus = TailnetStatus.NONE
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val changed = java.lang.Object()
    /** An interactive login was asked for (this process): the node runs without a key and shows its login URL. */
    @Volatile private var loginWanted = false
    /** Navi's activities in front (main thread). */
    private var started = 0
    private var everStarted = false
    /** Until when the node stays up for tailnet traffic (wall clock ms): the last demand + [idleMs]. */
    @Volatile private var busyUntil = 0L
    @Volatile private var alsoRoute: () -> List<String> = { emptyList() }
    @Volatile private var hostsCache: Pair<Long, Pair<List<String>, List<String>>>? = null

    /**
     * Process start: signed in, the routing goes in at once (the first requests of a cold start may be the library's);
     * otherwise nothing but the activity count. A key or a login started later installs it ([evaluate]).
     */
    override fun init(host: PluginHost) {
        this.host = host
        (host.context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(lifecycle)
        if (enabled && signedIn) routing(true)
    }

    /** Installs or removes [router] (main thread). */
    private fun routing(on: Boolean) {
        val r = router
        if (on && r == null) router = TunnelRouter(gate).also { it.install() }
        if (!on && r != null) { router = null; r.uninstall() }
    }

    // ---- state ---------------------------------------------------------------------------------------------------

    override var enabled: Boolean
        get() = s.optBoolean("active", true)
        set(on) {
            host.editSettings(id) { it.put("active", on) }
            evaluate()
        }

    /** Logged in once (seen connected) and not signed out since. */
    private val signedIn: Boolean get() = s.optBoolean("signedIn", false)

    private val authKey: String get() = host.secret("$id.$KEY")

    /** Something to connect with: a login, a key waiting to be used, or an interactive login asked for. */
    private val configured: Boolean get() = signedIn || authKey.isNotEmpty() || loginWanted

    override val inUse: Boolean get() = configured

    override fun mayCarry(address: String): Boolean = TunnelRules.hostOf(address)?.let(TunnelRules::mayCarry) ?: false

    /** How long the node stays up after the last use while Navi is behind other apps (config `idleMinutes`, 1–240). */
    private val idleMs: Long get() = s.optInt("idleMinutes", IDLE_DEFAULT_MIN).coerceIn(1, 240) * 60_000L

    override fun status(): PluginStatus {
        val line = TailnetStatus.line(enabled, signedIn, authKey.isNotEmpty(), st)
        return PluginStatus(TailnetStatus.ready(enabled, signedIn, st), line, TailnetStatus.short(enabled, signedIn, st))
    }

    override fun routeAlso(hosts: () -> List<String>) { alsoRoute = hosts; hostsCache = null }

    override fun routedHosts(): List<String> = hosts().let { (own, library) -> (own + library).distinct() }

    /**
     * The field's hosts (always through the tunnel) and the launcher's (the media library's server: through it unless
     * it is on the local network; an address only when it is a tailnet one), recomputed at most every 10 s (they are
     * asked per request).
     */
    private fun hosts(): Pair<List<String>, List<String>> {
        val now = System.currentTimeMillis()
        hostsCache?.let { (at, lists) -> if (now - at < 10_000) return lists }
        val own = TunnelRules.parseHosts(s.optString("hosts"))
        val library = try {
            alsoRoute().mapNotNull { TunnelRules.hostOf(it) }.filter(TunnelRules::mayCarry)
        } catch (e: Exception) { emptyList() }
        return (own to library).also { hostsCache = now to it }
    }

    private fun onStatus(next: TailnetStatus) {
        // A push the link still had queued when the node was let go is stale.
        if (next !== TailnetStatus.NONE && linkOrNull?.isUp != true) return
        st = next
        when (next.state) {
            TailnetStatus.RUNNING -> {
                if (!signedIn) host.editSettings(id) { it.put("signedIn", true) }
                // The key did its job (registration); a reusable one must not stay on a friend's TV.
                if (authKey.isNotEmpty()) host.setSecret("$id.$KEY", null)
                loginWanted = false
            }
            // A login that no longer holds (the device was removed or expired): signed out, the node stops.
            TailnetStatus.NEEDS_LOGIN -> if (signedIn && !loginWanted) {
                host.editSettings(id) { it.put("signedIn", false) }
                Log.i(TAG, "login no longer valid")
                evaluate()
            }
        }
        synchronized(changed) { changed.notifyAll() }
    }

    // ---- when the node runs ----------------------------------------------------------------------------------------

    /** Counts Navi's activities; only while the routing is in does a start or stop bring the node up or let it rest. */
    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            started++
            val first = !everStarted
            everStarted = true
            if (router == null) return
            Bg.main.removeCallbacks(idleCheck)
            // The first start after the process started waits a little: Navi's own cold start comes first.
            Bg.main.removeCallbacks(evaluateNow)
            Bg.main.postDelayed(evaluateNow, if (first) FIRST_START_DELAY_MS else 0)
        }
        override fun onActivityStopped(activity: Activity) {
            started--
            if (started > 0) return
            started = 0
            if (router == null) return
            // Leaving Navi counts as use: a quick look at another app does not cost a reconnect.
            busyUntil = maxOf(busyUntil, System.currentTimeMillis() + idleMs)
            evaluate()
        }
        override fun onActivityCreated(activity: Activity, state: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }

    private fun evaluate() { Bg.main.post(evaluateNow) }

    /**
     * Main thread: off or not in use, the node stops and the routing goes at once. Otherwise the routing is in and the
     * node up while wanted (a page in front, a login under way, tailnet traffic lately); else the idle check decides.
     */
    private val evaluateNow = Runnable {
        val now = System.currentTimeMillis()
        if (!enabled || !configured) {
            Bg.main.removeCallbacks(idleCheck)
            if (linkOrNull?.isUp == true) stopNode()
            routing(false)
            return@Runnable
        }
        routing(true)
        when {
            started > 0 || loginWanted || now < busyUntil -> { link.up(nodeConfig()); if (started == 0) scheduleIdle(busyUntil - now) }
            linkOrNull?.isUp == true -> scheduleIdle(0)
        }
    }

    private fun scheduleIdle(ms: Long) {
        Bg.main.removeCallbacks(idleCheck)
        Bg.main.postDelayed(idleCheck, ms.coerceAtLeast(1_000))
    }

    /** Lets the process go; the status forgets the last run (its error too): a resting node shows as such. */
    private fun stopNode() {
        linkOrNull?.down()
        onStatus(TailnetStatus.NONE)
    }

    /**
     * Navi behind other apps: the node stops once no byte went through it, no request asked for it and Navi has not been
     * left for [idleMs] (an open but silent keep-alive connection does not count; a stream does).
     */
    private val idleCheck = Runnable {
        if (started > 0 || linkOrNull?.isUp != true) return@Runnable
        link.run {
            val now = System.currentTimeMillis()
            val quietSince = maxOf(link.status()?.lastUse ?: 0L, busyUntil - idleMs)
            val left = quietSince + idleMs - now
            Bg.main.post {
                when {
                    started > 0 || loginWanted -> {}
                    left > 0 -> scheduleIdle(left)
                    else -> { Log.i(TAG, "idle: stopping the node"); stopNode() }
                }
            }
        }
    }

    /** The node's config (node.go Config). */
    private fun nodeConfig(): String = JSONObject()
        .put("dir", stateDir.path)
        .put("hostname", s.optString("hostname").ifEmpty { defaultHostname() })
        .put("controlUrl", s.optString("controlUrl"))
        .put("verbose", s.optBoolean("verbose", false))
        .apply { authKey.takeIf { it.isNotEmpty() && !signedIn }?.let { put("authKey", it) } }
        .toString()

    private val stateDir: File get() = File(host.context.filesDir, "tailnet")

    /** "navi-" + the TV's name (Android's device name, else its model) as a DNS label. */
    private fun defaultHostname(): String {
        val ctx = host.context
        val raw = Settings.Global.getString(ctx.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: Build.MODEL ?: "tv"
        return "navi-" + TunnelRules.dnsLabel(raw).ifEmpty { "tv" }
    }

    /** The router's view of the plugin. */
    private val gate = object : TunnelRouter.Gate {
        override val routing: Boolean get() = enabled && configured
        override fun listed(): Collection<String> = hosts().first
        override fun preferred(): Collection<String> = hosts().second
        override val magicSuffix: String? get() = st.dnsSuffix
        override val credential: Pair<String, String>? get() = link.socks?.let { it.user to it.pass }

        override fun proxy(waitMs: Long): InetSocketAddress? {
            busyUntil = System.currentTimeMillis() + idleMs
            link.socks?.let { if (link.isUp) return it.address }
            evaluate()
            if (waitMs <= 0) return null
            val end = System.currentTimeMillis() + waitMs
            synchronized(changed) {
                while (link.socks == null) {
                    val left = end - System.currentTimeMillis()
                    if (left <= 0) break
                    changed.wait(left)
                }
            }
            return link.socks?.address
        }
    }

    // ---- sign in and out -------------------------------------------------------------------------------------------

    /** An interactive login: the node starts without a key; its login URL arrives in the status. */
    private fun loginInBrowser() {
        loginWanted = true
        evaluate()
    }

    /** Blocking. Signs out: the device leaves the network; a new login needs a key or the browser again. */
    private fun signOut() {
        loginWanted = false
        host.setSecret("$id.$KEY", null)
        val after = link.logout(logoutConfig(), 15_000)
        host.editSettings(id) { it.put("signedIn", false) }
        if (after.error != null) Log.w(TAG, "sign out: ${after.error}")
        // The process goes at once: a push the logged-out node still sends cannot become the state.
        stopNode()
        evaluate()
    }

    private fun logoutConfig() = JSONObject().put("dir", stateDir.path)
        .put("hostname", s.optString("hostname").ifEmpty { defaultHostname() })
        .put("controlUrl", s.optString("controlUrl")).toString()

    /** Waits up to [ms] for a status change (setup flow, phone input). */
    private fun waitChange(ms: Long) = synchronized(changed) { changed.wait(ms) }

    private fun awaitState(ms: Long, done: (TailnetStatus) -> Boolean): TailnetStatus {
        val end = System.currentTimeMillis() + ms
        while (!done(st)) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) break
            waitChange(minOf(left, 1_000))
        }
        return st
    }

    // ---- phone page -----------------------------------------------------------------------------------------------

    override fun phoneSteps(): List<PhoneStep> {
        val steps = ArrayList<PhoneStep>()
        if (signedIn) steps += PhoneStep.Done(status().text)
        steps += PhoneStep.Text(t("tailscale.phone.intro"))
        if (s.optString("controlUrl").isEmpty()) steps += PhoneStep.Link(t("tailscale.phone.keys_link"), ADMIN_KEYS)
        steps += PhoneStep.Text(t("tailscale.phone.key_kind"))
        steps += PhoneStep.Input(KEY, t("tailscale.phone.key"), secret = true, hint = t("tailscale.phone.key_hint"))
        steps += PhoneStep.Input("hosts", t("tailscale.phone.hosts"), hint = t("tailscale.phone.hosts_hint"))
        steps += PhoneStep.Input("hostname", t("tailscale.phone.hostname"), hint = t("tailscale.phone.hostname_hint", defaultHostname()))
        steps += PhoneStep.Input("controlUrl", t("tailscale.phone.control"), hint = t("tailscale.phone.control_hint"))
        if (signedIn) steps += PhoneStep.Action("signout", t("tailscale.setup.sign_out"))
        return steps
    }

    /** "-" clears a text field (the page sends no empty values). */
    override fun phoneInput(key: String, value: String): String? {
        val v = value.trim()
        return when (key) {
            KEY -> keyInput(v)
            "hosts" -> {
                val hosts = if (v == "-") emptyList() else TunnelRules.parseHosts(v)
                host.editSettings(id) { if (hosts.isEmpty()) it.remove("hosts") else it.put("hosts", hosts.joinToString(", ")) }
                hostsCache = null
                router?.forget()
                null
            }
            "hostname" -> {
                val name = if (v == "-") "" else TunnelRules.dnsLabel(v)
                host.editSettings(id) { if (name.isEmpty()) it.remove("hostname") else it.put("hostname", name) }
                evaluate()
                null
            }
            "controlUrl" -> controlInput(v)
            "signout" -> { signOut(); null }
            else -> null
        }
    }

    /** A new key (stored by the launcher before this): checked, then the node logs in with it (a signed-in one anew). */
    private fun keyInput(key: String): String? {
        if (key.length < 16 || key.any { it.isWhitespace() }) {
            host.setSecret("$id.$KEY", null)
            return t("tailscale.error.not_a_key")
        }
        if (signedIn) {
            // A key for another login (another tailnet or tag): sign out first (that drops keys), keep the new one.
            signOut()
            host.setSecret("$id.$KEY", key)
        }
        loginWanted = false
        busyUntil = System.currentTimeMillis() + idleMs
        evaluate()
        val end = awaitState(KEY_WAIT_MS) { it.running || it.state == TailnetStatus.NEEDS_APPROVAL || it.error != null }
        return when {
            end.running -> null
            end.state == TailnetStatus.NEEDS_APPROVAL -> t("tailscale.status.needs_approval")
            // Refused by the coordination server: the TV does not keep trying it; the person gets the reason.
            end.error != null -> { host.setSecret("$id.$KEY", null); evaluate(); t("tailscale.status.error", end.error) }
            else -> t("tailscale.phone.key_saved")
        }
    }

    private fun controlInput(v: String): String? {
        val url = if (v == "-") "" else v.trimEnd('/')
        if (url.isNotEmpty()) {
            val ok = (url.startsWith("https://") || url.startsWith("http://")) && TunnelRules.hostOf(url) != null && !url.contains(' ')
            if (!ok) return t("tailscale.error.control_url")
        }
        if (url == s.optString("controlUrl")) return null
        // Another coordination server: the old login and any key belong to the old one.
        if (signedIn || stateDir.exists()) signOut()
        host.setSecret("$id.$KEY", null)
        host.editSettings(id) { if (url.isEmpty()) it.remove("controlUrl") else it.put("controlUrl", url) }
        return null
    }

    // ---- setup flow (Einstellungen → Dienste & Zugänge → Fernzugang, the wizard) ---------------------------------

    /**
     * One live page for everything (the setup subpage renders it): it shows the node's state as it changes and offers what
     * fits — switch on, sign in (key on the phone page or the browser's QR code), switch off, sign out, retry. Each
     * step returns false when the person leaves.
     */
    override fun setup() = SetupFlow { ui ->
        try {
            while (!ui.cancelled) {
                val cur = st
                val stay = when {
                    !enabled -> offStep(ui)
                    cur.running -> connectedStep(ui, cur)
                    !configured -> chooseLogin(ui)
                    cur.state == TailnetStatus.NEEDS_LOGIN && cur.authUrl != null -> browserStep(ui, cur, cur.authUrl)
                    cur.state == TailnetStatus.NEEDS_APPROVAL || cur.state == TailnetStatus.ERROR ||
                        cur.state == TailnetStatus.STOPPED || (cur.state == TailnetStatus.STARTING && cur.error != null) -> problemStep(ui, cur)
                    else -> connectingStep(ui, cur)
                }
                if (!stay) return@SetupFlow
            }
        } finally { endLoginWish() }
    }

    private fun offStep(ui: SetupUi): Boolean {
        ui.show(t("tailscale.setup.off"), null, t("tailscale.setup.off_hint"))
        if (ui.choose(t("tailscale.setup.off"), listOf(t("tailscale.setup.switch_on"), t("tailscale.setup.done"))) != 0) return false
        enabled = true
        return true
    }

    private fun connectedStep(ui: SetupUi, cur: TailnetStatus): Boolean {
        ui.show(t("tailscale.setup.connected"), "✓", connectedHint(cur))
        val options = listOf(t("tailscale.setup.done"), t("tailscale.setup.switch_off"), t("tailscale.setup.sign_out"))
        when (ui.choose(TailnetStatus.line(true, true, false, cur), options)) {
            1 -> enabled = false
            2 -> if (ui.choose(t("tailscale.setup.sign_out_ask"), listOf(t("tailscale.setup.sign_out"), t("tailscale.setup.cancel"))) == 0) {
                ui.show(t("tailscale.setup.signing_out"))
                signOut()
            }
            else -> return false
        }
        return true
    }

    /** The browser login: its URL as a QR code until the person signed in (or the URL changed). */
    private fun browserStep(ui: SetupUi, cur: TailnetStatus, url: String): Boolean {
        ui.show(t("tailscale.setup.browser"), null, t("tailscale.setup.browser_hint"))
        ui.link(url, t("tailscale.setup.browser_caption"))
        awaitState(LOGIN_WAIT_MS) { ui.cancelled || it.authUrl != cur.authUrl || it.state != TailnetStatus.NEEDS_LOGIN }
        return true
    }

    private fun problemStep(ui: SetupUi, cur: TailnetStatus): Boolean {
        ui.show(TailnetStatus.line(true, signedIn, authKey.isNotEmpty(), cur), null, t("tailscale.setup.problem_hint"))
        val options = listOf(t("tailscale.setup.retry"), t("tailscale.setup.sign_out"), t("tailscale.setup.done"))
        when (ui.choose(t("tailscale.setup.what_now"), options)) {
            0 -> { stopNode(); evaluate(); awaitState(START_WAIT_MS) { ui.cancelled || it.state != TailnetStatus.OFF } }
            1 -> { ui.show(t("tailscale.setup.signing_out")); signOut() }
            else -> return false
        }
        return true
    }

    /** Starting, or resting (Navi is in front, so it comes up now); asks after a while without any change. */
    private fun connectingStep(ui: SetupUi, cur: TailnetStatus): Boolean {
        evaluate()
        ui.show(t("tailscale.status.connecting"), null, if (loginWanted) t("tailscale.setup.preparing") else "")
        val end = awaitState(START_WAIT_MS) { ui.cancelled || it.state != cur.state || it.version != cur.version }
        if (ui.cancelled || end.state != cur.state || end.version != cur.version) return true
        // Nothing moved (no network, the coordination server unreachable).
        val options = listOf(t("tailscale.setup.wait"), t("tailscale.setup.sign_out"), t("tailscale.setup.done"))
        when (ui.choose(t("tailscale.setup.slow"), options)) {
            0 -> {}
            1 -> { ui.show(t("tailscale.setup.signing_out")); signOut() }
            else -> return false
        }
        return true
    }

    /** The setup page closed: a browser login that was not finished is not wanted any more (the node may rest). */
    private fun endLoginWish() {
        if (loginWanted && !signedIn) { loginWanted = false; evaluate() }
    }

    /** Not signed in: a key on the phone page, or the browser. False = the person left. */
    private fun chooseLogin(ui: SetupUi): Boolean {
        ui.show(t("tailscale.setup.sign_in"), null, t("tailscale.setup.sign_in_hint"))
        val options = listOf(t("tailscale.setup.with_key"), t("tailscale.setup.with_browser"), t("tailscale.setup.cancel"))
        when (ui.choose(t("tailscale.setup.how"), options)) {
            0 -> {
                ui.show(t("tailscale.setup.key_title"), null, t("tailscale.setup.key_hint"))
                ui.link(host.phoneSetupUrl(id), t("tailscale.setup.key_caption"))
                while (!ui.cancelled && authKey.isEmpty() && !signedIn) waitChange(1_000)
            }
            1 -> loginInBrowser()
            else -> return false
        }
        return !ui.cancelled
    }

    private fun connectedHint(cur: TailnetStatus): String {
        val parts = ArrayList<String>()
        if (cur.online > 0) parts += if (cur.online == 1) t("tailscale.setup.one_device") else t("tailscale.setup.devices", cur.online)
        val hosts = routedHosts()
        if (hosts.isNotEmpty()) parts += t("tailscale.setup.via", hosts.joinToString(", "))
        cur.health?.let { parts += it }
        return parts.joinToString("\n")
    }

    // ---- tools (API / MCP) -----------------------------------------------------------------------------------------

    override fun tools(): List<Tool> = listOf(
        Tool("tailscale_status", "Tailscale (remote access to the media library): on, signed in, state, own tailnet address, " +
            "tailnet, peers, last error, the login URL while a browser login waits, routed hosts, the proxy's open " +
            "connections and bytes.", emptyList()) {
            val cur = linkOrNull?.status() ?: st
            JSONObject().put("enabled", enabled).put("signedIn", signedIn).put("state", cur.state).put("ip", cur.ip)
                .put("tailnet", cur.tailnet).put("peers", cur.peers).put("online", cur.online).put("error", cur.error)
                .put("health", cur.health)
                .put("loginUrl", cur.authUrl)
                .put("connections", cur.conns).put("rxBytes", cur.rx).put("txBytes", cur.tx)
                .put("routedHosts", JSONArray(routedHosts())).put("line", status().text)
        },
        Tool("tailscale_fetch", "Diagnostics through Tailscale with Navi's own network code: 'download' streams an http(s) URL " +
            "with HttpURLConnection (as the library and the player do) and reports bytes, time and throughput; 'image' " +
            "loads it as the image loader does (core Http) and decodes it; 'websocket' opens a ws(s) URL with core " +
            "WebSocket (as Home Assistant does) and returns its first message. Only tailnet hosts.", listOf(
            ToolParam("url", "URL of a tailnet host (100.x address, MagicDNS name, a routed host)"),
            ToolParam("kind", "download (default), image or websocket", required = false, options = listOf("download", "image", "websocket")),
            ToolParam("maxMb", "download: stop after this many MB (default 256)", required = false),
        )) { args ->
            when (args.optString("kind", "download")) {
                "image" -> image(args.optString("url"))
                "websocket" -> websocket(args.optString("url"))
                else -> fetch(args.optString("url"), args.optInt("maxMb", 256))
            }
        },
    )

    /** The tool's checks: a URL of [schemes] whose host goes through the tunnel. */
    private fun tailnetUri(url: String, vararg schemes: String): java.net.URI {
        val u = try { java.net.URI(url) } catch (e: Exception) { throw ToolError("bad url") }
        if (u.scheme?.lowercase() !in schemes || u.host == null) throw ToolError("${schemes.joinToString("/")} only")
        if (router?.proxyFor(u.host) == null) throw ToolError("not a tailnet host (or Tailscale is off): ${u.host}")
        return u
    }

    private fun image(url: String): JSONObject {
        tailnetUri(url, "http", "https")
        val t0 = System.nanoTime()
        val r = ch.pburkhalter.navitv.core.net.Http.get(url, timeoutMs = 8000, maxBytes = 8L shl 20)
        val ms = (System.nanoTime() - t0) / 1_000_000
        val bm = BitmapFactory.decodeByteArray(r.body, 0, r.body.size)
        val out = JSONObject().put("code", r.code).put("bytes", r.body.size).put("ms", ms)
        if (bm != null) { out.put("image", "${bm.width}x${bm.height}"); bm.recycle() } else out.put("image", JSONObject.NULL)
        return out
    }

    private fun websocket(url: String): JSONObject {
        tailnetUri(url, "ws", "wss")
        val t0 = System.nanoTime()
        val ws = ch.pburkhalter.navitv.core.net.WebSocket.connect(url, 8000)
        try {
            val msg = ws.readText(8000)
            return JSONObject().put("message", msg).put("ms", (System.nanoTime() - t0) / 1_000_000)
        } finally { ws.close() }
    }

    private fun fetch(url: String, maxMb: Int): JSONObject {
        val u = tailnetUri(url, "http", "https").toURL()
        val limit = maxMb.coerceIn(1, 2048).toLong() shl 20
        val t0 = System.nanoTime()
        val c = u.openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            val code = c.responseCode
            val firstByte = (System.nanoTime() - t0) / 1_000_000
            var total = 0L
            (if (code >= 400) c.errorStream else c.inputStream)?.use { input ->
                val buf = ByteArray(64 * 1024)
                while (total < limit) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                }
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            return JSONObject().put("code", code).put("bytes", total).put("ms", ms).put("firstByteMs", firstByte)
                .put("mbitPerSecond", if (ms > 0) Math.round(total * 8.0 / ms / 10.0) / 100.0 else 0.0)
        } finally { c.disconnect() }
    }

    private companion object {
        const val TAG = "NaviTailnet"
        const val KEY = "authKey"
        const val ADMIN_KEYS = "https://login.tailscale.com/admin/settings/keys"
        /** Navi behind other apps, no tailnet traffic: the node stops after this long (config `idleMinutes`). */
        const val IDLE_DEFAULT_MIN = 10
        const val FIRST_START_DELAY_MS = 1_500L
        const val KEY_WAIT_MS = 25_000L
        const val START_WAIT_MS = 20_000L
        const val LOGIN_WAIT_MS = 10 * 60_000L
    }
}
