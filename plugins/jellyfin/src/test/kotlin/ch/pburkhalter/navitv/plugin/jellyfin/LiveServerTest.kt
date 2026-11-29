package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackDevice
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.VideoCodecCaps
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.net.objects
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Manual: the plugin's real calls against a real server. Runs only through `tools/jellyfin_check.sh`, which passes a
 * token file (never printed); otherwise skipped. Reads only, unless JELLYFIN_CHECK_WRITE=1 (toggles a favourite and
 * restores it; reports a playback at the item's saved position, which moves it up in "Weiterschauen").
 *
 * Besides the calls it reports what the library is made of (containers, codecs, audio, subtitles: counts only) and
 * what the server decides for the box's DeviceProfile per kind of file (PlaybackInfo only; no stream is started).
 * The summary goes to `build/jellyfin-check.txt` (git-ignored: it names the library's titles).
 */
class LiveServerTest {
    private val out = StringBuilder()

    private fun say(line: String) { out.append(line).append('\n'); println(line) }

    @Test fun check() {
        val tokenFile = System.getProperty("jellyfin.tokenFile").orEmpty()
        assumeTrue("no token file (tools/jellyfin_check.sh)", tokenFile.isNotEmpty() && File(tokenFile).isFile)
        val url = System.getProperty("jellyfin.url").orEmpty().trimEnd('/')
        assumeTrue("no server address (JELLYFIN_URL)", url.isNotEmpty())
        val token = File(tokenFile).readText().trim()
        val write = System.getProperty("jellyfin.write") == "1"
        english()
        try { run(url, token, write) } finally {
            System.getProperty("jellyfin.report")?.let { File(it).apply { parentFile?.mkdirs() }.writeText(out.toString()) }
        }
    }

    private lateinit var header: Map<String, String>
    private lateinit var base: String
    private lateinit var userId: String

    private fun <T> timed(what: String, block: () -> T, describe: (T) -> String): T {
        val t0 = System.nanoTime()
        val r = block()
        say("%-28s %5d ms  %s".format(what, (System.nanoTime() - t0) / 1_000_000, describe(r)))
        return r
    }

    private fun run(url: String, token: String, write: Boolean) {
        val device = System.getProperty("jellyfin.deviceId").orEmpty().ifEmpty { "navicheck" }
        base = url
        header = mapOf("Authorization" to "MediaBrowser Client=\"Navi\", Device=\"TV-Box\", DeviceId=\"$device\", Version=\"1\", Token=\"$token\"")
        val me = Http.requireOk(Http.get("$url/Users/Me", header), "Users/Me").json()
        userId = me.getString("Id")
        val host = FakeHost(mutableMapOf("jellyfin.token" to token))
        host.config.put("url", url).put("userId", userId).put("deviceId", device)
        val p = JellyfinPlugin().apply { init(host) }
        say("server $url, user ${me.optString("Name")}")

        val movies = timed("items movies (added)", { p.items(MediaQuery(MediaKind.MOVIE, MediaSort.ADDED, limit = 5)) }) { m ->
            "${m.total} total; " + m.items.joinToString { "${it.title} (${it.year}, ${it.runtimeMinutes} min)" }
        }
        assertTrue(movies.total > 0)
        // The last watched first ("die Serie von gestern"): a series' own user data has no last played date (measured
        // 2026-11-24: 0 of 5); asked for, its episodes give it (one request more).
        val series = timed("items series (played)", { p.items(MediaQuery(MediaKind.SERIES, MediaSort.PLAYED, limit = 5)) }) { s ->
            "${s.total} total, ${s.items.count { it.lastPlayedAt > 0 }} of ${s.items.size} with an own last played date; " + s.items.joinToString { it.title }
        }
        timed("items series (played, dates)", { p.items(MediaQuery(MediaKind.SERIES, MediaSort.PLAYED, limit = 10, facts = setOf(MediaFact.LAST_PLAYED))) }) { s ->
            "${s.items.count { it.lastPlayedAt > 0 }} of ${s.items.size} with a date from their episodes, newest first: " +
                s.items.filter { it.lastPlayedAt > 0 }.zipWithNext().all { (a, b) -> a.lastPlayedAt >= b.lastPlayedAt }
        }
        timed("items movies (played)", { p.items(MediaQuery(MediaKind.MOVIE, MediaSort.PLAYED, limit = 5)) }) { m ->
            "${m.items.count { it.lastPlayedAt > 0 }} of ${m.items.size} with a last played date, newest first: " +
                m.items.zipWithNext().all { (a, b) -> a.lastPlayedAt >= b.lastPlayedAt }
        }
        // The agents' library search (api/Actions.library): a text over movies and series, and filters on both kinds.
        val term = movies.items.first().title.take(4)
        timed("items search (movies+series)", { p.items(MediaQuery(MediaKind.OTHER, search = term, limit = 5)) }) { s ->
            "${s.total} hits for '$term': " + s.items.joinToString { "${it.title} (${it.kind})" }
        }
        timed("items unplayed (movies+series)", { p.items(MediaQuery(MediaKind.OTHER, unplayed = true, limit = 5,
            facts = setOf(MediaFact.OVERVIEW, MediaFact.GENRES), image = ImageKind.POSTER)) }) { s ->
            "${s.total} titles (${s.items.groupingBy { it.kind }.eachCount()}), genres on ${s.items.count { it.genres.isNotEmpty() }} of ${s.items.size}, " +
                "none played: ${s.items.none { it.played }}"
        }
        timed("items favourites", { p.items(MediaQuery(MediaKind.MOVIE, favorites = true, limit = 3)) }) { "${it.total} movies" }
        timed("items rating, page 2", { p.items(MediaQuery(MediaKind.MOVIE, MediaSort.RATING, start = 5, limit = 5)) }) { "${it.items.size} items" }
        // The overview's Darstellung panel: direction, filters, a year, the A–Z jump (a count of the names before a letter).
        timed("items name Z–A", { p.items(MediaQuery(MediaKind.MOVIE, reversed = true, limit = 3)) }) { "${it.total} total; " + it.items.joinToString { i -> i.title.take(1) } }
        timed("items unplayed", { p.items(MediaQuery(MediaKind.MOVIE, unplayed = true, limit = 1)) }) { "${it.total} movies" }
        timed("items started (series via next up)", { p.items(MediaQuery(MediaKind.SERIES, resumable = true, limit = 3)) }) { "${it.total} series" }
        movies.items.firstOrNull { it.year > 0 }?.let { m -> timed("items of ${m.year}", { p.items(MediaQuery(MediaKind.MOVIE, year = m.year, limit = 1)) }) { "${it.total} movies" } }
        timed("items before M (A–Z jump)", { p.items(MediaQuery(MediaKind.MOVIE, nameLessThan = "M", limit = 1)) }) { "${it.total} titles before M" }
        // The year filter's choices: per library (12.4's filters answer none without one).
        for (kind in listOf(MediaKind.MOVIE, MediaKind.SERIES)) {
            val years = timed("years ${kind.name.lowercase()}", { p.years(kind) }) { y ->
                "${y.size} years${y.firstOrNull()?.let { ", ${y.last()}–$it" } ?: ""}, newest first: ${y.zipWithNext().all { (a, b) -> a > b }}"
            }
            if (kind == MediaKind.MOVIE) assertTrue("movies have years of release", years.isNotEmpty())
        }
        timed("posters (Kompakt)", { p.items(MediaQuery(MediaKind.SERIES, image = ImageKind.POSTER, limit = 2)) }) { pg -> "${pg.items.count { it.image(ImageKind.POSTER, 300) != null }} of ${pg.items.size} with a poster" }
        val genres = timed("genres movies", { p.genres(MediaKind.MOVIE) }) { g ->
            "${g.size} genres, ${g.count { it.image != null }} with a picture, ${g.mapNotNull { it.image }.toSet().size} distinct; " +
                g.take(5).joinToString { it.name }
        }
        genres.firstOrNull()?.let { g -> timed("items by genre", { p.items(MediaQuery(MediaKind.MOVIE, genre = g.id, limit = 3)) }) { "${it.total} movies" } }
        val seriesGenres = timed("genres series", { p.genres(MediaKind.SERIES) }) { "${it.size} genres" }
        // The agents' genre without a kind: Navi joins both lists by name; a genre's id then filters movies and series.
        val shared = seriesGenres.firstOrNull { s -> genres.any { it.name == s.name } }
        say("  genres of both kinds: ${(genres + seriesGenres).distinctBy { it.name }.size}; the same id in both: " +
            (shared?.let { s -> genres.first { it.name == s.name }.id == s.id } ?: "no shared genre"))
        (shared ?: seriesGenres.firstOrNull())?.let { g ->
            timed("items by genre, unplayed (m+s)", { p.items(MediaQuery(MediaKind.OTHER, genre = g.id, unplayed = true, limit = 5)) }) { s ->
                "${s.total} titles (${s.items.groupingBy { it.kind }.eachCount()})"
            }
        }

        // Ansehen phase 1 (owner 2026-11-29): the rows to continue, new episodes count as new, the series' facts.
        timed("continue movies (Weiterschauen)", { p.items(MediaQuery(MediaKind.MOVIE, MediaSort.PLAYED, resumable = true, limit = 100)) }) { m ->
            "${m.items.size} started, with a position: ${m.items.count { it.positionMs > 0 }}, the last watched first: " +
                m.items.zipWithNext().all { (a, b) -> a.lastPlayedAt >= b.lastPlayedAt }
        }
        timed("next up list (Als Nächstes)", { p.nextUpList(100) }) { l ->
            "${l.size} series, distinct: ${l.mapNotNull { it.seriesId }.toSet().size == l.size}, started: ${l.count { it.progress > 0f }}"
        }
        timed("series new (last added)", { p.items(MediaQuery(MediaKind.SERIES, MediaSort.ADDED, limit = 5)) }) { s -> s.items.joinToString { it.title } }
        timed("age ratings (movies)", { p.items(MediaQuery(MediaKind.MOVIE, limit = 60)) }) { m ->
            m.items.mapNotNull { it.ageRating }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(8).joinToString { "${it.key}×${it.value}" }
        }

        val movie = movies.items.first()
        timed("details movie", { assertNotNullAnd(p.details(movie.id)) }) { d ->
            "${d.genres}, similar ${d.similar.size}, age ${d.item.ageRating}, trailers ${d.item.trailerCount}/${d.trailers.size}"
        }
        val show = series.items.firstOrNull()
        if (show != null) {
            timed("details series", { assertNotNullAnd(p.details(show.id)) }) { d ->
                "${d.seasons.size} seasons (${d.seasons.joinToString { "${it.number}" }}), similar ${d.similar.size}, " +
                    "status ${d.item.status}, years ${d.item.year}–${d.item.endYear}, upcoming ${d.upcoming?.let { "S${it.seasonNumber}E${it.episodeNumber} at ${it.premiereAt}" }}, " +
                    "season pictures ${d.seasons.count { it.image != null }} of ${d.seasons.size}"
            }
            val seasons = timed("seasons", { p.seasons(show.id) }) { s ->
                "${s.size} seasons; episodes/unwatched " + s.joinToString { "${it.number}: ${it.episodeCount}/${it.unplayedCount}" }
            }
            // The seasons' counts against their episode lists (the agents' item details).
            val all = timed("episodes of the series", { p.episodes(show.id, null) }) { e ->
                "${e.size} episodes, ${e.count { !it.played }} unwatched; series says ${show.unplayedCount} unwatched"
            }
            for (s in seasons) {
                val eps = all.filter { it.seasonNumber == s.number }
                if (eps.size != s.episodeCount || eps.count { !it.played } != s.unplayedCount) {
                    say("  season ${s.number}: counts ${s.episodeCount}/${s.unplayedCount}, episode list ${eps.size}/${eps.count { !it.played }}")
                }
            }
            timed("episodes first season", { p.episodes(show.id, seasons.firstOrNull()?.id) }) { e ->
                "${e.size} episodes; first: ${e.firstOrNull()?.let { "${it.subtitle} (name ${it.name})" }}"
            }
            timed("next up", { p.nextUp(show.id) }) { it?.let { n -> "${n.seriesName}: ${n.subtitle}" } ?: "none" }
        }
        val resume = timed("continue watching", { p.continueWatching(3) }) { c ->
            "${c.count { it.lastPlayedAt > 0 }} of ${c.size} with a last played date; " + c.joinToString { it.title }.ifEmpty { "none" }
        }.firstOrNull()
        timed("search", { p.search(movie.title.take(4), 5) }) { s -> s.joinToString { it.title } }

        // Ansehen phase 2 (read-only; counts, no titles).
        timed("last finished movie / series", { p.lastFinished(MediaKind.MOVIE) to p.lastFinished(MediaKind.SERIES) }) { (m, s) ->
            "movie ${if (m != null) "yes" else "none"}, series ${if (s != null) "yes" else "none"}"
        }
        timed("similar (Weil du …)", { p.similar(movie.id, 20) }) { "${it.size} titles" }
        timed("played movies (Nochmals)", { p.items(MediaQuery(MediaKind.MOVIE, MediaSort.PLAYED, played = true, limit = 20)) }) { "${it.total} played" }
        val withPeople = timed("details movie (phase 2)", { assertNotNullAnd(p.details(movie.id)) }) { d ->
            "people ${d.people.size} (${d.people.count { it.image != null }} with portraits), web trailers ${d.trailerUrls.size}, " +
                "extras ${d.extras.size}, collection ${d.collection?.let { "part ${it.index} of ${it.count}" } ?: "none"}"
        }
        withPeople.people.firstOrNull()?.let { person ->
            timed("person", { assertNotNullAnd(p.person(person.id)) }) { d ->
                "bio ${d.overview?.length ?: 0} chars, born ${d.born > 0}, ${d.titles.size} titles, ${d.roles.size} roles"
            }
        }
        timed("studios movies / series", { p.studios(MediaKind.MOVIE) to p.studios(MediaKind.SERIES) }) { (m, s) ->
            "${m.size} studios (${m.count { it.images.isNotEmpty() }} with stills), ${s.size} networks"
        }
        val ratings = timed("age ratings (filter)", { p.ageRatings(MediaKind.MOVIE) }) { "${it.size} ratings" }
        for ((what, q) in listOf(
            "filter 4K" to MediaQuery(MediaKind.MOVIE, uhd = true, limit = 0),
            "filter subtitles" to MediaQuery(MediaKind.MOVIE, subtitles = true, limit = 0),
            "filter audio ger" to MediaQuery(MediaKind.MOVIE, audioLanguage = "ger", limit = 0),
            "filter age up to 12" to MediaQuery(MediaKind.MOVIE, ageRatings = ratings.filter { r ->
                Regex("^(?:(?:fsk|fsf|ch|de|at|ab)[-\\s/]?)?(\\d{1,2})\\+?$", RegexOption.IGNORE_CASE).matchEntire(r.trim())?.groupValues?.get(1)?.toInt()?.let { it <= 12 } == true
            }, limit = 0),
        )) timed(what, { p.items(q) }) { "${it.total} of ${movies.total}" }

        say("")
        val assFile = library()

        say("")
        val targets = listOfNotNull(movie, resume).distinctBy { it.id }.map { it.id to it.title } +
            listOfNotNull(assFile?.let { it to "(a file with an ASS track)" })
        for ((targetId, targetTitle) in targets) {
            val src = timed("playback", { p.playback(targetId, realBox) }) { s -> s?.method?.toString() ?: "no stream for the box profile" }
                ?: continue
            val target = object { val id = targetId; val title = targetTitle }
            say("  ${target.title}: start ${src.startMs / 1000} s of ${src.durationMs / 1000} s, audio ${src.audioTracks.size} " +
                "(chosen ${src.audioIndex}), subtitles ${src.subtitleTracks.size} (text ${src.subtitles.size}, chosen ${src.subtitleIndex}), " +
                "segments ${src.segments.map { it.kind }}, next ${src.next?.subtitle}; video ${src.width}x${src.height} " +
                "${src.frameRate} fps, hdr ${src.hdr}; ${src.kind} ${src.seriesName ?: ""} S${src.seasonNumber}E${src.episodeNumber}")
            say("  url ${src.url.substringBefore('?')}  (${src.url.substringAfter('?', "").split('&').size} params, token in URL: ${src.url.contains(token)})")
            src.url.substringAfter("TranscodeReasons=", "").substringBefore('&').ifEmpty { null }?.let { say("  transcode reasons: $it") }
            assertTrue(!src.url.contains(token))
            // The stream answers with the header alone: the first bytes of the file, or the HLS playlists (no segment,
            // so the server starts no transcode).
            if (src.url.contains("/stream?")) {
                val r = Http.request("GET", src.url, src.headers + ("Range" to "bytes=0-1023"), timeoutMs = 10_000)
                say("  stream: HTTP ${r.code}, ${r.body.size} bytes")
                assertTrue(r.code == 200 || r.code == 206)
            } else {
                val master = Http.request("GET", src.url, src.headers, timeoutMs = 20_000)
                val text = master.text()
                say("  master.m3u8: HTTP ${master.code}, ${text.lines().count { it.startsWith("#EXT-X-STREAM-INF") }} variants")
                assertEquals(200, master.code)
                text.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.let { variant ->
                    val v = Http.request("GET", src.url.substringBefore("master.m3u8") + variant, src.headers, timeoutMs = 20_000)
                    say("  main.m3u8: HTTP ${v.code}, ${v.text().lines().count { it.startsWith("#EXTINF") }} segments")
                }
            }
            // What the player meets when the person picks a subtitle: the first request of an embedded track makes the
            // server read the whole file; later ones come from its cache.
            val ass = src.subtitleTracks.filter { it.label.contains("ASS", true) && it.index in src.subtitles }.map { it.index }
            for (i in (ass.take(1) + src.subtitles.keys.take(2)).distinct()) {
                val u = src.subtitles.getValue(i)
                val label = src.subtitleTracks.firstOrNull { it.index == i }?.label.orEmpty()
                for (attempt in 1..2) {
                    val t0 = System.nanoTime()
                    val r = try { Http.request("GET", u, src.headers, timeoutMs = 120_000) } catch (e: Exception) { null }
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    val srt = r?.text()?.let { it.contains("-->") && !it.contains("[Script Info]") } == true
                    say("  subtitle $i (${label.substringAfter(" - ").substringBefore(" - ")}${if (label.contains("Extern", true)) ", external file" else ", embedded"}) " +
                        "request $attempt: " + (r?.let { "HTTP ${it.code}, ${it.body.size} bytes, SRT $srt" } ?: "timed out") + " in $ms ms")
                    if (r == null) break
                }
            }
            if (write && targetId == resume?.id) {
                // At the saved position: the resume point stays; only "last played" moves.
                p.report(PlaybackReport(PlaybackEvent.START, src, src.startMs, false))
                p.report(PlaybackReport(PlaybackEvent.PROGRESS, src, src.startMs, false))
                p.report(PlaybackReport(PlaybackEvent.STOP, src, src.startMs, false))
                val after = p.continueWatching(5).firstOrNull { it.id == target.id }
                say("  reported start/progress/stop at ${src.startMs / 1000} s; still in continue watching: ${after != null}")
            }
        }
        if (write) {
            val before = movie.favorite
            p.setFavorite(movie.id, !before)
            val flipped = p.details(movie.id)?.item?.favorite
            p.setFavorite(movie.id, before)
            say("favourite ${movie.title}: $before → $flipped → ${p.details(movie.id)?.item?.favorite}")
        }
    }

    private fun get(path: String): JSONObject = Http.requireOk(Http.get(base + path, header, timeoutMs = 60_000), path.substringBefore('?')).json()

    /**
     * What the library is made of (all movies, a random sample of episodes) and what the server decides per kind of
     * file for the box's profile: one PlaybackInfo per kind (up to two items each), with HEVC in the HLS stream and
     * without. Counts and codecs only.
     */
    /** Returns a file with an ASS subtitle track (its id), if the library has one, for the subtitle check. */
    private fun library(): String? {
        val movies = get("/Items?userId=$userId&includeItemTypes=Movie&recursive=true&fields=MediaSources&enableImages=false&enableUserData=false&limit=2000")
        val episodes = get("/Items?userId=$userId&includeItemTypes=Episode&recursive=true&isMissing=false&fields=MediaSources&enableImages=false&enableUserData=false&sortBy=Random&limit=400")
        val files = ArrayList<MediaFile>()
        for ((label, o) in listOf("movie" to movies, "episode" to episodes)) {
            for (it in o.getJSONArray("Items").objects()) MediaFile.of(label, it)?.let(files::add)
        }
        say("library: ${movies.optInt("TotalRecordCount")} movies (all), ${files.count { it.kind == "episode" }} of ${episodes.optInt("TotalRecordCount")} episodes (random sample)")
        fun tally(name: String, values: List<String>) =
            say("  %-14s %s".format(name, values.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" }))
        tally("container", files.map { it.container })
        tally("video", files.map { it.videoKey })
        tally("resolution", files.map { it.resolution })
        tally("range", files.map { it.range })
        tally("default audio", files.map { it.defaultAudio })
        tally("all audio", files.flatMap { it.audio })
        tally("subtitles", files.flatMap { it.subtitles }.ifEmpty { listOf("none") })
        tally("bitrate", files.map { it.bitrateBucket })

        val profileH264 = JfPlayback.deviceProfile(realBox)
        val profileHevc = JfPlayback.deviceProfile(realBox, listOf("h264", "hevc"))
        val groups = files.groupBy { it.decisionKey }.entries.sortedByDescending { it.value.size }
        say("decisions for the box (per-codec caps, 5.1 out; HLS h264 | HLS h264,hevc), per kind of file:")
        val methods = HashMap<String, Int>()
        val methodsHevc = HashMap<String, Int>()
        val reasonsAll = HashMap<String, Int>()
        val burnIn = HashMap<String, Int>()
        for ((key, group) in groups.take(45)) {
            val results = group.take(2).map { f -> decide(f.id, profileH264, realBox) to decide(f.id, profileHevc, realBox) }
            val (a, b) = results.first()
            methods.merge(a.method, group.size, Int::plus)
            methodsHevc.merge(b.method, group.size, Int::plus)
            a.reasons.split(',').filter { it.isNotEmpty() }.forEach { reasonsAll.merge(it, group.size, Int::plus) }
            results.mapNotNull { it.first.burnIn }.forEach { burnIn.merge(it, 1, Int::plus) }
            val same = results.all { it.first.method == a.method }
            say("  %4d × %s → %s%s | %s".format(group.size, key, a.method + (a.reasons.ifEmpty { null }?.let { " [$it]" } ?: ""),
                if (same) "" else " (varies)", b.method))
        }
        say("  methods (weighted by files): $methods; with HEVC in HLS: $methodsHevc")
        say("  reasons (weighted by files): ${reasonsAll.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" }}")
        say("  default subtitles behind a burn-in, and text twins used (sampled items): ${burnIn.entries.joinToString { "${it.key} ×${it.value}" }.ifEmpty { "none" }}")
        say("  AUDIO = transcode of the audio only (video passed through); VIDEO = the video is encoded")
        return files.firstOrNull { f -> f.subtitles.any { it.startsWith("ass") } }?.id
    }

    /** The box as the player measures it (hardware decoders per codec, AC3/E-AC3 passthrough = 5.1 out). */
    private val realBox = PlaybackDevice(
        name = "Navi check",
        videoCodecs = setOf("h264", "hevc", "vp9", "av1"),
        audioCodecs = setOf("aac", "mp3", "ac3", "eac3", "flac", "opus", "vorbis"),
        containers = setOf("mp4", "m4v", "mov", "mkv", "ts", "webm"),
        maxWidth = 3840, maxHeight = 2160, hdr = setOf("hdr10", "hlg"), maxAudioChannels = 6,
        video = listOf(
            VideoCodecCaps("h264", 3840, 2160, tenBit = false, profiles = setOf("constrained baseline", "baseline", "main", "high"), level = 51),
            VideoCodecCaps("hevc", 3840, 2160, tenBit = true, hdr = setOf("hdr10", "hlg"), profiles = setOf("main", "main 10"), level = 153),
            VideoCodecCaps("vp9", 3840, 2160, tenBit = true, hdr = setOf("hdr10", "hlg")),
            VideoCodecCaps("av1", 3840, 2160, tenBit = true, hdr = setOf("hdr10", "hlg")),
        ),
    )

    private class Decision(val method: String, val reasons: String, val burnIn: String?)

    private fun playbackInfo(id: String, profile: JSONObject, d: PlaybackDevice, sub: Int?): JSONObject {
        val body = JfPlayback.playbackInfoBody(userId, d, profile, 0, null, sub)
        return Http.requireOk(Http.request("POST", "$base/Items/$id/PlaybackInfo?userId=$userId", header, body.toString().toByteArray(), timeoutMs = 60_000), "PlaybackInfo").json()
    }

    /**
     * What the plugin ends up with for [id] (incl. its retry with a picture subtitle's text twin): the play method and
     * the transcode reasons; for a burn-in, what the subtitle is.
     */
    private fun decide(id: String, profile: JSONObject, d: PlaybackDevice): Decision {
        var info = playbackInfo(id, profile, d, null)
        val twin = JfPlayback.textAlternative(info)
        var note: String? = null
        if (twin != null) {
            note = "picture default → text twin"
            info = playbackInfo(id, profile, d, twin)
        }
        val src = info.optJSONArray("MediaSources")?.objects()?.firstOrNull() ?: return Decision("none (${info.optString("ErrorCode")})", "", null)
        val (method, url) = JfPlayback.choose(src, id, base, "navicheck", info.optString("PlaySessionId"), false) ?: return Decision("none", "", null)
        val reasons = url.substringAfter("TranscodeReasons=", "").substringBefore('&')
        val streams = src.optJSONArray("MediaStreams")?.objects().orEmpty()
        val burnIn = if ("SubtitleCodecNotSupported" in reasons) {
            val sub = streams.firstOrNull { it.optString("Type") == "Subtitle" && it.optInt("Index") == src.optInt("DefaultSubtitleStreamIndex", -2) }
            val audio = streams.firstOrNull { it.optString("Type") == "Audio" && it.optInt("Index") == src.optInt("DefaultAudioStreamIndex", -2) }
            sub?.let { "${it.optString("Codec").lowercase()} ${it.optString("Language")} forced=${it.optBoolean("IsForced")} default=${it.optBoolean("IsDefault")} (audio ${audio?.optString("Language")}, no text twin)" }
        } else note
        val video = streams.firstOrNull { it.optString("Type") == "Video" }
        val label = when {
            method == PlayMethod.DIRECT_STREAM && url.contains("master.m3u8") -> "REMUX"
            method == PlayMethod.TRANSCODE -> if (video != null && JfPlayback.videoCopied(video, method, url)) "AUDIO" else "VIDEO"
            else -> method.toString()
        }
        return Decision(label, reasons, burnIn)
    }

    private fun <T> assertNotNullAnd(v: T?): T { assertNotNull(v); return v!! }
}

/** One file of the library as far as playback decisions go (the first media source). */
private class MediaFile(
    val id: String, val kind: String, val container: String, val videoKey: String, val resolution: String, val range: String,
    val defaultAudio: String, val audio: List<String>, val subtitles: List<String>, val bitrateBucket: String,
) {
    /** What the server's decision depends on most. */
    val decisionKey get() = "$container $videoKey $range $resolution | $defaultAudio | audio ${audio.size}"

    companion object {
        fun of(kind: String, item: JSONObject): MediaFile? {
            val src = item.optJSONArray("MediaSources")?.objects()?.firstOrNull() ?: return null
            val streams = src.optJSONArray("MediaStreams")?.objects().orEmpty()
            val v = streams.firstOrNull { it.optString("Type") == "Video" }
            val audio = streams.filter { it.optString("Type") == "Audio" }
            val defaultAudio = audio.firstOrNull { it.optBoolean("IsDefault") } ?: audio.firstOrNull()
            fun a(s: JSONObject) = "${s.optString("Codec")} ${s.optInt("Channels")}ch"
            val h = v?.optInt("Height") ?: 0
            val mbps = src.optLong("Bitrate", 0) / 1_000_000
            return MediaFile(
                id = item.optString("Id"),
                kind = kind,
                container = src.optString("Container"),
                videoKey = v?.let { "${it.optString("Codec")} ${it.optString("Profile")} L${it.optString("Level")} ${it.optInt("BitDepth")}bit" } ?: "no video",
                resolution = when { h == 0 -> "?"; h <= 576 -> "SD"; h <= 720 -> "720p"; h <= 1080 -> "1080p"; else -> "2160p" },
                range = v?.optString("VideoRangeType")?.ifEmpty { null } ?: "?",
                defaultAudio = defaultAudio?.let(::a) ?: "no audio",
                audio = audio.map(::a),
                subtitles = streams.filter { it.optString("Type") == "Subtitle" }
                    .map { "${it.optString("Codec").lowercase()}${if (it.optBoolean("IsExternal")) " (ext)" else ""}" },
                bitrateBucket = when { mbps < 5 -> "<5 Mbit/s"; mbps < 15 -> "5–15"; mbps < 40 -> "15–40"; mbps < 60 -> "40–60"; else -> "≥60" },
            )
        }
    }
}
