package ch.pburkhalter.navitv.core

// Models of the full media library and of native playback ([MediaLibrary.items] … [MediaLibrary.report]).
// UI-free: the pages decide how they look (docs/design.md → Layers).

enum class MediaKind { MOVIE, SERIES, SEASON, EPISODE, COLLECTION, OTHER }

/** A sort's natural order: names A–Z, the newest added or released first, the best rated first, the last watched first. */
enum class MediaSort { NAME, ADDED, RELEASED, RATING, PLAYED }

/** What a view shows of an item beyond its title, pictures and user data ([MediaQuery.facts]: fewer = a smaller answer). */
enum class MediaFact {
    OVERVIEW,
    /** [MediaItem.genres]. */
    GENRES,
    /** [MediaItem.addedAt] ("Neu"). */
    ADDED,
    /** [MediaItem.seasonCount] of a series. */
    SEASONS,
    /**
     * [MediaItem.lastPlayedAt] of a series too (its episodes' latest: a library may need a request more for it; the other
     * kinds carry it anyway).
     */
    LAST_PLAYED,
}

/**
 * A slice of the library: [kind] MOVIE or SERIES; [genre] a [Genre.id]; [favorites] only the person's list;
 * [start]/[limit] page through it. [reversed] turns [sort]'s natural order round (names Z–A, the oldest first …).
 * Filters: [unplayed] not (completely) watched, [resumable] started and not finished (a series: one the person is
 * watching), [year] released in that year (0 = any). [nameLessThan]: only the titles whose sort name comes before it
 * (lowercase); asked with limit 0, its total is the index of the first title from there in the name order (the A–Z
 * jump). [search]: only the titles that match this text (the server's own search; null = all). [facts] what the view
 * shows beyond the title; [image] the picture it shows (null = any). Ansehen phase 2 (owner 2026-11-29): [played] only
 * what was watched („Nochmals ansehen“), [studio] a [Studio.id], [uhd] 4K only, [subtitles] only with subtitles,
 * [audioLanguage] a sound track in this language (ISO 639-2 as the library names it: "ger", "eng"), [ageRatings] only
 * these age ratings (null = any; the overview's „bis 12“).
 */
data class MediaQuery(
    val kind: MediaKind,
    val sort: MediaSort = MediaSort.NAME,
    val genre: String? = null,
    val favorites: Boolean = false,
    val start: Int = 0,
    val limit: Int = 60,
    val reversed: Boolean = false,
    val unplayed: Boolean = false,
    val resumable: Boolean = false,
    val year: Int = 0,
    val nameLessThan: String? = null,
    val search: String? = null,
    val facts: Set<MediaFact> = setOf(MediaFact.OVERVIEW),
    val image: ImageKind? = null,
    val played: Boolean = false,
    val studio: String? = null,
    val uhd: Boolean = false,
    val subtitles: Boolean = false,
    val audioLanguage: String? = null,
    val ageRatings: List<String>? = null,
)

/** [total] the size of the whole slice (for paging and "42 Filme"). */
class MediaPage(val items: List<MediaItem>, val total: Int)

/** [image] a representative image URL (a backdrop of one of its items), or null. */
class Genre(val id: String, val name: String, val image: String? = null)

/**
 * What a details page shows (design 11, 12; the series' details c1): [genres] names; [similar] items like this one;
 * [seasons] of a series; [upcoming] a series' next episode that has not aired yet (its [MediaItem.premiereAt]), null =
 * none known; [trailers] the item's own trailers, playable by their id (none = no trailer button).
 */
class MediaDetails(
    val item: MediaItem,
    val genres: List<String> = emptyList(),
    val similar: List<MediaItem> = emptyList(),
    val seasons: List<Season> = emptyList(),
    val upcoming: MediaItem? = null,
    val trailers: List<MediaItem> = emptyList(),
    /** Phase 2: the cast and crew in the library's order (E2), trailers on the web (E4: https), the extras (E6), the collection it is part of (E5). */
    val people: List<Person> = emptyList(),
    val trailerUrls: List<String> = emptyList(),
    val extras: List<MediaItem> = emptyList(),
    val collection: CollectionRef? = null,
)

/** What a person did on a title. */
enum class PersonKind { ACTOR, DIRECTOR, WRITER, PRODUCER, GUEST_STAR, OTHER }

/** A person of a title's cast or crew: [role] the character or job on it (null = none), [image] a portrait URL. */
class Person(val id: String, val name: String, val role: String?, val kind: PersonKind, val image: String? = null)

/**
 * A person's page (E2): [person] (its role is the one on the title it was opened from, if any), [overview] the biography,
 * [born] ms since 1970 (0 = unknown), [birthPlace], [titles] the movies and series of the library they are in, the
 * newest first, each with the role in [roles] (item id → role, absent = none).
 */
class PersonDetails(
    val person: Person, val overview: String?, val born: Long, val birthPlace: String?, val titles: List<MediaItem>,
    val roles: Map<String, String> = emptyMap(),
)

/** A profile's account on the library (I1): its [id], [name] and picture ([image], null = its initial). */
class LibraryAccount(val id: String, val name: String, val image: String? = null)

/**
 * Adding an account on the TV itself (the profile picker's „Profil hinzufügen“, owner 2026-12-05): a [code] the person
 * approves in another app of the library, signed in there with the account that is to come (Jellyfin: Quick Connect).
 */
interface AccountLogin {
    /** The code to show, large. */
    val code: String
    /** Where and how to approve it, in the library's words. */
    val hint: String

    /**
     * One look (blocking, a worker): the account once approved — kept beside the others ([MediaLibrary.accounts]; an
     * account the TV knows keeps its place with its login renewed, never twice), the active one unchanged — or null while
     * it waits. Throws [Expired] when the code is no longer valid, anything else when the library did not answer.
     */
    fun poll(): LibraryAccount?

    /** The code expired (a new one: [MediaLibrary.beginAccountLogin] again). */
    class Expired : Exception("expired")

    /** The library cannot add an account this way now ([message]: why, in the UI language; Jellyfin: Quick Connect off). */
    class Unavailable(message: String) : Exception(message)
}

/** A studio or network (F5): its [count] of titles of the kind asked and up to three stills of them ([images]). */
class Studio(val id: String, val name: String, val count: Int, val images: List<String> = emptyList())

/** The collection a movie is part of (E5): its [name], the movie's place ([index], 1-based) among its [count] movies. */
class CollectionRef(val id: String, val name: String, val index: Int, val count: Int)

/**
 * [episodeCount] its episodes (0 = unknown), [unplayedCount] those not watched yet (meaningful with [episodeCount]);
 * [image] a picture for its card (landscape when the library has one, about 640 px wide), null = none.
 */
class Season(
    val id: String, val seriesId: String, val number: Int, val title: String, val episodeCount: Int = 0, val unplayedCount: Int = 0,
    val image: String? = null,
    /** The season's own description (the library's Overview; empty when it has none). */
    val overview: String = "",
) {
    /** Every episode watched. */
    val played: Boolean get() = episodeCount > 0 && unplayedCount == 0
}

/** Whether a series still gets new episodes (the library's own word for it). */
enum class SeriesStatus { UNKNOWN, CONTINUING, ENDED }

// ---- native playback --------------------------------------------------------------------------------------------

/**
 * What this TV box plays (measured from the platform's codec list), so the server picks direct play, remux or
 * transcode. Codec names as Jellyfin uses them: video "h264", "hevc", "vp9", "av1", "mpeg2video"; audio "aac", "mp3",
 * "ac3", "eac3", "opus", "flac", "vorbis"; containers "mp4", "m4v", "mkv", "webm", "ts", "mov".
 */
class PlaybackDevice(
    val name: String,
    val videoCodecs: Set<String>,
    val audioCodecs: Set<String>,
    val containers: Set<String>,
    val maxWidth: Int,
    val maxHeight: Int,
    /** "hdr10", "hlg", "dovi" when the decoder and the display path support them. */
    val hdr: Set<String> = emptySet(),
    /** Bits per second the network and decoder handle comfortably. */
    val maxBitrate: Int = 60_000_000,
    /** Audio channels the output takes (2 = stereo; 6 = 5.1 passthrough or multichannel). */
    val maxAudioChannels: Int = 2,
    /** Limits per video codec (a hardware decoder each); empty = [maxWidth]/[maxHeight] for all of [videoCodecs]. */
    val video: List<VideoCodecCaps> = emptyList(),
) {
    /** The same device asked to stay at or below [bps] (the player's "Qualität": the server transcodes what is above). */
    fun withMaxBitrate(bps: Int) = PlaybackDevice(name, videoCodecs, audioCodecs, containers, maxWidth, maxHeight, hdr, bps,
        maxAudioChannels, video)
}

/**
 * One hardware video decoder: [codec] as in [PlaybackDevice.videoCodecs]; its largest picture; whether it decodes
 * 10-bit ([tenBit]); the HDR types it handles; Jellyfin-style [profiles] ("main", "main 10", "high") and the highest
 * [level] (codec units, e.g. 51 for H.264 5.1, 153 for HEVC 5.1; 0 = unknown).
 */
class VideoCodecCaps(
    val codec: String,
    val maxWidth: Int,
    val maxHeight: Int,
    val tenBit: Boolean = false,
    val hdr: Set<String> = emptySet(),
    val profiles: Set<String> = emptySet(),
    val level: Int = 0,
)

enum class PlayMethod { DIRECT_PLAY, DIRECT_STREAM, TRANSCODE }

/**
 * How much of the file a stream may keep ([MediaLibrary.playback]): the player's fallback when a stream the server
 * chose does not play on the box (a codec the box's file reader skips, a decoder that refuses, a stall). [NONE]: the
 * device profile decides (direct play first). [REMUX]: never the file as it is: the server streams it and copies what
 * the profile takes (a remux, or a transcode of only what does not fit). [TRANSCODE]: the server encodes video and
 * audio, nothing copied (the last step).
 */
enum class PlaybackFallback { NONE, REMUX, TRANSCODE }

/**
 * An audio or subtitle track of the stream; [index] the server's stream index, [label] the server's own wording. The
 * facts below let the player word and choose tracks itself (null/0/false = unknown): [language] as the file names it
 * (ISO 639, "ger", "en"); [codec] in Jellyfin's names ("eac3", "dts", "subrip", "pgssub"); audio [channels]; a
 * subtitle's [forced], [hearingImpaired] (SDH), [external] (a file beside the video) and [picture] (PGS, DVD, DVB: the
 * server burns it in, a new stream); [title] the track's own name ("Kommentar") when it has one.
 */
class MediaTrack(
    val index: Int, val label: String, val language: String? = null, val isDefault: Boolean = false,
    val codec: String? = null, val channels: Int = 0, val forced: Boolean = false, val hearingImpaired: Boolean = false,
    val external: Boolean = false, val picture: Boolean = false, val title: String? = null,
)

/** A part of the video the player can skip (intro, credits); times in ms. */
class MediaSegment(val kind: String, val startMs: Long, val endMs: Long)

/** A chapter of the video ([image] a still of it at about 400 px wide, null = none). */
class MediaChapter(val name: String, val startMs: Long, val image: String? = null)

/** Why the server converts a stream instead of sending the file (the player's Info words it). */
enum class TranscodeReason {
    CONTAINER, VIDEO_CODEC, VIDEO_PROFILE, VIDEO_RESOLUTION, VIDEO_BIT_DEPTH, VIDEO_RANGE, VIDEO_FRAMERATE,
    AUDIO_CODEC, AUDIO_CHANNELS, AUDIO_PROFILE, SUBTITLE, BITRATE, OTHER,
}

/**
 * What the file is made of and what the server makes of it, for the player's Info (Jellyfin's "playback info"); every
 * field may be unknown (null/0). [container], [bitrate] (bit/s) and the video's codec, [videoProfile], [videoBitDepth]
 * and [videoRange] ("SDR", "HDR10", "HLG", "DOVIWithHDR10" …) describe the file; [outContainer] the stream's when it is
 * not the file ("ts" of an HLS stream), [outVideoCodec]/[outAudioCodec] what the server encodes to (null = copied),
 * [outAudioChannels] its channels, [outBitrate] the bit rate it encodes at (0 = the file's) and [reasons] why it is
 * converted at all.
 */
class StreamFacts(
    val container: String? = null,
    val bitrate: Long = 0,
    val videoCodec: String? = null,
    val videoProfile: String? = null,
    val videoBitDepth: Int = 0,
    val videoRange: String? = null,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val sourceFrameRate: Float = 0f,
    val outContainer: String? = null,
    val outVideoCodec: String? = null,
    val outAudioCodec: String? = null,
    val outAudioChannels: Int = 0,
    val outBitrate: Long = 0,
    val reasons: Set<TranscodeReason> = emptySet(),
)

/**
 * A resolved stream for Navi's player. [url] plays with [headers] (auth); [subtitles] external text tracks
 * (WebVTT/SRT URLs by stream index; the server may need many seconds to extract one, so the player fetches it only
 * when picked). [next] the item to offer when it ends (next episode). The stream starts at 0; the player seeks to
 * [startMs]. A track index of -1 means off (subtitles).
 */
class PlaybackSource(
    val itemId: String,
    val url: String,
    val headers: Map<String, String>,
    val method: PlayMethod,
    val startMs: Long,
    val durationMs: Long,
    val title: String,
    val subtitle: String = "",
    /** Backdrop for the pause screen; null = none. */
    val image: String? = null,
    /** Server bookkeeping ([MediaLibrary.report] sends it back). */
    val sessionId: String = "",
    val mediaSourceId: String = "",
    val audioTracks: List<MediaTrack> = emptyList(),
    val subtitleTracks: List<MediaTrack> = emptyList(),
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
    /** Stream index → URL of an external text subtitle (WebVTT or SRT). */
    val subtitles: Map<Int, String> = emptyMap(),
    val segments: List<MediaSegment> = emptyList(),
    val next: MediaItem? = null,
    /** The video as it reaches the box: frames per second (0 = unknown), size, HDR type ("hdr10", "hlg", "dovi"). */
    val frameRate: Float = 0f,
    val width: Int = 0,
    val height: Int = 0,
    val hdr: String? = null,
    /** For the breadcrumb: movie or episode, and an episode's series and numbers. */
    val kind: MediaKind = MediaKind.OTHER,
    val seriesName: String? = null,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    /** The player's menu (docs/design.md → player): chapters (empty = none), an episode's series and season (Folgen). */
    val chapters: List<MediaChapter> = emptyList(),
    val seriesId: String? = null,
    val seasonId: String? = null,
    /** What the file is and what the server makes of it (the player's Info); null = unknown. */
    val facts: StreamFacts? = null,
    /** Previews while scrubbing (G3); null = none (the bar as before). */
    val trickplay: Trickplay? = null,
)

/**
 * Scrubbing previews (owner 2026-11-29, G3; Jellyfin's trickplay): [count] pictures of [width] × [height] px, one every
 * [intervalMs], laid out [columns] × [rows] to a JPEG tile; tile n is at [tileUrl] with "{n}" replaced, fetched with the
 * source's headers.
 */
class Trickplay(
    val width: Int, val height: Int, val columns: Int, val rows: Int, val count: Int, val intervalMs: Long, val tileUrl: String,
) {
    /** Where tile [n] is. */
    fun url(n: Int): String = tileUrl.replace("{n}", n.toString())
}

enum class PlaybackEvent { START, PROGRESS, PAUSE, RESUME, STOP }

/**
 * [audioIndex]/[subtitleIndex] the tracks playing now (the player may switch them locally); null = as resolved.
 * [failed]: a STOP after a playback error (the server then leaves the play state alone).
 */
class PlaybackReport(
    val event: PlaybackEvent, val source: PlaybackSource, val positionMs: Long, val paused: Boolean,
    val audioIndex: Int? = null, val subtitleIndex: Int? = null, val failed: Boolean = false,
)
