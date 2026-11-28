package ch.pburkhalter.navitv.data

import android.util.AtomicFile
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * The config and secrets files: written through [AtomicFile] (fsync, then rename), so a power cut leaves the old or the
 * new state, never half of one. A file that cannot be read is never overwritten: it is kept as `<name>.bad-<time>`.
 */
internal object JsonFiles {
    private const val TAG = "NaviConfig"

    /**
     * The document in [file], or null when there is none (or it was unreadable and has been kept aside). [AtomicFile]
     * restores its backup of an interrupted write first; the older writer's `<name>.tmp` (written, never renamed) is the
     * last try.
     */
    fun read(file: File): JSONObject? {
        val text = try {
            String(AtomicFile(file).readFully(), Charsets.UTF_8)
        } catch (e: FileNotFoundException) {
            null
        } catch (e: IOException) {
            keepAside(file, "unreadable (${e.message})")
            null
        }
        if (text != null) {
            try { return JSONObject(text) } catch (e: Exception) { keepAside(file, "does not parse") }
        }
        val tmp = File(file.path + ".tmp")
        if (!tmp.isFile) return null
        return try {
            JSONObject(tmp.readText()).also { Log.w(TAG, "${file.name}: restored from ${tmp.name}") }
        } catch (e: Exception) { null }
    }

    /** Moves [file] to `<name>.bad-<time>` so nothing writes over it ([why] goes to the log). */
    fun keepAside(file: File, why: String) {
        if (!file.exists()) return
        val bad = File(file.path + ".bad-" + System.currentTimeMillis())
        if (file.renameTo(bad)) Log.w(TAG, "${file.name} $why: kept as ${bad.name}")
        else Log.e(TAG, "${file.name} $why and cannot be moved aside")
    }

    /** Writes [text] durably; throws [IOException] when that fails (the old file stays then). */
    fun write(file: File, text: String) {
        val af = AtomicFile(file)
        val out = af.startWrite()
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
        } catch (e: IOException) {
            af.failWrite(out)
            throw e
        }
        af.finishWrite(out)
    }
}

/**
 * Puts an uploaded file in place of [dest] in one step (a rename on the same file system; readers of the old file keep
 * it until they close it), else through a copy next to it.
 */
internal fun moveInto(upload: File, dest: File) {
    if (upload.renameTo(dest)) return
    val tmp = File(dest.path + ".tmp")
    upload.copyTo(tmp, overwrite = true)
    if (!tmp.renameTo(dest)) { tmp.delete(); throw java.io.IOException("cannot store ${dest.name}") }
}
