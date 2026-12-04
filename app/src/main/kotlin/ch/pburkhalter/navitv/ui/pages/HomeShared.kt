package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.HomeBoard
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.HomeText
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme

/** A device in no room (a favourite set elsewhere): its control page's title says "Ganzes Haus". */
internal fun wholeHome(id: String): Room =
    Room("", t("home.whole_home"), listOf(id), mapOf(id to (HomeRepo.state(id)?.kind ?: DeviceKind.OTHER)))

/** A device's value on a tile or row: "75 %", "21 °C", "Aus", "Zu" (closed blinds, 07), "Offline" while unreachable. */
internal fun deviceValue(s: EntityState?): String = when {
    s != null && !s.available -> t("home.offline")
    s?.kind == DeviceKind.COVER && s.level == 0 -> t("home.shut")
    else -> HomeText.value(s)
}

/** Whether the value reads bold ink (on, a position, an appliance's state) or regular muted ("Aus", "Offline"). */
internal fun strongValue(s: EntityState?): Boolean =
    s != null && s.available && (HomeBoard.isOn(s) || s.kind == DeviceKind.COVER || HomeFeature.TOGGLE !in s.controls)

/**
 * Binds favourite tiles (Zuhause's Übersicht and its edit page): a device by its state ([HomeRepo], pushed) and its
 * room ("Wohnzimmer · Warmweiss"), a scene by [scene] (a chosen one by its label, else one the home has, asked once per
 * id; when found, `again` binds anew).
 */
internal class FavoriteBinder(private val act: PageActivity, private val th: Theme) {
    var rooms: List<Room> = emptyList()
    private val scenes = HashMap<String, HomeRepo.Scene>()
    private val asked = HashSet<String>()

    /**
     * The scene behind favourite [id]: a chosen one (config `home.scenes`, whatever state its entity has: a switch used
     * as „Gute Nacht“), one [HomeRepo.scene] found, or an entity of a scene's kind; null for a device (or not known yet).
     */
    fun scene(id: String): HomeRepo.Scene? = scenes[id] ?: HomeRepo.chosenScene(act, id)
        ?: HomeRepo.state(id)?.takeIf { it.kind == DeviceKind.SCENE || it.kind == DeviceKind.SCRIPT }?.let { HomeRepo.Scene(id, HomeRepo.name(id)) }

    fun bind(tile: FavoriteTile, id: String, again: () -> Unit) {
        val s = HomeRepo.state(id)
        val room = rooms.firstOrNull { id in it.entityIds }
        val sc = scene(id)
        if (sc != null) {
            val n = sc.members.size
            val line = when (n) { 0 -> t("home.scene"); 1 -> t("home.scene_devices_one", n); else -> t("home.scene_devices", n) }
            tile.bind(R.drawable.ic_home_scene, inkAlpha(th, 0x14), false, sc.name, line, line, "", false, -1, scene = true)
            return
        }
        // No state and in no room: perhaps a scene (the home's or a chosen one); asked once.
        if (s == null && room == null && asked.add(id)) HomeRepo.scene(act, id) { f -> if (f != null) { scenes[id] = f; Bg.main.post(again) } }
        val kind = s?.kind ?: room?.kind(id) ?: DeviceKind.OTHER
        val level = s?.takeIf { it.available && HomeFeature.LEVEL in it.controls }?.level?.let { if (s.active || kind == DeviceKind.COVER) it else 0 } ?: -1
        val where = room?.name ?: t("home.whole_home")
        val line = listOfNotNull(where, detail(s)).joinToString(" · ")
        tile.bind(homeIcon(kind), discFill(th, s, 0x14), HomeBoard.isOn(s), HomeRepo.name(id), line, where, deviceValue(s), strongValue(s), level, scene = false)
    }

    /** No favourites yet: one tile that leads to the favourites page (every device and scene from there). */
    fun placeholder(tile: FavoriteTile) {
        val line = t("home.fav_choose_line")
        tile.bind(R.drawable.ic_home_star_outline, inkAlpha(th, 0x14), false, t("home.fav_choose"), line, line, "", false, -1, scene = false)
    }

    /** The state after the room: a light's colour, "Heizen", whether the blinds are open ("offen"). */
    private fun detail(s: EntityState?): String? {
        if (s == null || !s.available) return null
        return when (s.kind) {
            DeviceKind.COVER -> (if ((s.level ?: if (s.active) 100 else 0) > 0) t("home.state.open") else t("home.state.closed")).lowercase(I18n.locale)
            DeviceKind.LIGHT, DeviceKind.CLIMATE, DeviceKind.MEDIA -> s.detail?.takeIf { s.active }
            else -> null
        }
    }
}

/** „1 Szene“, „4 Szenen“. */
internal fun nScenes(n: Int) = if (n == 1) t("home.n_scenes_one", n) else t("home.n_scenes", n)

/** Einstellungen at "Dienste & Zugänge" (a page whose service has no plugin at all). */
internal fun openServices(act: PageActivity) = openSettings(act, "services")

/** Einstellungen with category [id] ([ch.pburkhalter.navitv.settings.SettingsModel.IDS]) open. */
internal fun openSettings(act: PageActivity, id: String) {
    act.navigate("settings")
    act.current?.showSection(id)
}
