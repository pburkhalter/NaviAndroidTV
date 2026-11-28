package ch.pburkhalter.navitv.player

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.Images

/**
 * The backdrop the player shows until the first frame: decoded once at the size asked for (the player asks for half
 * the screen) and never kept in memory. A full-size backdrop (4–8 MB) in [Images]' shared cache would push the pages'
 * cards out of it for a picture that is gone a few seconds later. Decoded by [Images.decodeUncached]: the same
 * resolver, crop and disk cache as the pages (the details page fetched the same backdrop a moment before).
 */
internal object Poster {
    private const val TAG = "NaviPlayer"

    /** [cb] gets [url] cropped to [w] x [h] px on the main thread (null on failure). */
    fun load(ctx: Context, url: String, w: Int, h: Int, cb: (Bitmap?) -> Unit) {
        val app = ctx.applicationContext
        Bg.io.execute {
            val bmp = try { Images.decodeUncached(app, url, w, h) } catch (e: Exception) { Log.d(TAG, "poster: ${e.javaClass.simpleName}"); null }
            Bg.main.post { cb(bmp) }
        }
    }
}
