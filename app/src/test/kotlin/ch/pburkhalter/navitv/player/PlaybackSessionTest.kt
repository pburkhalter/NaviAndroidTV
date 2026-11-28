package ch.pburkhalter.navitv.player

import android.media.MediaPlayer
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackFallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionTest {

    @Test
    fun opensPreparesAndAsksTheActivity() {
        val r = Rig()
        assertTrue(r.session.open(null))
        assertTrue(r.engine.opened)
        assertEquals(1, r.engine.prepares)
        assertFalse(r.session.prepared)
        r.engine.dur = 123_000
        r.engine.trackList = listOf(Engine.Track(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO, "und"),
            Engine.Track(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO, "de"), Engine.Track(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO, "en"))
        r.engine.say { onPrepared() }
        assertTrue(r.session.prepared)
        assertEquals(listOf("prepared"), r.listener.calls)
        assertEquals(123_000, r.session.durationMs)
        assertEquals(listOf(1, 2), r.session.localAudio.toList())
        assertTrue(r.session.hasVideo)
        assertFalse(r.session.begun)
        assertTrue(r.reports.isEmpty())
    }

    @Test
    fun audioOnlyFileHasNoVideo() {
        val r = Rig()
        r.session.open(null)
        r.engine.trackList = listOf(Engine.Track(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO, "de"))
        r.engine.say { onPrepared() }
        assertFalse(r.session.hasVideo)
    }

    @Test
    fun beginStartsReportsAndProgressEveryTenSeconds() {
        val r = Rig().playing()
        assertTrue(r.engine.playing)
        assertTrue(r.session.begun)
        assertTrue(r.session.started)
        assertTrue(r.session.moving)
        assertEquals(listOf("START 0"), r.events())
        r.engine.pos = 9_000
        r.timers.advance(9_999)
        assertEquals(1, r.reports.size)
        r.engine.pos = 10_000
        r.timers.advance(1)
        assertEquals(listOf("START 0", "PROGRESS 10000"), r.events())
        r.engine.pos = 20_000
        r.timers.advance(10_000)
        assertEquals("PROGRESS 20000", r.events().last())
    }

    @Test
    fun beginAtResumePointSeeksAndShowsTheTargetUntilTheSeekCompletes() {
        val r = Rig(startAt = 95_000)
        r.session.open(null)
        r.engine.say { onPrepared() }
        r.engine.pos = 0
        r.session.begin(95_000)
        assertEquals(listOf(95_000L), r.engine.seeks)
        r.engine.pos = 3 // the platform still reports the old position
        assertTrue(r.session.seeking)
        assertFalse(r.session.moving)
        assertEquals(95_000, r.session.position())
        assertEquals("START 95000", r.events().single())
        r.engine.pos = 95_040
        r.engine.say { onSeekComplete() }
        assertFalse(r.session.seeking)
        assertEquals(95_040, r.session.position())
        assertEquals("seekComplete", r.listener.calls.last())
    }

    @Test
    fun resumeIsAskedOnlyBetweenStartAndEnd() {
        assertTrue(Rig(startAt = 95_000).session.resumable)
        assertFalse(Rig(startAt = 4_000).session.resumable)
        assertFalse(Rig(startAt = 595_000).session.resumable) // 10 s before the end of 600 s
        assertTrue(Rig(source(durationMs = 0), startAt = 95_000).session.resumable) // length unknown
    }

    @Test
    fun pauseAndResumeReportAndKeepTheSessionAliveWhilePaused() {
        val r = Rig().playing()
        r.engine.pos = 4_000
        assertTrue(r.session.pause())
        assertFalse(r.engine.playing)
        assertTrue(r.session.paused)
        assertFalse(r.session.moving)
        assertFalse(r.session.pause()) // already paused
        assertEquals("PAUSE 4000 paused", r.events().last())
        // Paused: no PROGRESS after 10 s, one after 4 min (Jellyfin ends a session after 5 min without one).
        r.timers.advance(10_000)
        assertEquals(2, r.reports.size)
        r.timers.advance(PlaybackSession.PAUSED_PROGRESS_MS - 10_000)
        assertEquals("PROGRESS 4000 paused", r.events().last())
        assertTrue(r.session.canResume)
        assertTrue(r.session.resume())
        assertTrue(r.engine.playing)
        assertEquals("RESUME 4000", r.events().last())
        r.timers.advance(PlaybackSession.PROGRESS_MS)
        assertEquals("PROGRESS 4000", r.events().last())
    }

    @Test
    fun pauseTheEngineRefusesChangesNothing() {
        val r = Rig().playing()
        r.engine.failPause = true
        assertFalse(r.session.pause())
        assertFalse(r.session.paused)
        assertEquals(1, r.reports.size)
    }

    @Test
    fun nothingPausesBeforeItBegan() {
        val r = Rig()
        r.session.open(null)
        r.engine.say { onPrepared() }
        assertFalse(r.session.pause())
        assertFalse(r.session.resume())
        assertTrue(r.reports.isEmpty())
    }

    @Test
    fun seekStaysInsideTheStream() {
        val r = Rig().playing()
        assertTrue(r.session.seek(-5_000))
        assertEquals(0L, r.engine.seeks.last())
        assertTrue(r.session.seek(10_000_000))
        assertEquals(599_000L, r.engine.seeks.last()) // a second before the end
        assertEquals(599_000, r.session.position())
    }

    @Test
    fun bufferingStopsTheClockAndTellsTheActivity() {
        val r = Rig().playing()
        r.listener.calls.clear()
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START) }
        assertTrue(r.session.buffering)
        assertFalse(r.session.moving)
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_END) }
        assertFalse(r.session.buffering)
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) }
        assertTrue(r.session.firstFrame)
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_NOT_SEEKABLE) }
        assertFalse(r.session.seekable)
        assertEquals(listOf("buffering true", "changed", "buffering false", "changed", "firstFrame", "changed", "changed"),
            r.listener.calls)
    }

    @Test
    fun completionKeepsTheEndAsPosition() {
        val r = Rig().playing()
        r.engine.pos = 1_234 // NuPlayer reports an old position after the end
        r.engine.say { onCompletion() }
        assertTrue(r.session.completed)
        assertEquals(600_000, r.session.position())
        assertEquals("completed", r.listener.calls.last())
        r.session.stop()
        assertEquals("STOP 600000", r.events().last())
    }

    @Test
    fun stopIsSentOnceAtThePosition() {
        val r = Rig().playing()
        r.engine.pos = 42_000
        r.session.stop()
        r.session.stop()
        assertEquals(listOf("START 0", "STOP 42000"), r.events())
        assertFalse(r.session.started)
        // No PROGRESS after a STOP.
        r.timers.advance(60_000)
        assertEquals(2, r.reports.size)
    }

    @Test
    fun directPlayThatNeverStartedHasNoStop() {
        val r = Rig(startAt = 30_000)
        r.session.open(null)
        r.session.stop()
        assertTrue(r.reports.isEmpty())
    }

    @Test
    fun serverStreamThatNeverStartedStopsAtItsStart() {
        // The server's transcode runs from the first request: Back while it loads still ends it, and the resume
        // point stays where it was.
        val r = Rig(source(PlayMethod.TRANSCODE), startAt = 30_000)
        r.session.open(null)
        r.session.stop()
        assertEquals(listOf("STOP 30000"), r.events())
    }

    @Test
    fun errorsAreWordedByKind() {
        fun failureFor(what: Int, extra: Int, prepared: Boolean): PlaybackSession.Failure? {
            // The server's own transcode: no fallback step, every error shows (FallbackTest has the steps).
            val r = Rig(source(PlayMethod.TRANSCODE))
            r.session.open(null)
            if (prepared) r.engine.say { onPrepared() }
            r.engine.say { onError(what, extra) }
            return r.listener.failure
        }
        assertEquals(PlaybackSession.Failure.NETWORK, failureFor(1, MediaPlayer.MEDIA_ERROR_IO, true))
        assertEquals(PlaybackSession.Failure.NETWORK, failureFor(1, MediaPlayer.MEDIA_ERROR_TIMED_OUT, true))
        assertEquals(PlaybackSession.Failure.FORMAT, failureFor(1, MediaPlayer.MEDIA_ERROR_UNSUPPORTED, false))
        assertEquals(PlaybackSession.Failure.FORMAT, failureFor(1, MediaPlayer.MEDIA_ERROR_MALFORMED, true))
        assertEquals(PlaybackSession.Failure.OPEN, failureFor(1, -2147483648, false))
        assertEquals(PlaybackSession.Failure.UNKNOWN, failureFor(1, -2147483648, true))
        assertEquals(PlaybackSession.Failure.UNKNOWN, failureFor(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0, false))
    }

    @Test
    fun failedStopUsesTheLastKnownPositionAndIsMarked() {
        val r = Rig().playing()
        r.engine.pos = 7_000
        r.session.position()
        r.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_IO) }
        assertEquals("1/${MediaPlayer.MEDIA_ERROR_IO}", r.listener.code)
        r.engine.pos = 0 // what a player in its error state might say
        r.session.stop(failed = true)
        assertEquals("STOP 7000 failed", r.events().last())
    }

    @Test
    fun openThatThePlatformRefusesFails() {
        val r = Rig(source(PlayMethod.TRANSCODE))
        r.engine.failOpen = true
        assertFalse(r.session.open(null))
        assertEquals(PlaybackSession.Failure.FORMAT, r.listener.failure)
        assertEquals(0, r.engine.prepares)
        // The file as it is: the server may stream it instead.
        val file = Rig()
        file.engine.failOpen = true
        assertFalse(file.session.open(null))
        assertEquals(listOf("fallback REMUX"), file.listener.calls)
        assertEquals(0, file.timers.pending())
    }

    @Test
    fun reportsCarryTheTracksThatPlay() {
        val r = Rig(source(audio = listOf(MediaTrack(1, "Deutsch"), MediaTrack(2, "English")),
            subs = listOf(MediaTrack(3, "Deutsch")), subtitleIndex = 3)).playing()
        assertEquals(1, r.reports.last().audioIndex)
        assertEquals(3, r.reports.last().subtitleIndex)
        r.session.audio = 2
        r.session.subtitle = -1
        r.session.stop()
        assertEquals(2, r.reports.last().audioIndex)
        assertEquals(-1, r.reports.last().subtitleIndex)
        // A source without tracks of its own: nothing to report.
        val plain = Rig().playing()
        assertNull(plain.reports.last().audioIndex)
        assertNull(plain.reports.last().subtitleIndex)
    }

    @Test
    fun aFailedTrackChangeStartsTheReportsAgain() {
        val r = Rig().playing()
        r.engine.pos = 50_000
        r.session.stop()
        r.session.restartReports()
        assertEquals(listOf("START 0", "STOP 50000", "START 50000"), r.events())
        r.timers.advance(PlaybackSession.PROGRESS_MS)
        assertEquals(PlaybackEvent.PROGRESS, r.reports.last().event)
    }

    @Test
    fun releaseEndsEventsTimersAndReports() {
        val r = Rig().playing()
        r.session.release()
        assertTrue(r.engine.released)
        assertTrue(r.session.released)
        assertFalse(r.session.prepared)
        assertEquals(0, r.timers.pending())
        r.timers.advance(60_000)
        assertEquals(1, r.reports.size)
        r.listener.calls.clear()
        // A stale callback of the platform (queued before the release) goes nowhere.
        r.session.onCompletion()
        r.session.onError(1, MediaPlayer.MEDIA_ERROR_IO)
        assertTrue(r.listener.calls.isEmpty())
        assertFalse(r.session.seek(1_000))
    }

    @Test
    fun videoSizeIsPassedOnOnlyWhenKnown() {
        val r = Rig().playing()
        r.listener.calls.clear()
        r.engine.say { onVideoSize(0, 0) }
        r.engine.say { onVideoSize(1920, 800) }
        assertEquals(listOf("video 1920x800"), r.listener.calls)
    }

    // ---- probe -----------------------------------------------------------------------------------------------------

    @Test
    fun noProbeWhenItPreparesInTime() {
        val r = Rig(probeStatus = 404)
        r.session.open(null)
        r.timers.advance(2_000)
        r.engine.say { onPrepared() }
        r.timers.advance(60_000)
        assertEquals(0, r.probes)
        assertNull(r.listener.failure)
    }

    @Test
    fun aMissingFileFailsAtOnce() {
        val r = Rig(probeStatus = 404)
        r.session.open(null)
        r.timers.advance(PlaybackSession.PROBE_AFTER_MS)
        assertEquals(1, r.probes)
        assertEquals(PlaybackSession.Failure.MISSING, r.listener.failure)
        assertEquals("HTTP 404", r.listener.code)
    }

    @Test
    fun aRefusedTokenAndAnUnreachableServerFail() {
        val denied = Rig(probeStatus = 401)
        denied.session.open(null)
        denied.timers.advance(PlaybackSession.PROBE_AFTER_MS)
        assertEquals(PlaybackSession.Failure.DENIED, denied.listener.failure)
        val gone = Rig(probeStatus = StreamProbe.UNREACHABLE)
        gone.session.open(null)
        gone.timers.advance(PlaybackSession.PROBE_AFTER_MS)
        assertEquals(PlaybackSession.Failure.SERVER, gone.listener.failure)
        assertEquals("", gone.listener.code)
    }

    @Test
    fun aSlowServerIsAskedAgainAFewTimes() {
        val r = Rig(probeStatus = StreamProbe.NO_ANSWER)
        r.session.open(null)
        r.timers.advance(PlaybackSession.PROBE_AFTER_MS + 60_000)
        assertEquals(PlaybackSession.PROBE_MAX, r.probes)
        assertNull(r.listener.failure)
    }

    @Test
    fun aHealthyAnswerLeavesItToThePlatform() {
        val r = Rig(probeStatus = 206)
        r.session.open(null)
        r.timers.advance(60_000)
        assertEquals(1, r.probes)
        assertNull(r.listener.failure)
    }
}

class TrackChangeTest {

    @Test
    fun anErrorOfTheRetiringStreamIsHeldWhileTheNewOneComes() {
        val r = Rig(source(PlayMethod.TRANSCODE)).playing()
        r.engine.pos = 30_000
        r.session.stop() // the track change asks the library for a new stream
        r.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_IO) } // the server ended the old transcode
        assertNull(r.listener.failure)
        assertTrue(r.listener.calls.none { it.startsWith("failed") })
        r.engine.pos = 0 // what the player says in its error state
        assertEquals(30_000, r.session.position())
    }

    @Test
    fun aHeldErrorIsToldWhenTheTrackChangeFails() {
        val r = Rig(source(PlayMethod.TRANSCODE)).playing()
        r.session.stop()
        r.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_IO) }
        assertFalse(r.session.restartReports())
        assertEquals(PlaybackSession.Failure.NETWORK, r.listener.failure)
        assertEquals(listOf("START 0", "STOP 0"), r.events()) // no START for a stream that is gone
    }

    @Test
    fun noPauseOrResumeReportsForAStoppedStream() {
        // Jellyfin would register the stopped session again.
        val r = Rig(source(PlayMethod.TRANSCODE)).playing()
        r.session.stop()
        assertTrue(r.session.pause())
        assertTrue(r.session.resume())
        assertEquals(listOf("START 0", "STOP 0"), r.events())
        r.timers.advance(PlaybackSession.PAUSED_PROGRESS_MS)
        assertEquals(2, r.reports.size)
        // The change failed: the stream plays on and reports again.
        assertTrue(r.session.restartReports())
        assertTrue(r.session.pause())
        assertEquals(listOf("START 0", "STOP 0", "START 0", "PAUSE 0 paused"), r.events())
    }
}

/** A stream that does not play as the server sent it asks for one that keeps less of the file (owner's box, 2026-11-24). */
class FallbackTest {
    private val video = Engine.Track(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO, "und")
    private val sound = Engine.Track(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO, "ger")
    private val text = Engine.Track(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT, "ger")
    /** The episode of the box: MKV, H.264, two E-AC3 5.1 tracks the server lists. */
    private val eac3 = listOf(MediaTrack(1, "Deutsch · E-AC3 5.1", "ger", true), MediaTrack(2, "English · E-AC3 5.1", "eng"))

    private fun prepared(r: Rig, vararg tracks: Engine.Track): Rig {
        r.session.open(null)
        r.engine.trackList = tracks.toList()
        r.engine.say { onPrepared() }
        return r
    }

    @Test
    fun aFileWhoseSoundTheReaderSkipsFallsBackBeforeItStarts() {
        // Android 12's MatroskaExtractor drops A_EAC3: the platform lists the video and a subtitle, no audio.
        val r = prepared(Rig(source(audio = eac3, width = 1920), startAt = 1_234_000), video, text)
        assertEquals(listOf("fallback REMUX"), r.listener.calls)
        assertEquals(PlaybackSession.Failure.FORMAT, r.listener.fallbackFailure)
        assertTrue(r.listener.why.startsWith("no audio track"))
        assertFalse(r.session.begun)
        assertFalse(r.engine.playing)
        assertEquals(0, r.timers.pending()) // no probe, no watch, no progress
        // A whole file that never started has no STOP (no job on the server); the resume point stays.
        r.session.stop(failed = true)
        assertTrue(r.reports.isEmpty())
        assertEquals(1_234_000, r.session.lastPosition)
    }

    @Test
    fun theSameAtTheLastStepPlaysAnyway() {
        val r = prepared(Rig(source(PlayMethod.TRANSCODE, audio = eac3, width = 1920), fallback = PlaybackFallback.TRANSCODE), video)
        assertEquals(listOf("prepared"), r.listener.calls)
    }

    @Test
    fun aServerStreamThatListsNoTracksIsNoMissingTrack() {
        // HLS: the platform lists none of the main tracks (or only a subtitle or metadata one).
        assertEquals(listOf("prepared"), prepared(Rig(source(PlayMethod.DIRECT_STREAM, audio = eac3, width = 1920))).listener.calls)
        assertEquals(listOf("prepared"), prepared(Rig(source(PlayMethod.TRANSCODE, audio = eac3, width = 1920)), text).listener.calls)
        // An audio rendition of an HLS transcode without the video in the track list is not a missing video.
        assertEquals(listOf("prepared"), prepared(Rig(source(PlayMethod.TRANSCODE, audio = eac3, width = 1920)), sound).listener.calls)
        // A file whose sound and picture are both there plays; so does one the server lists no tracks for.
        assertEquals(listOf("prepared"), prepared(Rig(source(audio = eac3, width = 1920)), video, sound, text).listener.calls)
        assertEquals(listOf("prepared"), prepared(Rig(source(width = 1920)), video).listener.calls)
    }

    @Test
    fun aFileWhosePictureTheReaderSkipsFallsBack() {
        val r = prepared(Rig(source(audio = eac3, width = 1920)), sound)
        assertEquals(listOf("fallback REMUX"), r.listener.calls)
        assertEquals("no video track", r.listener.why)
        // Music without a picture (the server states no video) is no missing video.
        assertEquals(listOf("prepared"), prepared(Rig(source(audio = eac3)), sound).listener.calls)
    }

    @Test
    fun aPictureThePlatformCannotDecodeFallsBack() {
        // The emulator, the next episode: "Failed to create video/avc decoder", NuPlayer plays the sound alone and says
        // so (805); the screen kept the previous episode's last frame under the poster while the position ran.
        val r = Rig(source(audio = eac3, width = 1920)).playing()
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_VIDEO_NOT_PLAYING) }
        assertEquals("fallback REMUX", r.listener.calls.last())
        assertEquals(PlaybackSession.Failure.FORMAT, r.listener.fallbackFailure)
        assertEquals("video not playing", r.listener.why)
        // At the last step the error shows.
        val last = Rig(source(PlayMethod.TRANSCODE, width = 1920), fallback = PlaybackFallback.TRANSCODE).playing()
        last.engine.say { onInfo(MediaPlayer.MEDIA_INFO_VIDEO_NOT_PLAYING) }
        assertEquals("failed FORMAT", last.listener.calls.last())
    }

    @Test
    fun endlessBufferingAfterTheResumeSeekFallsBackAfterFifteenSeconds() {
        val r = Rig(source(audio = eac3, width = 1920), startAt = 95_000).playing(95_000)
        r.engine.pos = 95_000
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START) } // "buffer low, pausing..."
        r.timers.advance(PlaybackSession.STALL_MS - 1)
        assertTrue(r.listener.calls.none { it.startsWith("fallback") || it.startsWith("failed") })
        r.timers.advance(1)
        assertEquals("fallback REMUX", r.listener.calls.last())
        assertEquals(PlaybackSession.Failure.STALLED, r.listener.fallbackFailure)
        assertEquals("buffering for 15 s", r.listener.why)
        // The activity's closeSession: STOP marked failed at the position, so Jellyfin keeps the play state as it was.
        r.session.stop(failed = true)
        assertEquals(listOf("START 95000", "PROGRESS 95000", "STOP 95000 failed"), r.events())
        r.timers.advance(10 * 60_000)
        assertEquals(1, r.listener.calls.count { it.startsWith("fallback") })
    }

    @Test
    fun aPositionThatStandsStillWithoutBufferingIsAStallToo() {
        val r = Rig().playing()
        r.timers.advance(PlaybackSession.STALL_MS)
        assertEquals("fallback REMUX", r.listener.calls.last())
        assertEquals("no progress for 15 s", r.listener.why)
    }

    @Test
    fun playingNeverStallsAndShortBufferingIsFine() {
        val r = Rig().playing()
        for (i in 1..60) {
            r.engine.pos += 1_000
            r.timers.advance(1_000)
        }
        // Ten seconds of buffering (the NAS's disk waking), then it plays on.
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START) }
        r.timers.advance(10_000)
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_END) }
        for (i in 1..30) {
            r.engine.pos += 1_000
            r.timers.advance(1_000)
        }
        assertTrue(r.listener.calls.none { it.startsWith("fallback") || it.startsWith("failed") })
    }

    @Test
    fun thePersonsPauseNeverCounts() {
        val r = Rig().playing()
        r.engine.pos = 3_000
        r.timers.advance(5_000)
        assertTrue(r.session.pause())
        r.timers.advance(30 * 60_000)
        assertTrue(r.listener.calls.none { it.startsWith("fallback") || it.startsWith("failed") })
        // Resumed, the limit starts again from there.
        assertTrue(r.session.resume())
        r.timers.advance(PlaybackSession.STALL_MS - 1)
        assertTrue(r.listener.calls.none { it.startsWith("fallback") })
        r.timers.advance(1)
        assertEquals("fallback REMUX", r.listener.calls.last())
    }

    @Test
    fun theResumeQuestionNeverCounts() {
        val r = Rig(startAt = 95_000)
        r.session.open(null)
        r.engine.say { onPrepared() }
        r.timers.advance(10 * 60_000) // the person thinks about "Fortsetzen ab …"
        assertEquals(listOf("prepared"), r.listener.calls)
    }

    @Test
    fun aSeekGetsTheWholeLimit() {
        val r = Rig().playing()
        r.engine.pos = 5_000
        r.timers.advance(12_000)
        r.session.seek(200_000) // lands slowly
        r.timers.advance(PlaybackSession.STALL_MS - 1)
        assertTrue(r.listener.calls.none { it.startsWith("fallback") })
        r.timers.advance(1)
        assertEquals("seeking for 15 s", r.listener.why)
    }

    @Test
    fun aTranscodeGetsLongerAndThenTheErrorShows() {
        // The server's encoder restarts at the resume point: seconds of buffering are normal there.
        val r = Rig(source(PlayMethod.TRANSCODE), startAt = 95_000).playing(95_000)
        r.engine.pos = 95_000
        r.engine.say { onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START) }
        r.timers.advance(PlaybackSession.STALL_MS)
        assertTrue(r.listener.calls.none { it.startsWith("fallback") || it.startsWith("failed") })
        r.timers.advance(PlaybackSession.STALL_TRANSCODE_MS - PlaybackSession.STALL_MS)
        // The server's own transcode is final: the error view instead of an endless spinner.
        assertEquals("failed STALLED", r.listener.calls.last())
        assertTrue(r.listener.calls.none { it.startsWith("fallback") })
    }

    @Test
    fun theRemuxStepFallsBackToATranscodeAndThatOneFails() {
        val remux = Rig(source(PlayMethod.DIRECT_STREAM), fallback = PlaybackFallback.REMUX).playing()
        remux.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_UNSUPPORTED) }
        assertEquals("fallback TRANSCODE", remux.listener.calls.last())
        // A remux's I/O error is mostly the server's job failing: one more step.
        val io = Rig(source(PlayMethod.TRANSCODE), fallback = PlaybackFallback.REMUX).playing()
        io.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_IO) }
        assertEquals("fallback TRANSCODE", io.listener.calls.last())
        // The second failure as a transcode: the error view, with its reason and code.
        val last = Rig(source(PlayMethod.TRANSCODE), fallback = PlaybackFallback.TRANSCODE).playing()
        last.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_UNSUPPORTED) }
        assertEquals("failed FORMAT", last.listener.calls.last())
        assertEquals("1/${MediaPlayer.MEDIA_ERROR_UNSUPPORTED}", last.listener.code)
        val stalled = Rig(source(PlayMethod.TRANSCODE), fallback = PlaybackFallback.TRANSCODE).playing()
        stalled.timers.advance(PlaybackSession.STALL_TRANSCODE_MS)
        assertEquals("failed STALLED", stalled.listener.calls.last())
    }

    @Test
    fun aDirectPlayErrorFallsBackOnlyWhereAServerStreamHelps() {
        val format = Rig().playing()
        format.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_MALFORMED) }
        assertEquals("fallback REMUX", format.listener.calls.last())
        val died = Rig().playing()
        died.engine.say { onError(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0) }
        assertEquals("fallback REMUX", died.listener.calls.last())
        // The connection to a whole file broke: a remux reads the same file over the same network.
        val io = Rig().playing()
        io.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_IO) }
        assertEquals("failed NETWORK", io.listener.calls.last())
        // A missing file or a refused token is the same for every stream.
        val missing = Rig(probeStatus = 404)
        missing.session.open(null)
        missing.timers.advance(PlaybackSession.PROBE_AFTER_MS)
        assertEquals("failed MISSING", missing.listener.calls.last())
    }

    @Test
    fun onlyOneAnswerPerStream() {
        val r = Rig().playing()
        r.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_UNSUPPORTED) }
        r.engine.say { onError(1, MediaPlayer.MEDIA_ERROR_IO) }
        r.timers.advance(60_000)
        assertEquals(listOf("fallback REMUX"), r.listener.calls.filter { it.startsWith("fallback") || it.startsWith("failed") })
    }

    @Test
    fun aStreamThatNeverPreparesIsAStall() {
        // The server answers the probe but never sends the stream (no definite error to tell).
        val r = Rig(probeStatus = 206)
        r.session.open(null)
        r.timers.advance(PlaybackSession.PREPARE_MS - 1)
        assertTrue(r.listener.calls.none { it.startsWith("fallback") })
        r.timers.advance(1)
        assertEquals("fallback REMUX", r.listener.calls.last())
        assertEquals("not prepared for 30 s", r.listener.why)
        // A server stream's STOP for the job it never started.
        val hls = Rig(source(PlayMethod.DIRECT_STREAM), startAt = 60_000, probeStatus = 206, fallback = PlaybackFallback.REMUX)
        hls.session.open(null)
        hls.timers.advance(PlaybackSession.PREPARE_MS)
        assertEquals("fallback TRANSCODE", hls.listener.calls.last())
        hls.session.stop(failed = true)
        assertEquals(listOf("STOP 60000 failed"), hls.events())
    }

    @Test
    fun aPendingTrackChangeAndTheEndNeverStall() {
        val change = Rig(source(PlayMethod.TRANSCODE)).playing()
        change.session.stop() // the server ends this stream's job; its buffer runs dry
        change.engine.say { onInfo(MediaPlayer.MEDIA_INFO_BUFFERING_START) }
        change.timers.advance(10 * 60_000)
        assertTrue(change.listener.calls.none { it.startsWith("fallback") || it.startsWith("failed") })
        val end = Rig().playing()
        end.engine.say { onCompletion() }
        end.timers.advance(10 * 60_000)
        assertTrue(end.listener.calls.none { it.startsWith("fallback") || it.startsWith("failed") })
    }

    @Test
    fun theSteps() {
        val f = PlaybackSession.Companion
        val fixable = PlaybackSession.Failure.FORMAT
        assertEquals(PlaybackFallback.REMUX, f.fallbackAfter(PlaybackFallback.NONE, PlayMethod.DIRECT_PLAY, fixable))
        assertEquals(PlaybackFallback.REMUX, f.fallbackAfter(PlaybackFallback.NONE, PlayMethod.DIRECT_STREAM, fixable))
        assertNull(f.fallbackAfter(PlaybackFallback.NONE, PlayMethod.TRANSCODE, fixable))
        assertEquals(PlaybackFallback.TRANSCODE, f.fallbackAfter(PlaybackFallback.REMUX, PlayMethod.DIRECT_STREAM, fixable))
        assertEquals(PlaybackFallback.TRANSCODE, f.fallbackAfter(PlaybackFallback.REMUX, PlayMethod.TRANSCODE, fixable))
        assertNull(f.fallbackAfter(PlaybackFallback.TRANSCODE, PlayMethod.TRANSCODE, fixable))
        for (never in listOf(PlaybackSession.Failure.DENIED, PlaybackSession.Failure.MISSING, PlaybackSession.Failure.SERVER)) {
            assertNull(f.fallbackAfter(PlaybackFallback.NONE, PlayMethod.DIRECT_PLAY, never))
            assertNull(f.fallbackAfter(PlaybackFallback.REMUX, PlayMethod.DIRECT_STREAM, never))
        }
        assertNull(f.fallbackAfter(PlaybackFallback.NONE, PlayMethod.DIRECT_PLAY, PlaybackSession.Failure.NETWORK))
        assertEquals(PlaybackFallback.REMUX, f.fallbackAfter(PlaybackFallback.NONE, PlayMethod.DIRECT_STREAM, PlaybackSession.Failure.NETWORK))
    }
}
