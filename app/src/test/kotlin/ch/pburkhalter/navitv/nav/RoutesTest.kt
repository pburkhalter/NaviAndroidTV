package ch.pburkhalter.navitv.nav

import ch.pburkhalter.navitv.core.Field
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.SetupFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutesTest {
    private class Fake(override val id: String, private val flow: SetupFlow?, override val fields: List<Field> = emptyList()) : Plugin {
        override val name = id
        override val description = ""
        override fun status() = PluginStatus(true, "")
        override fun setup() = flow
    }

    @Test fun aGuidedFlowElseThePhonePageAtTheSection() {
        val withFlow = Fake("jellyfin", SetupFlow { })
        val without = Fake("homeassistant", null)
        assertTrue(withFlow.hasSetup)
        assertFalse(without.hasSetup)
        assertEquals("setup:jellyfin", Routes.setup(withFlow))
        assertEquals("phone:homeassistant", Routes.setup(without))
    }

    @Test fun aServiceWithNothingToSetUpOffersNoRoute() {
        val withFlow = Fake("jellyfin", SetupFlow { })
        val withFields = Fake("homeassistant", null, listOf(Field("url", "Address")))
        val nothing = Fake("cec", null)
        assertEquals("setup:jellyfin", Routes.setupOrNull(withFlow))
        assertEquals("phone:homeassistant", Routes.setupOrNull(withFields))
        assertNull(Routes.setupOrNull(nothing))
    }

    @Test fun keysAndTheirReading() {
        assertEquals("phone", Routes.phone())
        assertEquals("phone", Routes.phone(""))
        assertEquals("phone:home", Routes.phone("home"))
        assertEquals("pair:Ab-9", Routes.pair("Ab-9"))
        assertEquals(Routes.Route.Setup("spotify"), Routes.parse(Routes.flow("spotify")))
        assertEquals(Routes.Route.Phone("home"), Routes.parse("phone:home"))
        assertEquals(Routes.Route.PairRequest("Ab-9"), Routes.parse("pair:Ab-9"))
        assertEquals(Routes.Route.Page(Routes.PHONE), Routes.parse("phone"))
        assertEquals(Routes.Route.Page("watch"), Routes.parse("watch"))
    }
}
