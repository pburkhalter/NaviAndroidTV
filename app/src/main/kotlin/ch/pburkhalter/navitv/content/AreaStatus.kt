package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.nav.Routes

/**
 * How the service behind an area (media, home, music) stands, for a page's status view (docs/design.md → Layers):
 * [name] of the service ("Jellyfin"), [ready], [text] what it says ("Nicht angemeldet · am Handy anmelden"), and
 * [setupRoute], the page that sets it up ([Routes.setup]). The repositories hand this out instead of their plugin, so
 * no page holds a capability. Cheap: no network.
 */
class AreaStatus(val name: String, val ready: Boolean, val text: String, val setupRoute: String) {
    companion object {
        fun of(p: Plugin): AreaStatus = p.status().let { AreaStatus(p.name, it.ready, it.text, Routes.setup(p)) }
    }
}
