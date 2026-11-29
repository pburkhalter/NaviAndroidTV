package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.WeatherCondition
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.net.strings
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import kotlin.math.roundToInt

/** An entity's state as Home Assistant keeps it: the state string and its attributes (mutable, diffs apply to it). */
internal class RawState(var state: String, val attrs: JSONObject) {
    companion object {
        /** From a full state object (REST `/api/states/<id>`). */
        fun of(full: JSONObject) = RawState(full.str("state") ?: "", full.optJSONObject("attributes") ?: JSONObject())
    }
}

internal fun JSONObject.num(key: String): Double? = if (isNull(key)) null else optDouble(key, Double.NaN).takeIf { !it.isNaN() }

/**
 * Home Assistant state → the launcher's [EntityState]: tile text, level, climate values, a short detail and the
 * controls that fit (by domain and `supported_features`). Pure, no I/O.
 */
internal object HaStates {
    private val ACTIVE = setOf("on", "heat", "cool", "heat_cool", "auto", "dry", "fan_only", "playing")

    /** Domains whose state is a timestamp or "unknown" by nature (one-shots): only "unavailable" means unavailable. */
    private val ONE_SHOT = setOf("scene", "script", "button", "input_button")

    // supported_features bits (homeassistant/components/<domain>/const.py)
    private const val COVER_OPEN = 1
    private const val COVER_CLOSE = 2
    private const val COVER_SET_POSITION = 4
    private const val FAN_SET_SPEED = 1
    private const val CLIMATE_TARGET_TEMPERATURE = 1
    const val CLIMATE_TURN_OFF = 128
    const val CLIMATE_TURN_ON = 256
    private const val MEDIA_VOLUME_SET = 4
    private const val MEDIA_TURN_ON = 128
    private const val MEDIA_TURN_OFF = 256

    /**
     * Maps [raw] of [id]. [membersOn]: how many members of a light group are on (null = not a group); [unit] the
     * home's temperature unit; [area] the name of the entity's room, cut from the front of its name
     * ("Wohnzimmer Deckenlicht" → "Deckenlicht").
     */
    fun map(id: String, raw: RawState, membersOn: Int? = null, unit: String = "°C", area: String? = null, base: String = ""): EntityState {
        val domain = id.substringBefore('.')
        val state = raw.state
        val a = raw.attrs
        val available = if (domain in ONE_SHOT) state != "unavailable" else state != "unavailable" && state != "unknown"
        val controls = controls(domain, a)
        val climate = domain == "climate"
        val temp = when (domain) { "weather" -> a.num("temperature"); "climate" -> a.num("current_temperature"); else -> null }
        return EntityState(
            id = id,
            display = display(domain, state, a, membersOn, unit, available),
            active = available && when (domain) {
                "binary_sensor" -> false
                "cover" -> state == "open" || state == "opening"
                else -> state in ACTIVE
            },
            available = available,
            value = temp?.let { String.format(I18n.locale, "%.0f°", it) },
            icon = if (domain == "weather") weatherIcon(state) else null,
            name = a.str("friendly_name")?.let { n -> area?.let { stripPrefix(n, it) } ?: n },
            level = if (available) level(domain, state, a, controls) else null,
            target = if (climate) a.num("temperature") else null,
            current = if (climate) a.num("current_temperature") else null,
            min = if (climate) a.num("min_temp") else null,
            max = if (climate) a.num("max_temp") else null,
            step = if (climate) a.num("target_temp_step") ?: if (unit == "°F") 1.0 else 0.5 else null,
            unit = if (climate) unit else null,
            detail = if (available) detail(domain, state, a, controls) else null,
            controls = controls,
            kind = kind(id),
            weather = if (domain == "weather" && available) condition(state) else null,
            weatherNight = domain == "weather" && state == "clear-night",
            weatherText = if (domain == "weather" && available) weather(state) else null,
            media = if (domain == "media_player" && available) media(state, a, base) else null,
        )
    }

    /**
     * A media player's media (owner 2026-11-29: the Musik page's speakers): its track, the picture (Home Assistant's
     * proxy address with its own access token, made absolute with [base]), the position, the speakers it plays with
     * (`group_members`: Sonos, the leader first).
     */
    fun media(state: String, a: JSONObject, base: String): ch.pburkhalter.navitv.core.SpeakerMedia {
        val pic = a.str("entity_picture")?.let { if (it.startsWith("/")) base + it else it }?.takeIf { it.startsWith("http") }
        val grouped = a.optJSONArray("group_members")?.strings().orEmpty()
        return ch.pburkhalter.navitv.core.SpeakerMedia(
            playing = state == "playing",
            title = a.str("media_title"),
            artist = a.str("media_artist"),
            album = a.str("media_album_name"),
            image = pic,
            positionMs = ((a.num("media_position") ?: 0.0) * 1000).toLong(),
            durationMs = ((a.num("media_duration") ?: 0.0) * 1000).toLong(),
            at = ch.pburkhalter.navitv.core.net.isoMillis(a.str("media_position_updated_at")) ?: 0L,
            grouped = if (grouped.size > 1) grouped else emptyList(),
        )
    }

    /** The integrations of the speakers: Sonos (Spotify through its own account) and Home Assistant's groups. */
    const val SONOS_PLATFORM = "sonos"
    const val GROUP_PLATFORM = "group"

    /**
     * The speakers of [players] (the registries' media players, in room order): the Sonos ones named as their device,
     * then the groups (their states in [raws]) whose members are all Sonos, named as the group. Anything else (a TV, a
     * voice satellite, the HomePod) is none.
     */
    fun speakers(players: List<HaRegistry.Player>, raws: Map<String, RawState>, fallback: (String) -> String): List<ch.pburkhalter.navitv.core.Speaker> {
        val sonos = players.filter { it.platform == SONOS_PLATFORM }
        val ids = sonos.map { it.id }.toSet()
        val out = ArrayList<ch.pburkhalter.navitv.core.Speaker>()
        for (p in sonos) out += ch.pburkhalter.navitv.core.Speaker(p.id, p.device ?: fallback(p.id))
        for (g in players.filter { it.platform == GROUP_PLATFORM }) {
            val raw = raws[g.id] ?: continue
            val members = playerMembers(g.id, raw)
            if (members.size < 2 || !members.all { it in ids }) continue
            out += ch.pburkhalter.navitv.core.Speaker(g.id, raw.attrs.str("friendly_name") ?: fallback(g.id), group = true, members = members)
        }
        return out
    }

    /** A media player group's speakers (its `entity_id` attribute). */
    fun playerMembers(id: String, raw: RawState?): List<String> {
        if (raw == null || !id.startsWith("media_player.")) return emptyList()
        return raw.attrs.optJSONArray("entity_id")?.strings()?.filter { it != id }.orEmpty()
    }

    /** What the entity [id] is, by its domain (the launcher never parses entity ids). */
    fun kind(id: String): DeviceKind = when (id.substringBefore('.')) {
        "light" -> DeviceKind.LIGHT
        "cover" -> DeviceKind.COVER
        "climate", "water_heater" -> DeviceKind.CLIMATE
        "fan" -> DeviceKind.FAN
        "media_player" -> DeviceKind.MEDIA
        "switch", "input_boolean", "group", "humidifier", "siren" -> DeviceKind.SWITCH
        "sensor", "binary_sensor" -> DeviceKind.SENSOR
        "weather" -> DeviceKind.WEATHER
        "scene" -> DeviceKind.SCENE
        "script" -> DeviceKind.SCRIPT
        "button", "input_button" -> DeviceKind.BUTTON
        else -> DeviceKind.OTHER
    }

    /** The members of a light group (its `entity_id` attribute), else empty. */
    fun groupMembers(id: String, raw: RawState?): List<String> {
        if (raw == null || !id.startsWith("light.")) return emptyList()
        return raw.attrs.optJSONArray("entity_id")?.strings()?.filter { it != id }.orEmpty()
    }

    /**
     * What a scene sets: its `entity_id` attribute (scenes of Home Assistant itself list it; integration scenes such as
     * Hue's do not). Empty for anything else (a script's steps are not in its state).
     */
    fun sceneMembers(id: String, raw: RawState?): List<String> {
        if (raw == null || !id.startsWith("scene.")) return emptyList()
        return raw.attrs.optJSONArray("entity_id")?.strings().orEmpty()
    }

    /** Light groups that are on: how many members are on ("3 an"), counted in [raws]; null otherwise. */
    fun membersOn(id: String, raw: RawState, raws: Map<String, RawState>): Int? {
        if (raw.state != "on") return null
        val members = groupMembers(id, raw)
        if (members.isEmpty()) return null
        return members.count { raws[it]?.state == "on" }
    }

    fun controls(domain: String, a: JSONObject): Set<HomeFeature> {
        val sf = a.optInt("supported_features")
        val out = LinkedHashSet<HomeFeature>(4)
        when (domain) {
            "light" -> {
                out += HomeFeature.TOGGLE
                if (dimmable(a)) out += HomeFeature.LEVEL
            }
            "switch", "input_boolean", "group" -> out += HomeFeature.TOGGLE
            // Fans: older integrations do not set TURN_ON/TURN_OFF, but on/off always works through fan.turn_on/off.
            "fan" -> {
                out += HomeFeature.TOGGLE
                if (sf and FAN_SET_SPEED != 0) out += HomeFeature.LEVEL
            }
            "cover" -> {
                if (sf and (COVER_OPEN or COVER_CLOSE) != 0) out += HomeFeature.TOGGLE
                if (sf and COVER_SET_POSITION != 0) out += HomeFeature.LEVEL
            }
            "climate" -> {
                if (sf and (CLIMATE_TURN_ON or CLIMATE_TURN_OFF) != 0 || "off" in modes(a)) out += HomeFeature.TOGGLE
                if (sf and CLIMATE_TARGET_TEMPERATURE != 0) out += HomeFeature.TARGET
            }
            "media_player" -> {
                if (sf and (MEDIA_TURN_ON or MEDIA_TURN_OFF) != 0) out += HomeFeature.TOGGLE
                if (sf and MEDIA_VOLUME_SET != 0) out += HomeFeature.LEVEL
            }
            "scene", "script", "button", "input_button" -> out += HomeFeature.ACTIVATE
        }
        return out
    }

    fun modes(a: JSONObject): List<String> = a.optJSONArray("hvac_modes")?.strings().orEmpty()

    /** A light that can dim: any colour mode other than on/off (the attribute is there whether on or off). */
    private fun dimmable(a: JSONObject): Boolean {
        val modes = a.optJSONArray("supported_color_modes")?.strings()
        return if (modes == null) !a.isNull("brightness") else modes.any { it != "onoff" && it != "unknown" }
    }

    private fun level(domain: String, state: String, a: JSONObject, controls: Set<HomeFeature>): Int? {
        if (HomeFeature.LEVEL !in controls) return null
        return when (domain) {
            "light" -> if (state != "on") 0 else a.num("brightness")?.let { pct(it) }
            "cover" -> a.num("current_position")?.roundToInt()?.coerceIn(0, 100)
            "fan" -> if (state != "on") 0 else a.num("percentage")?.roundToInt()?.coerceIn(0, 100)
            "media_player" -> a.num("volume_level")?.let { (it * 100).roundToInt().coerceIn(0, 100) }
            else -> null
        }
    }

    /** brightness 0..255 → percent, rounded like Home Assistant's brightness_pct. */
    private fun pct(brightness: Double) = (brightness * 100 / 255).roundToInt().coerceIn(0, 100)

    private fun detail(domain: String, state: String, a: JSONObject, controls: Set<HomeFeature>): String? = when (domain) {
        "light" -> if (state != "on") null else when (a.str("color_mode")) {
            "color_temp" -> kelvin(a)?.let { k ->
                when {
                    k < 3500 -> t("homeassistant.detail.warm_white")
                    k < 5000 -> t("homeassistant.detail.neutral_white")
                    else -> t("homeassistant.detail.cool_white")
                }
            }
            "hs", "xy", "rgb", "rgbw", "rgbww" -> t("homeassistant.detail.colour")
            else -> null
        }
        "cover" -> if (HomeFeature.LEVEL in controls) t("homeassistant.detail.position") else null
        "climate" -> hvac(state)
        "media_player" -> if (state == "playing" || state == "paused") a.str("media_title") else null
        else -> null
    }

    /** Colour temperature in Kelvin (older Home Assistant reports mireds only). */
    private fun kelvin(a: JSONObject): Double? = a.num("color_temp_kelvin") ?: a.num("color_temp")?.takeIf { it > 0 }?.let { 1_000_000 / it }

    private fun hvac(mode: String): String? = when (mode) {
        "heat" -> t("homeassistant.hvac.heat"); "cool" -> t("homeassistant.hvac.cool")
        "heat_cool" -> t("homeassistant.hvac.heat_cool"); "auto" -> t("homeassistant.hvac.auto")
        "dry" -> t("homeassistant.hvac.dry"); "fan_only" -> t("homeassistant.hvac.fan_only")
        "off" -> t("homeassistant.hvac.off")
        else -> null
    }

    private fun display(domain: String, state: String, a: JSONObject, membersOn: Int?, unit: String, available: Boolean): String {
        if (!available) return t("homeassistant.state.unavailable")
        val on = t("homeassistant.state.on")
        val off = t("homeassistant.state.off")
        return when (domain) {
            "light" -> when {
                state != "on" -> off
                membersOn != null && membersOn > 0 -> t("homeassistant.state.members_on", membersOn)
                else -> a.num("brightness")?.let { t("format.percent", pct(it)) } ?: on
            }
            "switch", "input_boolean", "group" -> if (state == "on") on else off
            "fan" -> when {
                state != "on" -> off
                else -> a.num("percentage")?.let { t("format.percent", it.roundToInt()) } ?: on
            }
            "cover" -> a.num("current_position")?.let { t("format.percent", it.roundToInt()) } ?: when (state) {
                "open" -> t("homeassistant.state.open"); "closed" -> t("homeassistant.state.closed")
                "opening" -> t("homeassistant.state.opening"); "closing" -> t("homeassistant.state.closing")
                else -> state
            }
            "climate" -> {
                val temp = a.num("current_temperature")
                val text = if (temp == null) "" else String.format(I18n.locale, "%.1f %s", temp, unit)
                if (state == "off") listOf(text, off).filter { it.isNotEmpty() }.joinToString(" · ") else text.ifEmpty { hvac(state) ?: state }
            }
            "weather" -> {
                val temp = a.num("temperature")
                val u = a.str("temperature_unit") ?: "°C"
                listOf(if (temp == null) "" else String.format(I18n.locale, "%.0f %s", temp, u), weather(state)).filter { it.isNotEmpty() }.joinToString(" · ")
            }
            "binary_sensor" -> if (state == "on") t("homeassistant.state.occupied") else t("homeassistant.state.clear")
            "sensor" -> "$state ${a.str("unit_of_measurement").orEmpty()}".trim()
            "media_player" -> when (state) {
                "playing" -> t("homeassistant.state.playing"); "paused" -> t("homeassistant.state.paused")
                "off", "standby" -> off
                else -> on
            }
            "script" -> if (state == "on") t("homeassistant.state.running") else ""
            "scene", "button", "input_button" -> ""
            else -> state
        }
    }

    /** A Material Symbols name for a weather condition (the launcher has these icons). */
    private fun weatherIcon(c: String) = when (c) {
        "sunny" -> "sunny"; "clear-night" -> "clear_night"; "partlycloudy" -> "partly_cloudy_day"; "cloudy" -> "cloud"
        "rainy", "pouring" -> "rainy"; "snowy", "snowy-rainy", "hail" -> "weather_snowy"; "fog" -> "foggy"
        "lightning", "lightning-rainy" -> "thunderstorm"; "windy", "windy-variant" -> "air"
        else -> null
    }

    /** Home Assistant's weather state as the launcher's neutral condition (Start's weather picture). */
    fun condition(c: String): WeatherCondition = when (c) {
        "sunny", "clear-night" -> WeatherCondition.CLEAR
        "partlycloudy", "windy" -> WeatherCondition.PARTLY_CLOUDY
        "fog" -> WeatherCondition.FOG
        "rainy", "pouring" -> WeatherCondition.RAIN
        "snowy-rainy", "hail" -> WeatherCondition.SLEET
        "snowy" -> WeatherCondition.SNOW
        "lightning", "lightning-rainy" -> WeatherCondition.THUNDER
        // cloudy, windy-variant, exceptional and anything new
        else -> WeatherCondition.CLOUDY
    }

    private fun weather(c: String) = when (c) {
        "sunny" -> t("homeassistant.weather.sunny"); "clear-night" -> t("homeassistant.weather.clear_night")
        "partlycloudy" -> t("homeassistant.weather.partly_cloudy"); "cloudy" -> t("homeassistant.weather.cloudy")
        "rainy" -> t("homeassistant.weather.rainy"); "pouring" -> t("homeassistant.weather.pouring")
        "snowy" -> t("homeassistant.weather.snowy"); "snowy-rainy" -> t("homeassistant.weather.snowy_rainy")
        "fog" -> t("homeassistant.weather.fog"); "hail" -> t("homeassistant.weather.hail")
        "lightning", "lightning-rainy" -> t("homeassistant.weather.lightning"); "windy", "windy-variant" -> t("homeassistant.weather.windy")
        else -> c
    }

    /**
     * [name] without the room name in front, like Home Assistant's area cards ("Wohnzimmer Deckenlicht",
     * "Wohnzimmer: Deckenlicht" → "Deckenlicht"); unchanged when nothing would remain.
     */
    fun stripPrefix(name: String, prefix: String): String {
        if (prefix.isEmpty() || name.length <= prefix.length || !name.startsWith(prefix, ignoreCase = true)) return name
        if (name[prefix.length] !in SEPARATORS) return name
        val rest = name.substring(prefix.length).trimStart { it in SEPARATORS }
        if (rest.isEmpty()) return name
        return if (rest[0].isLowerCase()) rest[0].uppercaseChar() + rest.substring(1) else rest
    }

    private const val SEPARATORS = " :-_|·"

    /** Home Assistant's valid_entity_id (core.py); one malformed id would make it refuse a whole subscription. */
    private val ENTITY_ID = Regex("^(?!.+__)(?!_)[\\da-z_]+(?<!_)\\.(?!_)[\\da-z_]+(?<!_)$")

    fun validId(id: String) = ENTITY_ID.matches(id)

    /** Whether the launcher would show [a] and [b] the same (no need to push [b]). */
    fun same(a: EntityState?, b: EntityState): Boolean = a == b
}
