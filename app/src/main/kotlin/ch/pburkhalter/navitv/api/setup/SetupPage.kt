package ch.pburkhalter.navitv.api.setup

import android.content.Context
import ch.pburkhalter.navitv.api.Access
import ch.pburkhalter.navitv.api.MusicFile
import ch.pburkhalter.navitv.api.Request
import ch.pburkhalter.navitv.api.Response
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.api.setup.SetupSessions.Flash
import ch.pburkhalter.navitv.api.setup.SetupSessions.Session
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.GuestWifi
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.ui.pages.PhoneDictation
import org.json.JSONObject
import java.net.URLDecoder
import java.security.MessageDigest

/**
 * The phone page's routes. Every POST/PUT must come from the page itself (its `Origin`, else `Sec-Fetch-Site`), except
 * the guest Wi-Fi forms, which carry a synchronizer token instead (a phone browser or proxy may drop origin
 * information). A save answers 303 back to its section (`/setup?at=<section>#<section>`) with its message kept in the
 * session ([Flash]); the page's script follows that redirect itself and swaps in only the section.
 */
internal object SetupPage {
    const val GUEST_SAVE = "/setup/guests"
    const val GUEST_REMOVE = "/setup/guests/remove"
    const val GUEST_FORM_TOKEN = "guest_form_token"
    private const val NAME_MAX = 200
    /** A section id in an address (`at`): plugin ids and the page's anchors. */
    private val ANCHOR = Regex("^[a-z0-9_-]{1,40}$")

    fun handle(app: Context, req: Request): Response {
        val path = req.path.trimEnd('/')
        // The page's own stylesheet and script: no session (the PIN page uses them too), nothing secret in them.
        if (req.method == "GET") SetupAssets.serve(path)?.let { return it }
        val guestForm = req.method == "POST" && (path == GUEST_SAVE || path == GUEST_REMOVE)
        if (!guestForm && Access.crossSite(req.method, req.header("origin"), req.header("sec-fetch-site"), req.header("host")))
            return SetupHtml.page403(t("web.cross_site"))
        val session = SetupSessions.session(req)
        val at = anchor(req.query["at"])
        if (path == "/setup" && req.method == "GET") {
            val q = req.query["pin"]
            if (session == null && q != null) return login(app, q, at)
            if (session == null) return SetupHtml.pinPage(null, at)
            // A QR code scanned again: its section is the TV's now; the PIN leaves the address.
            if (q != null) { session.tvAnchor = at; return redirect(at) }
            return page(app, session, at)
        }
        if (path == "/setup" && req.method == "POST") {
            val form = parseForm(req.text())
            val formAt = anchor(form["at"])
            return form["pin"]?.let { login(app, it, formAt) } ?: SetupHtml.pinPage(null, formAt)
        }
        if (session == null) {
            if (path == "/setup/now") return Response.json(401, JSONObject().put("ok", false))
            return SetupHtml.pinPage(t("web.session_expired"))
        }
        if (guestForm) return saveGuestForm(app, session, path, parseForm(req.text()))
        return when {
            path == "/setup/now" && req.method == "GET" -> Response.json(200, JSONObject().put("sig", signature(app, session)))
            path == "/setup/input" && req.method == "POST" -> saveInput(session, parseMulti(req.text()))
            path == "/setup/search" && req.method == "POST" -> {
                val q = parseForm(req.text())["q"].orEmpty().replace(Regex("\\s+"), " ").trim().take(SetupExtras.SEARCH_MAX)
                if (q.isEmpty()) back(session, t("web.search.empty"), false, WebSetup.ANCHOR_SEARCH)
                else if (PhoneDictation.deliver(q)) back(session, t("web.search.sent"), true, WebSetup.ANCHOR_SEARCH)
                else back(session, t("web.search.nobody"), false, WebSetup.ANCHOR_SEARCH)
            }
            path == "/setup/note" && req.method == "POST" -> {
                val q = parseForm(req.text())["note"].orEmpty().trim().take(SetupExtras.NOTE_MAX)
                if (q.isEmpty()) back(session, t("web.note.empty"), false, WebSetup.ANCHOR_NOTE)
                else if (PhoneDictation.deliver(q)) back(session, t("web.note.sent"), true, WebSetup.ANCHOR_NOTE)
                else back(session, t("web.note.nobody"), false, WebSetup.ANCHOR_NOTE)
            }
            path.startsWith("/setup/profiles/") && req.method == "POST" -> profiles(app, session, path, parseForm(req.text()))
            path == "/setup/home" && req.method == "POST" -> {
                SetupSaves.home(app, parseMulti(req.text())); saved(); back(session, t("web.home.saved"), true, WebSetup.ANCHOR_HOME)
            }
            path == "/setup/wake" && req.method == "POST" -> {
                SetupSaves.wake(app, parseForm(req.text())); saved(); back(session, t("web.wake.saved"), true, WebSetup.ANCHOR_WAKE)
            }
            path == "/setup/music" && req.method == "PUT" -> {
                // The page shows this error to the person: UI language.
                val f = req.upload?.takeIf { it.length() >= 1024 } ?: return Response.json(400, JSONObject().put("ok", false).put("error", t("web.music.empty")))
                if (!MusicFile.save(app, f, req.header("x-name").orEmpty()))
                    return Response.json(400, JSONObject().put("ok", false).put("error", t("web.music.not_audio")))
                saved()
                Response.json(200, JSONObject().put("ok", true))
            }
            path == "/setup/music/remove" && req.method == "POST" -> {
                MusicFile.remove(app); saved(); back(session, t("web.music.removed"), true, WebSetup.ANCHOR_MUSIC)
            }
            path == "/setup/weather/remove" && req.method == "POST" -> {
                WeatherArt.remove(app); saved(); back(session, t("web.weather.reset_done"), true, WebSetup.ANCHOR_WEATHER)
            }
            // One picture of the section's picker, scaled on the phone (a 960 × 540 JPEG); its id from the file's name.
            path.startsWith("/setup/weather/") && req.method == "PUT" -> {
                val id = path.removePrefix("/setup/weather/")
                val f = req.upload
                if (id !in WeatherArt.IDS || f == null || !WeatherArt.save(app, id, f))
                    return Response.json(400, JSONObject().put("ok", false).put("error", t("common.error")))
                saved()
                Response.json(200, JSONObject().put("ok", true))
            }
            else -> Response.empty(404)
        }
    }

    private fun page(app: Context, session: Session, at: String): Response {
        val plugins = SetupSections.views(app, WebSetup.askedFor).map(SetupSections::section)
        return SetupHtml.page(SetupHtml.deviceName(app), plugins, SetupExtras.customize(app, session.guestFormToken), SetupExtras.tools(),
            at.ifEmpty { null }, session.takeFlash(), session.tvAnchor, SetupHtml.signature(plugins))
    }

    /** The page's signature without building its sections (the script asks every few seconds). */
    private fun signature(app: Context, session: Session): String =
        SetupHtml.signature(SetupSections.views(app, WebSetup.askedFor).map(SetupSections::section))

    private fun login(app: Context, given: String, at: String): Response {
        when (SetupSessions.check(given)) {
            "not_open" -> return SetupHtml.pinPage(t("web.not_open"), at)
            "wrong" -> return SetupHtml.pinPage(t("web.wrong_pin"), at)
        }
        return SetupSessions.start(location(at), WebSetup.baseUrl(app).startsWith("https"), at)
    }

    /**
     * A service's fields (`v.<key>`, in the form's order: an address before its token; empty ones are kept as they are)
     * or one key and value (`key`, `value`; `action=1` for a button). Only keys the plugin offers on this page; the
     * page's session may set all of them, secrets and addresses too (the admin's rights, as the TV's own menus).
     */
    private fun saveInput(session: Session, form: List<Pair<String, String>>): Response {
        val f = form.toMap()
        val p = PluginRegistry.get(f["plugin"].orEmpty()) ?: return back(session, t("web.unknown_service"), false, "")
        val fields = form.filter { it.first.startsWith("v.") }.map { it.first.removePrefix("v.") to it.second }
        val pairs = if (fields.isNotEmpty()) fields.filter { it.second.isNotBlank() } else listOf(f["key"].orEmpty() to f["value"].orEmpty())
        val (offered, guarded) = PluginRegistry.setupKeys(p)
        if ((fields.map { it.first } + pairs.map { it.first }).any { Access.setupInputRefusal(admin = true, p.id, it, offered, guarded) != null })
            return back(session, t("web.unknown_service"), false, p.id)
        if (pairs.isEmpty()) return back(session, t("web.nothing"), false, p.id)
        val was = ready(p)
        var err: String? = null
        var warn = ""
        for ((key, value) in pairs) {
            err = PluginRegistry.applyInput(p, key, value)
            if (err != null) break
            // A token would travel in the clear across the internet: saved, but said.
            if (p.fields.any { it.key == key && it.address } && Access.cleartextOutside(value)) warn = " " + t("web.cleartext_warning")
        }
        saved()
        // A token that connects in the background (a WebSocket's first answer): a moment's wait, so the page can say so.
        if (err == null && !was && pairs.any { (k, _) -> p.fields.any { it.key == k && it.secret } }) {
            val until = System.currentTimeMillis() + 2500
            while (!ready(p) && System.currentTimeMillis() < until) Thread.sleep(250)
        }
        val connected = err == null && !was && ready(p)
        val done = if (f["action"] == "1") t("web.action_done") else if (connected) t("web.connected", p.name) else t("web.saved")
        return back(session, (err ?: done) + warn, err == null, p.id, connected)
    }

    private fun profiles(app: Context, session: Session, path: String, f: Map<String, String>): Response {
        val lib = MediaRepo.library(app) ?: return back(session, t("web.unknown_service"), false, WebSetup.ANCHOR_PROFILES)
        if (path == "/setup/profiles/add") {
            val name = f["name"].orEmpty().trim().take(NAME_MAX)
            if (name.isEmpty()) return back(session, t("web.profiles.no_name"), false, WebSetup.ANCHOR_PROFILES)
            val err = try { lib.signIn(name, f["password"].orEmpty().take(NAME_MAX)) } catch (e: Exception) { e.message ?: "?" }
            saved()
            if (err == null) Profiles.read(app)
            return back(session, err ?: t("web.profiles.added", name), err == null, WebSetup.ANCHOR_PROFILES)
        }
        val id = f["account"].orEmpty()
        if (lib.accounts().none { it.id == id }) return back(session, t("web.unknown_service"), false, WebSetup.ANCHOR_PROFILES)
        val msg = when (path) {
            "/setup/profiles/pin" -> {
                val pin = f["pin"].orEmpty().trim()
                if (pin.isNotEmpty() && !Profiles.PIN.matches(pin)) return back(session, t("web.profiles.pin_format"), false, WebSetup.ANCHOR_PROFILES)
                Profiles.setPin(app, id, pin)
                Profiles.read(app)
                t(if (pin.isEmpty()) "web.profiles.pin_removed" else "web.profiles.pin_set")
            }
            "/setup/profiles/name" -> {
                val name = f["name"].orEmpty().replace(Regex("\\s+"), " ").trim()
                if (name.length > Profiles.NAME_MAX || name.any { it.isISOControl() })
                    return back(session, t("web.profiles.name_format", Profiles.NAME_MAX), false, WebSetup.ANCHOR_PROFILES)
                Profiles.rename(app, id, name)
                t(if (name.isEmpty()) "web.profiles.name_reset" else "web.profiles.name_saved")
            }
            "/setup/profiles/remove" -> {
                val wasActive = lib.account == id
                lib.signOutAccount(id)
                Profiles.setPin(app, id, null)
                if (Config.get(app).profilesGuest == id) Config.get(app).profilesGuest = ""
                Profiles.read(app)
                if (wasActive) Bg.main.post { MediaRepo.accountChanged() }
                t("web.profiles.removed")
            }
            else -> return Response.empty(404)
        }
        saved()
        return back(session, msg, true, WebSetup.ANCHOR_PROFILES)
    }

    private fun saveGuestForm(app: Context, session: Session, path: String, form: Map<String, String>): Response {
        val token = form[GUEST_FORM_TOKEN].orEmpty()
        if (!MessageDigest.isEqual(session.guestFormToken.toByteArray(), token.toByteArray()))
            return back(session, t("web.guests.form_expired"), false, WebSetup.ANCHOR_GUESTS)
        if (path == GUEST_REMOVE) {
            Secrets.set(app, GuestWifi.SECRET, null)
            Config.get(app).guestSsid = ""
            saved()
            return back(session, t("web.guests.removed"), true, WebSetup.ANCHOR_GUESTS)
        }
        val ssid = form["ssid"].orEmpty().trim()
        val pw = GuestWifi.passwordForSave(form["password"].orEmpty(), form["open"] == "1") { Secrets.get(app, GuestWifi.SECRET) }
        return when (GuestWifi.problem(ssid, pw)) {
            "ssid" -> back(session, t("web.guests.ssid_format", GuestWifi.SSID_MAX), false, WebSetup.ANCHOR_GUESTS)
            "password" -> back(session, t("web.guests.password_format", GuestWifi.PASSWORD_MIN, GuestWifi.PASSWORD_MAX), false, WebSetup.ANCHOR_GUESTS)
            else -> {
                Secrets.set(app, GuestWifi.SECRET, pw)
                Config.get(app).guestSsid = ssid
                saved()
                back(session, t("web.guests.saved"), true, WebSetup.ANCHOR_GUESTS)
            }
        }
    }

    private fun saved() { WebSetup.saves++ }

    private fun ready(p: Plugin) = try { p.status().ready } catch (e: Exception) { false }

    /** Back to the page at section [at], which shows [msg] once ([Flash], kept in the session, never in the address). */
    private fun back(session: Session, msg: String, ok: Boolean, at: String, connected: Boolean = false): Response {
        session.flash = Flash(msg, ok, at, connected)
        return redirect(at)
    }

    private fun redirect(at: String) = Response(303, "text/plain", ByteArray(0), mapOf("Location" to location(at)))

    private fun location(at: String) = if (at.isEmpty()) "/setup" else "/setup?at=$at#$at"

    /** [s] when it is a section id, else "" (it goes into a Location header and the page). */
    fun anchor(s: String?): String = s?.trim()?.takeIf { ANCHOR.matches(it) }.orEmpty()

    fun parseForm(body: String): Map<String, String> = parseMulti(body).toMap()

    /** `application/x-www-form-urlencoded` in order (repeated names kept); a malformed pair is left out. */
    fun parseMulti(body: String): List<Pair<String, String>> = body.split('&').mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null else try {
            URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
        } catch (e: IllegalArgumentException) { null }
    }
}
