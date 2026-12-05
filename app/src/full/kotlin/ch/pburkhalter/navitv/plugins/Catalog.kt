package ch.pburkhalter.navitv.plugins

import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.plugin.cec.CecPlugin
import ch.pburkhalter.navitv.plugin.homeassistant.HomeAssistantPlugin
import ch.pburkhalter.navitv.plugin.jellyfin.JellyfinPlugin
import ch.pburkhalter.navitv.plugin.samsungtv.SamsungTvPlugin
import ch.pburkhalter.navitv.plugin.spotify.SpotifyPlugin
import ch.pburkhalter.navitv.plugin.psn.PsnPlugin
import ch.pburkhalter.navitv.plugin.nintendo.NintendoPlugin
import ch.pburkhalter.navitv.plugin.swisscomtv.SwisscomTvPlugin
import ch.pburkhalter.navitv.plugin.seerr.SeerrPlugin
import ch.pburkhalter.navitv.plugin.tailscale.TailscalePlugin

/** The sideload build's plugins (every one; the Play build has its own list in src/play/kotlin). */
internal object Catalog {
    fun create(): List<Plugin> = listOf(
        JellyfinPlugin(),
        HomeAssistantPlugin(),
        SamsungTvPlugin(),
        CecPlugin(),
        SpotifyPlugin(),
        PsnPlugin(),
        NintendoPlugin(),
        SwisscomTvPlugin(),
        SeerrPlugin(),
        TailscalePlugin(),
    )
}
