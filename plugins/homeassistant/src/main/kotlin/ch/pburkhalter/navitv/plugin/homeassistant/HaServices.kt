package ch.pburkhalter.navitv.plugin.homeassistant

import org.json.JSONObject

/** One Home Assistant action: `POST /api/services/<domain>/<service>` with [data] (always with `entity_id`). */
internal class ServiceCall(val domain: String, val service: String, val data: JSONObject) {
    val path get() = "/api/services/$domain/$service"
    override fun toString() = "$domain.$service $data"
}

/** Which action switches, dims or sets an entity. Pure; null = the domain has no such action. */
internal object HaServices {
    private val ON_OFF = setOf("light", "switch", "input_boolean", "fan", "media_player", "group", "humidifier", "siren")

    /** On/off. [attrs] (the current attributes) only matter for climate entities without turn_on/turn_off support. */
    fun turn(id: String, on: Boolean, attrs: JSONObject? = null): ServiceCall? {
        val domain = id.substringBefore('.')
        return when (domain) {
            in ON_OFF -> call(id, if (on) "turn_on" else "turn_off")
            "cover" -> call(id, if (on) "open_cover" else "close_cover")
            "climate" -> climate(id, on, attrs)
            "script" -> call(id, if (on) "turn_on" else "turn_off")
            "scene" -> if (on) call(id, "turn_on") else null
            "button", "input_button" -> if (on) call(id, "press") else null
            else -> null
        }
    }

    /** A 0..100 level: brightness (0 = off), cover position (0 = closed), fan speed (0 = off), volume. */
    fun level(id: String, percent: Int): ServiceCall? {
        val p = percent.coerceIn(0, 100)
        return when (id.substringBefore('.')) {
            "light" -> if (p == 0) call(id, "turn_off") else call(id, "turn_on").also { it.data.put("brightness_pct", p) }
            "cover" -> call(id, "set_cover_position").also { it.data.put("position", p) }
            "fan" -> if (p == 0) call(id, "turn_off") else call(id, "set_percentage").also { it.data.put("percentage", p) }
            "media_player" -> call(id, "volume_set").also { it.data.put("volume_level", p / 100.0) }
            else -> null
        }
    }

    /**
     * A chosen scene's call (config `home.scenes`, which an API client may write): only a scene-like [entity] in its
     * natural way, [action] "" or its service ("script.turn_on", "input_boolean.turn_on"). Null = no scene: a door's
     * lock, an alarm or `homeassistant.restart` are never run as one.
     */
    fun scene(action: String, entity: String): ServiceCall? {
        val domain = entity.substringBefore('.', "")
        val services = SCENE_SERVICES[domain] ?: return null
        if (!HaStates.validId(entity)) return null
        val service = if (action.isEmpty()) services[0]
            else action.takeIf { it.substringBefore('.') == domain }?.substringAfter('.')?.takeIf { it in services } ?: return null
        return call(entity, service)
    }

    /** The domains a scene may activate and their services; the first is the natural one. */
    private val SCENE_SERVICES = mapOf(
        "scene" to listOf("turn_on"), "script" to listOf("turn_on"), "automation" to listOf("trigger"),
        "button" to listOf("press"), "input_button" to listOf("press"),
        "input_boolean" to listOf("toggle", "turn_on", "turn_off"), "light" to listOf("toggle", "turn_on", "turn_off"),
        "switch" to listOf("toggle", "turn_on", "turn_off"),
    )

    /**
     * A speaker's actions (owner 2026-11-29): a share link to play (Sonos plays open.spotify.com links through its own
     * Spotify account; the queue is replaced), transport, joining and leaving a group.
     */
    fun playLink(id: String, link: String) = call(id, "play_media").also {
        it.data.put("media_content_id", link).put("media_content_type", "music").put("enqueue", "replace")
    }

    fun transport(id: String, action: ch.pburkhalter.navitv.core.MusicControl) = call(id, when (action) {
        ch.pburkhalter.navitv.core.MusicControl.TOGGLE -> "media_play_pause"
        ch.pburkhalter.navitv.core.MusicControl.PLAY -> "media_play"
        ch.pburkhalter.navitv.core.MusicControl.PAUSE -> "media_pause"
        ch.pburkhalter.navitv.core.MusicControl.NEXT -> "media_next_track"
        ch.pburkhalter.navitv.core.MusicControl.PREVIOUS -> "media_previous_track"
    })

    fun join(leader: String, members: List<String>) = call(leader, "join").also { it.data.put("group_members", org.json.JSONArray(members)) }

    fun unjoin(id: String) = call(id, "unjoin")

    /** A target temperature. */
    fun target(id: String, value: Double): ServiceCall? = when (id.substringBefore('.')) {
        "climate", "water_heater" -> call(id, "set_temperature").also { it.data.put("temperature", value) }
        else -> null
    }

    /**
     * climate.turn_on/turn_off need the entity's TURN_ON/TURN_OFF support (Home Assistant 2024.2+); without it the
     * HVAC mode is set instead: off, or the first of heat_cool, heat, cool, auto the entity offers.
     */
    private fun climate(id: String, on: Boolean, attrs: JSONObject?): ServiceCall {
        val sf = attrs?.optInt("supported_features") ?: 0
        val flag = if (on) HaStates.CLIMATE_TURN_ON else HaStates.CLIMATE_TURN_OFF
        if (attrs == null || sf and flag != 0) return call(id, if (on) "turn_on" else "turn_off")
        val modes = HaStates.modes(attrs)
        val mode = if (on) listOf("heat_cool", "heat", "cool", "auto").firstOrNull { it in modes } else "off".takeIf { it in modes }
        return if (mode == null) call(id, if (on) "turn_on" else "turn_off") else call(id, "set_hvac_mode").also { it.data.put("hvac_mode", mode) }
    }

    private fun call(id: String, service: String) = ServiceCall(id.substringBefore('.'), service, JSONObject().put("entity_id", id))
}
