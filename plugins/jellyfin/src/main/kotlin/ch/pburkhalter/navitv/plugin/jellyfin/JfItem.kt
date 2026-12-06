package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.CollectionRef
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaChapter
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.MediaSegment
import ch.pburkhalter.navitv.core.Person
import ch.pburkhalter.navitv.core.PersonDetails
import ch.pburkhalter.navitv.core.PersonKind
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.Studio
import ch.pburkhalter.navitv.core.SeriesStatus
import ch.pburkhalter.navitv.core.net.isoMillis
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.net.strings
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject

/** 1 tick = 100 ns. */
internal const val TICKS_PER_MS = 10_000L
private const val TICKS_PER_MINUTE = 600_000_000L

/** A Jellyfin item (BaseItemDto) as far as cards and details pages need it. */
internal class JfItem(
    override val id: String,
    /** The item's own name (an episode's title; [title] is its series). */
    override val name: String,
    val type: String,
    override val seriesId: String?,
    override val seriesName: String?,
    val seasonId: String?,
    override val year: Int,
    override val seasonNumber: Int,
    override val episodeNumber: Int,
    val runTicks: Long,
    /** Saved resume position (UserData), 0 = from the start. */
    val positionTicks: Long,
    private val playedPct: Double,
    override val favorite: Boolean,
    override val played: Boolean,
    override val overview: String?,
    private val base: String,
    private val primaryTag: String?,
    private val backdropItem: String?,
    private val backdropTag: String?,
    private val logoItem: String?,
    private val logoTag: String?,
    private val thumbItem: String?,
    private val thumbTag: String?,
    private val seriesPrimaryTag: String?,
    override val rating: Float = 0f,
    override val unplayedCount: Int = 0,
    /** A series' seasons (`ChildCount`, asked only for [ch.pburkhalter.navitv.core.MediaFact.SEASONS]). */
    private val childCount: Int = 0,
    override val addedAt: Long = 0L,
    override val genres: List<String> = emptyList(),
    override val lastPlayedAt: Long = 0L,
    /** Only when asked for (`fields=Chapters`, the player's lookup); each with its still when the server made one. */
    val chapters: List<MediaChapter> = emptyList(),
    /** `Trickplay` as the server sends it (media source id → width → its tiles), only when asked for (the player's lookup). */
    val trickplay: JSONObject? = null,
    override val ageRating: String? = null,
    override val status: SeriesStatus = SeriesStatus.UNKNOWN,
    /** The year of `EndDate` (a series' last episode; while it runs Jellyfin keeps the latest aired one there). */
    private val endDateYear: Int = 0,
    override val premiereAt: Long = 0L,
    override val trailerCount: Int = 0,
    override val playCount: Int = 0,
    /** `ProviderIds.Tmdb` (asked with the details: H2's requests). */
    override val tmdbId: Int = 0,
    /** Only when asked for (`fields=People`): who is in it (a person's page reads their role). */
    val people: List<Person> = emptyList(),
) : MediaItem {
    override val title get() = if (type == "Episode") seriesName ?: name else name

    override val subtitle: String
        get() = when (type) {
            "Episode" -> if (seasonNumber > 0 && episodeNumber > 0) t("jellyfin.episode", seasonNumber, episodeNumber, name) else name
            "Movie", "Series" -> if (year > 0) year.toString() else ""
            else -> ""
        }

    override val kind: MediaKind
        get() = when (type) {
            "Movie" -> MediaKind.MOVIE
            "Series" -> MediaKind.SERIES
            "Season" -> MediaKind.SEASON
            "Episode" -> MediaKind.EPISODE
            "BoxSet" -> MediaKind.COLLECTION
            else -> MediaKind.OTHER
        }

    override val runtimeMinutes get() = (runTicks / TICKS_PER_MINUTE).toInt()

    override val seasonCount get() = if (type == "Series") childCount else 0

    override val progress get() = (playedPct / 100.0).toFloat()

    override val remainingMinutes get() = if (runTicks > 0 && positionTicks > 0) ((runTicks - positionTicks) / TICKS_PER_MINUTE).toInt() else 0

    override val positionMs get() = positionTicks / TICKS_PER_MS

    /** Only an ended series has a last year (a running one's `EndDate` is just its latest episode). */
    override val endYear get() = if (status == SeriesStatus.ENDED) endDateYear else 0

    override fun image(kind: ImageKind, maxWidth: Int): String? = when (kind) {
        ImageKind.BACKDROP -> backdrop(maxWidth)
        ImageKind.CARD -> when {
            type == "Episode" && primaryTag != null -> img(id, "Primary", primaryTag, maxWidth)
            thumbItem != null -> img(thumbItem, "Thumb", thumbTag, maxWidth)
            else -> backdrop(maxWidth)
        }
        ImageKind.LOGO -> logoItem?.let { img(it, "Logo", logoTag, maxWidth, 90) }
        // An episode's own primary image is a 16:9 still; its poster is the series'.
        ImageKind.POSTER -> when {
            type == "Episode" && seriesId != null && seriesPrimaryTag != null -> img(seriesId, "Primary", seriesPrimaryTag, maxWidth)
            primaryTag != null -> img(id, "Primary", primaryTag, maxWidth)
            seriesId != null && seriesPrimaryTag != null -> img(seriesId, "Primary", seriesPrimaryTag, maxWidth)
            else -> null
        }
    }

    private fun backdrop(w: Int) = backdropItem?.let { img(it, "Backdrop", backdropTag, w) }
        ?: primaryTag?.let { img(id, "Primary", it, w) }

    /** The server scales to [w]; the tag makes the URL change when the picture does (and lets the server cache it). */
    private fun img(item: String, type: String, tag: String?, w: Int, quality: Int = 85) =
        "$base/Items/$item/Images/$type?maxWidth=$w&quality=$quality" + (tag?.let { "&tag=$it" } ?: "")

    companion object {
        fun from(o: JSONObject, base: String): JfItem {
            val tags = o.optJSONObject("ImageTags")
            val backdrops = o.optJSONArray("BackdropImageTags")
            val parentBackdrops = o.optJSONArray("ParentBackdropImageTags")
            val id = o.optString("Id")
            val ud = o.optJSONObject("UserData")
            val ownBackdrop = backdrops != null && backdrops.length() > 0
            val parentBackdrop = !ownBackdrop && parentBackdrops != null && parentBackdrops.length() > 0
            return JfItem(
                id = id,
                name = o.optString("Name"),
                type = o.optString("Type"),
                seriesId = o.str("SeriesId"),
                seriesName = o.str("SeriesName"),
                seasonId = o.str("SeasonId"),
                year = o.optInt("ProductionYear", 0),
                seasonNumber = o.optInt("ParentIndexNumber", 0),
                episodeNumber = o.optInt("IndexNumber", 0),
                runTicks = o.optLong("RunTimeTicks", 0),
                positionTicks = ud?.optLong("PlaybackPositionTicks", 0) ?: 0,
                playedPct = ud?.optDouble("PlayedPercentage", 0.0)?.takeIf { !it.isNaN() } ?: 0.0,
                favorite = ud?.optBoolean("IsFavorite") ?: false,
                played = ud?.optBoolean("Played") ?: false,
                overview = o.str("Overview"),
                base = base,
                primaryTag = tags?.str("Primary"),
                backdropItem = when {
                    ownBackdrop -> id
                    parentBackdrop -> o.str("ParentBackdropItemId")
                    else -> null
                },
                backdropTag = when {
                    ownBackdrop -> backdrops!!.optString(0).ifEmpty { null }
                    parentBackdrop -> parentBackdrops!!.optString(0).ifEmpty { null }
                    else -> null
                },
                logoItem = if (tags?.has("Logo") == true) id else o.str("ParentLogoItemId"),
                logoTag = tags?.str("Logo") ?: o.str("ParentLogoImageTag"),
                thumbItem = if (tags?.has("Thumb") == true) id else o.str("ParentThumbItemId"),
                thumbTag = tags?.str("Thumb") ?: o.str("ParentThumbImageTag"),
                seriesPrimaryTag = o.str("SeriesPrimaryImageTag"),
                rating = o.optDouble("CommunityRating", 0.0).takeIf { !it.isNaN() }?.toFloat() ?: 0f,
                unplayedCount = ud?.optInt("UnplayedItemCount", 0) ?: 0,
                childCount = o.optInt("ChildCount", 0),
                addedAt = isoMillis(o.str("DateCreated")) ?: 0L,
                genres = o.optJSONArray("Genres")?.strings().orEmpty(),
                lastPlayedAt = isoMillis(ud?.str("LastPlayedDate")) ?: 0L,
                chapters = chapters(o, id, base),
                trickplay = o.optJSONObject("Trickplay"),
                ageRating = o.str("OfficialRating"),
                status = when (o.str("Status")) {
                    "Continuing" -> SeriesStatus.CONTINUING
                    "Ended" -> SeriesStatus.ENDED
                    else -> SeriesStatus.UNKNOWN
                },
                endDateYear = o.str("EndDate")?.take(4)?.toIntOrNull() ?: 0,
                premiereAt = isoMillis(o.str("PremiereDate")) ?: 0L,
                trailerCount = o.optInt("LocalTrailerCount", 0),
                playCount = ud?.optInt("PlayCount", 0) ?: 0,
                tmdbId = o.optJSONObject("ProviderIds")?.let { p -> p.optString("Tmdb").ifEmpty { p.optString("tmdb") } }?.toIntOrNull() ?: 0,
                people = JfParse.people(o, base),
            )
        }

        /** `Chapters` (start, name, still): the still by index (`/Items/{id}/Images/Chapter/{i}`) when it has a tag. */
        private fun chapters(o: JSONObject, id: String, base: String): List<MediaChapter> {
            val arr = o.optJSONArray("Chapters") ?: return emptyList()
            return arr.objects().mapIndexed { i, c ->
                MediaChapter(
                    name = c.str("Name") ?: t("jellyfin.chapter", i + 1),
                    startMs = c.optLong("StartPositionTicks", 0) / TICKS_PER_MS,
                    image = c.str("ImageTag")?.let { "$base/Items/$id/Images/Chapter/$i?maxWidth=$CHAPTER_IMAGE_WIDTH&quality=80&tag=$it" },
                )
            }
        }

        /** The player's chapter cards are 288 px wide; a little more stays sharp. */
        private const val CHAPTER_IMAGE_WIDTH = 400
    }
}

/** Parsing of Jellyfin's answers into :core models; pure, so tests feed it recorded responses. */
internal object JfParse {
    /** A BaseItemDto list: a bare array (`/Items/Latest`) or a query result `{Items, TotalRecordCount}`. */
    fun items(text: String, base: String): List<JfItem> {
        val s = text.trim()
        val arr = if (s.startsWith("[")) JSONArray(s) else JSONObject(s).optJSONArray("Items") ?: JSONArray()
        return arr.objects().map { JfItem.from(it, base) }
    }

    /** The years of release in filters answers (`/Items/Filters`, one per library), merged, the newest first. */
    fun years(vararg answers: JSONObject): List<Int> = answers.flatMap { o ->
        val a = o.optJSONArray("Years") ?: return@flatMap emptyList<Int>()
        (0 until a.length()).map { a.optInt(it) }
    }.filter { it > 0 }.distinct().sortedDescending()

    /** The ids of the libraries in a `/UserViews` answer whose collection type is one of [types], in their order. */
    fun libraries(o: JSONObject, types: Set<String>): List<String> = (o.optJSONArray("Items") ?: JSONArray()).objects()
        .filter { it.optString("CollectionType").lowercase() in types }.mapNotNull { it.str("Id") }

    fun page(o: JSONObject, base: String): MediaPage {
        val list = (o.optJSONArray("Items") ?: JSONArray()).objects().map { JfItem.from(it, base) }
        return MediaPage(list, o.optInt("TotalRecordCount", list.size))
    }

    /**
     * Genres with a picture each: the first item of [sample] (best rated first) that has the genre and is not yet
     * another genre's picture; a genre none of them has keeps no image.
     */
    fun genres(genres: JSONObject, sample: JSONObject, base: String, width: Int): List<Genre> {
        val candidates = (sample.optJSONArray("Items") ?: JSONArray()).objects().mapNotNull { o ->
            val tag = o.optJSONArray("BackdropImageTags")?.optString(0)?.ifEmpty { null } ?: return@mapNotNull null
            val ids = HashSet<String>()
            o.optJSONArray("GenreItems")?.objects()?.forEach { g -> g.str("Id")?.let(ids::add); g.str("Name")?.let { ids.add("name:$it") } }
            o.optJSONArray("Genres")?.strings()?.forEach { ids.add("name:$it") }
            Triple(o.optString("Id"), tag, ids)
        }
        val used = HashSet<String>()
        return (genres.optJSONArray("Items") ?: JSONArray()).objects().mapNotNull { g ->
            val id = g.str("Id") ?: return@mapNotNull null
            val name = g.optString("Name")
            val has = candidates.filter { id in it.third || "name:$name" in it.third }
            val pick = has.firstOrNull { it.first !in used } ?: has.firstOrNull()
            pick?.let { used.add(it.first) }
            Genre(id, name, pick?.let { "$base/Items/${it.first}/Images/Backdrop?maxWidth=$width&quality=85&tag=${it.second}" })
        }
    }

    fun details(
        item: JSONObject, similar: List<JfItem>, seasons: List<Season>, base: String, upcoming: JfItem? = null,
        trailers: List<JfItem> = emptyList(), extras: List<JfItem> = emptyList(), collection: CollectionRef? = null,
    ): MediaDetails {
        val i = JfItem.from(item, base)
        return MediaDetails(i, item.optJSONArray("Genres")?.strings().orEmpty(), similar, seasons, upcoming, trailers,
            people = i.people, trailerUrls = trailerUrls(item), extras = extras, collection = collection)
    }

    /** `People` (fields=People): cast first as the server orders them; a portrait when the person has one. */
    fun people(o: JSONObject, base: String): List<Person> = (o.optJSONArray("People") ?: JSONArray()).objects().mapNotNull { p ->
        val id = p.str("Id") ?: return@mapNotNull null
        val name = p.str("Name") ?: return@mapNotNull null
        Person(id, name, p.str("Role"), personKind(p.str("Type")),
            p.str("PrimaryImageTag")?.let { "$base/Items/$id/Images/Primary?maxWidth=$PERSON_IMAGE_WIDTH&quality=85&tag=$it" })
    }

    fun personKind(type: String?): PersonKind = when (type) {
        "Actor" -> PersonKind.ACTOR
        "Director" -> PersonKind.DIRECTOR
        "Writer" -> PersonKind.WRITER
        "Producer" -> PersonKind.PRODUCER
        "GuestStar" -> PersonKind.GUEST_STAR
        else -> PersonKind.OTHER
    }

    /** `RemoteTrailers`: web trailers (https only: a player app opens them). */
    fun trailerUrls(o: JSONObject): List<String> = (o.optJSONArray("RemoteTrailers") ?: JSONArray()).objects()
        .mapNotNull { it.str("Url")?.takeIf { u -> u.startsWith("https://") } }.distinct()

    /**
     * A person's page: the person item ([o]: biography, `PremiereDate` = born, `ProductionLocations` = where) and the
     * titles with them; [personRole] the role on the title the page was opened from.
     */
    fun person(o: JSONObject, titles: List<JfItem>, base: String, personRole: Person?): PersonDetails {
        val id = o.optString("Id")
        val image = o.optJSONObject("ImageTags")?.str("Primary")?.let { "$base/Items/$id/Images/Primary?maxWidth=$PERSON_PAGE_WIDTH&quality=85&tag=$it" }
        val person = Person(id, o.optString("Name"), personRole?.role, personRole?.kind ?: PersonKind.OTHER, image ?: personRole?.image)
        val roles = HashMap<String, String>()
        for (t in titles) t.people.firstOrNull { it.id == id }?.role?.takeIf { it.isNotBlank() }?.let { roles[t.id] = it }
        return PersonDetails(person, o.str("Overview"), isoMillis(o.str("PremiereDate")) ?: 0L,
            o.optJSONArray("ProductionLocations")?.strings()?.firstOrNull(), titles, roles)
    }

    /**
     * Studios with their counts ([kind]'s: `MovieCount` or `SeriesCount`, else `ChildCount`) and up to three stills each
     * from [sample] (titles with their studios and a backdrop, the newest first); those without titles are left out,
     * the most titles first.
     */
    fun studios(o: JSONObject, sample: JSONObject, kind: MediaKind, base: String, width: Int): List<Studio> {
        val stills = HashMap<String, MutableList<String>>()
        for (t in (sample.optJSONArray("Items") ?: JSONArray()).objects()) {
            val tag = t.optJSONArray("BackdropImageTags")?.optString(0)?.ifEmpty { null } ?: continue
            val url = "$base/Items/${t.optString("Id")}/Images/Backdrop?maxWidth=$width&quality=80&tag=$tag"
            for (st in (t.optJSONArray("Studios") ?: JSONArray()).objects()) {
                val sid = st.str("Id") ?: continue
                val l = stills.getOrPut(sid) { ArrayList() }
                if (l.size < 3) l += url
            }
        }
        val countKey = if (kind == MediaKind.SERIES) "SeriesCount" else "MovieCount"
        return (o.optJSONArray("Items") ?: JSONArray()).objects().mapNotNull { st ->
            val id = st.str("Id") ?: return@mapNotNull null
            val n = st.optInt(countKey, st.optInt("ChildCount", 0))
            if (n <= 0) null else Studio(id, st.optString("Name"), n, stills[id].orEmpty())
        }.sortedWith(compareByDescending<Studio> { it.count }.thenBy { it.name.lowercase() })
    }

    /** The ratings in filters answers (`OfficialRatings`, one per library), merged. */
    fun ratings(vararg answers: JSONObject): List<String> =
        answers.flatMap { it.optJSONArray("OfficialRatings")?.strings().orEmpty() }.filter { it.isNotBlank() }.distinct()

    /** A portrait in a cast row is 160 px; a person's page 350. */
    private const val PERSON_IMAGE_WIDTH = 320
    private const val PERSON_PAGE_WIDTH = 700

    /**
     * The seasons with their counts and a card picture each ([SEASON_IMAGE_WIDTH]): Fokus's season cards are 2:3, so the
     * season's poster (seasons differ by it), else the series' poster, else the season's thumb or backdrop, else the
     * series' backdrop (owner 2026-12-06: the cards showed centre-crops of landscape pictures).
     */
    fun seasons(o: JSONObject, seriesId: String, base: String): List<Season> =
        (o.optJSONArray("Items") ?: JSONArray()).objects().map { s ->
            val n = s.optInt("IndexNumber", 0)
            val id = s.optString("Id")
            val tags = s.optJSONObject("ImageTags")
            fun img(item: String, type: String, tag: String?) =
                "$base/Items/$item/Images/$type?maxWidth=$SEASON_IMAGE_WIDTH&quality=85" + (tag?.let { "&tag=$it" } ?: "")
            val own = s.optJSONArray("BackdropImageTags")?.optString(0)?.ifEmpty { null }
            val parent = s.optJSONArray("ParentBackdropImageTags")?.optString(0)?.ifEmpty { null }
            val seriesPoster = s.str("SeriesPrimaryImageTag")
            val image = when {
                tags?.str("Primary") != null -> img(id, "Primary", tags.str("Primary"))
                seriesPoster != null -> img(s.str("SeriesId") ?: seriesId, "Primary", seriesPoster)
                tags?.str("Thumb") != null -> img(id, "Thumb", tags.str("Thumb"))
                own != null -> img(id, "Backdrop", own)
                parent != null -> s.str("ParentBackdropItemId")?.let { img(it, "Backdrop", parent) }
                else -> null
            }
            Season(
                id = id,
                seriesId = s.str("SeriesId") ?: seriesId,
                number = n,
                title = s.str("Name") ?: t("jellyfin.season", n),
                // RecursiveItemCount leaves missing episodes out; ChildCount is the fallback.
                episodeCount = s.optInt("RecursiveItemCount", s.optInt("ChildCount", 0)),
                unplayedCount = s.optJSONObject("UserData")?.optInt("UnplayedItemCount", 0) ?: 0,
                image = image,
                overview = s.str("Overview").orEmpty(),
            )
        }

    /** A season card is a fifth of the 1696 px content row; twice that stays sharp. */
    private const val SEASON_IMAGE_WIDTH = 640

    /** Intro, outro, recap, preview, commercial (lowercase Jellyfin types); "Unknown" is left out. */
    fun segments(o: JSONObject): List<MediaSegment> =
        (o.optJSONArray("Items") ?: JSONArray()).objects().mapNotNull { s ->
            val type = s.optString("Type").lowercase()
            if (type.isEmpty() || type == "unknown") return@mapNotNull null
            val start = s.optLong("StartTicks", 0) / TICKS_PER_MS
            val end = s.optLong("EndTicks", 0) / TICKS_PER_MS
            if (end > start) MediaSegment(type, start, end) else null
        }.sortedBy { it.startMs }
}
