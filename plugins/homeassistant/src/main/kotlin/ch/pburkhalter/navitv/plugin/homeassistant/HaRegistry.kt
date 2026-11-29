package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.EntityInfo
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.net.forEachObject
import ch.pburkhalter.navitv.core.net.str
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator

/**
 * The home's rooms from Home Assistant's registries (areas, floors, devices, entities), parsed once into small maps.
 * An entity belongs to its own area, else to its device's area. Left out: hidden entities and those with an entity
 * category (config, diagnostic); disabled ones are not listed by `config/entity_registry/list_for_display` at all.
 */
internal class HaRegistry private constructor(
    /** Rooms in the home's order, each with its devices ([ROOM_DOMAINS]); scenes and scripts come from [scenes]. */
    val rooms: List<Room>,
    private val areaOf: Map<String, String>,
    private val areaNames: Map<String, String>,
    /** Scenes and scripts with their room (null = the whole home), in the rooms' order. */
    val scenes: List<Pair<String, String?>>,
    /** When it was loaded (ms of the caller's clock). */
    val loadedAt: Long,
    /** The media players: entity → its integration (`sonos`, `group` …) and its device's name, in the home's room order. */
    val players: List<Player> = emptyList(),
) {
    /** A media player as the registries know it: [platform] its integration, [device] its device's name (null: none). */
    class Player(val id: String, val platform: String, val device: String?)

    fun area(entityId: String): String? = areaOf[entityId]

    /** The name of the room of [entityId], null when it has none. */
    fun areaName(entityId: String): String? = areaOf[entityId]?.let { areaNames[it] }

    fun hasRoom(roomId: String) = roomId in areaNames

    /** The scenes and scripts to offer: with a known [roomId] the room's, then those without a room; else all. */
    fun scenesFor(roomId: String?): List<String> {
        val room = roomId?.takeIf { hasRoom(it) } ?: return scenes.map { it.first }
        return scenes.filter { it.second == room }.map { it.first } + scenes.filter { it.second == null }.map { it.first }
    }

    /**
     * [scenesFor] as [EntityInfo] with their states [raws]: `roomId` = the scene's room (null = the whole home),
     * `members` = what a scene sets ([HaStates.sceneMembers]); in a room, names lose the room in front ("Stube
     * Entspannen" → "Entspannen"). Unavailable ones and those without a state are left out.
     */
    fun sceneInfos(roomId: String?, raws: Map<String, RawState>): List<EntityInfo> {
        val inRoom = roomId != null && hasRoom(roomId)
        return scenesFor(roomId).mapNotNull { id ->
            val raw = raws[id]?.takeIf { it.state != "unavailable" } ?: return@mapNotNull null
            val name = raw.attrs.str("friendly_name") ?: id
            val area = areaName(id)
            EntityInfo(id, if (inRoom && area != null) HaStates.stripPrefix(name, area) else name, areaOf[id], HaStates.sceneMembers(id, raw), HaStates.kind(id))
        }
    }

    companion object {
        /** What a room lists, in this order (lights first, like the room pages). */
        val ROOM_DOMAINS = listOf("light", "cover", "climate", "fan", "media_player", "switch", "input_boolean")
        private val SCENE_DOMAINS = setOf("scene", "script")

        /**
         * [areas] `config/area_registry/list`, [floors] `config/floor_registry/list` (null on Home Assistant before
         * floors), [devices] `config/device_registry/list`, [display] the result of
         * `config/entity_registry/list_for_display` (`{"entity_categories", "entities": [{"ei", "ai", "di", "en",
         * "np", "hb", "ec", …}]}`).
         *
         * Room order: floors in Home Assistant's floor order, each with its areas in the area order (both can be
         * reordered by the owner), then areas without a floor. Rooms without devices or scenes are left out.
         * Entities: by [ROOM_DOMAINS], then by name.
         */
        fun parse(areas: JSONArray, floors: JSONArray?, devices: JSONArray, display: JSONObject, loadedAt: Long = 0): HaRegistry {
            val names = LinkedHashMap<String, String>()
            val floorOf = HashMap<String, String>()
            areas.forEachObject { a ->
                val id = a.str("area_id") ?: return@forEachObject
                names[id] = a.str("name") ?: id
                a.str("floor_id")?.let { floorOf[id] = it }
            }
            val floorRank = HashMap<String, Int>()
            if (floors != null) for (i in 0 until floors.length()) floors.optJSONObject(i)?.str("floor_id")?.let { floorRank[it] = i }
            // Stable sort: areas keep their registry order within a floor; unknown floors and no floor go last.
            val order = names.keys.sortedBy { floorOf[it]?.let { f -> floorRank[f] } ?: Int.MAX_VALUE }

            class Device(val area: String?, val name: String)
            val devs = HashMap<String, Device>()
            devices.forEachObject { d ->
                val id = d.str("id") ?: return@forEachObject
                devs[id] = Device(d.str("area_id"), d.str("name_by_user") ?: d.str("name") ?: "")
            }
            // Media players for the speakers (hidden ones too: a Sonos may be hidden from the dashboards, not from Navi).
            val players = ArrayList<Pair<Player, String?>>()

            val areaOf = HashMap<String, String>()
            val members = HashMap<String, MutableList<Pair<String, String>>>()  // area → (entity, sort name)
            val scenes = ArrayList<Triple<String, String?, String>>()
            val list = display.optJSONArray("entities") ?: JSONArray()
            list.forEachObject { e ->
                val id = e.str("ei") ?: return@forEachObject
                if (id.startsWith("media_player.") && e.isNull("ec")) {
                    val dev = e.str("di")?.let { devs[it] }
                    players += Player(id, e.str("pl").orEmpty(), dev?.name?.ifEmpty { null }) to (e.str("ai") ?: dev?.area)
                }
                if (e.optBoolean("hb") || !e.isNull("ec")) return@forEachObject
                val domain = id.substringBefore('.')
                if (domain !in ROOM_DOMAINS && domain !in SCENE_DOMAINS) return@forEachObject
                val dev = e.str("di")?.let { devs[it] }
                val area = (e.str("ai") ?: dev?.area)?.takeIf { it in names }
                val name = sortName(id, e, dev?.name.orEmpty(), area?.let { names[it] })
                if (area != null) areaOf[id] = area
                if (domain in SCENE_DOMAINS) scenes += Triple(id, area, name)
                else if (area != null) members.getOrPut(area) { ArrayList() } += id to name
            }

            val collator = Collator.getInstance(I18n.locale).apply { strength = Collator.SECONDARY }
            val rank = ROOM_DOMAINS.withIndex().associate { it.value to it.index }
            val byName = compareBy<Pair<String, String>> { rank[it.first.substringBefore('.')] ?: rank.size }.thenComparator { a, b -> collator.compare(a.second, b.second) }
            val sceneRooms = scenes.mapNotNullTo(HashSet()) { it.second }
            val rooms = order.filter { it in members || it in sceneRooms }.map { id ->
                val ids = members[id].orEmpty().sortedWith(byName).map { it.first }
                Room(id, names.getValue(id), ids, ids.associateWith { e -> HaStates.kind(e) })
            }
            val roomRank = order.withIndex().associate { it.value to it.index }
            val sortedScenes = scenes.sortedWith(compareBy<Triple<String, String?, String>> { it.second?.let { a -> roomRank[a] } ?: Int.MAX_VALUE }
                .thenComparator { a, b -> collator.compare(a.third, b.third) }).map { it.first to it.second }
            val sortedPlayers = players.sortedBy { (_, area) -> area?.let { a -> roomRank[a] } ?: Int.MAX_VALUE }.map { it.first }
            return HaRegistry(rooms, areaOf, names, sortedScenes, loadedAt, sortedPlayers)
        }

        /**
         * The name an entity shows in its room, for sorting: Home Assistant composes `friendly_name` from the next
         * name part (`np`: the device's or the area's name) and the entity's own name (`en`, empty for a device's
         * main entity); before 2025 `hn` (has_entity_name) meant the device's name comes first.
         */
        private fun sortName(id: String, e: JSONObject, device: String, area: String?): String {
            val own = e.str("en").orEmpty()
            val np = e.str("np")
            val full = when {
                np == "device" || (np == null && e.optBoolean("hn")) -> listOf(device, own).filter { it.isNotEmpty() }.joinToString(" ")
                else -> own
            }.ifEmpty { device }.ifEmpty { id.substringAfter('.').replace('_', ' ') }
            return if (area != null) HaStates.stripPrefix(full, area) else full
        }
    }
}
