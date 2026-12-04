package ch.pburkhalter.navitv.api

import android.content.Context
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityInfo
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.content.ProfilePreferences
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.GuestWifi
import ch.pburkhalter.navitv.data.HomeScene
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.data.moveInto
import ch.pburkhalter.navitv.plugins.PluginRegistry
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Phone setup page (`<base>/setup`): every plugin's steps ([PhoneStep]: explanations, buttons that open pages, values
 * with a copy button, fields), the Home tiles and scenes, Start's weather pictures and an own music file. The TV shows
 * a QR code with a PIN; the first visit with the right PIN starts a 30-minute session (cookie), so logins that leave
 * the page and come back work without typing it again. Five wrong PINs close it. Secrets are written, never shown.
 * Texts are in the box's UI language (the same bundles as the TV).
 */
object WebSetup {
    @Volatile var pin: String? = null
        private set
    @Volatile private var pinUntil = 0L
    @Volatile private var failures = 0
    /** Increments on every successful save (the TV page shows progress). */
    @Volatile var saves = 0
        private set
    private class SetupSession(val expiresAt: Long, val guestFormToken: String)
    private val sessions = ConcurrentHashMap<String, SetupSession>()
    private val rnd = SecureRandom()
    private const val COOKIE = "navi_setup"
    private const val GUEST_SAVE = "/setup/guests"
    private const val GUEST_REMOVE = "/setup/guests/remove"
    private const val GUEST_FORM_TOKEN = "guest_form_token"
    private const val TTL = 30 * 60_000L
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
    private const val SEARCH_MAX = 100
    private const val NOTE_MAX = 2000
    private const val NAME_MAX = 200

    fun open(): String {
        val p = (100000 + rnd.nextInt(900000)).toString()
        pin = p
        pinUntil = System.currentTimeMillis() + TTL
        failures = 0
        return p
    }

    private fun ensureOpen(): String = pin?.takeIf { System.currentTimeMillis() < pinUntil } ?: open()

    fun close() { pin = null }

    /**
     * URL of the phone page with the PIN, scrolled to [anchor] (a plugin id, [ANCHOR_HOME], [ANCHOR_WAKE],
     * [ANCHOR_WEATHER], [ANCHOR_MUSIC] or empty).
     */
    fun urlFor(app: Context, anchor: String): String {
        if (anchor.isNotEmpty()) askedFor += anchor
        return "${baseUrl(app)}/setup?pin=${ensureOpen()}" + if (anchor.isNotEmpty()) "#$anchor" else ""
    }

    /** The anchors the TV sent a person to ([urlFor]): a section shown only on request (the remote access) shows then. */
    @Volatile private var askedFor: Set<String> = emptySet()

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
    fun hasSession(req: Request): Boolean = session(req) != null

    private fun session(req: Request): SetupSession? =
        cookie(req)?.let(sessions::get)?.takeIf { it.expiresAt > System.currentTimeMillis() }

    fun handle(app: Context, req: Request): Response {
        val path = req.path.trimEnd('/')
        val guestForm = req.method == "POST" && (path == GUEST_SAVE || path == GUEST_REMOVE)
        // Guest Wi-Fi uses a synchronizer token, so a phone browser or proxy can omit or rewrite origin information.
        // Other forms and uploads use the origin check.
        if (!guestForm && Access.crossSite(req.method, req.header("origin"), req.header("sec-fetch-site"), req.header("host")))
            return shell(page403(t("web.cross_site")), 403)
        val session = session(req)
        if (path == "/setup" && req.method == "GET") {
            val q = req.query["pin"]
            if (session == null && q != null) return login(app, q)
            if (session == null) return pinPage(null)
            return page(app, session, Note(req.query["msg"], req.query["ok"] == "1", req.query["at"].orEmpty()))
        }
        if (path == "/setup" && req.method == "POST") {
            val form = parseForm(req.text())
            return form["pin"]?.let { login(app, it) } ?: pinPage(null)
        }
        if (session == null) return pinPage(t("web.session_expired"))
        if (guestForm) return saveGuestForm(app, session, path, parseForm(req.text()))
        return when {
            path == "/setup/input" && req.method == "POST" -> {
                val f = parseForm(req.text())
                val p = PluginRegistry.get(f["plugin"].orEmpty()) ?: return back(t("web.unknown_service"), false, "")
                val key = f["key"].orEmpty()
                // Only keys the plugin offers on this page (its fields, inputs and actions); the page's session may set all of them.
                val (offered, guarded) = PluginRegistry.setupKeys(p)
                if (Access.setupInputRefusal(admin = true, p.id, key, offered, guarded) != null) return back(t("web.unknown_service"), false, p.id)
                val was = ready(p)
                val value = f["value"].orEmpty()
                val err = PluginRegistry.applyInput(p, key, value)
                saves++
                // A save that connected the service (a pasted login, a token) says so; the section shows the account.
                val done = if (f["action"] == "1") t("web.action_done") else if (!was && ready(p)) t("web.connected", p.name) else t("web.saved")
                // A token would travel in the clear across the internet: saved, but said.
                val warn = if (err == null && p.fields.any { it.key == key && it.address } && Access.cleartextOutside(value)) " " + t("web.cleartext_warning") else ""
                back((err ?: done) + warn, err == null, p.id)
            }
            path == "/setup/search" && req.method == "POST" -> {
                val q = parseForm(req.text())["q"].orEmpty().replace(Regex("\\s+"), " ").trim().take(SEARCH_MAX)
                if (q.isEmpty()) back(t("web.search.empty"), false, ANCHOR_SEARCH)
                else if (ch.pburkhalter.navitv.ui.pages.PhoneDictation.deliver(q)) back(t("web.search.sent"), true, ANCHOR_SEARCH)
                else back(t("web.search.nobody"), false, ANCHOR_SEARCH)
            }
            path == "/setup/note" && req.method == "POST" -> {
                val q = parseForm(req.text())["note"].orEmpty().trim().take(NOTE_MAX)
                if (q.isEmpty()) back(t("web.note.empty"), false, ANCHOR_NOTE)
                else if (ch.pburkhalter.navitv.ui.pages.PhoneDictation.deliver(q)) back(t("web.note.sent"), true, ANCHOR_NOTE)
                else back(t("web.note.nobody"), false, ANCHOR_NOTE)
            }
            path == "/setup/profiles/add" && req.method == "POST" -> {
                val f = parseForm(req.text())
                val lib = MediaRepo.library(app) ?: return back(t("web.unknown_service"), false, ANCHOR_PROFILES)
                val name = f["name"].orEmpty().trim().take(NAME_MAX)
                if (name.isEmpty()) return back(t("web.profiles.no_name"), false, ANCHOR_PROFILES)
                val err = try { lib.signIn(name, f["password"].orEmpty().take(NAME_MAX)) } catch (e: Exception) { e.message ?: "?" }
                saves++
                if (err == null) Profiles.read(app)
                back(err ?: t("web.profiles.added", name), err == null, ANCHOR_PROFILES)
            }
            path == "/setup/profiles/pin" && req.method == "POST" -> {
                val f = parseForm(req.text())
                val id = f["account"].orEmpty()
                val lib = MediaRepo.library(app)
                if (lib == null || lib.accounts().none { it.id == id }) return back(t("web.unknown_service"), false, ANCHOR_PROFILES)
                val pin = f["pin"].orEmpty().trim()
                if (pin.isNotEmpty() && !Profiles.PIN.matches(pin)) return back(t("web.profiles.pin_format"), false, ANCHOR_PROFILES)
                Profiles.setPin(app, id, pin)
                Profiles.read(app)
                saves++
                back(t(if (pin.isEmpty()) "web.profiles.pin_removed" else "web.profiles.pin_set"), true, ANCHOR_PROFILES)
            }
            path == "/setup/profiles/name" && req.method == "POST" -> {
                val f = parseForm(req.text())
                val id = f["account"].orEmpty()
                val lib = MediaRepo.library(app)
                if (lib == null || lib.accounts().none { it.id == id }) return back(t("web.unknown_service"), false, ANCHOR_PROFILES)
                val name = f["name"].orEmpty().replace(Regex("\\s+"), " ").trim()
                if (name.length > Profiles.NAME_MAX || name.any { it.isISOControl() }) return back(t("web.profiles.name_format", Profiles.NAME_MAX), false, ANCHOR_PROFILES)
                Profiles.rename(app, id, name)
                saves++
                back(t(if (name.isEmpty()) "web.profiles.name_reset" else "web.profiles.name_saved"), true, ANCHOR_PROFILES)
            }
            path == "/setup/profiles/remove" && req.method == "POST" -> {
                val id = parseForm(req.text())["account"].orEmpty()
                val lib = MediaRepo.library(app)
                if (lib == null || lib.accounts().none { it.id == id }) return back(t("web.unknown_service"), false, ANCHOR_PROFILES)
                val wasActive = lib.account == id
                lib.signOutAccount(id)
                Profiles.setPin(app, id, null)
                if (Config.get(app).profilesGuest == id) Config.get(app).profilesGuest = ""
                Profiles.read(app)
                if (wasActive) Bg.main.post { MediaRepo.accountChanged() }
                saves++
                back(t("web.profiles.removed"), true, ANCHOR_PROFILES)
            }
            path == "/setup/home" && req.method == "POST" -> { saveHome(app, parseMulti(req.text())); saves++; back(t("web.home.saved"), true, ANCHOR_HOME) }
            path == "/setup/wake" && req.method == "POST" -> { saveWake(app, parseForm(req.text())); saves++; back(t("web.wake.saved"), true, ANCHOR_WAKE) }
            path == "/setup/music" && req.method == "PUT" -> {
                // The page shows this error to the person: UI language.
                val f = req.upload?.takeIf { it.length() >= 1024 } ?: return Response.json(400, JSONObject().put("ok", false).put("error", t("web.music.empty")))
                if (!MusicFile.save(app, f, req.header("x-name").orEmpty()))
                    return Response.json(400, JSONObject().put("ok", false).put("error", t("web.music.not_audio")))
                saves++
                Response.json(200, JSONObject().put("ok", true))
            }
            path == "/setup/music/remove" && req.method == "POST" -> { MusicFile.remove(app); saves++; back(t("web.music.removed"), true, ANCHOR_MUSIC) }
            path == "/setup/weather/remove" && req.method == "POST" -> { WeatherArt.remove(app); saves++; back(t("web.weather.reset_done"), true, ANCHOR_WEATHER) }
            // One picture of the section's picker, scaled on the phone (a 960 × 540 JPEG); its id from the file's name.
            path.startsWith("/setup/weather/") && req.method == "PUT" -> {
                val id = path.removePrefix("/setup/weather/")
                val f = req.upload
                if (id !in WeatherArt.IDS || f == null || !WeatherArt.save(app, id, f))
                    return Response.json(400, JSONObject().put("ok", false).put("error", t("common.error")))
                saves++
                Response.json(200, JSONObject().put("ok", true))
            }
            else -> Response.empty(404)
        }
    }

    private fun saveGuestForm(app: Context, session: SetupSession, path: String, form: Map<String, String>): Response {
        val token = form[GUEST_FORM_TOKEN].orEmpty()
        if (!MessageDigest.isEqual(session.guestFormToken.toByteArray(), token.toByteArray()))
            return back(t("web.guests.form_expired"), false, ANCHOR_GUESTS)
        if (path == GUEST_REMOVE) {
            ch.pburkhalter.navitv.data.Secrets.set(app, GuestWifi.SECRET, null)
            Config.get(app).guestSsid = ""
            saves++
            return back(t("web.guests.removed"), true, ANCHOR_GUESTS)
        }
        val ssid = form["ssid"].orEmpty().trim()
        val pw = GuestWifi.passwordForSave(form["password"].orEmpty(), form["open"] == "1") {
            ch.pburkhalter.navitv.data.Secrets.get(app, GuestWifi.SECRET)
        }
        return when (GuestWifi.problem(ssid, pw)) {
            "ssid" -> back(t("web.guests.ssid_format", GuestWifi.SSID_MAX), false, ANCHOR_GUESTS)
            "password" -> back(t("web.guests.password_format", GuestWifi.PASSWORD_MIN, GuestWifi.PASSWORD_MAX), false, ANCHOR_GUESTS)
            else -> {
                ch.pburkhalter.navitv.data.Secrets.set(app, GuestWifi.SECRET, pw)
                Config.get(app).guestSsid = ssid
                saves++
                back(t("web.guests.saved"), true, ANCHOR_GUESTS)
            }
        }
    }

    private fun randomToken() = ByteArray(24).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun login(app: Context, given: String): Response {
        val current = pin?.takeIf { System.currentTimeMillis() < pinUntil }
            ?: return pinPage(t("web.not_open"))
        if (given.trim() != current) {
            if (++failures >= 5) pin = null
            return pinPage(t("web.wrong_pin"))
        }
        val id = randomToken()
        val now = System.currentTimeMillis()
        sessions.entries.removeIf { it.value.expiresAt <= now }
        sessions[id] = SetupSession(now + TTL, randomToken())
        val secure = if (baseUrl(app).startsWith("https")) "; Secure" else ""
        return Response(303, "text/plain", ByteArray(0), mapOf(
            "Location" to "/setup",
            "Set-Cookie" to "$COOKIE=$id; Path=/setup; Max-Age=${TTL / 1000}; HttpOnly; SameSite=Lax$secure",
        ))
    }

    private fun ready(p: ch.pburkhalter.navitv.core.Plugin) = try { p.status().ready } catch (e: Exception) { false }

    /** Back to the page with [msg], scrolled to the section [anchor], which shows the message ([Note]). */
    private fun back(msg: String, ok: Boolean, anchor: String): Response =
        Response(303, "text/plain", ByteArray(0), mapOf("Location" to
            "/setup?msg=${URLEncoder.encode(msg, "UTF-8")}&ok=${if (ok) 1 else 0}" +
                if (anchor.isNotEmpty()) "&at=${URLEncoder.encode(anchor, "UTF-8")}#$anchor" else ""))

    /**
     * The message of the last save. It stands in the section it came from (the page opens scrolled there: a message on top
     * would be out of sight), else on top.
     */
    private class Note(message: String?, ok: Boolean, private val at: String) {
        private val html = message?.let { "<p class=\"msg${if (ok) " ok" else ""}\">${esc(it)}</p>" }
        private var placed = false

        /** After a section's heading: the message when it came from [section]. */
        fun put(sb: StringBuilder, section: String) {
            if (html == null || placed || section != at) return
            sb.append(html)
            placed = true
        }

        /** The page is built: a message no section took goes on top (at [top]). */
        fun rest(sb: StringBuilder, top: Int) {
            if (html != null && !placed) sb.insert(top, html)
        }
    }

    private fun cookie(req: Request): String? = req.header("cookie")?.split(';')?.map { it.trim() }
        ?.firstOrNull { it.startsWith("$COOKIE=") }?.substringAfter('=')

    // ---- pages -----------------------------------------------------------------------------------------------------

    private const val STYLE = """:root{color-scheme:dark}body{margin:0;font:16px/1.45 system-ui,-apple-system,sans-serif;background:#0e1330;color:#eef2ff}
main{max-width:560px;margin:0 auto;padding:18px 16px 48px}h1{font-size:24px;margin:6px 0 2px}h2{font-size:19px;margin:0;display:flex;justify-content:space-between;align-items:center;gap:8px}
p{color:#c6cee4;margin:8px 0}section{border:1px solid #2c3566;border-radius:16px;margin:16px 0;padding:14px}
.badge{font-size:13px;font-weight:600;padding:3px 10px;border-radius:99px;background:#3a3420;color:#ffd98a;white-space:nowrap}.badge.ok{background:#1f3a2a;color:#9fe0b5}
a.btn,button{display:block;width:100%;box-sizing:border-box;padding:13px;border:0;border-radius:12px;background:#cfe2ff;color:#0e1330;font-size:16px;font-weight:600;text-align:center;text-decoration:none;margin:8px 0}
button.small{display:inline-block;width:auto;padding:8px 14px;margin:0 0 0 8px;font-size:14px}
label{display:block;margin:10px 0 4px;font-weight:500}input[type=text],input[type=password],input:not([type]),select{width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #3a4580;background:#151b40;color:#fff;font-size:16px}
small{color:#9aa5c8;display:block;margin-top:4px}.copy{display:flex;align-items:center;background:#151b40;border-radius:10px;padding:8px 8px 8px 12px;margin:8px 0}
.copy code{flex:1;word-break:break-all;font-size:14px}.done{color:#9fe0b5;font-weight:600}.msg{padding:12px;border-radius:10px;background:#3a1f2a}.msg.ok{background:#1f3a2a}
.check{display:flex;align-items:center;gap:10px;padding:6px 0}.check input{width:22px;height:22px}.muted{color:#9aa5c8}
.check .check{flex:1;padding:0;margin:0}.field{display:flex;align-items:center;gap:8px}.field input{flex:1;min-width:0}.field button.small{margin:0}"""

    /**
     * A page. No framing, no foreign scripts (the Tizen app's headers): the page's own small script and styles are
     * inline, its uploads go to itself, and a chosen weather picture is read from its blob: address to be scaled in a canvas.
     */
    private fun shell(body: String, status: Int = 200) = Response(status, "text/html; charset=utf-8", ("<!doctype html><html lang=\"${I18n.language}\"><head><meta charset=\"utf-8\">" +
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>${esc(t("web.title"))}</title><style>$STYLE</style></head><body><main>" +
        body + "</main></body></html>").toByteArray(), mapOf(
            "Content-Security-Policy" to CSP,
            "X-Frame-Options" to "DENY",
            // Form submissions need a same-origin Origin header. External links still send no referrer.
            "Referrer-Policy" to "same-origin",
        ))

    private const val CSP = "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src blob:; " +
        "connect-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"

    private fun page403(message: String) = "<h1>${esc(t("web.title"))}</h1><p class=\"msg\">${esc(message)}</p>"

    private fun pinPage(message: String?): Response = shell(
        "<h1>${esc(t("web.title"))}</h1><p>${esc(t("web.pin.intro"))}</p>" +
            (message?.let { "<p class=\"msg\">${esc(it)}</p>" } ?: "") +
            "<form method=\"post\" action=\"/setup\"><label for=\"pin\">${esc(t("web.pin.label"))}</label>" +
            "<input id=\"pin\" name=\"pin\" inputmode=\"numeric\" autocomplete=\"one-time-code\" required><button>${esc(t("common.next"))}</button></form>")

    private fun page(app: Context, session: SetupSession, note: Note): Response {
        val sb = StringBuilder("<h1>${esc(t("web.title"))}</h1><p>${esc(t("web.intro"))}</p>")
        val top = sb.length
        var n = 0
        for (p in PluginRegistry.toSetUp(askedFor)) {
            val steps = try { p.phoneSteps() } catch (e: Exception) { android.util.Log.w(HttpServer.TAG, "${p.id}: phone steps failed: ${e.message}"); emptyList() }
            if (steps.isEmpty()) continue
            val st = p.status()
            sb.append("<section id=\"").append(p.id).append("\"><h2>").append(esc(p.name))
                .append("<span class=\"badge").append(if (st.ready) " ok" else "").append("\">").append(esc(if (st.ready) t("common.ready") else st.text)).append("</span></h2>")
            note.put(sb, p.id)
            for (s in steps) when (s) {
                is PhoneStep.Text -> sb.append("<p>").append(esc(s.text)).append("</p>")
                // Only web pages, and they learn nothing about this page (no opener, no referrer).
                is PhoneStep.Link -> if (s.url.startsWith("https://") || s.url.startsWith("http://"))
                    sb.append("<a class=\"btn\" target=\"_blank\" rel=\"noopener noreferrer\" href=\"").append(esc(s.url)).append("\">").append(esc(s.label)).append("</a>")
                is PhoneStep.Copy -> {
                    val id = "c${n++}"
                    sb.append("<label>").append(esc(s.label)).append("</label><div class=\"copy\"><code id=\"").append(id).append("\">")
                        .append(esc(s.value)).append("</code><button type=\"button\" class=\"small\" onclick=\"cp('").append(id).append("',this)\">").append(esc(t("web.copy"))).append("</button></div>")
                }
                is PhoneStep.Input -> {
                    // Beside the field „Einfügen“ (the clipboard where the browser lets the page read it, else the field
                    // focused with a hint to paste by hand): client ids, tokens and addresses are copied.
                    val cfgVal = if (s.secret) "" else Config.get(app).plugin(p.id).optString(s.key)
                    val id = "f${n++}"
                    sb.append("<form method=\"post\" action=\"/setup/input\"><input type=\"hidden\" name=\"plugin\" value=\"").append(p.id)
                        .append("\"><input type=\"hidden\" name=\"key\" value=\"").append(esc(s.key)).append("\"><label for=\"").append(id).append("\">").append(esc(s.label)).append("</label>")
                        .append("<div class=\"field\"><input id=\"").append(id).append("\" name=\"value\" autocomplete=\"off\" autocapitalize=\"none\" spellcheck=\"false\" ")
                        .append(if (s.secret) "type=\"password\"" else "type=\"text\" value=\"${esc(cfgVal)}\"").append(" required>")
                        .append("<button type=\"button\" class=\"small\" onclick=\"ps('").append(id).append("')\">").append(esc(t("web.paste"))).append("</button></div>")
                        .append("<small id=\"").append(id).append("p\" hidden></small>")
                    if (s.hint.isNotEmpty()) sb.append("<small>").append(esc(s.hint)).append("</small>")
                    sb.append("<button>").append(esc(s.button.ifEmpty { t("web.save") })).append("</button></form>")
                }
                is PhoneStep.Done -> sb.append("<p class=\"done\">✓ ").append(esc(s.text)).append("</p>")
                is PhoneStep.Action -> sb.append("<form method=\"post\" action=\"/setup/input\"><input type=\"hidden\" name=\"plugin\" value=\"").append(p.id)
                    .append("\"><input type=\"hidden\" name=\"key\" value=\"").append(esc(s.key)).append("\"><input type=\"hidden\" name=\"value\" value=\"1\"><input type=\"hidden\" name=\"action\" value=\"1\"><button>")
                    .append(esc(s.label)).append("</button></form>")
            }
            sb.append("</section>")
        }
        homeSection(app, sb, note)?.let { (all, offered) -> wakeSection(app, sb, note, all, offered) }
        weatherSection(sb, note)
        musicSection(app, sb, note)
        guestsSection(app, sb, note, session.guestFormToken)
        profilesSection(app, sb, note)
        // Suche's field (H1): the phone's keyboard types or dictates, the TV searches.
        sb.append("<section id=\"").append(ANCHOR_SEARCH).append("\"><h2>").append(esc(t("web.search.title"))).append("</h2>")
        note.put(sb, ANCHOR_SEARCH)
        sb.append("<p>").append(esc(t("web.search.intro"))).append("</p><form method=\"post\" action=\"/setup/search\">")
            .append("<input name=\"q\" type=\"search\" enterkeyhint=\"search\" autocomplete=\"off\" maxlength=\"").append(SEARCH_MAX)
            .append("\" required><button>").append(esc(t("web.search.send"))).append("</button></form></section>")
        // A reported problem's note (H2, s4): only while the TV's sheet waits for it.
        if (ch.pburkhalter.navitv.ui.pages.PhoneDictation.waiting) {
            sb.append("<section id=\"").append(ANCHOR_NOTE).append("\"><h2>").append(esc(t("web.note.title"))).append("</h2>")
            note.put(sb, ANCHOR_NOTE)
            sb.append("<p>").append(esc(t("web.note.intro"))).append("</p><form method=\"post\" action=\"/setup/note\">")
                .append("<textarea name=\"note\" rows=\"4\" maxlength=\"").append(NOTE_MAX)
                .append("\" required></textarea><button>").append(esc(t("web.note.send"))).append("</button></form></section>")
        }
        note.rest(sb, top)
        // Texts for the script as a JSON object (org.json escapes "/", so a text can never close the script tag).
        val js = JSONObject().put("copied", t("web.copied")).put("uploading", t("web.uploading")).put("saved", t("web.saved"))
            .put("error", t("common.error_detail", "{0}")).put("pasteHint", t("web.paste_hint"))
            .put("wxSaved", t("web.weather.saved", "{0}")).put("wxUnknown", t("web.weather.unknown", "{0}"))
        sb.append("<script>var T=").append(js.toString()).append(";var W=").append(JSONObject(WeatherArt.ALIASES).toString()).append(""";
function cp(id,b){navigator.clipboard.writeText(document.getElementById(id).textContent).then(function(){b.textContent=T.copied})}
function ps(id){var f=document.getElementById(id),h=document.getElementById(id+'p');var hand=function(){f.focus();f.select();h.textContent=T.pasteHint;h.hidden=false};
if(navigator.clipboard&&navigator.clipboard.readText)navigator.clipboard.readText().then(function(t){t=(t||'').trim();if(t){f.value=t;h.hidden=true}else hand()},hand);else hand()}
function mv(b,d){var r=b.parentNode,p=r.parentNode,s=d<0?r.previousElementSibling:r.nextElementSibling;if(s)p.insertBefore(d<0?r:s,d<0?s:r)}
function up(i){var f=i.files[0];if(!f)return;var s=document.getElementById('upst');s.textContent=T.uploading;
fetch('/setup/music',{method:'PUT',body:f,headers:{'Content-Type':f.type||'application/octet-stream','X-Name':encodeURIComponent(f.name)}})
.then(function(r){return r.json()}).then(function(j){s.textContent=j.ok?T.saved:T.error.replace('{0}',j.error);if(j.ok)location.reload()})}
function wx(i){var fs=[].slice.call(i.files),n=0,bad=[],err=[],s=document.getElementById('wxst');if(!fs.length)return;s.textContent=T.uploading;
function next(){var f=fs.shift();if(!f)return done();var id=W[f.name.replace(/\.[^.]*$/,'').trim().toLowerCase()];if(!id){bad.push(f.name);return next()}
var u=URL.createObjectURL(f),img=new Image(),fail=function(){err.push(f.name);next()};img.onerror=function(){URL.revokeObjectURL(u);fail()};
img.onload=function(){var c=document.createElement('canvas'),k=Math.max(960/img.width,540/img.height),w=img.width*k,h=img.height*k;c.width=960;c.height=540;
c.getContext('2d').drawImage(img,(960-w)/2,(540-h)/2,w,h);URL.revokeObjectURL(u);c.toBlob(function(b){if(!b)return fail();
fetch('/setup/weather/'+id,{method:'PUT',body:b,headers:{'Content-Type':'image/jpeg'}}).then(function(r){return r.json()}).then(function(j){if(j.ok)n++;else err.push(f.name);next()},fail)},'image/jpeg',0.85)};img.src=u}
function done(){var m=[T.wxSaved.replace('{0}',n)];if(bad.length)m.push(T.wxUnknown.replace('{0}',bad.join(', ')));if(err.length)m.push(T.error.replace('{0}',err.join(', ')));
location.href='/setup?msg='+encodeURIComponent(m.join(' · '))+'&ok='+(bad.length||err.length?0:1)+'&at=weather#weather'}
next()}
</script>""")
        return shell(sb.toString())
    }

    // ---- Home ------------------------------------------------------------------------------------------------------

    /** The Zuhause section; returns the home's entities and offered scenes when it could ask them (for [wakeSection]). */
    private fun homeSection(app: Context, sb: StringBuilder, note: Note): Pair<List<EntityInfo>, List<EntityInfo>>? {
        val h = HomeRepo.status(app) ?: return null
        sb.append("<section id=\"$ANCHOR_HOME\"><h2>${esc(t("home.title"))}<span class=\"badge ok\">${esc(t("web.home.badge"))}</span></h2>")
        note.put(sb, ANCHOR_HOME)
        if (!h.ready) { sb.append("<p>${esc(t("web.home.setup_first", h.name))}</p></section>"); return null }
        val (all, offered) = try {
            HomeRepo.entitiesBlocking().orEmpty() to HomeRepo.offeredScenesBlocking().orEmpty()
        } catch (e: Exception) { sb.append("<p>${esc(t("web.home.no_answer", h.name))}</p></section>"); return null }
        val cfg = Config.get(app)
        val scenes = cfg.homeScenes.map { it.entity }.toSet()
        // What the home offers as scenes, plus the scenes already chosen (e.g. a switch used as one), so saving keeps them.
        val sceneIds = offered.mapTo(LinkedHashSet()) { it.id } + scenes.filter { id -> all.any { it.id == id } }
        sb.append("<p>").append(esc(t("web.home.intro"))).append("</p>")
            .append("<form method=\"post\" action=\"/setup/home\">")
        // Start's weather: one of the home's weather entities, or the first one ("" = automatic).
        val weathers = all.filter { it.kind == DeviceKind.WEATHER }
        val weather = cfg.homeWeather
        sb.append("<label for=\"weather\">").append(esc(t("web.home.weather"))).append("</label><select id=\"weather\" name=\"weather\">")
        option(sb, "", t("settings.home.weather_auto"), weather.isEmpty())
        if (weather.isNotEmpty() && weathers.none { it.id == weather }) option(sb, weather, weather, true)
        for (e in weathers) option(sb, e.id, "${e.name} · ${e.id}", e.id == weather)
        sb.append("</select><label>").append(esc(t("home.scenes"))).append("</label>")
        val names = offered.associate { it.id to it.name } + all.associate { it.id to it.name }
        for (id in sceneIds) check(sb, "scene", id, names[id] ?: id, id in scenes)
        // Zuhause's favourites (config `home.favorites`): the chosen ones first in their order, then every device and scene;
        // ↑ ↓ move a row, and the boxes are sent in the page's order, which is the order stored.
        val favs = HomeFavorites.normalize(cfg.homeFavorites)
        sb.append("<label>").append(esc(t("web.home.favorites"))).append("</label><input type=\"hidden\" name=\"favs\" value=\"1\"><div>")
        for (id in (favs + all.map { it.id } + sceneIds).distinct()) {
            sb.append("<div class=\"check\">")
            check(sb, "fav", id, names[id] ?: id, id in favs)
            sb.append("<button type=\"button\" class=\"small\" aria-label=\"").append(esc(t("web.home.up"))).append("\" onclick=\"mv(this,-1)\">↑</button>")
                .append("<button type=\"button\" class=\"small\" aria-label=\"").append(esc(t("web.home.down"))).append("\" onclick=\"mv(this,1)\">↓</button></div>")
        }
        sb.append("</div><button>").append(esc(t("web.save"))).append("</button></form></section>")
        return all to offered
    }

    /**
     * Which Home device wakes a source before Navi puts it on the TV (config `sources[].wake`, e.g. the Switch 2's
     * ESP32 waker): one choice per enabled source among the home's buttons and scenes.
     */
    private fun wakeSection(app: Context, sb: StringBuilder, note: Note, all: List<EntityInfo>, offered: List<EntityInfo>) {
        val sources = Config.get(app).sources.filter { it.enabled }
        if (sources.isEmpty()) return
        val options = (all.filter { it.kind == DeviceKind.BUTTON } + offered).distinctBy { it.id }
        sb.append("<section id=\"$ANCHOR_WAKE\"><h2>").append(esc(t("web.wake.title"))).append("</h2>")
        note.put(sb, ANCHOR_WAKE)
        sb.append("<p>").append(esc(t("web.wake.intro"))).append("</p><form method=\"post\" action=\"/setup/wake\">")
        for (s in sources) {
            sb.append("<label for=\"wake_").append(esc(s.id)).append("\">").append(esc(s.name)).append("</label><select id=\"wake_")
                .append(esc(s.id)).append("\" name=\"wake.").append(esc(s.id)).append("\">")
            option(sb, "", t("web.wake.none"), s.wake.isEmpty())
            // A chosen device the home no longer lists stays selected, so saving keeps it.
            if (s.wake.isNotEmpty() && options.none { it.id == s.wake }) option(sb, s.wake, s.wake, true)
            for (e in options) option(sb, e.id, "${e.name} · ${e.id}", e.id == s.wake)
            sb.append("</select>")
        }
        sb.append("<button>").append(esc(t("web.save"))).append("</button></form></section>")
    }

    // ---- Profiles (I1) --------------------------------------------------------------------------------------------

    /**
     * The profiles: each account signed in on the box with its PIN (four digits, empty removes it) and „Abmelden“; then
     * „Profil hinzufügen“ (one of the server's accounts or a typed name, and its password).
     */
    private fun profilesSection(app: Context, sb: StringBuilder, note: Note) {
        val lib = MediaRepo.library(app) ?: return
        if (!lib.status().ready) return
        val accounts = try { lib.accounts() } catch (e: Exception) { emptyList() }
        val public = try { lib.publicAccounts() } catch (e: Exception) { emptyList() }
        if (accounts.isEmpty() && public.isEmpty()) return
        val active = lib.account
        sb.append("<section id=\"$ANCHOR_PROFILES\"><h2>").append(esc(t("web.profiles.title"))).append("</h2>")
        note.put(sb, ANCHOR_PROFILES)
        sb.append("<p>").append(esc(t("web.profiles.intro"))).append("</p>")
        for (a in accounts) {
            ProfilePreferences.sync(app, a.id)
            val pin = Profiles.hasPin(app, a.id)
            val shown = Profiles.displayName(app, a)
            sb.append("<h3>").append(esc(shown)).append(if (a.id == active) " <span class=\"badge ok\">${esc(t("web.profiles.active"))}</span>" else "")
                .append(if (pin) " <span class=\"badge\">${esc(t("web.profiles.has_pin"))}</span>" else "").append("</h3>")
                .append("<form method=\"post\" action=\"/setup/profiles/name\"><input type=\"hidden\" name=\"account\" value=\"").append(esc(a.id))
                .append("\"><label>").append(esc(t("web.profiles.name_label"))).append("</label><input name=\"name\" maxlength=\"").append(Profiles.NAME_MAX)
                .append("\" autocomplete=\"off\" value=\"").append(esc(shown)).append("\"><small>").append(esc(t("web.profiles.name_hint", a.name)))
                .append("</small><button>").append(esc(t("web.profiles.name_save"))).append("</button></form>")
                .append("<form method=\"post\" action=\"/setup/profiles/pin\"><input type=\"hidden\" name=\"account\" value=\"").append(esc(a.id))
                .append("\"><label>").append(esc(t("web.profiles.pin_label"))).append("</label><input name=\"pin\" type=\"password\" inputmode=\"numeric\" ")
                .append("pattern=\"[0-9]{4}\" maxlength=\"4\" autocomplete=\"off\"><button>").append(esc(t(if (pin) "web.profiles.pin_change" else "web.profiles.pin_save")))
                .append("</button></form><form method=\"post\" action=\"/setup/profiles/remove\"><input type=\"hidden\" name=\"account\" value=\"")
                .append(esc(a.id)).append("\"><button>").append(esc(t("web.profiles.remove"))).append("</button></form>")
        }
        val addable = public.filter { p -> accounts.none { it.id == p.id } }
        sb.append("<h3>").append(esc(t("web.profiles.add"))).append("</h3><form method=\"post\" action=\"/setup/profiles/add\">")
            .append("<label for=\"pname\">").append(esc(t("web.profiles.user"))).append("</label>")
        if (addable.isNotEmpty()) {
            sb.append("<select id=\"pname\" name=\"name\">")
            for (p in addable) option(sb, p.name, p.name, false)
            sb.append("</select>")
        } else sb.append("<input id=\"pname\" name=\"name\" autocomplete=\"off\" autocapitalize=\"none\" required>")
        sb.append("<label for=\"ppw\">").append(esc(t("web.profiles.password"))).append("</label>")
            .append("<input id=\"ppw\" name=\"password\" type=\"password\" autocomplete=\"off\">")
            .append("<small>").append(esc(t("web.profiles.password_hint"))).append("</small>")
            .append("<button>").append(esc(t("web.profiles.sign_in"))).append("</button></form></section>")
    }

    private fun option(sb: StringBuilder, value: String, label: String, selected: Boolean) {
        sb.append("<option value=\"").append(esc(value)).append("\"").append(if (selected) " selected" else "").append(">").append(esc(label)).append("</option>")
    }

    /** The wake devices the page sent (`wake.<source id>`); sources it does not name keep theirs. */
    private fun saveWake(app: Context, form: Map<String, String>) {
        val cfg = Config.get(app)
        val wakes = form.filterKeys { it.startsWith("wake.") }.mapKeys { it.key.removePrefix("wake.") }
        Bg.onMain {
            val next = cfg.sources.map { s -> wakes[s.id]?.let { s.copy(wake = it.trim()) } ?: s }
            if (next != cfg.sources) cfg.setSources(next)
        }
    }

    private fun check(sb: StringBuilder, name: String, id: String, label: String, on: Boolean) {
        sb.append("<label class=\"check\"><input type=\"checkbox\" name=\"").append(name).append("\" value=\"").append(esc(id)).append("\"")
            .append(if (on) " checked" else "").append("><span>").append(esc(label)).append(" <span class=\"muted\">").append(esc(id)).append("</span></span></label>")
    }

    /**
     * New scenes get the natural action (the home plugin's [ch.pburkhalter.navitv.core.HomeControl.runScene] with ""), so
     * nothing here knows a home's service names; scenes already chosen keep what they had (also an action another plugin
     * version wrote). Start's weather as chosen (a form without the field keeps it).
     */
    private fun saveHome(app: Context, form: List<Pair<String, String>>) {
        val cfg = Config.get(app)
        val known = try { HomeRepo.entitiesBlocking()?.associateBy { it.id } } catch (e: Exception) { null } ?: emptyMap()
        val wantScenes = form.filter { it.first == "scene" }.map { it.second }.take(5)
        val oldScenes = cfg.homeScenes.associateBy { it.entity }
        // Keep the order of what was there, new ones at the end.
        val scenes = cfg.homeScenes.filter { it.entity in wantScenes } +
            wantScenes.filter { it !in oldScenes }.map { e -> HomeScene(short(known[e]?.name ?: e), "auto_awesome", "", e, false) }
        val weather = form.lastOrNull { it.first == "weather" }?.second?.trim()
        // The favourites in the order the page sent them (a form without the section keeps them).
        val favs = if (form.any { it.first == "favs" }) HomeFavorites.normalize(form.filter { it.first == "fav" }.map { it.second }) else null
        Bg.onMain {
            cfg.setHomeScenes(scenes)
            if (weather != null && weather != cfg.homeWeather) cfg.homeWeather = weather
            if (favs != null && favs != cfg.homeFavorites) cfg.homeFavorites = favs
        }
    }

    private fun short(name: String) = name.take(22)

    // ---- weather pictures --------------------------------------------------------------------------------------------

    /**
     * Start's weather pictures: a picker for up to 16 files, each named for its weather (`tag-sonnig.jpg`, `day-clear.png`:
     * [WeatherArt.ALIASES]); the page scales each to 960 × 540 (cover) and sends it as a JPEG (`PUT /setup/weather/<id>`),
     * then says how many it saved and which names it did not know. „Standardbilder verwenden“ removes the own ones.
     */
    private fun weatherSection(sb: StringBuilder, note: Note) {
        val own = WeatherArt.ownIds().size
        sb.append("<section id=\"$ANCHOR_WEATHER\"><h2>").append(esc(t("web.weather.title"))).append("<span class=\"badge ok\">")
            .append(esc(if (own > 0) t("weather.art.own", own) else t("weather.art.default"))).append("</span></h2>")
        note.put(sb, ANCHOR_WEATHER)
        sb.append("<p>").append(esc(t("web.weather.text"))).append("</p>")
        sb.append("<label for=\"wx\">").append(esc(t("web.weather.pick"))).append("</label>")
            .append("<input id=\"wx\" type=\"file\" accept=\"image/*\" multiple onchange=\"wx(this)\"><small id=\"wxst\"></small>")
        if (own > 0) sb.append("<form method=\"post\" action=\"/setup/weather/remove\"><button>").append(esc(t("web.weather.reset"))).append("</button></form>")
        sb.append("</section>")
    }

    // ---- music -----------------------------------------------------------------------------------------------------

    private fun musicSection(app: Context, sb: StringBuilder, note: Note) {
        val f = MusicFile.file(app)
        sb.append("<section id=\"$ANCHOR_MUSIC\"><h2>").append(esc(t("settings.sounds.music"))).append("<span class=\"badge ok\">")
            .append(esc(if (f != null) t("web.music.own") else "Waldlicht")).append("</span></h2>")
        note.put(sb, ANCHOR_MUSIC)
        sb.append("<p>").append(esc(t("web.music.intro"))).append("</p>")
        if (f != null) sb.append("<p class=\"done\">✓ ").append(esc(Config.get(app).musicName ?: t("music.title")))
            .append(" (").append(f.length() / 1024).append(" KB)</p>")
        sb.append("<label>").append(esc(t("web.music.choose"))).append("</label><input type=\"file\" accept=\"audio/*\" onchange=\"up(this)\"><small id=\"upst\"></small>")
        if (f != null) sb.append("<form method=\"post\" action=\"/setup/music/remove\"><button>").append(esc(t("web.music.remove"))).append("</button></form>")
        sb.append("</section>")
    }

    // ---- guests' Wi-Fi (Musik's „Gäste“) ----------------------------------------------------------------------------

    /** The Wi-Fi's name (shown) and password (never shown: the field stays empty, empty keeps the stored one). */
    private fun guestsSection(app: Context, sb: StringBuilder, note: Note, token: String) {
        val ssid = Config.get(app).guestSsid
        val hasPw = ch.pburkhalter.navitv.data.Secrets.has(app, GuestWifi.SECRET)
        sb.append("<section id=\"$ANCHOR_GUESTS\"><h2>").append(esc(t("web.guests.title")))
        if (ssid.isNotEmpty()) sb.append("<span class=\"badge ok\">").append(esc(ssid)).append("</span>")
        sb.append("</h2>")
        note.put(sb, ANCHOR_GUESTS)
        val tokenField = "<input type=\"hidden\" name=\"$GUEST_FORM_TOKEN\" value=\"$token\">"
        sb.append("<p>").append(esc(t("web.guests.intro"))).append("</p><form method=\"post\" action=\"$GUEST_SAVE\">")
            .append(tokenField)
            .append("<label for=\"gs\">").append(esc(t("web.guests.ssid"))).append("</label>")
            .append("<input id=\"gs\" name=\"ssid\" type=\"text\" autocomplete=\"off\" autocapitalize=\"none\" spellcheck=\"false\" maxlength=\"")
            .append(GuestWifi.SSID_MAX).append("\" value=\"").append(esc(ssid)).append("\" required>")
            .append("<label for=\"gp\">").append(esc(t("web.guests.password"))).append("</label>")
            .append("<input id=\"gp\" name=\"password\" type=\"password\" autocomplete=\"new-password\" oninput=\"if(this.value)this.form.elements.open.checked=false\" maxlength=\"").append(GuestWifi.PASSWORD_MAX)
            .append("\" placeholder=\"").append(esc(if (hasPw) t("web.guests.password_kept") else "")).append("\">")
            .append("<label class=\"check\"><input type=\"checkbox\" name=\"open\" value=\"1\" onchange=\"if(this.checked)this.form.elements.password.value=''\"").append(if (ssid.isNotEmpty() && !hasPw) " checked" else "")
            .append("> ").append(esc(t("web.guests.open"))).append("</label>")
            .append("<button>").append(esc(t("web.save"))).append("</button></form>")
        if (ssid.isNotEmpty()) sb.append("<form method=\"post\" action=\"$GUEST_REMOVE\">").append(tokenField)
            .append("<button>").append(esc(t("web.guests.remove"))).append("</button></form>")
        sb.append("</section>")
    }

    // ---- helpers ---------------------------------------------------------------------------------------------------

    /** A small page with one message (end of a phone login): [ok] the plugin is ready now (the Tizen app's look). */
    fun message(text: String, ok: Boolean): Response =
        shell("<p class=\"msg${if (ok) " ok" else ""}\">${esc(text)}</p><a class=\"btn\" href=\"/setup\">${esc(t("web.back_to_setup"))}</a>")

    private fun parseForm(body: String): Map<String, String> = parseMulti(body).toMap()

    private fun parseMulti(body: String): List<Pair<String, String>> = body.split('&').mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
    }

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}

/** An own background music file (only on the box, never in the repo). */
object MusicFile {
    fun file(app: Context): File? = File(app.filesDir, "music_custom.bin").takeIf { it.isFile && it.length() > 0 }

    /**
     * Takes over [upload] (the request's body on disk, see [HttpServer]) as the own music file; false (nothing changes)
     * when it is no audio file by its first bytes ([isAudio]).
     */
    fun save(app: Context, upload: File, name: String): Boolean {
        val head = ByteArray(12)
        val n = try { upload.inputStream().use { it.read(head) } } catch (e: java.io.IOException) { return false }
        if (!isAudio(head, n)) return false
        moveInto(upload, File(app.filesDir, "music_custom.bin"))
        val title = try { URLDecoder.decode(name, "UTF-8") } catch (e: Exception) { name }
        Bg.onMain { Config.get(app).musicName = title }
        return true
    }

    /**
     * An audio file the player takes, by its first [n] bytes of [b]: MP4/M4A (`ftyp` at 4), MP3 (an ID3 tag or an MPEG
     * frame; ADTS AAC has the same sync), Ogg, FLAC, WAV (RIFF … WAVE).
     */
    internal fun isAudio(b: ByteArray, n: Int): Boolean {
        fun at(i: Int, s: String) = n >= i + s.length && s.indices.all { b[i + it] == s[it].code.toByte() }
        return at(4, "ftyp") || at(0, "ID3") || at(0, "OggS") || at(0, "fLaC") || at(0, "RIFF") && at(8, "WAVE") ||
            n >= 2 && b[0] == 0xFF.toByte() && (b[1].toInt() and 0xE0) == 0xE0
    }

    fun remove(app: Context) {
        File(app.filesDir, "music_custom.bin").delete()
        Bg.onMain { Config.get(app).musicName = null }
    }
}
