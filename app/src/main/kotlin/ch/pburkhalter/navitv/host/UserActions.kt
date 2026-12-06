package ch.pburkhalter.navitv.host

import android.content.Context
import android.content.Intent
import android.util.Log
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.LiveTv
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppRef
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.system.TvRouting

/**
 * What the person can do from several places: the pages, Start's cards, the Menu key and the API/MCP run
 * these, so starting a console, an app, live TV or a video behaves the same wherever it comes from. The data work
 * belongs to the repositories ([GamesRepo], [LiveTvRepo], [MediaRepo]); this is the glue around it (Navi back to Start,
 * the fairy), given the launcher as a [PageHost] (the API hands in the running one, when there is one). Long blocking
 * calls (switching the TV, the operator's live TV) run on [Bg.flows], never on the image threads.
 */
object UserActions {
    private const val TAG = "NaviActions"

    /**
     * Puts [c] on the TV; when it worked and [leave] is given (a page), Navi quietly goes back to Start for when the
     * person returns ([leftForSource]; Start's own card passes none and stays where it is). [done] on the main thread:
     * null = it worked, else what went wrong ("" = nothing to say).
     */
    fun startConsole(ctx: Context, c: Console, leave: PageHost?, done: (String?) -> Unit) = GamesRepo.start(ctx, c) { err ->
        if (err == null && leave != null) leftForSource(leave)
        done(err)
    }

    /** The TV shows another source now: the fairy leaves and Navi goes back to Start (nothing visible changes). Main thread. */
    fun leftForSource(host: PageHost) {
        host.fairy.leave()
        host.goHome()
    }

    /**
     * Blocking (the API): puts source [ref] ("<plugin>:<id>", a console or a plain input) on the TV, then
     * [leftForSource] on the running launcher ([launcher], read on the main thread). False when no plugin handles
     * [ref]; throws what the plugin throws.
     */
    fun showSourceBlocking(ref: String, launcher: () -> PageHost?): Boolean {
        val src = PluginRegistry.source(ref) ?: return false
        src.first.activate(src.second)
        Bg.main.post { launcher()?.let { leftForSource(it) } }
        return true
    }

    /** Makes the TV show the box (TV input API, else HDMI-CEC; nothing is sent when it already does), on [Bg.flows]. */
    fun showBox(ctx: Context) {
        val app = ctx.applicationContext
        Bg.flows.execute { TvRouting.showBoxQuietly(app) }
    }

    /**
     * Runs [action] on the live TV plugin on [Bg.flows] (it switches the TV to the box and starts the operator's app,
     * which takes up to seconds); [fail] gets what went wrong on the main thread. False without a usable live TV plugin.
     */
    fun liveTv(action: (LiveTv) -> Unit, fail: (String) -> Unit): Boolean {
        val lt = LiveTvRepo.plugin() ?: return false
        Bg.flows.execute {
            try { action(lt) } catch (e: Exception) {
                Log.w(TAG, "live TV: ${e.message}")
                Bg.main.post { fail(Errors.text(e)) }
            }
        }
        return true
    }

    /**
     * Blocking (the API): starts app [ref]. The operator's TV app resumes live TV on the last channel instead of opening
     * on whatever page it was left ([LiveTvRepo.forApp], like its tile). Returns whether it was live TV; throws when
     * the app could not be started.
     */
    fun launchAppBlocking(ctx: Context, ref: AppRef): Boolean {
        ch.pburkhalter.navitv.content.AppsRepo.launched(ctx, ref.pkg)
        LiveTvRepo.forApp(ref.pkg)?.let { it.resumeLive(); return true }
        if (!Apps.launch(ctx, ref)) throw IllegalStateException("${ref.label ?: ref.pkg} could not be started.")
        return false
    }

    /**
     * Plays library item [itemId] (the API): in Navi's player ([launcher]: [PageHost.playMedia], which falls back to the
     * library's app itself; without a running page, Navi is started with [play] and plays from there, so `watch.player`,
     * the start and the track wishes hold also after Android ended the activity), or for a details page ([autoPlay]
     * false) in the library's own app. [startMs], [audio] and [subtitle] as [ch.pburkhalter.navitv.player.Player.play]
     * takes them.
     */
    fun playMedia(ctx: Context, itemId: String, autoPlay: Boolean, startMs: Long, audio: String?, subtitle: String?,
                  play: ((itemId: String, startMs: Long, audio: String?, subtitle: String?) -> Intent)? = null, launcher: () -> PageHost?) {
        val act = launcher()
        if (autoPlay && act != null) { Bg.main.post { act.playMedia(itemId, null, startMs, audio, subtitle) }; return }
        if (autoPlay && play != null) { ctx.startActivity(play(itemId, startMs, audio, subtitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
        val lib = MediaRepo.library(ctx) ?: return
        MediaRepo.playing(itemId)
        ctx.startActivity(lib.playIntent(itemId, autoPlay).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
