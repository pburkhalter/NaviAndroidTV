package ch.pburkhalter.navitv.plugin.cec

import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.SourceControl
import ch.pburkhalter.navitv.core.SourceInfo
import ch.pburkhalter.navitv.core.t
import java.io.IOException

/**
 * HDMI-CEC from the box itself: "One Touch Play" makes the box the active source, so the TV switches to it (and
 * turns on). Local and standard, no remote-key emulation. Android only lets shell run it
 * (`cmd hdmi_control onetouchplay`), so it goes through the host's local shell (allowed once on the TV).
 * Whether opening Navi (Menu key, API) puts the TV on the box is the launcher's `box.showOnOpen`.
 */
class CecPlugin : SourceControl {
    override val id = "cec"
    override val name = "HDMI-CEC"
    override val description get() = t("cec.description")

    private lateinit var host: PluginHost

    override fun init(host: PluginHost) {
        this.host = host
    }

    override fun status() = if (host.shellReady) PluginStatus(true, t("cec.status.ready")) else PluginStatus(false, t("cec.status.no_shell"))

    override fun sources() = listOf(SourceInfo(BOX, t("cec.source.box")))

    override fun activate(sourceId: String) {
        if (sourceId != BOX) throw IOException(t("cec.error.unknown_source", sourceId))
        if (!host.shellReady) throw IOException(t("cec.error.no_shell"))
        val out = host.shell("cmd hdmi_control onetouchplay; echo \"exit=$?\"")
        val ok = out.contains("exit=0") && !out.contains("rror")
        if (!ok) throw IOException("CEC: ${out.substringBefore("exit=").trim()}")
    }

    override fun setup() = SetupFlow { ui ->
        ui.show(t("cec.setup.title"), null, t("cec.setup.hint"))
        Thread.sleep(1200)
        val ok = host.shell("echo ok", authWaitMs = 90_000).trim() == "ok"
        ui.show(if (ok) t("cec.setup.allowed") else t("cec.setup.denied"), if (ok) "✓" else null,
            if (ok) t("cec.setup.allowed_hint") else t("cec.setup.denied_hint"))
    }

    companion object {
        const val BOX = "box"
    }
}
