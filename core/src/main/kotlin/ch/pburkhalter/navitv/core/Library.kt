package ch.pburkhalter.navitv.core

// Models of the music library ([MusicService.albums] …) and of the home's rooms ([HomeControl.rooms]).
// UI-free: the pages decide how they look (docs/design.md → Layers).

enum class MusicKind { TRACK, ALBUM, ARTIST, PLAYLIST, STATION }

/** What a music service offers beyond playback; the Music page shows a tab only when some service has it. */
enum class MusicFeature { ALBUMS, ARTISTS, PLAYLISTS, STATIONS, QUEUE, SEEK, SHUFFLE }

/** A transport control of [MusicService.control]; [id] its name in the API and on Start's card ("toggle", "next" …). */
enum class MusicControl(val id: String) {
    TOGGLE("toggle"), PLAY("play"), PAUSE("pause"), NEXT("next"), PREVIOUS("previous");

    companion object {
        /** The control called [id], or null. */
        fun of(id: String?): MusicControl? = entries.firstOrNull { it.id == id }
    }
}

class ArtistPage(
    val artist: MusicItem,
    val topTracks: List<MusicItem> = emptyList(),
    val albums: List<MusicItem> = emptyList(),
    val related: List<MusicItem> = emptyList(),
)

/**
 * A room of the home (Home Assistant area) and its entities in the home's order; [kinds] what each of them is, so a
 * page can pick the room's lights before any state arrived.
 */
class Room(val id: String, val name: String, val entityIds: List<String>, val kinds: Map<String, DeviceKind> = emptyMap()) {
    fun kind(entityId: String): DeviceKind = kinds[entityId] ?: DeviceKind.OTHER
}

/**
 * What a device of the home is, mapped by the home plugin (Home Assistant: from the entity's domain): the launcher
 * picks its words, icon, value and control page by it and never parses ids.
 */
enum class DeviceKind { LIGHT, COVER, CLIMATE, FAN, MEDIA, SWITCH, SENSOR, WEATHER, SCENE, SCRIPT, BUTTON, OTHER }

/**
 * A weather entity's condition, plugin-neutral: the home plugin maps its own states to these (Home Assistant: sunny →
 * CLEAR, rainy → RAIN …), the launcher picks Start's weather picture by it ([id], with day or night: `day-clear`).
 */
enum class WeatherCondition(val id: String) {
    CLEAR("clear"), PARTLY_CLOUDY("partly-cloudy"), CLOUDY("cloudy"), FOG("fog"), RAIN("rain"), SLEET("sleet"),
    SNOW("snow"), THUNDER("thunder"),
}

/**
 * What an entity can do, so the launcher picks its control: TOGGLE on/off, LEVEL a 0..100 slider (brightness,
 * position), TARGET a stepper (temperature), ACTIVATE a one-shot (scene, script, button).
 */
enum class HomeFeature { TOGGLE, LEVEL, TARGET, ACTIVATE }
