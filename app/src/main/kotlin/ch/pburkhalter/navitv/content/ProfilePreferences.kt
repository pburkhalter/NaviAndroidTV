package ch.pburkhalter.navitv.content

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.LibraryProfilePreferences
import ch.pburkhalter.navitv.core.LibraryProfilePreferences.Companion.NAME
import ch.pburkhalter.navitv.core.net.Tls
import ch.pburkhalter.navitv.data.Config
import org.json.JSONObject

/** Navi's portable settings. Local edits take effect immediately and stay pending until the server confirms them. */
internal object ProfilePreferences {
    private const val TAG = "NaviProfilePrefs"
    private val lock = Any()
    private val running = HashSet<String>()
    private val queued = HashMap<String, Boolean>()

    class Account(val plugin: LibraryProfilePreferences, val server: String, val id: String) {
        val key: String = Tls.sha256Hex("$server\n$id".toByteArray())
    }

    fun account(ctx: Context, id: String? = null): Account? {
        val library = MediaRepo.library(ctx) ?: return null
        val plugin = library as? LibraryProfilePreferences ?: return null
        val server = plugin.preferencesServer ?: return null
        return Account(plugin, server, id ?: library.account ?: return null)
    }

    fun sync(ctx: Context, id: String? = null) {
        val account = account(ctx, id) ?: return
        enqueue(Config.get(ctx), account, includeViews = id == null || account.id == MediaRepo.library(ctx)?.account)
    }

    fun name(cfg: Config, account: Account?): String? = account?.let { cfg.profilePreferences(it.key).values[NAME] }

    fun rename(ctx: Context, id: String, name: String?) {
        val cfg = Config.get(ctx)
        val account = account(ctx, id)
        if (account == null) cfg.setProfileName(id, name)
        else update(cfg, account, mapOf(NAME to name.orEmpty()), includeViews = id == MediaRepo.library(ctx)?.account)
    }

    /** The legacy view is a device-local starting point and still owns the sort and filters. */
    fun view(cfg: Config, account: Account?, kind: String): JSONObject? {
        val local = cfg.libraryView(kind)
        val values = account?.let { cfg.profilePreferences(it.key).values } ?: return local
        val style = values["$kind.view"]
        val size = values["$kind.size"]
        if (style == null && size == null) return local
        return (local ?: JSONObject()).apply {
            if (style != null) put("view", style)
            if (size != null) put("size", size)
        }
    }

    fun saveView(cfg: Config, account: Account?, kind: String, view: JSONObject, changed: Set<String>) {
        if (account == null) {
            cfg.setLibraryView(kind, view)
            return
        }
        val previous = cfg.libraryView(kind)
        val local = JSONObject(view.toString())
        for (field in listOf("view", "size")) {
            local.remove(field)
            previous?.opt(field)?.let { local.put(field, it) }
        }
        cfg.setLibraryView(kind, local)
        update(cfg, account, changed.associate { "$kind.$it" to view.getString(it) }, includeViews = true)
    }

    fun selectView(ctx: Context, kind: String, style: String) {
        val cfg = Config.get(ctx)
        val account = account(ctx)
        val view = view(cfg, account, kind) ?: JSONObject()
        if (view.optString("view") != style) saveView(cfg, account, kind, view.put("view", style), setOf("view"))
    }

    private fun update(cfg: Config, account: Account, changes: Map<String, String>, includeViews: Boolean) {
        if (changes.isEmpty()) return
        cfg.profilePreferences(account.key) { old ->
            Config.ProfilePreferences(old.values + changes, old.pending + changes)
        }
        enqueue(cfg, account, includeViews)
    }

    private fun enqueue(cfg: Config, account: Account, includeViews: Boolean) {
        synchronized(lock) {
            queued[account.key] = (queued[account.key] == true) || includeViews
            if (!running.add(account.key)) return
        }
        Bg.io.execute {
            while (true) {
                val seedViews = synchronized(lock) { queued.remove(account.key) == true }
                try {
                    val sent = cfg.profilePreferences(account.key).pending
                    val defaults = buildMap {
                        cfg.profileName(account.id)?.let { put(NAME, it) }
                        if (seedViews) for (kind in listOf("movies", "series")) {
                            val legacy = cfg.libraryView(kind) ?: continue
                            for (field in listOf("view", "size")) {
                                (legacy.opt(field) as? String)?.let { put("$kind.$field", it) }
                            }
                        }
                    }
                    val remote = account.plugin.syncPreferences(account.server, account.id, defaults, sent)
                    cfg.profilePreferences(account.key) { it.confirmed(sent, remote) }
                } catch (e: Exception) {
                    Log.w(TAG, "Jellyfin preference sync will retry: ${e.javaClass.simpleName}")
                }
                synchronized(lock) {
                    if (account.key !in queued) {
                        running.remove(account.key)
                        return@execute
                    }
                }
            }
        }
    }
}
