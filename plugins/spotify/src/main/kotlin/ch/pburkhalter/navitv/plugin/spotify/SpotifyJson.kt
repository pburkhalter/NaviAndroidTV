package ch.pburkhalter.navitv.plugin.spotify

import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.net.forEachObject
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject

// Web API objects → MusicItem. Fields Spotify removed for Development Mode apps in 2026 (popularity, followers,
// label, genres …) are never read; every other field is optional, a missing one gives a shorter line.

/** Contexts a track can be started in with an offset (the Web API allows offsets only in albums and playlists). */
internal fun offsetContext(uri: String?) = uri?.takeIf { it.startsWith("spotify:playlist:") || it.startsWith("spotify:album:") }

/**
 * A full or simplified track object; [image], [large] and [album] stand in when the object has no album (the tracks
 * of an album). A local file has no id (JSON null): "".
 */
internal fun track(t: JSONObject, context: String?, image: String? = null, album: String? = null, large: String? = null): MusicItem {
    val covers = t.optJSONObject("album")?.optJSONArray("images")
    return MusicItem(
        t.str("id").orEmpty(), t.optString("name"), artists(t), images(covers) ?: image, t.optString("uri"), offsetContext(context),
        MusicKind.TRACK, t.optLong("duration_ms"), t.optJSONObject("album").str("name") ?: album,
        artistUri = firstArtist(t), largeImageUrl = largeImage(covers) ?: large,
    )
}

/** Whether a track of a list can be played: not a local file, not an episode, not blocked in the account's market. */
internal fun playable(t: JSONObject?, isLocal: Boolean = false) = t != null && !isLocal && !t.optBoolean("is_local") &&
    t.optString("type", "track") == "track" && t.optString("uri").startsWith("spotify:track:") && t.optBoolean("is_playable", true)

/** Detail "2021 · 12 tracks". */
internal fun album(al: JSONObject): MusicItem {
    val year = al.str("release_date")?.take(4)?.takeIf { y -> y.length == 4 && y.all { it.isDigit() } }
    val n = al.optInt("total_tracks", -1)
    val covers = al.optJSONArray("images")
    return MusicItem(al.optString("id"), al.optString("name"), artists(al), images(covers), al.optString("uri"),
        kind = MusicKind.ALBUM, detail = listOfNotNull(year, if (n >= 0) tracksText(n) else null).joinToString(" · ").ifEmpty { null },
        artistUri = firstArtist(al), largeImageUrl = largeImage(covers))
}

internal fun artist(a: JSONObject) = MusicItem(
    a.optString("id"), a.optString("name"), t("spotify.artist"), images(a.optJSONArray("images")), a.optString("uri"),
    kind = MusicKind.ARTIST, largeImageUrl = largeImage(a.optJSONArray("images")),
)

/**
 * Subtitle "12 tracks" when Spotify tells (own playlists), else "Playlist"; detail the owner's name. [hidden]: someone
 * else's playlist, whose tracks Spotify does not show this app (it plays as a whole).
 */
internal fun playlist(p: JSONObject, hidden: Boolean = false): MusicItem {
    val n = (p.optJSONObject("items") ?: p.optJSONObject("tracks"))?.optInt("total", -1) ?: -1
    return MusicItem(p.optString("id"), p.optString("name"), if (n >= 0) tracksText(n) else t("spotify.playlist"),
        images(p.optJSONArray("images")), p.optString("uri"), kind = MusicKind.PLAYLIST,
        detail = p.optJSONObject("owner").str("display_name"),
        largeImageUrl = largeImage(p.optJSONArray("images")), tracksHidden = hidden)
}

/** Whether [p] belongs to someone else (not collaborative): only own and collaborative playlists show their tracks. */
internal fun foreign(p: JSONObject, me: String?): Boolean {
    val owner = p.optJSONObject("owner").str("id")
    return !p.optBoolean("collaborative") && me != null && owner != null && owner != me
}

/** A Spotify uri as its open.spotify.com link (`spotify:user:x:playlist:ID` too); null for anything else. */
internal fun shareLinkOf(uri: String): String? {
    val parts = uri.split(':')
    if (parts.size < 3 || parts[0] != "spotify") return null
    val type = parts[parts.size - 2]
    val id = parts.last()
    if (type !in setOf("album", "playlist", "artist", "track", "episode", "show") || !id.matches(Regex("^[A-Za-z0-9]{1,64}$"))) return null
    return "https://open.spotify.com/$type/$id"
}

internal fun tracksText(n: Int) = if (n == 1) t("spotify.tracks_one") else t("spotify.tracks", n)

internal fun artists(o: JSONObject): String {
    val a = o.optJSONArray("artists") ?: return ""
    return a.objects().mapNotNull { it.str("name") }.joinToString(", ")
}

/** The first artist's uri (to open the artist page without asking for the track first). */
internal fun firstArtist(o: JSONObject): String? {
    val a = o.optJSONArray("artists")?.optJSONObject(0) ?: return null
    return a.str("uri") ?: a.str("id")?.let { "spotify:artist:$it" }
}

/** The image closest to 300 px (covers are square; Spotify sends 640, 300 and 64). */
internal fun images(a: JSONArray?): String? {
    if (a == null || a.length() == 0) return null
    var best: JSONObject? = null
    a.forEachObject { im ->
        val w = im.optInt("width", 0)
        val b = best
        if (b == null || (w >= 240 && (b.optInt("width", 0) < 240 || w < b.optInt("width", 0)))) best = im
    }
    return best.str("url")
}

/** The widest image (640 px from Spotify), null when it is the one [images] picks anyway (e.g. a single cover). */
internal fun largeImage(a: JSONArray?): String? {
    if (a == null || a.length() == 0) return null
    var best: JSONObject? = null
    a.forEachObject { im -> if (best.let { it == null || im.optInt("width", 0) > it.optInt("width", 0) }) best = im }
    return best.str("url")?.takeIf { it != images(a) }
}
