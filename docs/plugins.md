# Plugins

Every external service lives in its own Gradle module under `plugins/` and implements capability interfaces from
`:core` (`core/src/main/kotlin/ch/pburkhalter/navitv/core/Plugin.kt`). The launcher UI, the REST API and MCP only
know those interfaces. `app/…/plugins/PluginRegistry.kt` is the single place that lists concrete plugins.

```
core/                 Plugin API (interfaces, models), net (Http, WebSocket, Tls, Json, Auth, OAuth), Bg (threads). No UI, no services.
plugins/jellyfin      MediaLibrary   – Jellyfin: Quick Connect, rows, the full library, native playback (PlaybackInfo), deep link fallback
plugins/homeassistant HomeControl    – rooms, states pushed over one WebSocket, lights/covers/climate/scenes (REST actions)
plugins/samsungtv     TvRemote, SourceControl – inputs via IP Control (JSON-RPC :1516/:1515), keys via WebSocket :8002;
                      a TV whose IP Control answers on neither port (IP Remote off, the 2023 Frame) pairs the remote
                      alone („Gekoppelt mit … · ohne Eingänge“, an input switch names IP Remote's menu by model year)
plugins/cec           SourceControl  – "box" via HDMI-CEC One Touch Play (box shell)
plugins/spotify       MusicService, HttpCallback – Web API (PKCE login on the phone page), playback via Spotify Connect
plugins/psn           GameService – PlayStation: recently played, PS5 presence (unofficial; NPSSO, ~2 months)
plugins/nintendo      GameService – Switch play history of the Nintendo Store app (~2-year session)
plugins/swisscomtv    LiveTv – Swisscom/Wingo live TV: channels, switching in the Swisscom UI app, now/next (public guide)
plugins/tailscale     Tunnel – Tailscale for friends' TVs: a tsnet node (Go) in its own process, SOCKS routing; idle unless signed in
app/                  UI, fairy, settings, API/MCP server, PluginRegistry
```

## Capabilities

| Interface | Used by | Methods |
|---|---|---|
| `MediaLibrary` | Ansehen, `navi_play_media`, Start's live card, Navi's player | one model: the full library `items()`, `genres()`, `details()` (genres, similar, seasons, the next unaired episode, trailers), `seasons()`, `episodes()`, `nextUp()`, `nextUpList()` („Als Nächstes“), `continueWatching()` (default none), `setFavorite()`, `setPlayed()`, `resetProgress()` („Aus Weiterschauen entfernen“), `hideNextUp()` („Aus „Als Nächstes“ entfernen“); phase 2 (owner 2026-11-29): `lastFinished()` and `similar()` („Weil du … geschaut hast“), `details()` with `people`, `trailerUrls`, `extras` and `collection`, `person()`, `collection()`, `studios()`, `ageRatings()`, `account` (Für dich's settings per account), `MediaQuery` filters `played`, `studio`, `uhd`, `subtitles`, `audioLanguage`, `ageRatings`; phase 4 (H2): `MediaItem.tmdbId`, `approveLogin(code)` (another app's Quick Connect code approved with the active account); phase 3: `PlaybackSource.trickplay` (G3), profiles `accounts()`, `publicAccounts()`, `signIn()`, `switchAccount()`, `signOutAccount()` (I1), `addsAccounts` and
`beginAccountLogin()` → `AccountLogin` (`code`, `hint`, `poll()`; `Unavailable`, `Expired`: the profile picker's „Profil
hinzufügen“ on the TV, 2026-12-05); `search()`, `playIntent(itemId)`; native playback `playback()`, `report()` (see Jellyfin). |
| `HomeControl` | Zuhause (rooms → devices → control pages, scenes), Start's live card, the API's home data and actions and the phone page's picker (all through `HomeRepo`) | `states()` (an `EntityState`, a data class, carries `kind` (`DeviceKind`: light, cover, climate, fan, media, switch, sensor, weather, scene, script, button, other; the launcher never parses ids), and may carry `value`, the short main value such as the temperature, `icon`, a Material Symbols name such as the weather condition, for a weather entity `weather` (the neutral
`WeatherCondition` of Start's weather picture), `weatherNight` and `weatherText` (the condition in the UI language,
„Bewölkt“, which Start's Zuhause card shows; the launcher never cuts it out of `display`), and for the control pages `name` (without the room in front), `level`, climate `target`/`current`/`min`/`max`/`step`/`unit`, `detail`, `controls`), `watch()` (push instead of polling), `rooms()` (each `Room` with the `kinds` of its entities), `scenes()`, `turn()` (default: `activate()` only when `states()` says the entity is not yet as asked; nothing while unknown), `setLevel()`, `setTarget()`, `canActivate()`, `activate()`, `runScene(action, target)` (a scene of config `home.scenes`: `action` is the plugin's own opaque word, stored as JSON `service`; "" = the natural activation; only what `sceneProblem(action, entity)` allows, the plugin's one rule that `PATCH /config` asks too), `entities()` (with `kind`), `fallbackName(id)` (a readable name while an entity's state is not known, e.g. a scene's member; default the id); speakers (owner 2026-11-29, Musik): `speakers()` (`Speaker`: id, the name the music service shows, a `group` of `members`), `playLink(speaker, link)` (a music service's share link; a group's members join its first one), `speakerControl()`, `group(leader, members)`, `ungroup()`, their state in `EntityState.media` (`SpeakerMedia`: playing, title, artist, album, picture, position at a time, `grouped` with the leader first) and the volume in `level`; defaults none |
| `SourceControl` | Spielen, `navi_tv_source`, Menu key, wizard | `sources()`, `activate()`, `current()`, `signal()` (whether an input delivers a picture: Spielen's HDMI view; null = cannot tell) |
| `TvRemote` | `tv_key`, `/tv/keys`, `/tv/power`, `/tv/volume`, `/tv/state` (through `system/TvControl`), wizard step "Fernseher" | `keys()`; with defaults ("cannot"): `power(on)`, `setVolume()`, `stepVolume()`, `setMuted()` (false = this plugin cannot; throws when the TV refused or did not answer), `state()` (`TvState`: power, input, volume, muted, each null when unknown) |
| `MusicService` | Musik page, `music_*` tools, Start's live card | `accountId` (the signed-in account: cached lists belong to it), `shelves()` (a shelf that fails is left out; none answered = the first failure is thrown, so the page can say why), `nowPlaying()` (with `album` when known), `play()`, `control(MusicControl)` (TOGGLE, PLAY, PAUSE, NEXT, PREVIOUS; their ids "toggle" … are the API's and Start's card's), `devices()`, `transfer()`, `setVolume()`, `search()`, `recentlyPlayed()` (default none); Für dich (owner 2026-11-29): `recentContexts()` (what was listened to as albums, playlists, artists, each once), `topArtists()`, `lastPlayed()` (`LastPlayed`: the container, the track, when, where it stopped), `resume()`, `shareLink(uri)` (a link a speaker's own player understands); defaults none |
| `GameService` | Spielen "Zuletzt gespielt", Start's live card | `recent()`, `presence()`, `loginExpires()`, `sourceIds` |
| `LiveTv` | Ansehen's Live-TV (the programme guide), Live-TV app tile, Menu long press, `navi_tv_*` tools, `/api/v1/tv/guide` | `channels()`, `logo()`, `play()`, `resumeLive()`, `nowNext()`, `guide()`, `appPackage` (a channel by number is the Swisscom plugin's own MCP tool) |
| `MediaRequests` | Ansehen → Anfragen, the details' row 2 and missing seasons, Suche's „Nicht in der Bibliothek“, `GET`/`POST /requests`, `navi_request_media`, `navi_my_requests` (all through `RequestsRepo`; H2) | `search()` (also titles the library lacks), `discover(TRENDING, UPCOMING_MOVIES, UPCOMING_SERIES)`, `details(kind, tmdbId)` (seasons with their `Availability`, `can4k`, `partial`, the service's `mediaId`), `request(kind, tmdbId, seasons, is4k)` and `reportIssue(…)` (null = done, else why in the person's words), `myRequests()`, `myIssues()`; titles by TMDB number (`RequestTitle`, `MediaItem.tmdbId`) |
| `HttpCallback` | `GET /callback/<id>` (OAuth redirect, no auth; the plugin checks its `state`) | `onCallback(query)` |
| `Tunnel` | Einstellungen → Dienste & Zugänge → Fernzugang, the wizard's media library step (when its server gives no answer), Profil (in use only) | `enabled`, `inUse`, `mayCarry(address)`, `routedHosts()`, `routeAlso(hosts)` (the registry hands it the media library's server); signing in and out is the plugin's own setup and phone page; the plugin routes by itself while in use (ProxySelector, core `SocketProxy`) |

Every plugin may list open-source parts it ships (`Plugin.licenses`, one line each; Einstellungen → System shows them).

**"None" in the models** (Plugin.kt): an optional text or URL is null, never ""; texts a page always shows (title,
subtitle, label, hint) are "" when empty; counts, sizes and times are 0 when unknown unless the field says otherwise
(-1 where 0 is real, e.g. `MusicService.count`; null in `PlayedTitle`).

**Pages never hold a plugin:** the repositories answer with data and, for status views, an `AreaStatus` (the
service's name, ready, its status text, the setup route `setup:<id>` or `phone:<id>`); a music service reaches a page
as a `MusicSource` (id, name, what it offers now), and `MusicRepo` acts for it. Actions go through the repositories or
`host/PageHost` (`launch`, `playChannel` for a live TV channel, `playMedia`), never through a capability handed to the
page.

**Start's live cards** (docs/design.md → Start) show a `DestinationSummary` (app `summary/Summary.kt`: a status
line, title, detail, artwork, progress and inner controls `SummaryAction`). The app builds one
`SummarySource` per destination on the content repositories (`app/…/summary/Summaries.kt` over `content/`: MediaRepo,
MusicRepo, GamesRepo, HomeRepo), so the cards share the pages' caches and rules; a plugin never builds UI. A new
capability with its own card = a repository and a `SummarySource` there.

**One data path** (docs/design.md → Layers): pages, Start's cards, the API and the phone page read
the areas' data (media, music, games, home, live TV) and run their actions only through `content/` (MediaRepo,
MusicRepo, GamesRepo, HomeRepo, LiveTvRepo, SearchRepo; one `AsyncCache`, the `util/Idle` rule): the API and the
phone page through the repositories' blocking variants (`HomeRepo.statesBlocking`/`toggleBlocking`/`runBlocking` and
the picker's lists, `LiveTvRepo.guideBlocking`, `GamesRepo.playedBlocking`, `MusicRepo.nowBlocking`/`service`), so
they share the pages' caches and optimistic changes. Shared actions run through `host/UserActions` (console start,
app launch with the live-TV rule, the Menu key's live TV, playback for the API). What is not an area's data talks
to `PluginRegistry` directly: plugin status and setup flows (`Actions.state`/`setupList`/`setupInput`, the phone
page's setup sections, the settings model's services rows, Profil, the wizard) and TV keys and inputs
(`system/TvRouting`). `PluginRegistry` is the only place that picks a plugin per capability and, with config
`ui.demo`, hands out the demo stand-in (`content/Demo*`) while the real plugin is not ready. Which music service plays
and is controlled is `MusicRepo`'s choice (the first that plays, else the first ready); there is no `music.service`.

Capabilities also decide which navigation destinations exist (docs/navigation.md, `nav/Nav.kt`): Live-TV (Ansehen's
section, `navigate live`) only with a ready `LiveTv`, Filme and Serien only with a `MediaLibrary`. A new page for a new
capability is a new destination in `Nav.all` with its availability rule, never an extra entry in one menu.

## TV type

One plugin per TV make implements `TvRemote` (and usually `SourceControl`). The wizard step "Fernseher" lists all of
them plus "Anderer Fernseher (nur HDMI-CEC)" and stores the choice in config `tv.plugin` (`""` = the first TV plugin,
`"none"` = no pairing). `PluginRegistry.tv()` returns the chosen one; `sources()` leaves out the other TV plugins, so
`"<plugin>:<input>"` references only resolve against the TV that is actually there. After pairing, the wizard reads
the TV's current input (Navi is on screen, so that is the box's input) and stores it as `box.source`.

**Samsung TV discovery** (`Discoverable`, `SamsungDiscovery.kt`): an SSDP M-SEARCH to 239.255.255.250:1900 for
`urn:samsung.com:device:RemoteControlReceiver:1` and `urn:dial-multiscreen-org:service:dial:1` (sent twice, MX 1),
for two thirds of the timeout; every responder (its `LOCATION` host, else the packet's sender) is confirmed by its
device API `http://<ip>:8001/api/v2/` (`device.type` a TV; other DIAL devices such as a Chromecast or a soundbar drop
out) and found as „<name> · <modelName>“ (Samsung's „[TV] “ removed) at its IPv4 address, one per address. A Wi-Fi
multicast lock is held while it searches where `CHANGE_WIFI_MULTICAST_STATE` is granted (the answers are unicast, so
it works without on Ethernet). `useFound` stores `host` like the phone page's field; another TV than the stored one
also drops the tokens, both certificate pins and `ipPort` (they belonged to the old TV), so pairing starts fresh.

To-do (follow-up, not started): a Philips plugin built from Philips' public JointSpace documentation. Before building
it, check on the target model which endpoint switches inputs and how pairing works (models differ).

## Jellyfin

`plugins/jellyfin` (`MediaLibrary`) is Navi's Jellyfin client backend (docs/design.md → Layers, The player), built
against Jellyfin **12.4.0** (libraries for movies, series and collections). Every endpoint below was checked against
the server's own OpenAPI document (`GET /api-docs/openapi.json`, 2026-11-24). That document leaves out the HLS controller (`/Videos/{id}/master.m3u8`,
`main.m3u8`, `hls1/…`); the routes exist (401 without a token).

- **Login:** Quick Connect (`POST /QuickConnect/Initiate`, `GET /QuickConnect/Connect`, `POST
  /Users/AuthenticateWithQuickConnect`); the token is the secret `jellyfin.token`, the user id `plugins.jellyfin.userId`.
  Every request sends `Authorization: MediaBrowser Client="Navi", Device="TV-Box", DeviceId=…, Version="1", Token=…`;
  no token in any URL. A 401 on any call makes `status()` „Anmeldung abgelaufen“ (not ready: Ansehen offers the
  setup, `canStream` is false) until Quick Connect stores a new token or a call succeeds.
- **Another account:** connected, the setup shows the account („Verbunden als …“, `GET /Users/<userId>`) with two
  choices: „Neu verbinden“ signs out and starts Quick Connect at once, „Abmelden“ signs out. The phone page shows
  „Abmelden“ while connected (action `sign_out`) and, signed out, where to connect (Quick Connect runs on the TV).
  Signing out asks the server to forget the token (`POST /Sessions/Logout`, best effort) and deletes the token and
  `userId`.
- **Ids:** every id that goes into a path (details, seasons, episodes, next up, favourite, played, playback) must be 32
  hex digits; anything else fails with `IllegalArgumentException` before a request.
- **Small answers:** lists ask only for what a card shows: `fields=Overview`, `enableImageTypes=Primary,Backdrop,Thumb,
  Logo`, `imageTypeLimit=1`, `enableUserData=true`; images by `maxWidth` (+ `tag`) so the server scales. One request
  per call, except details, genres and playback, which send their two requests side by side (own background threads).

| Call | Request(s) |
|---|---|
| `continueWatching()`, `search()` | `/UserItems/Resume?limit=…`; `/Items?searchTerm=…&includeItemTypes=Movie,Series,Episode` |
| `items(MediaQuery)` | `/Items?includeItemTypes=Movie\|Series&recursive=true&sortBy=…&sortOrder=…&genreIds=…&years=…&filters=IsUnplayed,IsResumable,IsFavorite&nameLessThan=…&startIndex&limit&collapseBoxSetItems=false` → `TotalRecordCount` = `MediaPage.total`. Sorts: name `SortName`; added `DateCreated` (series: `DateLastContentAdded`, so new episodes of a series count — owner 2026-11-29, „Neu hinzugefügt“); released `PremiereDate,ProductionYear`; rating `CommunityRating`; played `DatePlayed` (series: `SeriesDatePlayed`), ties by name; `reversed` turns the order round (the name stays the ascending tie-breaker). `fields` and `enableImageTypes` only what the view shows (`MediaQuery.facts`/`image`: `ChildCount`, `DateCreated`, `Genres`, `Overview`; `Primary` for posters). A count for the A–Z jump: `nameLessThan` with limit 1. Started series (`resumable`): Jellyfin's `IsResumable` looks at an item's own position (a series has none), so the series Next Up names (`/Shows/NextUp?enableResumable=true&enableRewatching=false`, ≤ 100) go as `ids=` with the other filters into one `/Items` request. `MediaQuery.search` (the API's library search) is `searchTerm`. `MediaFact.LAST_PLAYED` (the API only): a series' own user data has no `LastPlayedDate` (measured on 12.4), so its episodes' latest comes from one request more (`/Items?includeItemTypes=Episode&sortBy=DatePlayed&sortOrder=Descending&limit=200&enableImages=false`); a series not among them keeps none |
| `years(kind)` | `/UserViews` (the person's libraries), then per library of that kind (`CollectionType` movies / tvshows) `/Items/Filters?includeItemTypes=…&parentId=…` (the legacy filters: the only answer with `Years`), side by side, merged, newest first. Without `parentId` 12.4 answers empty lists (measured 2026-11-26: no years at all, 31 movie and 17 series years per library); a server without a library of the kind is asked as a whole |
| `genres(kind)` | `/Genres?includeItemTypes=…` and, side by side, the 200 best rated items with a backdrop (`/Items?imageTypes=Backdrop&fields=Genres&enableImageTypes=Backdrop&sortBy=CommunityRating`): each genre's picture is the first of them in that genre that is not yet another genre's picture (one request instead of one per genre); when that sample fails, the genres come without pictures. `Genre.id` = the genre's id (`genreIds`) |
| `details(id)` | `/Items?ids=…&fields=Overview,Genres` (not `/Items/{id}`, which sends every field incl. media streams) and `/Items/{id}/Similar?limit=12` side by side; a series then `/Shows/{id}/Seasons`. No rating, age rating or cast: the design's details pages show none |
| `seasons()` | `/Shows/{id}/Seasons?isMissing=false&enableImages=false&enableUserData=true&fields=RecursiveItemCount`: each with its episodes without the missing ones (`RecursiveItemCount`, else `ChildCount`) and the unwatched (`UserData.UnplayedItemCount`) |
| `episodes()` | `/Shows/{id}/Episodes?seasonId=…&isMissing=false` (all of the series without a season) |
| `nextUp()` | `/Shows/NextUp?seriesId=…&limit=1&enableResumable=true` (for one series Jellyfin also answers the first episode) |
| `nextUpList()` | `/Shows/NextUp?limit=100&enableResumable=true&enableRewatching=false` with the cards' fields and pictures, minus the series hidden by `hideNextUp()` |
| `hideNextUp()` | no request: Jellyfin cannot take a series out of Next Up, so the plugin keeps `plugins.jellyfin.nextUpHidden` = {seriesId: the episode that was next} (≤ 200); `nextUpList()` leaves the series out while Next Up still names that episode, and drops the entry once another episode is next (the series is back) |
| `setPlayed()` | `POST` / `DELETE /UserPlayedItems/{id}` (a season or series: Jellyfin marks its episodes; marking also forgets the position) |
| `resetProgress()` | `POST /UserItems/{id}/UserData` `{"PlaybackPositionTicks": 0}`: out of `/UserItems/Resume`, played and the play count stay |
| `details()` extras | a series' next unaired episode `/Items?parentId=<series>&recursive=true&includeItemTypes=Episode&isUnaired=true&sortBy=PremiereDate,SortName&limit=1` and, when `LocalTrailerCount` > 0, `/Items/{id}/LocalTrailers` (played like any item; remote trailers come in phase 2), side by side, each a nicety; facts read: `OfficialRating` (the age), `Status`, `EndDate` (only when `Ended`), `PremiereDate` |
| `seasons()` | `/Shows/{series}/Seasons?isMissing=false&fields=RecursiveItemCount` with one picture of each type: the card picture is the season's thumb, else its backdrop, else its poster, else the series' backdrop |
| `setFavorite()` | `POST`/`DELETE /UserFavoriteItems/{id}` |
| profiles (I1) | one login per account: secret `jellyfin.tokens` = {userId: token}, names and picture tags in config `accounts`; the active one stays `userId` + `jellyfin.token` (an older single login becomes the first account). `publicAccounts()` = `/Users/Public`; `signIn()` = `POST /Users/AuthenticateByName` {Username, Pw}; Quick Connect adds an account too (the setup flow makes it
the active one; `beginAccountLogin()` keeps it beside the others: `Initiate` — 401 = Quick Connect off —, `Connect` every
2 s — 404 = expired —, `AuthenticateWithQuickConnect`; the active account signed in again takes its new token); `signOutAccount()` = `/Sessions/Logout` with that account's token, the next one becomes active; pictures `/Users/{id}/Images/Primary?tag=…` |
| `lastFinished(kind)` | `/Items?includeItemTypes=Movie&filters=IsPlayed&sortBy=DatePlayed&sortOrder=Descending&limit=1`; series: the same for `Episode`, then its series (`/Items?ids=…`) |
| `similar(id)` | `/Items/{id}/Similar?limit=…` with the cards' fields (`ChildCount,Genres` for the line) |
| `details()` phase 2 | `fields=…,People,RemoteTrailers,SpecialFeatureCount`: the people with their portraits (`/Items/{personId}/Images/Primary`), web trailers (https only), the extras `/Items/{id}/SpecialFeatures` when there are some; a movie's collection from every BoxSet the person sees (`/Items?includeItemTypes=BoxSet&recursive=true&limit=200`, then each one's children `parentId=…` in release order), one map kept 10 min |
| `person(id)` | `/Items/{id}` (biography, birth date and place) and, side by side, the library's titles with them (`/Items?personIds=…&includeItemTypes=Movie,Series&fields=People`, newest first): their role per title |
| `collection(id)` | `/Items?parentId=<BoxSet>&sortBy=PremiereDate,ProductionYear,SortName` |
| `studios(kind)` | `/Studios?includeItemTypes=…&fields=ItemCounts` and, side by side, the 400 newest titles with a backdrop and their studios: up to three stills per studio, the most titles first |
| `ageRatings(kind)` | per library like `years()`: `/Items/Filters?parentId=…` → `OfficialRatings` |
| `items()` phase 2 | `studioIds`, `is4K`, `hasSubtitles`, `audioLanguages` (both ISO 639-2 spellings: „ger,deu“ — a real library had 152 films „ger“, 1 „deu“), `officialRatings` (pipe-delimited; an empty list answers no titles without asking), `filters=IsPlayed`. Measured read-only on a real library (162 films, 49 series, 2026-11-29): each 21–70 ms. Jellyfin has no HDR filter |
| `playback()` | the item (title, resume point, `fields=Chapters,Trickplay`: the narrowest trickplay set ≥ 320 px, tiles `/Videos/{id}/Trickplay/{width}/{n}.jpg?mediaSourceId=…`) + `/MediaSegments/{id}` (intro, recap, outro, preview, commercial; the player skips the first four, G1) side by side, then `POST /Items/{id}/PlaybackInfo` + (episode) the next one (`/Shows/{series}/Episodes?startItemId=…&limit=2`) side by side |
| `report()` | `POST /Sessions/Playing` (start), `/Sessions/Playing/Progress` (progress, pause, resume), `/Sessions/Playing/Stopped` |

`MediaItem` facts: `kind` (Type), `year` (ProductionYear), `runtimeMinutes` (RunTimeTicks), `seriesId/Name`,
`seasonNumber`/`episodeNumber` (ParentIndexNumber/IndexNumber), `favorite`/`played`/`lastPlayedAt` (UserData, `LastPlayedDate`). Images: `POSTER` =
primary (an episode: its series' poster), `CARD` = an episode's still, else thumb (own or the series'), else backdrop.

**Native playback (DeviceProfile).** `playback()` sends a DeviceProfile built from the box's `PlaybackDevice`
(`JfPlayback.deviceProfile`) and lets the server's StreamBuilder decide per file:
- *Direct play profiles*, one per container the box plays, with that container's codecs ∩ the box's (mkv: all of them;
  mp4/m4v/mov, webm (VP8/VP9/AV1 + Vorbis/Opus), ts each their own set). `MaxStaticBitrate` = `MaxStreamingBitrate` =
  `maxBitrate`.
- *Codec profiles* per video codec, from the box's hardware decoder of that codec (`PlaybackDevice.video`, measured by
  the player's `DeviceCaps`): width/height ≤ its maximum, bit depth (10 with `tenBit`, else 8), `VideoProfile`
  EqualsAny its profiles ("main|main 10", "baseline|high|main" …), `VideoLevel` ≤ its level (H.264, HEVC: Jellyfin's
  units are Android's, 51 / 153 for 5.1) and `VideoRangeType` EqualsAny the HDR it decodes and the display shows (SDR;
  HDR10 and HDR10+ with `hdr10`/`hdr10plus`; HLG; Dolby Vision files with an HDR10/HLG/SDR base layer play as that
  layer; DV profile 5 and dual-layer only with `dovi`). Without `video`: the device-wide size, H.264 8-bit, others 10.
- *One transcoding profile*: HLS with MPEG-TS segments (`Protocol hls`, `Container ts`): the format Android's
  `MediaPlayer` plays on every device. Audio: what the box takes, the server encodes to the first: `ac3,eac3,aac,mp3`
  when the output takes 5.1 (`maxAudioChannels` > 2, AC3 passthrough), so DTS stays 5.1; else `aac,…` (stereo).
  `MaxAudioChannels` = the output's. Video only `h264` by default: stock Android's MPEG-TS parser has no HEVC, so an
  HEVC remux into TS may not play; `plugins.jellyfin.hlsVideoCodecs = "h264,hevc"` opens it once tested on the box
  (else HEVC with DTS audio is re-encoded instead of passed through).
- *Subtitles*: SRT, ASS and SSA **External** (Jellyfin's StreamBuilder never converts ASS and would burn it in, but its
  subtitle endpoint hands every text track out as SRT, measured); other text (VTT, mov_text) the server converts;
  picture subtitles (PGS, DVD, DVB) **Encode** (burnt in, which forces a video transcode). When the person chose no
  subtitle and the server's default is a picture track, `playback()` asks once more with its text twin (same language,
  same "forced") if the file has one (`JfPlayback.textAlternative`).

The answer becomes a `PlaybackSource`: `SupportsDirectPlay` → `DIRECT_PLAY`, URL `/Videos/{id}/stream?static=true&
mediaSourceId&playSessionId&deviceId&tag` (the original file, range requests); `SupportsDirectStream` → `DIRECT_STREAM`
with the same URL; else the server's `TranscodingUrl` (`master.m3u8`) → `DIRECT_STREAM` when `TranscodeReasons` is
only `ContainerNotSupported` (a remux), else `TRANSCODE`. The `ApiKey` the server puts into that URL is removed (the
token travels in `headers`, which `MediaPlayer.setDataSource(context, uri, headers)` sends with every HLS request;
`plugins.jellyfin.tokenInUrl = true` keeps it). `ErrorCode` or no stream → null, the launcher falls back to the deep
link. Resume (`startMs < 0`) from `UserData.PlaybackPositionTicks` (the item is read first); with a known start the
item lookup runs beside PlaybackInfo (one round trip less to the first frame); `segments` from `/MediaSegments` (Intro Skipper:
`intro`, `outro`, `recap`, `preview`, `commercial`); `next` = the next episode in the series' order. `width`/`height`/
`frameRate`/`hdr` describe the video as it reaches the box (the source's when it is passed through, incl. an audio-only
transcode; the encoder's target, scaled into `MaxWidth`/`MaxHeight`, capped at `MaxFramerate`, SDR, when it is
encoded); `kind`, `seriesName`, `seasonNumber`, `episodeNumber` for the breadcrumb, and an episode's `title` is its own
name (`subtitle` = the series). `canStream` = logged in.

For the player's menu (docs/design.md → The player's menu): each `MediaTrack` carries `codec` (lower case), `channels`,
`forced` (IsForced), `hearingImpaired` (IsHearingImpaired), `external` (IsExternal), `picture` (a subtitle that is not
text: burnt in) and `title`; `chapters` come from the item lookup, which asks `fields=Chapters` (StartPositionTicks,
Name, a still `/Items/{id}/Images/Chapter/{i}?maxWidth=400&tag=…` when it has an ImageTag); `seriesId`/`seasonId`
for Folgen; `facts` (`StreamFacts`, `JfPlayback.facts`): the source's Container, Bitrate and video (codec, Profile,
BitDepth, VideoRangeType, size, frame rate), and for a server stream its container (`TranscodingContainer`, "ts"),
the video codec it encodes to (unless the video is copied), the audio it encodes to (the URL's first `AudioCodec`
when the track's codec is not among them or `allowAudioStreamCopy=false`; channels capped by
`TranscodingMaxAudioChannels`), the bit rate it encodes at (`VideoBitrate` + `AudioBitrate`) and `TranscodeReasons`
mapped to `TranscodeReason` (container, video codec/profile/resolution/bit depth/range/frame rate, audio
codec/channels/profile, subtitle burn-in, bit rate). "Qualität" needs no own parameter: the player passes a
`PlaybackDevice.withMaxBitrate(…)`, which becomes `MaxStreamingBitrate`/`MaxStaticBitrate` (a file above it is
transcoded, reason `ContainerBitrateExceedsLimit`). Nothing of the player's track defaults is written to the user's
Jellyfin settings.

**Fallback** (`playback(…, fallback)`; when and why the player asks: docs/design.md → The player): REMUX sends
`EnableDirectPlay` and `EnableDirectStream` false, so the server offers only its HLS `TranscodingUrl` and copies what the
transcoding profile takes (H.264; AC3/E-AC3/AAC/MP3 into MPEG-TS, which the box's TS reader plays); TRANSCODE also
sends `AllowVideoStreamCopy`/`AllowAudioStreamCopy` false, and the URL gets `allowVideoStreamCopy=false&
allowAudioStreamCopy=false` where the server left them out (its HLS controller decides copy or encode from the URL
alone). After a fallback the plugin never takes the file, even should a server still offer it; a URL without
`TranscodeReasons` counts as TRANSCODE (Navi cannot tell a copy). Position and tracks are the player's (`startMs`, the
audio and subtitle that played). The failed stream's STOP has `Failed=true` (Jellyfin then keeps the play state as it
was and ends that `PlaySessionId`'s job); the new stream has its own `PlaySessionId` and START, so "Weiterschauen"
follows the stream that plays. Logged: `stream TRANSCODE (fallback REMUX), reasons …`.

**A real library and the box (measured 2026-11-24, `tools/jellyfin_check.sh`, all 157 movies + 400 random of
1778 episodes):** 100 % MKV, 99 % 1080p (a few 720p, one 2160p); video HEVC Main 8-bit ≈ 43 %, HEVC Main 10
≈ 22–25 %, H.264 High/Main (L4.0–4.2) ≈ 35 %, one VC-1; ≈ 5 % of all files HDR10 or Dolby Vision 8.1 with an
HDR10(+) base layer, the rest SDR; default audio E-AC3 5.1 ≈ 40 %, E-AC3 2.0 ≈ 5 %, AC3 2.0/5.1 ≈ 29 %, AAC 2.0
≈ 17 %, **DTS 5.1 ≈ 7 %**, a few E-AC3 7.1 and one TrueHD; subtitles mostly SRT (≈ 2600–2800 tracks), PGS ≈ 170,
DVD ≈ 35, ASS ≈ 20; bit rates mostly 5–15 Mbit/s, none above 60. With the box
as described (hardware H.264 High 5.1, HEVC Main/Main 10 5.1 with HDR10, VP9, AV1; AAC + AC3/E-AC3 passthrough, 5.1
out; MKV/MP4/TS): **≈ 88 % direct play**, ≈ 6.5 % transcode the audio only (DTS → AC3 5.1, video passed through),
≈ 5.5 % encode the video, nearly all because the server's default subtitle (the person's subtitle preference) is a
German forced or default-flagged PGS/DVD track without a text twin, which must be burnt in. HEVC in the HLS stream would
save only HEVC files with DTS audio (≈ 0.2 %). What the box must decode: HEVC Main and Main 10 (1080p, HDR10), H.264
High up to L4.2, E-AC3/AC3 (decode or passthrough); DTS is not needed (the server converts it).

Conventions for Navi's player:
- Always seek to `startMs` after prepare (direct play obviously; Jellyfin's HLS playlists cover the whole file and
  the server starts encoding at the requested segment). "Von vorne" is a seek to 0, no new `playback()`.
- Direct play: the file has every audio track, `audioIndex` is the Jellyfin stream index (container order) to select;
  an HLS stream carries only the chosen one.
- `subtitles` maps every text track's index to an SRT URL (`/Videos/{id}/{mediaSourceId}/Subtitles/{i}/Stream.srt`, no
  auth needed) that the player shows itself. **Fetch it only when it is picked (or is the resolved `subtitleIndex`),
  never at start, with a long timeout (≥ 120 s) and a "lädt …" state**: the first request for an embedded track makes
  the server read the whole file once (measured 27 s and 34 s for 1080p MKVs on the NAS); then every text track of that
  file answers in 10–40 ms (the server extracts all of them in that one pass), external `.srt` files are fast. A track
  that is in `subtitleTracks` but not in `subtitles` is a picture subtitle: report `STOP` and call `playback(…,
  subtitleIndex = i)` from the current position (burn-in). `subtitleIndex -1` = off (also in the answer), null (in the
  call) = the server's choice from the person's preferences. Same for another audio track in an HLS stream.
- `report()`: `START` once, `PROGRESS` every 10 s (also keeps a transcode alive), `PAUSE`/`RESUME`, `STOP` with the
  position: the server stores the resume point, marks it played near the end and ends the transcode of that
  `PlaySessionId`. Failures are logged, never thrown. A track the player switched locally (another audio track of a
  direct-played file, a text subtitle, subtitles off = -1) goes in `PlaybackReport.audioIndex/subtitleIndex`; the
  plugin sends it as `AudioStreamIndex`/`SubtitleStreamIndex` with start and progress (null = as resolved).

**Discovery** (`Discoverable`, `JfDiscovery.kt`): Jellyfin's client discovery, the ASCII text `who is JellyfinServer?`
as a UDP broadcast to port 7359 (255.255.255.255 and each running IPv4 interface's broadcast address, again after a
third of the timeout); each server answers the sender directly with `{"Address":"http://192.168.1.20:8096","Id":…,
"Name":…}` (unicast: no multicast lock). Answers are collected until the timeout, one per `Id`. `useFound` stores
`url` like the phone page's field (normalized, no trailing slash); another server than the stored one drops the token.

Settings (`plugins.jellyfin`): `url`, `userId`, `deviceId`, `playerPackage`/`playerScheme` (deep link, default
Moonfin), `hlsVideoCodecs`, `tokenInUrl`.

**Tests** (`./gradlew :plugins:jellyfin:testReleaseUnitTest`): JVM unit tests with JSON fixtures shaped like 12.4's
answers (invented titles and ids, `src/test/resources/fixtures/`): parsing, request paths and parameters, the
DeviceProfile, the play method decision, stream/subtitle URLs, reports, and whole calls against a fake server
(`transport`) incl. how many requests each makes, a refused token, ids that are no Jellyfin ids. **Live check** with a real token: `tools/jellyfin_check.sh` (public
server info and Quick Connect without a token; `login` gets a token for the Mac by Quick Connect; then `LiveServerTest`
runs the plugin's own calls read-only, fetches the stream's first bytes or its HLS playlists (no segment, so no
transcode starts) and subtitles (with 120 s, timed, twice: extraction and cache; one ASS track); it also reports what
the library is made of (containers, codecs, profiles, levels, HDR, audio, subtitles: counts only) and what the server
decides per kind of file for a box profile like the real one (PlaybackInfo only, incl. the text-twin retry; AUDIO =
audio-only transcode, VIDEO = the video encoded); `--write` also toggles a favourite back and reports a playback at the
saved position). The summary stays in `plugins/jellyfin/build/jellyfin-check.txt` (it names titles of the library).

## Spotify

**Setup, step by step on the phone page** (owner 2026-11-27: „dass der Kollege später mit einem Knopf das
Developer-Portal öffnen kann und sich dann sauber durchangeln kann“; the same in the Tizen app): ① a button to
developer.spotify.com/dashboard and what to do there (Create app, name „Navi“, the redirect URI with a copy button,
„Web API“ ticked, the terms, Save, Settings → Client ID); ② the client id field („Einfügen“ beside it, as beside every
field of the page); once it is saved ③ „Mit Spotify anmelden“ (PKCE started on the box) and ④ the address to paste
(field with „Verbinden“). Development Mode needs Premium and works for the app owner's account (up to 5 users).
**The redirect URI** (`SpotifyPlugin.redirectFor`): Spotify takes https or a loopback IP over http, and nothing else
(no LAN address such as `https://192.168.1.50:8765`, no `localhost`; exact match). A box whose address (`api.url`) is
https under a name keeps `<api.url>/callback/spotify` — e.g. `https://navi.example.com/callback/spotify`,
the callback finishes the login and the page says so; every other box gets `http://127.0.0.1:8765/callback/spotify`
(one URI for every box): after the consent the phone's browser shows „Seite nicht erreichbar“, its address carries the
code, and the person pastes it in ④ (`phoneInput("callback")`, `parseReturn`: whitespace, quotes, no scheme, only the
query are fine; an address of Spotify's own — its error page for a wrong redirect URI or client id stays on
accounts.spotify.com/authorize — says so; `access_denied`, a state of another try, a used code („Bitte Anmeldung neu
starten“) in plain words). One state per login link, 15 minutes. The TV (Einstellungen → Dienste & Zugänge → Spotify
and the wizard's Spotify step) shows the QR code to the page's section with the four steps in one line, „✓ Spotify-App
und Client-ID“ once the id is saved and the account when the login is through. The refresh token stays on the box
(`spotify.refresh`). **Playback in Navi itself** (owner 2026-11-25: „Navi direkt der Audioplayer, Spotify eines der
Backends“): Spotify gives third-party apps no audio; its Web Playback SDK is the one official way for an app to be a
player. `WebPlayerService` runs it in a hidden system WebView in its own process `:spotify` (Chromium's start blocked
Navi's UI thread: the Musik page lagged; the process's end gives all its memory back), bound by `WebPlayer` with
Messengers (tokens from the plugin on request, the SDK's events back). Widevine needs a full engine; the box's WebView
adds nothing to the APK. The Connect device „Navi“ is started when the Musik page opens (`warmUp`) or something plays, ready ≈ 4 s,
ended 10 min after the last playback (while it plays the idle stop looks again 10 min later; a player process that
died counts from then); a player whose SDK reported an error (`*_error`) or lost its device („not ready“) is started
anew at the next `start()` instead of sending every play to the box's app while it stays bound. Each service of its
own process (`WebPlayerService`, `TailnetService`) ends the process 300 ms after its last instance is destroyed: a quick
bind again lives on. The SDK's state reaches Navi only when it changes. Measured on the box: ≈ 87 MB
PSS in all (Navi +26, renderer 51, WebView service 10; the Spotify app: 143 MB), ≈ 28 % of one core while it plays.
Needs the login's `streaming`, `user-read-email`, `user-read-private` (logins before 2026-11-25 lack them: the box
app plays until the next login). Tool `music_web_player` (start, stop, status). Long-term test still open.
Fallback, and for logins without the scope: the box's Spotify app (`com.spotify.tv.android`), found among the Connect devices by
the remembered id (`plugins.spotify.boxDevice`), else as the TV device carrying the box's Android name (Einstellungen
→ Gerätename, „TV-Box 1“: the app registers under it, also with a new id after a sign-in or an update) or the
remembered `boxDeviceName` (owner 2026-11-25: the app ran as „TV-Box 1“, Navi had no id, opened the app and gave up
after 20 s). Not registered: woken in the background (its media service; Spotify refuses the bind on the box), else
brought to the front until it registers (≤ 20 s), then back to Navi. Any other Connect device (Sonos …) via the device
chip on the Musik page.

**Login lifetime.** Since 2026-07-20 a refresh token lives six months from the login; renewing the access token does
not extend it. Navi stores the login time (`plugins.spotify.loginAt`), `loginExpires()` reports the end (for Navi's
reminder) and the phone page shows „Die Anmeldung gilt bis …“; when Spotify answers `400 invalid_grant`, the secret is deleted, calls fail with core's `AuthExpired` („Spotify-Anmeldung abgelaufen“) and `status()` says „Anmeldung abgelaufen“ until the next login (a 401 even with a fresh access token does the same, the refresh token stays).
The granted scopes are kept in `plugins.spotify.scopes` (from every token answer), the user id in `userId`.
A login whose account differs from the stored `userId` (or cannot be told: `/me` failed) drops everything of the old
account: `user`, `userId`, `boxDevice`/`boxDeviceName` and the in-memory caches (album tracks, track-list marks,
artist cursors, hidden playlists, counts). A new login with the same account keeps them.

**What the Musik page gets** (`features` = Alben, Interpreten, Playlists, Warteschlange, Spulen, Zufall; no Radio). Only
endpoints a Development Mode app may use in Nov 2026 (list below); one request per call where Spotify allows it.

| Method | Endpoint(s) | Notes |
|---|---|---|
| `albums(start, limit)` | `GET /me/albums` (≤ 50 per page) | Each saved album comes with its first 50 tracks (no lighter request exists); Navi keeps them (64 albums, LRU), so opening a saved album asks nothing. Detail „2021 · 12 Titel“. |
| `artists(start, limit)` | `GET /me/following?type=artist` (cursor `after`, ≤ 50) | Needs scope `user-follow-read`, new in Nov 2026: **sign in again once** (the phone page says so). Until then, and when the person follows nobody, the most played artists stand in (`GET /me/top/artists?time_range=medium_term`). |
| `playlists(start, limit)` | `GET /me/playlists` (≤ 50) | Own and followed. Subtitle „N Titel“ when Spotify tells (own ones), else „Playlist“; detail the owner. Someone else's playlist has `tracksHidden` (owner ≠ `plugins.spotify.userId`, not collaborative; also in search hits): its page offers only „play“. |
| `tracks(album, start, limit)` | `GET /albums/{id}/tracks?market=from_token` (≤ 50 per request) | Only when the album was not among the saved ones; a whole album read from start 0 is kept like the saved ones. |
| `tracks(playlist, start, limit)` | `GET /playlists/{id}/items?market=from_token&fields=…` (≤ 50 per request) | **Own and collaborative playlists only** (Feb 2026): for others Spotify answers 403. Navi does not ask for `tracksHidden` ones; an unknown one that answers 403 is remembered. The playlist still plays as a whole. |
| `tracks(container)` | as above | The first page (50 tracks, one request). |
| `artist(item)` | `GET /artists/{id}/albums?include_groups=album,single&limit=10`, `GET /search?type=track&limit=10&q=artist:"Name"` | Top tracks were removed (Feb 2026): the search hits whose artists include this one stand in. No related artists (closed Nov 2024). A track or album as input opens its first artist: `artistUri` → one `GET /artists/{id}` (name, picture); items without it ask `GET /tracks/{id}` or `/albums/{id}` first. |
| `queue()` | `GET /me/player/queue` | Up to ≈ 20 tracks, the person's own queue first; episodes left out. Each gets the playing album/playlist as context (from the last `nowPlaying()`); a queued track that is not in it plays alone (`play` retries with `uris` after 400/404). |
| `seek(ms)` | `PUT /me/player/seek?position_ms=` | Premium (as all playback). |
| `shuffle(on)` | `PUT /me/player/shuffle?state=` | On the active device; `nowPlaying().shuffle` tells the state. |
| `nowPlaying()` | `GET /me/player` | With `trackUri`, `contextUri` (album, playlist, artist …), `album`, `largeImageUrl` (640 px cover) and `shuffle` (`shuffle_state`, null when missing). |
| `count(kind)` | the `total` of the pages above | ALBUM, PLAYLIST, ARTIST: the total of the last page `albums`/`playlists`/`artists` read (no request; also the playlists shelf). Unknown or older than 10 min: one request for a single entry (`limit=1`). ARTIST counts what `artists` shows: the followed total (cursor page), or the most played when none are followed or the permission is missing. -1 for other kinds and on any error. |
| `search(q)` | `GET /search?type=track,playlist,album,artist&limit=5` | Limit max 10 since Feb 2026. Order: playlists, albums, tracks, artists (the `music_play` tool plays the first). |
| `recentContexts(limit)` | `GET /me/player/recently-played?limit=50`, then `GET /playlists/{id}` / `GET /artists/{id}` (`GET /albums/{id}` only when the track carries no album) | Für dich's „Zuletzt gehört“: each container once, newest first (a track without one counts as its album); one that cannot be read is left out; the lookups are kept (64, LRU). Subtitles „Album · Künstler“, „Playlist · 32 Titel“, „Interpret“. |
| `topArtists(limit)` | `GET /me/top/artists?time_range=medium_term` | „Deine Top-Künstler“. |
| `lastPlayed()` | `GET /me/player/recently-played?limit=1`, `GET /me/player` | The hero when nothing plays: the container, the track, `played_at`, and where it stopped when the player still holds that track paused (else 0). `resume()` plays the container at the track and position (`PUT /me/player/play` with `offset` and `position_ms`; an artist from its start). |
| `shareLink(uri)` | — | `spotify:<type>:<id>` → `https://open.spotify.com/<type>/<id>` (album, playlist, artist, track, episode, show; `spotify:user:…:playlist:…` too): a Sonos plays these through its own Spotify account (Home Assistant's `play_media`). |
| `stations()` | — | No legitimate radio API (recommendations, Spotify's mixes and editorial playlists closed for new apps since 2024-11-27), so STATIONS is not in `features` and the UI hides the tab. |

Track lists leave out local files, podcast episodes, vanished tracks and tracks not playable in the account's country
(`market=from_token` → `is_playable`). `start` counts the tracks Navi returned, not Spotify's entries: the plugin keeps,
per list, where each page ended in Spotify's offsets (32 lists), so the next page continues there without gaps or
doubles; a start it never reached is walked to from the nearest known one, and start 0 forgets them (the playlist may
have changed). A track of an album/playlist plays with that context and an offset, so playback continues there; albums,
playlists and artists play as a whole. Every item carries `largeImageUrl` (the 640 px image, null when Spotify sends
only one) and tracks and albums `artistUri` (their first artist).

**Efficiency and errors.** Access token cached for its hour; no polling in the plugin (the launcher decides when to
ask). `fields` on playlist items keeps those pages to what a track row needs; the other endpoints take no `fields`.
403/404 of a library read (removed endpoints answer like that) → empty list, other errors are thrown. 401 → the token
is renewed once. 429: a `Retry-After` of up to 2 s is waited out once; a longer one (or none: 30 s; Development Mode's
quota answer `QUOTA_EXCEEDED` since 2026-07, counted per developer account) makes every call fail at once without a
request until it is over. `Transport.kt` is the tests' seam: a thin adapter over core's `Http` (`Retry-After` from
`Http.Response.headers`). Ids from uris must be letters, digits, `-` or `_` before they go into a path.

**Development Mode endpoints in Nov 2026** (Spotify's "Endpoints still available" list, Feb 2026 changelog):
library `GET /me/playlists`, `/me/following`, `/me/albums`, `/me/tracks`, `/me/shows`, `/me/episodes`,
`/me/audiobooks`, `PUT/DELETE /me/library`, `GET /me/library/contains`, `PUT /playlists/{id}`, `POST /me/playlists`;
metadata `GET /albums/{id}`, `/albums/{id}/tracks`, `/artists/{id}`, `/artists/{id}/albums`, `/tracks/{id}`,
`/episodes/{id}`, `/shows/{id}`, `/shows/{id}/episodes`, `/audiobooks/{id}`, `/audiobooks/{id}/chapters`,
`/chapters/{id}`, `/search`; user `GET /me`; personalisation `GET /me/top/{type}`; player `GET /me/player`,
`/me/player/devices`, `/me/player/currently-playing`, `/me/player/recently-played`, `/me/player/queue`, `PUT
/me/player`, `/me/player/play`, `/pause`, `/seek`, `/repeat`, `/volume`, `/shuffle`, `POST /me/player/next`,
`/previous`, `/queue`; playlists `GET /playlists/{id}`, `GET/POST/PUT/DELETE /playlists/{id}/items`, `GET/PUT
/playlists/{id}/images`.
**Removed or closed:** Feb 2026 — `GET /artists/{id}/top-tracks`, `/browse/new-releases`, `/browse/categories(/{id})`,
`/markets`, `/users/{id}`, `/users/{id}/playlists`, every batch read (`GET /tracks`, `/albums`, `/artists` …), the
per-type save/follow/contains endpoints (→ `/me/library`), `…/playlists/{id}/tracks` (→ `/items`, readable only for own
and collaborative playlists); fields `popularity`, `followers`, `label`, `available_markets`, `linked_from`, user
`country`/`email`/`product`; playlist `tracks` → `items`, `tracks.items[].track` → `items.items[].item`. Nov 2024 —
related artists, recommendations, audio features/analysis, featured and category playlists, 30 s previews,
Spotify's algorithmic and editorial playlists. Other limits: `/artists/{id}/albums` 10 per request, `/search` 10.
Sources: [Feb 2026 changelog](https://developer.spotify.com/documentation/web-api/references/changes/february-2026),
[migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide),
[March](https://developer.spotify.com/documentation/web-api/references/changes/march-2026) (`external_ids` back),
[May](https://developer.spotify.com/documentation/web-api/references/changes/may-2026) (`account_id`),
[July 2026](https://developer.spotify.com/documentation/web-api/references/changes/july-2026) (quota per developer,
429 `QUOTA_EXCEEDED`), [Nov 2024](https://developer.spotify.com/blog/2024-11-27-changes-to-the-web-api),
[refresh token expiry](https://developer.spotify.com/blog/2026-06-18-refresh-token-expiration),
[rate limits](https://developer.spotify.com/documentation/web-api/concepts/rate-limits); research on Connect devices
and librespot: `docs/research/spotify-connect-2026-11.md`.

**Tests:** `./gradlew :plugins:spotify:testReleaseUnitTest` (JVM, JUnit 4 and Android's own org.json, the AOSP copy
`com.vaadin.external.google:android-json`, as test-only dependencies; fixtures with invented values in the shape of
today's answers under `plugins/spotify/src/test/resources/spotify/`). They cover parsing, paging (offset and cursor),
the feature set, 401 → renewal, expired and refused logins, JSON null fields, invalid ids, 403/404 → empty, 429.
No test talks to Spotify; real tokens exist only on the box.

## Live TV (Swisscom TV / Wingo)

`plugins/swisscomtv` (`LiveTv`) drives the box's own Swisscom UI app (`com.swisscom.aot.ui`, 10.0.21 on
2026-11-21). Ansehen gets a "Live-TV" section, a classic TV guide (`ui/GuideView`): channels as rows with logo and
number in a fixed column, a half-hour ruler, broadcasts as blocks as wide as they last (2 h visible), the running ones
lighter with their progress, a "now" line. Holes of 10 min or more in a channel's data become empty slots ("Keine
Programminfo"), so rows are continuous. Up/Down change the channel and keep the time position (the block there or the
nearest one; they never move the time by more than the visible width), Left/Right the broadcast; OK on a running one
plays the channel, on a later one the fairy says when it starts. Hours: from half an hour before now, 3.5 h at first,
more when the focus nears the end, at most 6 h (`LiveTv.guide()`).

OK starts the channel. The Live-TV app tile, `navi_launch_app` for that app and the Menu key's long press ("live")
resume live TV (`/tv/live`) through the plugin, else they open the app as before. The guide data is asked only while
Ansehen is visible, at most every 5 min.

**GuideView performance** (measured on the box, 2026-11-22): one view group with two layers, no view per broadcast.
`grid` draws only the visible rows and blocks (flat translucent fills that batch; titles ellipsized once per block
and width bucket) and is redrawn only on scroll, data or the minute; `ring` (one row high, full width, moved with
translationY) draws the focus (a lighter fill and the design's rim), so a focus move without scrolling damages one or
two row strips. Scrolling jumps (half-hour steps horizontally, pages of rows vertically): a full redraw of the guide
costs ≈ 15 ms of GPU on this box, so the 9 frames of an animated scroll dropped frames (p90 21.5 ms); with jumps, 21
D-pad moves incl. scrolls: 0 janky frames, p50 9 ms, p90 10 ms, p99 15 ms (gfxinfo, 642 frames).

- **Switching:** the app's companion intent, the same one Swisscom's remote apps use:
  `Intent("com.swisscom.tv.action.COMPANION_PATH")`, component `…/.app.activities.MainActivity`, any `content://`
  data URI, extra `companionPath`. Paths (config `paths`, overridable): `channel` `/tv/start/channel/{id}`, `number`
  `/channel/position/{n}`, `live` `/tv/live`, `guide` `/tvguide`, `next`/`previous` `/channel/zapp/next|previous`,
  `recordings`, `home`. Before sending, the TV is put on the box (`PluginHost.showBox()` → `TvRouting`).
- **Cold app:** the box kills the Swisscom UI in the background often (4 restarts in one hour on 2026-11-21). A cold
  app drops the intent (`W ui.MainActivity: Not yet ready to handle intents`) and only finishes its start-up while its
  activity is in front (`I ui.ApplicationModel: setReady(true)`, ≈ 1 s once in front). With the box shell the plugin
  reads just these two log tags since the send (`logcat -d -T <epoch> -s …`, one shell call that prints a dot per
  poll), and after a drop waits for `setReady(true)` + 1.5 s and sends once more. Without the shell it resends once
  after 8 s when the app may have been cold (first send, or none for 10 min). Measured on the box (2026-11-22):
  warm ≈ 0.3 s from the send to the player's `StartLiveTvCommand`; cold (process killed) ≈ 3.4 s: dropped after 0.9 s,
  `setReady(true)` 0.6 s later, resend after the settle, tuned once; `/tv/live` ≈ 0.2 s.
- **Channels:** config `plugins.swisscomtv.channels` = `[{id, number, name}]`; without it Navi's preset (20
  channels, numbers and ids checked against the public lineup). Phone page: add ("29 VOX" looks the id up in the
  public lineup, or "29 651 VOX"), remove, back to the preset, guide on/off (`epg`).
- **Never** bind `com.swisscom.*` services (OperatorAuthService hands out the Swisscom session token) and never read
  Swisscom's private databases or its PropertyContentProvider.

**Public guide (no login), researched 2026-11-21:** the JSON backend of the blue TV web guide (tv.blue.ch),
`https://services.sg101.prd.sctv.ch` (config `epgBase`); also used by iptv-org/epg (`sites/tv.blue.ch`), easyepg-lite,
Init7.Epg. Undocumented, so the plugin fails softly.

| What | Request | Notes |
|---|---|---|
| broadcasts | `GET /catalog/tv/channels/list/(ids=399,401,…;start=<yyyyMMddHHmm UTC>;end=…;level=minimal)` | one request for 20 channels and the window (incl. the running broadcast): ≈ 14 KB gzip for 3 h (83 KB raw; `level=normal` is 10×). Title `Content.Description.Title`, episode `Content.Description.Subtitle`, still `Content.Nodes.Items[]` with `Kind` Image and `Role` Stage (else Landscape): `<base>/content/images/<ContentPath>_W1920.jpg` (1920 × 1080 JPEG ≈ 200 KB, public; only width W1920 is served, as checked 2026-12-05; Live TV's stages show it), times `Availabilities[0].AvailabilityStart/End` (ISO UTC). Channels come back sorted by id string. `Cache-Control: max-age=300`. Navi caches whole hours per channel and asks only for missing or stale ones (current/future hours older than 5 min); requests run outside the cache's lock, an hour another caller is fetching is waited for, not asked twice; ≈ 7 h kept around the last window (and around every window still being answered, so a concurrent ask never drops hours another just fetched) plus, always, the hours around now |
| lineup | `GET /portfolio/tv/channels` with `Accept-Language: de` | 1152 channels (≈ 290 KB gzip): `Identifier`, `Title`, `Position`, `Positions[]`, `Visibility`, `State`. `de`/`en` = German-Swiss numbers, `fr` = Romandie. Whether a channel is in a package needs a login, so the shown set stays the box owner's list |
| logo | `GET /content/images/tv/channel/<id>_image_7_W176.png` | 176×92 colour PNG on transparent, `max-age=43200`; also `_image_5_w90.png`, `_w300.webp`; fixed sizes only |

The ids are the box's ids (all 20 preset channels: same id and number). Navi asks the guide only while Ansehen is
visible, at most every 5 minutes (and per channel only when its known broadcasts are over), never in the background;
the lineup at most once a day and only for a lookup by name. Swisscom's legal notice allows personal use only: nothing
from it goes into the repo. `/portfolio/tv/lineups` and streaming need a login and are not used.

**Logos on the box:** the Swisscom TV library's file provider
(`content://swisscom.android.tv.library.standalone.fileprovider/channel-icons/tv/<dir>/<file>`, permission
`swisscom.android.tv.permission.READ_CONTENT`, protection level normal) is readable by Navi (declared and granted;
`Images` loads `content://` URIs), but it maps to `/timeshift/conf/channel-icons/tv/…`, whose folder name comes from a
server-side property and whose files come from a ZIP the library downloads with the Swisscom session. Neither
`image_7_png_W176/<id>_image_7_W176.png` nor `…/<id>.png` exists (FileNotFound, 2026-11-21), so the default is the
public logo; a known local path can be set as a template in `logo` (`{id}`, `{type}`, `{size}`).

## Home Assistant

As the dedicated user "Navi TV" (non-admin, local only, group `system-users`; `tools/ha_provision.py`). Settings
`plugins.homeassistant.url` (no default since 2026-11-27: the household enters its own; until then „Nicht
eingerichtet“; `plugins.jellyfin.url` and `plugins.samsungtv.host` likewise), `wsCertSha256` (only for an https
address whose certificate the system does not trust: the socket checks the chain and the name against the system's
trust store first, like REST (`Tls.handshake`), so a public certificate (Let's Encrypt, Nabu Casa) and its renewals
just work and an old pin is cleared; only a self-signed one is pinned on first use, and a changed one stops the
socket, states then come over REST, until the value is cleared). Secret `homeassistant.token`. A refused token
(the socket's `auth_invalid`, a REST 401 on a read) makes `status()` „Anmeldung abgelaufen“ until a new token is
entered. HA also answers 401 when the token is fine but the non-admin user may not run an action (an entity
outside its permissions, an admin-only service:
`Unauthorized` → HTTP 401 in HA's request handler). So a 401 on an action asks `GET /api/` once: accepted there, the
action fails with its own error („Home Assistant erlaubt Navi … nicht“) and the login stays valid; refused there too,
the login is marked expired.

**One WebSocket for everything that reads** (`HaSocket`, `/api/websocket`, its own background thread "navi-ha"):
opened on demand, authenticated with the token; after the last `watch` handle closes it lingers 3 s (the view stack
hides and shows pages on every push and pop, and the next page reuses it), after one-shot reads 30 s (a page that
polls); then the socket thread closes it and nothing runs. That thread alone decides to close, together with marking
the socket gone, so a watch opened at that moment reconnects at once; closing on its own is no failed attempt (no
backoff, `states()` does not fall back to REST meanwhile). Reconnect after a real failure with backoff 1 s … 60 s (a
newly opened page retries at once) and every open watch subscribes again with fresh states: an entity deleted while
the socket was gone is pushed as unavailable. A subscription posted while its watch closed is unsubscribed. Quiet
for 50 s → `ping`; no `pong` within 15 s → new connection (Home Assistant itself pings every 55 s). A read timeout
only ends a wait between messages: once a frame has begun, core's `WebSocket` waits up to 15 s for its rest and
otherwise drops the connection (half a frame would leave the stream out of step). A refused token is not retried until
it changes (Home Assistant bans addresses after failed logins). Command ids increase per connection, as Home Assistant
requires.
- **`watch(ids, onChange)`**: `subscribe_entities` with `entity_ids` (invalid ids are dropped first: one would make
  Home Assistant refuse the whole subscription). The first event holds the full compact states
  (`{"a": {id: {"s", "a", "c", "lc"}}}`), then diffs follow (`{"c": {id: {"+": {"s", "a": {…}}, "-": {"a": [names]}}}}`,
  `{"r": [ids]}`; `HaDiff`). `onChange` runs on the socket thread and only when what the launcher shows changed
  (a diff of `last_updated` or the context alone is dropped). Light groups (an `entity_id` attribute) get a second
  subscription for their members, so the group shows "3 an"; it is pushed once both have arrived.
- **`states(ids)`**: from open watches without network; else one short `subscribe_entities` + `unsubscribe_events`
  on the shared socket; `GET /api/states/<id>` per entity only as a fallback when the socket cannot connect.
- **`rooms()`**: `config/area_registry/list`, `config/floor_registry/list` (optional, Home Assistant 2024.4+),
  `config/device_registry/list` and `config/entity_registry/list_for_display` sent together (≈ 235 KB for 170
  devices and 750 entities; parsed once, cached 10 min; `HaRegistry`). An entity's room is its own area, else its
  device's. Left out: hidden entities (`hb`), entity categories config and diagnostic (`ec`); disabled ones are not
  listed by Home Assistant. Rooms: floors in Home Assistant's floor order, each with its areas in the area order
  (both reorderable in Home Assistant), areas without a floor last; rooms with nothing to show are left out. A room
  lists lights, covers, climate, fans, media players, switches and input booleans in that order, each by name.
- **`scenes(roomId)`**: scenes and scripts are not in `Room.entityIds`. With a known room: the room's (names without
  the room in front: "Stube Entspannen" → "Entspannen"), then those without a room; without one: all, in the rooms'
  order. Unavailable ones are left out. Each `EntityInfo` carries `roomId` (the scene's area, null = the whole home)
  and `members` (a scene's `entity_id` attribute: Home Assistant's own scenes list what they set, integration scenes
  such as Hue's do not, scripts never). `entities()` (settings picker) fills `members` from the same states and
  `roomId` only when the registry is already loaded (no extra request).
- **`kind`** (`HaStates.kind`) from the domain: light; cover; climate, water_heater; fan; media_player; switch,
  input_boolean, group, humidifier, siren → SWITCH; sensor, binary_sensor → SENSOR; weather; scene; script; button,
  input_button → BUTTON; anything else OTHER. `Room.kinds` and `EntityInfo.kind` use the same mapping.
- **`runScene(action, target)`** and **`sceneProblem(action, entity)`** (one rule, `HaServices.scene`): a scene
  activates only a scene-like entity in its natural way, because API clients may write `home.scenes`. The entity's
  domain is scene, script, automation, button, input_button, input_boolean, light or switch; `action` "" is the natural
  service (scene/script `turn_on`, automation `trigger`, button/input_button `press`, input_boolean/light/switch
  `toggle`; what the phone page stores for a newly chosen scene), else `<the entity's domain>.<service>` of scene
  {turn_on}, script {turn_on}, automation {trigger}, button/input_button {press}, input_boolean/light/switch {turn_on,
  turn_off, toggle}, sent with `entity_id`. Anything else (`lock.unlock`, `homeassistant.restart`, no entity) fails
  before a request („… ist keine Szene, die Navi auslösen darf“); `sceneProblem` gives the English reason the
  launcher's `PATCH /config` answers with (`'<action>' is not a scene action for '<entity>'`).
- **`EntityState`** (`HaStates`): `name` = `friendly_name` without the room's name in front (the plugin reads the
  registries once by itself when no one asked `rooms()` yet: `states()` and `watch()` on a worker thread; a failure
  leaves names whole and is not retried for 10 min);
  `level` = brightness % (0 while a dimmable light is off), `current_position`, fan `percentage`, volume %; climate
  `target` (`temperature`), `current`, `min`/`max`, `step` (`target_temp_step`, else 0.5 °C / 1 °F), `unit` (from
  `get_config`, asked once); `detail` = Warmweiss < 3500 K ≤ Neutralweiss < 5000 K ≤ Kaltweiss, Farbig (light), Position
  (cover with a position), the HVAC mode (climate), the title (media player); scenes and scripts count as available
  while their state is "unknown" (never run).

| Domain | `controls` (supported_features) | `turn(on)` | `setLevel(%)` | `setTarget` |
|---|---|---|---|---|
| light | TOGGLE; LEVEL with a colour mode other than `onoff` | `light.turn_on`/`turn_off` | `light.turn_on` `brightness_pct` (0 = off) | — |
| cover | TOGGLE with OPEN/CLOSE (1, 2); LEVEL with SET_POSITION (4) | `cover.open_cover`/`close_cover` | `cover.set_cover_position` `position` | — |
| climate | TOGGLE with TURN_ON/OFF (256, 128) or an `off` mode; TARGET with TARGET_TEMPERATURE (1) | `climate.turn_on`/`turn_off`, without that support `set_hvac_mode` (`off`, else heat_cool/heat/cool/auto) | — | `climate.set_temperature` `temperature` |
| fan | TOGGLE; LEVEL with SET_SPEED (1) | `fan.turn_on`/`turn_off` | `fan.set_percentage` `percentage` (0 = off) | — |
| media_player | TOGGLE with TURN_ON/OFF (128, 256); LEVEL with VOLUME_SET (4) | `media_player.turn_on`/`turn_off` | `media_player.volume_set` `volume_level` | — |
| switch, input_boolean | TOGGLE | `turn_on`/`turn_off` | — | — |
| scene, script, button | ACTIVATE | `scene.turn_on`, `script.turn_on`/`turn_off`, `button.press` | — | — |

**Actions are single REST calls** (`POST /api/services/<domain>/<service>` with `entity_id`, `HaServices`); a service
name that is not `<domain>.<service>` (lower case, digits, `_`; e.g. from `home.scenes`) fails before a request.

**Speakers** (owner 2026-11-29, Musik's Audioausgabe, hero and Gäste; `HaStates.speakers`): the registries' media
players by their integration (`list_for_display`'s `pl`; hidden ones count): the **Sonos** players (`sonos`: they play
a Spotify share link through the Sonos' own Spotify account), named as their **device** (`name_by_user`, else `name`:
the Sonos room, the name Spotify shows — not the entity's friendly name), in the home's room order; then the home's
**media player groups** (`group`) whose members (`entity_id`) are all Sonos, named as the group (`friendly_name`). TVs,
voice satellites (ESPHome), Apple TV/HomePod and every other player are none. Their states come through the same
`subscribe_entities`: `EntityState.media` from `media_title`, `media_artist`, `media_album_name`, `entity_picture` (Home
Assistant's proxy path with its own access token, made absolute), `media_position` at `media_position_updated_at`,
`media_duration`, `group_members` (Sonos: the leader first); the volume is `level`. Actions: `media_player.play_media`
(`media_content_id` the share link, `media_content_type` `music`, `enqueue` `replace`; on a group: `media_player.join`
of its members to its first one, then `play_media` there), `media_play_pause` / `media_play` / `media_pause` /
`media_next_track` / `media_previous_track` (a group's on its first member), `media_player.join` (`group_members`),
`media_player.unjoin`, the volume `volume_set`. Not checked against the owner's Home Assistant yet (a read-only check
of the registries is open, docs/device-checks.md); no sound was made on a real speaker while building it.

**Non-admin:** checked in Home Assistant's source (dev branch, 2026-11): the four `config/*_registry/list` commands
carry no `require_admin` (homeassistant/components/config/area_registry.py, floor_registry.py, device_registry.py,
entity_registry.py; only create, update, delete and reorder do); `subscribe_entities`, `unsubscribe_events`,
`get_config` and `ping` (components/websocket_api/commands.py) neither; `subscribe_entities` sends only entities the
user may read, and `system-users` may read and control all (`USER_POLICY = {"entities": True}`,
auth/permissions/system_policies.py). REST: `GET /api/states/<id>` checks the read permission, `POST
/api/services/…` the entity's control permission (components/api/__init__.py). Admin-only and therefore not used:
`/api/template`, `/api/stream`, `POST /api/events/<type>`, `config/entity_registry/update`. The live check (2026-11-24, Home Assistant 2026.11.2,
shapes and counts only) ran with an admin token, so it confirms the shapes but not the non-admin path: 9
areas, 0 floors, 168 devices, 745 displayable entities → 9 rooms with 51 devices, 88 scenes and scripts (42 in a
room); all 753 states mapped without error.

**Discovery** (`Discoverable`, `HaDiscovery.kt`): mDNS `_home-assistant._tcp` through Android's `NsdManager`
(`discoverServices`, then `resolveService` one at a time — Android 12/13 refuse a second resolve while one runs —
each at most 2 s, all within the timeout; discovery stopped in `finally`). The TXT records name it: `location_name`
(else the service name, DNS-SD escapes undone), the address `internal_url`, else `base_url`, else
`http://<resolved IPv4>:<port>`; a `.local` host in those URLs becomes the resolved address (Android 12 resolves no
mDNS names); one per `uuid`. A Wi-Fi multicast lock is held meanwhile where `CHANGE_WIFI_MULTICAST_STATE` is granted.
`useFound` stores `url` like the phone page's field; another server drops the token and `wsCertSha256`.

**Tests:** `./gradlew :plugins:homeassistant:testReleaseUnitTest` — JVM tests with synthetic fixtures in the shape of
Home Assistant's answers (`src/test/resources/ha`, invented names; Android's own org.json, the AOSP copy, replaces
android.jar's stubs):
registries → rooms, attributes → `EntityState` per domain, the `subscribe_entities` diffs, service bodies, and the
socket against a scripted fake Home Assistant (auth, subscriptions, diffs, light group members, reconnect, ping,
linger and reuse, closing races, deleted entities, refused token), and core's `WebSocket` frames against a local
server (`WebSocketFrameTest`: timeouts between and inside frames, fragments, ping).

## Consoles (PlayStation, Nintendo)

Unofficial APIs of the platforms' own apps, read-only, no third-party servers (owner decision 2026-11-21 after
research: Xbox would be official OAuth but there is no Xbox; Switch live presence needs a third-party "f" server and
is left out). Said wherever a person meets them (owner 2026-11-28; the same words in the Tizen app): the plugins'
descriptions, the TV setup's hint and the first line of their phone page sections (`psn.unofficial`,
`nintendo.unofficial`): they use the PlayStation App's and the Nintendo Store app's own sign-in, not a public
interface, may stop working at any time, and Navi is not affiliated with Sony or Nintendo.
- **PlayStation:** NPSSO from playstation.com (private window, then `ca.account.sony.com/api/v1/ssocookie`) into the
  phone setup page; the box exchanges it for tokens (refresh ≈ 2 months, not extended by use; then a new NPSSO).
  Only a refusal renews: a 400/401 from Sony's token endpoint makes the kept NPSSO fetch a new refresh token (the old
  one is dropped once that worked); a network error keeps everything. A refused NPSSO → „Anmeldung abgelaufen“.
  The login's end is the NPSSO's (Sony's `expires_in` from `ssocookie`, ≈ 60 days from its creation), not the refresh
  token's 10 days, as long as the NPSSO is kept (owner 2026-11-25: Navi showed „läuft in 9 Tagen ab“ because the
  NPSSO's date had never arrived; it is now asked with the next data request while unknown, logged as
  `ssocookie: HTTP …, expires_in …`).
  Data: played PS4/PS5 titles with cover, last played, play time; PS5 presence. Sony's ToS forbid unauthorised
  software; keep requests low.
- **Nintendo:** phone setup page, section Nintendo: „Bei Nintendo anmelden“, long press „Diese Person auswählen“,
  copy the link, paste it. Session token ≈ 2 years (refused: deleted, „Anmeldung abgelaufen“ until the next login).
  Data: Switch play history (up to a day late) from
  `app-api.znej.nintendo.com/api/v2.0/users/me/play_histories` (the 2025 host `mypage-api.entry.nintendo.co.jp` no
  longer resolves). User-Agent (`plugins.nintendo.userAgent`) and `gentry-locale` (`plugins.nintendo.locale`, default
  `de-DE`) are configurable.
- `sourceIds` maps an account to `sources[].id` (`plugins.psn.source`, default `ps5`; `plugins.nintendo.source`,
  default `switch`): a "Zuletzt gespielt" card switches the TV to that console.

## External sources

Config `sources[]` (was `consoles[]` before config v6): devices on TV inputs with a `category` (`console`, `player`,
`other`, `live`). Spielen shows `console`; the other categories are for later UI use (e.g. players on Ansehen). `live`
(„Live-TV“, owner 2026-11-27, parity with the Tizen app): a live TV receiver on an input, an ordinary source the TV
switches to like a player (Navi's own Live-TV on the box comes from the Swisscom plugin). The wizard step "Externe
Quellen" detects each input (`SourceControl.current()` while the user switches), changes the category, shows/hides
sources and adds new ones from presets. `wake` names a Home device that wakes the source before the TV switches (the
Switch 2: an ESP32 waker in Home Assistant, as no TV or CEC command reaches it; docs/api.md → Routing).

Every plugin also has `id`, `name`, `description`, `status()` (a `PluginStatus`: `ready`, `text` the whole line for
Einstellungen → Dienste, and for a state that is not ready `short`, the state alone for a list row such as Profil's,
core's `plugin.short.*` words „Nicht eingerichtet“, „Nicht verbunden“, „Nicht angemeldet“, „Anmeldung abgelaufen“,
„Nicht gekoppelt“, „App fehlt“ where they fit; null when `text` is short already), optional `setup()` (a UI-free `SetupFlow` that the
launcher renders: status text, a big code, hints, a text prompt, choice buttons), optional `fields` (simple text
settings), optional `phoneSteps()`/`phoneInput()` (the plugin's section on the phone setup page and for the MCP tools
`navi_setup_list`/`navi_setup_input`: `PhoneStep.Text`, `Link`, `Copy`, `Input`, `Done`; the default turns `fields`
into inputs; a plugin's TV `setup()` should only show `host.phoneSetupUrl(id)` as a QR code and wait for its status) and optional `tools()` (extra MCP/REST tools). Through `PluginHost` a
plugin gets its settings, secrets and, once allowed, the box shell (`shell()`, e.g. for HDMI-CEC). `PluginHost`
(core `PluginHost.kt`) is the union of narrow parts: `PluginSettings` (`settings`, `save`, `editSettings`),
`SecretStore` (`secret`, `setSecret`), `DeviceAccess` (`context`, `shellReady`, `shell`, `launchInBackground`,
`returnToNavi`, `showBox`), `PhoneLink` (`baseUrl`, `phoneSetupUrl`) and `LibraryBroker` (`libraryAccount`,
`approveLibraryLogin`); `init()` gets the whole host, a helper class of a plugin takes only the part it uses.

Rules:
- Methods that do I/O are blocking and are only called on worker threads (`Bg.io`). `status()` and `init()` must be
  cheap: no network, and no binder call either (the UI asks `status()` on the main thread): a system answer a status
  needs is asked on a worker and kept (`SwisscomTvPlugin.appInstalled`: at `init()`, then again on a worker when a
  minute old).
- Settings live in config `plugins.<id>` (`host.settings(id)`, then `host.save()`). Single reads and writes are safe
  from any thread (the launcher guards every object of the config with one lock, also while `save()` serialises);
  several writes that belong together, or a check followed by a write, go through `host.editSettings(id) { … }`
  (one step, then saved). Arrays are replaced as a whole, never changed in place.
- An access token is renewed through core `Renewal` (Spotify, PlayStation, Nintendo): one renewal shared by every
  caller while it runs, its failure too, so an unreachable service costs one time limit, not one per waiting caller.
  What a call only reports along (PlayStation's NPSSO date) is asked alongside it, never before it.
- Secrets are named `<id>.<name>` and declared in `secretNames`; they are write-only from outside.
- No Android UI in plugins. User interaction goes through `SetupFlow`/`SetupUi`.
- No third-party dependencies unless they are small and worth it; `core/net` has `Http`, `WebSocket`, `Tls`
  (`PinningTrustManager`, `sha256Hex`: trust on first use for LAN devices; `handshake`: the system's trust first, the
  pin only for a certificate it does not trust), `Json` (`str` = null for missing, JSON
  null and ""; `strings`, `objects`, `forEachObject`: Android's `optString` turns JSON null into "null"), `OAuth`
  (PKCE, form bodies) and `Auth`. `Http` reads every body to the end and then calls `disconnect()`: on Android that
  keeps the pooled keep-alive connection (measured 2026-11-24 on the Android TV 12 emulator against a local keep-alive
  server: 5 requests = 1 TCP connection for 200, chunked, 204, 401/404, POST and Spotify's `UrlTransport` GET/204/PUT
  alike). Its response has the headers; `maxBytes` (16 MiB by default) refuses larger bodies early, `deadlineMs`
  (5 × the read timeout) bounds the whole exchange, `followRedirects = false` returns a 3xx with its `Location`.
  `WebSocket.readText`'s timeout bounds only the wait for a message to begin (see Home Assistant). Sockets are closed
  on every failed connect or handshake.
- A refused login is `AuthExpired` (an `IOException`; `Http.requireOk` throws it on 401). A plugin keeps a
  `LoginState` and its `status()` says „Anmeldung abgelaufen“ (not ready, the usual setup route) while the stored
  token is the refused one; a new token or a successful call clears it.
- Ids and names that go into a request path are checked at the plugin boundary (`IllegalArgumentException`, no
  request): Jellyfin ids, Spotify ids, Home Assistant services.
- Status texts are for people on the TV: user words, no file names or tokens („Nicht eingerichtet · am Handy
  einrichten“, „Nicht angemeldet · am Handy anmelden“, „Anmeldung abgelaufen · am Handy erneuern“), at most 40
  characters (Profil shows longer ones as „Einrichten“).

## Seerr (requests, H2)

Owner 2026-11-29 (Ansehen phase 4): `plugins/seerr` (`SeerrPlugin`, `SeerrParse`), github.com/seerr-team/seerr (the
merged Overseerr/Jellyseerr), API `/api/v1`, built against the **v3.5.2 source** (the owner's server runs 3.3 and is
upgraded to ≥ 3.5 before the live check; docs/device-checks.md). Optional: nothing of it shows on the TV unless it is
ready (docs/design.md → Anfragen). The server approves requests by itself (its setting); friends request through the
tailnet: the Seerr URL is routed through the tunnel like the media library's (`PluginRegistry.requestAddresses` →
`Tunnel.routeAlso`).

- **Setup:** one field, `plugins.seerr.url` (`Field.address`: protected, a new address drops the sessions). The wizard
  offers Seerr after the media library only when the address is set (no discovery); its flow signs the active profile in
  and falls back to the phone page.
- **Login per profile, zero-click** (I1's accounts; Quick Connect exists in Seerr since **v3.4.0**, not in 3.3):
  1. `POST /api/v1/auth/jellyfin/quickconnect/initiate` → `{code, secret}` (Seerr asks its Jellyfin);
  2. Navi approves the code at Jellyfin with the **active profile's own login**: `PluginHost.approveLibraryLogin` →
     `MediaLibrary.approveLogin` → `POST /QuickConnect/Authorize?code=…&userId=…`;
  3. `POST /api/v1/auth/jellyfin/quickconnect/authenticate {secret}` → Seerr's session cookie `connect.sid` (30 days)
     and the user (`id`, `jellyfinUserId`); `403` when Seerr does not import new users (`newPlexLogin` off) and does
     not know this one.
  Only the cookie is kept, per account: secret `seerr.sessions` = `{account: {c: cookie, u: Seerr user id}}`. Config
  `plugins.seerr.quickConnect` = true once it worked, so every profile is ready and signs in on first use. A `401`, or
  a `403` while `/auth/me` no longer knows the session, renews it the same way once (one renewal per account at a time,
  core `Renewal`); a `403` with a valid session is a missing permission.
- **Fallback** (Seerr before 3.4, Quick Connect off at Jellyfin, an account Seerr refused): the phone page's Jellyfin
  user and password, sent once to `POST /api/v1/auth/jellyfin {username, password}` (the password is never stored); the
  session belongs to the Jellyfin user who signed in (`jellyfinUserId`), else to the active profile. The phone page also
  has „Automatisch anmelden“ (the Quick Connect login again).
- **CSRF** (Seerr's optional `network.csrfProtection`): the `_csrf` and `XSRF-TOKEN` cookies are kept from any answer
  (`GET /settings/public` first), POSTs send `X-XSRF-TOKEN`.
- **Endpoints:** `GET /settings/public` (`movie4kEnabled`, `series4kEnabled`, `partialRequestsEnabled`, `cacheImages`;
  10 min), `GET /search?query=&page=1&language=` (a space as `%20`), `GET /discover/trending`,
  `/discover/movies/upcoming`, `/discover/tv/upcoming`, `GET /movie/{tmdb}`, `GET /tv/{tmdb}` (seasons; the library's
  per season in `mediaInfo.seasons`), `POST /request {mediaType, mediaId (tmdb), seasons: [n] | "all", is4k}` (`201`;
  `202` nothing left to request, `409` requested already, `403` quota or permission), `GET /request?take=20&skip=0&sort=added&filter=all&requestedBy=<me>`,
  `POST /issue {mediaId (Seerr's mediaInfo.id), issueType 1 video · 2 audio · 3 subtitles · 4 other, message,
  problemSeason, problemEpisode}`, `GET /issue?…&createdBy=<me>`, `GET /auth/me`.
- **States:** MediaStatus 1 unknown, 2 pending → `REQUESTED`, 3 processing, 4 partially available, 5 available, 6
  blocklisted → `BLOCKED`, 7 deleted → `UNKNOWN`; MediaRequestStatus 1 pending, 2 approved, 3 declined, 4 failed, 5
  completed. Download progress from `mediaInfo.downloadStatus` / `downloadStatus4k` (`size`, `sizeLeft`,
  `estimatedCompletionTime`; in the source, not the API docs): 1 − left / size over every item, minutes to the latest
  end; parsed defensively (missing sizes: none).
- **Pictures:** `<seerr>/imageproxy/tmdb/t/p/w342<posterPath>` when the server caches images (no login needed), else
  `https://image.tmdb.org/t/p/w342…`; a path that leaves TMDB's tree is refused.
- **Trailer** (owner 2026-12-05; `trailer(kind, tmdb)`, read in the v3.5.2 and develop source): `/movie|tv/{tmdb}`'s
  `relatedVideos` (`mapVideos` in `server/models/common.ts`: `site`, `key`, `name`, `size`, `type` Trailer · Teaser ·
  Clip · Featurette · Opening Credits · Behind the Scenes · Bloopers, `url` = `https://www.youtube.com/watch?v=<key>`
  for YouTube; TMDB's `iso_639_1`, `official` and `published_at` are dropped) and `originalLanguage`. The route takes
  `language` (`req.query.language ?? req.locale`) and asks TMDB with `language` and `include_video_language` = that
  language only; since v3.3 a non-English answer without a trailer of its own gets TMDB's English trailers appended
  (not teasers). So an answer's teasers are its language's and its trailers are all its language's or all English:
  `SeerrParse.trailer` takes the display language's (the details' own answer, kept per language), proving trailers
  German by asking English only when it matters (a German teaser competes, or another language comes before English),
  then the original language (`?language=<originalLanguage>`), then English; a trailer before a teaser in each, YouTube
  only, „official“ unknowable. Usually no further call (an English-language title, or the display language's trailer
  without a teaser); at most two (English and the original). Kept per title and language (≤ 200).
- **A request names only its media's TMDB number:** the titles are read once (`/movie|tv/{id}`) and kept in memory
  (≤ 500).
- Tests: `SeerrPluginTest` (a fake Seerr: Quick Connect per account, renewal, the phone login, requests with seasons,
  details, progress, issues, CSRF, the trailer's languages). Demo: `content/DemoRequests`.

## Tailscale (remote access)

`plugins/tailscale` (`Tunnel`) is remote access for friends' TVs outside the home (owner, 2026-11-24): Navi's own
connections to the media library go through its owner's tailnet, without the Tailscale app. Every build carries it
(owner, 2026-11-28: one APK, „nur geladen wenn gebraucht“): **not in use** (`Tunnel.inUse`: not signed in, no key
waiting, no browser login — every TV at home) nothing of it runs in Navi's process — no routing hooks, no link, no
thread, no `:tailnet` process, the library is never loaded; the plugin only counts Navi's activities. The friend's
alternative without Navi's help: the official Tailscale app on the TV.

**Parts**

| | Where | What |
|---|---|---|
| Go node | `plugins/tailscale/go` (`node.go`, `jni_android.go`) | tsnet (`tailscale.com` pinned in `go.mod`) behind six JNI calls with JSON (`start`, `status`, `await`, `proxy`, `stop`, `logout`, plus `network`); its own SOCKS5 proxy on 127.0.0.1 (user `navi`, a random password per start) |
| Library | `go/build.sh` → `build/go/jniLibs/<abi>/libnavitailnet.so` | `-buildmode=c-shared`, `-trimpath -ldflags "-s -w"`, the NDK's clang for API 31; Gradle task `buildTailnetLibrary`, ABIs from gradle.properties `navi.tailnetAbis` (armeabi-v7a, arm64-v8a) |
| Process | `TailnetService`, `android:process=":tailnet"` | a bound, not exported service that loads the library; Binder transactions with JSON strings; one thread waits in `await` for changes (no polling) and pushes them to Navi |
| Navi's side | `TailnetLink`, `TailscalePlugin`, `TunnelRouter`, `TunnelRules` | binds the process while the node should run; routing; settings, phone page, setup flow, tools |

Why `c-shared` + JNI and not `gomobile bind`: one `.so` per ABI and nothing else — no generated Java glue (`go.Seq`,
proxies and their keep rules), no gomobile/gobind to install and keep in step, and a surface of seven calls that we
own. gomobile builds the same kind of library underneath.

**Size** (tailscale.com 1.106.0, Go 1.27.4): `libnavitailnet.so` 15.9 MB on armeabi-v7a, 15.3 MB on arm64-v8a. The
one APK carries both compressed (6.4 + 5.9 MB; `jniLibs.useLegacyPackaging`), Android extracts the TV's own at install
and maps it from there in the `:tailnet` process only (clean, reclaimable code pages, as from an uncompressed APK).
Uncompressed, the APK would be 38 MB instead of 19 for every download and every TV, the other ABI's 16 MB included. Built with
`featuretags --min --add=netstack,dns,ipnbus,nattraversal,portmapper,cachenetmap,useroutes,health`: everything else
is left out, among it logtail (no logs to log.tailscale.com), SSH, Taildrop, serve/Funnel, exit nodes, Tailnet Lock
(a tailnet with Tailnet Lock would need it back). Tailscale's own Android library is 24.3 MB.

**Routing** (Navi's process, `TunnelRouter`): installed at process start when signed in (the first requests of a cold
start may be the library's), at sign-in otherwise; removed when Tailscale is switched off or signed out (the previous
selector comes back). It stays while the node rests, so a tailnet request wakes the node instead of going directly.
A `ProxySelector` sends http(s) for tailnet
hosts to the node's SOCKS proxy, an `Authenticator` answers that proxy's login and nothing else, and core's
`SocketProxy` does the same for raw sockets (the WebSocket: Android's `Socket()` never asks a ProxySelector). Every
other host goes the way it went before (the previous selector). HttpURLConnection — core `Http`, the images, the
player's `MediaHTTPConnection` (in Navi's process, verified with the demo films) — passes a SOCKS host unresolved, so
the node resolves names only it knows. The API's image proxy (`PublicFetch`) stays public-only on purpose. Tailnet
hosts (`TunnelRules`, JVM-tested):
- an address in 100.64.0.0/10 or fd7a:115c:a1e0::/48; other literal addresses never (unless listed),
- a `.ts.net` name or one under the tailnet's MagicDNS suffix (Headscale's base domain),
- a host listed in the field „Weitere Hosts über Tailscale“ (`plugins.tailscale.hosts`; `*.domain` for a domain),
- the media library's server (`Tunnel.routeAlso`, from its address field) unless it resolves only to the local
  network (a library at the friend's own home stays direct),
- any other name that resolves to a tailnet address (e.g. `play.example.com`) or not at all (only MagicDNS
  knows it). Looked up once per 5 min (30 s for a name that does not resolve), never on the main thread.

The proxy only connects through the tunnel (a peer or a subnet route; tsnet's own `Dial` would use the device's
network for any other address), and a connection it cannot make gets an answer from the proxy itself — HTTP 502 with
the reason, or a fatal TLS alert — instead of a refusal: Android's OkHttp tries a direct connection after a refused
proxy, which for a tailnet address would hand the request, tokens included, to whatever answers it outside the tunnel.
After a TLS alert OkHttp may still try directly; TLS keeps the request from anyone without the server's certificate.

**When it runs** (`TailscalePlugin`): on (`plugins.tailscale.active`, default on) and signed in (or a key waiting, or a
browser login under way), while any Navi activity is started (pages, the player), while bytes flow through the proxy,
and for `idleMinutes` (default 10) after the last byte, the last request or leaving Navi; then the binding goes, the
node stops and the process ends (its memory goes with it, no keep-alives while the TV sleeps). A request for a tailnet
host wakes it and waits up to 10 s (measured: the node connects ≈ 2 s after the process starts); on the main thread
it never waits. Bound by Navi's process, which holds a foreground service (the API), the system keeps the node at that
importance; if its process dies (killed, crashed) the system restarts the service and the link starts the node again.
Network changes come from Android (`ConnectivityManager`), so the node re-checks its paths at once (Go's
`net.Interfaces` is denied to apps; the interface list is the default network's name with the source addresses the
kernel picks, like Tailscale's `feature/androidbin`).

**Login** (Einstellungen → Dienste & Zugänge → Fernzugang → Tailscale; one live setup flow). The wizard has no step of
its own, so no TV at home is led through it: when the media library step's server gives no answer at all (unknown
name, timeout, refused; `Errors.unreachable`), the remote access is not ready and could carry the address (a name or a
tailnet address, never a LAN address: `Tunnel.mayCarry`), the panel offers „Nochmals versuchen“ (first) and
„Fernzugang einrichten“ — this flow, then the library's again; „Überspringen“ stays. The phone page and the wizard's
„noch offen“ list leave it out while it is not in use (`PluginRegistry.toSetUp`), unless the TV sent the person there
(„Schlüssel am Handy“).
- **Key on the phone page** (recommended for friends): a one-off, pre-approved key with a tag (e.g. `tag:guest`)
  from the admin console, typed into the phone page (`authKey`, a secret). It is used once and deleted after the node
  connected. Tagged nodes have no key expiry and take no user seat. A new key on a signed-in TV signs it out first.
- **Browser**: the node's login URL as a QR code on the TV (Navi's `ui/Qr.kt`); the person signs in with their own
  account (that takes a user seat).
- „Abmelden“ logs the node out at the coordination server (starting the node first if it rests) and removes its state
  (`files/tailnet`). A login that no longer holds (the device was removed or expired) shows „Nicht angemeldet“.
- `controlUrl` (phone page, „-“ = Tailscale again): a Headscale server; changing it signs out and drops the key.
- Config `plugins.tailscale`: `active`, `signedIn` (the plugin's), `controlUrl`, `hosts`, `hostname` (default
  `navi-<device name>`), `idleMinutes`, `verbose` (tsnet's chatty log to logcat; off). Protected from API clients:
  `controlUrl`, `hosts`, `hostname`, `signedIn`.

**Tools** (API/MCP): `tailscale_status` (state, address, tailnet, peers, error, login URL, counters, routed hosts) and
`tailscale_fetch` (diagnostics through Navi's own code: `download` with HttpURLConnection and throughput, `image` with
core `Http` and a decode, `websocket` with core `WebSocket`; tailnet hosts only).

**Licences**: Tailscale is BSD-3-Clause (plus a patent grant); the library also contains WireGuard-go (MIT), gVisor
(Apache-2.0), Go and golang.org/x (BSD-3-Clause) and a few more. `go/licenses.sh` writes every module's licence texts
into the APK (`assets/licenses/tailnet.txt`, run it after a version bump); Einstellungen → System ends with an
„Open Source“ line (`Plugin.licenses`).

**Testing without a real tailnet** (`tools/tailnet_dev.sh`): Headscale (built from source into `build/go/bin`)
on 127.0.0.1:8180 with Tailscale's public DERP map, and a tsnet peer `media` that serves the demo clips, a test picture,
test downloads (`/big/<MB>`) and a WebSocket on its tailnet address. All state in `build/tailnet-dev`.

```
python3 -I tools/demo_media/demo_media.py fetch       # once: the demo clips (the peer serves them)
tools/tailnet_dev.sh up                               # Headscale + peer; prints the peer's addresses and a key
PORT=5596 scripts/emulator.sh headless                # an own emulator instance (not 5584, the windowed one)
DEVICE=emulator-5596 scripts/deploy.sh
# phone page or MCP navi_setup_input: tailscale/controlUrl = http://10.0.2.2:8180, then tailscale/authKey = <key>
# demo films through the tunnel: config {"ui":{"demo":true,"demoMedia":"http://media.tailnet.test/"}}
tools/tailnet_dev.sh approve <login URL>              # a browser login (the QR code's URL)
tools/tailnet_dev.sh down                             # clean: also removes its state
```

Measured on the emulator (Apple Silicon host, arm64 image; 2026-11-24): login with a key ≈ 3 s from the phone input
to „Verbunden“ (process start included); a node resting → request answered after ≈ 2 s; the `:tailnet` process
27–29 MB PSS idle and while streaming 512 MB at 84 Mbit/s (≈ 13 MB private dirty, the rest the library's clean pages);
CPU ≈ 85 % of one emulated core at 84 Mbit/s. Not measured on the box yet: its 32-bit A53 has no ChaCha20 assembly in
Go, so expect far more CPU per Mbit/s there.

**Updating** (every few months: Headscale and the coordination server support only the last client releases):
`tailscale.com` in `go/go.mod` (and `tools/tailnet_dev/peer/go.mod`), `go mod tidy`, `go/licenses.sh`, a build,
`go test` in `plugins/tailscale/go` and the plugin's JVM tests, a login on the dev tailnet.

## Adding a plugin (example: Plex)

1. `plugins/plex/build.gradle.kts` (copy from `plugins/jellyfin`, change the namespace) and an empty
   `src/main/AndroidManifest.xml`.
2. `class PlexPlugin : MediaLibrary { … }`.
3. `settings.gradle.kts`: `include(":plugins:plex")`; `app/build.gradle.kts`: `implementation(project(":plugins:plex"))`.
4. `PluginRegistry.create()`: add `PlexPlugin()`.
5. Choose it for Ansehen with config `{"watch": {"library": "plex"}}`; disable another plugin with
   `{"plugins": {"jellyfin": {"enabled": false}}}`.
