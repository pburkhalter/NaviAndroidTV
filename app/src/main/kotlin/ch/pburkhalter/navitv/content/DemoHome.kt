package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityInfo
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeControl
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.WeatherCondition
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.HomeScene
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A made-up home for the emulator (config `ui.demo`, like [DemoLibrary]): the design's rooms and devices (pages.json 18,
 * 60, 10/47/48, 61, 62, 30, 56/69/71/73 and the renderings 06/07: Wohnzimmer with Deckenlicht, Stehlampe, Moodlight,
 * Jalousien, Heizung, Fernseher and an unreachable Klimaanlage; Schlafzimmer, Küche and Bad & Flur with 23 devices in
 * all, 7 of them on; four scenes) and a weather (Start's Zuhause card takes it as the home's first). While no scenes
 * are chosen, [sampleScenes] stand in for them. Changes apply to local state and are pushed like Home Assistant pushes
 * them (on another thread, a moment later). Never on by default.
 */
object DemoHome : HomeControl {
    override val id = "demo-home"
    override val name = "Demo"
    override val description get() = t("demo.home.description")

    override fun status() = PluginStatus(true, t("demo.home.description"))

    private class Dev(
        val id: String, val kind: DeviceKind, val name: () -> String, val room: String?, var on: Boolean, var level: Int? = null,
        var target: Double? = null, val current: Double? = null, val detail: (() -> String)? = null, val controls: Set<HomeFeature>,
        val available: Boolean = true, val display: (() -> String)? = null,
    )

    private val light = setOf(HomeFeature.TOGGLE, HomeFeature.LEVEL)
    private val heating = setOf(HomeFeature.TOGGLE, HomeFeature.TARGET)
    private val toggle = setOf(HomeFeature.TOGGLE)
    private val devices = listOf(
        Dev("light.living_room", DeviceKind.LIGHT, { t("demo.home.dev.ceiling") }, "living", true, 75, detail = { t("demo.home.warm_white") }, controls = light),
        Dev("light.floor_lamp", DeviceKind.LIGHT, { t("demo.home.dev.floor_lamp") }, "living", false, 0, detail = { t("demo.home.warm_white") }, controls = light),
        Dev("light.mood_light", DeviceKind.LIGHT, { t("demo.home.dev.moodlight") }, "living", true, 40, detail = { t("demo.home.purple") }, controls = light),
        Dev("cover.jalousie_wohnzimmer", DeviceKind.COVER, { t("demo.home.dev.blinds") }, "living", true, 40, controls = setOf(HomeFeature.TOGGLE, HomeFeature.LEVEL)),
        Dev("climate.living_room", DeviceKind.CLIMATE, { t("demo.home.dev.heating") }, "living", true, target = 21.0, current = 20.0,
            detail = { t("demo.home.heat") }, controls = heating),
        Dev("media_player.fernseher", DeviceKind.MEDIA, { t("demo.home.dev.tv") }, "living", true, controls = toggle),
        Dev("climate.klimaanlage", DeviceKind.CLIMATE, { t("demo.home.dev.air_con") }, "living", false, controls = heating, available = false),
        Dev("light.decke_schlafzimmer", DeviceKind.LIGHT, { t("demo.home.dev.ceiling") }, "bedroom", false, 0, detail = { t("demo.home.warm_white") }, controls = light),
        Dev("light.nachttisch_schlafzimmer", DeviceKind.LIGHT, { t("demo.home.dev.bedside_left") }, "bedroom", false, 0, detail = { t("demo.home.warm_white") }, controls = light),
        Dev("light.nachttisch_rechts", DeviceKind.LIGHT, { t("demo.home.dev.bedside_right") }, "bedroom", false, 0, detail = { t("demo.home.warm_white") }, controls = light),
        Dev("cover.rollladen_schlafzimmer", DeviceKind.COVER, { t("demo.home.dev.shutter") }, "bedroom", false, 0, controls = setOf(HomeFeature.TOGGLE, HomeFeature.LEVEL)),
        Dev("climate.heizung_schlafzimmer", DeviceKind.CLIMATE, { t("demo.home.dev.heating") }, "bedroom", false, target = 19.0, current = 19.0, controls = heating),
        Dev("fan.luftreiniger", DeviceKind.FAN, { t("demo.home.dev.purifier") }, "bedroom", false, controls = toggle),
        Dev("light.decke_kueche", DeviceKind.LIGHT, { t("demo.home.dev.worktop") }, "kitchen", true, 80, detail = { t("demo.home.neutral_white") }, controls = light),
        Dev("light.esstisch", DeviceKind.LIGHT, { t("demo.home.dev.dining") }, "kitchen", true, 60, detail = { t("demo.home.warm_white") }, controls = light),
        Dev("fan.dunstabzug", DeviceKind.FAN, { t("demo.home.dev.hood") }, "kitchen", false, controls = toggle),
        Dev("switch.kaffeemaschine", DeviceKind.SWITCH, { t("demo.home.dev.coffee") }, "kitchen", false, controls = toggle),
        Dev("sensor.spuelmaschine", DeviceKind.OTHER, { t("demo.home.dev.dishwasher") }, "kitchen", true, controls = emptySet(), display = { t("demo.home.minutes_left", 42) }),
        Dev("light.flur", DeviceKind.LIGHT, { t("demo.home.dev.hall") }, "bath", false, 0, detail = { t("demo.home.neutral_white") }, controls = light),
        Dev("light.bad", DeviceKind.LIGHT, { t("demo.home.dev.bath") }, "bath", false, 0, detail = { t("demo.home.neutral_white") }, controls = light),
        Dev("climate.heizung_bad", DeviceKind.CLIMATE, { t("demo.home.dev.bath_heating") }, "bath", false, target = 22.0, current = 22.0, controls = heating),
        Dev("sensor.waschmaschine", DeviceKind.OTHER, { t("demo.home.dev.washer") }, "bath", false, controls = emptySet(), display = { t("demo.home.finished") }),
        Dev("switch.schlafmodus", DeviceKind.SWITCH, { t("demo.home.dev.sleep") }, "bath", false, controls = toggle),
        Dev("weather.forecast_home", DeviceKind.WEATHER, { t("demo.home.dev.weather") }, null, false, controls = emptySet()),
        Dev("binary_sensor.living_room_presence", DeviceKind.SENSOR, { t("demo.home.dev.presence") }, null, true, controls = emptySet()),
    ).associateBy { it.id }

    /** Scenes of the living room with what they set (56, 69, 71, 73). */
    private class DemoScene(val id: String, val name: () -> String, val sets: List<Pair<String, Int>>)

    private val sceneList = listOf(
        DemoScene("scene.entspannen", { t("demo.home.scene.relax") }, listOf("light.living_room" to 40, "light.floor_lamp" to 30)),
        DemoScene("scene.filmabend", { t("demo.home.scene.movie") },
            listOf("light.living_room" to 25, "light.floor_lamp" to 15, "light.mood_light" to 30, "cover.jalousie_wohnzimmer" to 0)),
        DemoScene("scene.guten_morgen", { t("demo.home.scene.morning") }, listOf("light.living_room" to 80, "light.floor_lamp" to 0)),
        DemoScene("scene.alles_aus", { t("demo.home.scene.all_off") }, listOf("light.living_room" to 0, "light.floor_lamp" to 0)),
    )

    /** The scene buttons the demo shows while none are chosen (Navi's defaults until 2026-11-27). */
    val sampleScenes: List<HomeScene> get() = listOf(
        HomeScene("Moodlight", "palette", "script.turn_on", "script.mood_light", false),
        HomeScene(t("defaults.scene.cleaning"), "cleaning_services", "script.turn_on", "script.cleaning_light", false),
        HomeScene(t("defaults.scene.good_night"), "bedtime", "input_boolean.turn_on", "input_boolean.night_mode", true),
        HomeScene(t("defaults.scene.all_off"), "power_settings_new", "script.turn_on", "script.all_off", true),
    )

    private val watchers = CopyOnWriteArrayList<Pair<Set<String>, (EntityState) -> Unit>>()

    override fun rooms(): List<Room> = listOf(
        room("living", t("demo.home.room.living"), "light.living_room", "light.floor_lamp", "light.mood_light", "cover.jalousie_wohnzimmer",
            "climate.living_room", "media_player.fernseher", "climate.klimaanlage"),
        room("bedroom", t("demo.home.room.bedroom"), "light.decke_schlafzimmer", "light.nachttisch_schlafzimmer", "light.nachttisch_rechts",
            "cover.rollladen_schlafzimmer", "climate.heizung_schlafzimmer", "fan.luftreiniger"),
        room("kitchen", t("demo.home.room.kitchen"), "light.decke_kueche", "light.esstisch", "fan.dunstabzug", "switch.kaffeemaschine", "sensor.spuelmaschine"),
        room("bath", t("demo.home.room.bath"), "light.flur", "light.bad", "climate.heizung_bad", "sensor.waschmaschine", "switch.schlafmodus"),
    )

    private fun room(id: String, name: String, vararg ids: String) = Room(id, name, ids.toList(), ids.associateWith { devices.getValue(it).kind })

    @Synchronized
    override fun states(ids: List<String>): Map<String, EntityState> = ids.mapNotNull { devices[it]?.let(::state) }.associateBy { it.id }

    private fun state(d: Dev): EntityState {
        val k = d.kind
        val climate = k == DeviceKind.CLIMATE
        val pct = { v: Int -> t("format.percent", v) }
        val display = d.display?.invoke() ?: when (k) {
            DeviceKind.WEATHER -> t("demo.home.weather_display")
            DeviceKind.SENSOR -> t("demo.home.occupied")
            DeviceKind.CLIMATE -> if (d.on) HomeText.temperature(d.current ?: 0.0, "°C") else t("common.off")
            DeviceKind.COVER -> pct(d.level ?: 0)
            else -> if (!d.on) t("common.off") else d.level?.let(pct) ?: t("common.on")
        }
        return EntityState(
            id = d.id, display = display, active = d.on && k != DeviceKind.WEATHER, available = d.available,
            value = if (k == DeviceKind.WEATHER) "12°" else null, icon = if (k == DeviceKind.WEATHER) "partly_cloudy_day" else null,
            name = d.name(), level = d.level, target = d.target, current = d.current,
            min = if (climate) 16.0 else null, max = if (climate) 28.0 else null,
            step = if (climate) 0.5 else null, unit = if (climate) "°C" else null,
            detail = d.detail?.takeIf { d.on }?.invoke() ?: if (k == DeviceKind.COVER) t("demo.home.position") else null,
            controls = d.controls, kind = k, weather = if (k == DeviceKind.WEATHER) WeatherCondition.PARTLY_CLOUDY else null,
            weatherText = if (k == DeviceKind.WEATHER) t("demo.home.weather_text") else null,
        )
    }

    override fun watch(ids: List<String>, onChange: (EntityState) -> Unit): AutoCloseable {
        val w = ids.toSet() to onChange
        watchers += w
        // Like Home Assistant's subscription: the full states first, on another thread.
        val first = states(ids)
        Bg.io.execute { first.values.forEach(onChange) }
        return AutoCloseable { watchers.remove(w) }
    }

    /** Pushes [ids]' new states a moment later (a real home takes about as long). */
    private fun push(ids: Collection<String>) {
        val list = states(ids.toList())
        Bg.main.postDelayed({ Bg.io.execute { for (s in list.values) for ((w, cb) in watchers) if (s.id in w) cb(s) } }, 150)
    }

    @Synchronized
    override fun turn(id: String, on: Boolean) {
        val d = devices[id] ?: return
        d.on = on
        when (d.kind) {
            DeviceKind.LIGHT -> if (on && (d.level ?: 0) == 0) d.level = 60 else if (!on) d.level = 0
            DeviceKind.COVER -> d.level = if (on) 100 else 0
            else -> {}
        }
        push(listOf(id))
    }

    @Synchronized
    override fun setLevel(id: String, percent: Int) {
        val d = devices[id] ?: return
        d.level = percent.coerceIn(0, 100)
        d.on = percent > 0
        push(listOf(id))
    }

    @Synchronized
    override fun setTarget(id: String, value: Double) {
        val d = devices[id] ?: return
        d.target = value
        push(listOf(id))
    }

    override fun canActivate(id: String) = devices[id]?.controls?.contains(HomeFeature.TOGGLE) == true || sceneList.any { it.id == id }

    @Synchronized
    override fun activate(id: String) {
        val sc = sceneList.firstOrNull { it.id == id }
        if (sc != null) {
            for ((dev, lvl) in sc.sets) devices[dev]?.let { it.level = lvl; it.on = lvl > 0 }
            push(sc.sets.map { it.first })
            return
        }
        val d = devices[id] ?: return
        turn(id, !d.on)
    }

    /** Any action: scenes and scripts of the default config only say they ran (nothing to set here). */
    override fun runScene(action: String, target: String) {
        if (target in devices || sceneList.any { it.id == target }) activate(target)
    }

    /** The living room's scenes, with their room and what they set (like Home Assistant's scenes). */
    override fun scenes(roomId: String?): List<EntityInfo> =
        sceneList.map { EntityInfo(it.id, it.name(), "living", it.sets.map { s -> s.first }, DeviceKind.SCENE) }

    /** Devices and scenes for the phone page's picker (Home Assistant lists its scenes there too). */
    override fun entities(): List<EntityInfo> = devices.values.map { EntityInfo(it.id, it.name(), kind = it.kind) } + scenes(null)

    override fun fallbackName(id: String): String = devices[id]?.name?.invoke() ?: sceneList.firstOrNull { it.id == id }?.name?.invoke() ?: id
}
