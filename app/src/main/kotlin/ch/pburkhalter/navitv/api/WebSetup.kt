package ch.pburkhalter.navitv.api

import android.content.Context
import ch.pburkhalter.navitv.api.setup.SetupHtml
import ch.pburkhalter.navitv.api.setup.SetupPage
import ch.pburkhalter.navitv.api.setup.SetupSessions
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.plugins.PluginRegistry
import java.net.URLEncoder

/**
 * Phone setup page (`<base>/setup`), the facade the rest of Navi uses: the page's address with the PIN ([urlFor]), the
 * TV side's flows (a QR code that reports what is still open), the wizard's step the TV shows ([tvStep]) and the
 * section anchors. The page itself lives in [ch.pburkhalter.navitv.api.setup]: [SetupSessions] (PIN, session cookie,
 * the last save's message), [SetupPage] (routes and saves), [SetupHtml] and its sections (one page, a section per
 * service or topic, compact when done), [ch.pburkhalter.navitv.api.setup.SetupAssets] (its stylesheet and script,
 * served by itself so the page's CSP allows no inline code). Secrets are written, never shown. Texts are in the box's UI
 * language (the same bundles as the TV).
 */
object WebSetup {
    /** The PIN the TV shows (null: closed). */
    val pin: String? get() = SetupSessions.pin

    /** Increments on every successful save (the TV page shows progress). */
    @Volatile var saves = 0
        internal set

    /**
     * The setup wizard's step the TV shows now (null: no wizard), so the phone page says where the person is
     * („Gerade am Fernseher · Schritt 8 von 10“) and leads to that step's section first. Set by the wizard.
     */
    @Volatile var tvStep: TvStep? = null

    /** A wizard step for the phone page: its section [anchor] (a plugin id or an ANCHOR_*), [index] of [count], [title]. */
    class TvStep(val anchor: String, val index: Int, val count: Int, val title: String)

    /** Sections of the page besides the plugins (their ids are the plugin ids). */
    const val ANCHOR_HOME = "home"
    const val ANCHOR_WAKE = "wake"
    const val ANCHOR_MUSIC = "music"
    const val ANCHOR_WEATHER = "weather"
    /** The search's dictation field (H1: Suche's „Sprechen“ without a microphone on the box). */
    const val ANCHOR_SEARCH = "search"
    /** A reported problem's note (H2, s4): the phone's keyboard writes it, the TV's sheet takes it. */
    const val ANCHOR_NOTE = "note"
    /** Profiles (I1): accounts added, PINs, signing out. */
    const val ANCHOR_PROFILES = "profiles"
    /** Musik's „Gäste“: the Wi-Fi guests join (owner 2026-11-29). */
    const val ANCHOR_GUESTS = "guests"

    /** Opens the page with a new PIN (30 minutes). */
    fun open(): String = SetupSessions.open()

    fun close() = SetupSessions.close()

    /** The anchors the TV sent a person to ([urlFor]): a section shown only on request (the remote access) shows then. */
    @Volatile internal var askedFor: Set<String> = emptySet()
        private set

    /**
     * URL of the phone page with the PIN, opened at [anchor] (a plugin id, an ANCHOR_* or empty): `at` tells the page
     * which section to open (a browser does not send the fragment), the fragment scrolls there.
     */
    fun urlFor(app: Context, anchor: String): String {
        if (anchor.isNotEmpty()) askedFor = askedFor + anchor
        val at = if (anchor.isNotEmpty()) "&at=${URLEncoder.encode(anchor, "UTF-8")}#$anchor" else ""
        return "${baseUrl(app)}/setup?pin=${SetupSessions.ensureOpen()}$at"
    }

    /** Where phones reach Navi: the configured public URL (a reverse proxy) or https://<box IP>:<port>. A worker. */
    fun baseUrl(app: Context): String = url(app) { ip() }

    /**
     * [baseUrl] for the main thread (the settings' address rows): the box's address as it was found last, not asked of
     * the network interfaces here; asked again on a worker for the next time ([warm] asks it at process start).
     */
    fun baseUrlNow(app: Context): String = url(app) { lastIp ?: "tv-box" }.also { warm() }

    /** Finds the box's address on a worker ([baseUrlNow] shows it). */
    fun warm() { Bg.cpu.execute { ip() } }

    private inline fun url(app: Context, ip: () -> String): String {
        val cfg = Config.get(app)
        if (cfg.apiUrl.isNotEmpty()) return cfg.apiUrl
        val scheme = if (cfg.apiTls && ServerTls.fingerprint.isNotEmpty()) "https" else "http"
        return "$scheme://${ip()}:${cfg.apiPort}"
    }

    /** The address [ip] found last (any thread). */
    @Volatile private var lastIp: String? = null

    /** The box's IPv4 address in the home network (the network interfaces: system calls). */
    private fun ip(): String = (try {
        java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }?.hostAddress
    } catch (e: Exception) { null } ?: "tv-box").also { lastIp = it }

    /** The TV side: a QR code to the page (PIN filled in); stays open and reports what is still missing. */
    fun flow(app: Context, anchor: String = "") = SetupFlow { ui ->
        val url = urlFor(app, anchor)
        fun report(prefix: String) {
            val todo = PluginRegistry.toSetUp().filter { it.phoneSteps().isNotEmpty() && !it.status().ready }
            ui.show(prefix, pin, if (todo.isEmpty()) t("web.tv.all_done") else t("web.tv.open", todo.joinToString { it.name }))
            ui.link(url, t("web.tv.scan"))
        }
        report(t("web.tv.pin"))
        var seen = saves
        while (!ui.cancelled) {
            Thread.sleep(500)
            if (saves != seen) { seen = saves; report(t("web.tv.saved")) }
        }
    }

    /** The TV side of a problem's note (H2, s4): the QR code to the page's note field; the sheet takes the words. */
    fun noteFlow(app: Context) = SetupFlow { ui ->
        val url = urlFor(app, ANCHOR_NOTE)
        ui.show(t("web.tv.pin"), pin, t("web.tv.note"))
        ui.link(url, t("web.tv.scan_note"))
        while (!ui.cancelled) Thread.sleep(500)
    }

    /** The TV side of Suche's dictation (H1): the QR code to the page's search field; Suche takes the words. */
    fun searchFlow(app: Context) = SetupFlow { ui ->
        val url = urlFor(app, ANCHOR_SEARCH)
        ui.show(t("web.tv.pin"), pin, t("web.tv.search"))
        ui.link(url, t("web.tv.scan_search"))
        while (!ui.cancelled) Thread.sleep(500)
    }

    // ---- HTTP ------------------------------------------------------------------------------------------------------

    /** The request carries a valid page session (checked before an upload's body is read). */
    fun hasSession(req: Request): Boolean = SetupSessions.session(req) != null

    /** Every request under `/setup` (the API routes it here before any token check). */
    fun handle(app: Context, req: Request): Response = SetupPage.handle(app, req)

    /** A small page with one message (end of a phone login): [ok] the plugin is ready now. */
    fun message(text: String, ok: Boolean): Response = SetupHtml.message(text, ok)

    fun esc(s: String) = SetupHtml.esc(s)
}
