package ch.pburkhalter.navitv.player

import android.media.MediaPlayer
import ch.pburkhalter.navitv.api.ApiError
import ch.pburkhalter.navitv.api.PlayerAction
import ch.pburkhalter.navitv.api.PlayerCommand
import ch.pburkhalter.navitv.api.TrackArg
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackSource
import org.json.JSONArray
import org.json.JSONObject

/**
 * The control API's hold on the player that plays (docs/api.md → player): its state as `GET /player` answers it and
 * the commands of `POST /player`, each doing what the remote or the menu does (the same functions of the activity:
 * reports, the series' memory, a new stream where the server must make one). Main thread; the activity is the [Host].
 */
internal class PlayerRemote(private val host: Host) {

    /** What the remote asks of the activity. */
    interface Host {
        /** The item that plays or loads. */
        val itemId: String
        /** "loading", "asking" (where to resume), "playing" or "error". */
        val phase: String
        /** A new stream is on its way (a track change, another quality): track changes wait for it. */
        val switching: Boolean
        fun session(): PlaybackSession?
        val menu: PlayerMenu
        fun pause()
        fun resume()
        fun stop()
        fun next()
        fun previous()
        fun seek(ms: Long)
        fun pickAudio(index: Int)
        fun pickSubtitle(index: Int)
        /** A command came: someone is there („Schaust du noch?“ counts anew, like a key). */
        fun touched() {}
    }

    // ---- state ------------------------------------------------------------------------------------------------------

    /** `GET /player` ([short]: `GET /state`'s part: item, position, paused). */
    fun state(short: Boolean = false): JSONObject {
        val s = host.session()
        val src = s?.source
        val o = JSONObject().put("active", true).put("state", host.phase).put("itemId", src?.itemId ?: host.itemId)
            .put("title", src?.title ?: JSONObject.NULL)
            .put("positionMs", s?.position() ?: 0L).put("durationMs", s?.durationMs ?: 0L)
            .put("paused", s?.paused ?: false)
        if (short) return o
        val episode = src?.kind == MediaKind.EPISODE
        o.put("series", src?.seriesName?.takeIf { episode && it.isNotEmpty() } ?: JSONObject.NULL)
            .put("season", src?.seasonNumber?.takeIf { episode && it > 0 } ?: JSONObject.NULL)
            .put("episode", src?.episodeNumber?.takeIf { episode && it > 0 } ?: JSONObject.NULL)
            .put("method", when (src?.method) {
                PlayMethod.DIRECT_PLAY -> "direct"
                PlayMethod.DIRECT_STREAM -> "remux"
                PlayMethod.TRANSCODE -> "transcode"
                null -> JSONObject.NULL
            })
        o.put("audio", if (s != null && s.prepared) audio(s) else tracks(null, JSONArray()))
        o.put("subtitle", if (s != null && s.prepared) subtitles(s) else tracks(null, JSONArray()))
        val m = host.menu
        o.put("speed", s?.speed?.toDouble() ?: m.speed.toDouble())
            .put("quality", when (val q = m.quality) {
                Quality.ORIGINAL -> "original"
                Quality.AUTO -> "auto"
                else -> q / 1_000_000
            })
            .put("fit", m.fit.name.lowercase())
        return o
    }

    private fun tracks(current: Int?, list: JSONArray) = JSONObject().put("current", current ?: JSONObject.NULL).put("tracks", list)

    private fun track(index: Int, language: String?, label: String) =
        JSONObject().put("index", index).put("language", Langs.short(language) ?: JSONObject.NULL).put("label", label)

    private fun audio(s: PlaybackSession): JSONObject {
        val src = s.source
        val list = JSONArray()
        if (src.audioTracks.isNotEmpty()) {
            src.audioTracks.forEachIndexed { n, tr -> list.put(track(tr.index, tr.language, PlayerText.audio(tr, n + 1))) }
            return tracks(s.audio ?: src.audioTracks.firstOrNull { it.isDefault }?.index, list)
        }
        val infos = s.tracks()
        s.localAudio.forEachIndexed { n, i -> list.put(track(i, infos.getOrNull(i)?.language, PlayerText.local(infos.getOrNull(i)?.language, n + 1))) }
        return tracks(s.selectedAudio().takeIf { it >= 0 }, list)
    }

    private fun subtitles(s: PlaybackSession): JSONObject {
        val src = s.source
        val list = JSONArray()
        if (src.subtitleTracks.isNotEmpty()) {
            src.subtitleTracks.forEachIndexed { n, tr -> list.put(track(tr.index, tr.language, PlayerText.subtitle(tr, n + 1))) }
        } else {
            val infos = s.tracks()
            infos.indices.filter { infos[it].type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT }.forEachIndexed { n, i ->
                list.put(track(i, infos[i].language, PlayerText.local(infos[i].language, n + 1)))
            }
        }
        return tracks(s.subtitle.takeIf { it >= 0 }, list)
    }

    // ---- commands ---------------------------------------------------------------------------------------------------

    /** Runs [c]; an [ApiError] says why it cannot (409: not now, 404: no such track). The answer is for the log/agent. */
    fun run(c: PlayerCommand): String {
        host.touched()
        if (c is PlayerCommand.Act && c.action == PlayerAction.STOP) { host.stop(); return "Playback stopped." }
        val s = host.session()
        if (c is PlayerCommand.SetFit) { host.menu.chooseFit(c.fit); return "Picture: ${c.fit.name.lowercase()}." }
        if (s == null || !s.prepared) throw ApiError(409, "The player is still loading.")
        val playing = host.phase == "playing"
        return when (c) {
            is PlayerCommand.Act -> when (c.action) {
                PlayerAction.PAUSE -> { needPlaying(playing); host.pause(); "Paused." }
                PlayerAction.RESUME -> { needPlaying(playing); host.resume(); "Playing." }
                PlayerAction.TOGGLE -> { needPlaying(playing); if (s.paused) host.resume() else host.pause(); if (s.paused) "Paused." else "Playing." }
                PlayerAction.NEXT -> {
                    if (s.source.next == null) throw ApiError(409, "There is no next episode.")
                    host.next(); "Next episode."
                }
                PlayerAction.PREVIOUS -> {
                    if (s.source.seriesId.isNullOrEmpty()) throw ApiError(409, "This is no episode of a series.")
                    host.previous(); "The previous episode, if there is one."
                }
                PlayerAction.FORWARD, PlayerAction.BACK -> {
                    needSeekable(s)
                    val d = c.seconds * 1000L * (if (c.action == PlayerAction.FORWARD) 1 else -1)
                    host.seek((s.position() + d).coerceIn(0L, s.maxSeek))
                    "Seeked ${if (d > 0) "forward" else "back"} ${c.seconds} s."
                }
                PlayerAction.STOP -> "Playback stopped."
            }
            is PlayerCommand.SeekTo -> { needSeekable(s); host.seek(c.ms.coerceIn(0L, s.maxSeek)); "Seeked to ${c.ms} ms." }
            is PlayerCommand.SeekPercent -> {
                needSeekable(s)
                if (s.durationMs <= 0) throw ApiError(409, "The video's length is not known.")
                host.seek((s.durationMs * c.percent / 100.0).toLong().coerceIn(0L, s.maxSeek))
                "Seeked to ${c.percent} %."
            }
            is PlayerCommand.Audio -> {
                needIdle()
                val i = audioIndex(s, c.track) ?: throw ApiError(404, "No such audio track (see GET /player).")
                host.pickAudio(i); "Audio track $i."
            }
            is PlayerCommand.Subtitle -> {
                needIdle()
                val i = if (c.track == TrackArg.Off) -1 else subtitleIndex(s, c.track) ?: throw ApiError(404, "No such subtitle track (see GET /player).")
                host.pickSubtitle(i); if (i < 0) "Subtitles off." else "Subtitle track $i."
            }
            is PlayerCommand.Speed -> {
                if (!host.menu.chooseSpeed(c.speed)) throw ApiError(409, "This speed is refused (sound passed through to the TV plays only at 1×).")
                "Speed ${c.speed}×."
            }
            is PlayerCommand.SetQuality -> { needIdle(); host.menu.chooseQuality(c.quality); "Quality set." }
            is PlayerCommand.SetFit -> "Picture: ${c.fit.name.lowercase()}."
        }
    }

    private fun needPlaying(playing: Boolean) {
        if (!playing) throw ApiError(409, if (host.phase == "asking") "The player asks where to resume (keys ok/left/right, or play with fromStart)." else "Nothing plays yet.")
    }

    private fun needSeekable(s: PlaybackSession) {
        if (host.phase != "playing") throw ApiError(409, "Nothing plays yet.")
        if (!s.seekable) throw ApiError(409, "This stream cannot seek.")
    }

    private fun needIdle() {
        if (host.switching) throw ApiError(409, "A new stream is on its way; try again in a moment.")
    }

    private fun audioIndex(s: PlaybackSession, arg: TrackArg): Int? {
        val src = s.source
        if (src.audioTracks.isNotEmpty()) return pick(src.audioTracks, arg, subtitles = false)
        val infos = s.tracks()
        return local(s.localAudio.toList(), infos, arg)
    }

    private fun subtitleIndex(s: PlaybackSession, arg: TrackArg): Int? {
        val src = s.source
        if (src.subtitleTracks.isNotEmpty()) return pick(src.subtitleTracks, arg, subtitles = true)
        val infos = s.tracks()
        return local(infos.indices.filter { infos[it].type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT }, infos, arg)
    }

    /** A platform track (a source without track lists) by its index or language. */
    private fun local(indices: List<Int>, infos: List<Engine.Track>, arg: TrackArg): Int? = when (arg) {
        is TrackArg.Index -> arg.index.takeIf { it in indices }
        is TrackArg.Language -> indices.firstOrNull { Langs.same(infos.getOrNull(it)?.language, arg.code) }
        TrackArg.Off -> null
    }

    companion object {
        /**
         * The server index of the track [arg] names among [tracks]: its index, or for a language the track the menu's
         * defaults would take (audio: the default-flagged one, never a commentary; subtitles: text before picture, not
         * forced, plain before SDH). Null when there is none.
         */
        fun pick(tracks: List<MediaTrack>, arg: TrackArg, subtitles: Boolean): Int? = when (arg) {
            is TrackArg.Index -> tracks.firstOrNull { it.index == arg.index }?.index
            is TrackArg.Language -> {
                val inLang = tracks.filter { Langs.same(it.language, arg.code) }
                if (subtitles) (Tracks.best(inLang.filter { !it.forced }) ?: Tracks.best(inLang))?.index
                else inLang.filter { !Tracks.commentary(it) }.let { l -> (l.firstOrNull { it.isDefault } ?: l.firstOrNull() ?: inLang.firstOrNull())?.index }
            }
            TrackArg.Off -> null
        }

        /** A track wish as an intent extra ("2", "de", "off") and back ([Player.play] → the activity). */
        fun extra(t: TrackArg?): String? = when (t) {
            is TrackArg.Index -> t.index.toString()
            is TrackArg.Language -> t.code
            TrackArg.Off -> "off"
            null -> null
        }

        fun wish(extra: String?): TrackArg? = when {
            extra.isNullOrEmpty() -> null
            extra == "off" -> TrackArg.Off
            extra.all { it.isDigit() } -> extra.toIntOrNull()?.let { TrackArg.Index(it) }
            else -> TrackArg.Language(extra)
        }

        /**
         * The tracks a first stream starts with when the API asked for [audio]/[subtitle]: the wished ones where [src]
         * has them, else [base] (the person's defaults). Audio is a server index; subtitle off is -1.
         */
        fun wished(src: PlaybackSource, audio: TrackArg?, subtitle: TrackArg?, base: TrackChoice): TrackChoice {
            val a = audio?.let { pick(src.audioTracks, it, subtitles = false) } ?: base.audio
            val sub = when {
                subtitle == TrackArg.Off -> -1
                subtitle != null -> pick(src.subtitleTracks, subtitle, subtitles = true) ?: base.subtitle
                else -> base.subtitle
            }
            return TrackChoice(a, sub)
        }
    }
}
