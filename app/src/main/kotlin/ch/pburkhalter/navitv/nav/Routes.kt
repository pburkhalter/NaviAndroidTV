package ch.pburkhalter.navitv.nav

import ch.pburkhalter.navitv.core.Plugin

/**
 * The keys of the subpages outside the navigation model (docs/navigation.md): built here, never by hand. Destinations
 * ("watch", "home" …) are [Nav]'s keys. [parse] is the one reading of a key (MainActivity and the API switch to it).
 */
object Routes {
    const val WIZARD = "wizard"
    /** The phone setup page (QR code, PIN) without a section. */
    const val PHONE = "phone"
    const val SHARE = "share"
    const val OMNI = "omni"

    private const val SETUP_AT = "setup:"
    private const val PHONE_AT = "phone:"
    private const val PAIR_AT = "pair:"

    /**
     * Where plugin [p] is set up: its guided flow when it has one ([Plugin.hasSetup]: login, pairing, permissions),
     * else the phone page at its section (addresses and tokens). The one rule for every page and status view.
     */
    fun setup(p: Plugin): String = if (p.hasSetup) flow(p.id) else phone(p.id)

    /**
     * [setup] for a plugin that has anything to set up (a guided flow or steps on the phone page), else null: lists of
     * services (Einstellungen → Dienste & Zugänge, Profil) offer OK only then, never an empty phone section.
     */
    fun setupOrNull(p: Plugin): String? = if (p.hasSetup || p.phoneSteps().isNotEmpty()) setup(p) else null

    /** The guided setup flow of plugin [pluginId] (only for a plugin that has one). */
    fun flow(pluginId: String): String = SETUP_AT + pluginId

    /** The phone setup page, scrolled to [anchor] (a plugin id or a section such as `WebSetup.ANCHOR_HOME`). */
    fun phone(anchor: String? = null): String = if (anchor.isNullOrEmpty()) PHONE else PHONE_AT + anchor

    /** The TV's answer to pairing request [id] ("Zulassen"). */
    fun pair(id: String): String = PAIR_AT + id

    /** What a page key stands for. */
    sealed interface Route {
        /** A destination or a plain subpage ([WIZARD], [PHONE], [SHARE]). */
        data class Page(val key: String) : Route
        data class Setup(val pluginId: String) : Route
        data class Phone(val anchor: String) : Route
        data class PairRequest(val id: String) : Route
    }

    fun parse(key: String): Route = when {
        key.startsWith(SETUP_AT) -> Route.Setup(key.removePrefix(SETUP_AT))
        key.startsWith(PHONE_AT) -> Route.Phone(key.removePrefix(PHONE_AT))
        key.startsWith(PAIR_AT) -> Route.PairRequest(key.removePrefix(PAIR_AT))
        else -> Route.Page(key)
    }
}
