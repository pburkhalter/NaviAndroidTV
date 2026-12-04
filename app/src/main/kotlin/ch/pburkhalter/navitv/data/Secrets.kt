package ch.pburkhalter.navitv.data

import android.content.Context
import ch.pburkhalter.navitv.core.Bg
import org.json.JSONObject
import java.io.File

/**
 * Tokens, kept apart from the config and never exposed by the API (write-only). Names: "api" and
 * "<plugin>.<name>" for names a plugin declares (e.g. "jellyfin.token").
 *
 * Copy-on-write: [set] writes a changed copy and publishes it only once it is on disk, so readers ([get], any thread,
 * no lock) always see one complete state, and memory never claims a token the file does not hold.
 */
object Secrets {
    private const val FILE = "secrets.json"
    @Volatile private var cache: JSONObject? = null

    @Synchronized
    private fun load(ctx: Context): JSONObject {
        cache?.let { return it }
        val o = JsonFiles.read(File(ctx.filesDir, FILE)) ?: JSONObject()
        cache = o
        return o
    }

    fun get(ctx: Context, name: String): String = (cache ?: load(ctx)).optString(name, "")

    /** Reads the file on a worker at process start, so the first [get] on the main thread (a plugin's status) finds it read. */
    fun warm(ctx: Context) {
        if (cache != null) return
        val app = ctx.applicationContext
        Bg.cpu.execute { load(app) }
    }

    fun has(ctx: Context, name: String): Boolean = get(ctx, name).isNotEmpty()

    /**
     * [text] without any stored secret's value (each becomes "…"), for answers and logs that carry a service's own
     * error text: a server may echo the token it was sent. Values shorter than 6 characters are left (no secret is).
     */
    fun scrub(ctx: Context, text: String): String {
        val o = cache ?: load(ctx)
        var out = text
        for (k in o.keys()) {
            val v = o.optString(k)
            if (v.length >= 6 && out.contains(v)) out = out.replace(v, "…")
        }
        return out
    }

    /** Stores [value] (null or empty removes it). Throws [java.io.IOException] when it cannot be written; nothing changes then. */
    @Synchronized
    fun set(ctx: Context, name: String, value: String?) {
        val next = JSONObject(load(ctx).toString())
        if (value.isNullOrEmpty()) next.remove(name) else next.put(name, value)
        JsonFiles.write(File(ctx.filesDir, FILE), next.toString())
        cache = next
    }
}
