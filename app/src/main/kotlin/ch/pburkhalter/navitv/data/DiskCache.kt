package ch.pburkhalter.navitv.data

import ch.pburkhalter.navitv.core.net.Tls
import java.io.File

/**
 * Downloaded image bytes on disk, so a new process does not fetch every poster, logo and backdrop again (Jellyfin's
 * image URLs carry the picture's tag, so they never change). Files are named by the URL's hash (no URL, token or
 * title on disk), written atomically, and the least recently used ones go when the cache passes [maxBytes]. Worker
 * threads only (disk I/O). No Android classes.
 */
class DiskCache(private val dir: File, private val maxBytes: Long) {
    private val lock = Any()
    /** Bytes on disk; counted on first use. */
    private var size = -1L

    fun get(key: String): ByteArray? {
        val f = file(key)
        val bytes = try { f.readBytes() } catch (e: Exception) { return null }
        // Recently used: kept longest.
        f.setLastModified(System.currentTimeMillis())
        return bytes
    }

    fun put(key: String, bytes: ByteArray) {
        val f = file(key)
        var tmp: File? = null
        try {
            dir.mkdirs()
            // Its own name: the same picture may arrive twice at once (two sizes of one URL).
            tmp = File.createTempFile(f.name, ".tmp", dir).apply { writeBytes(bytes) }
            synchronized(lock) {
                val old = if (f.isFile) f.length() else 0L
                if (!tmp.renameTo(f)) { tmp.delete(); return }
                if (size < 0) size = count() else size += bytes.size - old
                if (size > maxBytes) trim()
            }
        } catch (e: Exception) { tmp?.delete() }
    }

    private fun file(key: String) = File(dir, Tls.sha1Hex(key))

    /** The cache's size; drops what a killed process left half-written. */
    private fun count(): Long {
        val (tmp, files) = (dir.listFiles() ?: return 0L).partition { it.name.endsWith(".tmp") }
        val old = System.currentTimeMillis() - 60_000
        tmp.filter { it.lastModified() < old }.forEach { it.delete() }
        return files.sumOf { it.length() }
    }

    /** Down to 3/4 of [maxBytes], oldest use first (so the next pictures do not trim again at once). */
    private fun trim() {
        val files = dir.listFiles()?.filter { !it.name.endsWith(".tmp") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes * 3 / 4) break
            val n = f.length()
            if (f.delete()) total -= n
        }
        size = total
    }

}
