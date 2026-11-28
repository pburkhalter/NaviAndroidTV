package ch.pburkhalter.navitv.api

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The control API's two switches, `api.rest` and `api.mcp` (default on; Einstellungen → Dienste & Zugänge → Steuerung
 * von aussen; docs/api.md → Switching the API off), without Android classes (tested on the JVM).
 *
 * A switched-off part answers before any token is looked at, the same to every caller, the admin token included: a
 * switched-off API is never switched back on through itself (the TV and adb's AdminReceiver are the way back). Open
 * whatever the switches say: the health check (so a client tells "switched off" from "offline"), the phone setup page,
 * the plugins' login callbacks and the APK for another TV — setup flows started on the TV, each with its own code.
 */
object ApiSwitch {
    enum class Part { REST, MCP }

    /** Stable for clients: the `code` of a REST refusal, the `error.data.code` of an MCP one. */
    const val CODE = "disabled"

    /** The JSON-RPC error code of a switched-off MCP server (JSON-RPC's range for implementation-defined server errors). */
    const val MCP_ERROR = -32003

    const val HEALTH = "/api/v1/health"

    /**
     * The switch [path] belongs to: `/mcp` the MCP server's, every other `/api/…` route REST's — pairing, the tools'
     * REST twins (`/api/v1/tools/<name>`) and the image proxy too — except [HEALTH]; null = neither.
     */
    fun part(path: String): Part? {
        if (path == HEALTH) return null
        val p = path.trimEnd('/')
        return when {
            p == "/mcp" -> Part.MCP
            p == "/api" || p.startsWith("/api/") -> Part.REST
            else -> null
        }
    }

    /** The part [path] belongs to when it is switched off ([rest], [mcp] = `api.rest`, `api.mcp`); null = it is served. */
    fun off(path: String, rest: Boolean, mcp: Boolean): Part? = when (part(path)) {
        Part.REST -> Part.REST.takeIf { !rest }
        Part.MCP -> Part.MCP.takeIf { !mcp }
        null -> null
    }

    /** `GET /api/v1/health`, answered whatever the switches say, with what they say. */
    fun health(version: String, tlsSha256: String, rest: Boolean, mcp: Boolean): JSONObject = JSONObject()
        .put("ok", true).put("version", version).put("rest", rest).put("mcp", mcp)
        .put("tls", tlsSha256.isNotEmpty()).put("tlsSha256", tlsSha256)

    /** A REST route while REST is off: `403 {"ok":false,"error":<message>,"code":"disabled"}`. */
    fun restRefusal(message: String): Response =
        Response.json(403, JSONObject().put("ok", false).put("error", message).put("code", CODE))

    /**
     * `/mcp` while MCP is off, the way MCP clients take it best: every request in the POST (one, or a batch) gets a
     * JSON-RPC error with its id, `200` like any answer, so the client's `initialize` or `tools/call` fails with
     * [message] (an HTTP error status leaves some client libraries waiting for an answer that never comes). Nothing to
     * answer (notifications only, no JSON-RPC at all): `403` with an id-less JSON-RPC error, the Streamable HTTP
     * transport's "cannot accept". Any other method: the REST refusal.
     */
    fun mcpRefusal(method: String, body: String, message: String): Response {
        if (method != "POST") return restRefusal(message)
        val text = body.trim()
        val batch = text.startsWith("[")
        val messages = try {
            if (batch) JSONArray(text).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } else listOf(JSONObject(text))
        } catch (e: JSONException) { emptyList() }
        // As Mcp.handle: a message with an id (even null) is a request.
        val errors = messages.mapNotNull { m -> m.opt("id")?.let { rpcError(it, message) } }
        if (errors.isEmpty()) return Response.json(403, rpcError(JSONObject.NULL, message))
        return Response.json(200, if (batch) JSONArray(errors) else errors[0])
    }

    private fun rpcError(id: Any, message: String) = JSONObject().put("jsonrpc", "2.0").put("id", id)
        .put("error", JSONObject().put("code", MCP_ERROR).put("message", message).put("data", JSONObject().put("code", CODE)))
}
