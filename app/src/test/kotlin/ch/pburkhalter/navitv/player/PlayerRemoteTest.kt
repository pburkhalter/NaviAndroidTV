package ch.pburkhalter.navitv.player

import ch.pburkhalter.navitv.api.TrackArg
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The control API's track choices in the player (player/PlayerRemote): by index or language, and at the start. */
class PlayerRemoteTest {
    private fun track(i: Int, lang: String?, default: Boolean = false, forced: Boolean = false, sdh: Boolean = false,
                      picture: Boolean = false, title: String? = null) =
        MediaTrack(i, "label $i", lang, default, null, 0, forced, sdh, false, picture, title)

    private val audio = listOf(track(1, "ger"), track(2, "eng", default = true), track(3, "eng", title = "Director's commentary"))
    private val subs = listOf(track(4, "ger", forced = true), track(5, "ger", picture = true), track(6, "ger"), track(7, "eng", sdh = true))

    private fun src() = PlaybackSource("i", "http://s/v", emptyMap(), PlayMethod.DIRECT_PLAY, 0, 600_000, "Film",
        audioTracks = audio, subtitleTracks = subs, audioIndex = 2, subtitleIndex = -1)

    @Test fun byIndex() {
        assertEquals(3, PlayerRemote.pick(audio, TrackArg.Index(3), subtitles = false))
        assertNull(PlayerRemote.pick(audio, TrackArg.Index(9), subtitles = false))
        assertEquals(5, PlayerRemote.pick(subs, TrackArg.Index(5), subtitles = true))
    }

    @Test fun byLanguage() {
        // 639-1 asked, 639-2/B in the file; the default-flagged one, never the commentary.
        assertEquals(1, PlayerRemote.pick(audio, TrackArg.Language("de"), subtitles = false))
        assertEquals(2, PlayerRemote.pick(audio, TrackArg.Language("en"), subtitles = false))
        assertNull(PlayerRemote.pick(audio, TrackArg.Language("fr"), subtitles = false))
        // Subtitles: a full text track before the forced one and the picture one.
        assertEquals(6, PlayerRemote.pick(subs, TrackArg.Language("de"), subtitles = true))
        // Only SDH in English: that one.
        assertEquals(7, PlayerRemote.pick(subs, TrackArg.Language("en"), subtitles = true))
        assertNull(PlayerRemote.pick(subs, TrackArg.Off, subtitles = true))
    }

    @Test fun commentaryOnlyWhenNothingElse() {
        val only = listOf(track(3, "eng", title = "Commentary"))
        assertEquals(3, PlayerRemote.pick(only, TrackArg.Language("en"), subtitles = false))
    }

    @Test fun wishesAtTheStart() {
        val base = TrackChoice(2, -1)
        val w = PlayerRemote.wished(src(), TrackArg.Language("de"), TrackArg.Language("de"), base)
        assertEquals(1, w.audio)
        assertEquals(6, w.subtitle)
        // What the item does not have keeps the person's defaults.
        val missing = PlayerRemote.wished(src(), TrackArg.Language("fr"), TrackArg.Index(99), base)
        assertEquals(2, missing.audio)
        assertEquals(-1, missing.subtitle)
        assertEquals(-1, PlayerRemote.wished(src(), null, TrackArg.Off, TrackChoice(2, 6)).subtitle)
    }

    @Test fun extras() {
        for (t in listOf(TrackArg.Index(2), TrackArg.Language("de"), TrackArg.Off)) assertEquals(t, PlayerRemote.wish(PlayerRemote.extra(t)))
        assertNull(PlayerRemote.wish(null))
        assertNull(PlayerRemote.extra(null))
    }

    @Test fun shortLanguage() {
        assertEquals("de", Langs.short("ger"))
        assertEquals("de", Langs.short("de-CH"))
        assertEquals("en", Langs.short("eng"))
        assertNull(Langs.short("und"))
    }
}
