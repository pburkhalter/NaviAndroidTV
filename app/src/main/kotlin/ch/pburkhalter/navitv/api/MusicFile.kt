package ch.pburkhalter.navitv.api

import android.content.Context
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.moveInto
import java.io.File
import java.net.URLDecoder

/** An own background music file (only on the box, never in the repo). */
object MusicFile {
    fun file(app: Context): File? = File(app.filesDir, "music_custom.bin").takeIf { it.isFile && it.length() > 0 }

    /**
     * Takes over [upload] (the request's body on disk, see [HttpServer]) as the own music file; false (nothing changes)
     * when it is no audio file by its first bytes ([isAudio]).
     */
    fun save(app: Context, upload: File, name: String): Boolean {
        val head = ByteArray(12)
        val n = try { upload.inputStream().use { it.read(head) } } catch (e: java.io.IOException) { return false }
        if (!isAudio(head, n)) return false
        moveInto(upload, File(app.filesDir, "music_custom.bin"))
        val title = try { URLDecoder.decode(name, "UTF-8") } catch (e: Exception) { name }
        Bg.onMain { Config.get(app).musicName = title }
        return true
    }

    /**
     * An audio file the player takes, by its first [n] bytes of [b]: MP4/M4A (`ftyp` at 4), MP3 (an ID3 tag or an MPEG
     * frame; ADTS AAC has the same sync), Ogg, FLAC, WAV (RIFF … WAVE).
     */
    internal fun isAudio(b: ByteArray, n: Int): Boolean {
        fun at(i: Int, s: String) = n >= i + s.length && s.indices.all { b[i + it] == s[it].code.toByte() }
        return at(4, "ftyp") || at(0, "ID3") || at(0, "OggS") || at(0, "fLaC") || at(0, "RIFF") && at(8, "WAVE") ||
            n >= 2 && b[0] == 0xFF.toByte() && (b[1].toInt() and 0xE0) == 0xE0
    }

    fun remove(app: Context) {
        File(app.filesDir, "music_custom.bin").delete()
        Bg.onMain { Config.get(app).musicName = null }
    }
}
