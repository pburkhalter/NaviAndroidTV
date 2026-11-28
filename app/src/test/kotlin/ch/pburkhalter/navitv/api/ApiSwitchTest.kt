package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.api.ApiSwitch.Part
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The switches `api.rest` and `api.mcp` (docs/api.md → Switching the API off). */
class ApiSwitchTest {
    /** Every REST route behind the switch, pairing, the tools' REST twins, the image proxy and the config included. */
    private val rest = listOf(
        "/api/v1/state", "/api/v1/state/", "/api/v1/pair", "/api/v1/pair/abc", "/api/v1/tools/navi_get_state",
        "/api/v1/tools/navi_tv_channel", "/api/v1/image", "/api/v1/config", "/api/v1/secrets/api", "/api/v1/clients",
        "/api/v1/clients/x", "/api/v1/music", "/api/v1/weather", "/api/v1/player", "/api/v1/unknown", "/api/v2/x",
        "/api/v1/health/", "/api",
    )
    private val mcp = listOf("/mcp", "/mcp/")
    /** Always served: the health check, the phone setup page, the plugins' login callbacks, the APK for another TV. */
    private val open = listOf("/api/v1/health", "/setup", "/setup/", "/setup/input", "/setup/music", "/callback/spotify", "/i/1234",
        "/", "/mcpx", "/apix")

    private val states = listOf(true to true, true to false, false to true, false to false)

    @Test fun parts() {
        for (p in rest) assertEquals(p, Part.REST, ApiSwitch.part(p))
        for (p in mcp) assertEquals(p, Part.MCP, ApiSwitch.part(p))
        for (p in open) assertNull(p, ApiSwitch.part(p))
    }

    /** Routes × switch states: only the part switched off answers "disabled", the other one stays. */
    @Test fun routesBySwitchState() {
        for ((r, m) in states) {
            for (p in rest) assertEquals("$p rest=$r mcp=$m", if (r) null else Part.REST, ApiSwitch.off(p, r, m))
            for (p in mcp) assertEquals("$p rest=$r mcp=$m", if (m) null else Part.MCP, ApiSwitch.off(p, r, m))
            for (p in open) assertNull("$p rest=$r mcp=$m", ApiSwitch.off(p, r, m))
        }
    }

    @Test fun healthSaysWhatIsOn() {
        for ((r, m) in states) {
            val h = ApiSwitch.health("1.2.3", "AB:CD", r, m)
            assertTrue(h.getBoolean("ok"))
            assertEquals(r, h.getBoolean("rest"))
            assertEquals(m, h.getBoolean("mcp"))
            assertEquals("1.2.3", h.getString("version"))
            assertTrue(h.getBoolean("tls"))
            assertEquals("AB:CD", h.getString("tlsSha256"))
        }
        assertFalse(ApiSwitch.health("1", "", true, true).getBoolean("tls"))
    }

    @Test fun restRefusal() {
        val r = ApiSwitch.restRefusal("aus")
        assertEquals(403, r.status)
        val b = JSONObject(String(r.body))
        assertFalse(b.getBoolean("ok"))
        assertEquals("aus", b.getString("error"))
        assertEquals("disabled", b.getString("code"))
    }

    private fun rpc(r: Response) = String(r.body)

    @Test fun mcpRefusalAnswersEachRequestWithAJsonRpcError() {
        val one = ApiSwitch.mcpRefusal("POST", """{"jsonrpc":"2.0","id":7,"method":"initialize","params":{}}""", "aus")
        assertEquals(200, one.status)
        val o = JSONObject(rpc(one))
        assertEquals("2.0", o.getString("jsonrpc"))
        assertEquals(7, o.getInt("id"))
        val e = o.getJSONObject("error")
        assertEquals(ApiSwitch.MCP_ERROR, e.getInt("code"))
        assertEquals("aus", e.getString("message"))
        assertEquals("disabled", e.getJSONObject("data").getString("code"))

        // A string id comes back as it was.
        assertEquals("a", JSONObject(rpc(ApiSwitch.mcpRefusal("POST", """{"jsonrpc":"2.0","id":"a","method":"tools/list"}""", "x"))).getString("id"))

        // A batch: one error per request, none for the notification.
        val batch = ApiSwitch.mcpRefusal("POST", """[{"jsonrpc":"2.0","method":"notifications/initialized"},
            {"jsonrpc":"2.0","id":1,"method":"tools/list"},{"jsonrpc":"2.0","id":2,"method":"ping"}]""", "x")
        assertEquals(200, batch.status)
        val a = JSONArray(rpc(batch))
        assertEquals(2, a.length())
        assertEquals(1, a.getJSONObject(0).getInt("id"))
        assertEquals(2, a.getJSONObject(1).getInt("id"))
    }

    @Test fun mcpRefusalWithoutARequestIsAnHttpError() {
        for (body in listOf("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", "", "not json", "[]")) {
            val r = ApiSwitch.mcpRefusal("POST", body, "x")
            assertEquals(body, 403, r.status)
            val o = JSONObject(rpc(r))
            assertTrue(body, o.isNull("id"))
            assertEquals("disabled", o.getJSONObject("error").getJSONObject("data").getString("code"))
        }
        // GET (the SSE stream) and others: the REST refusal.
        val get = ApiSwitch.mcpRefusal("GET", "", "x")
        assertEquals(403, get.status)
        assertEquals("disabled", JSONObject(rpc(get)).getString("code"))
    }
}
