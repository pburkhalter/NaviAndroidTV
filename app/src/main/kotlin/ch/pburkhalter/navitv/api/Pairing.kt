package ch.pburkhalter.navitv.api

import android.content.Context
import android.util.Base64
import ch.pburkhalter.navitv.core.net.Tls
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Secrets
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Pairing of API clients (Home Assistant, scripts, an MCP gateway): a client asks with its name, the TV shows the
 * request with a short code (at once while Navi is in front, else when Navi is opened next; never over another app),
 * the owner allows it with the remote, and the waiting client gets its own token once.
 * Tokens are stored only as SHA-256 hashes ("api.clients" in secrets.json) and can be removed one by one in
 * Settings → Access. The older single admin token (secret "api", set over adb) keeps working.
 *
 *   POST /api/v1/pair {"name":"Home Assistant"}  → {"id","code","expiresIn"}   (no auth; the TV asks)
 *   GET  /api/v1/pair/<id>                        → {"status":"pending"|"denied"|"expired"}
 *                                                   or once {"status":"approved","token","tlsSha256"}
 */
object Pairing {
    class Req(val id: String, val name: String, val code: String, val remote: String, val created: Long) {
        @Volatile var status = "pending"
        @Volatile var token: String? = null
        /** The TV has shown it (once is enough: Back denies it). */
        @Volatile var shown = false
    }

    private const val CLIENTS = "api.clients"
    private const val TTL_MS = 120_000L
    /**
     * Every read-modify-write of the client list: the TV allows and removes on [ch.pburkhalter.navitv.core.Bg.cpu], the
     * admin mints and removes on the API's workers; interleaved, a removed client could come back or an allowed one get lost.
     */
    private val lock = Any()
    private val pending = ConcurrentHashMap<String, Req>()
    private val rnd = SecureRandom()
    private val lastByIp = ConcurrentHashMap<String, Long>()
    /** All of the LAN together: six requests per ten minutes, however many devices (or addresses) ask. */
    private val recent = RateWindow(6, 10 * 60_000L)

    /** Asks the TV to show [req] when it can; set by the app (shows the pairing page while Navi is in front). */
    @Volatile var prompt: ((Req) -> Unit)? = null

    fun start(name: String, remote: String): Req {
        val now = System.currentTimeMillis()
        expire(now)
        val clean = name.trim().take(40).ifEmpty { t("pair.unnamed") }
        if (pending.size >= 3) throw Actions.ActionError("Too many open pairing requests.")
        val last = lastByIp[remote] ?: 0L
        if (now - last < 5_000L) throw Actions.ActionError("Please wait a moment and try again.")
        if (!recent.take(now)) throw Actions.ActionError("Too many pairing requests, try again in a few minutes.")
        lastByIp[remote] = now
        val r = Req(randomId(), clean, "%04d".format(rnd.nextInt(10_000)), remote, now)
        pending[r.id] = r
        prompt?.invoke(r)
        return r
    }

    fun get(id: String): Req? { expire(System.currentTimeMillis()); return pending[id] }

    /** Marks [id] as shown; false when it is gone, answered or was shown already. */
    fun markShown(id: String): Boolean {
        val r = get(id) ?: return false
        synchronized(r) {
            if (r.shown || r.status != "pending") return false
            r.shown = true
        }
        return true
    }

    /** The oldest open request the TV has not shown yet (marked shown now), for when Navi comes to the front. */
    fun nextUnshown(): Req? {
        expire(System.currentTimeMillis())
        return pending.values.filter { !it.shown && it.status == "pending" }.minByOrNull { it.created }?.takeIf { markShown(it.id) }
    }

    /**
     * Allows [id]: true once its client is stored; false when the request is gone (expired, answered) or the client list
     * could not be written (the request is denied then: no token goes out that would not work).
     */
    fun approve(app: Context, id: String): Boolean {
        val r = pending[id] ?: return false
        if (r.status != "pending") return false
        val token = randomToken()
        try { addClient(app, r.name, token) } catch (e: java.io.IOException) {
            android.util.Log.w(HttpServer.TAG, "pairing not stored: ${e.message}")
            r.status = "denied"
            return false
        }
        r.token = token
        r.status = "approved"
        return true
    }

    fun deny(id: String) { pending[id]?.let { it.status = "denied" } }

    /** Admin path (adb only, see AdminReceiver): a client token without the TV prompt, e.g. for provisioning. */
    fun issue(app: Context, name: String): String = mint(app, name).second

    /**
     * Admin paths (AdminReceiver, `POST /api/v1/clients` with the admin token): a paired client without the TV prompt,
     * listed and revocable like one the TV allowed. Returns its id and its token (shown once, stored only as a hash).
     */
    fun mint(app: Context, name: String): Pair<String, String> {
        val token = randomToken()
        val id = addClient(app, name.trim().take(40).ifEmpty { t("pair.unnamed") }, token)
        return id to token
    }

    /** Poll result; an approved token is handed out exactly once. */
    fun poll(id: String): JSONObject {
        val r = get(id) ?: return JSONObject().put("status", "expired")
        val o = JSONObject().put("status", r.status)
        if (r.status == "approved") {
            o.put("token", r.token).put("tlsSha256", ServerTls.fingerprint)
            pending.remove(id)
        } else if (r.status == "denied") pending.remove(id)
        return o
    }

    // ---- stored clients ------------------------------------------------------------------------------------------

    fun clients(app: Context): List<JSONObject> {
        val arr = try { JSONArray(Secrets.get(app, CLIENTS).ifEmpty { "[]" }) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    fun remove(app: Context, clientId: String) {
        try { synchronized(lock) { save(app, clients(app).filter { it.optString("id") != clientId }) } } catch (e: java.io.IOException) {
            android.util.Log.w(HttpServer.TAG, "client not removed: ${e.message}")
        }
    }

    /** True if [token] belongs to a paired client (constant-time comparison of hashes). */
    fun valid(app: Context, token: String): Boolean {
        if (token.isEmpty()) return false
        val h = hash(token)
        var ok = false
        for (c in clients(app)) if (MessageDigest.isEqual(h.toByteArray(), c.optString("hash").toByteArray())) ok = true
        return ok
    }

    /** Stores a client with [token]'s hash; its id. */
    private fun addClient(app: Context, name: String, token: String): String = synchronized(lock) {
        val list = clients(app).toMutableList()
        val id = randomId()
        list += JSONObject().put("id", id).put("name", name).put("hash", hash(token)).put("created", System.currentTimeMillis())
        save(app, list)
        id
    }

    private fun save(app: Context, list: List<JSONObject>) =
        Secrets.set(app, CLIENTS, JSONArray().apply { list.forEach { put(it) } }.toString())

    private fun expire(now: Long) {
        // Pending requests expire after TTL; answered ones that were never picked up after 10 minutes (otherwise
        // three stale entries block pairing until the process restarts).
        pending.values.removeIf { now - it.created > (if (it.status == "pending") TTL_MS else 10 * 60_000L) }
    }

    private fun hash(token: String) = Tls.sha256Hex(token.toByteArray())

    private fun randomId() = ByteArray(9).also { rnd.nextBytes(it) }.let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }

    private fun randomToken() = ByteArray(32).also { rnd.nextBytes(it) }.let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) }
}
