package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Jellyfin's UDP discovery: the server's answer, duplicates, and taking a found server as the library's address. */
class JfDiscoveryTest {
    @Test fun aServersAnswerBecomesAFind() {
        val (id, found) = JfDiscovery.parse("""{"Address":"http://192.168.1.20:8096/","Id":"abc123","Name":"Medienserver","EndpointAddress":null}""")!!
        assertEquals("abc123", id)
        assertEquals("Medienserver", found.name)
        assertEquals("http://192.168.1.20:8096", found.address)
    }

    @Test fun aNamelessAnswerIsNamedByItsHost() {
        assertEquals("192.168.1.20", JfDiscovery.parse("""{"Address":"http://192.168.1.20:8096","Id":"x"}""")!!.second.name)
    }

    @Test fun anythingElseIsNoServer() {
        assertNull(JfDiscovery.parse(JfDiscovery.ASK))
        assertNull(JfDiscovery.parse("""{"Name":"No address"}"""))
        assertNull(JfDiscovery.parse("""{"Address":"ftp://192.168.1.20","Id":"x"}"""))
        assertNull(JfDiscovery.parse("""{"Address":"http://user@192.168.1.20:8096","Id":"x"}"""))
        assertNull(JfDiscovery.parse("not json"))
    }

    @Test fun aServerAnsweringSeveralBroadcastsCountsOnce() {
        val a = "A1" to Found("Medienserver", "http://192.168.1.20:8096")
        val again = "a1" to Found("Medienserver", "http://192.168.1.20:8096")
        val b = "B2" to Found("Zweiter", "http://192.168.1.21:8096")
        assertEquals(listOf("Medienserver", "Zweiter"), JfDiscovery.dedupe(listOf(a, again, b)).map { it.name })
    }

    @Test fun takingTheSameServerKeepsTheLogin() {
        val host = FakeHost()
        val p = JellyfinPlugin().apply { init(host) }
        assertNull(p.useFound(Found("Medienserver", "$BASE/")))
        assertEquals(BASE, host.config.getString("url"))
        assertEquals(TOKEN, host.secret("jellyfin.token"))
    }

    @Test fun anotherServerDropsTheLogin() {
        val host = FakeHost()
        val p = JellyfinPlugin().apply { init(host) }
        assertNull(p.useFound(Found("Zweiter", "http://192.168.1.21:8096")))
        assertEquals("http://192.168.1.21:8096", host.config.getString("url"))
        assertEquals("", host.secret("jellyfin.token"))
    }

    @Test fun aBrokenAddressIsRefused() {
        english()
        val host = FakeHost()
        val p = JellyfinPlugin().apply { init(host) }
        assertEquals(t("jellyfin.discovery.bad_address"), p.useFound(Found("?", "192.168.1.21 8096")))
        assertEquals("$BASE/", host.config.getString("url"))
    }
}
