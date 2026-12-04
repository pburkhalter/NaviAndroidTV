package ch.pburkhalter.navitv.content

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.GameService
import ch.pburkhalter.navitv.core.HomeControl
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.MediaRequests
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.Tunnel
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.plugins.PluginRegistry

/**
 * „Jetzt verfügbar“ (owner 2026-12-04): the request service ([RequestsRepo.service]: Seerr, or the demo's) asked for the
 * requests in the library now. Requests are approved by the server itself, so nothing else of them is told.
 */
internal object RequestsSource {
    /** What one poll found: [seesAll] whether everyone's requests were asked, [requests] null when the service failed. */
    class Found(val seesAll: Boolean, val requests: List<MediaRequest>?)

    /**
     * Blocking (a worker): [service]'s available requests, everyone's when the login may see them; titles are named only
     * for ids [named] wants (not at a baseline, not for those handled before).
     */
    fun fetch(service: MediaRequests, named: (Int) -> Boolean): Found = try {
        val all = service.seesAllRequests()
        Found(all, service.availableRequests(all, named))
    } catch (e: Exception) {
        Log.w(TAG, "requests: ${e.message}")
        Found(false, null)
    }

    private const val TAG = "NaviNotify"
}

/**
 * „Dienste“ (owner 2026-12-04): problems of services that are configured and used, never of one not set up: a login
 * that ran out (the plugin's own word, [Plugin.status]'s `plugin.short.login_expired`), the remote access cut off while
 * signed in ([Tunnel]), and a server that gives no answer at all (the media library, the home, the request service:
 * one plain request to its address, any answer counts; through the tunnel where it routes). The TVs and consoles are
 * left out: they sleep. A problem goes by itself at the next check once the service is back.
 */
internal object ServiceProblems {
    /** A service to report or to probe: [kind] known without the network, else [address] to probe (unreachable). */
    class Probe(val id: String, val kind: ProblemKind?, val service: String, val area: String, val setupRoute: String?,
                val address: String? = null, val library: Boolean = false)

    /** The probes from the plugins' states (cheap, main thread: their status and config). */
    fun collect(ctx: Context): List<Probe> {
        val out = ArrayList<Probe>()
        val cfg = Config.get(ctx)
        // `ui.demo`: one made-up problem, so the list shows its „Dienste“ (the demo home is never really down).
        if (cfg.demo) out += Probe(DEMO, ProblemKind.UNREACHABLE, "Home Assistant", areaOf(DemoHome), null)
        val expired = t("plugin.short.login_expired")
        for (p in PluginRegistry.all()) {
            val st = try { p.status() } catch (e: Exception) { continue }
            if (p is Tunnel) {
                if (p.inUse && p.enabled && !st.ready) out += Probe(p.id, ProblemKind.DISCONNECTED, p.name, areaOf(p), Routes.setupOrNull(p))
                continue
            }
            if (!st.ready && st.short == expired) { out += Probe(p.id, ProblemKind.LOGIN, p.name, areaOf(p), Routes.setup(p)); continue }
            val served = p === PluginRegistry.realMedia() || p is HomeControl || p is MediaRequests
            if (st.ready && served) address(cfg, p)?.let { out += Probe(p.id, null, p.name, areaOf(p), null, it, library = p is MediaLibrary) }
        }
        return out
    }

    /** Blocking (a worker): the problems among [probes] ([reach]: whether an address answers). */
    fun check(probes: List<Probe>, reach: (String) -> Boolean = ::reachable): List<Probe> =
        probes.filter { it.kind != null || (it.address != null && !reach(it.address)) }

    /** Whether [url] gives any answer (a status, a redirect, even a refused TLS): only no answer at all is down. */
    fun reachable(url: String): Boolean = try {
        Http.request("GET", url, timeoutMs = PROBE_MS, maxBytes = 64 * 1024, followRedirects = false)
        true
    } catch (e: Exception) {
        !Errors.unreachable(e)
    }

    /** The first address field's value of [p] (its server), or null. */
    private fun address(cfg: Config, p: Plugin): String? {
        val s = cfg.plugin(p.id)
        return p.fields.filter { it.address }.firstNotNullOfOrNull { f -> s.optString(f.key).trim().takeIf { it.startsWith("http") } }
    }

    /** The part of Navi a plugin serves, in the UI's words („Zuhause“, „Ansehen“, „Fernzugang“). */
    private fun areaOf(p: Plugin): String = when (p) {
        is Tunnel -> t("notify.area.remote")
        is MediaRequests -> t("watch.tab.requests")
        is MediaLibrary -> Nav.get(Nav.WATCH)?.title?.invoke().orEmpty()
        is HomeControl -> Nav.get("home")?.title?.invoke().orEmpty()
        is MusicService -> Nav.get("music")?.title?.invoke().orEmpty()
        is GameService -> Nav.get("play")?.title?.invoke().orEmpty()
        else -> ""
    }

    const val DEMO = "demo-home"
    private const val PROBE_MS = 4000
}
