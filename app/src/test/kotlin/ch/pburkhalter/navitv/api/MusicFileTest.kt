package ch.pburkhalter.navitv.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review 2026-11-28 (security): the own music file must be an audio file, by its first bytes. */
class MusicFileTest {
    private fun audio(vararg b: Int) = MusicFile.isAudio(ByteArray(b.size) { b[it].toByte() }, b.size)
    private fun audio(s: String) = MusicFile.isAudio(s.toByteArray(Charsets.ISO_8859_1), s.length)

    @Test fun audioFiles() {
        assertTrue(audio("\u0000\u0000\u0000\u0020ftypM4A "))
        assertTrue(audio("ID3\u0004\u0000"))
        assertTrue(audio(0xFF, 0xFB, 0x90, 0x00))
        assertTrue(audio(0xFF, 0xF1, 0x50, 0x80))
        assertTrue(audio("OggS\u0000\u0002"))
        assertTrue(audio("fLaC\u0000\u0000"))
        assertTrue(audio("RIFF\u0024\u0000\u0000\u0000WAVE"))
    }

    @Test fun otherFilesAreRefused() {
        assertFalse(audio("<html><body>"))
        assertFalse(audio(0x89, 0x50, 0x4E, 0x47))
        assertFalse(audio(0xFF, 0xD8, 0xFF, 0xE0))
        assertFalse(audio("RIFF\u0024\u0000\u0000\u0000AVI "))
        assertFalse(audio("PK\u0003\u0004"))
        assertFalse(audio("ID"))
        assertFalse(MusicFile.isAudio(ByteArray(0), 0))
    }
}
