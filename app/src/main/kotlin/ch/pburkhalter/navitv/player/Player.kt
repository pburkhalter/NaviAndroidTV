package ch.pburkhalter.navitv.player

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import ch.pburkhalter.navitv.content.DemoLibrary
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config

/**
 * Entry point of Navi's own video player (docs/design.md → player). Every page starts playback here.
 *
 * The stream is resolved through the media library ([MediaLibrary.playback]) on a worker thread while
 * [PlayerActivity] opens, so both overlap. When the library cannot stream to Navi (`canStream` false, or `playback`
 * answers null) or config `watch.player` is `external`, the library's own app plays it instead
 * ([MediaLibrary.playIntent], today Moonfin): no player window shows for it. The library is the one Ansehen shows
 * ([MediaRepo.library]); with `ui.demo` and no ready library that is [DemoLibrary], which plays [DemoMedia]'s local
 * test streams (emulator).
 */
object Player {
    private const val TAG = "NaviPlayer"
    internal const val EXTRA_ITEM = "item"
    internal const val EXTRA_START = "startMs"
    /** The control API's track wishes for the first stream ([PlayerRemote.extra]: "2", "de", "off"). */
    internal const val EXTRA_AUDIO = "audio"
    internal const val EXTRA_SUBTITLE = "subtitle"
    /** [play]'s start: at the saved position, asking "Fortsetzen ab … / Von vorne" (the pages). */
    const val ASK = -1L
    /** [play]'s start: at the saved position without asking (the control API: nobody may be there to answer). */
    const val RESUME = -2L

    /** The resolution [play] started for the activity it opens; taken by that activity. */
    private var pending: Resolution? = null
    private var warmed = false

    /**
     * Measures the box's decoders ahead ([DeviceCaps], once per process, on a worker), so the first playback does
     * not wait for it. Main thread, a few seconds after the start; nothing without a library that streams to Navi.
     * The language names (the settings' and the menu's track labels: ICU tables) are built on a worker in any case.
     */
    fun warm(ctx: Context) {
        Bg.cpu.execute { Langs.warm() }
        if (warmed || library(ctx)?.canStream != true) return
        warmed = true
        val app = ctx.applicationContext
        Bg.flows.execute { try { DeviceCaps.get(app) } catch (e: Exception) { Log.d(TAG, "caps: ${e.message}") } }
        SeriesMemory.warm(app)
    }

    /**
     * Plays [itemId]; [startMs] [ASK] resumes at the saved position asking "Fortsetzen ab … / Von vorne", [RESUME]
     * without asking, ≥ 0 starts there. [audio]/[subtitle]: the control API's track wishes ([PlayerRemote.extra]), the
     * person's defaults where the item has no such track. Main thread.
     */
    fun play(act: Activity, itemId: String, startMs: Long = ASK, audio: String? = null, subtitle: String? = null) {
        val lib = library(act) ?: run { Log.w(TAG, "play $itemId: no media library"); return }
        if (!lib.canStream || Config.get(act).watchPlayer == "external") {
            // No player window opens for it: when the library's app is missing too, say so.
            if (!startExternal(act, lib, itemId)) Toast.makeText(act, t("player.no_app"), Toast.LENGTH_LONG).show()
            return
        }
        pending?.cancel()
        pending = Resolution(lib, itemId, startMs).start(act)
        SeriesMemory.warm(act) // read already when warmed; the player asks it once the stream is resolved
        act.startActivity(Intent(act, PlayerActivity::class.java)
            .putExtra(EXTRA_ITEM, itemId)
            .putExtra(EXTRA_START, startMs)
            .apply { audio?.let { putExtra(EXTRA_AUDIO, it) }; subtitle?.let { putExtra(EXTRA_SUBTITLE, it) } })
    }

    /** The library behind the player: the one Ansehen shows (with `ui.demo` and no ready library, the demo one). */
    internal fun library(ctx: Context): MediaLibrary? = MediaRepo.library(ctx)?.also {
        // The demo streams read their base address (`ui.demoMedia`) from the config.
        if (it === DemoLibrary) DemoMedia.init(ctx)
    }

    /** The resolution [play] started for [itemId], if any (once; one for another item stays for its activity). */
    internal fun take(itemId: String): Resolution? = pending?.takeIf { it.itemId == itemId }?.also { pending = null }

    /** Hands [itemId] to the library's own player app (today Moonfin); false when there is none. */
    internal fun startExternal(act: Activity, lib: MediaLibrary, itemId: String): Boolean {
        val intent = try { lib.playIntent(itemId) } catch (e: Exception) { null } ?: return false
        return try {
            act.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no app for ${intent.data ?: intent.action}")
            false
        }
    }
}
