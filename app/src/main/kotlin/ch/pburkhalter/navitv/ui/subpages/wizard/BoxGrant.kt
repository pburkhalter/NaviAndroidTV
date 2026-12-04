package ch.pburkhalter.navitv.ui.subpages.wizard

import android.content.Context
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.system.BoxShell
import java.io.IOException

/**
 * The box permission (Navi's shell on the box through its own adb key), asked just in time by the steps that need it
 * (owner 2026-12-04): the Menu key's service, „nur HDMI-CEC“, the Swisscom live TV on Fertig. Never its own step.
 */
object BoxGrant {
    /**
     * Blocking (a worker): asks the box — Android shows „USB-Debugging zulassen?“ on the TV the first time — and allows
     * the overlay for the fairy's messages over other apps. Throws an IOException in the person's words.
     */
    fun grant(ctx: Context) {
        if (BoxShell.ready) return
        if (BoxShell.run("echo ok", 90_000).trim() != "ok") throw IOException(t("wizard.box.denied"))
        try { BoxShell.run("appops set ${ctx.packageName} SYSTEM_ALERT_WINDOW allow") } catch (e: IOException) { /* overlay only */ }
    }

    /** [grant] for a step's flow panel: what Android asks and how to answer it (draft e2), then ✓. */
    fun flow(ctx: Context) = SetupFlow { ui ->
        if (!BoxShell.ready) ui.show(t("wizard.box.asking"), null, t("wizard.box.steps"))
        grant(ctx)
        ui.show(t("wizard.box.done"), "✓")
    }
}
