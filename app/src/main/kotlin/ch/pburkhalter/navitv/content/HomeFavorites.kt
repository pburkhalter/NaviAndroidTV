package ch.pburkhalter.navitv.content

/**
 * Zuhause's favourites as a list (config `home.favorites`, docs/design.md → Zuhause favourites): entity ids of
 * devices and scenes in the owner's order, at most [MAX]. Pure list operations; [HomeRepo] reads and stores them.
 */
object HomeFavorites {
    /** One row of tiles on Zuhause (06): six fit the content width. */
    const val MAX = 6

    /** What [add] did. */
    enum class Added { ADDED, ALREADY, FULL }

    /** The stored list made valid: no blanks, no duplicates, at most [MAX] (the first ones win). */
    fun normalize(list: List<String>): List<String> = list.filter { it.isNotBlank() }.distinct().take(MAX)

    /** [id] appended (a new favourite comes last), unless it is one already or the list is full. */
    fun add(list: List<String>, id: String): Pair<List<String>, Added> = when {
        id in list -> list to Added.ALREADY
        list.size >= MAX -> list to Added.FULL
        else -> (list + id) to Added.ADDED
    }

    fun remove(list: List<String>, id: String): List<String> = list.filter { it != id }

    /** The favourite at [from] moved to [to] (clamped to the list); the others keep their order. */
    fun move(list: List<String>, from: Int, to: Int): List<String> {
        if (from !in list.indices) return list
        val t = to.coerceIn(0, list.size - 1)
        if (t == from) return list
        val out = list.toMutableList()
        out.add(t, out.removeAt(from))
        return out
    }
}
