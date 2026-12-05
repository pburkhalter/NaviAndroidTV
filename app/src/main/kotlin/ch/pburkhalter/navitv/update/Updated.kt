package ch.pburkhalter.navitv.update

import android.content.Context
import ch.pburkhalter.navitv.BuildConfig
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config

/**
 * „Aktualisiert auf Navi 1.53“ once after an update, however it came (the self-update, Downloader, adb, Play): the
 * version Navi last ran as is kept (`update.seenCode`); a first install says nothing.
 */
object Updated {
    /** The words to say now, or null; the version is noted as seen. Main thread (the config is in memory). */
    fun note(ctx: Context): String? {
        val cfg = Config.get(ctx)
        val seen = cfg.update.optLong("seenCode", 0L)
        val now = BuildConfig.VERSION_CODE.toLong()
        if (seen == now) return null
        cfg.update.put("seenCode", now)
        cfg.save()
        return if (seen in 1 until now) t("update.done", BuildConfig.VERSION_NAME) else null
    }
}
