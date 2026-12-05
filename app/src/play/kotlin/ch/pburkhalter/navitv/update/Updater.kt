package ch.pburkhalter.navitv.update

import android.content.Context
import ch.pburkhalter.navitv.host.PageActivity

/**
 * The Play build has no self-update (Play's policy: updates only through Play; docs/release/play-store.md → Policy).
 * The same members as the sideload build's updater (src/full/kotlin), none of them doing anything.
 */
object Updater {
    const val supported = false

    fun init(ctx: Context) {}
    fun listen(owner: Any, cb: () -> Unit) {}
    fun unlisten(owner: Any) {}
    val available: String? get() = null
    val foundAt: Long get() = 0L
    fun status(): String = ""
    fun progress(): String? = null
    fun detail(): String = ""
    fun checked(): String = ""
    fun autoChanged() {}
    fun checkNow(ctx: Context) {}
    fun installNow(act: PageActivity) {}
    fun onFront(act: PageActivity) {}
}
