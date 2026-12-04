package ch.pburkhalter.navitv.api.setup

import android.content.Context
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.HomeScene

/** The phone page's Zuhause and wake saves (config written on the main thread, as everywhere). */
internal object SetupSaves {
    /**
     * New scenes get the natural action (the home plugin's [ch.pburkhalter.navitv.core.HomeControl.runScene] with ""), so
     * nothing here knows a home's service names; scenes already chosen keep what they had (also an action another plugin
     * version wrote). Start's weather as chosen (a form without the field keeps it).
     */
    fun home(app: Context, form: List<Pair<String, String>>) {
        val cfg = Config.get(app)
        val known = try { HomeRepo.entitiesBlocking()?.associateBy { it.id } } catch (e: Exception) { null } ?: emptyMap()
        val wantScenes = form.filter { it.first == "scene" }.map { it.second }.take(5)
        val oldScenes = cfg.homeScenes.associateBy { it.entity }
        // Keep the order of what was there, new ones at the end.
        val scenes = cfg.homeScenes.filter { it.entity in wantScenes } +
            wantScenes.filter { it !in oldScenes }.map { e -> HomeScene((known[e]?.name ?: e).take(22), "auto_awesome", "", e, false) }
        val weather = form.lastOrNull { it.first == "weather" }?.second?.trim()
        // The favourites in the order the page sent them (a form without the section keeps them).
        val favs = if (form.any { it.first == "favs" }) HomeFavorites.normalize(form.filter { it.first == "fav" }.map { it.second }) else null
        Bg.onMain {
            cfg.setHomeScenes(scenes)
            if (weather != null && weather != cfg.homeWeather) cfg.homeWeather = weather
            if (favs != null && favs != cfg.homeFavorites) cfg.homeFavorites = favs
        }
    }

    /** The wake devices the page sent (`wake.<source id>`); sources it does not name keep theirs. */
    fun wake(app: Context, form: Map<String, String>) {
        val cfg = Config.get(app)
        val wakes = form.filterKeys { it.startsWith("wake.") }.mapKeys { it.key.removePrefix("wake.") }
        Bg.onMain {
            val next = cfg.sources.map { s -> wakes[s.id]?.let { s.copy(wake = it.trim()) } ?: s }
            if (next != cfg.sources) cfg.setSources(next)
        }
    }
}
