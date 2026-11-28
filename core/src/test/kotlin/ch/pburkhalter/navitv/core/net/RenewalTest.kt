package ch.pburkhalter.navitv.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** One token renewal shared by every caller while it runs, its failure too (Spotify, PlayStation, Nintendo). */
class RenewalTest {
    /**
     * Four callers at once (Spotify's four shelves): the renewal goes on only once all four have asked for it (and a
     * moment more), so the other three wait for the first one's.
     */
    private fun fourAtOnce(renewal: Renewal, renew: () -> String): List<Result<String>> {
        val pool = Executors.newFixedThreadPool(4)
        val asked = CountDownLatch(4)
        try {
            val futures = (1..4).map {
                pool.submit<Result<String>> {
                    asked.countDown()
                    runCatching { renewal.run { asked.await(5, TimeUnit.SECONDS); Thread.sleep(150); renew() } }
                }
            }
            return futures.map { it.get(10, TimeUnit.SECONDS) }
        } finally { pool.shutdownNow() }
    }

    @Test fun aFailureIsSharedNotRetried() {
        val renewal = Renewal()
        val calls = AtomicInteger()
        val failure = IOException("timeout")
        val results = fourAtOnce(renewal) { calls.incrementAndGet(); throw failure }
        assertEquals(1, calls.get())
        results.forEach { r -> assertSame(failure, r.exceptionOrNull()) }
    }

    @Test fun aTokenIsShared() {
        val renewal = Renewal()
        val calls = AtomicInteger()
        val results = fourAtOnce(renewal) { calls.incrementAndGet(); "token" }
        assertEquals(1, calls.get())
        results.forEach { assertEquals("token", it.getOrThrow()) }
    }

    @Test fun aLaterCallRenewsAgain() {
        val renewal = Renewal()
        val calls = AtomicInteger()
        assertTrue(runCatching { renewal.run { calls.incrementAndGet(); throw AuthExpired("refused") } }.exceptionOrNull() is AuthExpired)
        assertEquals("second", renewal.run { calls.incrementAndGet(); "second" })
        assertEquals(2, calls.get())
    }
}
