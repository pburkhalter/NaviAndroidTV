package ch.pburkhalter.navitv.host

import android.content.Context
import android.content.Intent
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.settings.Platform
import ch.pburkhalter.navitv.settings.SettingsHost
import ch.pburkhalter.navitv.system.SystemInfo

/** The launcher's side of the settings model: pages, the restart and the system's facts. */
fun settingsHost(act: PageActivity): SettingsHost = object : SettingsHost {
    override val context: Context get() = act
    override fun open(key: String) = act.open(key)

    /** Relaunches Navi in a fresh process (the new language is read at start). */
    override fun restart() {
        Config.get(act).flush()
        act.startActivity(Intent(act, act.javaClass).setAction(Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    override fun platform(): Platform = SystemInfo.platform()
}
