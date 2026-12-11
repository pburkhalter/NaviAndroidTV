# NaviAndroidTV — agent notes

An own Android TV launcher ("Navi") for the Wingo/Swisscom TV box: a light, calm design with big pictures, a greeting
by time of day, a glowing fairy that flies to whatever has focus, and pages for Ansehen, Musik, Spielen, Zuhause and
Einstellungen.
Check the live box before trusting a fact here. Owner-specific facts (devices, addresses, the home's setup, working
rules) live in the git-ignored `CLAUDE.local.md` when it exists; keep them out of every tracked file.

## Goal and decisions (owner)

- **Looks: designs as modules, real skins (owner 2026-12-01: „ein zweites Design … look und layout, muss modular
  sein … wirklich Skins wählen“; spec `docs/designs.md`):** `theme/Designs` (registry: id, texts, modes, fairy default,
  kit) + `theme/DesignKit` (pages, backgrounds, header, hooks per design) + `assets/designs/<id>/design.json` (tokens,
  `modes.dark|light` laid over them); config `ui.design`/`ui.designMode`, Einstellungen → Aussehen, applies after a
  restart. **Klar** (`clear`, the default; `ui/pages`, spec `docs/design.md`) is the design from Navi's design repo (not
  public; `tools/design_sync.py <path>`, default `~/Development/Navi/Design`, read-only; `render.py` holds the exact
  geometry). **Fokus** (`focus`, owner: „absolut minimal, content steht im Fokus“; `ui/focus`, mockups and generators in
  `docs/designs/fokus/`): dark (default) and light, fairy off unless switched on, one header line with the path from
  Home („Home · Serien · Titel“, every part leads back, no menus) plus bell · search · settings · profile always in these
  places, a page's own tool (the views tool) left of the bell (owner 2026-12-06: „zusätzliche reihen sich links an“),
  and the time with the short date on one line („11:18  So. 06.12“, `DateClock`, the full-screen Start the same), the colour field of
  the content behind every page, one control shape (`FButton`/`FRound` in `ui/kit`: calm fill, focused white with dark
  text), pictures with the white rim, one accent only for what plays or is on; Filme/Serien may show their genres as a
  row of tabs under the header (owner 2026-12-05, the Darstellung panel's „Genres · Als Leiste“; docs/designs.md); the
  header's middle holds a page's sections (Ansehen's „Für dich · Filme · …“, Musik's), whole unless the path has the
  focus (owner 2026-12-05: „nur kollapsen …, wenn wir links das Menü fokussieren“), Up from the content lands on the
  current one. A title's details (owner 2026-12-06, variant E; docs/designs.md → Fokus → Details) have a row of tabs
  Übersicht · Folgen · Besetzung · Ähnliche · Extras (`FocusDetailsPage`; Folgen `FolgenTab` with Liste/Bilder/Staffeln,
  `watch.episodes.<account>`; no episodes page of its own any more; Staffeln a vertical `RecyclingGrid` with the scroll
  fade, owner 2026-12-06: „mindestens 6 sichtbar“, as Cover — fewer seasons than a row larger, up to 280 × 420, always named — or Liste, „Details rechts“ switchable, long OK = the
  season's options) and every „Darstellung“ is the one `LooksPanel`
  (pills, switches, choices with a list, chips). Spielen (owner 2026-12-06, docs/designs.md → Spielen without a card):
  the consoles' renders stand free, the one used last first (`content/ConsoleOrder`, shared with Vollbild's Spielen),
  as Karussell (the name is the button) or Liste (the chosen one large at the right), config `play.look` in
  Einstellungen → Quellen → Spielen; the state line is state · input, never the wake path; no „Quellen“ on the page. Fokus
  has its own pages for every area;
  Klar's view classes are reused for logic through additive hooks (`StackHost.openItem/openAll/openEpisodes` — Fokus's
  episodes are its details on Folgen —,
  `MusicViews`, `HomeEntry`, `Screen.crumbs/views/sections`, `DesignKit.pageBack`). The first design (the dusk mockup,
  „navi“) stays deleted; its config keys (`ui.theme`, `ui.themeTokens`, `ui.nav`, `background`, `watch.liveView`) are
  ignored. **No logo.** UI text in German ("Guten Abend"), code in English.
- **A fresh install's preset (owner 2026-12-11: „Default … wie bei meiner Box, alles identisch, aber ohne Live-TV“,
  „Fee aus“):** `Config.defaults()` stores the owner's box's look and behaviour — Fokus dark, the full-screen Start,
  Start without the Apps card, sound volume 10 with the background music at 20, Filme/Serien compact by name with the
  genre row, Folgen as seasons with covers, sound and subtitles in the language Navi starts in, subtitles off, the
  fairy off. Nothing of the household (services, sources, profiles, languages as such). An existing config keeps its
  own; the accessors' defaults for a missing key stay Klar with live cards (docs/install.md → A fresh install's preset).
- **Performance:** "super performant, keine Lags, schlank und effizient", and an animated fairy that stays cheap.
- **2026-11-21: native Kotlin instead of a FLauncher fork.** The owner reopened the choice ("überlege ob Java oder C++").
  Flutter brings a second renderer and the Dart VM (slow cold start on the A53); C++ would need JNI for everything a
  launcher does. Kotlin + the classic View system, **no AndroidX, no Compose, no runtime dependencies**.
- **Movies:** Jellyfin content shown in the launcher. **Navi's own player since 2026-11-24** (owner: "Jellyfin-kompatibler
  Client"; `player/`, platform `MediaPlayer` on a `SurfaceView`, no ExoPlayer): the plugin resolves direct play / remux
  / transcode from the box's decoders (`DeviceCaps` → `PlaybackDevice`, measured on a real library: ≈ 88 % direct
  play, DTS → AC3, picture subtitles burnt in) and gets the progress reports; Moonfin (`moonfin://play?id=<itemId>`)
  stays as fallback and as choice (`watch.player` = `external`, Einstellungen → Ansehen → Wiedergabe). Another account:
  the setup's „Neu verbinden“ / „Abmelden“ (TV) and „Abmelden“ on the phone page. Netflix/YouTube
  "continue watching" cannot be read (no API; Watch Next of other apps needs the privileged `ACCESS_ALL_EPG_DATA`).
  **Player menu (owner 2026-11-24: „die ganzen Einstellungen … wie in Jellyfin oder Moonfin“; docs/design.md → player
  → menu):** a control bar under the progress (⏮ −10 ⏯ +30 ⏭ · Audio, Untertitel, Qualität, Geschwindigkeit, Bild,
  Kapitel, Folgen, Info) with panels: tracks worded „Deutsch · E-AC3 · 5.1“, subtitle look and delay, max bit rate
  (re-resolve), speed, fit/fill/stretch, chapters with stills, the season's episodes, playback info. Defaults in
  Einstellungen → Ansehen (audio and subtitle language, subtitle mode, „Auswahl pro Serie merken“), applied by Navi,
  never written to the server. Every new stream of an item (track, quality, fallback) goes one way (`restream`).
- **Ansehen, phase 1 (owner 2026-11-29; drafts and decisions in `docs/design/ansehen/`, spec docs/design.md →
  Ansehen; the Tizen app the same):** Für dich with a row to continue („Weiterschauen“: every started film;
  „Als Nächstes“: `MediaLibrary.nextUpList`) above „Neu hinzugefügt“ (series by `DateLastContentAdded`); watched marks
  (`setPlayed`: a film, an episode, a season, a series), ✓ and bars on cards, episode rows and season pills; a long OK
  (≥ 500 ms, `FocusItem.onLongPress`) on every media card or row opens the options sheet (Abspielen „ab 39:10“, Von
  vorne, gesehen/ungesehen, Merken, „Aus Weiterschauen entfernen“ = `resetProgress`, „Aus „Als Nächstes“ entfernen“ =
  `hideNextUp`, a local hidden list in `plugins.jellyfin.nextUpHidden`, Zur Serie ›, Details ›); a series opens its
  details first (`SeriesPage`: meta with the status chip, „Nächste Folge“ badge, ★, the „Weiterschauen“ card, tabs
  Staffeln · Folgen · Ähnlich); film and series details have the compact action bar (`ActionBar`: round buttons, the
  focused one a pill with its whole label, „⌄ Mehr“ with Trailer and Zufällige Folge) and „★ 7.8 · ab 12“. REST
  `POST /library/item/<id>/played|favorite`, MCP `navi_set_played`/`navi_set_favorite`, new item facts (docs/api.md).
- **Ansehen, phase 2 (owner 2026-11-29: „die Renderings alle gut, setze nun um“; same docs, same in the Tizen app):**
  Für dich's rows „Weil du <Titel> geschaut hast“ (`lastFinished` + `similar`) and „Nochmals ansehen“, their order and
  choice per library account in Einstellungen → Ansehen → Für dich (`watch.forYou`); the page scrolls in a lower row
  (`Shelves` on the film details too). Besetzung (portraits, a person's page, the whole cast), Extras, trailers on the
  web (`ACTION_VIEW`), collections (the film's pill, `CollectionPage`), the Darstellung panel's filter page (4K,
  Untertitel vorhanden, Tonsprache, Altersfreigabe „bis 12“, Studio; „12 von 36 Titeln“; no HDR: Jellyfin has no such
  filter), the tab Studios / Sender; the player skips intro, recap, credits and preview as `watch.skip.<type>` says
  (Automatisch — the default since 2026-12-08, the countdown `watch.countdown` 3–30 s, default 5, also the next episode's — / Fragen / Nie; `Marks`, `SkipPill`) and asks „Schaust du noch?“ after n quiet episodes or 2 h
  without a key (`StillWatching`, `watch.stillWatching`). API item details add cast, collection, extras, trailer.
- **Ansehen, phase 3 (owner 2026-11-29; same docs, same in the Tizen app):** the player's Spulen-Vorschau from the
  library's trickplay tiles (`TrickplayPreview`: region decode, ≤ 2 tiles); Suche's „Sprechen“ (`VoiceInput`: the box's
  SpeechRecognizer with `RECORD_AUDIO`, else the phone page's field, `PhoneDictation`); profiles (`content/Profiles`,
  `ProfilesScreen`): „Wer sieht gerade fern?“ with the library's accounts (`MediaLibrary.accounts/switchAccount`, Jellyfin
  one login per account), Navi's own name per profile (`profiles.names`, else derived from the user name:
  „patrik.burkhalter“ → „Patrik Burkhalter“), Navi-local PINs (secret `profiles.pins`), the guest, asking at a cold start and after standby
  (`profiles.ask`), `GET/POST /api/v1/profiles…` (switching: admin token). **„Profil hinzufügen“** (owner 2026-12-05) is
  the picker's last tile while `MediaLibrary.addsAccounts`, in both designs: a centred sheet (`ui/stack/ProfileAddSheet`,
  each design's `Look`; built in an idle moment after the picker shows) with two ways side by side — the library's code
  on the TV (`MediaLibrary.beginAccountLogin` → `AccountLogin`: Jellyfin's Quick Connect approved with the account that
  is to come, kept beside the others, a known one renewed, the active one unchanged; Quick Connect off: the sheet says
  so) and the QR code to the phone page's Profile section; `content/ProfileAdd` runs both on a flow thread, the first
  account added closes the sheet and the picker focuses it. The demo's code approves itself after 8 s („Besuch“).
- **Ansehen, phase 4: Seerr (owner 2026-11-29, H2; drafts s1–s4, same in the Tizen app):** the optional plugin
  `plugins/seerr` (`MediaRequests` in core `Requests.kt`; Seerr API v1 built against its v3.5.2 source, the owner's
  server still runs 3.3 — no live call until the owner says), nothing of it shows unless ready. Login per profile without
  a click: Seerr's Jellyfin Quick Connect (≥ 3.4), the code approved at Jellyfin with the profile's own login
  (`approveLibraryLogin`), only Seerr's cookie kept per account (secret `seerr.sessions`); fallback the phone page's
  user + password, sent once. The Seerr URL goes through the tunnel like the library's. Ansehen's section „Anfragen“
  (Entdecken, Meine Anfragen), the details' row 2 („Fehlende Staffeln anfragen“, „Problem melden“) and missing seasons,
  Suche's „Nicht in der Bibliothek“, `GET/POST /api/v1/requests`, MCP `navi_request_media`/`navi_my_requests`
  (docs/design.md → Anfragen, docs/plugins.md → Seerr). The server approves; the fairy announces nothing. A title's
  page at the service has „Trailer“ when Seerr knows one (owner 2026-12-05: the display language's, else the original
  language's, else English; `MediaRequests.trailer`, YouTube's app).
- **Spotify plays in Navi itself (owner, 2026-11-25: „Navi direkt der Audioplayer, Spotify eines der Backends“):**
  Spotify's Web Playback SDK in a hidden system WebView in its own process `:spotify` (`WebPlayerService`, bound by
  `WebPlayer`; on Navi's UI thread it made the Musik page lag) is the Connect device „Navi“;
  the box's Spotify app is only the fallback (a login without `streaming`, an SDK error). Started on the Musik page or
  at play, off 10 min after the last playback; ≈ 87 MB vs. the app's 143 MB. The music player: the room line opens the
  Audioausgabe (design 50) with the account's devices. librespot stays out (terms, broken). Long-term test open.
- **Musik (owner 2026-11-29, variant A + C + D; docs/design.md → Musik, drafts `docs/design/musik/`):** Für dich is
  Musik's start (`MusicForYouPage`): the hero with what plays (the service, else a home speaker that plays: its state
  pushed, its controls through the home) or what played last, ⏮ ⏯ ⏭ ⛶ (⏯ the labelled primary), the output chip;
  rows Zuletzt gehört / Deine Top-Künstler / Deine Playlists (Development Mode only, nothing editorial); scrolled, a
  „Jetzt läuft“ strip with ⏯ stays at the top (OK scrolls back up); the cover as a colour field backdrop
  (`ThemeArt.COVER`). Audioausgabe (`MusicOutputPage`): the service's devices plus the home's speakers, always —
  `HomeControl.speakers()`: Home Assistant's Sonos named as their device (= the Sonos room = Spotify's name) and the
  home's groups of them; OK sends the current album/playlist there (`play_media` with the open.spotify.com link,
  `MusicService.shareLink`) and pauses Navi; volume with Left/Right; „Lautsprecher gruppieren“ (join/unjoin). No
  HomePod (owner: never used for music), no Echo Dots (voice satellites; an Echo in a Sonos group is impossible).
  „Gäste“ (`GuestSheet`): Wi-Fi QR (`guests.ssid`, secret `guests.wifi` from the phone page), three steps with the real
  speaker names, „Läuft gerade bei Gästen“. API `GET/POST /api/v1/music/speakers`, MCP `navi_speakers`/`navi_speaker`.
  The active output's volume (`content/ActiveOutput`: Navi or a Connect device through the service, a Sonos/group
  through the home): a round 🔈 at the end of the hero's and the player's controls, „🔈 ‹ 35 % ›“ when focused (variant A
  everywhere, owner 2026-11-29); steps snap to 5; a group shows its
  quietest member and sets all (`content/SpeakerVolume`). The player follows a playing speaker too.
  **Never make a real speaker sound without the owner's go.**
- **Apps (owner 2026-12-04, variant B „Bühne“; drafts `docs/design/apps/` b1–b6, docs/navigation.md → Apps,
  docs/design.md → Apps):** Apps left Ansehen's section switch and is a top-level page (`Nav.APPS`, key `apps` as
  before for the API/MCP and `navi:apps`; the full-screen Start's menu between Spielen and Zuhause; a Start card, `AppsSummary`; Klar
  and Fokus). Every TV app (LEANBACK_LAUNCHER) but Navi plus the live TV plugin's app („Live-TV“), minus `apps.hidden`,
  in the owner's order `apps.order` (one per box, new apps appended; seeded once from `watch.apps`, which goes). The
  focused app's stage above one row of banners: the live TV app shows what runs on the channel watched last
  (`LiveTvRepo.lastNow`) with „▶ <Sender> weiterschauen“ and „Programm“ (Ansehen's guide), any other app its banner
  sharp as a card at the right (560 × 315, its top on the chip's) over the colour field of its colours — apps bring
  320–480 px banners, blown up they looked pixelated (owner 2026-12-04; `Apps.pictureBytes` takes the sharpest density
  an app ships) — and „Zuletzt geöffnet …“ (the launches Navi makes, `files/app_launches.json` on `Bg.cpu`). Long OK:
  Öffnen · Anordnen (‹ › move, OK drop, Back cancel) · Ausblenden | App-Info; hidden apps come back in Einstellungen →
  Apps. Fokus bakes the live TV stage into its colour field (`ThemeArt.STAGE`) and lifts the focused banner 3.5 %; Klar
  shows a picture card and keeps its rim. Music apps stay in Musik (`music.apps`) and show here too. The full-screen
  Start's Live-TV slide got „Programm“ too.
- **Modular (owner, 2026-11-21):** every service is a plugin module behind `:core` interfaces, so another client
  (e.g. Plex) can replace Jellyfin without touching the UI. See `docs/plugins.md`.
- **Remote access via Tailscale, in every build (owner, 2026-11-28: „nur noch eine version die alles mitbringt …
  solange nur geladen wird wenn gebraucht“; the flavors `standard`/`tailnet` are gone):** one universal APK carries
  `plugins/tailscale`, a tsnet node (Go, tailscale.com pinned in `plugins/tailscale/go/go.mod`, c-shared + JNI by
  `go/build.sh`, no gomobile; ≈ 16 MB per ABI of gradle.properties `navi.tailnetAbis`, compressed in the APK and
  extracted at install) in the `:tailnet` process (bound service, ends with the last unbind). Not signed in (every TV
  at home): no routing, thread, process or `loadLibrary`. Signed in, Navi's process routes tailnet hosts through the
  node's SOCKS5 proxy (ProxySelector, Authenticator, core `SocketProxy`); off or signed out, the hooks go again. The
  proxy never connects outside the tunnel and answers failures itself (502/TLS alert): OkHttp would otherwise retry
  DIRECT and send tokens past the tunnel. The node runs while Navi is in front or bytes flow, stops
  `plugins.tailscale.idleMinutes` (10) after. Login: a one-off tagged pre-approved key on the phone page (deleted after
  use) or the login URL as QR; Einstellungen → Dienste & Zugänge → Fernzugang; the wizard offers it only when the media
  library's server gives no answer. Dev tailnet: `tools/tailnet_dev.sh`. Moonfin can't use the tunnel. Spec:
  docs/plugins.md → Tailscale.
- **TV sources: local only, real API, no key emulation, no cloud (owner, 2026-11-21).** The owner rejected walking
  the TV's source menu with emulated keys and rejected SmartThings (cloud). Solution: **Samsung IP Control**
  (JSON-RPC over HTTPS, port **1515** on this 2019 TV): `inputSourceControl` HDMI1..4/TV and `getTVStates`. The
  Q60R ignores the WebSocket keys `KEY_HDMI1..4`. A TV whose IP Control does not answer (the 2023 Frame has 1515/1516
  closed) pairs the remote alone (`ipPort` 0, „… · ohne Eingänge“, the IP Remote menu path by model year; port of
  Tizen be19d33). HDMI-CEC One Touch Play stays as fallback for "box". Do not
  reintroduce source-menu key sequences. Lesson: I first claimed "no local API" after checking only the WebSocket
  channel; check every service/port of a device before calling something impossible.
- **Menu key: Navi replaces Button Mapper (owner, 2026-11-21).** `KeyService` (accessibility key filter) takes
  KEYCODE_HOME: short → Navi, long → Live-TV (Wingo), double (320 ms) → the system menu (Swisscom home with its
  settings, started as an intent; tested with the remote 2026-11-21). `KeyGuardian` re-enables it at once if the Swisscom app clears
  accessibility services (WRITE_SECURE_SETTINGS, granted through the box shell). The owner tested both on the real
  remote and let Navi remove Button Mapper's service.
- **Setup wizard** on first start and from Einstellungen → Allgemein → Assistent starten (rebuilt 2026-12-04, owner:
  „denke neu durch … alles skipbar ausser Jellyfin“; drafts `docs/design/einrichtung/`, spec docs/navigation.md →
  Setup wizard; `ui/subpages/wizard/`): Willkommen · Sprache (a change restarts and resumes, `setup.resume`) →
  Fernbedienung (which key opens Navi, short/long/double press, test; `KeyService.capture`, `KeyRules.withRule`,
  `PressClassifier`) → Fernseher → Quellen (skips itself after „nur HDMI-CEC“) → Fernzugang (Tailscale QR; skips
  itself when the library answers at home) → Mediathek (required; only `ui.demo` lets it be skipped) → music services →
  Zuhause → Anfragen → Konsolen → Profile → Fertig. A progress rail names every step; „‹ Zurück · Überspringen ·
  Weiter ›“. The box permission is never a step: asked just in time (taking over the Menu key, „nur HDMI-CEC“, and on
  Fertig for the Swisscom box's live TV). Addresses are found on the home network (core `Discoverable`: Jellyfin UDP
  7359, Samsung SSDP + `:8001/api/v2/`, Home Assistant mDNS; `CHANGE_WIFI_MULTICAST_STATE`), else typed on the phone;
  each step brings its own QR code (`WebSetup.urlFor`) and tells the phone page where it is (`WebSetup.tvStep`).
  Spotify: QR code + its four steps, following the phone; redirect `<api.url>/callback/spotify` for an https name, else
  `http://127.0.0.1:8765/callback/spotify`. A step's flow keeps its last words on the panel (an error too); failures read
  in the UI language (`core/net/Errors`: network failures and service statuses in plain words, never the platform's
  English). The wizard's panel is compact (`SetupPanel(compact)`: the QR code beside the code) and moves up above the
  buttons when tall; choices wrap into lines.
- **Art in the repo** (owner 2026-11-21: "die Bilder werden fester Teil des Repos"; `TMP/` is only a git-ignored
  hand-over folder): `art/design/` (the design repo's art; `python3 -I tools/design_sync.py` → `assets/designs/clear/`
  with `design.json`), `art/sources/<id>_4k.png` (console key art, 3840 × 2160 without logos; `tools/consolecards` →
  `assets/sources/<id>_card.jpg` 640 × 344 for cards, tiles and colour fields (`GamesRepo.artUrl`) and `<id>_wall.jpg`
  1920 × 1080 for a console that fills the screen or a larger stage: the full-screen Start's Spielen slide, Fokus's
  Spielen list's large console without a render (`GamesRepo.wallUrl`, owner 2026-12-05: the stretched card was
  pixelated)) and `<id>_render.png` (`tools/consoleshot` → `assets/sources/<id>_shot.png`, `GamesRepo.shotUrl`: Fokus's
  Spielen, the consoles standing free), `art/weather/` (`tools/weather_art.sh`), `art/music/`.
- **Start (owner, 2026-11-23/27; spec `docs/navigation.md` → Start, `docs/design.md` → Start):** config
  `ui.startStyle` = `cards` (live cards, default since 2026-11-27) | `design` (the design's tall art cards with one live
  line; any other value reads as it), Einstellungen → Allgemein → Bedienung → Startseite. Entries from `Nav.startEntries`.
  Live data only through the app-side `SummarySource` (`summary/Summaries.kt`, one per destination, built on the
  `content/` repositories; one `SummaryPoller`), only while Start shows, each at its rhythm, none 10 min after the
  last key (`util/Idle`). Inner controls: Down from the card, Up/Back to it, Left/Right past the ends to the next card.
  `ui.demo = true` (adb/API only): `PluginRegistry` hands out demo stand-ins for every area whose plugin is not ready.
- **Filme and Serien on Start (owner 2026-11-29):** live cards of their own beside Ansehen's (`SectionSummary`), off by
  default; Einstellungen → Allgemein → Bedienung → „Karten auf der Startseite“ chooses and orders Start's entries
  (config `start`, `Nav.START_SECTIONS`). Start's title greets the active profile („Guten Abend, Patrik.“).
- **Full-screen Start's slides (`ui/start/SpotlightStart`, every design):** Left/Right from its buttons walk Filme,
  Serien, Live-TV, Musik, Spielen, Apps and Zuhause (owner 2026-12-05: „wenn wir auf Apps sind und nach rechts drücken,
  kommen wir nach Zuhause“): Zuhause's slide shows the weather picture, the temperature, place and condition, and one
  button „Zuhause öffnen“ (owner: „nicht Favoriten, sondern einfach öffnen“; docs/navigation.md → Apps → Full-screen
  Start).
- **Live cards, one layout (owner, 2026-11-28: „sauberes Layout“; renders/wetter-serie, card_varianten.py):** 550 px
  from y 318, every card header · picture stage · two lines · action row („Weiter ansehen ›“ resumes without asking,
  ⏮ ⏯ ⏭, „Konsole öffnen ›“, two mini tiles: the first two Zuhause favourites, else „Favoriten wählen ›“ to Zuhause's
  favourites page); colours and controls as
  before that layout (owner 2026-11-28: „farblich wie zuvor“: card `chosen`, controls `calm`/`focus_fill` with the rim,
  a mini tile that is on `primary`). Zuhause's stage is a **weather
  picture** (`data/WeatherArt`): 16 ids `day-|night-` + the home plugin's neutral `WeatherCondition` (core; HA mapping
  in `HaStates.condition`; the line under the temperature is the plugin's own words, `EntityState.weatherText`), night by
  Navi's sun (`data/Sun.kt`, config `location.lat/lon`; a day that wraps over midnight near the polar circle too); the default set without a
  town is in the repo (`art/weather` → `assets/weather`), own pictures (never in the repo) per
  box through `PUT /api/v1/weather/<id>` or the phone page's „Wetterbilder“ (file names `tag-sonnig.png` …);
  Einstellungen → Zuhause → Wetterbilder. Same in the Tizen app.
- **Consoles' recently played (owner "go", 2026-11-21):** `plugins/psn` (NPSSO, re-login ≈ every 2 months) and
  `plugins/nintendo` (Store-app play history, ≈ 2-year session), row "Zuletzt gespielt" on Spielen; see
  `docs/plugins.md`. No Switch presence (would need a third-party server). Xbox only if one is ever bought.
- **Navi at power-on (owner, tested with the remote 2026-11-21):** after boot and when the box wakes (SCREEN_ON) Navi
  comes to the front (`PowerOn`, `power.showNavi`, toggle in Einstellungen → Allgemein). Samsung TVs cannot do this:
  standby ends every app incl. services, and "Autorun Last App" did not restart the sideloaded app (tested).
- **Debugging after a reboot:** the Swisscom box sets `adb_enabled` to 0 on every reboot and the network port
  (`service.adb.tcp.port` 5555) follows it, so Navi's box shell and our installs stop. Navi switches it back on after
  boot (`SystemSettings.keepDebugging`, WRITE_SECURE_SETTINGS; not yet seen after a real reboot). Einstellungen →
  System → Android also has "Android-Einstellungen" and "Entwickleroptionen" (switches them on itself).
- **Nothing selected at start:** after launch and on the Menu key, Start has no focus (a 1 px parking view) and the
  fairy hovers in the sky right of the title; the first D-pad/OK key selects Ansehen. Back on Start deselects again.
  The parking view is never a D-pad target (`root.focusSearch`).
- **Navigation (owner, 2026-11-22; spec for both apps: `docs/navigation.md`):** ONE model, `nav/Nav.kt`: a list of
  destinations (key, title/subtitle i18n keys, parent, availability from plugins/config) that feeds Start's entries,
  Ansehen's section switch, Einstellungen → Bereiche, the Menu key (`navi:<key>`) and API/MCP navigate (pages
  `start`, `watch`, `music`, `play`, `home`, `apps`, `settings` + Ansehen's sections `live`, `movies`, `series`,
  `requests` and `for_you`, which stands for Ansehen). Live-TV only with a ready live TV plugin, Filme/Serien only with a media
  library; config `ui.navHide` hides any but Start and Einstellungen. Pages open on top of each other, Back returns
  (`host/Navigator`); the header's tools (search, settings, profile, clock) are on every page but the full-screen views
  and the subpages.
- **Keyboard and mouse (owner, 2026-11-25):** Escape = Back; a mouse drives the D-pad's focus (`host/Pointer`: point =
  focus, click = OK on the item under it, right button = Back, wheel = Up/Down; hit tests by focus rectangle); a touch
  screen taps like a click. The emulator gets `hw.screen=multi-touch` from the scripts (a TV device dropped clicks).
  Spec: `docs/navigation.md` → Keyboard and mouse.
- **Sounds (owner, 2026-11-21):** own sounds only, synthesised by `tools/soundgen` (celesta/bell partials, sparkle
  grains, a wordless fairy chirp instead of Navi's "Hey!", a harp loop) — Nintendo's audio must never go into the
  repo (copyright; GitHub takedowns). `ui/Sounds.kt`: SoundPool effects (select, page, back, fairy in/out, call at
  most every 10 min, message), merged per moment; `Music`: Start only, off by default, never over other playback,
  audio focus, stops after 3 min without a key. Einstellungen → Klänge. An own recorded "Hey!" can replace
  `assets/sounds/fairy_call.wav`. **Background music:** the owner's song „Waldlicht“ (made by the owner, `art/music/waldlicht.mp3`;
  `tools/prepare_music.py` → `assets/sounds/music.m4a`, peak normalised). An own file uploaded on the phone page
  replaces it (only on the box). Never while other music plays (box audio, or Spotify playing on any device). The
  synth loop was rejected; Nintendo music or derivatives are not allowed.
- **Phone setup (owner, 2026-11-21):** logins and tokens (Spotify, PlayStation, Nintendo, …) are set up on the phone
  page with buttons to the provider pages, copy buttons and fields (`PhoneStep`); the TV only shows the QR code. One
  page with a flow (owner 2026-12-04: „eine Seite schöner Flow“; `api/setup/`, `WebSetup` the facade): a top card with
  the wizard's step („Gerade am Fernseher · Schritt 8 von 10“) or the next open service, sections in the wizard's order
  then „Anpassen“ and „Werkzeuge“, folded when done („Ändern“), one primary action each, destructive ones outlined red,
  ≥ 44 px targets, saved secrets read „gespeichert“; saves through `fetch` swap only their section (plain POST without
  JS) and a success view names the next service; CSP `script-src 'self'; style-src 'self'` (no inline code). Agents
  use MCP `navi_setup_list`/`navi_setup_input`. Zuhause's scenes, favourites and Start's weather are chosen there too.
  **No „Kacheln“ any more (owner 2026-11-28):** Start's Zuhause card shows `home.weather` (an entity; "" = the home's
  first weather entity; an old `home.tiles` seeds it once and is dropped, its other tiles becoming the favourites when
  there are none) and the first two favourites, else the button „Favoriten wählen ›“.
- **Samsung TVs directly (owner "go", 2026-11-21):** a C#/.NET (NUI) port lives in its own repo NaviTizenTV
  (local `../NaviTizenTV`): one package for TizenFX API 5, runs on a Q60R (2019); see its CLAUDE.md.
- **TV type is a plugin (owner, 2026-11-21):** wizard step "Fernseher" picks the TV plugin (`tv.plugin`) or
  "HDMI-CEC only". Samsung is the only one today; a Philips plugin from public docs is a follow-up to-do.
- **Live TV (owner, 2026-11-21/22):** `plugins/swisscomtv` (`LiveTv` in `:core`): Ansehen's section "Live-TV" is the
  programme guide (`ui/GuideView`; the Samsung app reads `GET /api/v1/tv/guide`, see `docs/api.md`). The guide is one view
  group: a grid layer redrawn only on scroll/data/minute and a one-row focus strip; scrolling jumps (a full guide
  redraw costs ≈ 15 ms GPU; animated scrolls dropped frames). Measured: 0 janky, p90 10 ms over 21 moves with scrolls.
  OK starts the channel in the Swisscom UI app through its own
  companion intent (`com.swisscom.tv.action.COMPANION_PATH`, `/tv/start/channel/<id>`), after putting the TV on the
  box. The Live-TV tile and the Menu long press resume `/tv/live`. The channel watched last (owner 2026-12-04: „zeigt
  immer den ersten Sender“) comes first in the guide's focus, the full-screen Start and the API (`last`):
  `LiveTv.lastChannel()` = the one Navi started (`plugins.swisscomtv.lastChannel/At`) or a newer one the Swisscom UI
  tuned itself, read from its log through the box shell (`tl.ConferenceModeHelper … loadUniversalSport(…
  channelId=<id>`, measured on the box; the zapping banner's `current line-up channelId` comes before the tune). A cold Swisscom UI drops intents until
  `setReady(true)`: the plugin watches those two log tags through the box shell and resends (measured: warm ≈ 0.3 s,
  cold ≈ 3.4 s to the tune). Now/next and logos come
  from Swisscom's public guide backend (`services.sg101.prd.sctv.ch`, same ids as the box), only while Ansehen is
  visible, ≤ every 5 min. Never bind `com.swisscom.*` services, never read Swisscom's private DBs/PropertyContentProvider.
  The box's own logo files (TV library file provider, READ_CONTENT granted) have no known file names; see
  `docs/plugins.md`.
- **External sources (owner, 2026-11-21):** "Konsolen" became "Externe Quellen" (`sources[]` with `category`
  console/player/other/live — `live` = Live-TV as an HDMI source, owner 2026-11-27, parity with Tizen); Spielen shows consoles.
- **Waking the Switch 2 (owner, 2026-11-26):** neither CEC nor the network wakes it, only a Joy-Con's BLE call from a
  bonded address. The box cannot send that (Android picks its own random address), so an ESP32 in Home Assistant does it
  (ESPHome; it learns the call itself: "Weckruf lernen", then HOME on a detached Joy-Con 2). Navi presses its HA button
  (e.g. `button.switch_2_wake`) before it switches the TV (`sources[].wake`, chosen on the phone page,
  `HomeRepo.wakeBlocking`). A box-only experiment was reverted after the research (docs: alexvnesta/switch2controller,
  "unbonded address does not wake").
- **Fairy idle (owner, 2026-11-21):** bored after 60 s (a trick every 5–9 s: loop, figure eight, spiral, pirouette,
  into the distance); after 120 s she shrinks where she is behind the UI (negative z), rising a little, flashes like a
  shooting star and is gone; the loop stops until a key, then she flies in from the side. Normal blending over the light
  pages, additive over the dark ones (`FairyLayer.brightBackdrop`). Body: a white glowing ball; long slender upper wings (mockup); soft rim-less ghost
  wings for motion blur. **She waits until the start is calm (owner 2026-11-28: „bis das UI geladen ist … die Fee noch
  nicht zeigen, da sie sonst laggt“, then „Navi fliegt immer noch rein und dann lägt's“: on the Q60R she came with
  Start's cards and hovered through the pages built ahead):** at a cold start and when Navi comes back with Start still
  loading, `FairyLayer.held` keeps her out of the picture with her loop stopped while `host/StartWarmup` runs: (1) Start is loaded
  (`StartScreen.loading`: every card's first answer — a summary, nothing or a failure, `SummaryPoller.answered` — and its
  pictures decoded and drawn, art cards too), (2) the pages are built ahead (`Prebuilder.idle`: the prebuild waits for
  (1), then runs while she waits, every page queued at once, 30 ms pauses) and (3) `host/CalmWatch` saw 500 ms without a
  frame over 50 ms (the prebuild rests meanwhile); at most 20 s. Then she flies in from the side and her call comes with
  her (`Sounds.greet`). Keys work meanwhile but do not bring her; another page (wizard, deep link) releases her. **With
  the fairy off the warm-up runs too** (owner 2026-12-04: „Startbildschirm stockt beim ersten Navigieren im Fokus-Skin“
  — the first key landed in a page built ahead on a timer): nothing is built ahead before (1), then the pages at the
  normal pace, no calm wait. Log lines `warmup: Start ready after <ms> ms`, then `warmup: calm after <ms> ms (start
  <ms>, prebuild <ms>)` (fairy off: `warmup: pages built after …`; or `not calm after … going on`). Emulator with demo
  data: Start ≈ 530 ms, pages ≈ 2.0 s, calm ≈ 2.5 s. Fokus's Start bakes each card's colour field once its picture is
  there (`PageHost.warmBackground`) and follows the focus after a 250 ms rest. A live card's newer picture replaces the shown one once decoded (no placeholder between).
- **Fairy off** (Einstellungen → Fee → Fee zeigen, `fairy.enabled`; stored off in a fresh install's preset): no fairy anywhere, no fairy
  sounds (no call at start or on the Menu key), messages become a toast (overlay bubble without her over other apps);
  the focus shows through the rim and glow alone.
- **Subpages are built ahead** in idle time after start (Ansehen, then Zuhause, Spielen, Musik, Einstellungen and Suche;
  `host/Prebuilder`: one step per idle moment — build, data,
  background and the pictures the page warms (`Screen.warmPictures`: Spielen's console arts), record, one GPU
  frame; it waits 1 s after a key, while the fairy flies and while Start loads or calm is measured, hurries (30 ms
  pauses) while the fairy waits for the pages, and rests while Navi is stopped), so their first opening does not stall.
  Its steps run in idle handlers, which the looper's message check does not see: with `debug.strictMode` each reports
  itself (`slow idle step <ms> ms: prebuild <page> <step>`).
- **UI resolution:** the box's graphics plane is 1920×1080 (`ro.surface_flinger.max_graphics_*`, read-only); the
  display hardware scales it to 4K, video uses its own 4K plane. A 4K UI is not possible on this box.
- **HA access:** a dedicated non-admin, local-only HA user "Navi TV" with its own long-lived token, stored only on the
  box (`tools/ha_provision.py`). Over https the system's trust store comes first (chain and host name); only a
  certificate it does not trust (a self-signed LAN HA) is pinned on first use (`wsCertSha256`), and one that validates
  clears an old pin, so a renewed public certificate keeps working (review 2026-11-28; same in the Tizen app). A scene
  runs only what the home plugin allows as one (`HomeControl.sceneProblem`: scene, script, automation, button,
  input_button, input_boolean, light, switch with their natural service), at `PATCH /config` (400) and at run time.
- **Control API:** a local HTTPS API and `/mcp` on the box (`docs/api.md`): own TLS key in the keystore, one token
  per client from pairing (TV shows "Zulassen", revocable under Einstellungen → Dienste & Zugänge); optionally behind a reverse proxy
  with a valid certificate (config `api.url`). Phone setup via QR code (own QR encoder `ui/Qr.kt`). `PUT /api/v1/secrets` only with the admin token;
  the config keys a token travels to (addresses, pins) are protected by the plugins' own declaration (`Field.address`,
  `Plugin.protectedKeys`), also through `navi_setup_input` (secrets, addresses and protected keys only with the admin
  token, which is kept as its SHA-256); a pairing prompt comes only while Navi is in front (else when it is next
  opened). Hardened like the Tizen app (review 2026-11-28, docs/api.md → Authentication): no-store/nosniff/no-referrer
  on every answer, the phone page's CSP and X-Frame-Options, a foreign `Origin` refused (API, MCP, the phone page's
  POSTs), the IP allow-list never for a browser, 60 requests per 10 s and 20 failed logins per minute per address
  (429), "internal error" for a 500, every route's arguments in `ApiArgs`. Subpages and playback open only through
  MainActivity's non-exported alias `.Internal` (`MainActivity.internal`): another app's intent extras open pages only.
  **Everything is controllable (owner 2026-11-24: „komplett alles … API und MCP“)** for Home Assistant (REST) and
  agents (MCP, typed schemas in `api/McpTools`): `play` (query/itemId/continue/series+next, resumes without the
  question unless `fromStart`, audio/subtitle wishes), `GET/POST /player` (`player/PlayerRemote`: the remote's and
  the menu's own functions), `navigate` (a page's views, an item's details, a settings category, back, home — home
  and the key `menu` also leave the wizard, which keeps the remote's Menu key for its key test), `keys`
  (Instrumentation into Navi's own windows only; `menu` = Start), `tv/power|volume|state` (`system/TvControl`: the TV
  plugin's `TvRemote` calls, HDMI-CEC to switch on, `tv.powerOffBox`), admin-only `POST/GET/DELETE /clients` (tokens
  without the TV prompt). Arguments are checked in one place (`api/ApiArgs`, JVM-tested); errors `{ok:false,error}`
  with 400/404/409; `/play`'s 404s are in the box's UI language (a voice assistant says them).
  **Switchable (owner 2026-11-24):** Einstellungen → Dienste & Zugänge → „Steuerung von aussen“: „REST-API“ (`api.rest`)
  and „MCP für KI-Agenten“ (`api.mcp`), on by default, effective at the next request. Off: every `/api/…` route but
  `GET /api/v1/health` (reports `rest`/`mcp`) answers 403 `{ok:false,error,code:"disabled"}` — the admin token too;
  `/mcp` answers JSON-RPC error -32003 (`data.code` "disabled") at HTTP 200 (some MCP clients hang on HTTP errors).
  `api.*` can't be changed over the API: the way back is the TV or adb (AdminReceiver). Always open: `/setup`, plugin
  login callbacks. Paired tokens stay.
  **Library for agents:** `GET /library` (search/filters, genre by id or name; `resumable` and `sort=played` need
  `kind`), `/library/genres`, `/library/continue`, `/library/item/<id>` and MCP `navi_library_search|genres`,
  `navi_continue_watching`, `navi_item_details` browse read-only through `MediaRepo` (docs/api.md → Library); a series'
  last played date comes from its episodes (Jellyfin keeps none on the series).
- **Settings** (`docs/design.md` → Einstellungen; one model `settings/SettingsModel`, drawn as the design's split
  lists by `ui/pages/Settings.kt`): Allgemein (language, Bedienung → Startseite, Bereiche: one switch per area but
  Start and Einstellungen → `ui.navHide`, Ansehen goes with its last section; Menu key, power-on, wizard, phone page),
  Fee (id `look`: the fairy), Klänge, Ansehen (player, track defaults), Musik (apps), Apps (hidden ones), Quellen, Zuhause, Dienste &
  Zugänge (plugins with status and login expiry, paired clients, „Steuerung von aussen“), System (Navi's version with
  its build date, „Navi als Startbildschirm“ where the vendor allows; Android's version, security patch and the
  kernel's version, each with its build date — owner 2026-12-05, `SettingsHost.platform()`, `system/SystemInfo`, the
  kernel by uname(2) since SELinux keeps `/proc/version` from apps —, Android settings; API addresses; „Entwicklung“).
  The lists scroll so rows that only read show again when the focus comes back near them (`ScrollList.reveal`).
- **Fairy messages** (`/fairy/say`, MCP `navi_fairy_say`): bubble in Navi, overlay window over other apps.
- **Notifications, the bell (owner 2026-12-04; drafts `docs/design/benachrichtigungen/`):** the first header tool in
  both designs, always shown, in the accent with a dot while unread (owner 2026-12-11, A + D; others' titles count
  under „Alle“); OK opens a compact list (a newer Navi first under „Navi“ with „Jetzt
  aktualisieren“ — the sideload build's self-update —, problems under „Dienste“, then „Jetzt
  verfügbar“: a requested title became available — no „neue Anfrage“, requests are auto-approved; filter „Meine · Alle“
  only when the Seerr account sees everyone's; „Alle löschen“ without asking, problems stay until the service is back).
  Opening marks read; Back returns to the bell; nothing ever pops up. Problems only from configured services (login
  expired, remote access cut, library/Home Assistant/Seerr unreachable). Per profile in `files/notifications.json`,
  30 days; a profile's first sync takes what is available as known. Polled at start, profile switch, opening, and every
  5 min while Navi is in front (`content/Notifications*`; the skins draw only the bell and the panel:
  `ui/kit/BellTool|NotifyBell|NotifyPanel|NotifyRows`, `FocusNotifyPanel`, `ClearNotifyPanel`). `GET/DELETE
  /api/v1/notifications`, MCP `navi_notifications`. Seerr's „available“ and permission fields are built from its
  source and not yet checked against the owner's server.
- **Debug tools (owner, 2026-11-24: "Debug-Menü, das Framerate etc. zeigt, und eins für die neu gezeichneten
  Bereiche"):** Einstellungen → System → Entwicklung, config `debug.*`, all off (then nothing is registered).
  Leistungsanzeige (`debug/PerfOverlay`: rendered frames per second — 0 when idle —, janky, p50/p90/max, GPU, CPU,
  PSS + graphics, page and views; a sub-window that is never focused and not counted; FrameMetrics on a worker), Neu
  gezeichnete Bereiche (`debug/DirtyRegions`: Navi's own flashes of every invalidated view via the root's
  `onDescendantInvalidated` — HWUI's `show_dirty_regions` shows nothing on the emulator; read frame times with it off),
  Überzeichnung (HWUI overdraw for all apps via the box shell `setprop` + SYSPROPS poke; not persistent).
  Main-thread check (owner 2026-11-27: „Das Laden von Informationen soll immer unabhängig vom UI in einem eigenen
  Thread laufen“; adb/API only, no row): `debug.strictMode` (read at process start, so it applies at the next one) =
  StrictMode (disk, network, unbuffered I/O; tag `StrictMode`) plus every main-looper message of
  `debug.slowMessageMs` (16; 3 on the emulator, whose CPU is several times the box's) or longer with its stacks sampled
  (tag `NaviStrict`; `debug/StrictChecks`) plus every key press with the focus it found and where it ended (tag
  `NaviKeys`: lost presses); `debug.libraryDelayMs` (e.g. 400) makes the demo library answer as slowly as the box's
  Jellyfin over the LAN, and the home's rooms and scenes (keys pressed while data arrives). Release stacks: `retrace` with the build's `mapping.txt`.
- **Pages (spec `docs/design.md`):** `theme/` (Theme: the design's tokens from `assets/designs/<id>/design.json`, parsed once,
  px × screen/canvas, Navi's own colours and radii in `tokens.colors/radii` — nothing in `ui/pages` writes its own;
  ThemeArt: page backgrounds baked once, gradient + art at 24 %). `ui/pages/ClearKit`: which page a key is, the
  background behind it, the header tools. Start, Ansehen (library, Alle, Genres, film and series details, episodes, Liste,
  Live-TV), Apps (the stage and „Deine Apps“), Musik (library, grids, album/playlist/artist, full-screen player), Spielen (consoles in the scene with their
  games — owner's renderings 16/17 —, sources, details, HDMI view), Zuhause (Übersicht: up to six favourites, the
  scenes as picture cards — owner 2026-11-28: „Können wir die Szenen auch einfügen?“; OK runs one, a `confirm` one asks
  on its page — and the rooms, a `ScrollLayer` that scrolls the rooms up under the scenes while a room has the focus;
  Alle Geräte: every device in room columns, sort and „Nur eingeschaltete“; a room's devices, light/blinds/heating
  controls with „☆ Zu Favoriten“, the favourites' edit page (adds through „Alle Geräte“ and „Szenen“), scenes with
  „☆ Zu Favoriten“ and their confirmation; owner 2026-11-24, renderings 06–08: OK on a device always opens its control
  page, never toggles), Einstellungen, Suche (keyboard, live
  hits, recent searches) and the profile picker (I1; the accounts are in Dienste & Zugänge), each a `StackScreen` of views. Subpages (wizard, phone, setup,
  pair: `host/Subpages`, `ui/subpages/SubpageScreen`) are on the dark gradient at the design's 112 px margin,
  without the header tools, with their own glass buttons. Focus = the element's own rim (light 4 px + dark edge) on
  cards, pictures and rows; controls (buttons, pills, tabs, „‹ Zurück“, header tools) show the „Lichtsaum“ (owner
  2026-11-25, variant B: light fill, 2 px line, soft baked glow, faint shadow; `FocusItem(seam = true)`); no scale.
  Back goes up first: from below a view's chooser (section switch, view segment, season, tab) Back sends its list to
  the start and the focus to the chooser, the next Back leaves (`StackPage.backToTop`); `defaultFocus()` is a pure
  query and `focusDefault()` the action (a stand-in holds the focus until a recycling row is laid out); lists and grids
  reach `CONTENT_BOTTOM`, where a row that does not fit fades out (`ui/kit/EdgeFade`, owner 2026-12-05: one scroll fade
  on every overflowing surface, Musik's; docs/designs.md), the guide shows whole rows; long lists in `RecyclingGrid`,
  rows beyond five cards in `RecyclingRow`. Data only through `content/` repositories (MediaRepo, MusicRepo, GamesRepo,
  HomeRepo, LiveTvRepo, SearchRepo; one `AsyncCache`; pages get an `AreaStatus`, never a plugin; the API uses the same
  repositories; Home Assistant states are pushed (`HomeRepo.watch` while a view shows them), never polled); playback through
  `player/Player.play`. Measured on the emulator (2026-11-24): every page 0 janky frames, p99 ≤ 12 ms; PSS on Start
  ≈ 58.5 MB; the box is still the reference (not measured yet).

- **Releases (owner, 2026-11-21):** GitHub Actions builds every push and publishes a release with the signed APK for
  tags `v*`. Own release key with v3 key rotation from the old debug key (`signing/lineage.bin`); a TV with a
  release-signed Navi accepts only release-signed updates. Other TVs: `scripts/install.sh` or the release's APK (the
  in-app „Auf anderem Fernseher installieren“ is gone, owner 2026-12-04: „unnötig“). See `docs/install.md`.
  Friends sideload, not Play (owner 2026-12-05: „Sideload ist bei den TV-Boxen auch immer möglich? Dann nicht Play
  Store, sondern im Repo via CI GitHub das APK bauen und releasen für Sideload.“): `.github/workflows/build.yml` runs
  Go's and the JVM unit tests before the APK; a tag's release carries `navi-<tag>.apk`, `navi.apk` (the stable link
  `releases/latest/download/navi.apk` for Downloader on the box) and `SHA256SUMS`, notes = the commits since the last
  tag. The secrets `NAVI_KEYSTORE_B64`, `NAVI_KEYSTORE_PASS` (+ optional `NAVI_KEY_ALIAS`) are the owner's to set
  (`docs/install.md` → Releases); an agent never reads the key or runs `gh secret`.
  **Navi updates itself** (owner 2026-12-05: „Können sich Sideload-Apps automatisch updaten?“ → „ja go“; the sideload
  build only, `app/src/full/kotlin/…/update/` + `app/src/full/AndroidManifest.xml`, the Play build a stub; docs/install.md
  → Updates): a release also carries `version.json`; a daily check (`update.lastCheck`), download into the cache,
  SHA-256 + package + versionCode + signer lineage checked, then the box shell (`pm install -i` Navi in a `setsid`
  session, `am start` when Navi was in front), else PackageInstaller (silent when Navi is the installer of record),
  else Android's „Unbekannte Apps installieren“ once, else the Downloader address. By itself (`update.auto`, default
  on) only the quiet ways, only when nothing plays and nobody pressed a key in Navi for 10 minutes (in front on a page,
  not a subpage, or behind another app); otherwise the bell („Navi 1.53 ist verfügbar · Jetzt aktualisieren“) and
  Einstellungen → System. „Aktualisiert auf Navi x“ once after any update (`update.seenCode`, `update/Updated`).
  `update.source` (a local test server) works in debug builds only.
- **Google Play (owner 2026-12-05: „abklären, was noch nötig ist … möglichst schnell releasen“; `docs/release/`):**
  `./gradlew -Pnavi.play bundleRelease` builds the Play build: the same app without the box shell (`BoxShell` never
  ready), the Menu key's accessibility service, WRITE_SECURE_SETTINGS, the overlay, the HOME alias, power-on and the
  plugins `cec`, `swisscomtv`, `psn`, `nintendo` (Spotify: the owner's decision, docs/release/play-store.md → P8; `app/src/play`: its manifest overlay, plugin `Catalog`
  and a banner with the name; the sideload's catalog is `app/src/full`), leanback required, the wizard's „Beispiele
  ansehen“ (sets `ui.demo`; Einstellungen → Allgemein → Einrichtung → „Beispielinhalte“ turns it off; the demo stands
  in only for capabilities the build has) and the privacy policy's URL in Einstellungen → System (`-Pnavi.privacyUrl`). `BuildConfig.PLAY` gates the rest. It
  signs with the upload key of the git-ignored `keystore.properties` (`keystore.properties.example`). Without the
  flag nothing changes: the one sideload APK. Store texts, privacy policy, declarations, graphics
  (`tools/storeshots/`) and the checklist: `docs/release/play-store.md`.

## Build, install, measure

**Setup on a new Mac (owner, 2026-11-23: "alles so festhalten, dass es klar und einfach reproduzierbar ist"):**
`scripts/setup.sh` once (Homebrew JDK 17 + Android SDK + adb + emulator + the "NaviTV" device with the Mac keyboard
enabled); README "Develop on a Mac" is the reference — keep it and the script in sync when tools change.

**Where to test (owner, 2026-11-22: "nicht immer den TV nutzen"):** UI work on the Android TV 12 emulator on the Mac
(`scripts/emulator.sh`, with a window, serial `emulator-5584`, same 1920×1080 @ 320 as the box; `DEVICE=emulator-5584
scripts/deploy.sh`). The box and a real TV only for what needs them (Swisscom app, CEC, Menu key, power-on,
performance numbers) and for final checks (`docs/device-checks.md`); the owner's rules for them: `CLAUDE.local.md`.
Scripts take the device from `DEVICE`, else `NAVI_BOX` in the git-ignored `scripts/local.env` (never a default
address in a tracked file).


```
scripts/deploy.sh [--start] [--no-build]   # assembleRelease → install → cmd package compile -m speed → appops
scripts/measure.sh [pkg component]         # cold/warm start (median), PSS, gfxinfo during D-pad moves, CPU
python3 -I tools/fetch_icons.py            # Material Symbols (Apache-2.0) → res/drawable/ic_*.xml
python3 -I tools/design_sync.py [repo]     # the design's tokens + art from the design repo (sips only)
java tools/consolecards/ConsoleCards.java  # consoles: art/sources/<id>_4k.png → assets/sources/<id>_card.jpg + _wall.jpg
tools/consoleshot/consoleshot.sh           # Spielen: art/sources/<id>_render.png → assets/sources/<id>_shot.png (swiftc)
tools/weather_art.sh                       # Start's weather pictures: art/weather/<id>.png → assets/weather/<id>.jpg (sips)
./gradlew :plugins:jellyfin:testReleaseUnitTest :plugins:spotify:testReleaseUnitTest :plugins:homeassistant:testReleaseUnitTest
tools/jellyfin_check.sh [login|--write]    # the Jellyfin plugin against a real server (JELLYFIN_URL; token ~/.config/navi/jellyfin_token)
DEVICE=emulator-5584 tools/emulator_jellyfin.sh   # the emulator's Navi on the real Jellyfin (token via adb only)
./gradlew assembleRelease                        # the one APK (builds the Go library first: Go + NDK of scripts/setup.sh)
./gradlew :core:testReleaseUnitTest :app:testReleaseUnitTest :plugins:tailscale:testReleaseUnitTest
. scripts/env.sh; go test -C plugins/tailscale/go ./...   # the Go node (one test runs a whole tailnet in-process)
plugins/tailscale/go/licenses.sh                 # licence texts into the APK after a Tailscale bump
tools/tailnet_dev.sh up|key|approve|nodes|down|clean     # Headscale + peer "media" on the Mac (build/tailnet-dev)
python3 -I tools/demo_media/demo_media.py fetch|serve     # the demo library's streams for the emulator's player
```

- The scripts share `scripts/env.sh` (JDK 17, `ANDROID_HOME`, adb). `deploy.sh` prints the dexopt state;
  `measure.sh` refuses an uncompiled Navi (`status=speed`; `NAVI_UNCOMPILED=1` overrides) — the read-only emulator
  instances run from the APK.

- Gradle 8.14 wrapper, AGP 8.13.1, Kotlin 2.2.20, JDK 17 (Homebrew `openjdk@17`, keg-only; `deploy.sh` finds it), `ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`
  (`local.properties` is git-ignored). Release builds are minified (R8) and signed with the local debug key
  (`~/.android/debug.keystore`), so updates install over each other.
- Package `ch.pburkhalter.navitv`, minSdk 29 (Android 10, owner 2026-12-11 for a friend's box; newer APIs behind
  `SDK_INT` checks, pictures cut by `Images.cover`; docs/install.md → Android 10 and 11), targetSdk 34. APK ≈ 19 MB (2026-11-28: 12 MB Tailscale's Go library for
  two ABIs, compressed; ≈ 1.4 MB the design's art, 1 MB console pictures, 1.3 MB weather pictures, 1.5 MB music).
- Measure cold starts only when the box is calm (`/proc/loadavg` < 1.2); right after an install, package scans and
  GMS make it 2× slower. Compare against TVAppLaunchR in the same run.
- Provisioning (never print secrets): API token `~/.config/navi/api_token` → `AdminReceiver` (see `docs/api.md`);
  HA token via `python3 -I tools/ha_provision.py --ha <url> --device <box>`.

### Measured on the box (2026-11-21, `scripts/measure.sh`)

| | TVAppLaunchR (baseline) | Navi |
|---|---|---|
| Cold start (TotalTime, median) | 747 ms (450–889 under load) | 339 ms (312–372 under the same load) |
| Warm start | 187 ms | 89–116 ms |
| PSS on Start | 65 MB | 52–54 MB after a cold start; up to ~70 MB when Android adds swap-chain buffers (2–4 × 8 MB) |
| Frames while moving focus | 100 % janky, p50 150 ms | 0 % janky, p50 8 ms, p99 15 ms |
| Fairy hovering (25 fps) | — | ≈ 15 % RenderThread + 3 % UI + 9 % SurfaceFlinger of one core |
| Idle (fairy away) | — | 0 % |

Re-measured later on 2026-11-21 (with the first design, sounds, music, Spotify/PSN/Nintendo; box load 1.35):
cold start median **565 ms** (453–934, 7 runs), focus moves 0 % janky (p50 9 ms, p90 11 ms), **PSS 133 MB** on Start
(swap PSS 11 MB). The PSS jump from ≈ 53 MB was a to-do then: the background cache (`Backgrounds.cached`/`trim`),
prebuilt pages with their images, SoundPool and the music player. Since 2026-11-24 Navi trims in `onStop` (it stays
resident behind the API's foreground service, so Android never sends UI_HIDDEN/BACKGROUND): every page's pictures but
Start's, the image cache, app art and the backgrounds except Start's (one `trim:` log line); the prebuild and page
`onShow` wait until Navi is in front again. Not measured on the box yet: the one design, the live cards, the fairy's
wait and the trim all came after the last box run (review 2026-11-28, perf 3). Open device check (docs/device-checks.md):
cold/warm start, PSS on Start after a cold start and after a round of every page, Netflix and back, gfxinfo over the
live cards, Alle Filme and the guide; re-open the PSS to-do if Start is still far above 52–54 MB.

## Architecture

Single activity, screens are view trees in a `FrameLayout` (no fragments). Views are built in code (no XML inflation).
Gradle modules: `:core` (plugin API), `:plugins:*` (one per service), `:app` (UI, fairy, API). Details:
`docs/plugins.md`.

```
core/                      Plugin.kt (capabilities: MediaLibrary, MusicService, HomeControl, LiveTv, GameService,
                           MediaRequests in Requests.kt,
                           SourceControl, TvRemote, SetupFlow, Field (+ address), protectedKeys, hasSetup; the "none"
                           convention), Media.kt (library + playback models), Library.kt (MusicKind/Feature/Control,
                           Room, DeviceKind, HomeFeature), I18n + t(), Bg, net/ (Http: headers, maxBytes, deadline,
                           followRedirects, requireOk's StatusError/Unauthorized; WebSocket (RFC 6455); Tls: pinning,
                           sha256Hex; Json; Auth: AuthExpired, LoginState, Renewal (one shared token renewal); OAuth: PKCE, forms; Errors: a failure in the
                           UI language) — the plugin contract only
plugins/jellyfin           Quick Connect, the full library, native playback (PlaybackInfo, reports), moonfin://
plugins/spotify            Web API (2026 Development Mode limits), PKCE login, Connect devices
plugins/homeassistant      states pushed over one WebSocket (subscribe_entities), REST actions, DeviceKind per domain,
                           areas read by itself (user "Navi TV")
plugins/samsungtv          inputs via IP Control (IpControl.kt, :1515) + remote keys via wss :8002; pairs both
plugins/cec                "box" source: HDMI-CEC One Touch Play through the box shell
plugins/swisscomtv         live TV: channels, companion-path intents to the Swisscom UI, now/next from the public guide
plugins/seerr              requests (H2): search beyond the library, request, my requests, problems; Quick Connect login
plugins/psn, nintendo      consoles' presence and recently played
plugins/tailscale          Tunnel (idle unless signed in): go/ (tsnet node, JNI, build.sh, licenses.sh),
                           TailnetService (:tailnet), TailnetLink, TunnelRouter + TunnelRules, TailscalePlugin
app/src/main/kotlin/ch/pburkhalter/navitv/
  NaviApp.kt               process start, once (config → I18n → Ui → Images → BoxShell → plugins)
  MainActivity.kt          the window's views (background, pages, header tools, fairy), keys and Menu key, lifecycle
                           (pages show from onResume), memory trim on stop
  host/                    Screen (art, fullscreen, headerDown, crumbs, sections: the design-neutral Section/Sections a
                           design's header draws) + PageLayout, PageHost (what pages may use), Pointer
                           (mouse/touch → focus and OK), Navigator (pages, history, one-shot pages; JVM-tested),
                           BackgroundController, Prebuilder, CalmWatch (the fairy's calm start), Ticker (minute/hour),
                           Subpages (wizard, phone, pair, setup), SettingsHost, UserActions (console start, app
                           launch with the live-TV rule, playback for the API)
  nav/                     Nav.kt (destinations, availability, Ansehen's sections, Start's entries), Routes.kt (subpage
                           keys, Routes.setup / setupOrNull, parse)
  theme/                   Designs (registry, the one place naming a kit), DesignKit (what a design provides, incl.
                           sectionHasFocus/sectionPart for Back), Theme (the current design's tokens,
                           modes; Theme.get), ThemeArt (the baked page backgrounds; Fokus's colour field), StageArt
                           (the Apps page's live TV stage in Fokus: STAGE over the field)
  content/                 MediaRepo, MusicRepo, GamesRepo, HomeRepo (rooms, pushed states, optimistic actions, blocking
                           variants for the API), LiveTvRepo (+ the channel watched last), RequestsRepo (Seerr, H2),
                           Notifications (+ Model, Sources, Text: the bell), ProfileAdd (adding a profile), AppsRepo (+ AppsModel: the Apps page's
                           apps, order, hidden ones, Navi's launches), SearchRepo, AsyncCache (the
                           one cache), AreaStatus, HomeText (device wording by DeviceKind); demo stand-ins DemoLibrary,
                           DemoLiveTv, DemoMusic, DemoGames, DemoHome, DemoRequests (handed out by PluginRegistry); ConsoleOrder (the console used last)
  summary/                 Summary.kt (DestinationSummary, SummaryAction), Summaries (one SummarySource per destination
                           on the repositories; HomeSummary's fullscreen slide), SpotlightSummaries (full-screen
                           Start), AppsSummary (the app used last), SummaryPoller (Start)
  settings/                the settings model (SettingItem kinds, SettingsCategory, SettingsModel: every row)
  plugins/                 PluginRegistry (the only place naming plugins; per-capability pick incl. demo stand-ins),
                           AppPluginHost (config + secrets + host functions for plugins)
  api/                     HttpServer, Api (REST v1), Mcp, Actions, ApiArgs (every route's arguments), Access
                           (principals, admin hash, origins, setup inputs, protected keys, addresses), Limits (per address),
                           WebSetup (/setup's facade) + setup/ (SetupPage, SetupSessions, SetupHtml, SetupSections,
                           SetupExtras, SetupSaves, SetupAssets), MusicFile, NotifyJson, Pairing, ImageProxy +
                           PublicFetch (SSRF-safe), ServerTls,
                           ApiService (FGS), AdminReceiver (adb only)
  keys/                    KeyService (Menu key; `capture` for the wizard), KeyRules (parsed keys.map, withRule),
                           PressClassifier (short/long/double), KeyGuardian (keeps it enabled)
  system/                  BoxShell + LocalAdb (own adb key, 127.0.0.1:5555), TvRouting (box/console → source plugin),
                           HomeApp, SystemSettings, SystemInfo (Build + uname for Einstellungen → System)
  data/                    Config (v6, typed accessors, debounced durable writes, flush; ConfigTypes: AppRef,
                           ExternalSource, HomeScene), Secrets, ConfigPatch,
                           JsonFiles (AtomicFile, *.bad-<ts>; moveInto for uploads), Images (own 2 threads, newest
                           first), DiskCache (40 MB of image bytes), Apps (labels, TV flag, category; art per tile, icons,
                           `app:<pkg>` pictures), Backgrounds (the baked backgrounds' cache: pages and items), Sun,
                           WeatherArt (Start's weather pictures)
  update/                  Updated („Aktualisiert auf Navi x“ once); the self-update itself is the sideload build's:
                           app/src/full/kotlin/…/update/ (Updater, UpdateRules, UpdateReceiver; tests in
                           app/src/testFull), app/src/play/kotlin/…/update/Updater (the Play build's stub)
  util/                    Idle (the one 10-min rule), TimeText, Greeting
  ui/                      shared pieces: Ui (metrics, Fonts, Colors, label), Glow (baked focus glows), GuideView +
                           GuideController (the programme guide), BackgroundView, Sounds/Music, Qr; the subpages'
                           glass: Glass, GlassCard, Buttons (PillButton, ChipButton), Grid, SetupPanel
  ui/kit/                  pieces any design may use, drawn only from Theme tokens: Basics (FocusItem rim/seam,
                           FixedLayer, ScrollLayer, BaselineText, Fitted, paints, Recycling, HoldsPictures, keys),
                           EdgeFade (the one scroll fade of ScrollLayer, ScrollList and RecyclingGrid),
                           RecyclingGrid, RecyclingRow, RecyclingList (lines of different heights), CoverGrid, RoundImage, MediaCard (+ Marks), HeaderTool, Glyphs,
                           MetaLine, ScrollList (+ SlotText), PillButtons (FButton, FRound), DateClock, INK_ON_LIGHT,
                           AppTile (an app's banner, the Fokus lift), StageCopy (the Apps stage's words)
  ui/stack/                the page stack for every design: StackScreen + SparePool, StackPage + StackHost (views, Back, sheets,
                           pictures; its back()/tabGroup()/heading() helpers still build Klar's views), Sheet (base),
                           ProfileAddSheet („Profil hinzufügen“, a design's Look)
  ui/start/                Start's layouts for every design: StartStyles (ui.startStyle; the kit supplies its live and
                           art cards), SpotlightStart (full-screen Start; its menu, dots, words and wallpaper in
                           SpotlightParts)
  ui/focus/                Fokus: FocusKit, FocusHeader (path, Screen.sections, tools, clock), FocusPages (the
                           registry) and the pages FocusHome*, FocusWatch* (+ FocusTabStrip: Filme/Serien's genre row), FocusMusic* (FocusMusicScreen), FocusPlay*,
                           FocusWatchDetails (FocusDetailsPage: the tabs) + FocusDetailsEpisodes (FolgenTab) +
                           FocusDetailsParts (lines, stills, season cards, AskSheet, FocusToast) + FocusEpisodeLogic
                           (JVM-tested), FocusLooksPanel (every „Darstellung“), FocusApps, FocusZuhause*
                           (Parts, Room, Lists), FocusSettings (+ FocusSplitPage with FRow, FocusSettingsPages),
                           FocusSearch, FocusProfile, FocusSubpages
  ui/pages/                Klar's look: its pages and views (their logic reused by Fokus): ClearKit (page per key,
                           backgrounds, HeaderTools), Components (TextButton, ChoicePill, BackButton, HeaderClock),
                           Controls (room/device cards, Slider, KeyButton, ListRow), ClearParts (TabGroup, StatusBlock,
                           LoadingBlock), Sheets (OptionsSheet, ConfirmSheet), ActionBar, SplitPage, Start
                           (+ LiveCard), Watch (+ WatchLibrary, WatchLive, WatchGenres, WatchDetails,
                           WatchEpisodes, WatchCells), Requests + RequestSheets (Anfragen, H2), Overview + ViewPanel
                           (the Darstellung panel) + LibraryView +
                           OverviewCells (Alle/Genres/Liste: Breitbild, Poster, Liste, Kompakt, A–Z), Music (+
                           MusicLibrary, MusicTracks, MusicPlayer + MusicPlayerControls; MusicForYou: Für dich;
                           MusicOutput: Audioausgabe, groups; MusicGuests: Gäste), Play, Home (+ HomePage, HomeShared,
                           HomeRooms, HomeFavorites, HomeScenes) + HomeViews (Übersicht with favourites, Alle Geräte,
                           edit page), AppsShared (AppsBase: the Apps page's behaviour for every design) + AppsPage
                           (Klar's), Settings, Search, ProfilesPage (the profile picker, PIN sheet, Klar's add look)
  ui/subpages/             SubpageScreen (dark gradient, glass, SubHeader), WizardScreen, SetupScreen, PairScreen;
                           wizard/ (WizardSteps: the step model, Step, one file per step group, WizardViews,
                           WizardArt, BoxGrant)
  fairy/                   FairyLayer (motion, particles, bubble, adaptive frame rate), FairySprites, OverlayFairy
  player/                  Player.play/warm (the one entry), Resolution + Reports (own thread), PlaybackSession (+ Engine,
                           Releases: one serial release, Timers), SubtitleController + Subtitles, Marks (intro skip, next
                           episode), PlayerActivity (lifecycle, keys, overlay), PlayerOverlay/Views (the design's
                           tokens), PlayerMenu + PlayerMenuViews (control bar, panels), PlayerPrefs + PlayerText
                           (track defaults, series memory, quality, speed, fit, labels, Info), Poster, DeviceCaps
                           (decoders, HDR, passthrough → PlaybackDevice), DemoMedia
  debug/                   DevTools, PerfOverlay, DirtyRegions, HwuiDebug (Einstellungen → System → Entwicklung),
                           StrictChecks (`debug.strictMode`, adb/API only)
art/                       design/ (the design's art), sources/ (the owner's console originals), weather/ (Start's
                           default weather pictures, without a town), music/
tools/                     design_sync.py, consolecards, consoleshot, soundgen, fetch_icons.py, weather_art.sh,
                           readmeshots, ha_provision.py, jellyfin_check.sh,
                           emulator_jellyfin.sh, demo_media/ (the emulator player's streams), tailnet_dev.sh + tailnet_dev/
                           (a dev tailnet: Headscale + peer)
scripts/                   env.sh (shared), setup, emulator, deploy, measure, install, sign
```

Config v6 (`files/config.json`, `GET/PATCH /api/v1/config`): `ui.language`, `ui.navHide` (destination keys),
`ui.startStyle` (`cards`/`design`), `watch.views.movies`/`watch.views.series` (the overviews per library: view, size,
sort, filters, `genres` = `row` for Fokus's genre row, `letters` = `off` without Fokus's A–Z bar; set in the Darstellung
panel), `watch.episodes.<account>` (Fokus's Folgen per profile: `look` list/pictures/seasons, `text`, `hideSeen`,
`newestFirst`, `seasons` covers/list, `seasonInfo` (Staffeln's details column, default true); a profile without one
reads the older `watch.episodes` itself), `ui.demo` (demo stand-ins for every area
whose plugin is not ready; `debug.demoConsoles` 1–4 how many demo consoles, default 3), `play.look` (Fokus's Spielen: `carousel`/`list`),
`ui.demoMedia` (the demo streams' base URL), `fairy`, `start` (Start's entries: top-level pages and Filme/Serien, `Nav.startKeys`; a patch with another section or an unknown key is
`400`), `location.lat/lon/name` (sun; `name` = the place on the Zuhause card),
`apps.order`/`apps.hidden` (the Apps page: packages; seeded once from the old `watch.apps`), `watch.library`,
`music.apps`, `sources[]` (`category`, `source` = `"<plugin>:<id>"` e.g.
`samsungtv:HDMI3`, `caption`, `hint`, `wake` = a Home device that wakes it first), `tv.plugin`,
`box.source/shellAuthorized/showOnOpen` (default true: opening Navi puts the TV on the box), `keys.enabled/map`,
`setup.done`, `home.weather` (Start's weather entity, "" = the home's first), `home.scenes` (`service` = the home plugin's opaque action, `""` = its natural one),
`home.favorites` (Zuhause's favourites: entity ids of devices and scenes in order, at most 6; phone page orders them), `guests.ssid` (Musik → Gäste's
Wi-Fi; its password is the secret `guests.wifi`), `plugins.<id>` (e.g.
`jellyfin.url/userId`, `samsungtv.host/certSha256/ipPort/ipCertSha256`, `swisscomtv.channels/paths/logo/epg`), `api`,
`watch.player` (`navi`/`external`), `watch.library`/`watch.liveTv` (plugin
ids), the player's defaults `watch.audioLanguage`/`subtitleLanguage` (ISO 639-1, "" = original / Navi's),
`watch.subtitleMode` (`default`/`always`/`forced`/`off`), `watch.rememberPerSeries`, `watch.subtitleSize`/
`subtitleBackground`/`subtitlePosition`, `debug.perfOverlay/dirtyRegions/overdraw/strictMode/slowMessageMs/libraryDelayMs/demoConsoles`, `update.auto`
(default true)/`lastCheck` and the self-update's bookkeeping (`found`/`foundAt`, `installing`/`installingAt`, `relaunch`,
`failed`, `seenCode`; `source` in debug builds only). Typed accessors in `Config` own each default and validation.
Saving: `save()`/`changed()` only request a write (one writer thread, 350 ms debounce); `flush()` before killing the
process. Config and secrets go through AtomicFile; a file that does not parse is kept as `*.bad-<ts>`, never
overwritten; there are no migrations any more (a file below v6 is put aside).
Secrets (`files/secrets.json`): `api`, `guests.wifi`, `jellyfin.token`, `homeassistant.token`, `samsungtv.token`,
`samsungtv.ipcontrol` (and the music/game logins); copy-on-write, published only after a successful write.

## Languages

All code, comments, logs, REST/MCP texts and errors are English; the UI is multilingual (English, German).
- **Format** (same as the Tizen app): flat JSON, key → text, one file per language. App texts in
  `app/src/main/assets/i18n/<lang>.json`; each module keeps its own in `<module>/src/main/assets/i18n/<id>/<lang>.json`
  (`core`, and every plugin under its plugin id). Keys lowercase, dot-separated by area (`wizard.menu_key.title`),
  positional placeholders `{0}`, `{1}`; plural-ish cases get their own keys (`time.month_ago`/`time.months_ago`).
- **In code:** `import ch.pburkhalter.navitv.core.t`, then `t("play.recent", name)` (plain replacement, no
  `String.format`). Plugin `name`/`description`/`fields` that contain text are getters (`get() = t(…)`). Dates via
  `I18n.date(ms)`, numbers with `I18n.locale`. Never call `t()` with a computed key; the key check greps literals.
- **Loading:** `I18n.init` runs once per process (from `Config.load`, before the defaults, which are localized):
  override `ui.language` ("" = automatic) → system language if a bundle exists → English; a missing key falls back to
  English, then to the key (logged once). German loads only the German files (English is read on the first miss).
- **Switching:** Einstellungen → Sprache lists Auto plus every `i18n/<lang>.json` by its `language.name`; a change is
  saved and „Jetzt neu starten“ relaunches Navi (CLEAR_TASK + killProcess). Texts are built once, so nothing switches live.
- **Adding a language:** add `<lang>.json` next to every existing `en.json` (app, `core`, each plugin) with the same keys
  and `language.name`; nothing else changes. Only the accessibility service label lives in `res/values*/strings.xml`.
- The phone setup page (`/setup`) and texts a remote frontend shows (plugin status, HA tile states, `games` hints)
  come in the box's UI language; agent-facing API/MCP messages stay English.

Performance rules (keep them when adding features):
- **Fairy = retained sprites.** Each part is a tiny view whose display list is recorded once; a frame only changes
  RenderNode properties. Never invalidate `FairyLayer` itself, never toggle child visibility (alpha only).
- **Adaptive frame rate:** 50 fps only while she really moves (a flight until she is within 6 dp of the target, faster
  than 120 dp/s, exiting, dashing, a trick; sparkles alone stay at 25 fps), 25 fps while hovering; after 120 s idle the fairy vanishes and the
  loop stops (0 % CPU); any key brings her back. Each frame also costs SurfaceFlinger a GPU composition
  of the 1080p graphics plane (the HWC uses CLIENT composition), so fewer frames is the biggest lever.
- **Backgrounds are baked:** the design's gradient with the page's art at 24 % in ONE HARDWARE bitmap per key
  (`theme/ThemeArt`, `data/Backgrounds`), so a frame draws one full-screen texture and no overlay views. Only the
  subpages' dark gradient gets a 1/8-size blurred copy for their glass (`Glass`, recorded in its own RenderNode; a
  subpage re-records its glass only when that copy changes). Sizes by `ThemeArt.bakeScale` (Klar's art ⅔, an item's
  picture ½, Fokus's blurred fields ⅓ of the screen); local art bakes on `navi-bake`, an item's picture on its own two
  `navi-bake-item` threads (never behind the network on `Bg.io`), both below the UI's priority; item backgrounds share
  a 6 MB budget (Fokus: one per Start card). A page that follows its selection bakes ahead what it will show
  (`PageHost.warmBackground`) and waits for the focus to rest before it crossfades.
- **Nothing loads on the main thread** (owner, 2026-11-27): files, assets, preferences, binder calls to the system
  (package manager, settings provider, audio service) and the platform player's own event work run on workers:
  `Bg.io` (network), `Bg.cpu` (short local work — a bake, a small file, a binder call — one thread, in order, never
  behind the network), `Bg.flows` (long waits), the players' `PlayerThread` (`MediaPlayer`s are made there, so their
  events and routing work stay off the main thread). What the UI needs at once is read ahead and kept in memory:
  `NaviApp` warms the secrets, the design's tokens (`Theme.warm`), the weather pictures, the home app's state and the
  box's address; `MainActivity` bakes the focus glows the pages used last time (`Glow.warm` / `remember`:
  `cache/glows.json`, so a cold start's first key finds its glow) and reads the languages' names 5 s
  after the start; `Player.warm` the language table and the series memory;
  plugins keep their system answers (`SwisscomTvPlugin.appInstalled`). Preferences are written with `commit()` on
  `Bg.cpu`, never `apply()` (Android waits for pending applies on the main thread when an activity stops). The one
  file read on the main thread is `config.json` at process start (everything needs it). Check with `debug.strictMode`
  (Debug tools above): every page and subview, settings, the player and the background music ran with 0 StrictMode
  violations on 2026-11-27 (before: 15 in 7 places). StrictMode does not see binder calls: the background music asks
  the audio service (isMusicActive, focus, playback callback) on a worker and the player's thread. Page backgrounds
  bake on their own thread (`navi-bake`), an item's own picture on `Bg.io`; the fairy's sprites on `Bg.cpu`.
- **No key press is lost (owner 2026-12-06: „manchmal reagiert es nicht auf Tastendrücke, weil im Hintergrund noch
  etwas lädt?“):** on the box presses queue up behind a long frame and arrive before its layout; `MainActivity` runs a
  pending layout before it hands a key on (Android gives no key to a focused view that was never laid out, and the
  focus search takes old places). A press that needs data still on its way is kept, never dropped: Down on Folgen
  before the episodes came, Right past the details' last tab before the others came, Left/Right/Down on Filme's and
  Serien's stand-in while the first titles load, ▷ before the next episode is known, OK during the full-screen Start's
  slide. Requests a view needs together go side by side (`content/both`). Check with `debug.libraryDelayMs` and
  `NaviKeys` (above).
- **Nothing allocates in draw code:** fitted texts are cached (`Fitted`), tints set only on change.
  Fairy sprites and the focus glow are baked on a worker before first use (nothing while the fairy is off); a glow
  drawn before its bake is done is left out of that frame and drawn when the worker has it (never baked in draw; logged
  as `NaviGlow … not baked yet`, which the glows baked ahead at activity creation make practically never happen).
- **Nothing runs while Navi is behind another app:** pages show from `onResume`, the prebuild rests, and `onStop`
  trims (see the memory note under "Measured on the box").
- **Glow inside the bounds:** cards include `glowPad`; a view that draws outside its bounds (clipChildren=false)
  forces full-screen damage. Use `BlurMaskFilter.NORMAL` (analytic GPU path), not OUTER (CPU mask).
- **Page roots** override `hasOverlappingRendering() = false`, so fades need no offscreen layer.
- **The scroll fade** (`ui/kit/EdgeFade`) is an alpha mask over the cut strip only (its height × the surface's width in
  one `saveLayer`), drawn only while content crosses the edge; it allocates nothing while drawing.
- **Images** decode once at display size on their own 2 threads (newest request first, 40 MB disk cache of the
  bytes); the backgrounds are `HARDWARE` bitmaps (GPU memory only).
- EGL on the box supports `EGL_KHR_partial_update`, so HWUI repaints only the damaged rectangle.

## The TV box

| | |
|---|---|
| Device | Swisscom TV box **IP1800** (Synaptics BG5CT), sold by Wingo; Android TV **12** (SDK 31) |
| CPU / RAM | 4 × Cortex-A53 @ 1.6 GHz, 32-bit userspace; 1.5 GB, `ro.config.low_ram=true`, ≈ 470 MB free |
| GPU | PowerVR Rogue GE8310, GLES 3.2; HWUI pipeline Skia (OpenGL) |
| Display | 3840×2160 **@ 50 Hz** (20 ms frame budget); UI 1920×1080 at density 320 (960×540 dp) |
| Network | adb over the network on port 5555 (`DEVICE=<box-ip>:5555`) |
| CEC | enabled; `cmd hdmi_control onetouchplay` switches the TV to the box (tested 2026-11-21) |
| TV API | a Samsung Q60R (2019): IP Control on port **1515** (`Samsung IP Control Server/1.0`); inputs HDMI1..4/TV tested both ways |

USB debugging is on in the developer options; keep it on while developing. **Navi uses adb over TCP (port 5555)
for its box shell:** the user allows Navi's own adb key once on the TV ("always allow"); Navi then has shell rights on
the box through 127.0.0.1 (CEC fallback, granting WRITE_SECURE_SETTINGS and overlays during setup). With network
debugging off, the TV input API keeps working; only the CEC fallback stops, and the Menu-key service can no longer be
re-enabled automatically after the Swisscom app clears it.

## Why it cannot be the real home app, and how the Menu key works instead

Measured on 2026-11-21 (logcat, getevent, decompiled Swisscom APKs, deleted afterwards).

- **No other app can be the default launcher.** `com.swisscom.aot.ui` declares HOME with priority 2, and Android 12's
  `chooseBestActivity` returns the highest priority before preferred activities. Navi therefore declares only
  LAUNCHER/LEANBACK_LAUNCHER, not HOME.
- **The Menu key sends `KEYCODE_HOME`** (`/dev/input/event3` "Wingo_RC", `KEY_HOMEPAGE`, scan `000c0223`).
- **The Swisscom app turns off every accessibility service** when it sees a raw HOME key on its home screen
  (`HomeScreenFragment.handleHomeKeyEvent`, property `accessibility.service.override=true`, not changeable without root).
- **Navi's own `KeyService` now handles the Menu key** (since 2026-11-21; Button Mapper 4.15 `flar2.homebutton`
  did it before, its accessibility service was removed by the wizard on the owner's choice). Like Button Mapper's
  "Alternate button handling", it consumes key down and up. If the key stops working: Einstellungen → Allgemein.
- Navi is `singleTask`; a Menu press while it runs arrives in `onNewIntent` and returns to Start. Back on Start does
  nothing.

## Testing gotchas

- **Gradle can report "BUILD SUCCESSFUL" from stale incremental state** after interface changes across modules. When in
  doubt: `./gradlew --no-configuration-cache --rerun-tasks :app:compileReleaseKotlin`, and check the APK
  (`aapt2 dump xmltree`, strings in `classes.dex`).
- Do not grant permissions or press setup buttons on the user's behalf (shell access, WRITE_SECURE_SETTINGS); the
  user does those steps on the TV.
- `adb shell input keyevent HOME` does **not** reproduce the Swisscom behaviour; only the real remote does.
- Someone may watch and press keys while you test. Record raw input with `adb shell getevent -lt` before blaming
  automation.
- `adb … unauthorized` for the box: the computer's adb key (`~/.android/adbkey`) is not allowed yet; the TV's user
  confirms "Immer von diesem Computer zulassen" on the TV — never confirm it for them.
- Screenshot: `adb exec-out screencap -p > shot.png`.
- JVM tests (`app/src/test`, `core/src/test`, plugins) run on Android's org.json (`android-json`, test only). A test
  that loads texts into `I18n` leaves them loaded for later test classes: compare with `t("…")`, never the raw key.
- Several emulators at once: `PORT=5586 scripts/emulator.sh headless` starts read-only instances (installs vanish on
  exit); 5584 stays the windowed instance.
- Profiling: the manifest is `profileable`; `simpleperf record --app ch.pburkhalter.navitv -t <tid> -e cpu-clock`
  works (hardware counters are denied).

## Repo rules

- **Commits and pushes:** only when the owner asks (details in `CLAUDE.local.md`).
- **Privacy:** never print secrets; keep personal data out of requests to outside services and out of tracked files:
  no home addresses, host names, account names, Home Assistant entity ids of a real home, token paths or library
  titles of a real library in code, tests, docs or pictures (examples use `192.168.1.x`, `example.com` and the demo's
  neutral ids). Those facts go into the git-ignored `CLAUDE.local.md` and `scripts/local.env`.
- **Third-party images:** `docs/reference/` and the mockup are git-ignored. Do not publish them. `assets/design`,
  `assets/sources` and `assets/weather` are generated from the originals in `art/` (in the repo by the owner's
  decision); `TMP/` is only the hand-over folder (git-ignored).
