package ch.pburkhalter.navitv.plugins

import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.plugin.homeassistant.HomeAssistantPlugin
import ch.pburkhalter.navitv.plugin.jellyfin.JellyfinPlugin
import ch.pburkhalter.navitv.plugin.samsungtv.SamsungTvPlugin
import ch.pburkhalter.navitv.plugin.spotify.SpotifyPlugin
import ch.pburkhalter.navitv.plugin.seerr.SeerrPlugin
import ch.pburkhalter.navitv.plugin.tailscale.TailscalePlugin

/**
 * The Play build's plugins (docs/release/play-store.md → Policy): the services with public, documented APIs the person
 * logs in to themselves. Not here: CEC (only through the box shell), the Swisscom box's live TV (its app's log through
 * the shell, an operator's private app and guide backend), PlayStation and Nintendo (unofficial logins). Spotify is
 * the owner's decision (docs/release/play-store.md → P8: its terms allow TVs only with written approval): to leave it
 * out, remove it here and move its dependency in app/build.gradle.kts into the `if (!play)` block.
 */
internal object Catalog {
    fun create(): List<Plugin> = listOf(
        JellyfinPlugin(),
        HomeAssistantPlugin(),
        SamsungTvPlugin(),
        SpotifyPlugin(),
        SeerrPlugin(),
        TailscalePlugin(),
    )
}
