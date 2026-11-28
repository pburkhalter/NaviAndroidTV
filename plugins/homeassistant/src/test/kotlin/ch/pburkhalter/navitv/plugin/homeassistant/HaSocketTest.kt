package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.net.strings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The shared connection against a scripted Home Assistant (message shapes of homeassistant/components/websocket_api). */
class HaSocketTest {
    companion object {
        const val URL = "ws://ha.test:8123/api/websocket"
        const val TOKEN = "test-token"
        const val A_ON = """{"a":{"light.a":{"s":"on","a":{"brightness":255,"supported_color_modes":["brightness"],"color_mode":"brightness","friendly_name":"A"},"c":"01J1","lc":1.0}}}"""

        @BeforeClass @JvmStatic fun texts() = Fixtures.english()
    }

    /** One connection: what Navi sends lands in [sent]; [push] is what Home Assistant says. */
    class FakeWire : HaWire {
        private val toClient = LinkedBlockingQueue<String>()
        private val sent = LinkedBlockingQueue<JSONObject>()
        @Volatile var closed = false

        /** The next message of this type waits in [send] (counting down [sending]) until [releaseSend]. */
        @Volatile var holdSend: String? = null
        val sending = CountDownLatch(1)
        val releaseSend = CountDownLatch(1)

        /** [close] waits (counting down [closing]) until [releaseClose]. */
        @Volatile var holdClose = false
        val closing = CountDownLatch(1)
        val releaseClose = CountDownLatch(1)

        fun push(s: String) = toClient.put(s)

        /** Home Assistant drops the connection. */
        fun drop() = toClient.put(EOF)

        override fun send(text: String) {
            if (closed) throw IOException("closed")
            val m = JSONObject(text)
            if (holdSend != null && m.optString("type") == holdSend) {
                holdSend = null
                sending.countDown()
                releaseSend.await(3, TimeUnit.SECONDS)
            }
            sent.put(m)
        }

        override fun read(timeoutMs: Int): String {
            if (closed) throw IOException("closed")
            val m = toClient.poll(timeoutMs.toLong(), TimeUnit.MILLISECONDS) ?: throw SocketTimeoutException()
            if (m === EOF) throw IOException("closed by peer")
            return m
        }

        override fun close() {
            if (!closed) { closed = true; toClient.put(EOF) }
            if (holdClose) { holdClose = false; closing.countDown(); releaseClose.await(3, TimeUnit.SECONDS) }
        }

        /** The next message Navi sent; `get_config` (asked once, at any point) is answered on the way. */
        fun next(waitMs: Long = 3000): JSONObject? {
            while (true) {
                val m = sent.poll(waitMs, TimeUnit.MILLISECONDS) ?: return null
                if (m.optString("type") == "get_config") { result(m, """{"unit_system":{"temperature":"°C","length":"km"},"version":"2026.11.2"}"""); continue }
                return m
            }
        }

        fun expect(type: String): JSONObject {
            val m = next() ?: throw AssertionError("nothing sent, expected $type")
            assertEquals(type, m.getString("type"))
            return m
        }

        fun result(to: JSONObject, result: String = "null") = push("""{"id":${to.getInt("id")},"type":"result","success":true,"result":$result}""")

        fun event(to: JSONObject, event: String) = push("""{"id":${to.getInt("id")},"type":"event","event":$event}""")

        fun handshake() {
            val auth = expect("auth")
            assertEquals(TOKEN, auth.getString("access_token"))
            push("""{"type":"auth_ok","ha_version":"2026.11.2"}""")
        }

        companion object {
            val EOF = String(charArrayOf('\u0000'))
        }
    }

    private val wires = LinkedBlockingQueue<FakeWire>()
    private val opens = AtomicInteger()
    private val pool = Executors.newCachedThreadPool()
    private val mapper: (String, Map<String, RawState>) -> EntityState? = { id, raws ->
        raws[id]?.let { HaStates.map(id, it, HaStates.membersOn(id, it, raws)) }
    }

    private fun open(ep: HaSocket.Endpoint): HaWire {
        assertEquals(URL, ep.url)
        opens.incrementAndGet()
        return FakeWire().also { it.push("""{"type":"auth_required","ha_version":"2026.11.2"}"""); wires.put(it) }
    }

    private fun socket(
        lingerMs: Long = 30_000, idlePingMs: Long = 50_000, pongMs: Long = 15_000, watchLingerMs: Long = 200,
        backoffMs: Long = 20, map: (String, Map<String, RawState>) -> EntityState? = mapper,
    ) = HaSocket(
        { HaSocket.Endpoint(URL, TOKEN) }, ::open, map,
        HaSocket.Timing(readMs = 30, lingerMs = lingerMs, watchLingerMs = watchLingerMs, idlePingMs = idlePingMs, pongMs = pongMs,
            backoffMs = { backoffMs }),
    )

    private fun nextWire() = wires.poll(3, TimeUnit.SECONDS) ?: throw AssertionError("no connection opened")

    private fun take(q: LinkedBlockingQueue<EntityState>) = q.poll(3, TimeUnit.SECONDS) ?: throw AssertionError("nothing pushed")

    private fun waitUntil(what: String, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + 3000
        while (!cond()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what")
            Thread.sleep(10)
        }
    }

    private fun ids(sub: JSONObject) = sub.getJSONArray("entity_ids").strings()

    @After fun stop() { pool.shutdownNow() }

    @Test fun watchPushesStatesAndOnlyWhatChanges() {
        val s = socket()
        val got = LinkedBlockingQueue<EntityState>()
        val h = s.watch(listOf("switch.b", "light.a"), got::put)
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        assertEquals(listOf("light.a", "switch.b"), ids(sub))
        w.result(sub)
        w.event(sub, """{"a":{"light.a":{"s":"on","a":{"brightness":255,"supported_color_modes":["brightness"],"color_mode":"brightness","friendly_name":"A"},"c":"01J1","lc":1.0},
            "switch.b":{"s":"off","a":{"friendly_name":"B"},"c":"01J2","lc":1.0}}}""")
        val first = listOf(take(got), take(got)).associateBy { it.id }
        assertEquals(100, first.getValue("light.a").level)
        assertEquals("off", first.getValue("switch.b").display)

        w.event(sub, """{"c":{"light.a":{"+":{"lu":2.0,"c":"01J3"}}}}""")  // nothing the launcher shows
        w.event(sub, """{"c":{"light.a":{"+":{"a":{"brightness":128},"lu":3.0,"c":"01J4"}}}}""")
        val second = take(got)
        assertEquals("light.a", second.id)
        assertEquals(50, second.level)
        assertNull(got.poll(150, TimeUnit.MILLISECONDS))

        assertTrue(s.connected)
        h.close()
        assertEquals(sub.getInt("id"), w.expect("unsubscribe_events").getInt("subscription"))
        assertTrue("lingers after the last watch", s.connected && !w.closed)
        waitUntil("closed after the linger") { w.closed && !s.connected }
    }

    @Test fun aPageShownAgainReusesTheSocket() {
        val s = socket(watchLingerMs = 2_000)
        val h = s.watch(listOf("light.a")) {}
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, A_ON)
        h.close()  // the page is hidden …
        val h2 = s.watch(listOf("light.a")) {}  // … and shown again (the view stack does both on every push and pop)
        assertEquals(sub.getInt("id"), w.expect("unsubscribe_events").getInt("subscription"))
        val sub2 = w.expect("subscribe_entities")
        w.result(sub2)
        w.event(sub2, A_ON)
        waitUntil("ready") { s.cached(listOf("light.a")) != null }
        assertEquals("one connection", 1, opens.get())
        assertFalse(w.closed)
        h2.close()
    }

    @Test fun closingOnItsOwnIsNoFailedAttempt() {
        val s = socket(lingerMs = 50, backoffMs = 10_000)
        val f = pool.submit<Map<String, RawState>> { s.snapshot(listOf("light.a"), 3000) }
        val w = nextWire()
        w.holdClose = true
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, A_ON)
        f.get(3, TimeUnit.SECONDS)
        assertTrue("the socket thread closes after the linger", w.closing.await(3, TimeUnit.SECONDS))
        assertFalse("decided together with the close", s.connected)
        val got = LinkedBlockingQueue<EntityState>()
        val h2 = s.watch(listOf("light.a"), got::put)  // a page opens right then
        w.releaseClose.countDown()
        val w2 = nextWire()  // at once: a backoff would wait 10 s
        w2.handshake()
        val sub2 = w2.expect("subscribe_entities")
        w2.result(sub2)
        w2.event(sub2, A_ON)
        assertEquals("100%", take(got).display)
        h2.close()
    }

    @Test fun aSubscriptionPostedWhileItsWatchClosesEnds() {
        val s = socket()
        val h = s.watch(listOf("light.a")) {}
        val w = nextWire()
        w.holdSend = "subscribe_entities"
        w.handshake()
        assertTrue(w.sending.await(3, TimeUnit.SECONDS))  // the socket thread is posting the subscription …
        h.close()  // … while the page closes its watch
        w.releaseSend.countDown()
        val sub = w.expect("subscribe_entities")
        assertEquals(sub.getInt("id"), w.expect("unsubscribe_events").getInt("subscription"))
    }

    @Test fun anEntityDeletedWhileDisconnectedBecomesUnavailable() {
        val s = socket()
        val got = LinkedBlockingQueue<EntityState>()
        val h = s.watch(listOf("light.a", "switch.b"), got::put)
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, """{"a":{"light.a":{"s":"on","a":{"brightness":255,"supported_color_modes":["brightness"],"color_mode":"brightness","friendly_name":"A"},"c":"01J1","lc":1.0},
            "switch.b":{"s":"on","a":{"friendly_name":"B"},"c":"01J2","lc":1.0}}}""")
        assertEquals(setOf("light.a", "switch.b"), setOf(take(got).id, take(got).id))
        w.drop()
        val w2 = nextWire()
        w2.handshake()
        val sub2 = w2.expect("subscribe_entities")
        w2.result(sub2)
        w2.event(sub2, A_ON)  // switch.b was deleted meanwhile; light.a is unchanged
        val gone = take(got)
        assertEquals("switch.b", gone.id)
        assertFalse(gone.available)
        assertNull(got.poll(100, TimeUnit.MILLISECONDS))
        h.close()
    }

    @Test fun reconnectSubscribesAgainAndPushesOnlyChanges() {
        val s = socket()
        val got = LinkedBlockingQueue<EntityState>()
        val h = s.watch(listOf("light.a"), got::put)
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, A_ON)
        assertEquals("100%", take(got).display)

        w.drop()
        val w2 = nextWire()
        w2.handshake()
        val sub2 = w2.expect("subscribe_entities")
        assertEquals(listOf("light.a"), ids(sub2))
        assertTrue("ids keep increasing", sub2.getInt("id") > sub.getInt("id"))
        w2.result(sub2)
        w2.event(sub2, A_ON)  // unchanged after the gap: not pushed again
        w2.event(sub2, """{"c":{"light.a":{"+":{"s":"off","a":{"brightness":null,"color_mode":null},"lc":5.0}}}}""")
        val off = take(got)
        assertEquals("off", off.display)
        assertEquals(0, off.level)
        assertNull(got.poll(100, TimeUnit.MILLISECONDS))
        assertEquals(2, opens.get())
        h.close()
    }

    @Test fun lightGroupWaitsForItsMembers() {
        val s = socket()
        val got = LinkedBlockingQueue<EntityState>()
        val h = s.watch(listOf("light.group"), got::put)
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, """{"a":{"light.group":{"s":"on","a":{"entity_id":["light.m1","light.m2"],"brightness":255,"supported_color_modes":["brightness"],"friendly_name":"G"},"c":"01J1","lc":1.0}}}""")
        val members = w.expect("subscribe_entities")
        assertEquals(listOf("light.m1", "light.m2"), ids(members))
        assertNull("held until the members are known", got.poll(150, TimeUnit.MILLISECONDS))
        w.result(members)
        w.event(members, """{"a":{"light.m1":{"s":"on","a":{},"c":"01J2","lc":1.0},"light.m2":{"s":"off","a":{},"c":"01J3","lc":1.0}}}""")
        assertEquals("1 on", take(got).display)
        w.event(members, """{"c":{"light.m2":{"+":{"s":"on","lc":2.0}}}}""")
        val two = take(got)
        assertEquals("light.group", two.id)
        assertEquals("2 on", two.display)
        h.close()
    }

    @Test fun snapshotIsOneShortSubscriptionAndTheSocketLingers() {
        val s = socket()
        val f = pool.submit<Map<String, RawState>> { s.snapshot(listOf("switch.b"), 3000) }
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, """{"a":{"switch.b":{"s":"on","a":{"friendly_name":"B"},"c":"01J1","lc":1.0}}}""")
        assertEquals("on", f.get(3, TimeUnit.SECONDS).getValue("switch.b").state)
        val unsub = w.expect("unsubscribe_events")
        assertEquals(sub.getInt("id"), unsub.getInt("subscription"))
        assertTrue("lingers for the next poll", s.connected)

        val f2 = pool.submit<Map<String, RawState>> { s.snapshot(listOf("switch.b"), 3000) }
        val sub2 = w.expect("subscribe_entities")
        w.result(sub2)
        w.event(sub2, """{"a":{"switch.b":{"s":"off","a":{"friendly_name":"B"},"c":"01J2","lc":2.0}}}""")
        assertEquals("off", f2.get(3, TimeUnit.SECONDS).getValue("switch.b").state)
        assertEquals("one connection for both", 1, opens.get())
    }

    @Test fun lingerEnds() {
        val s = socket(lingerMs = 100)
        val f = pool.submit<Map<String, RawState>> { s.snapshot(listOf("switch.b"), 3000) }
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, """{"a":{}}""")  // unknown entity: an empty first event
        assertTrue(f.get(3, TimeUnit.SECONDS).isEmpty())
        waitUntil("closed after the linger") { w.closed && !s.connected }
    }

    @Test fun refusedTokenIsNotRetried() {
        val s = socket()
        val f = pool.submit<Map<String, RawState>> { s.snapshot(listOf("switch.b"), 3000) }
        val w = nextWire()
        w.expect("auth")
        w.push("""{"type":"auth_invalid","message":"Invalid access token or password"}""")
        val e = assertThrows(ExecutionException::class.java) { f.get(3, TimeUnit.SECONDS) }
        assertTrue(e.cause is HaSocket.AuthRejected)
        assertThrows(HaSocket.AuthRejected::class.java) { s.snapshot(listOf("switch.b"), 1000) }
        assertEquals("no second login with the same token", 1, opens.get())
    }

    @Test fun callSendsTogetherAndKeepsTheOrder() {
        val s = socket()
        val f = pool.submit<List<HaSocket.Reply>> {
            s.call(listOf(JSONObject().put("type", "config/area_registry/list"), JSONObject().put("type", "config/floor_registry/list")), 3000)
        }
        val w = nextWire()
        w.handshake()
        val a = w.expect("config/area_registry/list")
        val b = w.expect("config/floor_registry/list")
        assertTrue(b.getInt("id") > a.getInt("id"))
        // Answered in the other order; the second fails (e.g. an older Home Assistant without floors).
        w.push("""{"id":${b.getInt("id")},"type":"result","success":false,"error":{"code":"unknown_command","message":"Unknown command."}}""")
        w.result(a, """[{"area_id":"lounge","name":"Stube","floor_id":null}]""")
        val r = f.get(3, TimeUnit.SECONDS)
        assertEquals(1, (r[0].result as JSONArray).length())
        assertNull(r[0].error)
        assertEquals("unknown_command: Unknown command.", r[1].error)
    }

    @Test fun openWatchesAnswerWithoutNetwork() {
        val s = socket()
        val h = s.watch(listOf("light.a"), {})
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, A_ON)
        waitUntil("ready") { s.cached(listOf("light.a")) != null }
        assertEquals(100, s.cached(listOf("light.a"))!!.getValue("light.a").level)
        assertEquals("on", s.cachedRaw("light.a")!!.state)
        assertNull("not every id is watched", s.cached(listOf("light.a", "switch.b")))
        assertNull(w.next(150))
        h.close()
    }

    @Test fun aBrokenEntityDoesNotBreakTheConnection() {
        val s = socket(map = { id, raws -> if (id == "light.bad") throw IllegalStateException("bug") else mapper(id, raws) })
        val got = LinkedBlockingQueue<EntityState>()
        val h = s.watch(listOf("light.a", "light.bad"), got::put)
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, """{"a":{"light.a":{"s":"off","a":{},"c":"01J1","lc":1.0},"light.bad":{"s":"on","a":{},"c":"01J2","lc":1.0}}}""")
        assertEquals("light.a", take(got).id)
        w.event(sub, """{"c":{"light.a":{"+":{"s":"on","lc":2.0}}}}""")
        assertEquals("on", take(got).display)
        assertTrue(s.connected)
        assertEquals(1, opens.get())
        h.close()
    }

    @Test fun quietConnectionIsPingedAndReplacedWithoutPong() {
        val s = socket(idlePingMs = 100, pongMs = 150)
        val h = s.watch(listOf("light.a"), {})
        val w = nextWire()
        w.handshake()
        val sub = w.expect("subscribe_entities")
        w.result(sub)
        w.event(sub, A_ON)
        w.expect("ping")  // no pong: the socket gives up on this connection
        val w2 = nextWire()
        w2.handshake()
        w2.expect("subscribe_entities")
        assertTrue(w.closed)
        h.close()
    }
}
