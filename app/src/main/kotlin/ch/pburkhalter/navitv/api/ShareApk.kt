package ch.pburkhalter.navitv.api

import android.content.Context
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import java.io.File
import java.security.SecureRandom

/**
 * Installing Navi on another TV: the box hands out its own installed APK (release-signed, so later updates install
 * over it) at `<base>/i/<code>`. Settings → Info → "Install on another TV" shows a 4-digit code for 30 minutes;
 * the other TV downloads it with an app such as "Downloader". Ten wrong codes close it.
 */
object ShareApk {
    @Volatile private var code: String? = null
    @Volatile private var until = 0L
    @Volatile private var failures = 0
    private val rnd = SecureRandom()

    private fun open(): String {
        val c = (1000 + rnd.nextInt(9000)).toString()
        code = c; until = System.currentTimeMillis() + 30 * 60_000L; failures = 0
        return c
    }

    /** The page with the code was left: the code stops working (a new one comes with the page). */
    fun close() { code = null }

    fun handle(app: Context, req: Request): Response? {
        if (!req.path.startsWith("/i/") || req.method != "GET") return null
        val given = req.path.removePrefix("/i/").trimEnd('/')
        val c = code
        if (c == null || System.currentTimeMillis() > until || given != c) {
            if (c != null && ++failures >= 10) code = null
            // Read by a person in the Downloader app: UI language.
            return Response.text(404, t("share.code_invalid"))
        }
        val apk = File(app.applicationInfo.sourceDir)
        return Response(200, "application/vnd.android.package-archive", apk.readBytes(),
            mapOf("Content-Disposition" to "attachment; filename=\"navi.apk\""))
    }

    /** The TV side: the address with a fresh code and the steps for the other TV. */
    fun flow(app: Context) = SetupFlow { ui ->
        val c = open()
        val base = WebSetup.baseUrl(app)
        val short = base.removePrefix("https://").removePrefix("http://")
        ui.show(t("share.install_other"), c, t("share.steps", "$short/i/$c") +
            if (base.startsWith("https://") && base.indexOf(':', 8) < 0) "" else "\n" + t("share.cert_hint"))
        while (!ui.cancelled) Thread.sleep(500)
    }
}
