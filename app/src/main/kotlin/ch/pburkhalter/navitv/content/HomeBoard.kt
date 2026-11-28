package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.Room

/**
 * Zuhause's "Alle Geräte" (07) as data: every device of the home's rooms in columns, grouped and sorted three ways (by
 * room, by name, by kind), optionally only those that are on. Pure (no texts of its own: the page hands in the titles),
 * so the rules are tested on the JVM.
 */
object HomeBoard {
    enum class Sort { ROOM, NAME, KIND }

    /** A device on the board: its room (name and the home's order) and whether it counts as "an" when grouped. */
    class Device(val id: String, val name: String, val room: String, val roomIndex: Int, val kind: DeviceKind, val on: Boolean)

    /** One column: its heading ("Wohnzimmer", "Licht", "A – F") and its devices in order. */
    class Group(val title: String, val devices: List<Device>)

    /** Kinds in the order "Nach Typ" shows them (lights first, like the rooms). */
    private val KIND_ORDER = listOf(DeviceKind.LIGHT, DeviceKind.COVER, DeviceKind.CLIMATE, DeviceKind.FAN, DeviceKind.MEDIA, DeviceKind.SWITCH)

    /** Kinds that are never "an": a cover is open or closed, a sensor only reads, scenes only run. */
    private val NEVER_ON = setOf(DeviceKind.COVER, DeviceKind.SENSOR, DeviceKind.WEATHER, DeviceKind.SCENE, DeviceKind.SCRIPT, DeviceKind.BUTTON)

    /** Whether a device counts as "an" (07's "4 an", 06's "3 von 7 an"): reachable, active, and of a kind that can be on. */
    fun isOn(s: EntityState?): Boolean = s != null && s.available && s.active && s.kind !in NEVER_ON

    /** The board's devices: the rooms' entities in the home's order, named and judged by [state] (null = not known yet). */
    fun devices(rooms: List<Room>, state: (String) -> EntityState?, name: (String) -> String): List<Device> {
        val seen = HashSet<String>()
        val out = ArrayList<Device>()
        rooms.forEachIndexed { i, r ->
            for (id in r.entityIds) {
                if (!seen.add(id)) continue
                val s = state(id)
                out += Device(id, s?.name?.takeIf { it.isNotBlank() } ?: name(id), r.name, i, s?.kind ?: r.kind(id), isOn(s))
            }
        }
        return out
    }

    /**
     * The columns: by room (the home's order, each room's devices in its order), by name (alphabetical, cut into
     * columns of [perColumn], titled by their initials: "A – F"), or by kind ([KIND_ORDER], then the rest; names
     * alphabetical within a kind). [onlyOn]: only devices that are on; empty columns are left out.
     */
    fun groups(
        devices: List<Device>, sort: Sort, onlyOn: Boolean, perColumn: Int,
        kindTitle: (DeviceKind) -> String, collator: Comparator<String>,
    ): List<Group> {
        val list = if (onlyOn) devices.filter { it.on } else devices
        val byName = Comparator<Device> { a, b -> collator.compare(a.name, b.name) }
        return when (sort) {
            Sort.ROOM -> list.groupBy { it.roomIndex }.toSortedMap().values.map { Group(it.first().room, it) }
            Sort.KIND -> list.groupBy { it.kind }.entries
                .sortedBy { e -> KIND_ORDER.indexOf(e.key).let { if (it < 0) KIND_ORDER.size + e.key.ordinal else it } }
                .map { (k, ds) -> Group(kindTitle(k), ds.sortedWith(byName)) }
            Sort.NAME -> list.sortedWith(byName).chunked(maxOf(1, perColumn)).map { ds ->
                val a = initial(ds.first().name)
                val b = initial(ds.last().name)
                Group(if (a == b) a else "$a – $b", ds)
            }
        }
    }

    private fun initial(name: String): String = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "#"
}
