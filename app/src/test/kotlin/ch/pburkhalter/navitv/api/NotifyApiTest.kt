package ch.pburkhalter.navitv.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `GET/DELETE /api/v1/notifications` and MCP `navi_notifications` (the bell, owner 2026-12-04): their arguments. */
class NotifyApiTest {
    private fun refused(block: () -> Unit) = try { block(); false } catch (e: ApiError) { e.status == 400 }

    @Test fun theArguments() {
        val active = ApiArgs.notifications(JSONObject())
        assertNull(active.profile)
        assertFalse(active.clear)
        assertEquals("abc-123_x", ApiArgs.notifications(JSONObject().put("profile", " abc-123_x ")).profile)
        assertTrue(refused { ApiArgs.notifications(JSONObject().put("profile", "../etc")) })
        assertTrue(refused { ApiArgs.notifications(JSONObject().put("profile", "a".repeat(65))) })
        // The query takes no action (DELETE clears); MCP's action is list or clear.
        assertTrue(refused { ApiArgs.notifications(JSONObject().put("action", "clear")) })
        assertTrue(ApiArgs.notifications(JSONObject().put("action", "clear"), mcp = true).clear)
        assertFalse(ApiArgs.notifications(JSONObject().put("action", "list"), mcp = true).clear)
        assertTrue(refused { ApiArgs.notifications(JSONObject().put("action", "delete"), mcp = true) })
        assertTrue(refused { ApiArgs.notifications(JSONObject().put("x", 1), mcp = true) })
    }

    @Test fun theToolIsOffered() {
        val tool = McpTools.base(listOf("start"), listOf("general")).first { it.name == "navi_notifications" }
        val props = tool.schema.getJSONObject("properties")
        assertTrue(props.has("profile"))
        assertEquals("clear", props.getJSONObject("action").getJSONArray("enum").getString(1))
    }
}
