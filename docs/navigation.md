# Navigation

One central list of destinations (`nav/Nav.kt`) feeds everything that navigates: Start's entries, Ansehen's section
switch, Einstellungen → Allgemein → Bereiche, the Menu key and the API's navigate. Navi moves through it with Start and
the pages' own choosers; the header's tools (search, settings, profile) are on every page. This is the spec both apps
follow (Android `nav/Nav.kt`, `host/Navigator.kt`, `ui/pages/Start.kt`, `ui/pages/LiveCard.kt`, `summary/`; the Tizen
app keeps parity). How the pages look: `docs/design.md`.

## The model

A **destination** is a place the user can go to: a page, or a section of a page (Ansehen's sections).

| Field | Meaning |
|---|---|
| `key` | stable id, used by the API (`navigate`), the Menu key (`navi:<key>`) and the config |
| `screen` | the page that shows it (`start`, `watch`, `music`, `play`, `home`, `apps`, `settings`) |
| `section` | the section of that page (Ansehen: `for_you`, `live`, `movies`, `series`, `requests`), none for a page |
| `title`, `subtitle` | i18n texts (getters, read where they are shown) |
| `startSubtitle` | one short line for Start's cards (pages only) |
| `parent` | the destination it belongs to (`watch` for its sections) |
| `available` | plugins decide whether it exists right now; with `ui.navHide` also the config ([Areas](#areas)) |
| `missing` | why it does not exist (a short line for Einstellungen → Bereiche), where a plugin decides |

| Key | Screen / section | Title / subtitle keys | Parent | Available |
|---|---|---|---|---|
| `start` | start | `nav.start` / `nav.start.subtitle` | – | always (cannot be hidden) |
| `watch` | watch | `nav.watch` / `watch.subtitle` | – | while one of its own sections exists |
| `for_you` | watch / `for_you` | `watch.tab.for_you` / `nav.for_you.subtitle` | watch | stands for Ansehen (no section of its own) |
| `live` | watch / `live` | `watch.tab.live` / `nav.live.subtitle` | watch | a live TV plugin is ready (its app installed); missing: „Keine Live-TV-Quelle eingerichtet“ |
| `movies` | watch / `movies` | `watch.tab.movies` / `nav.movies.subtitle` | watch | a media library plugin exists; missing: „Keine Mediathek verbunden“ |
| `series` | watch / `series` | `watch.tab.series` / `nav.series.subtitle` | watch | as Filme |
| `requests` | watch / `requests` | `watch.tab.requests` / `nav.requests.subtitle` | watch | a request service (Seerr, H2) is set up and ready (`RequestsRepo.ready`); missing: „Ohne Seerr“ |
| `music` | music | `nav.music` / `music.subtitle` | – | always |
| `play` | play | `nav.play` / `play.subtitle` | – | always |
| `home` | home | `nav.home` / `home.subtitle` | – | always |
| `apps` | apps | `nav.apps` / `apps.subtitle` | – | always (owner 2026-12-04: a page of its own, no longer Ansehen's section) |
| `settings` | settings | `settings.title` / `settings.subtitle` | – | always (cannot be hidden) |

- **Ansehen's own sections** are `Nav.WATCH_SECTIONS` = `movies`, `series`, `requests`, `live`, in the order
  of its switch (Filme · Serien · Anfragen · Live-TV; `Nav.watchSections(cfg)`: those that exist now). Apps left them
  (owner 2026-12-04): it is a page of its own ([Apps](#apps)); without a library, live TV and Seerr Ansehen is gone.
  **Für dich** (`Nav.WATCH_DEFAULT`) is the first tab of Filme and Serien, not a section: the destination `for_you`
  opens Ansehen at its first section (Filme's Für dich when there is a library); `watch` opens Ansehen as it was left.
- **Start subtitles** (`nav.<key>.start`, de / en): Ansehen „Filme, Serien und Live-TV“ / "Movies, series and live
  TV", Musik „Deine Playlists“ / "Your playlists", Spielen „Konsolen und Games“ / "Consoles and games", Zuhause „Smart
  Home steuern“ / "Control your smart home", Apps „Alle deine Apps“ / "All your apps", Einstellungen „Navi einstellen“ /
  "Set up Navi".
- **Plugins and config:** a plugin adds a destination by providing its capability (Live-TV with a ready `LiveTv`
  plugin, Filme and Serien with a `MediaLibrary`); `ui.navHide` hides any but Start and Einstellungen. New destinations
  are added to the one list (`Nav.all`), never to a single consumer.
- **Not destinations:** the subpages (setup wizard, plugin setup, pairing, phone page, „install on another TV“) and the
  header's search and profile pages. They open on top of the page they were opened from and Back returns there; the
  subpages have their own Back chip. Subpage keys are built only by `nav/Routes.kt` (`wizard`, `phone`,
  `phone:<section>`, `share`, `setup:<plugin>`, `pair:<id>`; `Routes.parse` reads them). Where a plugin is set up is
  one rule, `Routes.setup(plugin)`: its guided flow when it has one (`Plugin.hasSetup`), else its section of the phone
  page; lists of services (Einstellungen → Dienste & Zugänge) offer OK only where there is something to set up
  (`Routes.setupOrNull`).

## Moving between pages

`host/Navigator` (JVM-tested with fake pages) keeps the pages built so far, the one shown and the history Back walks.

- **Open** (a page or subpage): it comes on top; Back returns to the page it was opened from. A page that is in the
  history already is taken out there, so Back never leads back to it.
- **Navigate** (a destination): its page, a section shown on its page. A section opens with its default focus (the
  page's last focus belongs to the section it was left on); a page opens with its last focus, a focus inside the page
  only (one left from the header's tools comes back as the default focus). A destination that does not exist falls
  back to its parent, else to Start. A page keeps its stack of views between visits; only views of a moment (the HDMI
  view, a scene's confirmation) leave it when the page is left (docs/design.md → Stacks of views).
- **Back:** the page's own Back first (a panel, „Back goes up first“, a view of its stack), then one page back. On
  Start, Back deselects: nothing focused, the fairy at her home spot. „‹ Zurück“ does what the remote's Back does.
- **From outside** (the API, the Menu key mapping, a deep link): the history is cleared, then the destination (or the
  subpage) opens. `start` and the Menu key go to Start and clear the history.
- **Lifecycle:** pages hear `onOpen` when they are gone to (not on Back, not when Navi comes to the front again: a page
  with steps, the wizard, starts over) and `onShow`/`onHide` only while Navi is in front, so a page switched to while
  Navi is behind another app starts nothing until Navi is back. A page of one request (a pairing request, the phone
  page for one service) is dropped once it is left.
- **Menu key** (`keys/KeyService`, config `keys.map`): action `navi` opens Start with nothing selected (Navi comes to
  the front in `onNewIntent`; the fairy greets at most every 10 minutes); `navi:<key>` opens a destination (e.g.
  `navi:live`). While the setup wizard shows, the Menu key stays its key test (the API's `home` still leaves it).

## Setup wizard

First start (`setup.done` false) and Einstellungen → Allgemein → Assistent starten open the subpage `wizard`
(`ui/subpages/WizardScreen`, the steps in `ui/subpages/wizard/`; drafts `docs/design/einrichtung/` e1–e17, owner
2026-12-04). One screen for every design: the dark subpage gradient with glass (flat in Fokus, under Fokus's path).

- **Steps, in this order** (`WizardSteps.order`; a step the box has no plugin for is left out): Willkommen · Sprache →
  Fernbedienung → Fernseher → Quellen → Fernzugang → Mediathek → one step per music service (Spotify) → Zuhause (Home
  Assistant) → Anfragen (Seerr) → Konsolen (PlayStation, Nintendo) → Profile → Fertig. Every step can be skipped but
  the media library („nötig“; skippable only with `ui.demo`). Quellen passes itself („nicht nötig“) after „nur
  HDMI-CEC“ or without a paired TV; Fernzugang passes itself while the library is connected or its server answers at
  home (found by discovery or a configured address that takes a connection) and comes before the library otherwise.
- **Screen:** the rail names every step (✓ done, dashed and „übersprungen“/„nicht nötig“ under the name, the current one
  in the design's accent `on`); „Schritt n von m“ with optional/nötig/nur wenn nötig; the step's words left, its live
  panel right; one bar: „‹ Zurück“ · „Überspringen“ · „Weiter ›“ („Weiter“ dimmed and not focusable until the step is
  done; the media library shows „Ohne Mediathek geht es nicht weiter“ instead of „Überspringen“). A skip leaves a note
  for 5 s („– Spotify übersprungen · später unter …“). The focus starts on the step's own action; on a step the phone
  drives (Fernzugang, Spotify, Zuhause, Anfragen) on „Überspringen“, and the TV moves on by itself 2 s after the phone
  finished it. Back goes back inside a step first (a flow to its list, the key test to the mapping), then a step.
- **Language:** a change on Willkommen stores `ui.language` and `setup.resume` (the next step) and restarts Navi; the
  wizard opens there again (texts are built once).
- **Box permission** (Navi's shell on the box) is never a step: it is asked just in time where needed — taking over the
  Menu key (WRITE_SECURE_SETTINGS for the key service), „nur HDMI-CEC“, and on Fertig „Live-TV: Box-Freigabe erlauben“
  when the Swisscom live TV is ready but the shell is not (its cold start and last channel use it).
- **Fernbedienung:** „Drücke die Taste, die Navi öffnen soll“ listens 25 s. The Menu/Home key reaches only the
  accessibility key filter: `KeyService.capture` hands every key but the D-pad, OK, Back, volume and power to the wizard
  (consumed, nothing runs); without the service the screen's own key dispatch hears the other keys. „Menü-Taste nehmen“
  takes KEYCODE_HOME directly (switching the service on first, box permission just in time). Then short / long /
  double each with ‹ value › (Navi öffnen, Live-TV only with a live TV, Ansehen, Musik, Zuhause, Systemmenü only where
  the vendor's home wins, Nichts). „Testen“ writes the rule (`KeyRules.withRule`: the rules in effect with this key's
  replaced, "" for no action) to `keys.map`, sets `keys.enabled`, and the test shows which press it recognised
  (`keys/PressClassifier`, KeyService's timings) without doing it. „Navi als Startbildschirm“ where the box allows it.
- **Addresses:** the TV, the media library and Home Assistant are found at home through core `Discoverable` (a worker;
  „im Netz gefunden“ rows); else the phone page. Each step's QR code leads to its own section
  (`WebSetup.urlFor(ctx, anchor)`), and `WebSetup.tvStep` tells the phone page which step the TV shows (null when the
  wizard is left). The plugins' own flows run in the panel (Quick Connect, Samsung pairing, Tailscale, Spotify, PSN,
  Nintendo, Seerr).
- **Fertig:** every step with ✓, „später“ (skipped or open, and where to catch up) or „–“ (not needed); „Zu Navi“ sets
  `setup.done`, „Übersprungenes einrichten“ goes to the first skipped step.

## Start

Start (`ui/pages/Start.kt`) shows the greeting as its title and the subtitle, and Start's entries (config `start`,
`Nav.startEntries`: top-level pages and Ansehen's Filme and Serien (`Nav.START_SECTIONS`, owner 2026-11-29: cards of
their own beside Ansehen's, off by default, only with a media library), those available; chosen and ordered in
Einstellungen → Allgemein → Bedienung → „Karten auf der Startseite“, on/off and ⇅ like Für dich's rows) across the
content width, as **live cards** (`cards`, the
default) or the design's **art cards** (`design`), config `ui.startStyle`, Einstellungen → Allgemein → Bedienung →
Startseite („Live-Karten“ / „Karten“). It applies at once, also while Start shows; the focused entry keeps the focus.
Fewer entries make the cards wider; up to five share the content width; with six or more each keeps the five-card
width (≈ 320) and the row scrolls sideways in whole-card steps as the focus moves (the next card peeks in the right
margin; owner 2026-11-29). Both looks get their data from the
same `SummaryPoller` ([Live data](#live-data)); the cards' look is docs/design.md → Start.

- **Nothing selected** after opening and after the Menu key: a 1 px parking view holds the focus and the fairy hovers
  in the sky right of the title. The first D-pad or OK key only selects the first card (its release is swallowed too);
  Back on Start deselects again. The parking view is never a D-pad target.
- **The fairy waits until the start is calm** (owner 2026-11-28: first „bis das UI geladen ist“, then „Navi fliegt
  immer noch rein und dann lägt's“ — she came with Start's cards and hovered through the pages built ahead): at a cold
  start, and when Navi comes back to the front while Start still loads, she stays out of the picture with her frame loop
  stopped (`FairyLayer.held`) until
  1. Start is loaded (`Screen.loading`: every card has its first answer — a summary, nothing, or a failure — and the
     pictures it shows are decoded and drawn, for the art cards too),
  2. the other pages are built ahead (`Prebuilder.idle`): the prebuild waits for Start's cards, then runs while she
     waits, every page queued at once and 30 ms between its steps,
  3. the main thread is calm: half a second without a frame over 50 ms (`host/CalmWatch`; the prebuild rests meanwhile),

  at most 20 s. Then she flies in from the side and the call („Hey!“) comes with her (`Sounds.greet`; the Menu key's call
  waits the same way). Keys work meanwhile (the focus rim) but do not bring her early; showing another page (the wizard,
  a deep link) releases her. The warm-up runs with the fairy off too (`host/StartWarmup`, owner 2026-12-04: Fokus's
  Start stuttered on the first key, which landed in a page built ahead on a timer): nothing is built ahead until Start
  is loaded, then the pages come at the prebuild's normal pace (no hurry, no calm wait: nobody waits for them). Log
  lines: `warmup: Start ready after 530 ms`, then `warmup: calm after 2550 ms (start 530, prebuild 2040)` (fairy off:
  `warmup: pages built after …`; or `warmup: not calm after 20000 ms (…), going on`). No polling: the poller's answers,
  the pictures' callbacks, the prebuild's end and the frames' callbacks check it.
- **Fokus's colour field on Start:** each card's field is baked as soon as its picture is there
  (`PageHost.warmBackground`), so the first key fades to it at once; moving on, the field follows once the focus rests
  250 ms (one crossfade, not one per card); a switch during a crossfade fades from the picture that shows more.
- **Live cards after the first answer:** a newer summary only sets texts and pictures; a new picture replaces the shown
  one once it is decoded (no placeholder in between, no visible reload).
- **Keys:**

  | Where | Key | Result |
  |---|---|---|
  | Card | Left / Right | previous / next card (nothing past the ends) |
  | Card | Up | the header's tools |
  | Card | OK | the destination (`navigate`) |
  | Live card | Down | its controls: ⏯ on Musik (the middle of three), else the first; a card without controls: nothing |
  | Control | Left / Right | previous / next control of the card, past the ends the neighbouring card |
  | Control | Up, Back | its card |
  | Control | OK | its action, shown at once (⏯ flips, a tile switches; a Zuhause favourite opens its control page over Zuhause, Back returns to Zuhause); the real state is asked 0.7 s later; a message (a console without a detected input) comes from the fairy |
  | Card | Back | nothing selected |

- **The header** on every page but the full-screen views and the subpages: search (opens Suche), settings (goes to
  Einstellungen), profile (the profile picker „Wer sieht gerade fern?“; without a media library Einstellungen → Dienste & Zugänge) and the clock. Up from a page's top row reaches the tools; Down from a tool
  goes to the page's chosen pill under it (`Screen.headerDown`), else the nearest view below. Suche opened from its tool
  starts on the keyboard.

## Ansehen's section switch

Ansehen (`ui/pages/Watch.kt`) is one page with a section switch on its title line, centred however many sections show:
Filme · Serien · Anfragen · Live-TV, those that exist (`Nav.watchSections`). Navigating to a section (API, Menu key) opens
Ansehen at that section with its default focus; `for_you` opens its first section, `watch` Ansehen as it was left. Filme
and Serien have their own tabs at the right (Für dich · Alle · Genres · Studios · Liste), Anfragen its own (Entdecken ·
Meine Anfragen; `RequestsSection.nextTab` opens Meine Anfragen from a title's „Meine Anfragen ›“). From the content, Back goes to the
switch first; Back on the switch or the tabs leaves Ansehen (a view pushed over the library is popped first). The switch
follows the plugins and `ui.navHide` whenever Ansehen shows, and at once when the config changes while it shows (the
section shown gone: the first one).

## Apps

Apps is a page of its own (owner 2026-12-04, variant B „Bühne“, drafts `docs/design/apps/` b1–b6; its look:
docs/design.md → Apps): the full-screen Start's menu has it between Spielen and Zuhause, Fokus's path reads „Home · Apps“, Klar shows
it with „‹ Zurück“, Start can show its card (config `start`), `ui.navHide` hides it, the Menu key opens it with
`navi:apps` and the API's navigate with `apps` (the key Ansehen's old section had, so old callers keep working).

- **Which apps:** every TV app of the box (LEANBACK_LAUNCHER) but Navi, plus the operator's TV app of the live TV plugin
  (`LiveTv.appPackage`, labelled „Live-TV“, even where it is no leanback app), minus the hidden ones (`apps.hidden`). The
  order is the owner's, one per box (`apps.order`, packages); apps not in it follow in the list's order (the live TV app
  first, then by name), so a new app appears at the end by itself. A config without `apps` is seeded once from
  Ansehen's chosen apps (`watch.apps`, which goes). Musik keeps its own list (`music.apps`); those apps show here too.
- **Keys:** Left/Right move along the row (it scrolls when the focused banner would leave it), Up reaches the stage's
  buttons, Down from them the row; OK opens the app (the operator's TV app resumes live TV on the last channel, TV on
  the box first). A long OK (≥ 500 ms) opens the options: Öffnen · Anordnen · Ausblenden | App-Info (Android's app
  details). **Anordnen:** the app lifts out of the row, ‹ › move it (its neighbours make room), OK drops it there
  (`apps.order`), Back puts everything back. **Ausblenden** takes it off the page (`apps.hidden`); Einstellungen → Apps
  lists every app with a switch and brings it back.
- **The stage** follows the row's focused app (also while its buttons have the focus): the operator's TV app shows what
  runs on the channel watched last (`LiveTvRepo.lastNow`: the guide around this hour), „▶ <Sender> weiterschauen“,
  „Programm“ (Ansehen's Live-TV guide) and „…“ (the options); any other app its name, its kind (Android's app category),
  „Zuletzt geöffnet …“ and „Diese Woche n×“, „Öffnen“ and „…“.
- **Launches:** Navi records the launches it makes (a tile, Start, the API, a channel started in the operator's app):
  `files/app_launches.json`, per box, at most 40 per app over 30 days, read and written on `Bg.cpu`
  (`content/AppsRepo`, rules in `content/AppsModel`, JVM-tested). Apps started elsewhere are not seen.
- **Full-screen Start:** its Apps slide shows the app used last with its action and „Alle Apps ›“, and up to three more
  apps used last as small banners („Ebenfalls zuletzt“) at the right: their bottom on the action's bottom, 22 px apart,
  the last one's right edge on the page margin. Live-TV's slide has „Programm“ beside its play action. Left/Right walk
  the buttons and banners, past the ends the slides. The slides, in order (`SpotlightStart.KEYS`, each while its area
  is available and its summary has something): the one to resume first, then Filme, Serien, Live-TV, Musik, Spielen,
  Apps and **Zuhause last** (owner 2026-12-05: Right on the Apps slide goes on to it; `HomeSummary(fullscreen = true)`):
  „Zuhause“ over the temperature, the place and the condition, the weather picture of `home.weather` as the backdrop
  (`WeatherArt`, day or night, own pictures; none: Zuhause's living-room art), the first two favourites as buttons
  (their kind's sign, „Licht Wohnzimmer · 75 %“, the sign in the accent while on; OK opens the control page as the live
  card's tiles do), without favourites „Favoriten wählen ›“.

## Config and API

- `ui.navHide`: keys to hide (Einstellungen → Allgemein → Bereiche writes it; `start` and `settings` are never hidden,
  see [Areas](#areas)).
- `start`: Start's entries, top-level pages and Filme/Serien (`Nav.startKeys`: `watch`, `movies`, `series`, `music`,
  `play`, `home`, `apps`, `settings`; default `["watch","music","play","home","apps"]` for a fresh install, an existing
  config keeps its list); a patch that lists another section such as `live` or an unknown key is refused with `400`.
- `ui.startStyle`: `"cards"` (default, also when empty) or `"design"`; any other value reads as `"design"`. `ui.demo`:
  made-up data for every area whose plugin is not ready (adb/API only, [Live data](#live-data)).
- `apps.order`, `apps.hidden`: the Apps page's order and hidden apps (packages; [Apps](#apps)).
- `POST /api/v1/navigate {"screen":"<key>"}` and MCP `navi_open_screen`: any destination key, plus `phone`, `share`,
  `setup:<plugin>`; a destination that does not exist answers `400`. With a view of the page (Zuhause `overview`/`all`,
  Filme/Serien `poster`/`wide`/`list`/`compact`), a settings category or an `itemId` (docs/api.md → Navigation).
  `GET /api/v1/state` reports `screen` (the page shown).
- Menu key mapping (`keys.map`): action `navi` opens Start; `navi:<key>` opens a destination.

## Areas

Owner (2026-11-27: „Ist Live-TV etc. ein- und ausschaltbar?“): Einstellungen → Allgemein → **Bereiche**, right after
Bedienung, switches Navi's areas on and off. Both apps; the model is `Nav` (Android `Nav.switchable`, `Nav.shown`,
`Nav.withHidden`; Tizen the same names in `Navi.Core.Navigation.Nav`), the rows are the settings model's.

- **Rows:** a note („Ausgeschaltete Bereiche verschwinden aus Navi, Ansehen mit seinem letzten.“), then one toggle per
  destination but Start and Einstellungen, in the list's order: Ansehen's own sections (Live-TV, Filme, Serien, Anfragen;
  Für dich has no switch, it stands for Ansehen), then Musik, Spielen, Zuhause, Apps. A section's second line is „In
  Ansehen“; one that does not exist anyway (its plugin or source is missing) says why instead („Keine Live-TV-Quelle
  eingerichtet“, „Keine Mediathek verbunden“) and keeps its switch for when it comes. Ansehen has no row of its own: it
  goes with its last section.
- **Writing:** `ui.navHide`, at once. Off adds the key; on removes it and the page it belongs to (an API client may have
  hidden `watch` as a whole: its sections read „Aus“ then, and switching one on brings Ansehen back). `start` and
  `settings` are never hidden, also not through the API.
- **Availability:** a destination exists when its plugin is there and neither it nor its page is in `ui.navHide`. A
  page with sections exists while one of its own sections does (Ansehen with all of them off is gone); Für dich exists
  while Ansehen does.
- **Applied everywhere at once:** Start's entries, Ansehen's section switch, the Menu key (`navi:<key>`) and the API's
  navigate (a hidden destination answers `400`). Navigating to a hidden section falls back to its page, a hidden page
  to Start. A page that is switched off while it shows (the API) gives way the same way, so the focus never stays on a
  hidden item.

## Live data

Start's cards ask their destination's **`SummarySource`** (`summary/Summaries.kt`); the page knows nothing else. The
sources are built on the content repositories (the same data, caches and demo stand-ins as the pages), never on a
plugin; a `DestinationSummary` (`summary/Summary.kt`) says what there is (status, title, detail, picture and its
shape, progress, the controls as `SummaryAction`s), the card decides how it looks. The art cards show one line of the
same summary.

| Card | Repository | Status line | Content | Controls | Rhythm |
|---|---|---|---|---|---|
| Ansehen | `MediaRepo.continueWatching` (the same request as Für dich) | „Weiterschauen“ | backdrop, series or film title, the episode, progress | „Weiter ansehen ›“ resumes it without asking (`UserActions.playMedia`, `Player.RESUME`) | 5 min |
| Musik | `MusicRepo.glance` (what plays over every ready service, else what played last) | „Aktuelles Album“ / „Zuletzt gehört“ | cover, album (else track), artist („· pausiert“), progress | ⏮ ⏯ ⏭ (`MusicRepo.control`; ⏯ with nothing active plays the last track) | 10 s |
| Spielen | `GamesRepo.consoles` (the game accounts at most every 5 min with the Spielen page) | „Konsole bereit“ | the console that is online, else the one of the last played game, else the first: its card art, „PS5 verbunden“ or the last game, „Spielt: …“ / „Zuletzt gespielt · gestern“ / „Eingang noch nicht erkannt“ | „Konsole öffnen ›“ puts it on the TV (`UserActions.startConsole`, or its hint when the input is not detected) | 5 min |
| Zuhause | `HomeRepo` states of Start's weather (config `home.weather`, else the home's first weather entity) and the first two `home.favorites`, pushed while Start shows | the place (with a weather) / „Zuhause in Balance“ / „Nicht alles erreichbar“ | the weather when reachable (`DeviceKind.WEATHER`): its picture (`WeatherArt`, day or night by Navi's sun), the temperature, „<place> · <Condition>“ (the plugin's `weatherText`) | the first two favourites with their live value (OK opens the favourite's control page over Zuhause); without favourites „Favoriten wählen ›“ (Zuhause's favourites page over Zuhause) | pushed; 10 min fallback |
| Apps | `AppsRepo` (the launches Navi made, the page's order) and `LiveTvRepo.lastNow` for the operator's TV app | „Zuletzt verwendet“ / „Deine Apps“ | the app Navi started last, else the page's first: its banner (`app:<package>`), „Zuletzt geöffnet gestern, 21:40“; the operator's TV app with what runs on the channel watched last, its bar | „Öffnen ›“ / „<Sender> weiterschauen ›“ (`AppsSummary.OPEN`: the activity's launch, live TV resuming the last channel) | pushed (`AppsRepo.listen`), 1 min |
| Einstellungen (no source) | – | the Start subtitle | a picture of the design's card cycle (`tile_art`) | – | – |

- **`SummaryPoller`** (`summary/SummaryPoller.kt`): asked only while Start is visible. When Start is shown, every source
  whose answer is older than 30 s (so coming back from an app shows what changed there); then each at its rhythm
  (checked every 5 s, no request unless one is due). A source with pushes (Zuhause: `HomeRepo.watch` on its weather and
  favourites, and new own weather pictures) is asked again on a change, at most every 400 ms. Nothing while another
  page or app is in front; 10 min after the last key (`util/Idle`) it rests (no tick, the pushes closed) until the next
  key. Requests run on worker threads; an answer redraws only its card, and only when it differs from the one shown; a
  failed request keeps what the card shows.
- Pictures are decoded once at the card's display size (`Images`, also `asset:<path>` for Navi's own art).
- **Demo data** (`ui.demo = true`, adb or API only, never on by default): `PluginRegistry` hands out made-up
  capabilities for every area whose plugin is not ready (`content/Demo*`: library, live TV, music, home, consoles), so
  the cards and the pages show full content on the emulator without logins:
  ```
  adb -s emulator-5584 shell "am broadcast -a ch.pburkhalter.navitv.ADMIN -n ch.pburkhalter.navitv/.api.AdminReceiver \
    --es config '{\"ui\":{\"demo\":true}}'"
  ```
  Off again with `{"ui":{"demo":false}}`.

## Keyboard and mouse

The owner asked (2026-11-25): „für Bedienung mit Maus/Tastatur: sollte Escape nicht zurück sein, und Maus geht gar
nicht, Absicht?“ Navi stays a remote-control UI; keyboard and mouse drive the same focus (every page, the fairy
follows):

- **Long OK** (owner 2026-11-29, Ansehen phase 1): the confirm key held 500 ms (`FocusItem.onLongPress`, Navi's own
  timer, not the platform's 400 ms long press) opens a media card's options (docs/design.md → Ansehen); a shorter press
  stays OK, the key's repeats are swallowed. The remote's OK, Enter or Space held on a keyboard; a mouse click is always
  a short OK. Testing on the emulator: `adb shell settings put secure long_press_timeout 1000`, then `input keyevent
  --longpress DPAD_CENTER` holds long enough.
- **Keyboard:** arrows = D-pad, Enter = OK, **Escape = Back** (`MainActivity.dispatchKeyEvent`, on its release like the
  remote's Back; Android 12's key maps give Escape no fallback to Back). The player takes Escape itself. Suche's
  keyboard also takes typed letters.
- **Mouse** (`host/Pointer`): pointing at an item focuses it; a click is OK on the item under the pointer (focus, then
  a synthetic OK through the activity's key path, so custom views like the guide behave as with the remote); the right
  button is Back; the wheel is Up/Down (a horizontal wheel Left/Right). Hit tests use each item's focus rectangle, not
  its view (the controls draw their glow in a room that overlaps their neighbours). Start's parking view never takes
  the pointer's focus. All touch events stop in the activity: views never see them.
- **Touch screen:** a tap works like a click (the window enters touch mode on the press; the item takes the focus back
  with `requestFocusFromTouch`). The emulator's TV device has no touch screen, so its window dropped every click:
  `scripts/emulator.sh` and `scripts/setup.sh` set `hw.screen=multi-touch`.

## Fairy off

Einstellungen → Fee → Fee zeigen (`fairy.enabled`): no fairy anywhere, her loop stopped (no anchors asked), no
fairy sounds (in/out, and no call at start or on the Menu key; Klänge says „Nur mit eingeschalteter Fee“ under „Ruf der
Fee“); the focus stays visible through the rim and the seam of every card and control. Her messages become a toast in
Navi and the overlay bubble without her over other apps.
