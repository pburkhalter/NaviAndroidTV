package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.content.HomeFavorites.Added
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Zuhause's favourites as a list: at most six, no doubles, the owner's order. */
class HomeFavoritesTest {
    private val six = listOf("light.a", "light.b", "cover.c", "climate.d", "switch.e", "scene.f")

    @Test fun addAppendsAtTheEnd() {
        val (l, r) = HomeFavorites.add(listOf("light.a"), "scene.x")
        assertEquals(Added.ADDED, r)
        assertEquals(listOf("light.a", "scene.x"), l)
    }

    @Test fun addKeepsAFavouriteOnce() {
        val start = listOf("light.a", "light.b")
        val (l, r) = HomeFavorites.add(start, "light.b")
        assertEquals(Added.ALREADY, r)
        assertSame(start, l)
    }

    @Test fun aSeventhIsRefused() {
        val (l, r) = HomeFavorites.add(six, "light.g")
        assertEquals(Added.FULL, r)
        assertEquals(six, l)
        // One already in a full list is no error.
        assertEquals(Added.ALREADY, HomeFavorites.add(six, "scene.f").second)
    }

    @Test fun removeKeepsTheOrder() {
        assertEquals(listOf("light.a", "cover.c", "climate.d", "switch.e", "scene.f"), HomeFavorites.remove(six, "light.b"))
        assertEquals(six, HomeFavorites.remove(six, "light.zzz"))
    }

    @Test fun moveShiftsTheOthers() {
        assertEquals(listOf("light.b", "cover.c", "light.a", "climate.d", "switch.e", "scene.f"), HomeFavorites.move(six, 0, 2))
        assertEquals(listOf("scene.f", "light.a", "light.b", "cover.c", "climate.d", "switch.e"), HomeFavorites.move(six, 5, 0))
        // One step to the side swaps neighbours.
        assertEquals(listOf("light.b", "light.a", "cover.c", "climate.d", "switch.e", "scene.f"), HomeFavorites.move(six, 1, 0))
    }

    @Test fun moveIsClampedToTheList() {
        assertEquals(listOf("light.b", "cover.c", "climate.d", "switch.e", "scene.f", "light.a"), HomeFavorites.move(six, 0, 99))
        assertSame(six, HomeFavorites.move(six, 0, -3))
        assertSame(six, HomeFavorites.move(six, 7, 0))
    }

    @Test fun normalizeDropsBlanksDoublesAndTheRest() {
        val stored = listOf("light.a", "", "light.a", " ", "light.b", "cover.c", "climate.d", "switch.e", "scene.f", "light.g")
        assertEquals(six, HomeFavorites.normalize(stored))
    }
}
