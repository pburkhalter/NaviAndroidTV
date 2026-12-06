package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import java.net.URLEncoder

/**
 * The request paths of the Jellyfin API (checked against the server's own OpenAPI document, 12.4.0, at
 * `/api-docs/openapi.json`). Pure string building, so tests check every parameter. Each list asks only for the fields
 * a card shows (`fields`, one image per type, user data); the server scales images ([JfItem.image] `maxWidth`).
 */
internal class JfApi(private val userId: String) {
    /** Path plus query; null values are left out, commas stay readable (Jellyfin splits comma lists itself). */
    class Q(path: String) {
        private val sb = StringBuilder(path)
        private var first = !path.contains('?')

        fun p(name: String, value: Any?): Q {
            if (value == null) return this
            sb.append(if (first) '?' else '&').append(name).append('=')
                .append(URLEncoder.encode(value.toString(), "UTF-8").replace("%2C", ","))
            first = false
            return this
        }

        /** The image and user data parameters every card list shares. */
        fun cards(fields: String? = "Overview", images: String = IMAGE_TYPES): Q =
            p("fields", fields).p("enableImageTypes", images).p("imageTypeLimit", 1).p("enableUserData", true)

        override fun toString() = sb.toString()
    }

    private fun q(path: String) = Q(path).p("userId", userId)

    fun naviPreferences() = q("/DisplayPreferences/usersettings").p("client", "navi").toString()

    // ---- continue watching, search ----

    fun resume(limit: Int) = q("/UserItems/Resume").p("limit", limit).p("mediaTypes", "Video").cards().toString()

    fun search(term: String, limit: Int) = q("/Items").p("searchTerm", term).p("recursive", true)
        .p("includeItemTypes", "Movie,Series,Episode").p("limit", limit).p("enableTotalRecordCount", false).cards().toString()

    // ---- the full library ----

    /**
     * One page of [query]; `collapseBoxSetItems=false` so "Alle Filme" lists movies, never their collections. Only the
     * fields and picture types the view shows ([MediaQuery.facts], [MediaQuery.image]). [ids]: only these items (the
     * series being watched: Jellyfin's `IsResumable` looks at an item's own position, which a series never has).
     */
    fun items(query: MediaQuery, ids: List<String>? = null): String {
        val (sortBy, order) = sort(query.sort, query.kind, query.reversed)
        val filters = listOfNotNull("IsUnplayed".takeIf { query.unplayed }, "IsPlayed".takeIf { query.played },
            "IsResumable".takeIf { query.resumable && ids == null }, "IsFavorite".takeIf { query.favorites }).joinToString(",").ifEmpty { null }
        return q("/Items").p("ids", ids?.joinToString(",")).p("includeItemTypes", typeOf(query.kind)).p("recursive", true)
            .p("sortBy", sortBy).p("sortOrder", order)
            .p("genreIds", query.genre).p("years", query.year.takeIf { it > 0 }).p("filters", filters)
            .p("nameLessThan", query.nameLessThan).p("searchTerm", query.search)
            // Phase 2's filters (F1, F5); studios and ratings pipe-delimited, languages comma-delimited (the server's own).
            .p("studioIds", query.studio).p("is4K", true.takeIf { query.uhd }).p("hasSubtitles", true.takeIf { query.subtitles })
            .p("audioLanguages", query.audioLanguage?.let(::languages)).p("officialRatings", query.ageRatings?.joinToString("|"))
            .p("isMissing", if (query.kind == MediaKind.EPISODE) false else null)
            .p("collapseBoxSetItems", false)
            .p("startIndex", query.start).p("limit", query.limit).p("enableTotalRecordCount", true)
            .cards(fields(query.facts), images(query.image)).toString()
    }

    /**
     * A language and its other ISO 639-2 spelling (files carry the bibliographic "ger", some the terminological "deu";
     * measured on a real library 2026-11-29: 152 films "ger", 1 "deu").
     */
    private fun languages(code: String): String = LANGUAGE_TWINS[code]?.let { "$code,$it" } ?: code

    /** The series the person is watching (a next episode each, the last watched first; ids only). */
    fun watchingSeries(limit: Int = WATCHING) = q("/Shows/NextUp").p("limit", limit).p("enableResumable", true)
        .p("enableRewatching", false).p("enableImages", false).p("enableUserData", false)
        .p("enableTotalRecordCount", false).toString()

    /**
     * The episodes played last, the latest first, without pictures: a series' own user data has no last played date
     * (measured on 12.4), its episodes do ([MediaFact.LAST_PLAYED]).
     */
    fun playedEpisodes(limit: Int = PLAYED_EPISODES) = q("/Items").p("includeItemTypes", "Episode").p("recursive", true)
        .p("sortBy", "DatePlayed").p("sortOrder", "Descending").p("limit", limit).p("enableImages", false)
        .p("enableUserData", true).p("enableTotalRecordCount", false).toString()

    /**
     * The filters of [kind]'s titles in the library [parentId] (legacy endpoint: the only one with the years of
     * release). Without a library 12.4 answers empty lists (measured 2026-11-26), so [JellyfinPlugin.years] asks per
     * library ([views]); null only when the person has none of that kind.
     */
    fun filters(kind: MediaKind, parentId: String? = null) = q("/Items/Filters").p("includeItemTypes", typeOf(kind))
        .p("parentId", parentId).toString()

    /** The person's libraries (`CollectionType` "movies", "tvshows" …; [JfParse.libraries]). */
    fun views() = q("/UserViews").p("includeExternalContent", false).toString()

    fun genres(kind: MediaKind) = q("/Genres").p("includeItemTypes", typeOf(kind)).p("sortBy", "SortName")
        .p("sortOrder", "Ascending").p("enableImages", false).p("enableTotalRecordCount", false).toString()

    /**
     * The best rated items of [kind] that have a backdrop, with their genres: one request gives every genre its
     * picture ([JfParse.genres]) instead of one request per genre.
     */
    fun genreSample(kind: MediaKind, limit: Int = GENRE_SAMPLE) = q("/Items").p("includeItemTypes", typeOf(kind))
        .p("recursive", true).p("imageTypes", "Backdrop").p("sortBy", "CommunityRating,SortName")
        .p("sortOrder", "Descending,Ascending").p("limit", limit).p("fields", "Genres")
        .p("enableImageTypes", "Backdrop").p("imageTypeLimit", 1).p("enableUserData", false)
        .p("enableTotalRecordCount", false).toString()

    /** One item with what a details page shows (`/Items/{id}` would send every field incl. media streams). */
    fun item(id: String, fields: String? = DETAIL_FIELDS) = q("/Items").p("ids", id).p("recursive", true)
        .p("enableTotalRecordCount", false).cards(fields).toString()

    fun similar(id: String, limit: Int = 12) = q("/Items/$id/Similar").p("limit", limit).p("fields", "Overview").toString()

    /**
     * Seasons with one picture of each type for their cards ([JfParse.seasons]), their description, each with its
     * episodes and the unwatched ones (`RecursiveItemCount` and `UserData.UnplayedItemCount`, without missing episodes).
     */
    fun seasons(seriesId: String) = q("/Shows/$seriesId/Seasons").p("isMissing", false)
        .cards("Overview,RecursiveItemCount", "Primary,Thumb,Backdrop").toString()

    fun episodes(seriesId: String, seasonId: String?) = q("/Shows/$seriesId/Episodes").p("seasonId", seasonId)
        .p("isMissing", false).cards().toString()

    /** The episode after [episodeId] in the series' order (the list starts at the episode itself). */
    fun nextEpisode(seriesId: String, episodeId: String) = q("/Shows/$seriesId/Episodes").p("startItemId", episodeId)
        .p("isMissing", false).p("limit", 2).cards().toString()

    /** Resume or the next unwatched episode; for a given series Jellyfin also answers the first one. */
    fun nextUp(seriesId: String) = q("/Shows/NextUp").p("seriesId", seriesId).p("limit", 1).p("enableResumable", true)
        .p("enableTotalRecordCount", false).cards().toString()

    fun favorite(id: String) = q("/UserFavoriteItems/$id").toString()

    /** POST marks [id] played, DELETE unplayed (a season or series: all its episodes). */
    fun played(id: String) = q("/UserPlayedItems/$id").toString()

    /** The person's data of [id] (POST `{PlaybackPositionTicks: 0}` forgets the resume position). */
    fun userData(id: String) = q("/UserItems/$id/UserData").toString()

    /** The next episode of every series being watched, the last watched first (the cards' fields and pictures). */
    fun nextUpList(limit: Int) = q("/Shows/NextUp").p("limit", limit).p("enableResumable", true).p("enableRewatching", false)
        .p("enableTotalRecordCount", false).cards().toString()

    /**
     * The series' next episode that has not aired yet (premiere in the future; the library knows it when its metadata
     * lists the episode). One item at most, no pictures.
     */
    fun upcoming(seriesId: String) = q("/Items").p("parentId", seriesId).p("recursive", true).p("includeItemTypes", "Episode")
        .p("isUnaired", true).p("sortBy", "PremiereDate,SortName").p("sortOrder", "Ascending,Ascending").p("limit", 1)
        .p("enableImages", false).p("enableUserData", false).p("enableTotalRecordCount", false).toString()

    /** [id]'s own trailers (items of their own, played like any other). */
    fun localTrailers(id: String) = q("/Items/$id/LocalTrailers").toString()

    // ---- Ansehen phase 2 ----

    /** The title of [type] ("Movie", "Episode") played to its end last (one, the cards' fields). */
    fun lastFinished(type: String) = q("/Items").p("includeItemTypes", type).p("recursive", true).p("filters", "IsPlayed")
        .p("sortBy", "DatePlayed").p("sortOrder", "Descending").p("limit", 1).p("enableTotalRecordCount", false)
        .cards().toString()

    /** Titles like [id] as a row's cards (their genres and seasons for the cards' line). */
    fun similarCards(id: String, limit: Int) = Q("/Items/$id/Similar").p("userId", userId).p("limit", limit)
        .cards("ChildCount,Genres").toString()

    /** A person (biography, birth date and place). */
    fun person(id: String) = q("/Items/$id").toString()

    /** The library's movies and series with [personId], the newest first, each with its people (the person's role). */
    fun personTitles(personId: String, limit: Int = PERSON_TITLES) = q("/Items").p("personIds", personId).p("recursive", true)
        .p("includeItemTypes", "Movie,Series").p("sortBy", "PremiereDate,SortName").p("sortOrder", "Descending,Ascending")
        .p("limit", limit).p("enableTotalRecordCount", false).cards("People").toString()

    /** The movies of a collection in their order (release; the name breaks ties). */
    fun collectionItems(boxSetId: String) = q("/Items").p("parentId", boxSetId).p("sortBy", "PremiereDate,ProductionYear,SortName")
        .p("sortOrder", "Ascending,Ascending,Ascending").p("enableTotalRecordCount", false).cards("DateCreated,Overview").toString()

    /** Every collection (ids and names only). */
    fun boxSets() = q("/Items").p("includeItemTypes", "BoxSet").p("recursive", true).p("limit", BOX_SETS).p("enableImages", false)
        .p("enableUserData", false).p("enableTotalRecordCount", false).toString()

    /** [id]'s extras (making-of, interviews …), played like any item. */
    fun specialFeatures(id: String) = q("/Items/$id/SpecialFeatures").toString()

    /** The studios (networks) of [kind] with their counts. */
    fun studios(kind: MediaKind) = q("/Studios").p("includeItemTypes", typeOf(kind)).p("fields", "ItemCounts")
        .p("enableImages", false).p("enableTotalRecordCount", false).toString()

    /** Titles of [kind] with their studios and a backdrop: one request gives the studios their stills. */
    fun studioSample(kind: MediaKind, limit: Int = STUDIO_SAMPLE) = q("/Items").p("includeItemTypes", typeOf(kind))
        .p("recursive", true).p("imageTypes", "Backdrop").p("sortBy", "DateCreated,SortName").p("sortOrder", "Descending,Ascending")
        .p("limit", limit).p("fields", "Studios").p("enableImageTypes", "Backdrop").p("imageTypeLimit", 1)
        .p("enableUserData", false).p("enableTotalRecordCount", false).toString()

    // ---- playback ----

    fun playbackInfo(id: String) = q("/Items/$id/PlaybackInfo").toString()

    fun segments(id: String) = "/MediaSegments/$id"

    /** Approves a Quick Connect [code] for this user (H2: Seerr's login). */
    fun authorizeQuickConnect(code: String) = Q("/QuickConnect/Authorize").p("code", code).p("userId", userId).toString()

    companion object {
        const val IMAGE_TYPES = "Primary,Backdrop,Thumb,Logo"
        /** ISO 639-2/B → /T where they differ. */
        private val LANGUAGE_TWINS = mapOf("ger" to "deu", "fre" to "fra", "dut" to "nld", "chi" to "zho", "cze" to "ces",
            "gre" to "ell", "per" to "fas", "rum" to "ron", "slo" to "slk", "ice" to "isl")
        /** A details page: the text, the genres and whether there are trailers (rating, age, status, dates come anyway). */
        const val DETAIL_FIELDS = "Overview,Genres,LocalTrailerCount,People,RemoteTrailers,SpecialFeatureCount,ProviderIds"
        const val GENRE_SAMPLE = 200
        /** A person's titles at most (their page's row). */
        const val PERSON_TITLES = 60
        /** Collections at most (the movie → collection map asks each one's children). */
        const val BOX_SETS = 200
        /** Titles asked for the studios' stills (≈ 0.4 KB each). */
        const val STUDIO_SAMPLE = 400
        /** Series being watched at most (their ids go into one URL: ≈ 3.3 KB). */
        const val WATCHING = 100
        /** Episodes asked for the series' last played dates (≈ 0.6 KB each without pictures): weeks of watching. */
        const val PLAYED_EPISODES = 200

        /** Jellyfin's `fields` for what a view shows; null = none beyond the default DTO. */
        fun fields(facts: Set<MediaFact>): String? = facts.mapNotNull {
            when (it) {
                MediaFact.OVERVIEW -> "Overview"
                MediaFact.GENRES -> "Genres"
                MediaFact.ADDED -> "DateCreated"
                MediaFact.SEASONS -> "ChildCount"
                // Not a field: the series' episodes tell it (playedEpisodes).
                MediaFact.LAST_PLAYED -> null
            }
        }.sorted().joinToString(",").ifEmpty { null }

        /** The picture types for [kind] (null: every type a card may use). [JfItem.image] falls back to Primary. */
        fun images(kind: ImageKind?): String = when (kind) {
            null -> IMAGE_TYPES
            ImageKind.POSTER -> "Primary"
            ImageKind.CARD -> "Primary,Backdrop,Thumb"
            ImageKind.BACKDROP -> "Primary,Backdrop"
            ImageKind.LOGO -> "Logo"
        }

        /** The libraries' collection types that hold [kind]'s titles. */
        fun collectionTypes(kind: MediaKind): Set<String> = when (kind) {
            MediaKind.MOVIE -> setOf("movies")
            MediaKind.SERIES, MediaKind.SEASON, MediaKind.EPISODE -> setOf("tvshows")
            MediaKind.COLLECTION -> setOf("boxsets")
            MediaKind.OTHER -> setOf("movies", "tvshows")
        }

        fun typeOf(kind: MediaKind) = when (kind) {
            MediaKind.MOVIE -> "Movie"
            MediaKind.SERIES -> "Series"
            MediaKind.SEASON -> "Season"
            MediaKind.EPISODE -> "Episode"
            MediaKind.COLLECTION -> "BoxSet"
            MediaKind.OTHER -> "Movie,Series"
        }

        /**
         * sortBy/sortOrder pairs; the name breaks ties so pages never shuffle between requests. [reversed] turns the
         * order round (the name as a tie-breaker stays A–Z; sorted by name alone it turns too).
         */
        fun sort(sort: MediaSort, kind: MediaKind, reversed: Boolean = false): Pair<String, String> {
            val (by, order) = when (sort) {
                MediaSort.NAME -> "SortName" to "Ascending"
                // A series counts as new when an episode was added (owner 2026-11-29: „Neu hinzugefügt“ shows new episodes
                // of series the library had before), not only when the series came.
                MediaSort.ADDED -> (if (kind == MediaKind.SERIES) "DateLastContentAdded,SortName" else "DateCreated,SortName") to
                    "Descending,Ascending"
                MediaSort.RELEASED -> "PremiereDate,ProductionYear,SortName" to "Descending,Descending,Ascending"
                MediaSort.RATING -> "CommunityRating,SortName" to "Descending,Ascending"
                // A series is "played" when one of its episodes was (SeriesDatePlayed), not the series item itself.
                MediaSort.PLAYED -> (if (kind == MediaKind.SERIES) "SeriesDatePlayed,SortName" else "DatePlayed,SortName") to
                    "Descending,Ascending"
            }
            if (!reversed) return by to order
            val keys = by.split(',')
            val dirs = order.split(',')
            return by to dirs.mapIndexed { i, d ->
                if (keys[i] == "SortName" && keys.size > 1) d else if (d == "Ascending") "Descending" else "Ascending"
            }.joinToString(",")
        }
    }
}
