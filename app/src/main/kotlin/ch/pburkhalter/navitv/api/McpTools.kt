package ch.pburkhalter.navitv.api

import org.json.JSONArray
import org.json.JSONObject

/** A tool's name, what it is for (models read it) and its JSON Schema (`inputSchema`). */
internal class ToolSpec(val name: String, val description: String, val schema: JSONObject)

/**
 * The launcher's own MCP tools (docs/api.md → MCP): names, descriptions and argument schemas, without Android classes
 * (the tool list is JVM-tested). [Mcp] binds each to its action; the arguments are checked by [ApiArgs] like the REST
 * bodies, so the schemas say what those accept. Every tool is also `POST /api/v1/tools/<name>`.
 */
internal object McpTools {
    /** [screens]: navigate's destinations and subpages; [categories]: the settings' category ids (passed in). */
    fun base(screens: List<String>, categories: List<String>): List<ToolSpec> = listOf(
        ToolSpec("navi_get_state", "State of the TV launcher Navi: whether it is in front, the visible screen, the " +
            "focus, the video player (short: item, position, paused), the TV (power, input, volume, mute; null = " +
            "unknown) and every plugin's status.", obj()),
        ToolSpec("navi_omni", "Bring a specific movie, series or music item to the foreground. Use for 'show me' requests; " +
            "play=true opens the matching player and starts playback. For a query supply kind. A library itemId may be supplied instead.",
            obj("kind" to str("Catalogue to search", listOf("movie", "series", "music")),
                "query" to str("Title, optionally with artist for music"),
                "itemId" to str("A known movie, series or episode ID"),
                "play" to bool("Start playing immediately; defaults to showing the item in Omni"))),
        ToolSpec("navi_open_screen", "Brings Navi to the front and opens a screen: a destination (start, watch, music, " +
            "play, apps, home, settings, or Ansehen's sections for_you, live, movies, series, requests) or a subpage (phone, " +
            "setup:<plugin>). Optional: view (home: overview|all; movies/series: poster|wide|list|compact, opens " +
            "the library's 'Alle' overview in that view), category (settings), or instead itemId (the item's details " +
            "page), back (like the remote's Back) or home (Start, like the Menu key).",
            obj(
                "screen" to str("Destination or subpage; omni with itemId", screens + "omni"),
                "view" to str("A view of the screen", ApiArgs.VIEWS.values.flatten().distinct()),
                "category" to str("Settings category (with screen settings)", categories),
                "itemId" to str("A library item ID. Alone it opens details; use screen=omni for the foreground presentation"),
                "back" to bool("One step back, like the remote's Back (alone)"),
                "home" to bool("Start with nothing selected, like the Menu key (alone)"),
            )),
        ToolSpec("navi_list_apps", "Lists the apps installed on the TV box (package, label; page: on the Apps page, in its order; hidden: hidden there).", obj()),
        ToolSpec("navi_launch_app", "Starts an app on the TV box, e.g. Netflix, YouTube, Spotify, Live TV (Wingo), Moonfin.",
            obj("app" to str("App name, part of it, or package name"), required = listOf("app"))),
        ToolSpec("navi_play_media", "Plays from the media library in Navi's own player (the library's app when Navi " +
            "cannot stream it). Give exactly one of: query (search, the first hit), itemId, continue=true (the first " +
            "'Weiterschauen' item) or series with next=true (that series' next-up episode). It resumes at the saved " +
            "position unless fromStart is true. Optional audio and subtitle choose the tracks. Answers title and itemId; " +
            "an error when nothing matches. To choose first, use navi_library_search, navi_continue_watching or " +
            "navi_item_details and play the itemId they answer.",
            obj(
                "query" to str("Title to search, e.g. 'Dune'"),
                "itemId" to str("A library item's id (from navi_library_search, navi_continue_watching or navi_item_details)"),
                "continue" to bool("true: the first item of 'Weiterschauen'"),
                "series" to str("A series' name, with next=true"),
                "next" to bool("true: the series' next-up episode"),
                "fromStart" to bool("Start at the beginning instead of the saved position"),
                "audio" to trackSchema("Audio: a track index or a language code (de, en …)"),
                "subtitle" to trackSchema("Subtitles: a track index, a language code or 'off'"),
            )),
        // The library, read only (nothing changes on the TV): for wishes before anything plays.
        ToolSpec("navi_library_search", "Searches and lists the media library (movies and series); it shows nothing on " +
            "the TV. Every argument is optional; without kind it lists movies and series together. Examples: 'something " +
            "funny we have not seen' = genre Komödie, unplayed true; 'the series we watched yesterday' = kind series, " +
            "sort played (the last watched first, see lastPlayed); 'are there new episodes of X?' = kind series, query X " +
            "(see unplayedEpisodes). Answers total (all matches) and up to limit items: itemId (for navi_play_media and " +
            "navi_item_details), kind, title, year, genres, rating (0-10), runtimeMinutes, a short overview, played, " +
            "progressPercent (how far watched; null = not started), unplayedEpisodes (a series: episodes not watched yet), " +
            "lastPlayed (ISO date and time; null = never, a series: not in the last weeks).",
            obj(
                "kind" to str("movie or series; leave it out for both", ApiArgs.KINDS),
                "query" to str("Words of the title, e.g. 'Dune'"),
                "genre" to str("A genre's name or id from navi_library_genres, e.g. 'Komödie' (an unknown one is an error)"),
                "unplayed" to bool("true: only what was not watched yet (a series: with episodes not watched)"),
                "resumable" to bool("true: only what was started and not finished (a series: being watched); needs kind"),
                "sort" to str("name: A-Z (default); added: newest in the library first; released: newest first; rating: " +
                    "best first; played: last watched first (needs kind)", ApiArgs.SORTS),
                "reversed" to bool("true: the sort the other way round (Z-A, oldest first, worst first)"),
                "year" to int("Only titles released in this year", ApiArgs.MIN_YEAR, ApiArgs.MAX_YEAR),
                "limit" to int("How many items (1-${ApiArgs.LIBRARY_MAX}, default ${ApiArgs.LIBRARY_DEFAULT})", 1, ApiArgs.LIBRARY_MAX),
            )),
        ToolSpec("navi_library_genres", "The genres of the media library as the server names them (German), for the genre " +
            "of navi_library_search. Answers genres: id and name. Without kind: the genres of movies and series together.",
            obj("kind" to str("movie or series; leave it out for both", ApiArgs.KINDS))),
        ToolSpec("navi_continue_watching", "The 'Weiterschauen' list: what was started and not finished, the last watched " +
            "first; it shows nothing on the TV. Per item: itemId (play it with navi_play_media itemId), kind (movie or " +
            "episode), title (an episode's own title), series, season and episode (an episode; null for a movie), " +
            "progressPercent, lastPlayed (ISO date and time).",
            obj("limit" to int("How many items (1-${ApiArgs.LIBRARY_MAX}, default ${ApiArgs.LIBRARY_DEFAULT})", 1, ApiArgs.LIBRARY_MAX))),
        ToolSpec("navi_item_details", "Details of one library item by its itemId (from navi_library_search or " +
            "navi_continue_watching); it shows nothing on the TV (navi_open_screen with itemId does). Answers kind, title, " +
            "year, genres, rating (0-10), ageRating (as the library has it, e.g. CH-12, TV-MA), runtimeMinutes, the whole " +
            "overview, played, favorite (on the list), progressPercent, remainingMinutes (started only); a series also " +
            "unplayedEpisodes, status (continuing, ended), endYear, its seasons (number, episodeCount, unplayed, played), " +
            "nextUp (the episode navi_play_media plays for it: itemId, season, episode, title) and upcoming (its next " +
            "episode not aired yet, with its date). Every item: cast (up to 10: name, role, kind actor/director/writer/" +
            "producer/guest_star/other), collection (name, part, of; null when none), extras (how many) and trailer (local, web " +
            "or null).",
            obj("itemId" to str("The item's id"), required = listOf("itemId"))),
        // Changes on the media server, as Navi's own „Als gesehen markieren“ and „Merken“ (nothing shows on the TV).
        ToolSpec("navi_set_played", "Marks a library item as watched (played true) or not watched (false) on the media " +
            "server: a movie, an episode, a season (id from navi_item_details) or a whole series with all its episodes. " +
            "Answers itemId, title and played.",
            obj("itemId" to str("The item's id (from navi_library_search, navi_continue_watching or navi_item_details)"),
                "played" to bool("true: watched, false: not watched"), required = listOf("itemId", "played"))),
        ToolSpec("navi_set_favorite", "Puts a movie or series on the household's list ('Merken', favorite true) or takes it " +
            "off (false). Answers itemId, title and favorite.",
            obj("itemId" to str("The item's id"), "favorite" to bool("true: on the list, false: off it"),
                required = listOf("itemId", "favorite"))),
        // H2: requests through the request service (Seerr), as the active profile; titles the library lacks too.
        ToolSpec("navi_request_media", "Requests a film or series the library does not have (yet) through the request " +
            "service (Seerr), as the active profile; the server fetches it into the library. Give query (the title's " +
            "name: the best hit is asked for) or tmdbId with kind. A series: seasons (numbers) or leave it out for every " +
            "missing season. Answers message (in the TV's language, to say), title (kind, tmdbId, title, year, status). " +
            "Errors: nothing found, already in the library or requested, no request service set up.",
            obj("query" to str("The film's or series' name, e.g. 'Dune'"),
                "kind" to str("movie or series (needed with tmdbId; with query it narrows the search)", ApiArgs.KINDS),
                "tmdbId" to int("The title's TMDB number (from navi_my_requests)", 1, Int.MAX_VALUE),
                "seasons" to JSONObject().put("type", "array").put("items", JSONObject().put("type", "integer").put("minimum", 1))
                    .put("description", "A series' seasons to request; leave it out for every missing one"),
                "is4k" to bool("true: the 4K version (only when the server offers it)"))),
        ToolSpec("navi_my_requests", "The active profile's requests and reported problems at the request service (Seerr), " +
            "the newest first: requests (title with kind, tmdbId, title, year, status, itemId when in the library; seasons, " +
            "is4k, state pending/approved/declined/failed/completed, running, progressPercent and minutesLeft while it " +
            "downloads, requestedAt, availableAt) and issues (title, kind video/audio/subtitles/other, season, episode, open, " +
            "createdAt). It shows nothing on the TV.", obj()),
        // The bell (owner 2026-12-04): requested titles now in the library and problems of configured services.
        ToolSpec("navi_notifications", "The bell's list for a profile (the active one unless profile is given): problems " +
            "of configured services (id, kind unreachable/login/disconnected, service, area, text to say, since, action " +
            "retry/setup) and requested titles that became available (requestId, kind, tmdbId, title, seasons, text to say " +
            "in the TV's language, itemId in the library, requestedBy, mine, at, read), the newest first; unread counts what " +
            "the bell's dot stands for. action clear removes the profile's titles (problems stay until the service is back). " +
            "It shows nothing on the TV.",
            obj("profile" to str("A profile's id from navi_profiles; leave it out for the active one"),
                "action" to str("list (default) or clear", listOf("list", "clear")))),
        ToolSpec("navi_profiles", "The household's profiles (each person's own account on the media library): id, name (the " +
            "library's user name), displayName (the person's name in Navi), active, pin (Navi asks a PIN on the TV), guest; and ask (Navi asks 'who is watching' after switching on).", obj()),
        ToolSpec("navi_switch_profile", "Makes a profile (its id from navi_profiles) the active one: continue watching, the " +
            "list and recommendations are then that person's. Admin token only (it passes the profile's PIN).",
            obj("id" to str("The profile's id"), required = listOf("id"))),
        ToolSpec("navi_player_state", "What Navi's video player plays now: active (false = no player), itemId, title, " +
            "series/season/episode, positionMs, durationMs, paused, method (direct, remux, transcode), audio and " +
            "subtitle tracks (index, language, label) with the current index, speed, quality, fit.", obj()),
        ToolSpec("navi_player_control", "Controls Navi's video player (error when none plays). Give exactly one of: " +
            "action (pause, resume, toggle, stop, next/previous episode, forward/back by seconds: default 30/10), " +
            "seekMs, seekPercent, audio (track index or language code), subtitle (index, language code or off), " +
            "speed, quality (original, auto or a limit in Mbit/s) or fit (fit, fill, stretch).",
            obj(
                "action" to str("What to do", PlayerAction.entries.map { it.id }),
                "seconds" to int("With forward/back: how far (1-3600)", 1, 3600),
                "seekMs" to int("Seek to this position (ms)", 0, null),
                "seekPercent" to num("Seek to this share of the video (0-100)", 0.0, 100.0),
                "audio" to trackSchema("Audio track: index (from navi_player_state) or language code"),
                "subtitle" to trackSchema("Subtitles: index, language code or 'off'"),
                "speed" to JSONObject().put("type", "number").put("description", "Playback speed")
                    .put("enum", JSONArray(ApiArgs.SPEEDS.map { it.toDouble() })),
                "quality" to JSONObject().put("description", "Bit rate limit: original, auto or Mbit/s").put("anyOf", JSONArray()
                    .put(JSONObject().put("type", "string").put("enum", JSONArray(listOf("original", "auto"))))
                    .put(JSONObject().put("type", "integer").put("enum", JSONArray(ApiArgs.QUALITY_MBIT)))),
                "fit" to str("How the picture fills the screen", ApiArgs.FITS),
            )),
        ToolSpec("navi_keys", "Presses keys of the remote in Navi (its pages or its player) while Navi is in front " +
            "(error otherwise): up, down, left, right, ok, back, play_pause …; 'menu' goes to Start like the Menu key.",
            obj("keys" to JSONObject().put("type", "array").put("description", "Keys in order").put("minItems", 1)
                .put("maxItems", ApiArgs.MAX_KEYS).put("items", str("A key", ApiArgs.KEYS.keys.toList())), required = listOf("keys"))),
        ToolSpec("navi_tv_source", "Brings a source onto the TV: 'box' (TV box/Navi), an external source (console, player; " +
            "id from config.sources) or HDMI1-4.", obj("target" to str("box, an external source (e.g. ps5, switch) or HDMI1-4"), required = listOf("target"))),
        ToolSpec("navi_tv_power", "Switches the TV on (its local API, else HDMI-CEC from the box) or to standby.",
            obj("on" to bool("true: on, false: standby"), required = listOf("on"))),
        ToolSpec("navi_tv_volume", "The TV's volume: give exactly one of level (0-100), step (e.g. 2 or -2) or mute (true/false).",
            obj(
                "level" to int("Volume 0-100", 0, 100),
                "step" to int("Steps up (positive) or down (negative), -20 to 20", -20, 20),
                "mute" to bool("true: mute, false: unmute"),
            )),
        ToolSpec("navi_tv_state", "The TV's power, input, volume and mute as its local API tells (null = unknown).", obj()),
        ToolSpec("navi_fairy_say", "Lets the fairy Navi show a short message on the TV (shown as given, so write it in the " +
            "household's language).", obj("text" to str("Message, short"), "seconds" to int("How long (1-60, default 6)", 1, 60), required = listOf("text"))),
        ToolSpec("navi_tv_guide", "Live TV programme guide (Swisscom/Wingo channels shown in Navi): per channel the broadcasts " +
            "in a window, times in epoch ms (UTC). Use navi_tv_channel to switch.",
            obj("from" to int("Start, epoch ms (default: now)", 0, null), "hours" to int("Length in hours, 1-6 (default 3)", 1, 6))),
        ToolSpec("navi_speakers", "The home's speakers music can play on (Sonos through Home Assistant, and the home's groups of " +
            "them): id, name, available, playing, title, artist, volume, who plays together.", obj()),
        ToolSpec("navi_speaker", "Controls a speaker of the home (id from navi_speakers): 'send' plays what plays now in Navi's music " +
            "(its album or playlist; or uri) there and pauses Navi, play/pause/toggle/next/previous, volume (0-100), group (members " +
            "play with it), ungroup.",
            obj(
                "speaker" to str("Speaker id from navi_speakers"),
                "action" to str("What to do", ApiArgs.SPEAKER_ACTIONS),
                "volume" to int("Volume 0-100 (action volume)", 0, 100),
                "members" to JSONObject().put("type", "array").put("description", "Speaker ids that join it (action group)")
                    .put("items", str("A speaker id")),
                "uri" to str("A music service uri to send instead of what plays (action send)"),
                required = listOf("speaker", "action"),
            )),
        ToolSpec("navi_home_scene", "Triggers a scene of the Home page, by its label as shown on the TV (e.g. Moodlight) or its entity id.",
            obj("name" to str("Scene label or entity id"), required = listOf("name"))),
        // Setup for agents: the same steps as the phone setup page (needs a paired token like every MCP call).
        ToolSpec("navi_setup_list", "Setup of the services (Spotify, PlayStation, Nintendo, Jellyfin, Home Assistant …): status " +
            "and steps per service — texts, links to open (give them to the person, e.g. logins), values to copy, input " +
            "fields (key) for navi_setup_input. Texts are in the box's UI language.", obj()),
        ToolSpec("navi_setup_input", "Sets a setup value (e.g. spotify/clientId, psn/npsso, nintendo/link, jellyfin/url). Answer: ok or an error message.",
            obj("plugin" to str("Service id from navi_setup_list"), "key" to str("Field (key) from navi_setup_list"), "value" to str("Value"),
                required = listOf("plugin", "key", "value"))),
    )

    // ---- schema pieces ----------------------------------------------------------------------------------------------

    fun obj(vararg props: Pair<String, JSONObject>, required: List<String> = emptyList()): JSONObject = JSONObject()
        .put("type", "object")
        .put("properties", JSONObject().apply { for ((k, v) in props) put(k, v) })
        .put("required", JSONArray(required))
        // Unknown arguments are refused ([ApiArgs]): say so.
        .put("additionalProperties", false)

    fun str(description: String, enum: List<String>? = null): JSONObject = JSONObject().put("type", "string").put("description", description)
        .apply { enum?.let { put("enum", JSONArray(it)) } }

    private fun bool(description: String) = JSONObject().put("type", "boolean").put("description", description)

    private fun int(description: String, min: Long?, max: Long?) = JSONObject().put("type", "integer").put("description", description)
        .apply { min?.let { put("minimum", it) }; max?.let { put("maximum", it) } }

    private fun int(description: String, min: Int, max: Int?) = int(description, min.toLong(), max?.toLong())

    private fun num(description: String, min: Double, max: Double) = JSONObject().put("type", "number").put("description", description)
        .put("minimum", min).put("maximum", max)

    private fun trackSchema(description: String) = JSONObject().put("description", description).put("anyOf", JSONArray()
        .put(JSONObject().put("type", "integer").put("minimum", 0))
        .put(JSONObject().put("type", "string")))
}
