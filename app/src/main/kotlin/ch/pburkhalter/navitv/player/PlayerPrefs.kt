package ch.pburkhalter.navitv.player

import android.content.Context
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.data.Config
import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

// The player menu's rules (docs/design.md → player → menu), free of views so they are JVM tests: the person's
// defaults, which tracks a stream starts with, what a series remembers, quality, speed and picture size.

/**
 * The defaults of Einstellungen → Ansehen → Wiedergabe (config `watch.*`), read once per stream. [audioLanguage] and
 * [subtitleLanguage] are ISO 639-1 codes ("" = the file's default audio / Navi's own language); [subtitleMode] one of
 * [Config.SUBTITLE_MODES] ("default" = the server's choice: the file's flags, the person's server settings);
 * [perSeries]: a choice made in an episode applies to the series' other episodes.
 */
internal class TrackPrefs(
    val audioLanguage: String = "",
    val subtitleMode: String = "default",
    val subtitleLanguage: String = "",
    val perSeries: Boolean = true,
) {
    companion object {
        fun of(cfg: Config) = TrackPrefs(cfg.audioLanguage, cfg.subtitleMode, cfg.subtitleLanguage, cfg.rememberPerSeries)
    }
}

/**
 * How Navi draws text subtitles ([Config.SUBTITLE_SIZES], [Config.SUBTITLE_BACKGROUNDS], [Config.SUBTITLE_POSITIONS]):
 * background "none" = the dark outline only (the look before), "shadow" = a soft drop shadow, "box" = a translucent box.
 */
internal class SubtitleStyle(val size: String = "medium", val background: String = "none", val position: String = "bottom") {
    /** Text size in canvas px. */
    val textPx: Float get() = when (size) { "small" -> 36f; "large" -> 54f; else -> 44f }

    /** How far the line sits above its usual place (canvas px). */
    val raise: Float get() = if (position == "raised") 110f else 0f

    companion object {
        fun of(cfg: Config) = SubtitleStyle(cfg.subtitleSize, cfg.subtitleBackground, cfg.subtitlePosition)
    }
}

/** Languages as the files and the settings name them. */
internal object Langs {
    /** The languages the settings offer (ISO 639-1), in this order. */
    val CHOICES = listOf("de", "en", "fr", "it", "es", "ja")

    /** ISO 639-2/B codes (as Matroska files often carry them) → 639-2/T, which [Locale] uses. */
    private val BIBLIOGRAPHIC = mapOf(
        "ger" to "deu", "fre" to "fra", "dut" to "nld", "chi" to "zho", "cze" to "ces", "gre" to "ell", "per" to "fas",
        "rum" to "ron", "slo" to "slk", "ice" to "isl", "mac" to "mkd", "alb" to "sqi", "arm" to "hye", "baq" to "eus",
        "bur" to "mya", "geo" to "kat", "mao" to "mri", "may" to "msa", "tib" to "bod", "wel" to "cym",
    )

    /** Three letters → two (for display names), built once ([warm]: on a worker, ≈ 190 locales). */
    private val twoLetter: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (c in Locale.getISOLanguages()) try { m[Locale(c).isO3Language] = c } catch (e: Exception) { /* none */ }
        m
    }

    /** Builds the table now (a worker, before the settings or the player need it). */
    fun warm() { twoLetter }

    /** A comparable code (ISO 639-2/T: "deu" for "de", "ger", "deu", "de-CH"); null for none or "und". */
    fun norm(code: String?): String? {
        val c = code?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
        if (c.isEmpty() || c == "und" || c == "mul" || c == "zxx" || c == "mis") return null
        BIBLIOGRAPHIC[c]?.let { return it }
        if (c.length == 2) return try { Locale(c).isO3Language.ifEmpty { c } } catch (e: Exception) { c }
        return c
    }

    fun same(a: String?, b: String?): Boolean {
        val x = norm(a) ?: return false
        return x == norm(b)
    }

    /** "Deutsch" in [locale] (capitalised), or null when the code is unknown. */
    fun name(code: String?, locale: Locale): String? {
        val n = norm(code) ?: return null
        val two = twoLetter[n] ?: n
        val name = Locale(two).getDisplayLanguage(locale)
        if (name.isEmpty() || name.equals(two, true) || name.equals(n, true)) return null
        return name.replaceFirstChar { it.titlecase(locale) }
    }

    /** The two-letter code where there is one ("de" for "ger", "deu", "de-CH"), else the comparable one; null for none. */
    fun short(code: String?): String? = norm(code)?.let { twoLetter[it] ?: it }
}

/** The tracks a stream starts with: audio by server index (null = as the stream has it), subtitle (-1 = off). */
internal class TrackChoice(val audio: Int?, val subtitle: Int)

/**
 * What a series remembers of the last episode's choice: the audio language, and the subtitle language with its
 * "forced" flag, or [subtitleOff]. Codes as [Langs.norm]; null = not chosen.
 */
internal class SeriesChoice(val audio: String?, val subtitle: String?, val forced: Boolean = false, val subtitleOff: Boolean = false)

internal object Tracks {
    private val COMMENTARY = Regex("comment|kommentar|commento|comentario|descri|deskription|audio ?desc", RegexOption.IGNORE_CASE)

    /** A commentary or audio description: never chosen for a language by itself. */
    fun commentary(t: MediaTrack): Boolean = t.title?.let { COMMENTARY.containsMatchIn(it) } == true ||
        COMMENTARY.containsMatchIn(t.label)

    /**
     * The tracks [src] starts with for [prefs] and what the series [remembered] (applied only with
     * [TrackPrefs.perSeries]). [uiLanguage] stands in for an empty subtitle language. Audio: the remembered, else the
     * preferred language (its default-flagged track first, never a commentary), else the server's. Subtitles: the
     * remembered language or "off"; else by mode: "off" none, "default" the server's, "always" the subtitle language
     * (else the server's), "forced" a forced track in the audio's or the subtitle language, else none. Text tracks
     * win over picture tracks (those are burnt in: the video is encoded).
     */
    fun choose(src: PlaybackSource, prefs: TrackPrefs, remembered: SeriesChoice?, uiLanguage: String): TrackChoice {
        val memo = remembered?.takeIf { prefs.perSeries }
        val serverAudio = src.audioIndex
        val serverSub = src.subtitleIndex?.takeIf { it >= 0 } ?: -1
        val audio = chooseAudio(src.audioTracks, memo?.audio ?: prefs.audioLanguage.ifEmpty { null }) ?: serverAudio
        val audioLang = src.audioTracks.firstOrNull { it.index == audio }?.language
        val subs = src.subtitleTracks
        if (subs.isEmpty()) return TrackChoice(audio, serverSub)
        if (memo != null && (memo.subtitleOff || memo.subtitle != null)) {
            if (memo.subtitleOff) return TrackChoice(audio, -1)
            best(subs.filter { Langs.same(it.language, memo.subtitle) && it.forced == memo.forced })?.let { return TrackChoice(audio, it.index) }
        }
        val subLang = prefs.subtitleLanguage.ifEmpty { uiLanguage }
        val sub = when (prefs.subtitleMode) {
            "off" -> -1
            "always" -> best(subs.filter { Langs.same(it.language, subLang) && !it.forced })?.index
                ?: best(subs.filter { Langs.same(it.language, subLang) })?.index ?: serverSub
            "forced" -> best(subs.filter { it.forced && (Langs.same(it.language, audioLang) || Langs.same(it.language, subLang)) })?.index
                ?: best(subs.filter { it.forced && it.language.isNullOrEmpty() })?.index ?: -1
            else -> serverSub
        }
        return TrackChoice(audio, sub)
    }

    private fun chooseAudio(tracks: List<MediaTrack>, language: String?): Int? {
        if (language == null || tracks.size < 2) return null
        val inLang = tracks.filter { Langs.same(it.language, language) && !commentary(it) }
        return (inLang.firstOrNull { it.isDefault } ?: inLang.firstOrNull())?.index
    }

    /** Text before picture, plain before SDH, the default-flagged first; null for none. */
    fun best(tracks: List<MediaTrack>): MediaTrack? =
        tracks.minWithOrNull(compareBy<MediaTrack>({ it.picture }, { it.hearingImpaired }, { !it.isDefault }))

    /**
     * Whether [src] carries every audio track of the file (direct play, or a static direct stream), so another one is
     * a switch in the player; a server stream (HLS) carries only the one it was asked for.
     */
    fun wholeFile(src: PlaybackSource): Boolean = src.method == PlayMethod.DIRECT_PLAY ||
        (src.method == PlayMethod.DIRECT_STREAM && src.facts?.let { it.outContainer == null } == true)

    /** Whether starting with [c] needs a new stream from the server: other audio in a server stream, or a burn-in. */
    fun needsNewStream(src: PlaybackSource, c: TrackChoice): Boolean {
        if (c.audio != null && c.audio != src.audioIndex && !wholeFile(src)) return true
        val resolvedSub = src.subtitleIndex?.takeIf { it >= 0 } ?: -1
        if (c.subtitle == resolvedSub) return false
        // A picture track is burnt in by the server; one that is burnt in now goes away only with a new stream.
        val burned = resolvedSub >= 0 && resolvedSub !in src.subtitles
        return burned || (c.subtitle >= 0 && c.subtitle !in src.subtitles)
    }

    /** What a pick in the menu makes the series remember (the tracks shown now). */
    fun remember(src: PlaybackSource, audio: Int?, subtitle: Int): SeriesChoice {
        val a = src.audioTracks.firstOrNull { it.index == audio }?.language?.let(Langs::norm)
        val s = src.subtitleTracks.firstOrNull { it.index == subtitle }
        return SeriesChoice(a, s?.language?.let(Langs::norm), s?.forced == true, subtitleOff = subtitle < 0)
    }
}

/**
 * What each series remembers ([SeriesChoice] by series id), the [MAX] most recent ones (each entry carries its turn
 * "n"; the oldest go); [load] and [save] carry the JSON (the app's own preferences: [forApp]). Main thread, except
 * [read] (a worker, before the player needs it).
 */
internal class SeriesMemory(private val load: () -> String?, private val save: (String) -> Unit) {
    private val all: JSONObject by lazy { try { load()?.let { JSONObject(it) } } catch (e: Exception) { null } ?: JSONObject() }

    /** Reads the stored memory now (on a worker: the main thread then finds it read). */
    fun read() { all }

    fun get(seriesId: String?): SeriesChoice? {
        val o = all.optJSONObject(seriesId ?: return null) ?: return null
        return SeriesChoice(o.optString("a").ifEmpty { null }, o.optString("s").ifEmpty { null }, o.optBoolean("f"), o.optBoolean("off"))
    }

    fun put(seriesId: String?, c: SeriesChoice) {
        if (seriesId.isNullOrEmpty()) return
        all.remove(seriesId)
        val keys = all.keys().asSequence().toList()
        val turn = keys.maxOfOrNull { all.optJSONObject(it)?.optLong("n") ?: 0L } ?: 0L
        if (keys.size >= MAX) {
            for (k in keys.sortedBy { all.optJSONObject(it)?.optLong("n") ?: 0L }.take(keys.size - MAX + 1)) all.remove(k)
        }
        all.put(seriesId, JSONObject().put("a", c.audio ?: "").put("s", c.subtitle ?: "").put("f", c.forced)
            .put("off", c.subtitleOff).put("n", turn + 1))
        save(all.toString())
    }

    companion object {
        const val MAX = 100
        private const val PREFS = "navi_player"
        private const val KEY = "series"

        @Volatile private var app: SeriesMemory? = null

        /**
         * The app's memory in its preferences, one per process. The preferences are read ([warm]) and written on
         * [Bg.cpu] only, in order: a commit there, never apply() (its pending write is waited for on the main thread
         * when an activity stops).
         */
        fun forApp(ctx: Context): SeriesMemory = app ?: synchronized(this) {
            app ?: run {
                val c = ctx.applicationContext
                val prefs by lazy { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
                SeriesMemory({ prefs.getString(KEY, null) }, { json -> Bg.cpu.execute { prefs.edit().putString(KEY, json).commit() } })
            }.also { app = it }
        }

        /** Reads the memory on a worker before the player needs it (its first use on the main thread does not wait for the disk). */
        fun warm(ctx: Context) {
            val c = ctx.applicationContext
            Bg.cpu.execute { forApp(c).read() }
        }
    }
}

/** "Qualität": the stream's bit rate limit. */
internal object Quality {
    /** No limit: the file as it is whenever the box decodes it. */
    const val ORIGINAL = -1
    /** Navi's own limit ([ch.pburkhalter.navitv.core.PlaybackDevice.maxBitrate] as measured): the default. */
    const val AUTO = 0
    val STEPS = intArrayOf(40_000_000, 20_000_000, 10_000_000, 6_000_000, 4_000_000, 2_000_000)
    /** What "no limit" asks the server for (far above any file of a home library). */
    const val UNLIMITED = 400_000_000

    /** The choices for a file of [fileBitrate] bit/s (0 = unknown): Original, Automatisch, then only the steps below it. */
    fun options(fileBitrate: Long): List<Int> =
        listOf(ORIGINAL, AUTO) + STEPS.filter { fileBitrate <= 0 || it < fileBitrate }

    /** The device's limit for the choice [q] when Navi's own is [auto]. */
    fun maxBitrate(q: Int, auto: Int): Int = when {
        q == ORIGINAL -> max(auto, UNLIMITED)
        q <= AUTO -> auto
        else -> q
    }
}

/** "Geschwindigkeit". */
internal object Speeds {
    val ALL = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
}

/** "Bild": how the picture fills the screen. */
internal enum class Fit {
    /** The whole picture, bars where the aspect differs (as before). */
    FIT,
    /** The screen filled, the picture cropped. */
    FILL,
    /** The screen filled, the picture stretched. */
    STRETCH;

    /** The surface size for a [vw]×[vh] video on a [sw]×[sh] screen, as width shl 32 or height (no allocation). */
    fun size(vw: Int, vh: Int, sw: Int, sh: Int): Long {
        if (this == STRETCH || vw <= 0 || vh <= 0) return pack(sw, sh)
        val scale = if (this == FIT) min(sw.toFloat() / vw, sh.toFloat() / vh) else max(sw.toFloat() / vw, sh.toFloat() / vh)
        return pack((vw * scale + 0.5f).toInt(), (vh * scale + 0.5f).toInt())
    }

    companion object {
        fun pack(w: Int, h: Int): Long = (w.toLong() shl 32) or (h.toLong() and 0xFFFFFFFFL)
        fun width(p: Long): Int = (p ushr 32).toInt()
        fun height(p: Long): Int = p.toInt()
    }
}
