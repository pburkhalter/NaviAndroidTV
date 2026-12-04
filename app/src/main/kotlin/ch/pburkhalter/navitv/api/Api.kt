package ch.pburkhalter.navitv.api

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import ch.pburkhalter.navitv.BuildConfig
import ch.pburkhalter.navitv.MainActivity
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.ConfigPatch
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.plugins.PluginRegistry
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local control API (REST v1) and an MCP endpoint, for Home Assistant and language models.
 *
 * Auth ([Access.principal]): `Authorization: Bearer <token>` — a paired client's token (see [Pairing]) or the admin
 * token (secret "api", set over adb, kept as its hash) — or a client IP listed in config `api.allow`. Open:
 * `GET /api/v1/health`, the pairing requests and the phone setup page (PIN). HTTPS with the box's own key (see
 * [ServerTls]). Secrets can be written (admin token only) but never read. REST and MCP can each be switched off on the TV
 * ([ApiSwitch]). A page of another site gets nothing ([Access.sameOrigin]); an address with [AddressLimits.FAILED_LOGINS]
 * failed logins in a minute is refused (429) until the minute has passed.
 */
class Api(private val app: Context) {
    private val images by lazy { ImageProxy(app) }
    private val actions = Actions(app)
    private val mcp = Mcp(actions)

    init {
        // An unauthenticated request must never take the screen from another app or the player: the TV asks only while
        // Navi is in front, else when Navi is opened next (as long as the request is still open).
        Pairing.prompt = { r -> Bg.main.post { if (MainActivity.live?.isVisible == true && Pairing.markShown(r.id)) actions.openPairing(r.id) } }
        if (!watching) {
            watching = true
            (app.applicationContext as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityPostResumed(a: Activity) {
                    if (a is MainActivity) Pairing.nextUnshown()?.let { actions.openPairing(it.id) }
                }
                override fun onActivityCreated(a: Activity, b: Bundle?) {}
                override fun onActivityStarted(a: Activity) {}
                override fun onActivityResumed(a: Activity) {}
                override fun onActivityPaused(a: Activity) {}
                override fun onActivityStopped(a: Activity) {}
                override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
                override fun onActivityDestroyed(a: Activity) {}
            })
        }
    }

    fun handle(req: Request): Response {
        val cfg = Config.get(app)
        if (req.path == ApiSwitch.HEALTH) return Response.json(200, ApiSwitch.health(BuildConfig.VERSION_NAME, ServerTls.fingerprint, cfg.apiRest, cfg.apiMcp))
        // Switched off on the TV: before any token, the same answer for every caller (pairing included).
        ApiSwitch.off(req.path, cfg.apiRest, cfg.apiMcp)?.let { return switchedOff(it, req) }
        // Pairing: anyone on the LAN may ask; the owner decides on the TV.
        if (req.path.trimEnd('/') == "/api/v1/pair" && req.method == "POST") return try {
            val r = Pairing.start(body(req).optString("name"), req.remote.hostAddress ?: "?")
            Response.json(200, JSONObject().put("id", r.id).put("code", r.code).put("expiresIn", 120))
        } catch (e: Actions.ActionError) { Response.json(429, JSONObject().put("ok", false).put("error", e.message)) }
        if (req.path.startsWith("/api/v1/pair/") && req.method == "GET") return Response.json(200, Pairing.poll(req.path.removePrefix("/api/v1/pair/")))
        // OAuth redirects of plugins (Spotify login on the phone); the plugin checks its own state parameter.
        if (req.path.startsWith("/callback/") && req.method == "GET") {
            val p = PluginRegistry.get(req.path.removePrefix("/callback/").trimEnd('/'))
            val cb = p as? ch.pburkhalter.navitv.core.HttpCallback ?: return Response.json(404, JSONObject().put("error", "not found"))
            val r = cb.onCallback(req.query)
            return WebSetup.message(r, ok = try { p.status().ready } catch (e: Exception) { false })
        }
        // Phone setup page: protected by the PIN the wizard shows on the TV, not by the API token.
        if (req.path.trimEnd('/') == "/setup" || req.path.startsWith("/setup/")) return WebSetup.handle(app, req)
        refusal(req)?.let { return it }
        val who = principal(req)
        return try {
            route(req, who)
        } catch (e: ApiError) {
            Response.json(e.status, JSONObject().put("ok", false).put("error", e.message))
        } catch (e: Actions.ActionError) {
            Response.json(400, JSONObject().put("ok", false).put("error", e.message))
        } catch (e: java.io.IOException) {
            // A service's own words, without a token it may echo.
            Response.json(502, JSONObject().put("ok", false).put("error", Secrets.scrub(app, e.message ?: "no answer")))
        } catch (e: org.json.JSONException) {
            Response.json(400, JSONObject().put("ok", false).put("error", "invalid JSON: ${e.message}"))
        } catch (e: java.util.concurrent.TimeoutException) {
            // The main thread did not answer in time (a busy page, a long bind).
            Response.json(503, JSONObject().put("ok", false).put("error", "Navi is busy; try again in a moment."))
        }
    }

    /**
     * Why an API or MCP request goes no further, null = it may: a page of another site (403), an address over its
     * failed logins (429), no valid token (401, counted as a failed login).
     */
    private fun refusal(req: Request): Response? {
        if (!Access.sameOrigin(req.header("origin"), req.header("host")))
            return Response.json(403, JSONObject().put("ok", false).put("error", "cross-origin request refused"))
        val ip = req.remote.hostAddress ?: "?"
        val now = System.currentTimeMillis()
        if (failedLogins.full(ip, now)) return tooManyFailures()
        if (principal(req) == Principal.NONE) { failedLogins.take(ip, now); return unauthorized() }
        return null
    }

    private fun tooManyFailures() = Response.json(429, JSONObject().put("ok", false).put("error", "too many failed logins, try again in a minute"))

    /**
     * Why an upload ([HttpServer.isUpload], headers only, body not read yet) may not send its body, null = it may: the
     * phone page's session for `/setup/…`, else REST switched on and any authorized caller. A weather picture larger
     * than [WeatherArt.MAX_BYTES] is refused before it is read.
     */
    fun uploadRefusal(req: Request): Response? {
        if (req.path.contains("/weather/") && (req.header("content-length")?.toLongOrNull() ?: 0L) > WeatherArt.MAX_BYTES)
            return Response.json(413, JSONObject().put("ok", false).put("error", "picture larger than 10 MB"))
        if (req.path.startsWith("/setup/")) return if (WebSetup.hasSession(req)) null else unauthorized()
        val cfg = Config.get(app)
        ApiSwitch.off(req.path, cfg.apiRest, cfg.apiMcp)?.let { return switchedOff(it, req) }
        return refusal(req)
    }

    /** The answer of a part switched off on the TV; the text in the UI language (a person reads it: Home Assistant, a frontend). */
    private fun switchedOff(part: ApiSwitch.Part, req: Request): Response = when (part) {
        ApiSwitch.Part.REST -> ApiSwitch.restRefusal(t("api.off.rest"))
        ApiSwitch.Part.MCP -> ApiSwitch.mcpRefusal(req.method, req.text(), t("api.off.mcp"))
    }

    private fun unauthorized() = Response.json(401, JSONObject().put("error", "unauthorized"))

    private fun principal(req: Request): Principal {
        val auth = req.header("authorization").orEmpty()
        val bearer = if (auth.startsWith("Bearer ")) auth.removePrefix("Bearer ").trim() else ""
        return Access.principal(bearer, Secrets.get(app, "api"), { Pairing.valid(app, it) },
            proxied = req.header("x-forwarded-for") != null || req.header("forwarded") != null,
            remote = req.remote.hostAddress, allow = Config.get(app).apiAllow,
            browser = Access.fromBrowser(req.header("origin"), req.header("host")))
    }

    private fun ok(msg: String) = Response.json(200, JSONObject().put("ok", true).put("message", msg))

    private fun body(req: Request): JSONObject = if (req.body.isEmpty()) JSONObject() else JSONObject(req.text())

    /**
     * A body for `/library/item/<itemId><suffix>`: the body's arguments with the path's item id (a body naming another
     * item is refused by [ApiArgs.itemFlag] as an unknown argument: it may name only the state).
     */
    private fun itemBody(req: Request, p: String, suffix: String): JSONObject {
        val b = body(req)
        if (b.has("itemId")) throw ApiError(400, "itemId goes in the path, not the body")
        return b.put("itemId", p.removePrefix("/api/v1/library/item/").removeSuffix(suffix))
    }

    /** A GET's query parameters as arguments (texts: [ApiArgs] reads "true" and "30" too). */
    private fun params(req: Request): JSONObject = JSONObject(req.query)

    private fun upload(req: Request): java.io.File = req.upload ?: throw Actions.ActionError("body missing")

    private fun route(req: Request, who: Principal): Response {
        val p = req.path.trimEnd('/')
        val m = req.method
        return when {
            p == "/mcp" && m == "POST" -> mcp.handle(req, admin = who == Principal.ADMIN)
            p == "/mcp" -> Response.empty(405)
            p == "/api/v1/state" && m == "GET" -> Response.json(200, actions.state())
            p.startsWith("/api/v1/tools/") && m == "POST" -> Response.json(200, mcp.callTool(p.removePrefix("/api/v1/tools/"), body(req), admin = who == Principal.ADMIN))
            p == "/api/v1/apps" && m == "GET" -> Response.json(200, actions.listApps())
            p == "/api/v1/launch" && m == "POST" -> ok(actions.launchApp(ApiArgs.launch(body(req))))
            p == "/api/v1/omni" && m == "POST" -> Response.json(200, actions.omni(ApiArgs.omni(body(req))))
            p == "/api/v1/navigate" && m == "POST" -> ok(actions.navigate(ApiArgs.navigate(body(req), actions.categories)))
            p == "/api/v1/keys" && m == "POST" -> ok(actions.keys(ApiArgs.keys(body(req))))
            p == "/api/v1/tv/keys" && m == "POST" -> ok(actions.tvKeys(ApiArgs.tvKeys(body(req))))
            p == "/api/v1/tv/source" && m == "POST" -> ok(actions.tvSource(ApiArgs.tvSource(body(req))))
            p == "/api/v1/tv/power" && m == "POST" -> ok(actions.tvPower(ApiArgs.power(body(req))))
            p == "/api/v1/tv/volume" && m == "POST" -> ok(actions.tvVolume(ApiArgs.volume(body(req))))
            p == "/api/v1/tv/state" && m == "GET" -> Response.json(200, actions.tvState(maxAgeMs = 0))
            p == "/api/v1/play" && m == "POST" -> Response.json(200, actions.play(ApiArgs.play(body(req))))
            p == "/api/v1/player" && m == "GET" -> Response.json(200, actions.playerState())
            p == "/api/v1/player" && m == "POST" -> ok(actions.playerControl(ApiArgs.player(body(req))))
            // The library for agents (read only; the arguments as query parameters, checked like the MCP tools' own).
            p == "/api/v1/library" && m == "GET" -> Response.json(200, actions.library(ApiArgs.library(params(req))))
            p == "/api/v1/library/genres" && m == "GET" -> Response.json(200, actions.libraryGenres(ApiArgs.libraryKind(params(req))))
            p == "/api/v1/library/continue" && m == "GET" -> Response.json(200, actions.continueWatching(ApiArgs.continueLimit(params(req))))
            p.startsWith("/api/v1/library/item/") && m == "GET" ->
                Response.json(200, actions.libraryItem(ApiArgs.libraryItem(JSONObject().put("itemId", p.removePrefix("/api/v1/library/item/")))))
            // Watched and the list („Merken“), as the pages mark them (owner 2026-11-29: Ansehen phase 1).
            p.startsWith("/api/v1/library/item/") && p.endsWith("/played") && m == "POST" ->
                ApiArgs.itemFlag(itemBody(req, p, "/played"), "played").let { (id, v) -> Response.json(200, actions.setPlayed(id, v)) }
            p.startsWith("/api/v1/library/item/") && p.endsWith("/favorite") && m == "POST" ->
                ApiArgs.itemFlag(itemBody(req, p, "/favorite"), "favorite").let { (id, v) -> Response.json(200, actions.setFavorite(id, v)) }
            // Clients without the TV's prompt: admin token only (Access.mayManageClients).
            (p == "/api/v1/clients" || p.startsWith("/api/v1/clients/")) && !Access.mayManageClients(who) ->
                Response.json(403, JSONObject().put("ok", false).put("error", "clients are managed only with the admin token"))
            p == "/api/v1/clients" && m == "GET" -> Response.json(200, JSONObject().put("clients", actions.clients()))
            p == "/api/v1/clients" && m == "POST" -> Response.json(200, actions.mintClient(ApiArgs.clientName(body(req))))
            p.startsWith("/api/v1/clients/") && m == "DELETE" -> ok(actions.removeClient(ApiArgs.clientId(p.removePrefix("/api/v1/clients/"))))
            // Profiles (I1): who is watching; switching passes the PIN, so only with the admin token.
            p == "/api/v1/requests" && m == "GET" -> Response.json(200, actions.requests())
            p == "/api/v1/requests" && m == "POST" -> Response.json(200, actions.requestMedia(ApiArgs.request(body(req))))
            // The bell (owner 2026-12-04): per profile, the active one unless ?profile= names another.
            p == "/api/v1/notifications" && m == "GET" -> Response.json(200, actions.notifications(ApiArgs.notifications(params(req))))
            p == "/api/v1/notifications" && m == "DELETE" -> Response.json(200, actions.notifications(ApiArgs.NotifyArgs(ApiArgs.notifications(params(req)).profile, clear = true)))
            p == "/api/v1/profiles" && m == "GET" -> Response.json(200, actions.profiles())
            p == "/api/v1/profiles/active" && m == "POST" -> if (who != Principal.ADMIN)
                Response.json(403, JSONObject().put("ok", false).put("error", "profiles are switched only with the admin token (a PIN may guard them)"))
                else ok(actions.useProfile(ApiArgs.profileId(body(req))))
            p == "/api/v1/fairy/say" && m == "POST" -> ApiArgs.fairySay(body(req)).let { (text, sec) -> ok(actions.fairySay(text, sec)) }
            p == "/api/v1/home/scene" && m == "POST" -> ok(actions.homeScene(ApiArgs.homeScene(body(req))))
            // Data for other frontends (a dashboard, a script) and agents.
            p == "/api/v1/home" && m == "GET" -> Response.json(200, actions.homeData())
            p == "/api/v1/home/activate" && m == "POST" -> ok(actions.homeActivate(ApiArgs.homeEntity(body(req))))
            p == "/api/v1/music" && m == "GET" -> Response.json(200, actions.musicData(shelves = req.query["shelves"] != "0"))
            p == "/api/v1/music/devices" && m == "GET" -> Response.json(200, actions.musicDevices())
            p == "/api/v1/music/play" && m == "POST" -> ok(actions.musicPlay(ApiArgs.musicItem(body(req))))
            p == "/api/v1/music/control" && m == "POST" -> ApiArgs.musicControl(body(req)).let { (c, service) -> ok(actions.musicControl(c, service)) }
            p == "/api/v1/music/speakers" && m == "GET" -> Response.json(200, actions.musicSpeakers())
            p == "/api/v1/music/speakers" && m == "POST" -> ok(actions.musicSpeaker(ApiArgs.speaker(body(req))))
            p == "/api/v1/music/transfer" && m == "POST" -> ApiArgs.musicTransfer(body(req)).let { (d, service) -> ok(actions.musicTransfer(d, service)) }
            p == "/api/v1/games/recent" && m == "GET" -> Response.json(200, actions.gamesRecent(req.query["source"]?.trim()?.ifEmpty { null }))
            p == "/api/v1/tv/guide" && m == "GET" -> Response.json(200, actions.tvGuide(ApiArgs.guide(params(req))))
            p == "/api/v1/image" && m == "GET" -> ApiArgs.image(params(req)).let { images.get(it.url, it.w, it.h, it.fit, it.format) }
            p == "/api/v1/music" && m == "PUT" -> {
                if (!MusicFile.save(app, upload(req), req.header("x-name") ?: "music")) throw ApiError(400, "Not an audio file (MP3, M4A/AAC, Ogg, FLAC or WAV).")
                ok("Music saved.")
            }
            // Start's weather pictures (docs/api.md → Weather pictures): own ones replace the defaults id by id.
            p == "/api/v1/weather" && m == "GET" -> Response.json(200, actions.weatherArt())
            p.startsWith("/api/v1/weather/") && m == "PUT" -> ok(actions.saveWeather(p.removePrefix("/api/v1/weather/"), upload(req)))
            p == "/api/v1/weather" && m == "DELETE" -> ok(actions.removeWeather(null))
            p.startsWith("/api/v1/weather/") && m == "DELETE" -> ok(actions.removeWeather(p.removePrefix("/api/v1/weather/")))
            p == "/api/v1/config" && m == "GET" -> Response.json(200, JSONObject(Config.get(app).json.toString()))
            p == "/api/v1/config" && (m == "PATCH" || m == "POST") -> {
                val patch = body(req)
                Access.protectedKey(patch, PluginRegistry::protectedKeys)?.let { return Response.json(403, JSONObject().put("ok", false).put("error", "$it can only be changed on the TV or the phone setup page")) }
                (ConfigPatch.problem(patch) ?: ConfigPatch.sceneProblem(patch) { a, e -> PluginRegistry.home()?.sceneProblem(a, e) })
                    ?.let { return Response.json(400, JSONObject().put("ok", false).put("error", it)) }
                actions.ui { Config.get(app).patch(patch) }
                Response.json(200, JSONObject(Config.get(app).json.toString()))
            }
            p.startsWith("/api/v1/secrets/") && m == "PUT" -> {
                if (!Access.maySetSecret(who)) return Response.json(403, JSONObject().put("ok", false)
                    .put("error", "secrets can only be set with the admin token; services are set up on the phone setup page"))
                val name = p.removePrefix("/api/v1/secrets/")
                if (!PluginRegistry.secretAllowed(name)) return Response.json(404, JSONObject().put("error", "unknown secret"))
                val v = req.text().trim().let { if (it.startsWith("{")) JSONObject(it).optString("value") else it }
                // The admin token is kept as its hash only.
                Secrets.set(app, name, (if (name == ADMIN_SECRET) Access.adminStored(v) else v).ifEmpty { null })
                ok("secret '$name' ${if (v.isEmpty()) "removed" else "set"}")
            }
            else -> Response.json(404, JSONObject().put("error", "not found").put("see", "docs/api.md"))
        }
    }

    private companion object {
        /** The activity callbacks are registered once per process (the service, and with it [Api], may be created again). */
        var watching = false
        /** Per client address: failed logins ([AddressLimits.FAILED_LOGINS] a minute). */
        val failedLogins = AddressLimits(AddressLimits.FAILED_LOGINS, AddressLimits.FAILED_LOGINS_MS)
        const val ADMIN_SECRET = "api"
    }
}
