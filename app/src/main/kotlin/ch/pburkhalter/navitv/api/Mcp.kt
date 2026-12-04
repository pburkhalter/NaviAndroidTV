package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.BuildConfig
import ch.pburkhalter.navitv.core.Tool
import ch.pburkhalter.navitv.plugins.PluginRegistry
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Model Context Protocol server over Streamable HTTP (POST /mcp, JSON responses, no SSE). Exposes the launcher as
 * tools, e.g. for Home Assistant's "Model Context Protocol" client integration or any MCP client.
 */
class Mcp(private val actions: Actions) {

    /**
     * A tool with what runs it: the launcher's ([McpTools]) and the plugins' ([ch.pburkhalter.navitv.core.Plugin.tools]);
     * [run] gets the arguments and whether the caller has the admin token.
     */
    private class Bound(val spec: ToolSpec, val run: (JSONObject, Boolean) -> Any)

    /** What each of [McpTools.base] runs; the arguments are checked by [ApiArgs] (the same as the REST bodies). */
    private val runners: Map<String, (JSONObject, Boolean) -> Any> = mapOf(
        "navi_get_state" to { _, _ -> actions.state() },
        "navi_omni" to { a, _ -> actions.omni(ApiArgs.omni(a)) },
        "navi_open_screen" to { a, _ -> actions.navigate(ApiArgs.navigate(a, actions.categories)) },
        "navi_list_apps" to { _, _ -> actions.listApps() },
        "navi_launch_app" to { a, _ -> actions.launchApp(ApiArgs.launch(a)) },
        "navi_play_media" to { a, _ -> actions.play(ApiArgs.play(a)) },
        "navi_library_search" to { a, _ -> actions.library(ApiArgs.library(a)) },
        "navi_library_genres" to { a, _ -> actions.libraryGenres(ApiArgs.libraryKind(a)) },
        "navi_continue_watching" to { a, _ -> actions.continueWatching(ApiArgs.continueLimit(a)) },
        "navi_item_details" to { a, _ -> actions.libraryItem(ApiArgs.libraryItem(a)) },
        "navi_set_played" to { a, _ -> ApiArgs.itemFlag(a, "played").let { (id, v) -> actions.setPlayed(id, v) } },
        "navi_set_favorite" to { a, _ -> ApiArgs.itemFlag(a, "favorite").let { (id, v) -> actions.setFavorite(id, v) } },
        "navi_request_media" to { a, _ -> actions.requestMedia(ApiArgs.request(a)) },
        "navi_my_requests" to { _, _ -> actions.requests() },
        "navi_notifications" to { a, _ -> actions.notifications(ApiArgs.notifications(a, mcp = true)) },
        "navi_profiles" to { _, _ -> actions.profiles() },
        "navi_switch_profile" to { a, admin ->
            if (!admin) throw ApiError(403, "profiles are switched only with the admin token (a PIN may guard them)")
            actions.useProfile(ApiArgs.profileId(a))
        },
        "navi_player_state" to { _, _ -> actions.playerState() },
        "navi_player_control" to { a, _ -> actions.playerControl(ApiArgs.player(a)) },
        "navi_keys" to { a, _ -> actions.keys(ApiArgs.keys(a)) },
        "navi_tv_source" to { a, _ -> actions.tvSource(ApiArgs.tvSource(a)) },
        "navi_tv_power" to { a, _ -> actions.tvPower(ApiArgs.power(a)) },
        "navi_tv_volume" to { a, _ -> actions.tvVolume(ApiArgs.volume(a)) },
        "navi_tv_state" to { _, _ -> actions.tvState(maxAgeMs = 0) },
        "navi_fairy_say" to { a, _ -> ApiArgs.fairySay(a).let { (text, sec) -> actions.fairySay(text, sec) } },
        "navi_tv_guide" to { a, _ -> actions.tvGuide(ApiArgs.guide(a)) },
        "navi_home_scene" to { a, _ -> actions.homeScene(ApiArgs.homeScene(a)) },
        "navi_speakers" to { _, _ -> actions.musicSpeakers() },
        "navi_speaker" to { a, _ -> actions.musicSpeaker(ApiArgs.speaker(a)) },
        "navi_setup_list" to { _, _ -> actions.setupList() },
        "navi_setup_input" to { a, admin -> ApiArgs.setupInput(a).let { (p, k, v) -> actions.setupInput(p, k, v, admin) } },
    )

    /** Launcher tools; plugins add their own via [ch.pburkhalter.navitv.core.Plugin.tools]. */
    private val base: List<Bound> = McpTools.base(actions.screens, actions.categories)
        .mapNotNull { spec -> runners[spec.name]?.let { Bound(spec, it) } ?: null.also { android.util.Log.e(HttpServer.TAG, "MCP tool ${spec.name} has no action") } }

    private fun tools(): List<Bound> = base + PluginRegistry.all().flatMap { p ->
        try { p.tools().map { t -> Bound(ToolSpec(t.name, t.description, schema(t))) { a, _ -> t.run(a) } } } catch (e: Exception) {
            android.util.Log.w(HttpServer.TAG, "${p.id}: tools failed: ${e.message}")
            emptyList()
        }
    }

    /** A plugin tool's schema: its parameters are texts (some with a choice of values). */
    private fun schema(t: Tool): JSONObject {
        val props = JSONObject()
        for (p in t.params) {
            val o = JSONObject().put("type", "string").put("description", p.description)
            p.options?.let { o.put("enum", JSONArray(it)) }
            props.put(p.name, o)
        }
        return JSONObject().put("type", "object").put("properties", props)
            .put("required", JSONArray(t.params.filter { it.required }.map { it.name }))
    }

    /** Runs a tool by name (also used by REST: POST /api/v1/tools/<name>); [admin]: the caller has the admin token. */
    fun callTool(name: String, args: JSONObject, admin: Boolean): JSONObject {
        val t = tools().firstOrNull { it.spec.name == name } ?: return JSONObject().put("ok", false).put("error", "unknown tool $name")
        return try {
            val out = t.run(args, admin)
            JSONObject().put("ok", true).put("result", out)
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", message(e))
        }
    }

    /**
     * One POST /mcp body: a message or a batch (at most [MAX_BATCH]). JSON that does not parse is JSON-RPC's parse error
     * at HTTP 200 (some MCP clients hang on HTTP errors), like the Tizen app.
     */
    fun handle(req: Request, admin: Boolean): Response {
        val text = req.text().trim()
        val msg: Any = try { JSONTokener(text).nextValue() } catch (e: JSONException) {
            return Response.json(200, error(JSONObject.NULL, -32700, "parse error: ${e.message}"))
        }
        if (msg is JSONArray) {
            if (msg.length() > MAX_BATCH) return Response.json(200, error(JSONObject.NULL, -32600, "batch too large"))
            val out = JSONArray()
            for (i in 0 until msg.length()) handleOne(msg.opt(i) as? JSONObject, admin)?.let { out.put(it) }
            return if (out.length() == 0) Response.empty(202) else Response.json(200, out)
        }
        val res = handleOne(msg as? JSONObject, admin) ?: return Response.empty(202)
        return Response.json(200, res)
    }

    /** A message; null = a notification (no `id` member; an `"id": null` is a request, answered with id null). */
    private fun handleOne(msg: JSONObject?, admin: Boolean): JSONObject? {
        if (msg == null) return error(JSONObject.NULL, -32600, "invalid request")
        val id = msg.opt("id")
        val method = msg.optString("method")
        if (id == null) return null // notification (e.g. notifications/initialized)
        val params = msg.optJSONObject("params") ?: JSONObject()
        return try {
            val result: Any = when (method) {
                "initialize" -> {
                    val requested = params.optString("protocolVersion")
                    JSONObject()
                        .put("protocolVersion", if (requested in VERSIONS) requested else VERSIONS.last())
                        .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                        .put("serverInfo", JSONObject().put("name", "navi-tv").put("version", BuildConfig.VERSION_NAME))
                        .put("instructions", "Controls the TV launcher Navi on the Wingo TV box and the Samsung TV in the living room: " +
                            "screens and keys, the media library (search, genres, continue watching, details) and its video " +
                            "player, the TV's power, volume and inputs.")
                }
                "ping" -> JSONObject()
                "tools/list" -> JSONObject().put("tools", JSONArray().apply {
                    for (t in tools()) put(JSONObject().put("name", t.spec.name).put("description", t.spec.description).put("inputSchema", t.spec.schema))
                })
                "tools/call" -> {
                    val name = params.optString("name")
                    val tool = tools().firstOrNull { it.spec.name == name } ?: return error(id, -32602, "unknown tool $name")
                    val args = params.optJSONObject("arguments") ?: JSONObject()
                    try {
                        val out = tool.run(args, admin)
                        val txt = if (out is JSONObject) out.toString(2) else if (out is JSONArray) out.toString(2) else out.toString()
                        JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", txt))).put("isError", false)
                    } catch (e: Exception) {
                        JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", message(e)))).put("isError", true)
                    }
                }
                else -> return error(id, -32601, "method not found: $method")
            }
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
        } catch (e: Exception) {
            error(id, -32603, message(e))
        }
    }

    /** What a failed tool says: its own text without any stored secret (a service may echo the token it was sent). */
    private fun message(e: Exception): String = e.message?.let { actions.scrub(it) } ?: "error"

    private fun error(id: Any, code: Int, message: String) = JSONObject().put("jsonrpc", "2.0").put("id", id)
        .put("error", JSONObject().put("code", code).put("message", message))

    companion object {
        val VERSIONS = listOf("2024-11-05", "2025-03-26", "2025-06-18")
        const val MAX_BATCH = 20
    }
}
