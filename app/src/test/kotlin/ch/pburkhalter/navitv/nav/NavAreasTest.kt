package ch.pburkhalter.navitv.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Einstellungen → Allgemein → Bereiche (docs/navigation.md → Areas): what it lists, how a switch writes `ui.navHide`,
 * and what is available then. Without plugins (a JVM test) live TV and the library are missing, the rest exists.
 */
class NavAreasTest {
    private fun available(key: String, vararg hidden: String) = Nav.available(Nav.get(key)!!, hidden.toList())

    @Test fun listsSectionsThenPagesButNeverStartOrSettings() {
        // No Für dich: it is a tab of Filme and Serien, so it has no switch of its own.
        assertEquals(listOf("live", "movies", "series", "requests", "music", "play", "apps", "home"), Nav.switchable().map { it.key })
    }

    @Test fun switchesWriteNavHide() {
        assertEquals(listOf("live"), Nav.withHidden(emptyList(), "live", on = false))
        assertEquals(listOf("live"), Nav.withHidden(listOf("live"), "live", on = false))
        assertEquals(listOf("live", "play"), Nav.withHidden(listOf("live"), "play", on = false))
        assertEquals(listOf("play"), Nav.withHidden(listOf("live", "play"), "live", on = true))
        // A section switched on brings its page back (an API client hid all of Ansehen).
        assertEquals(listOf("music"), Nav.withHidden(listOf("watch", "movies", "music"), "movies", on = true))
        // Start and Einstellungen are never written.
        assertEquals(emptyList<String>(), Nav.withHidden(emptyList(), "start", on = false))
        assertEquals(emptyList<String>(), Nav.withHidden(emptyList(), "settings", on = false))
    }

    @Test fun shownFollowsTheKeyAndItsPage() {
        assertTrue(Nav.shown("live", emptyList()))
        assertFalse(Nav.shown("live", listOf("live")))
        assertFalse(Nav.shown("live", listOf("watch")))
        assertTrue(Nav.shown("music", listOf("watch")))
    }

    @Test fun startAndSettingsStay() {
        assertTrue(available("start", "start", "settings"))
        assertTrue(available("settings", "start", "settings"))
    }

    @Test fun hiddenOrMissingIsNotAvailable() {
        assertTrue(available("play"))
        assertFalse(available("play", "play"))
        assertTrue(available("music", "play"))
        // No live TV plugin, no library: missing whatever the switch says, with the reason for the settings.
        assertFalse(available("live"))
        assertFalse(available("movies"))
        assertTrue(Nav.get("live")!!.missing().isNotEmpty())
        assertTrue(Nav.get("movies")!!.missing().isNotEmpty())
        assertEquals("", Nav.get("play")!!.missing())
    }

    @Test fun ansehenGoesWithItsLastSection() {
        // Without live TV, a library and Seerr (a JVM test) Ansehen has no section: it is gone, Für dich with it.
        assertFalse(available("watch"))
        assertFalse(available("for_you"))
        assertEquals(emptyList<String>(), Nav.all.filter { it.parent == Nav.WATCH && Nav.available(it, emptyList()) }.map { it.key })
    }

    /** Apps (owner 2026-12-04): a page of its own, no longer one of Ansehen's sections; `ui.navHide` hides it. */
    @Test fun appsIsAPage() {
        val d = Nav.get(Nav.APPS)!!
        assertEquals(null, d.parent)
        assertEquals(Nav.APPS, d.screen)
        assertFalse(Nav.APPS in Nav.WATCH_SECTIONS)
        assertTrue(available(Nav.APPS))
        assertTrue(available(Nav.APPS, "watch"))
        assertFalse(available(Nav.APPS, Nav.APPS))
    }

    /** Start's cards (owner 2026-11-29): the pages and Ansehen's Filme and Serien, no other section. */
    @Test fun startMayShowFilmeAndSerien() {
        assertEquals(listOf("watch", "movies", "series", "music", "play", "apps", "home", "settings"), Nav.startKeys)
    }
}
