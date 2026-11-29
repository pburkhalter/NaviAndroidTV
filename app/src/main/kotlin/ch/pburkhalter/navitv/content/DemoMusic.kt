package ch.pburkhalter.navitv.content

import android.os.SystemClock
import ch.pburkhalter.navitv.core.ArtistPage
import ch.pburkhalter.navitv.core.LastPlayed
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicDevice
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.MusicShelf
import ch.pburkhalter.navitv.core.NowPlaying
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images

/**
 * Made-up music for the emulator (config `ui.demo` while no music service is ready): the albums and artists of the
 * design's catalog (`Navi/Design/design-system/catalog.json`) with its art, its playlists and radio stations (25, 26),
 * "Good Company" with the tracks of 13 and "Ruhige Momente" with those of 52, plus made-up titles so the lists scroll.
 * Playback is simulated on local state (play, pause, next, seek, a queue), so the player can be tried; nothing plays.
 */
object DemoMusic : MusicService {
    override val id = "demo-music"
    override val name: String get() = t("demo.music.name")
    override val description: String get() = t("demo.music.name")

    override fun status() = PluginStatus(true, t("common.ready"))

    override val features = setOf(MusicFeature.ALBUMS, MusicFeature.ARTISTS, MusicFeature.PLAYLISTS, MusicFeature.STATIONS,
        MusicFeature.QUEUE, MusicFeature.SEEK, MusicFeature.SHUFFLE)

    override fun count(kind: MusicKind): Int = when (kind) {
        MusicKind.ALBUM -> albums.size
        MusicKind.ARTIST -> artists.size
        MusicKind.PLAYLIST -> playlists.size
        else -> -1
    }

    private fun img(art: String) = Images.ART + art
    private val ART = listOf("lake", "landscape", "aurora", "lake", "landscape")

    // catalog.json: album-* (title, artist, art) in the design's order, then made-up ones.
    private val ALBUMS = listOf(
        Triple("Good Company", "Balmorhea", "lake"), Triple("Waldlicht", "Lena Merten", "landscape"), Triple("Awake", "Tycho", "lake"),
        Triple("Dive", "Ólafur Arnalds", "aurora"), Triple("Home", "Dustin O’Halloran", "landscape"), Triple("Reflections", "Hania Rani", "lake"),
        Triple("Horizons", "Max Richter", "landscape"), Triple("Dust", "Nils Frahm", "aurora"), Triple("Sturmküste", "Kiasmos", "lake"),
        Triple("Tides", "Helios", "landscape"),
    ) + listOf("Morgenstille", "Lichtungen", "Flussabwärts", "Nachtfahrt", "Sommerregen", "Bergnebel").mapIndexed { i, n ->
        Triple(n, listOf("Laura Masotto", "Peter Broderick", "Balmorhea", "Tycho")[i % 4], ART[i % ART.size])
    }
    private val ARTISTS = listOf("Balmorhea" to "lake", "Tycho" to "landscape", "Nils Frahm" to "aurora", "Ólafur Arnalds" to "lake",
        "Hania Rani" to "landscape", "Max Richter" to "lake", "Helios" to "landscape", "Kiasmos" to "aurora", "Peter Broderick" to "lake",
        "Laura Masotto" to "landscape")
    private val PLAYLISTS = listOf("Ruhige Momente", "Fokus", "Abendlicht", "Unterwegs", "Klassik", "Neuentdeckungen")
    private val STATIONS = listOf("Ambient Radio", "Piano", "Klassik", "Elektronisch", "Jazz", "Entdecken")
    private val TRACK_NAMES = listOf("Anfang", "Wege", "Good Company", "Abend", "Heimwärts", "Lichtung", "Stille", "Flug", "Ufer",
        "Atem", "Weite", "Nachklang")

    private val albums: List<MusicItem> by lazy {
        ALBUMS.mapIndexed { i, (title, artist, art) ->
            MusicItem("a$i", title, artist, img(art), "demo:album:$i", kind = MusicKind.ALBUM, detail = t("demo.music.genre"),
                artistUri = "demo:artist:${ARTISTS.indexOfFirst { it.first == artist }}", largeImageUrl = img(art))
        }
    }
    private val artists: List<MusicItem> by lazy {
        ARTISTS.mapIndexed { i, (name, art) ->
            MusicItem("r$i", name, "", img(art), "demo:artist:$i", kind = MusicKind.ARTIST, detail = t("demo.music.artist_detail"), largeImageUrl = img(art))
        }
    }
    private val playlists: List<MusicItem> by lazy {
        PLAYLISTS.mapIndexed { i, n ->
            MusicItem("p$i", n, t("demo.music.playlist_by"), img(ART[(i + 1) % ART.size]), "demo:playlist:$i", kind = MusicKind.PLAYLIST,
                detail = t("demo.music.playlist_detail"), largeImageUrl = img(ART[(i + 1) % ART.size]))
        }
    }
    private val stations: List<MusicItem> by lazy {
        STATIONS.mapIndexed { i, n ->
            MusicItem("s$i", n, t("demo.music.station_detail"), img(ART[(i + 2) % ART.size]), "demo:station:$i", kind = MusicKind.STATION,
                largeImageUrl = img(ART[(i + 2) % ART.size]))
        }
    }

    /** The tracks of an album or a playlist (design 13 and 52; the others five made-up titles each). */
    private fun tracksOf(c: MusicItem): List<MusicItem> {
        val names: List<Pair<String, MusicItem?>> = when {
            c.uri == "demo:album:0" -> TRACK_NAMES.take(5).map { it to null }
            c.uri == "demo:playlist:0" -> albums.take(5).map { it.title to it }
            c.kind == MusicKind.PLAYLIST -> (0 until 8 + c.id.drop(1).toInt() * 3).map { k -> albums[(k * 3 + 1) % albums.size].let { TRACK_NAMES[(k + 5) % TRACK_NAMES.size] to it } }
            else -> (0 until 5).map { k -> TRACK_NAMES[(k + c.id.drop(1).toInt()) % TRACK_NAMES.size] to null }
        }
        return names.mapIndexed { k, (n, from) ->
            val src = from ?: c
            MusicItem("${c.id}t$k", n, if (from != null) from.subtitle else c.subtitle, src.imageUrl, "${c.uri}:track:$k", contextUri = c.uri,
                durationMs = (180_000L + (k * 37 + c.title.length * 11) % 170 * 1000L), detail = src.title, artistUri = src.artistUri,
                largeImageUrl = src.largeImageUrl)
        }
    }

    private fun container(uri: String?): MusicItem? = (albums + playlists).firstOrNull { it.uri == uri }

    override fun albums(start: Int, limit: Int) = albums.drop(start).take(limit)
    override fun artists(start: Int, limit: Int) = artists.drop(start).take(limit)
    override fun playlists(start: Int, limit: Int) = playlists.drop(start).take(limit)
    override fun stations() = stations
    override fun tracks(container: MusicItem) = tracksOf(container)

    override fun artist(artist: MusicItem): ArtistPage? {
        val uri = if (artist.kind == MusicKind.ARTIST) artist.uri else artist.artistUri
        val a = artists.firstOrNull { it.uri == uri } ?: return null
        val own = albums.filter { it.subtitle == a.title }
        return ArtistPage(a, own.flatMap { tracksOf(it) }.take(10), own, artists.filter { it !== a }.take(5))
    }

    override fun shelves() = listOf(MusicShelf(t("demo.music.name"), albums.take(5)))
    override fun search(query: String) = (albums + artists + playlists).filter { it.title.contains(query, ignoreCase = true) }
    override fun recentlyPlayed(limit: Int) = albums.take(limit)

    // ---- Für dich (owner 2026-11-29): the containers of the drafts' order, an artist among them --------------------

    override fun recentContexts(limit: Int) =
        listOf(albums[1], playlists[0], artists[3], albums[10], playlists[1], albums[13], albums[14], playlists[2], albums[4], artists[1])
            .map { when (it.kind) {
                MusicKind.PLAYLIST -> line(it, t("demo.music.playlist_line", tracksOf(it).size))
                MusicKind.ALBUM -> line(it, t("demo.music.album_line", it.subtitle))
                else -> line(it, t("music.artist"))
            } }
            .take(limit)

    /** [i] with the row's second line [s] („Album · Lena Merten“). */
    private fun line(i: MusicItem, s: String) = MusicItem(i.id, i.title, s, i.imageUrl, i.uri, i.contextUri, i.kind, i.durationMs, i.detail,
        i.artistUri, i.largeImageUrl, i.tracksHidden)

    override fun topArtists(limit: Int) = artists.take(limit)

    /** Waldlicht, yesterday evening, stopped in „Lichtung“ at 2:14. */
    override fun lastPlayed(): LastPlayed {
        val al = albums[1]
        val day = 24 * 3600_000L
        return LastPlayed(line(al, t("demo.music.album_line", al.subtitle)), tracksOf(al)[0], System.currentTimeMillis() - day, 134_000L)
    }

    @Synchronized
    override fun resume(last: LastPlayed, deviceId: String?) {
        play(last.track, deviceId)
        posMs = last.positionMs
    }

    /** A made-up link the demo home understands ([describe]). */
    override fun shareLink(uri: String): String = LINK + uri

    /** What [link] ([shareLink]) plays: title, artist, picture (the demo home's speakers show it). */
    fun describe(link: String): Triple<String, String, String?>? {
        val uri = link.removePrefix(LINK)
        val c = (albums + playlists + artists).firstOrNull { it.uri == uri } ?: container(uri.substringBefore(":track:")) ?: return null
        val tr = if (c.kind == MusicKind.ARTIST) artist(c)?.topTracks?.firstOrNull() else tracksOf(c).firstOrNull { it.uri == uri } ?: tracksOf(c).firstOrNull()
        return Triple(tr?.title ?: c.title, tr?.subtitle ?: c.subtitle, tr?.imageUrl ?: c.imageUrl)
    }

    private const val LINK = "https://demo.example.com/play/"

    // ---- simulated playback ---------------------------------------------------------------------------------------

    private var queue: List<MusicItem> = emptyList()
    private var index = 0
    private var live: MusicItem? = null
    private var playing = true
        set(v) { if (field && !v) pausedAt = SystemClock.uptimeMillis() else if (v) pausedAt = Long.MAX_VALUE; field = v }
    private var posMs = 134_000L
    private var since = SystemClock.uptimeMillis()
    private var shuffled = false

    /** Shuffle on: the next [play] of a container plays its tracks in a random order. */
    @Synchronized
    override fun shuffle(on: Boolean) { shuffled = on }

    private fun current(): MusicItem? = live ?: queue.getOrNull(index)

    /** Moves the position on with the clock; at a track's end the next one starts. */
    private fun advance() {
        val now = SystemClock.uptimeMillis()
        if (playing) posMs += now - since
        since = now
        val c = current() ?: return
        while (live == null && c.durationMs > 0 && posMs >= current()!!.durationMs) {
            posMs -= current()!!.durationMs
            if (index + 1 < queue.size) index++ else { index = 0; playing = false; posMs = 0; break }
        }
    }

    @Synchronized
    override fun nowPlaying(): NowPlaying? {
        if (queue.isEmpty() && live == null) { queue = tracksOf(albums[0]); index = 2 } // design 08: "Good Company", 2:14 of 5:28
        advance()
        // Paused a while, the player goes away like Navi's own Spotify player (Für dich then shows what played last).
        if (!playing && SystemClock.uptimeMillis() - pausedAt > GONE_MS) return null
        val c = current() ?: return null
        val isLive = live != null
        return NowPlaying(c.title, c.subtitle, c.imageUrl, playing, if (isLive) 0 else posMs, if (isLive) 0 else c.durationMs,
            devices().firstOrNull { it.id == device }?.name, device, volume, album = if (isLive) null else c.detail, trackUri = c.uri, contextUri = c.contextUri,
            largeImageUrl = c.largeImageUrl, shuffle = shuffled)
    }

    @Synchronized
    override fun play(item: MusicItem, deviceId: String?) {
        advance()
        live = null
        when (item.kind) {
            MusicKind.STATION -> { live = item; queue = emptyList() }
            MusicKind.TRACK -> {
                val list = container(item.contextUri)?.let { tracksOf(it) } ?: listOf(item)
                queue = list
                index = list.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
            }
            MusicKind.ARTIST -> { queue = artist(item)?.topTracks.orEmpty(); index = 0 }
            else -> { queue = tracksOf(item).let { if (shuffled) it.shuffled() else it }; index = 0 }
        }
        posMs = 0
        playing = true
    }

    @Synchronized
    override fun control(action: MusicControl) {
        advance()
        when (action) {
            MusicControl.TOGGLE -> playing = !playing
            MusicControl.PLAY -> playing = true
            MusicControl.PAUSE -> playing = false
            MusicControl.NEXT -> if (index + 1 < queue.size) { index++; posMs = 0 }
            MusicControl.PREVIOUS -> if (posMs > 3000 || index == 0) posMs = 0 else { index--; posMs = 0 }
        }
    }

    /** When it was last paused (see [nowPlaying]). */
    private var pausedAt = Long.MAX_VALUE
    private const val GONE_MS = 60_000L

    @Synchronized
    override fun seek(positionMs: Long) {
        advance()
        posMs = positionMs.coerceIn(0, current()?.durationMs?.takeIf { it > 0 } ?: positionMs)
    }

    @Synchronized
    override fun queue(): List<MusicItem> = if (live != null) emptyList() else queue.drop(index + 1)

    /** The volume of the device it plays on (kept, so Musik's volume shows what was set). */
    @Volatile private var volume = 40

    override fun setVolume(percent: Int) { volume = percent.coerceIn(0, 100) }
    /** Navi on this TV (where the demo plays) and a phone that is ready. */
    override fun devices() = listOf(MusicDevice(NAVI, "Navi", "tv", device == NAVI, volume), MusicDevice(PHONE, t("demo.music.phone"), "smartphone", device == PHONE, 60))

    @Synchronized
    override fun transfer(deviceId: String) { device = deviceId }

    private const val NAVI = "demo-navi"
    private const val PHONE = "demo-phone"
    private var device = NAVI
}
