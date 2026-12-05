package ch.pburkhalter.navitv.ui.stack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SparePoolTest {
    private open class View(val name: String)
    private class Overview(name: String) : View(name)
    private class Details(name: String) : View(name)

    /**
     * [StackScreen]'s use of the pool without Android's views: the layer holds every view made until it is removed; a view
     * in the layer that is neither on the stack nor a spare is lost (hidden for good).
     */
    private class Screen(first: View) {
        val pool = SparePool<View>()
        val stack = arrayListOf(first)
        val layer = arrayListOf(first)
        var made = 0

        fun <T : View> page(cls: Class<T>, make: () -> T): T {
            @Suppress("UNCHECKED_CAST")
            (pool[cls] as? T)?.takeIf { it !in stack }?.let { return it }
            made++
            return make()
        }

        fun push(p: View) {
            pool.take(p)
            if (p !in layer) layer += p
            stack += p
        }

        fun replace(p: View) {
            if (stack.size <= 1) return push(p)
            val old = stack.removeAt(stack.size - 1)
            pool.take(p)
            if (old !== p) retire(old)
            if (p !in layer) layer += p
            stack += p
        }

        fun pop() = retire(stack.removeAt(stack.size - 1))

        private fun retire(p: View) { if (!pool.keep(p)) layer.remove(p) }

        fun lost() = layer.filter { it !in stack && it !in pool.views }
    }

    // Fokus's Filme ↔ Serien (2026-12-05): a section switch replaced the overview on top by a new one; the old one became
    // the spare and was then removed from the pool by type: hidden in the layer for good, a whole overview per switch.
    @Test fun replacingByANewViewOfTheSameTypeLosesNothing() {
        val s = Screen(View("rows"))
        s.push(s.page(Overview::class.java) { Overview("movies") })
        repeat(30) { s.replace(s.page(Overview::class.java) { Overview("section $it") }) }
        assertEquals(listOf<View>(), s.lost())
        assertEquals("one more overview, then the two alternate through the spare", 2, s.made)
        assertEquals(3, s.layer.size)
        assertFalse(s.pool[Overview::class.java] in s.stack)
    }

    @Test fun theTopViewRebound() {
        val s = Screen(View("rows"))
        val all = s.page(Overview::class.java) { Overview("movies") }
        s.push(all)
        repeat(30) { s.replace(all) }
        assertSame(all, s.stack.last())
        assertEquals(1, s.made)
        assertEquals(2, s.layer.size)
        assertNull(s.pool[Overview::class.java])
    }

    @Test fun takeLeavesAnotherViewOfTheTypeTheSpare() {
        val pool = SparePool<View>()
        val ahead = Details("ahead")
        pool.add(ahead)
        pool.take(Details("direct"))
        assertSame(ahead, pool[Details::class.java])
        pool.take(ahead)
        assertNull(pool[Details::class.java])
    }

    @Test fun oneSparePerType() {
        val s = Screen(View("rows"))
        val a = s.page(Details::class.java) { Details("a") }
        s.push(a)
        val b = s.page(Details::class.java) { Details("b") }
        s.push(b)
        s.pop()
        s.pop()
        assertSame(b, s.pool[Details::class.java])
        assertTrue(a !in s.layer)
        assertEquals(listOf<View>(), s.lost())
    }
}
