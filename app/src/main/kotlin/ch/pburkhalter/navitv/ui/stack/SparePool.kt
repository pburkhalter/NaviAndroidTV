package ch.pburkhalter.navitv.ui.stack

/**
 * The [StackScreen]'s pool: at most one spare view per type, never one on the stack. Every view it lets go of must leave
 * the page's layer; one that is neither on the stack, nor the spare, nor removed stays hidden there for good.
 */
internal class SparePool<P : Any> {
    private val spare = HashMap<Class<*>, P>()

    /** The spare of [cls] (handed out by [StackScreen.page]). */
    operator fun get(cls: Class<*>): P? = spare[cls]

    val views: Collection<P> get() = spare.values

    /** [p] was built ahead: the spare of its type. */
    fun add(p: P) { spare[p.javaClass] = p }

    /**
     * [p] goes on the stack: it is no longer its type's spare. Another view waiting as the spare of that type stays the
     * spare: removing it by type left it hidden in the layer with nothing holding it (Fokus's Filme ↔ Serien, 2026-12-05).
     */
    fun take(p: P) {
        if (spare[p.javaClass] === p) spare.remove(p.javaClass)
    }

    /** [p] left the stack: true when it is (now) its type's spare, false when another holds that place (it leaves the page). */
    fun keep(p: P): Boolean {
        val cur = spare[p.javaClass]
        if (cur != null && cur !== p) return false
        spare[p.javaClass] = p
        return true
    }
}
