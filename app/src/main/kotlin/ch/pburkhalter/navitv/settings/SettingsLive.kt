package ch.pburkhalter.navitv.settings

/**
 * A category's rows changed by themselves (an update found or installed, update/Updater): the settings page that shows
 * it builds its rows again. Main thread; a page listens while it shows.
 */
object SettingsLive {
    private val listeners = ArrayList<Pair<Any, (String) -> Unit>>(2)

    fun listen(owner: Any, cb: (category: String) -> Unit) { unlisten(owner); listeners += owner to cb }

    fun unlisten(owner: Any) { listeners.removeAll { it.first === owner } }

    fun changed(category: String) { for (l in listeners.toList()) l.second(category) }
}
