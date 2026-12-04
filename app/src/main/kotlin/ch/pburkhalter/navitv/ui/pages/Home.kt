package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.stack.StackScreen

/**
 * Zuhause (docs/design.md → Zuhause; approved renderings 06 Übersicht with favourites, 07 Alle Geräte, 08 a
 * favourite set; design 60 a room's devices, 10/41/47/48/77/78 light, 61/79 blinds, 62/80 heating, 30 scenes,
 * 56/69/71/73 a scene, 57/70/72/74 its confirmation, 20 no connection): a stack of views over [HomeRepo]. Each view
 * watches the entities it shows while it is on top (Home Assistant pushes, nothing polls) and closes the watch when it
 * is covered or the page is hidden. Changes are optimistic; the pushed state corrects them.
 */
/** What Start's live card asks of Zuhause, whatever the design builds it as (Klar's [HomeScreen], Fokus's own). */
interface HomeEntry {
    /** A favourite's control page (a scene's page) over Zuhause's first view. */
    fun openFavorite(id: String)
    /** The favourites page over Zuhause's first view („Favoriten wählen ›“). */
    fun openFavorites()
}

class HomeScreen(act: PageActivity, th: Theme) : StackScreen(act, th), HomeEntry {
    override val key = "home"
    private val home = HomePage(this)

    init { begin(home) }

    /** Built ahead (idle after start): the rooms are asked now (no watch until the page shows). */
    override fun prepare() = home.load(force = false)

    /** Start's live card: a favourite's control page (a scene's page) over Zuhause's first view; Back returns to it. */
    override fun openFavorite(id: String) {
        popToFirst()
        home.openFavorite(id)
    }

    /** Start's live card without favourites („Favoriten wählen ›“): the favourites page over Zuhause's first view. */
    override fun openFavorites() {
        popToFirst()
        home.openEdit()
    }

    /** The first view's Alle Geräte with its first row focused (the edit page without favourites). */
    fun showAllDevices() {
        popToFirst()
        home.showAll()
    }

    /** The API's view: "overview" (Übersicht) or "all" (Alle Geräte). */
    override fun showView(view: String): Boolean {
        when (view) {
            "all" -> showAllDevices()
            "overview" -> { popToFirst(); home.showOverview() }
            else -> return false
        }
        return true
    }
}

/**
 * The art of a room's views: the design's bedroom or kitchen picture by the room's name, else the page's (living room).
 * Matched by whole words: a word that starts with a room word ("Schlafzimmer", "Esszimmer", "Kinderzimmer") or ends with
 * one ("Wohnküche", "Elternschlafzimmer"); never inside a word ("Fitness", "Tessa" are no kitchen).
 */
internal fun roomArt(th: Theme, name: String?): String? {
    val words = name.orEmpty().lowercase().split(NON_LETTERS).filter { it.isNotEmpty() }
    fun any(starts: List<String>, ends: List<String>) = words.any { w -> starts.any { w.startsWith(it) } || ends.any { w.endsWith(it) } }
    val art = when {
        any(listOf("schlaf", "bed", "kinder", "gäste", "gaeste", "guest"), listOf("schlafzimmer", "bedroom")) -> "bedroom"
        any(listOf("küche", "kueche", "kitchen", "ess", "dining"), listOf("küche", "kueche", "kitchen")) -> "kitchen"
        else -> null
    }
    return art?.takeIf { it in th.art } ?: th.pages["home"]
}

private val NON_LETTERS = Regex("[^\\p{L}]+")
