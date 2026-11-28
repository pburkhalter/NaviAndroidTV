package ch.pburkhalter.navitv.host

import ch.pburkhalter.navitv.host.Navigator.Focus
import ch.pburkhalter.navitv.nav.Destination
import ch.pburkhalter.navitv.nav.Nav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NavigatorTest {
    /** A page that writes down what happens to it. */
    private class FakePage(override val key: String, override val oneShot: Boolean = false) : Navigator.Page {
        val events = ArrayList<String>()
        var handlesBack = false
        override fun onOpen() { events += "open" }
        override fun onShow() { events += "show" }
        override fun onHide() { events += "hide" }
        override fun onBack(): Boolean { events += "back"; return handlesBack }
        override fun showSection(section: String) { events += "section:$section" }
    }

    private class FakeDisplay : Navigator.Display<FakePage> {
        val calls = ArrayList<String>()
        override fun focusIn(p: FakePage) { calls += "focusIn:${p.key}" }
        override fun leaving(old: FakePage) {}
        override fun hide(old: FakePage, animate: Boolean, remove: Boolean) { calls += "hide:${old.key}:$remove" }
        override fun reveal(p: FakePage, animate: Boolean) { calls += "reveal:${p.key}" }
        override fun shown(p: FakePage, first: Boolean, animate: Boolean, back: Boolean) { calls += "shown:${p.key}:back=$back" }
        override fun focus(p: FakePage, focus: Focus) { calls += "focus:${p.key}:$focus" }
        override fun park() { calls += "park" }
    }

    private lateinit var display: FakeDisplay
    private lateinit var nav: Navigator<FakePage>
    private val built = HashMap<String, FakePage>()
    private var unavailable = setOf<String>()

    private fun page(key: String) = built.getValue(key)

    @Before
    fun setUp() {
        display = FakeDisplay()
        built.clear()
        unavailable = emptySet()
        nav = Navigator(display, { key ->
            FakePage(key, oneShot = key.startsWith("pair:")).also { built[key] = it }
        }) { d: Destination -> d.key !in unavailable }
        nav.begin(FakePage("start").also { built["start"] = it })
        nav.started()
    }

    @Test
    fun openAndBackWalkTheHistory() {
        nav.open("watch")
        nav.open("wizard")
        assertEquals(listOf("start", "watch"), nav.backStack.map { it.key })
        nav.back()
        assertSame(page("watch"), nav.current)
        nav.back()
        assertSame(page("start"), nav.current)
        nav.back() // no history: Start stays
        assertSame(page("start"), nav.current)
    }

    @Test
    fun pagesShowOnlyWhileNaviIsInFront() {
        nav.open("watch")
        nav.stopped()
        assertEquals("hide", page("watch").events.last())
        // The API switches the page while another app is in front: nothing starts, nothing hides twice.
        val shows = page("start").events.count { it == "show" }
        nav.goHome()
        assertEquals("hide", page("watch").events.last())
        assertEquals(shows, page("start").events.count { it == "show" })
        nav.started()
        assertEquals("show", page("start").events.last())
        assertEquals(shows + 1, page("start").events.count { it == "show" })
    }

    @Test
    fun menuKeyFromAnotherAppShowsOnlyStart() {
        nav.open("watch")
        nav.stopped()
        val watchShows = page("watch").events.count { it == "show" }
        // onStart → onNewIntent (the Menu key: Start) → onResume: the page left behind does not show on the way.
        nav.goHome()
        nav.started()
        nav.started() // a second onResume (after a dialog) changes nothing
        assertEquals(watchShows, page("watch").events.count { it == "show" })
        assertEquals("show", page("start").events.last())
        assertEquals(1, page("start").events.takeLastWhile { it != "hide" }.count { it == "show" })
    }

    @Test
    fun aPageThatNeverShowedDoesNotHide() {
        nav.stopped()
        val events = page("start").events.size
        nav.stopped() // stopped again without showing (made while Navi was behind): nothing to stop
        assertEquals(events, page("start").events.size)
    }

    @Test
    fun openedOnlyWhenGoneTo() {
        nav.open("wizard")
        nav.open("phone")
        nav.back()
        val w = page("wizard").events
        assertEquals(1, w.count { it == "open" })
        nav.stopped()
        nav.started()
        assertEquals(1, w.count { it == "open" })
        assertEquals("show", w.last())
        nav.goHome()
        nav.open("wizard")
        assertEquals(2, w.count { it == "open" })
    }

    @Test
    fun oneShotPagesLeaveWhenHidden() {
        nav.open("pair:a")
        val pair = page("pair:a")
        nav.open("watch")
        assertTrue("hide:pair:a:true" in display.calls)
        assertFalse(nav.pages.contains(pair))
        assertFalse(nav.backStack.contains(pair))
        nav.back()
        assertSame(page("start"), nav.current)
        nav.open("pair:a") // a new request with the same id is a new page
        assertFalse(nav.current === pair)
    }

    @Test
    fun navigateFallsBackToTheParentAndRejectsSubpages() {
        unavailable = setOf("live")
        assertTrue(nav.navigate("live"))
        assertEquals("watch", nav.current?.key)
        assertFalse(page("watch").events.contains("section:live"))
        assertTrue(nav.navigate("movies"))
        assertEquals("section:movies", page("watch").events.last { it.startsWith("section:") })
        assertFalse(nav.navigate("wizard"))
    }

    @Test
    fun navigateFallsBackToStartWhenItsPageIsGoneToo() {
        nav.navigate("music")
        // Ansehen switched off as a whole (Einstellungen → Bereiche: its last section; the API: `watch` itself).
        unavailable = setOf("live", "watch")
        assertTrue(nav.navigate("live"))
        assertSame(page("start"), nav.current)
    }

    @Test
    fun aSectionOpensWithItsDefaultFocus() {
        // Ansehen was left on Apps (its focus on the Apps pill), then another page showed.
        nav.navigate("apps")
        nav.navigate("home")
        assertTrue(nav.navigate("movies"))
        assertSame(page("watch"), nav.current)
        assertEquals("section:movies", page("watch").events.last { it.startsWith("section:") })
        // The section's default focus, not the page's last one: that belongs to the section shown before (it kept the
        // focus on the Apps pill).
        assertEquals("focus:watch:DEFAULT", display.calls.last { it.startsWith("focus:") })
        // Back still returns to the page it came from.
        assertEquals(listOf("start", "home"), nav.backStack.map { it.key })
    }

    @Test
    fun aPageWithoutSectionKeepsItsLastFocus() {
        nav.navigate("music")
        nav.goHome()
        nav.navigate("music")
        assertEquals("focus:music:LAST", display.calls.last { it.startsWith("focus:") })
    }

    @Test
    fun backOnStartDeselects() {
        nav.goBack()
        assertEquals("park", display.calls.last())
        nav.open("watch")
        page("watch").handlesBack = true
        nav.goBack()
        assertSame(page("watch"), nav.current)
    }

    @Test
    fun enterFromOutsideDropsTheWay() {
        nav.open("watch")
        nav.open("music")
        nav.enter("wizard")
        // Back from it returns to the page it was opened on, not further.
        assertEquals(listOf("music"), nav.backStack.map { it.key })
        assertEquals("wizard", nav.current?.key)
        nav.enter(Nav.START)
        assertSame(page("start"), nav.current)
        assertNull(nav.backStack.firstOrNull())
    }
}
