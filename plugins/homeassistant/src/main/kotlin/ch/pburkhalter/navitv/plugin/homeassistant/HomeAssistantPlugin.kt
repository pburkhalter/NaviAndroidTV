package ch.pburkhalter.navitv.plugin.homeassistant

import android.util.Log
import ch.pburkhalter.navitv.core.EntityInfo
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.Discoverable
import ch.pburkhalter.navitv.core.Field
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.HomeControl
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.Tool
import ch.pburkhalter.navitv.core.ToolParam
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.net.LoginState
import ch.pburkhalter.navitv.core.net.WebSocket
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Home Assistant as a dedicated non-admin user ("Navi TV", see tools/ha_provision.py).
 * Settings (`plugins.homeassistant`): url; wsCertSha256 (an https address whose certificate the system does not trust:
 * the WebSocket's certificate, pinned on first use). Secret: `homeassistant.token`.
 *
 * Reading goes through one shared WebSocket ([HaSocket]): live states pushed by `subscribe_entities` ([watch]),
 * one-shot states ([states]), rooms from the registries ([rooms]); every command used works for a non-admin user.
 * Actions are single REST calls (`POST /api/services/<domain>/<service>`). See docs/plugins.md → Home Assistant.
 * A refused token (WebSocket `auth_invalid`, REST 401 on a read) makes [status] "expired" until a new token is entered;
 * a 401 on an action is first checked against the token ([perform]).
 */
class HomeAssistantPlugin : HomeControl, Discoverable {
    override val id = "homeassistant"
    override val name = "Home Assistant"
    override val description get() = t("homeassistant.description")
    override val secretNames = listOf("token")
    override val fields get() = listOf(
        Field("url", t("homeassistant.field.url"), hint = t("homeassistant.field.url_hint"), address = true),
        Field("token", t("homeassistant.field.token"), secret = true, hint = t("homeassistant.field.token_hint")),
    )
    override val protectedKeys = setOf("url", "wsCertSha256")

    private lateinit var host: PluginHost
    private val s get() = host.settings(id)
    private val socket = HaSocket({ endpoint() }, { openWire(it) }, { eid, raws -> toState(eid, raws) })
    @Volatile private var registry: HaRegistry? = null
    private val registryLock = Any()
    /** The token a REST call saw refused (the socket keeps its own, [HaSocket.refused]). */
    private val login = LoginState()

    /** The HTTP call (method, url, headers, body, timeout); tests answer with recorded responses. */
    internal var transport: (String, String, Map<String, String>, ByteArray?, Int) -> Http.Response =
        { method, url, headers, body, timeout -> Http.request(method, url, headers, body, timeoutMs = timeout) }

    /** No default address (2026-11-27): the household enters its own on the phone page; a stored one stays. */
    override fun init(host: PluginHost) {
        this.host = host
    }

    private val base get() = s.optString("url").trimEnd('/')
    private val token get() = host.secret("$id.token")
    private fun headers() = mapOf("Authorization" to "Bearer $token")

    /** Home Assistants that answer mDNS `_home-assistant._tcp` ([HaDiscovery]); blocking. */
    override fun discover(timeoutMs: Long): List<Found> =
        HaDiscovery.find(if (::host.isInitialized) host.context else null, timeoutMs)

    /**
     * [found]'s address as Home Assistant's, like the phone page's field: another server drops the stored token and the
     * pinned certificate (both belonged to the old one).
     */
    override fun useFound(found: Found): String? {
        val url = HaDiscovery.cleanUrl(found.address) ?: return t("homeassistant.discovery.bad_address")
        var moved = false
        host.editSettings(id) { st ->
            moved = st.optString("url").trimEnd('/') != url
            st.put("url", url)
            if (moved) st.remove("wsCertSha256")
        }
        if (moved) secretNames.forEach { host.setSecret("$id.$it", null) }
        return phoneInput("url", url)
    }

    override fun status(): PluginStatus {
        val tok = token
        return when {
            tok.isEmpty() || base.isEmpty() -> PluginStatus(false, t("homeassistant.status.no_token"), t("plugin.short.not_set_up"))
            socket.refused(tok) || login.refused(tok) -> PluginStatus(false, t("homeassistant.status.login_expired"), t("plugin.short.login_expired"))
            else -> PluginStatus(true, t("homeassistant.status.connected", base))
        }
    }

    // ---- states ---------------------------------------------------------------------------------------------------

    /**
     * Open watches answer without network; else one short subscription; REST per entity only as a fallback. Names come
     * without their room in front ([areas]).
     */
    override fun states(ids: List<String>): Map<String, EntityState> {
        val want = valid(ids)
        if (want.isEmpty()) return emptyMap()
        socket.cached(want)?.let { return it }
        areas()
        if (!socket.onSocketThread) try {
            val raws = socket.snapshot(want, TIMEOUT_MS)
            return want.mapNotNull { toState(it, raws) }.associateBy { it.id }
        } catch (e: HaSocket.AuthRejected) {
            throw AuthExpired(t("homeassistant.error.token_invalid"))
        } catch (e: IOException) {
            Log.d(TAG, "states over REST: ${e.message}")
        }
        return restStates(want)
    }

    /** One subscription on the shared socket; it lingers a few seconds after the last handle. Null without a token. */
    override fun watch(ids: List<String>, onChange: (EntityState) -> Unit): AutoCloseable? {
        if (token.isEmpty()) return null
        val want = valid(ids)
        if (want.isEmpty()) return AutoCloseable {}
        areas()
        return socket.watch(want, onChange)
    }

    /**
     * The rooms' names, which [toState] cuts from the front of entity names: the registries are read once when no one
     * asked [rooms] yet (later [rooms] keeps them fresh), so a name never depends on the order of calls. Never on the
     * socket thread (pushes map with what is there); a failure leaves the names whole and is not tried again for
     * [REGISTRY_TTL_MS] (an unreachable home must not cost every request a second attempt).
     */
    private fun areas() {
        if (registry != null || socket.onSocketThread) return
        val at = now()
        if (areasTriedAt != 0L && at - areasTriedAt < REGISTRY_TTL_MS) return
        areasTriedAt = at
        try { registry() } catch (e: IOException) { Log.d(TAG, "rooms for names: ${e.message}") }
    }

    @Volatile private var areasTriedAt = 0L

    private fun toState(eid: String, raws: Map<String, RawState>): EntityState? {
        val raw = raws[eid] ?: return null
        return HaStates.map(eid, raw, HaStates.membersOn(eid, raw, raws), socket.unit, registry?.areaName(eid), base)
    }

    private fun restStates(ids: List<String>): Map<String, EntityState> {
        val raws = HashMap<String, RawState>()
        fetch(ids, raws)
        // Light groups that are on: count their members ("3 an").
        fetch(ids.flatMap { eid -> raws[eid]?.takeIf { it.state == "on" }?.let { HaStates.groupMembers(eid, it) }.orEmpty() }
            .filter { it !in raws }.distinct(), raws)
        return ids.mapNotNull { toState(it, raws) }.associateBy { it.id }
    }

    private fun fetch(ids: List<String>, into: MutableMap<String, RawState>) {
        for (eid in ids) {
            val r = rest { transport("GET", "$base/api/states/$eid", headers(), null, 5000) }
            if (r.ok) into[eid] = RawState.of(r.json())
        }
    }

    // ---- rooms and scenes -------------------------------------------------------------------------------------------

    override fun rooms(): List<Room> = registry().rooms

    /** Scenes and scripts ([HaRegistry.sceneInfos]): the room's first; names and members from one short subscription. */
    override fun scenes(roomId: String?): List<EntityInfo> {
        val reg = registry()
        val picked = reg.scenesFor(roomId)
        if (picked.isEmpty()) return emptyList()
        val raws = try { socket.snapshot(picked, TIMEOUT_MS) } catch (e: HaSocket.AuthRejected) { throw AuthExpired(t("homeassistant.error.token_invalid")) }
        return reg.sceneInfos(roomId, raws)
    }

    /**
     * The registries, cached for [REGISTRY_TTL_MS] (they change rarely; ≈ 235 KB for 170 devices, 750 entities). When a
     * refresh fails the last one stays in use.
     */
    private fun registry(): HaRegistry {
        synchronized(registryLock) {
            val old = registry
            if (old != null && now() - old.loadedAt < REGISTRY_TTL_MS) return old
            val r = try {
                socket.call(REGISTRY_COMMANDS.map { JSONObject().put("type", it) }, REGISTRY_TIMEOUT_MS)
            } catch (e: HaSocket.AuthRejected) {
                throw AuthExpired(t("homeassistant.error.token_invalid"))
            } catch (e: IOException) {
                if (old != null) return old
                throw e
            }
            // Floors (Home Assistant 2024.4+) are optional; the other lists are needed.
            for (i in listOf(0, 2, 3)) r[i].error?.let { if (old != null) return old else throw IOException("HA ${REGISTRY_COMMANDS[i]}: $it") }
            return HaRegistry.parse(
                r[0].result as? JSONArray ?: JSONArray(), r[1].result as? JSONArray, r[2].result as? JSONArray ?: JSONArray(),
                r[3].result as? JSONObject ?: JSONObject(), now(),
            ).also { registry = it }
        }
    }

    // ---- actions ------------------------------------------------------------------------------------------------------

    override fun canActivate(id: String) = id.substringBefore('.') in ACTIONABLE

    override fun activate(id: String) {
        val domain = id.substringBefore('.')
        val service = when (domain) {
            "script" -> "turn_on"
            "scene" -> "turn_on"
            "button", "input_button" -> "press"
            in ACTIONABLE -> "toggle"
            else -> throw IOException(t("homeassistant.error.no_action", id))
        }
        perform(ServiceCall(domain, service, JSONObject().put("entity_id", id)))
    }

    /** A chosen scene: [action] its service ("script.turn_on", "input_boolean.toggle"), "" = the natural one ([HaServices.scene]). */
    override fun runScene(action: String, target: String) =
        perform(HaServices.scene(action, target) ?: throw IOException(t("homeassistant.error.not_a_scene", target.ifEmpty { action })))

    override fun sceneProblem(action: String, entity: String): String? =
        if (HaServices.scene(action, entity) == null) "'$action' is not a scene action for '$entity'" else null

    override fun turn(id: String, on: Boolean) {
        // Switching off a one-shot (scene, button) means nothing.
        if (!on && id.substringBefore('.') in setOf("scene", "button", "input_button")) return
        val attrs = if (id.startsWith("climate.")) raw(id)?.attrs else null
        perform(HaServices.turn(id, on, attrs) ?: throw IOException(t("homeassistant.error.no_action", id)))
    }

    override fun setLevel(id: String, percent: Int) =
        perform(HaServices.level(id, percent) ?: throw IOException(t("homeassistant.error.no_action", id)))

    override fun setTarget(id: String, value: Double) =
        perform(HaServices.target(id, value) ?: throw IOException(t("homeassistant.error.no_action", id)))

    /** The current raw state of [id]: from an open watch, else one short subscription; null when unknown. */
    private fun raw(id: String): RawState? = socket.cachedRaw(id) ?: try {
        if (socket.onSocketThread) null else socket.snapshot(listOf(id), TIMEOUT_MS)[id]
    } catch (e: IOException) { null }

    /**
     * One action; a service name that is not `<domain>.<service>` (lower case, digits, `_`) fails without a request.
     * Home Assistant answers 401 also when the token is fine but its user may not run the action: its request handler
     * turns `Unauthorized` into HTTP 401, and an entity outside the user's permissions (or an admin-only service)
     * raises it for the non-admin "Navi TV". So a 401 here
     * asks `GET /api/` (any user): the token accepted there is a refused action (its own error), not "sign-in expired".
     */
    private fun perform(c: ServiceCall) {
        val name = "${c.domain}.${c.service}"
        require(SERVICE.matches(name)) { "HA: not a service name" }
        val r = login.watch(token) {
            val r = transport("POST", base + c.path, headers(), c.data.toString().toByteArray(), 6000)
            if (r.code == 401) {
                val check = transport("GET", "$base/api/", headers(), null, 5000)
                when {
                    check.ok -> { login.succeeded(); throw IOException(t("homeassistant.error.not_allowed", name)) }
                    check.code == 401 -> throw AuthExpired(t("homeassistant.error.token_invalid"))
                    else -> throw IOException("HA $name: HTTP 401, /api/: HTTP ${check.code}")
                }
            }
            r
        }
        Http.requireOk(r, "HA $name")
    }

    /** A REST read with the token: a 401 means it was refused ([AuthExpired], [status] says "expired"). */
    private fun rest(call: () -> Http.Response): Http.Response = login.watch(token) {
        call().also { if (it.code == 401) throw AuthExpired(t("homeassistant.error.token_invalid")) }
    }

    // ---- speakers (owner 2026-11-29: Musik's Audioausgabe and Gäste) -------------------------------------------------

    /**
     * The Sonos players (they play Spotify through their own account), named as their device (the Sonos room: the name
     * Spotify shows), in the home's room order; then the home's media player groups whose members are all of them (one
     * row for the flat, named as the group). Other players (TVs, voice satellites, the HomePod) are none.
     */
    override fun speakers(): List<ch.pburkhalter.navitv.core.Speaker> {
        val reg = registry()
        val groups = reg.players.filter { it.platform == HaStates.GROUP_PLATFORM }.map { it.id }
        val raws = if (groups.isEmpty()) emptyMap() else try { socket.snapshot(groups, TIMEOUT_MS) } catch (e: IOException) { emptyMap() }
        return HaStates.speakers(reg.players, raws, ::fallbackName)
    }

    /** A group: its members join its first one, then the first plays (Sonos plays for the whole group). */
    override fun playLink(speaker: String, link: String) {
        val members = HaStates.playerMembers(speaker, raw(speaker))
        if (speaker.startsWith("media_player.") && members.size > 1) {
            perform(HaServices.join(members[0], members.drop(1)))
            perform(HaServices.playLink(members[0], link))
        } else perform(HaServices.playLink(speaker, link))
    }

    override fun speakerControl(speaker: String, action: ch.pburkhalter.navitv.core.MusicControl) {
        // A group's transport goes to its leader (Sonos takes it for the group).
        val members = HaStates.playerMembers(speaker, raw(speaker))
        perform(HaServices.transport(members.firstOrNull() ?: speaker, action))
    }

    override fun group(leader: String, members: List<String>) {
        if (members.isEmpty()) return
        perform(HaServices.join(leader, members))
    }

    override fun ungroup(speaker: String) = perform(HaServices.unjoin(speaker))

    // ---- settings picker, tools -------------------------------------------------------------------------------------

    /** The room only when the registry is already loaded (no extra request); a scene's members from its state. */
    override fun entities(): List<EntityInfo> {
        val arr = Http.requireOk(rest { transport("GET", "$base/api/states", headers(), null, 10_000) }, "HA states").jsonArray()
        val reg = registry
        return arr.objects()
            .filter { it.getString("entity_id").substringBefore('.') in PICKABLE }
            .map { o ->
                val eid = o.getString("entity_id")
                val raw = RawState.of(o)
                EntityInfo(eid, raw.attrs.str("friendly_name") ?: eid, reg?.area(eid), HaStates.sceneMembers(eid, raw), HaStates.kind(eid))
            }
            .sortedBy { it.name.lowercase() }
    }

    /** "light.decke_kueche" → "Decke kueche": the object id, readable, until the state brings the friendly name. */
    override fun fallbackName(id: String): String = id.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }

    override fun tools() = listOf(
        Tool("home_state", "State of Home Assistant entities (e.g. light.living_room), as the Home page shows it.",
            listOf(ToolParam("entities", "Comma-separated entity ids"))) { a ->
            val ids = a.getString("entities").split(',').map { it.trim() }.filter { it.isNotEmpty() }
            JSONObject().apply { for ((k, v) in states(ids)) put(k, v.display) }
        },
        Tool("home_rooms", "The home's rooms (Home Assistant areas) with their devices' entity ids, in the home's order.", emptyList()) { _ ->
            JSONArray().apply {
                for (r in rooms()) put(JSONObject().put("id", r.id).put("name", r.name).put("entities", JSONArray(r.entityIds)))
            }
        },
    )

    // ---- WebSocket ----------------------------------------------------------------------------------------------------

    private fun endpoint(): HaSocket.Endpoint? {
        val tok = token
        if (tok.isEmpty()) return null
        val b = base
        val url = when {
            b.startsWith("https://") -> "wss://" + b.substring(8)
            b.startsWith("http://") -> "ws://" + b.substring(7)
            else -> return null
        }
        return HaSocket.Endpoint("$url/api/websocket", tok)
    }

    /**
     * An https address is checked like REST checks it (the system's trust store and the name: a public certificate and
     * its renewals); only a certificate the system does not trust (self-signed on the LAN) is pinned on first use, like
     * the TV's, and a changed one stops the socket (states then come over REST) until `wsCertSha256` is cleared. A
     * certificate that validates clears an old pin.
     */
    private fun openWire(ep: HaSocket.Endpoint): HaWire {
        val pin = s.str("wsCertSha256")
        val ws = WebSocket.connect(ep.url, 5000, pin, trustSystem = true, onTrust = { trust ->
            when {
                trust.validated -> if (pin != null) host.editSettings(id) { it.remove("wsCertSha256") }
                pin == null -> host.editSettings(id) { if (it.str("wsCertSha256") == null) it.put("wsCertSha256", trust.fingerprint) }
            }
        })
        return object : HaWire {
            override fun send(text: String) = ws.sendText(text)
            override fun read(timeoutMs: Int) = ws.readText(timeoutMs)
            override fun close() = ws.close()
        }
    }

    private fun now() = System.nanoTime() / 1_000_000

    private fun valid(ids: List<String>) = ids.filter(HaStates::validId).distinct()

    companion object {
        private const val TAG = "NaviHA"
        private const val TIMEOUT_MS = 6_000
        private const val REGISTRY_TIMEOUT_MS = 15_000
        private const val REGISTRY_TTL_MS = 10 * 60_000L
        // All four work for a non-admin user (no require_admin in homeassistant/components/config/*_registry.py).
        private val REGISTRY_COMMANDS = listOf(
            "config/area_registry/list", "config/floor_registry/list", "config/device_registry/list",
            "config/entity_registry/list_for_display",
        )
        /** A service name as Home Assistant writes them ("script.turn_on", "input_boolean.toggle"). */
        private val SERVICE = Regex("^[a-z][a-z0-9_]*\\.[a-z0-9_]+$")
        private val ACTIONABLE = setOf("light", "switch", "input_boolean", "fan", "cover", "media_player", "climate", "group", "script", "scene", "button", "input_button")
        private val PICKABLE = ACTIONABLE + setOf("sensor", "binary_sensor", "weather")
    }
}
