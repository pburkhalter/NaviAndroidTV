package ch.pburkhalter.navitv.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class DiskCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun fileOf(dir: File, key: String) =
        File(dir, MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })

    @Test fun keepsBytesByUrl() {
        val dir = tmp.newFolder("img")
        val c = DiskCache(dir, 10_000)
        assertNull(c.get("https://x/a.jpg"))
        c.put("https://x/a.jpg", ByteArray(100) { 1 })
        assertArrayEquals(ByteArray(100) { 1 }, c.get("https://x/a.jpg"))
        // Names are hashes: no URL (or a token in one) on disk.
        assertTrue(fileOf(dir, "https://x/a.jpg").isFile)
    }

    @Test fun dropsTheLeastRecentlyUsed() {
        val dir = tmp.newFolder("img")
        val c = DiskCache(dir, 1000)
        for ((i, k) in listOf("u0", "u1", "u2").withIndex()) {
            c.put(k, ByteArray(300))
            fileOf(dir, k).setLastModified(1_000_000L + i * 1000)
        }
        // Used now: the newest.
        assertNotNull(c.get("u0"))
        // 4 × 300 > 1000: down to ≤ 750, the least recently used first (u1, u2).
        c.put("u3", ByteArray(300))
        assertTrue(dir.listFiles()!!.sumOf { it.length() } <= 750)
        assertNull(c.get("u1"))
        assertNull(c.get("u2"))
        assertNotNull(c.get("u0"))
        assertNotNull(c.get("u3"))
    }
}
