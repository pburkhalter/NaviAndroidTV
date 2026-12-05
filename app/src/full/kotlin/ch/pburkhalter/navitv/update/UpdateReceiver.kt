package ch.pburkhalter.navitv.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import ch.pburkhalter.navitv.core.Bg

/**
 * The outcome of [Updater]'s PackageInstaller session (not exported: only the session's PendingIntent reaches it). A
 * successful update usually ends Navi's process before it arrives; the next start finds it done ([Updater.init]).
 */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val manual = intent.getBooleanExtra(Updater.EXTRA_MANUAL, false)
        val session = intent.getIntExtra(Updater.EXTRA_SESSION, 0)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i("NaviUpdate", "session $session: status $status ${message.orEmpty()}")
        Bg.main.post {
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> Updater.confirm(ctx, question(intent), manual, session)
                PackageInstaller.STATUS_SUCCESS -> {}
                PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.cancelled()
                else -> Updater.failed(message ?: "PackageInstaller $status", mark = true)
            }
        }
    }

    /** Android's „Installieren?“ to start. */
    private fun question(i: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT)
}
