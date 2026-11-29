package ch.pburkhalter.navitv.plugins

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.HomeControl
import ch.pburkhalter.navitv.core.LiveTv
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.SourceControl
import ch.pburkhalter.navitv.core.TvRemote
import ch.pburkhalter.navitv.core.Tunnel
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.api.Access
import ch.pburkhalter.navitv.content.DemoHome
import ch.pburkhalter.navitv.content.DemoLibrary
import ch.pburkhalter.navitv.content.DemoLiveTv
import ch.pburkhalter.navitv.content.DemoMusic
import ch.pburkhalter.navitv.content.DemoSources
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.plugin.cec.CecPlugin
import ch.pburkhalter.navitv.plugin.homeassistant.HomeAssistantPlugin
import ch.pburkhalter.navitv.plugin.jellyfin.JellyfinPlugin
import ch.pburkhalter.navitv.plugin.samsungtv.SamsungTvPlugin
import ch.pburkhalter.navitv.plugin.spotify.SpotifyPlugin
import ch.pburkhalter.navitv.plugin.psn.PsnPlugin
import ch.pburkhalter.navitv.plugin.nintendo.NintendoPlugin
import ch.pburkhalter.navitv.plugin.swisscomtv.SwisscomTvPlugin
import ch.pburkhalter.navitv.plugin.seerr.SeerrPlugin
import ch.pburkhalter.navitv.plugin.tailscale.TailscalePlugin

/**
 * The only place that knows concrete plugins.
 * To add a client (e.g. Plex): create `plugins/plex` implementing [MediaLibrary], add it to settings.gradle.kts and
 * app/build.gradle.kts, and list it in [create]. Everything else (UI, API, MCP) works through the capability
 * interfaces from `:core`.
 */
object PluginRegistry {
    private const val TAG = "NaviPlugins"

    private fun create(): List<Plugin> = listOf(
        JellyfinPlugin(),
        HomeAssistantPlugin(),
        SamsungTvPlugin(),
        CecPlugin(),
        SpotifyPlugin(),
        PsnPlugin(),
        NintendoPlugin(),
        SwisscomTvPlugin(),
        SeerrPlugin(),
        TailscalePlugin(),
    )

    @Volatile private var plugins: List<Plugin> = emptyList()
    /** Every known plugin, also the disabled ones (their protected keys count too: they may be enabled again). */
    private val catalog: List<Plugin> by lazy { create() }
    private var config: Config? = null
    private var host: PluginHost? = null

    /** Once per process ([ch.pburkhalter.navitv.NaviApp]): the enabled plugins, each with [host]. */
    fun init(ctx: Context, host: PluginHost) {
        if (plugins.isNotEmpty()) return
        val cfg = Config.get(ctx.applicationContext)
        config = cfg
        this.host = host
        plugins = catalog.filter { cfg.pluginEnabled(it.id) }.onEach {
            try { it.init(host) } catch (e: Exception) { Log.w(TAG, "init ${it.id} failed", e) }
        }
        // The tunnel (remote access) carries the media library's server too, also before its login (that needs it).
        tunnel()?.routeAlso { libraryAddresses() + requestAddresses() }
    }

    fun all(): List<Plugin> = plugins

    /**
     * The plugins a person is asked to set up (the phone page, the wizard's „noch offen“): all but a remote access that
     * is not in use (every TV at home); it shows once it is, or when the TV sent the person there ([askedFor] ids).
     */
    fun toSetUp(askedFor: Set<String> = emptySet()): List<Plugin> = plugins.filter { it !is Tunnel || it.inUse || it.id in askedFor }

    fun get(id: String): Plugin? = plugins.firstOrNull { it.id == id }

    /**
     * Config `ui.demo` (emulator review, adb/API only): made-up content ([DemoLibrary], [DemoHome], [DemoLiveTv],
     * [DemoMusic], the consoles of [ch.pburkhalter.navitv.content.DemoGames] on [DemoSources]) stands in for every area whose real plugin
     * is not ready, so the emulator shows full pages without logins (also next to a real Jellyfin). This is the one
     * place that decides it: pages, repositories, Start's cards, the player and the API see only what these return.
     */
    private val demo: Boolean get() = config?.demo == true

    private fun <T : Plugin> orDemo(real: T?, standIn: T): T? = if (demo && real?.status()?.ready != true) standIn else real

    /** The media library shown on "Watch" (config `watch.library`, else the first one; [demo]). */
    fun media(): MediaLibrary? {
        val want = config?.watchLibrary.orEmpty()
        val libs = plugins.filterIsInstance<MediaLibrary>()
        return orDemo(libs.firstOrNull { it.id == want } ?: libs.firstOrNull(), DemoLibrary)
    }

    /** The configured media library itself (never the demo's stand-in): logins, profiles. */
    fun realMedia(): MediaLibrary? {
        val want = config?.watchLibrary.orEmpty()
        val libs = plugins.filterIsInstance<MediaLibrary>()
        return libs.firstOrNull { it.id == want } ?: libs.firstOrNull()
    }

    /** The request service's own plugin (Seerr, H2; never the demo's): the wizard sets it up. */
    fun realRequests(): ch.pburkhalter.navitv.core.MediaRequests? = plugins.filterIsInstance<ch.pburkhalter.navitv.core.MediaRequests>().firstOrNull()

    /** The request service (Seerr, H2), or the demo's while none is ready ([demo]). */
    fun requests(): ch.pburkhalter.navitv.core.MediaRequests? =
        orDemo(plugins.filterIsInstance<ch.pburkhalter.navitv.core.MediaRequests>().firstOrNull(), ch.pburkhalter.navitv.content.DemoRequests)

    /** The network tunnel (Tailscale: remote access), or null. */
    fun tunnel(): Tunnel? = plugins.filterIsInstance<Tunnel>().firstOrNull()

    /** The configured media library's server addresses (its [ch.pburkhalter.navitv.core.Field.address] values; never the demo). */
    fun libraryAddresses(): List<String> {
        val h = host ?: return emptyList()
        val want = config?.watchLibrary.orEmpty()
        val libs = plugins.filterIsInstance<MediaLibrary>()
        val lib = libs.firstOrNull { it.id == want } ?: libs.firstOrNull() ?: return emptyList()
        return lib.fields.filter { it.address }.mapNotNull { f -> h.settings(lib.id).optString(f.key).takeIf { it.isNotEmpty() } }
    }

    /** The request service's addresses (Seerr's URL: routed through the tunnel like the library's, H2). */
    fun requestAddresses(): List<String> {
        val h = host ?: return emptyList()
        val p = plugins.filterIsInstance<ch.pburkhalter.navitv.core.MediaRequests>().firstOrNull() ?: return emptyList()
        return p.fields.filter { it.address }.mapNotNull { f -> h.settings(p.id).optString(f.key).takeIf { it.isNotEmpty() } }
    }

    fun home(): HomeControl? = orDemo(plugins.filterIsInstance<HomeControl>().firstOrNull(), DemoHome)

    /** Live TV of the box's operator (config `watch.liveTv`, else the first one; [demo]). */
    fun liveTv(): LiveTv? {
        val want = config?.watchLiveTv.orEmpty()
        val all = plugins.filterIsInstance<LiveTv>()
        return orDemo(all.firstOrNull { it.id == want } ?: all.firstOrNull(), DemoLiveTv)
    }

    /** The live TV plugin when it can be used right now (its app is installed). */
    fun liveTvReady(): LiveTv? = liveTv()?.takeIf { it.status().ready }

    /** Game accounts (recently played on Play). */
    fun games(): List<ch.pburkhalter.navitv.core.GameService> = plugins.filterIsInstance<ch.pburkhalter.navitv.core.GameService>()

    /**
     * The made-up consoles stand in ([demo]): neither an enabled console's source plugin nor a game account is ready.
     * Cheap.
     */
    fun demoConsoles(): Boolean = demo &&
        config?.consoles.orEmpty().none { c -> source(c.source)?.first?.status()?.ready == true } &&
        games().none { it.status().ready }

    /**
     * Every music service, ready or not ([demo]: [DemoMusic] while none is ready). Which of them the pages show and
     * control is [ch.pburkhalter.navitv.content.MusicRepo]'s choice, nobody else's.
     */
    fun musicServices(): List<MusicService> {
        val all = plugins.filterIsInstance<MusicService>()
        return if (demo && all.none { it.status().ready }) listOf(DemoMusic) else all
    }

    /** All TV plugins (one per TV make); the user picks the one at home in the wizard. */
    fun tvs(): List<TvRemote> = plugins.filterIsInstance<TvRemote>()

    /** The chosen TV (config `tv.plugin`; "" = the first TV plugin, "none" = no pairing, HDMI-CEC only). */
    fun tv(): TvRemote? {
        val want = config?.tvPlugin.orEmpty()
        if (want == Config.TV_NONE) return null
        val all = tvs()
        return all.firstOrNull { it.id == want } ?: all.firstOrNull()
    }

    /** Source plugins in use: the chosen TV plus TV-independent ones (HDMI-CEC). */
    fun sources(): List<SourceControl> {
        val t = tv()
        return plugins.filterIsInstance<SourceControl>().filter { it !is TvRemote || it === t }
    }

    /** Resolves "<plugin>:<sourceId>" against the plugins in use. */
    fun source(ref: String): Pair<SourceControl, String>? {
        val pid = ref.substringBefore(':', "")
        val sid = ref.substringAfter(':', "")
        if (pid.isEmpty() || sid.isEmpty()) return null
        // The demo consoles' inputs: a stand-in that switches like a TV ([demo] only).
        if (pid == DemoSources.id) return if (demo) DemoSources to sid else null
        val p = sources().firstOrNull { it.id == pid } ?: return null
        return p to sid
    }

    /**
     * A value for [p] from the phone page or an agent: values of declared fields are stored (config or secret), then
     * the plugin may act on it (log in, check). An [Field.address] is stored only when it is one, normalized, and a
     * changed address (also a first one) removes the plugin's secrets: a new server must not receive the token issued
     * by the old one. Returns null when fine, else a message. Blocking.
     */
    fun applyInput(p: Plugin, key: String, value: String): String? {
        val f = p.fields.firstOrNull { it.key == key }
        val trimmed = value.trim()
        val v = if (f?.address == true && trimmed.isNotEmpty()) Access.normalizeAddress(trimmed) ?: return t("setup.error.address") else trimmed
        val ctx = host?.context
        val h = host
        if (f != null && ctx != null && h != null && v.isNotEmpty()) try {
            if (f.secret) Secrets.set(ctx, "${p.id}.$key", v)
            else {
                var moved = false
                h.editSettings(p.id) { s ->
                    val old = s.optString(key)
                    moved = (Access.normalizeAddress(old) ?: old) != v
                    s.put(key, v)
                }
                if (f.address && moved) p.secretNames.forEach { n -> if (Secrets.has(ctx, "${p.id}.$n")) Secrets.set(ctx, "${p.id}.$n", null) }
            }
        } catch (e: java.io.IOException) {
            Log.w(TAG, "${p.id}.$key not stored: ${e.message}")
            return t("common.error_detail", Errors.text(e))
        }
        val msg = try { p.phoneInput(key, v) } catch (e: Exception) { Errors.text(e) }
        ch.pburkhalter.navitv.core.Bg.main.post { config?.changed() }
        return msg
    }

    /**
     * What [p]'s setup takes from the phone page and the API ([ch.pburkhalter.navitv.api.Access.setupInputRefusal]): every
     * key it offers (its fields, its phone page's inputs and actions) and the guarded ones (secret fields and inputs,
     * addresses, [Plugin.protectedKeys]). Blocking (a plugin may ask its service for its steps).
     */
    fun setupKeys(p: Plugin): Pair<Set<String>, Set<String>> {
        val steps = try { p.phoneSteps() } catch (e: Exception) { Log.w(TAG, "${p.id}: phone steps failed: ${e.message}"); emptyList() }
        val offered = HashSet<String>()
        val guarded = HashSet(p.protectedKeys)
        for (f in p.fields) { offered += f.key; if (f.secret || f.address) guarded += f.key }
        for (s in steps) when (s) {
            is ch.pburkhalter.navitv.core.PhoneStep.Input -> { offered += s.key; if (s.secret) guarded += s.key }
            is ch.pburkhalter.navitv.core.PhoneStep.Action -> offered += s.key
            else -> {}
        }
        return offered to guarded
    }

    /** Config keys of plugin [id] that API clients may not change ([Plugin.protectedKeys]; disabled plugins too). */
    fun protectedKeys(id: String): Set<String> = catalog.firstOrNull { it.id == id }?.protectedKeys.orEmpty()

    /** Secret names that may be written: "api", the guests' Wi-Fi password and every "<plugin>.<name>" a plugin declares. */
    fun secretAllowed(name: String): Boolean =
        name == "api" || name == ch.pburkhalter.navitv.data.GuestWifi.SECRET || plugins.any { p -> p.secretNames.any { "${p.id}.$it" == name } }
}
