# Navi's design

Navi has one design, from Navi's design repo (not public; `tools/design_sync.py` imports it, by default from
`~/Development/Navi/Design`, read-only for us):
`design-system/DESIGN.md`, `tokens.json`, `pages.json`, `navigation.json`, the renderer `design-system/render.py` (the
exact geometry — read it, do not guess from the PNGs) and the PNGs in `renders/png/`. Numbers like (06) are the
design's view numbers; „renderings“ are variants the owner approved later in the design repo. Destinations, Start's
entries and keys: `docs/navigation.md`; plugins: `docs/plugins.md`; the control API: `docs/api.md`.

The design's rules: 112 px side margin, 1696 px content width, five equal cards per row with 24 px gaps, one primary
action per view (a light filled pill, 64 px), secondary pills transparent, the focus around exactly the element OK
would activate, media cards 16:10 with rounded corners, a darkening gradient and the title, „‹ Zurück“ top left, the
tools top right (search, settings, profile, divider, clock), page title and subtitle on one left axis, tabs top right,
full-screen views (player, HDMI) without the library's navigation.

Config keys from before (`ui.theme`, `ui.themeTokens`, `ui.nav`, `background`, `watch.liveView`) are ignored when a
config still has them; `ui.startStyle` `pills` and `tiles` read as `design`.

## Layers

```
plugins/*            services (Jellyfin, Spotify, Home Assistant, Samsung TV, PSN …) behind :core capabilities
:core                capability interfaces + UI-free models (Plugin.kt, Media.kt, Library.kt): the plugin contract only
app/plugins/         PluginRegistry (the only place naming plugins; per capability, demo stand-ins with `ui.demo`)
app/content/         repositories: MediaRepo, MusicRepo, HomeRepo, GamesRepo, LiveTvRepo, SearchRepo on one AsyncCache;
                     AreaStatus (status views), HomeBoard, HomeFavorites, HomeText, the Demo* stand-ins. UI-free: the
                     pages get data, never a plugin (a music service is a MusicSource)
app/summary/         Start's live data: one SummarySource per destination on the repositories, SummaryPoller
app/settings/        the settings model (SettingItem, SettingsCategory, SettingsModel: every row), SettingsHost
app/nav/             the navigation model (Nav: destinations) and Routes (subpage keys, the setup rule)
app/theme/           Theme (the design's tokens, parsed once), ThemeArt (the baked page backgrounds)
app/data/            Config, Images, Backgrounds (the baked backgrounds' cache), Apps, WeatherArt, Sun
app/host/            page machinery: Screen, PageHost, Navigator, BackgroundController, Prebuilder, CalmWatch, Ticker, Pointer,
                     Subpages, SettingsHost, UserActions (what several places do)
app/ui/pages/        the design's pages and views: ClearKit, StackScreen/StackPage, the components, every page
app/ui/subpages/     SubpageScreen and the subpages (wizard, plugin setup, phone page, sharing, pairing)
app/ui/              shared pieces: GuideView + GuideController (live TV), Glow, BackgroundView, Glass, GlassCard and
                     Buttons (the subpages' glass), Grid, SetupPanel, Qr, Sounds/Music, Ui
app/fairy/, app/player/   the fairy; Navi's own video player
app/api/, keys/, system/, debug/, util/   control API and MCP, the Menu key, the box (shell, TV routing), debug tools,
                     leaf helpers (Idle: the one 10-min rule, TimeText, Greeting)
```

A page never calls a plugin: it asks a repository, which calls the capability on a worker thread (`Bg`) and answers on
the main thread. A plugin never knows a page. A new service is a plugin module.

## Tokens

- **`app/src/main/assets/designs/clear/design.json`:** `tokens` (the design repo's tokens.json: margin, the colours ink,
  muted (secondary text; a design may add `muted_soft` and `muted_surface`, docs/designs.md → Secondary text), light,
  primary, surface, top/bottom, dark_top/dark_bottom, canvas size, card gap and radius, button height,
  focus colour/width/outer, font, `type_scale` caption 20 · body 24 · body_large 26 · section 30 · symbol 32 ·
  display_small 42 · title 56 · hero 64 · metric 80) plus Navi's own groups `colors` and `radii` — the fills and radii
  render.py writes as literals (`calm` #ffffff55 for rows and keys, `focus_fill` #ffffff99, `chosen` #ffffff88, `panel`,
  the media cards' shade, the placeholder gradient, the seam's `focus_lift`/`focus_glow`/`focus_shadow`, Zuhause's
  `on`/`heat`/`lit`, Spielen's `ready`/`inactive` …; radii
  `row` 16, `cover` 24, `start` 26, `panel` 28 …). Also `art` (name → asset: landscape, lake, aurora, living-room,
  console, bedroom, kitchen), `tile_art` (the cycle for cards without a picture), `pages` (page → art, see
  Backgrounds), `start_cards` (Start's tall cards, cropped like render.py) and `start_art` (a live card's art without
  data). Nothing in `ui/pages` writes a colour or radius of its own.
- **Parsed once** (`theme/Theme.kt`: `Theme.warm` on a worker at process start, `Theme.get(ctx)`) into plain fields
  (ARGB ints, px): no lookups or parsing while drawing. Lengths are px of the 1920 × 1080 canvas, scaled once by
  `screenWidth / canvas_width` (1 on the box); colours `#rrggbb` or `#rrggbbaa` (alpha last); a missing token takes
  the design's value. `Theme.get` also lets `Images` resolve art names (`art:lake`, `art:tile/3`), so the demo data
  names pictures without knowing the design's files.
- **Sync:** `python3 -I tools/design_sync.py [design repo]` writes `assets/designs/clear/design.json`, the page art
  (`assets/designs/clear/<art>.jpg`, 1280 × 720, centre crop), `assets/designs/clear/start_<key>.jpg` and the originals in
  `art/design/`; only macOS `sips`. `colors` and `radii` are kept from the existing file until the design's tokens.json
  defines them. Nothing is written to the design repo.
- **Type:** the platform's sans-serif (Android ships no Arial), so texts are a little narrower than the PNGs; pills keep
  the design's widths through render.py's width estimate (`designWidth`). Texts sit on the design's baselines
  (`BaselineText`, its word wrap `wrap`). The 20 px caption (below Android TV's 12 sp) is kept by the owner's decision.

## Backgrounds

- **One bitmap per page:** the gradient `top → bottom` (diagonal, like the SVG's) with the page's art at 24 %, baked
  on a worker (`theme/ThemeArt.bake`): a frame draws one full-screen texture, no overlay views, no scrim.
- **Keys** `theme:<art>`: an art name; `dark` (the dark gradient, no art: subpages, HDMI); `plain`; `img:<url>` (an
  item's own picture through `Images`' resolver and disk cache); or one of these after `dark/` (the dark gradient with
  the art at 24 %: the music player).
- **Which art:** `ClearKit.backgroundKey(screen)` = the shown view's `Screen.art` (a stack screen: its top view's), else
  `pages[key]`:

  | Page or view | Art |
  |---|---|
  | Start, Ansehen (Filme, Live-TV), Apps, Spielen, Einstellungen, Suche, Profil, Zuhause's scenes, Musik's grids | landscape |
  | Serien (library, genres, overviews), Musik (library, album, playlist, artist without a cover) | lake |
  | Zuhause, a room, a device, a scene | living-room; bedroom or kitchen by the room's name (whole words) |
  | the music player | `dark/` + the cover (else lake) |
  | the HDMI view, the subpages | `dark` |

- **The selected item's picture** (the design's `content_ref`): the library's hero, details, episodes, an album or an
  artist bake their item's picture (`img:<url>`, or the design's art name when it is one of its assets:
  `ThemeArt.artOf`) and crossfade to it (`StackHost.artChanged` → `PageHost.refreshBackground`).
- **Sizes and caches** (`data/Backgrounds`): page art baked at two thirds of the screen (1280 × 720 on the box), an
  item's picture at half (960 × 540); one HARDWARE bitmap drawn by `ui/BackgroundView` (320 ms crossfade). Five page
  backgrounds and two item pictures are kept apart, so an item never pushes Start's art out; one bake per key; an
  evicted bitmap is recycled once nothing draws it. Only `dark` gets the 1/8-size blurred copy the subpages' glass
  samples.
- **The fairy** is drawn normally over the light pages and additively over the dark ones (`ClearKit.isBright`); her idle
  exit vanishes where she is (the art has no sun or moon to fly into). She waits while Start loads (owner 2026-11-28:
  she lagged while the cards came in): see docs/navigation.md → Start.

## Pages

- **The kit** (`ui/pages/ClearKit.kt`, one per activity): `start` → `StartScreen`; `screen(key)` → `WatchScreen`,
  `MusicScreen`, `PlayScreen`, `HomeScreen`, `SettingsScreen`, `SearchScreen`, `ProfilesScreen` (key `profile`); any other key is a
  subpage (`host/Subpages`; an unknown key, e.g. an old Menu-key mapping or an API typo, goes to Start and the fairy
  says „Diese Seite gibt es nicht mehr.“, a toast with the fairy off: `GoneScreen`). It also gives the background key, the header
  (`decorate`), `onShow` (the tools hide over full-screen views and subpages), a subpage's glass (`onBackground`) and
  `pageInset`.
- **Pages** extend `host/Screen` (`key`, `root`, `defaultFocus()`, `art`, `fullscreen`, `headerDown()`, `prepare`,
  `warmPictures`, `onOpen`/`onShow`/`onHide`, `onBack`, `showSection`, `showView`/`showItem` for the API, `onHour`,
  `dropPictures`) and reach the launcher only through `host/PageHost` (open, navigate, back, the fairy, messages,
  `launch`, `playChannel`, `playMedia`, `refreshBackground`); what several places do is `host/UserActions`. The
  activity keeps the window, keys, the Menu key and the lifecycle; the page stack is `host/Navigator`
  (docs/navigation.md).
- **The window**, bottom to top: `BackgroundView` (z −2, so the fairy can fly behind the pages), the pages, the header's
  tools, the fairy, a 1 px parking view (Start with nothing selected; never a D-pad target).
- **Header** (`HeaderTools`): the bell, search, settings, profile (`HeaderTool`: the design's 2.5 px strokes in ink, 48 px
  circles on one centre line), the divider and the clock (`HeaderClock`, on the activity's `Ticker`). Search and
  profile open their pages (Back returns), settings navigates to Einstellungen; the bell (owner 2026-12-04, drafts
  `docs/design/benachrichtigungen/` b7–b9: `BellTool`, a dot in `on` while something is unread) opens its list
  (`ClearNotifyPanel`: the light sheet under the bell over the scrim, rows with the rim, filter and „Alle löschen“ with
  the seam; behaviour shared, see docs/designs.md → Bell); Down from a tool → the page's
  `headerDown()` (the chosen pill under the tools), else the nearest view below. „‹ Zurück“ (`BackButton`, OK = Back)
  or Start's greeting belong to the page. Without a focus the fairy hovers in the sky right of Start's title, at 0.75
  of her size.
- **Subpages** (`ui/subpages/`: `WizardScreen`, `SetupScreen` for a plugin's setup, the phone page and sharing,
  `PairScreen`; all `SubpageScreen`) are on the dark gradient so their light text stays readable, with glass cards that
  sample its blurred copy (`Glass`, `GlassCard`, `PillButton`, `ChipButton`, `SetupPanel`), their own Back chip
  (`SubHeader`) and no header tools: a mode of their own. `ClearKit.pageInset` puts their 72 dp grid edge (`ui/Grid`) on
  the design's 112 px margin. Kept from the refactor, not an owner decision: rebuilding them in the design's status
  layout (renders 66–68: page head, hero title, status line, `TextButton`s, `PanelSurface` cards, the light pages) waits
  for the owner (review 2026-11-28, ux 1). The phone's web page (`/setup`, `api/WebSetup`) keeps its own dark mobile
  look for the same reason; it follows the subpages when they are rebuilt.
- **Lifecycle:** a page shows (`onShow`) from `onResume`, after the intent that brought Navi to the front was handled
  (the Menu key from another app shows only Start), and hides in `onStop`. The `Prebuilder` builds Ansehen 0.7 s after
  the start, then Zuhause, Spielen, Musik, Einstellungen and Suche (like the Tizen app; review 2026-11-28, perf 13), and
  an overview's „Darstellung“ panel is built hidden in an idle moment after its first show: one step per idle moment (views, `prepare`, background, `warmPictures`,
  record, one GPU frame), waiting 1 s after a key, while the fairy flies and while she waits for Start (its cards
  first) or for calm, resting while Navi is stopped. While the fairy waits for the pages (docs/navigation.md → Start)
  every page is queued at once and the pauses are 30 ms; the queue's end (`onIdle`) lets her wait for calm.

### Components

`ui/pages/Basics.kt`, `Components.kt`, `Controls.kt`: geometry in design px, texts on their baselines, sizes and
colours only from `Theme`; views draw themselves with fixed sizes (a rebind never lays out the page) inside their
bounds.

- `FixedLayer` (children at absolute positions), `BaselineText`, `Fitted` (ellipsized once per text and width),
  `FocusItem` (every focusable element: its shape inside the view, the room for its focus).
- `TextButton` (primary, secondary, inverse; ▷ or a line icon), `ChoicePill` (tabs, the section switch), `IconPill`,
  `BackButton`, `HeaderTool`, `HeaderClock`; `MediaCard` (16:10 with the shade, title, second line, progress, the ✓
  of a watched title, a chip; a picture alone with its bar; round for artists; plain), `RoundImage`; Ansehen's
  `ActionBar` + `BarButton`, `MetaLine`, `SeasonPill` + `PillRow`, and the sheets (`OptionsSheet`, `ConfirmSheet` on
  `Sheet`: the page dimmed except the item, the focus kept inside, Back closes; `StackPage.openSheet`).
- `ListRow` (every list row: settings, choice, search, profile, episodes, tracks), `SlotText`, `PanelSurface`,
  `ScrollList` (short lists that scroll with the focus, Up/Down in order), `Slider`, `KeyButton`, `RoomCard`,
  `HomeDeviceCard`.
- `RecyclingRow` (sideways beyond five cards), `RecyclingGrid` (long lists; `reshape`, `peek`), `CoverGrid` (the
  design's grids of five): only the visible cells plus one buffer exist, the D-pad moves by index, scrolling is a short
  animation of the view's own offset. A row or grid still empty when its view shows hands the focus to its first cell
  when the items arrive (`whenFilled`).
- `StatusBlock` (19 empty, 20 no connection: the state, what the service says, what to do, „<Dienst> einrichten“ or
  „Erneut versuchen“) and `LoadingBlock` (43, only when an answer takes more than 150 ms).
- **Rows at the bottom line:** lists and grids reach `CONTENT_BOTTOM` (1026, above the overscan band; `rowsHeight`), the
  focus moves through whole rows, and a row that does not fit any more peeks in there and fades out (`EdgeFade`, the one
  scroll fade of every design: docs/designs.md). The guide shows whole rows only. The overview grids peek (Overview views).

### Focus

- **Cards, pictures and rows:** the element's own rim (`FocusItem`): the dark edge (`focus_width + 4`) before the fill,
  the 4 px light line after it, like the SVG. No blur, no scale; a focus change redraws only that view.
- **Controls, the „Lichtsaum“** (owner 2026-11-25, variant B of renderings 09/10; `FocusItem(seam = true)`): buttons,
  pills, tabs, seasons, the toolbar, chips, „‹ Zurück“, the header's tools, console pills, the live cards' controls get
  a light fill under the label (`focus_lift`), a 2 px light line outside the shape, a soft glow (`Glow`'s baked
  9-slice, drawn twice, 26 px) and a faint shadow 5 px below; the label is semibold, light text turns ink. Their room
  (`seamPad`) is larger than the rim's, but `getFocusedRect` reports the shape, so the D-pad's geometry is the same. The
  focused control is lifted (translationZ 1, no outline) above its neighbours. Chosen tabs and seasons are `chosen`,
  so the light fill means focus. Glows are baked on a worker before first use; those used are kept in
  `cache/glows.json` and baked ahead at the next activity creation (`Glow.remember`/`warm`).
- **Tabs** sit in one calm capsule that ends on the content edge (`StackPage.tabGroup`; owner 2026-11-25: „rechts alle
  Elemente auf einer Linie wie links“).
- **Paths:** Left/Right never jump up to „‹ Zurück“ (Up reaches it); explicit paths where the geometry would guess
  (`keys(view)`). The slider's rim goes around the whole strip, not the knob (render.py; the light line vanished on the
  white knob). On dark views an idle primary pill is drawn dimmer (`TextButton.onDark`).

### Stacks of views

- Ansehen, Musik, Spielen, Zuhause, Einstellungen, Suche and Profil are each a `StackScreen` with a stack of
  `StackPage`s (the design's views): a card or action pushes one, Back pops it and restores its focus (a grid cell:
  the same item, wherever it scrolled), Back on the first view leaves the page; background and header follow the top
  view. `replace` (a scene's confirmation) and `popTo`.
- **Pool:** at most one spare view per type, never one on the stack; a popped view becomes the spare without its
  pictures, or leaves the page. Hidden views block focus; late answers act only while their view still shows what they
  were asked for. `push`/`replace` take only the view itself out of the pool (`SparePool.take`), and `replace` does so
  before the replaced view retires, so two views of one type alternate (2026-12-05, Tizen 70416f4: `replace` retired
  the old view as the spare and then removed it with the new one by type: hidden in the layer for good). A section
  switch between views of one type shows the other section in the view on top (Fokus's Filme ↔ Serien, Musik's
  sections): no view is made in the key's frame. Emulator, demo, Fokus, 30 rounds of Filme ↔ Serien through the
  header: before 517 → 7,537 window views (+117 a switch), PSS 129 MB; after 517 flat, PSS 60 MB; Musik's Alben ↔
  Interpreten, 15 rounds: 445 → 1,765 views before, 445 flat after (`SparePoolTest`).
- **Views of a moment** (`transient`: the HDMI view, a scene's confirmation) leave the stack when their page is left.
  A page keeps its stack between visits; `popToFirst` (a section, view or item opened from outside: Ansehen's
  sections, the API, Start's favourites) passes the views between silently.
- **First focus:** `defaultFocus()` is a query, `focusDefault()` the action; a recycling cell not laid out yet has a
  stand-in (▷, „Konsole starten“, the chosen tab, „‹ Zurück“) until it can take the focus.
- **Back goes up first** (owner 2026-11-25, „Zurück führt zuerst nach oben“): with the focus below the view's chooser
  (`StackPage.chooser()`, by default `headerDown()`: the section switch, an overview's view segment, the season, the
  chosen tab), Back sends the list to its start and the focus to the chooser; from the chooser's line or above, Back
  leaves. Order (`StackScreen.onBack`): the view's panel (`dismiss`), `backToTop`, pop.

### Demo data

`ui.demo` (adb or API only): `PluginRegistry` hands out a stand-in for every area whose plugin is not ready —
`DemoLibrary` (the catalog's movies and series with the design's art, seasons, genres, ratings, progress; filters,
sorts and the A–Z count like a server), `DemoLiveTv`, `DemoMusic` (simulated playback), `DemoHome` (four rooms, 23
devices, four scenes; `sampleTiles/sampleScenes` while none are chosen), `DemoGames` with `DemoSources` (a
`SourceControl` that switches like a TV). So a real Jellyfin (`tools/emulator_jellyfin.sh`) shows next to demo music.

## Start

`ui/pages/Start.kt` (`StartScreen`, design 00-start): the title is the greeting with the active profile's first name
(owner 2026-11-29: „Guten Morgen, Patrik.“ 5–10 h, „Guten Tag, …“ 11–16 h, „Guten Abend, …“ from 17 h and at night;
without a media library and for the guest just „Guten Abend.“; hero, bold; it follows the hour, a profile chosen and a name changed; the
design's small greeting at the top left and „Willkommen zu Hause.“ are gone; the fairy's spot without a focus stays
right of it: 1330, or 150 after the title's end, at most 1480) and „Was möchtest du heute erleben?“, then Start's entries (config `start`,
`Nav.startEntries`) across the content width in one of two looks (`ui.startStyle`, Einstellungen → Allgemein →
Bedienung → Startseite, applied at once; the focused entry keeps the focus): live cards (`cards`, the default) or the
design's art cards (`design`). Fewer entries make the cards wider. Both ask the same `SummaryPoller`
(docs/navigation.md → Live data); keys: docs/navigation.md → Start.

- **Art cards** (`StartCard`, „Karten“): 480 px from y 340; the destination's tall art (`start_cards`) with the
  design's veil folded into its draw (a SRC_ATOP colour filter, no extra fill), the title and one live line from its
  summary („Weiterschauen · Nordlicht“, „Jetzt läuft · Waldlicht“, the console, „18° · Bern · Sonnig“; else the
  Start subtitle) over the media cards' shade from 55 % down (not in render.py: light text over bright art was
  unreadable).
- **Live cards** (`LiveCard`, „Live-Karten“; owner 2026-11-28: „sauberes layout“ for all; spec: renderings
  `renders/wetter-serie/*.png` and variant A „gemeinsames Raster“ of `renders/card-system/00-vergleich.png`, geometry
  from `design-system/entwuerfe/card_varianten.py`, `card_interaktiv.py`, `wetterkarten.py`): 550 px from y 318 (four
  cards of 406 px). Every card has the same structure: the header (the destination 28 px bold, the status line 21 px
  `muted`), the picture stage (198 px tall from 105; a wide picture fills it, Musik's cover is square at its left,
  Ansehen's progress a slim bar inside its bottom), the main line (29 px bold) and the second line, and the action row
  at 446 (76 px): Ansehen „Weiter ansehen ›“ and Spielen „Konsole öffnen ›“ as one wide button, Musik ⏮ ⏯ ⏭ as 64 px
  circles, Zuhause two mini tiles (label, live value, ›), or without favourites one wide button „Favoriten wählen ›“.
  Without data: the header with the Start subtitle and the destination's own art (`start_art`) on the stage, no lines,
  no row. Colours and controls as before that layout (owner
  2026-11-28: „farblich wie zuvor“): the card `chosen`, texts ink and `muted`, the picture with the `key` radius;
  controls `calm`, focused `focus_fill` with the rim (no seam), a mini tile that is on `primary`; keys round, tiles and
  the wide button with the `cover` radius. „Weiter ansehen ›“ resumes without the
  „Fortsetzen ab …“ question (`Player.RESUME`); „Konsole öffnen ›“ puts the console on the TV; ⏯ flips at once;
  Zuhause's mini tiles are its first two favourites (OK opens the favourite's control page over Zuhause); without
  favourites the row is „Favoriten wählen ›“, which opens Zuhause's favourites page (owner 2026-11-28: the „Kacheln“
  are gone, and every live card keeps its action row; an old config's other tiles became the favourites once). One
  display list per card; the picture decoded at the stage's
  size; a data change redraws the card, a control only when its action changed.
- **Filme and Serien cards** (owner 2026-11-29; `SectionSummary` on Für dich's own answers; off by default, chosen in
  „Karten auf der Startseite“, only with a media library): the same layout. Filme: the film to continue („Weiterschauen“,
  the title, „noch 42 Min.“ and its bar, „Weiterschauen ›“ resumes without asking), else the newest film („Neu
  hinzugefügt“, „Ansehen ›“ opens its details on Filme). Serien: the next episode of „Als Nächstes“ („Als Nächstes“, the
  series, „S2 · F4 · Titel“, „Weiterschauen ›“), else the series with the newest episodes („Neue Folgen“, „Ansehen ›“).
  The picture is the item's backdrop; OK on the card opens Ansehen on its section. Without their own art in the design
  (no `start_cards`/`start_art` for them): Serien takes its page's art (`watch.series`: lake), Filme Ansehen's card
  (`Theme.startArtOf`/`startCardOf`); the art cards' live line is „Weiterschauen · Titel“ like Ansehen's.
- **Many cards** (owner 2026-11-29: „never cut“): a card is never narrower than five share the width (≈ 320); up to
  five share it as before, six or more keep that width in a row that scrolls sideways in whole-card steps as the focus
  moves (Start's `CardRow`: its own scroll offset, 180 ms; it begins at the content's left edge less the rim's room and
  reaches the screen's right edge, so the next card peeks in; Left/Right past a card's controls still move card to card;
  the fairy follows). An action button's label is never cut: it keeps its 23 px unless the button is too narrow, then it
  is set as much smaller as it needs; a mini tile's label (a favourite's own name) shrinks to three quarters before the
  rest is cut; Musik's keys come closer (117 apart at most, the row's side room kept). A wide picture keeps the side
  its summary names (`DestinationSummary.imageAlignX`, `Images.load(alignX)`): the console art its right, where the
  console stands.
- **Zuhause's weather:** the stage shows the picture for the condition by day or night (`data/WeatherArt`:
  `day-`/`night-` + `clear`, `partly-cloudy`, `cloudy`, `fog`, `rain`, `sleet`, `snow`, `thunder` from core
  `EntityState.weather`; night = Navi's sun at config `location` below the horizon, or the home's own clear-night), the
  main line the temperature, the second „<place> · <Condition>“ (`location.name`), the status the place, „Nicht alles
  erreichbar“ when a shown favourite is unreachable, else „Zuhause in Balance“. The weather is config `home.weather`
  (Einstellungen → Zuhause „Wetter auf der Startseite“ or the phone page), else the home's first weather entity
  (`HomeRepo.weather`); an old config's first weather tile seeded it once. Without a (reachable) weather:
  Zuhause's art, no lines, the mini tiles (or „Favoriten wählen ›“) stay; with neither, the status is the Start
  subtitle. The default pictures are Navi's own set without a town
  (`art/weather/` → `assets/weather/<id>.jpg`, 960 × 540, `tools/weather_art.sh`); own ones (`PUT /api/v1/weather/<id>`,
  the phone page's „Wetterbilder“, docs/api.md) replace single ids in `files/weather/` and show at once.

## Ansehen

`ui/pages/Watch.kt` (`WatchScreen`; design 01/02 library, 21/22 Alle, 23/24 Genres, 11 details, 12/58/59 episodes, 19
empty, 43 loading; phase 1 of the owner's improvements, 2026-11-29: the approved drafts and decisions in
`docs/design/ansehen/`). Data only through `content/MediaRepo` (worker, 5 min cache, one request per key); every ▷
calls `player/Player.play`. No view goes blank when the library does not answer (review 2026-11-28): the library, the
overviews, the episodes and seasons and the genres show the page's `LoadingBlock` until the first answer and the
`StatusBlock` on a failure (`error.hero`, `MediaRepo.lastError` in plain words, „Erneut versuchen“ asks again).

- **The library** (`LibraryPage`): the section switch on the title line, centred however many show (owner 2026-11-27;
  `StackPage.centred`): Filme · Serien · Anfragen · Live-TV, those that exist (`Nav.watchSections`, docs/navigation.md →
  Areas; followed on every show), title and subtitle the section's. Filme and Serien have the tabs Für dich · Alle ·
  Genres · Studios (series: „Sender“) · Liste. Für dich (drafts a1/a2, a5, a6) = the hero (the item to continue, else
  the newest; ▷ „Weiterschauen“ / „Film ansehen“ / „Folge ansehen“ and „Details“ / „Folgen“) and its rows (`Shelf`),
  in the order and choice of Einstellungen → Ansehen → Für dich: the row to continue — „Weiterschauen“ (every started
  film, the last watched first, `MediaQuery(resumable, sort PLAYED)`, cards „noch 42 Min.“ with the bar) or „Als
  Nächstes“ (`MediaLibrary.nextUpList`: the next episode of each series being watched, „S2 · F4 · Titel“, a bar when
  started) —, „Neu hinzugefügt“ (up to 20, sideways beyond five; series by the date an episode was last added; „Alle
  ansehen ›“), „Weil du <Titel> geschaut hast“ (`lastFinished` + `similar`: „Science-Fiction · 2 Staffeln“; hidden
  without a finished title) and „Nochmals ansehen“ (`MediaQuery(played, sort PLAYED)`: ✓ and „gesehen im Oktober“ /
  „alle 2 Staffeln gesehen“ / „zweimal gesehen“). The first two at 642/670 and 942/970, 300 apart; one row alone at
  707/735; empty rows are left out. In a lower row the page scrolls (`ScrollLayer`): that row and up to two above it
  from y 190, the title, switch and tabs give way to „‹ Zurück   ·   Serien · Für dich“; Back from there goes up to
  the switch first. Alle and Liste open the overview, Genres the genre cards (`GenresPage`), Studios the studios
  (`StudiosPage`), Live-TV the guide. Apps left Ansehen (owner 2026-12-04): a page of its own, [Apps](#apps).
- **Für dich anpassen** (A7, draft a7; `SettingItem.Order`, `OrderPage`): Einstellungen → Ansehen → Für dich · Filme /
  · Serien: numbered rows with „An“/„Aus“ and the ⇅ handle; OK switches a row, Right reaches the handle, OK lifts the
  row, Up/Down move it, OK puts it down, Back puts it back; „Standard wiederherstellen“. Kept per library account
  (`watch.forYou.<account>.<movies|series>`; until profiles, the one account).
- **Studios** (F5, drafts f5): `StudiosPage` „Filmstudios“ / „Sender“: logo-free tiles (`StudioTile`: the name, „12
  Filme“, three stills of its titles) five a row, the most titles first; OK opens `StudioPage`: its titles as cards
  with their year, the newest first (one answer of up to 300).
- **Focus:** opened from Start, the first row's first card; the switch and tabs Down → ▷ (else the first row); ▷ Up →
  the chosen section, Down → the first row; the row to continue Up → ▷; Back from the content → the switch.
- **Long OK** (≥ 500 ms, `FocusItem.onLongPress`, `LONG_PRESS_MS`; a shorter press stays OK): on every media card and
  row of Ansehen (Für dich's rows, the details' rows and tabs, the overviews' four views, the episode list, Suche's
  hits) the options sheet (`showOptions`, draft d1): the light `sheet` beside the card (right of it, its bottom on the
  card's; else left of it, else on the content's other side), the page dimmed (`dim`) except the card, the item's title
  and a line about it, then Abspielen (with „ab 39:10“ when it resumes; resumes without the question) · Von vorne (when
  started) · Als gesehen / ungesehen markieren · Merken / Nicht mehr merken (an episode: its series', the label
  corrected when the series' details answer) · „Aus Weiterschauen entfernen“ / „Aus „Als Nächstes“ entfernen“ (only in
  those rows) · a hairline · Zur Serie › (an episode) · Details ›. The focus stays inside; Back closes it and the focus
  goes back to the card. A change asks the library and the view shows it at once (`MediaRepo` drops the answers it makes
  stale and counts `changes`); a failure the fairy says.
- **Film details** (`DetailsPage`, 11 with drafts c2, e5, e6): the title, `MetaLine` „2025 · ab 12 · 2 Std. 36 Min. ·
  Drama · ★ 7.4“ (the age as „ab 12“ where it is one, `MediaText.age`; any other rating as the library has it; „NR“
  none), the overview, the compact action bar (below), the pill „Teil der Sammlung „…“ · Film 2 von 3 ›“ at 590 when
  it is part of one (`CollectionPill`, the Lichtsaum), then the rows (`Shelves`) Extras · n (a ▷ disc on each card, the
  runtime; OK plays it from the start), Besetzung (portraits) and „Ähnliche Filme“ (progress and ✓) from 707 (737
  under the pill), 300 apart (the cast's 340); while „Mehr“ shows row 2 the pill and the rows are a row lower (button
  height + 20, like the series details); in a lower row the page scrolls like Für dich („·   Filmdetails · Titel“
  beside „‹ Zurück“), Back goes up to the bar first.
- **Cast and people** (E2, drafts e2; `People.kt`): `PersonCell` = a round 160 px portrait (the rim around it), the
  name, „als <Rolle>“ (the crew: „Regie“, „Drehbuch“ …); beyond seven people the seventh cell is „+n · Alle ansehen ›“
  (`CastPage`, a grid of seven). OK on a person: `PersonPage` (the 350 px portrait, „Schauspiel · geboren 1989 · Bern“,
  the bio in three lines with „Mehr lesen“ (a text sheet) when longer, „Bekannt aus · n Titel in deiner Bibliothek“
  with „Film · als …“).
- **Collections** (E5, draft e5-sammlung; `CollectionPage`): „Sammlung“, „Filme · Sammlungen“, the name, „3 Filme ·
  2021–2025 · 6 Std. 48 Min. · 1 gesehen, 1 angefangen“, the overview, the bar ▷ „Weiterschauen: Teil 2 · noch 38 Min.“
  / „Abspielen: Teil 3“ / „Erneut abspielen“ · „Von vorne: Teil 1“ · Merken · „Alle als gesehen markieren“ (each film),
  then „In Reihenfolge“: „1 · Orion“, „2021 · gesehen“ / „noch 38 Min.“ / „neu“.
- **Trailer** (E4): row 2's Trailer plays the library's own trailer in Navi's player, else hands the first https
  trailer on the web to the box's app for it (`ACTION_VIEW`: YouTube); without either, no Trailer.
- **The compact action bar** (`ActionBar`, K1, drafts c1/c2): round 64 px buttons 16 apart with the header tools' line
  icons (`Glyphs`), the primary light and always a pill with its whole label (owner's refinement 2026-11-29); a focused
  circle grows into a pill with its whole label, the focused button has the light seam, the others stay round and move
  aside (translationX: a focus step lays out nothing). Row 1: ▷ Abspielen / Weiterschauen (S2 · F4) /
  Erneut abspielen (resumes without the question) · |◁ Von vorne beginnen · Merken (bookmark, filled when on the list)
  · ✓ Als gesehen / ungesehen markieren (an ink disc when watched) · ⌄ Mehr. Row 2 (⌄ Mehr / ⌃ Weniger): Trailer (E4)
  · Zufällige Folge (series) · „+ Anfragen“ / „+ Fehlende Staffeln anfragen“ · „⚠ Problem melden“ (H2, below). No
  row 2, no „Mehr“.
- **Series details** (`SeriesPage`, `SeriesDetails.kt`, E1, drafts c1/c1-mehr; built ahead with Ansehen): a series
  card, the hero's series, the API's item and „Zur Serie ›“ open it first. „Seriendetails“, the title (330), the meta
  line „2023– · ab 12 · 3 Staffeln · [Fortlaufend] · Drama · Science-Fiction“ (374; „Beendet“ and „2019–2023“ when it
  ended), the badges „📅 Nächste Folge: 14. Jan. (S4 · F1)“ (the library's next unaired episode) and „★ 7.8“ (423),
  the overview (two lines, 472), the bar (540; row 2 moves everything under it down by 84), the „Weiterschauen“ card at
  the right (480 × 300, its bottom on the bar's line: the next episode's still, „▷ Weiterschauen“ chip, „S2 · F4 ·
  Titel“, „noch 12 Min.“, its bar; OK resumes), the hairline (36 under the bar), the tabs (32 under it, left in their
  capsule) and their cards (28 under the tabs): Staffeln („5 Folgen · gesehen“ ✓ / „5 Folgen · 2 ungesehen“ with the
  share watched as a bar; OK opens the season's episodes, a long OK marks the whole season after a question) · Folgen
  (from the next episode on, up to 20; OK plays) · Besetzung (the portraits, E2) · Extras (E6; OK plays) · Ähnlich.
  Tabs without content are left out. Focus: the bar's ▷ first; bar Down → the chosen tab,
  Right past its end → the card; tabs Up → the bar's lowest row, Down → the cards; cards Up → the tab; Back from the
  cards → the tab.
- **Episodes** (`EpisodesPage`, 12/58/59, draft b): season pills of their own widths (`SeasonPill` in a `PillRow`:
  „Staffel 2  2 ungesehen“, a watched season ✓; a long OK marks the season after a small question, `ConfirmSheet`), the
  focused episode on the left (its picture with the bar, „Staffel 2 · Folge 4 · noch 12 Min.“, ▷ and „✓ Gesehen“ for
  that episode, „Ungesehen“ when it is watched), the list on the right (✓ on a watched thumbnail; a started one's bar
  and „noch 12 Min.“ in ink); the focus starts on the episode to continue. A mark keeps the focus where it is and the
  list on the same episode.
- **Back from playback** (`MediaRepo.afterPlayback`): the answers about progress are dropped and the library, details
  and episodes ask again (`MediaRepo.changes`), so „Weiterschauen“ and the next episode follow. The player's stop
  reaches Jellyfin a moment after Navi is back: once it is there (`MediaRepo.stopReported`) the view on top asks once
  more, in place (`StackPage.libraryChanged`, while its page shows); a view below asks when it shows again. Klar and
  Fokus alike (Fokus: Für dich's rows, Filme/Serien around the focus, details, episodes and the seasons' ✓).
- **Deviations:** card pictures are centre-cropped; details focus ▷ first; the switch and tabs stay while loading;
  hero titles keep the library's case (as 9 of the design's 12 hero views do). Phase 1 against its drafts:
  a1's hero shows the film to continue like a2's (the hero's rule stays: the item to continue, else the newest); „Alle
  ansehen“ only on „Neu hinzugefügt“ (the row to continue already has every title); the options sheet leaves the header
  tools undimmed (they lie above the pages); the episodes' and seasons' long OK asks before it marks a season (B3).

### Anfragen

Owner 2026-11-29 (Ansehen phase 4, H2; drafts `docs/design/ansehen/s1`–`s4`, c1-mehr's row 2): films and series the
library lacks, through the request service (the optional plugin `seerr`, docs/plugins.md → Seerr). **Nothing of it
shows unless the service is ready** (`RequestsRepo.ready`): the section, row 2's actions, the seasons' chips and
Suche's „Nicht in der Bibliothek“. Data only through `content/RequestsRepo` (one `AsyncCache`, 2 min; per profile: a
profile switch drops it with the library's answers); `DemoRequests` with `ui.demo`. The server approves by itself; the
fairy announces nothing.

- **The section** (`RequestsSection` in `LibraryPage`; `Requests.kt`): Ansehen's section „Anfragen“ (destination
  `requests`), its tabs Entdecken · Meine Anfragen where Filme/Serien have theirs. **Entdecken** (s2): the light field
  (920 × 72 at 250, „Titel suchen“; „Bibliothek und Seerr“ beside it) — OK opens Suche's keyboard for the service alone
  (`SearchPage.forRequests`: every title it finds with its chip), Back brings the query back as the row „Treffer für
  „Nord““ with „6 Titel“; then „Beliebt“ (trending) and „Demnächst“ (the films and series to come, alternating). Rows
  of six posters (2:3, title 375, cards 30 below, 474 apart; a lower row scrolls like Für dich), each with its state's
  chip: ✓ Verfügbar, ◐ Teilweise verfügbar, 🕓 Angefragt, ⤓ Wird geladen · 45 % (and the card's bar), the light
  „+ Anfragen ›“. OK: a title the library has opens its details, any other its page at the service. **Meine Anfragen**
  (s3): the pills Alle · Laufend · Verfügbar · Probleme with their counts (Laufend: not declined, failed or available;
  Probleme: open problems and declined or failed requests), then the list (`RequestRow`, 105 high, 118 apart, from 330:
  down to the overscan band, 6 whole at 1080p and the next one fading in; the rest scrolls in with the focus): the poster, the
  title, „Serie · Staffel 2 · angefragt am 24. Nov.“ / „Problem · Staffel 2, Folge 4 · gemeldet vor 2 Min.“,
  at the right the state with its icon and under it the hint or the download's bar („⤓ Wird heruntergeladen · 62 % ·
  noch 14 Min.“, „🕓 Wartet auf Freigabe“, „✓ Verfügbar seit gestern ›“ + „In der Bibliothek“, „⚠ Problem gemeldet“ +
  „Ton · offen“, „🔍 Freigegeben · wird gesucht“ + „Noch keine Quelle gefunden“); downloads first, then the newest. It
  is asked anew each time it opens.
- **A title at the service** (`RequestTitlePage`): „Filmdetails“/„Seriendetails“, „Noch nicht in der Bibliothek.“, the
  title, „Film · 2024“ with its chip, the overview, the poster at the right; the bar's primary „+ Anfragen“ (a series
  with seasons missing: „Fehlende Staffeln anfragen“), else „Meine Anfragen ›“; beside it „Trailer“ when the service
  knows one (owner 2026-12-05: „vorzugsweise den Trailer auf die Anzeigesprache, Fallback die Originalsprache bzw.
  Englisch“; `MediaRequests.trailer`, asked by this page only, `RequestsRepo.trailer`), handed to YouTube's app
  (`ACTION_VIEW`, as the details' web trailers). Fokus: „▶ Trailer“ under the action, as wide as the poster. Demo:
  every second title only the service knows has one (an example.com address: the emulator says no app can open it).
- **The request sheet** (s1, `RequestSheet`): „Serie anfragen“ / „Film anfragen“, „Aurora · Fehlendes wird über Seerr
  in die Bibliothek geladen.“, a hairline, „Alle Staffeln“ and every season (`CheckRow`: the library's with a muted ✓
  and „vorhanden“, asked ones „angefragt“, the others ticked with „5 Folgen“ or „ab 14. Jan.“; up to seven, more scroll),
  „In 4K anfragen · zusätzlich“ only when the server offers 4K, „Den Stand siehst du unter Ansehen → Anfragen.“,
  Abbrechen · Anfrage senden. A server without season choice takes the series whole. Every missing season ticked asks
  for the whole series (seasons still to come follow by themselves). A season card's OK opens it with only that season.
  The fairy says „Angefragt: Aurora“ or why not.
- **The problem sheet** (s4, `IssueSheet`): „Problem melden“, „Geht an die Verwaltung der Bibliothek (Seerr).“,
  „Betrifft ‹ Staffel 2, Folge 4 ›“ (Left/Right: the whole title or an episode; it starts on the next episode), Bild ·
  Ton · Untertitel · Anderes with what each means, „Notiz hinzufügen · optional, am Handy ›“ (the phone page's note
  field, `WebSetup.ANCHOR_NOTE`; its words come back to the sheet like H1's dictation, the sheet staying open behind the
  phone page: `Sheet.keepOnHide`), Abbrechen · Melden. Both sheets
  dim the whole page (`Sheet.lit = false`: the button they came from has shrunk back to its circle).
- **Details** (c1-mehr): the series' badges start with „◐ Teilweise verfügbar“ while seasons are missing; its season
  cards add the seasons the library lacks: „○ Fehlt“ with „5 Folgen · nicht vorhanden“, „📅 Demnächst“ with „ab 14.
  Jan.“, an asked one „🕓 Angefragt“. What the library has is there, whatever the service says (owner 2026-11-29:
  Seerr's scan lags behind the library's; `libraryView`): a library film is available, a season with episodes in the
  library is never „Fehlt“, a series is „Teilweise verfügbar“ only while an aired season is missing. Row 2 adds
  „+ Fehlende Staffeln anfragen“ only for a series with a season missing (aired or to come), a film at most
  „+ 4K anfragen“ (its own sheet „Film in 4K anfragen“) when the server offers 4K and has no 4K version, and
  „⚠ Problem melden“ when the service knows the title. A library title never gets „+ Anfragen“: that belongs to the
  titles only the service knows (Entdecken, Suche's „Nicht in der Bibliothek“, their page). The
  service is asked by the title's TMDB number (`MediaItem.tmdbId`, Jellyfin's ProviderIds) after the details.
- **Built differently from the drafts:** typing happens on Suche's keyboard page (the TV has no keyboard of its own on
  Entdecken); „Demnächst“ is a row of its own instead of a link beside „Beliebt“; no tab „Anfragen“ in the series
  details (c1-mehr drew one: row 2's actions and the season cards say it); a film's request sheet has only the 4K
  choice (s1 drew a series).

### Overview views

The owner approved renderings 01–05 (the view switcher, Poster, Liste, Kompakt, the „Darstellung“ panel). Alle, a
genre's titles and Liste are one page, `OverviewPage` (`ui/pages/Overview.kt`, cells in `OverviewCells.kt`, the look in
`LibraryView.kt`, JVM-tested).

- **Toolbar** on the title line at the right: four view segments (Breitbild · Poster · Liste · Kompakt; the focused one
  names its view under it), „⇅ <Sortierung>“ („Name · Z–A“ turned round) and „Filter“ („Filter · 2“). A segment
  switches at once; Sortierung and Filter open the panel. Down → the grid's current title, Up from its top row → the
  chosen segment.
- **Views** (`LibraryView.shape`, Gross/Mittel/Klein each): Breitbild = render.py's 16:10 grid (4/5/6 a row); Poster =
  2:3 with title and „2021 · 3 Staffeln“ under each (6/7/8), badges (episodes left, „Neu“ = added ≤ 14 days and not
  begun, ✓) and progress; Liste = one row per title (thumbnail, title, genre, year, length, ★ rating, the state, ★
  favourite; 8/9/11 rows); Kompakt = posters only (8/10/12), the focused title's line above, and while sorted by name
  the A–Z bar. Rows under the content's bottom line peek in (`RecyclingGrid.peek`); the focus never rests there.
- **A–Z bar:** its letter follows the focus (articles skipped, accents under their base letter); Up/Down move it, and
  250 ms later the grid jumps to the letter's first title, found with one count (`MediaQuery.nameLessThan`, limit 1);
  Left or OK takes the focus there.
- **„Darstellung“ panel** (05 and f1, `ViewPanel`, on `sheet_top → sheet_bottom` over the `scrim`), two pages. From
  „⇅ Sortierung“: Ansicht, Grösse, Sortierung (Name, Neu hinzugefügt, Erscheinungsjahr, Bewertung, Zuletzt gesehen; OK
  again turns it round) and the row „Filter  Ungesehen, 4K ⌄“. From „Filter“: the row „Ansicht · Poster, Mittel, Name
  A–Z ⌃“, Filter (Ungesehen, Favoriten, Angefangen), Bild, Ton und Untertitel (4K, Untertitel vorhanden), Eingrenzen
  (Tonsprache, Altersfreigabe „bis 12“, Studio / Sender, Genre, Jahr: each a list inside the panel; rows without
  choices are left out) and „12 von 36 Titeln“ with „Zurücksetzen“ (the subtitle says „Filme · Alle · 12 von 36
  Titeln“ too: one count without the filters). „bis 12“ = the library's ratings up to that age (`LibraryView.ageOf`:
  FSK/CH/DE/AT and plain ages; US ratings on the safe side, PG at 12; an unknown rating never passes a limit). No HDR
  filter (Jellyfin has none). Every choice applies at once; Back closes the list, then the panel
  (`StackPage.dismiss`). Nothing left: „Keine Titel“ with „Filter zurücksetzen“.
- **Per library** (config `watch.views.movies` / `watch.views.series`: view, size, sort, reverse, filters incl. `uhd`
  and `subtitles`, genre, year, `audio` (ISO 639-2/B), `age`, `studio`): kept across Alle, the genres' pages and Liste;
  defaults Poster, Mittel, Name A–Z, no filter.
- **Data:** a view asks only what it shows (`MediaQuery.facts` and `image`), paged by 60 and cached per query
  (`MediaRepo.page`); „Angefangen“ for series = the series Next Up names. Switching the view asks again, the old items
  stand in until the pages come, so the grid never empties; one `RecyclingGrid` makes the view's cells anew once
  (`reshape(…, remake = true)`).
- **Deviations:** the A–Z bar dims no letter (it would cost 27 counts); a series being watched shows its episodes left
  and its progress together; the scrim leaves the header tools undimmed; Liste's sizes are row heights.

### Live-TV

The programme guide (`ui/GuideView`, driven by `ui/GuideController` on `content/LiveTvRepo`; `LiveSection`), from under
the switch to the content's bottom line, whole rows only. Its controller starts when the section shows, never in the
prebuild's `prepare` (a page built ahead never hides, so nothing would stop it); a guide that does not answer says
„Keine Programminfo“ instead of loading for good.

- **Look** (`guidePalette`): calm channel cells and blocks, running ones `focus_fill`, past ones `inverse`, ink text
  (body for titles and channels, caption for times and the ruler), the now line at 35 % ink behind the titles, the focus
  as the rim with a light veil.
- **Drawing:** a grid layer redrawn only on scroll, data or the minute, and a one-row focus strip; scrolling jumps; no
  child view per broadcast.
- **Keys:** Up/Down the channel (keeping the time), Left/Right the broadcasts; OK on a running or past one starts the
  channel in the operator's app with the TV on the box (`PageHost.playChannel`), on a later one the fairy says when it
  begins.
- **Data:** lineup and logos when the section shows, the window from half an hour ago and more hours as the focus moves
  right, a minute tick; what runs at most every 5 minutes; nothing while the section is left or 10 min after a key.

## Musik

`ui/pages/Music.kt` (`MusicScreen`; design 03/04 library, 25/26 Playlists and Radio, 27/28 all, 13 album, 52
playlist, 14 artist, 08/38/44/53 player). Data only through `content/MusicRepo`. As in the Tizen app: until the
first answer a `LoadingBlock`; a service that does not answer (Spotify's shelves throw when none answered) shows the
`StatusBlock` with the reason (`MusicRepo.lastError`) and „Erneut versuchen“, an empty list „Hier ist noch nichts.“, and
a service with playlists but no albums shows its playlists as the library's row. The artist page says why too.

- **Für dich** (owner 2026-11-29, variant A with C and D; the approved drafts in `docs/design/musik/`,
  `MusicForYouPage`): Musik's start view. „Musik“, „Musik entdecken und wiederfinden.“, the tabs Für dich · Alben ·
  Interpreten · Playlists (· Radio when a service has it; Alben and Interpreten open the library, whose own „Für dich“
  tab comes back), „👥 Gäste“ left of them. **The hero** (cover 350 at the margin, texts from x 512): what plays on the
  music service, else a speaker of the home that plays (the one Navi sent music to first; `HomeRepo` pushed states),
  else what is paused, else what played last. Playing: „Jetzt läuft“ („Pausiert“), the title, „Künstler · Album“, the
  output chip „🔈 <Gerät> ›“ (opens the Audioausgabe), the progress with its times (run on by the clock, once a second,
  resting when idle), and the bar ⏮ · ⏯ · ⏭ · ⛶ (`ActionBar`: ⏯ is the primary, always a labelled pill „Pause“ /
  „Abspielen“ and the first focus; the circles grow their labels when focused; a speaker's ⏮ ⏯ ⏭ go through the home).
  At the end of the bar the **active output's volume** (owner 2026-11-29, variant A everywhere; drafts vol-a-hero-*): a
  round 🔈 that grows into „🔈 ‹ 35 % ›“ when focused (`ActionBar.Action.step`: Left/Right one step instead of moving
  on, Volume below). The active output (`content/ActiveOutput`, one rule for the hero and the player) is Navi itself or
  a Connect device (the service's volume, Spotify's Web API) or a speaker or group of the home (through the home; a
  group's quietest member, every member set); nothing playing, or a device without volume: no 🔈. Nothing playing: „Zuletzt gehört · gestern“, the album or
  playlist, „Weiter bei „Lichtung“ · 2:14“, „▷ Weiterhören“ (the container at the track and position) · Zufallswiedergabe
  · Album öffnen. A new kind of hero puts the focus on its primary. **The rows:** Zuletzt gehört (`recentContexts`: square
  covers with two lines under them, `MediaCard.SQUARE`; an artist round), Deine Top-Künstler (round, 7 a row), Deine
  Playlists, each with „Alle ansehen ›“ (the first two open their list in `MusicGridPage.showList`); first row title at
  682, from a row's last line to the next heading the room of Ansehen's Für dich (team-lead 2026-11-29: 72 + the
  line's descent; rows 365 / 307 apart); nothing editorial. **Scrolled** (focus in the second or third row): the view
  moves so the row above the focused one has its title at 170 (the first row's place in the drafts' „weiter unten“;
  the first row keeps whatever scroll there is), the title, tabs and Gäste give way to „·  Musik · Für dich“
  beside „‹ Zurück“, and while something plays a slim strip stays in the header line: cover, „Titel · Künstler“ and ⏯
  beside it (owner: „ja streifen stehen lassen“). Up from the first row reaches the strip; **OK on the strip scrolls back
  up to the hero** (its ⏯ takes the focus): the hero has every control and the output, the full player is one more
  OK. Back from the rows goes up first. **The backdrop** is the playing (or last) cover as a colour field
  (`ThemeArt.COVER`: decoded at 24 × 24, softened, scaled, 50 % over the gradient and back to it over the lower half;
  baked once per cover like an item's picture, no per-frame cost, no lettering ever).
- **Audioausgabe** (`MusicOutputPage`; draft C; from the hero's chip and the player's room line): „Geräte · über
  Spotify“ (the service's Connect devices: „spielt“ / „bereit“ and ✓ on the active one; OK moves the playback there and
  stops a speaker Navi had sent music to), „Lautsprecher im Haus · über Home Assistant“ (every speaker of the home,
  always: state chip „spielt „Fokus““ / „bereit“ / „nicht erreichbar“, the volume „🔈 35 %“, focused „‹ 35 % ›“ with
  Left/Right; OK sends what plays now — its album or playlist — there through the home and pauses Navi's own playback;
  nothing playing: what played last), the home's group as one row („Ganze Wohnung“: it plays when any member plays,
  showing that member's track), „Lautsprecher gruppieren ›“ (`MusicGroupPage`: the leader — where Navi sent music, else
  the group's leader that plays — with „spielt vor“ and the group's volume, the others with ✓ while they play with it;
  OK joins or lets one go). **Volume** (owner 2026-11-29, on the box; `content/SpeakerVolume`, JVM-tested): a step goes to
  the next multiple of 5 (from 7: up 10, down 5; from 10: 15 and 5); a group — the home's group row, the leader row of
  „Lautsprecher gruppieren“, the Gäste sheet while a group plays — shows its quietest member's volume and a step sets
  every member to the new value, so the group stays aligned. A speaker the service lists too (the same
  name) shows once, as the home's. The lists show when both answered, so no row moves under the focus. The HomePod is
  not shown (owner 2026-11-29: a home hub, never used for music) and the Echo Dots are no speakers here (voice
  satellites without Spotify); a group with an Echo cannot exist (no Spotify, no Sonos sync).
- **Gäste** (`GuestSheet`, draft D; the „Gäste“ pill): a centred sheet over the dimmed page: „Musik vom eigenen Handy
  auf unsere Lautsprecher, ohne Anmeldung am Fernseher.“, the Wi-Fi as a QR code (`WIFI:T:WPA;S:…;P:…;;`, data/GuestWifi;
  config `guests.ssid`, the password the secret `guests.wifi`, shown only inside the code and as „••••••••“), the three
  steps — „Mit dem WLAN verbinden“, „Spotify öffnen“, „Lautsprecher wählen“ naming the home's speakers and the box's
  Android name (its Spotify app registers under it; „TV-Box“ until it is read) — and „Läuft gerade bei Gästen“: the
  first speaker that plays with ⏯ „Pause“ and − 40 % + (pushed states; playing with others: the group's volume, see
  Volume above). Without the Wi-Fi's data the steps take the width
  and a line „Das Gäste-WLAN fehlt noch.“ with „WLAN auf dem Handy einrichten ›“ (the phone page's Gäste-WLAN) follows.
- **The library:** tabs for what some service offers (Für dich · Alben · Interpreten · Playlists · Radio), a service switch
  „Alle · Spotify · …“ when several are ready, the hero (cover or the artist round, ▷; while something plays:
  „Jetzt läuft · <Interpret>“ with „▷ Player öffnen“ and „Titel ansehen“), the row „Deine Alben · 42“
  (`MusicService.count`) with „Alle ansehen ›“ (`MusicGridPage`, paged by 50).
- **Album and playlist** (`TrackListPage`): ▷, „Zufallswiedergabe“ when the service can shuffle, the tracks (paged);
  a playlist whose tracks the service hides plays as a whole. **Artist** (`ArtistMusicPage`): round picture, ▷, „Alle
  Titel“, the artist's albums (else further artists).
- **The player** (`MusicPlayerPage`, full screen): cover, title, artist, the room line; ⏮ ⏯ ⏭ (⏯ flips at once)
  and the volume (owner 2026-11-29, variant A, `VolumeButton`, draft vol-a-player-gruppe: a round 🔈 at the end that
  grows into „🔈 ‹ 35 % ›“ on the veil with the rim when focused, Left/Right one step); it follows the active output
  like the hero (a speaker of the home: its pushed state, controls and volume through the home, no seeking, the room
  line „Lautsprecher Wohnung · 3 Lautsprecher ›“); the backdrop is the cover's colour field on the dark gradient
  (`dark/cover:`, 45 % under a 35 % veil); the progress runs on locally and seeks with Left/Right (−10/+30 s, adding up)
  when the service can; Right from the room line opens „Als Nächstes“ (`QueuePanel`; Right from ⏭ is the volume); a station shows „■ Radio beenden“ and „● LIVE“. The room line is a pill (owner
  2026-11-25, design 50): OK opens the choice of the service's devices („Navi · auf diesem Fernseher“ …), picking one
  moves the playback there (`MusicRepo.devices`/`transfer`); since 2026-11-29 that is the Audioausgabe page above.
- **`MusicRepo`:** every ready `MusicService` merged (or the switched one), each a `MusicSource` for the pages; lists
  cached 5 min; what plays asked every 5 s only while a view watches it, not 10 min after a key; stale answers dropped;
  play and controls on `Bg.flows` (Spotify's first ▷ may wait for its player); the lists go when the accounts change.
  It alone picks a service: „what plays“ is the first that plays, else the first that has something — for the pages,
  Start's card, the background music and the API.
- **Deviations:** the tabs keep one order; album and artist pages focus ▷ first; tracks show their length left of ›;
  the switch is untested with two real services.

## Apps

Owner 2026-12-04: variant B „Bühne“ of the drafts `docs/design/apps/` (b1–b6, generator
`docs/designs/fokus/pages_apps.py`; the variants A „Raster“ and C „Regal“ were not chosen). One page (`Nav.APPS`,
docs/navigation.md → Apps): the focused app's stage above, one row „Deine Apps“ below. Shared behaviour in
`ui/pages/AppsShared` (`AppsBase`: the row, OK, the options, arranging, the live TV app's programme), the words in
`ui/kit/StageCopy` (one view: chip, kind line, title, facts, bar, „Danach: …“, while arranging the paragraph and the key
caps), the tiles `ui/kit/AppTile` (the banner, else the icon and name on the surface); data `content/AppsRepo`.

- **Fokus** (`ui/focus/FocusApps`, b1–b4): path „Home · Apps“. The stage is the page's background, baked once per app
  (`ThemeArt.STAGE`: the live TV app — the design's landscape sharp at the right over its colour field, fading to the
  left and down, a shade under the header, at two thirds of the screen; `theme/StageArt`; any other app: the colour field of its banner, `ThemeArt.IMG`, with the banner
  itself sharp as a card 560 × 315 at the right content edge, its top on the chip's, radius 22, a soft shadow — draft b7,
  owner 2026-12-04: the banner blown up looked pixelated, apps bring 320–480 px banners); it follows the focus after 250 ms at rest, the neighbours' are baked ahead. Words from y 196 at
  the margin: the chip (the app's icon 52 on a calm box, the kind 24 / the live TV app's name), the live TV app's
  „● Jetzt auf <Sender> · 20:15 – 21:00“ (22, the dot in `on`), the title 84 bold, „Dokumentation | noch 32 Min. |
  Zuletzt geöffnet …“ (22, hairline separators), the bar 420 × 4, „Danach: <Titel> · 21:00“ (21, muted); then the
  buttons 60 tall 40 below (`FButton`: „▶ <Sender> weiterschauen“ / „→ Öffnen“, „Programm“ for live TV, „…“ round).
  „Deine Apps“ (22, muted) at 762, the banners 300 × 169 from y 780, 30 apart (`RecyclingRow` beyond the screen's
  width, the next banner cut at the edge), the focused one with the white rim and lifted 3.5 % (`AppTile(lift)`: its
  own scale, nothing laid out again; the row has 44 px of room inside for it), its name and kind under it (22 / 20),
  the hint „OK öffnet die App · ▲ ihre Aktionen · lange OK: Optionen“ at the bottom (19).
- **Klar** (`ui/pages/AppsPage`, b6): „‹ Zurück“, „Apps“ / „Wähle eine App.“, the stage as a picture card (m … right,
  y 262, 400 tall, radius 30): the landscape for the live TV app, else the app's banner blurred as the picture with
  the banner itself at the right, a shade from the left; its words in white from (56, 46): the chip 44 with „● Live-TV ·
  jetzt auf <Sender>“, the title 62 bold, the facts 23, the bar 380 × 5, Klar's glass buttons (`TextButton(inverse)`).
  „Deine Apps“ (24 bold), the banners 290 × 163 from y 772, 26 apart, Klar's rim, the name under the focused one.
- **Options** (b3, a long OK or „…“): Klar's `OptionsSheet` beside the tile (both designs): the app's name and kind,
  Öffnen · Anordnen · Ausblenden, a hairline, App-Info („Android“: the system's app details).
- **Anordnen** (b4): the tile rises 32 px and grows 6 %, its neighbours step 24 px aside, ‹ › discs beside it; the stage
  says „Anordnen“, „Platz 2 von 16.“ and the keys (‹ › verschieben · OK ablegen · Zurück abbrechen). The order is one per
  box (the drafts' „gilt für dieses Profil“ is not built).
- **Full-screen Start** (b5, `ui/start/SpotlightStart`): „Apps“ between Spielen and Zuhause in its menu; the slide shows the app used
  last (`AppsSummary`: the live TV app with what runs, „▶ <Sender> weiterschauen“; any other app over its blurred
  banner, „→ Öffnen“) and „Alle Apps ›“; up to three more apps used last as banners 224 × 126 at the right, 22 apart,
  their bottom on the buttons' bottom (y 916), the last one's right edge on the margin, „Ebenfalls zuletzt“ right-aligned
  18 px above them. Live-TV's slide has „Programm“ beside its play action (Ansehen's guide). Zuhause is the last slide
  (2026-12-05): the weather picture full-screen, „Zuhause“ · „12°“ · „Bern · Leicht bewölkt“ in the slides' words and
  one action „→ Zuhause öffnen“ (no favourites, no extra button).

## Spielen

`ui/pages/Play.kt` (`PlayScreen`; the owner's renderings 16-a1 and 17-a2b, variant A „Konsolen im Bild“; design 29
Quellen, 15/45/46 details, 09/39/40/75/76 HDMI). Data only through `content/GamesRepo`. Without a console the page is
the design's empty state (19): „Noch keine Konsole“, a sentence, „Quellen einrichten“ (Einstellungen → Quellen) and
„Spielen ausblenden“ (Allgemein → Bereiche).

- **Consoles** (`ConsolesPage`, every set-up console): the shown console's name, „● Bereit · HDMI 3“ and what runs on
  it; a row of console pills (`ConsolePill`): Left/Right show a console at once, OK starts it, Down goes to its games;
  right the console in the scene (`ConsoleStage`: a haze of gradients and `sources/<id>_shot.png`, staged by
  `tools/consoleshot` from the owner's renderings `art/sources/<id>_render.png`; else the card art
  `sources/<id>_card.jpg` from `tools/consolecards`). Where a console fills the screen or a stage wider than the card
  (the full-screen Start's Spielen slide, Fokus's Spielen hero) it is `sources/<id>_wall.jpg` (the whole key art at
  1920 × 1080, same tool), decoded at the display size. Below „Zuletzt gespielt auf …“ with its games (`GameCard`; OK
  starts the console), or a panel that says why there are none („Noch kein Konto verbunden“ with „Am Handy
  anmelden“). Built ahead, the page warms every console's picture (`warmPictures`), so the first move onto one is one
  short frame.
- **Quellen** (`SourcesPage`, cards in each console's colour) and **details** (`ConsoleDetailsPage`).
- **HDMI view** (`HdmiPage`, full screen on `dark`): shown while the source plugin switches the TV; then the source's
  `signal` is asked up to three times 1.5 s apart. A picture or no way to tell: quietly back to Start. No picture: the
  TV shows the box again with what to check and „Quelle wechseln“.
- **`GamesRepo`:** config `sources[]`, the source plugins (ready → „Bereit“), the game accounts (online, recently
  played; at most every 5 min for the page and Start's card together), `artUrl` and `shotUrl`.

## Zuhause

`ui/pages/Home.kt` and `HomeViews.kt` (`HomeScreen`; approved renderings 06 Übersicht, 07 Alle Geräte, 08 a favourite
set; design 60 a room, 10/41/47 light, 61 blinds, 62 heating, 30 scenes, 56 a scene, 57 its confirmation, 20 no
connection). Each view watches what it shows while on top. **OK on a device always opens its control page** (owner
2026-11-24: no toggle, no long press).

- **First view** (`HomePage`): „Übersicht“ / „Alle Geräte“ on the title line (the choice stays while Navi runs).
- **Übersicht** (06 with the scenes; owner 2026-11-28: „Zuhause: nur Geräte, keine Szenen? Können wir die Szenen auch
  einfügen?“): the favourites (below), then „Deine Szenen“ at 668: the scenes `HomeRepo.scenes` gives (the chosen
  `home.scenes`, else every scene of the home) as 30's picture cards (`MediaCard` on the design's tile art, 200 tall,
  five across like the rooms, more scroll sideways; „Filmabend zuletzt“ at the right names the scene run last from
  Navi). OK runs a scene like a scene favourite: at once (the fairy: „Filmabend ausgelöst.“), one that also switches
  things off (`confirm`) opens its page first. Then „Deine Räume“ 324 px lower (992, the rooms from 1032): taller than
  the screen, the Übersicht is a `ScrollLayer` that rests 324 px up while a room has the focus (the scenes where the
  favourites were, the rooms in their usual place) and at its top otherwise (the rooms peek in 20 px under the scenes,
  their names below the line); scrolled, nothing draws above 280. Up/Down go from row to row by the geometry. Without
  scenes the rooms take their place at 668/708 and nothing scrolls. Without favourites the first scene (else the first
  room) is the first focus.
- **A room** (`RoomPage`): a card per device (`HomeDeviceCard`), „Szenen“ last (the room's own scenes); a room with one
  device opens its control at once.
- **Controls** (`ControlPage`): the room, the kind, the value, the slider (5 % steps; while held it sends at most every
  250 ms and the final value on release, and keeps the person's value 1.2 s before following the pushes), the stepper
  (by the entity's `step`), the on/off action (lights: primary with the focus; blinds, media, heating: secondary, the
  slider or „−“ has the focus) and „☆ Zu Favoriten“.
- **Scenes** (`ScenesPage`: a room's „Szenen“, the favourites page's „Szenen“), a scene (`ScenePage`: „Szene
  aktivieren“, the devices it sets where the home tells them, „☆ Zu Favoriten“) and its confirmation (`SceneDonePage`,
  replaces the scene's view; „Fertig“ → back, „Geräte ansehen“ → the room).
- **`content/HomeRepo`:** rooms cached 10 min, the scenes (the owner's `home.scenes`, else every scene), one cache of
  states. **Pushed:** a view opens `watch(ids)` while shown (Home Assistant: one `subscribe_entities` each on the shared
  socket); only a home without push is polled (10 s while shown, not after 10 min without a key); states a push did
  not bring within 1.5 s are asked once. **Optimistic:** the cache shows the new value at once, the call runs on a
  worker, pushes for a just-set entity wait 1.5 s; a failure says why (the fairy) and asks the real state again.
  `HomeText` words a device by its `DeviceKind` (nothing reads entity ids). The API and the phone page use the same
  repository.
- **Deviations:** one card per light in a room (60 shows one „Licht“ card); a light that is off loses its colour (Home
  Assistant reports none); a scene lists devices only where the home tells them.

### Zuhause favourites

- **Config** `home.favorites`: entity ids of devices and scenes in order, at most six, none by default.
  `content/HomeFavorites` (pure list rules, JVM-tested) and `HomeRepo.favorites/addFavorite/removeFavorite/
  setFavorites`. Set on a device's control page or a scene's page, ordered on the edit page or the phone page. A scene
  favourite is a chosen scene (`home.scenes`, by `HomeScene.id`: its entity, else its action; `HomeRepo.chosenScene`:
  its label and how it runs, whatever state its entity has, e.g. a switch used as „Gute Nacht“), one the home has, or
  an entity of a scene's kind (`FavoriteBinder.scene`).
- **Übersicht (06):** „Favoriten“ with „Favoriten bearbeiten ›“, six tile places (`FavoriteTile`: the icon disc in
  `on`/`heat` or faint ink, the live value, the name, „Wohnzimmer · Lila“, a level bar; `lit` while on). A scene tile
  shows its name, „Szene · 4 Geräte“ and „▶ Starten“; OK runs it at once (the fairy: „Filmabend ausgelöst.“), one that
  also switches things off (`confirm`) opens its page first. Without favourites one tile „Favoriten wählen · Geräte und
  Szenen“ → the favourites page. Then the scenes and „Deine Räume“ (above): `RoomCard`s (five across): name, „3 von 7
  an“ (`HomeBoard.isOn`), up to two chips, „Öffnen ›“.
- **Setting one (08):** „☆ Zu Favoriten“ / „★ In Favoriten“ (`IconPill`) beside the main action with one line under it;
  with six favourites the line links to the edit page. Down from a slider goes to the action, not the pill.
- **Favoriten bearbeiten** (`FavoritesPage`): the favourites as tiles with „Entfernen“; OK picks a tile up, the arrows
  move it, OK puts it down; stored then and when the view is left. The ways to add one: „Alle Geräte“ (primary) and
  „Szenen“ (while the home has scenes; `ScenesPage`, OK opens the scene's page with „☆ Zu Favoriten“), under the sentence
  without favourites (440), under „Weitere hinzufügen“ (790, the buttons at 830) with some, none with six.
- **Start's live card:** the first two favourites as mini tiles (`HomeSummary`): a device with its live value, a scene
  with its name (a chosen one's label) and „Szene“, never lit; OK opens the device's control page or the scene's page
  over Zuhause (Back: the Übersicht).
- **Deviations:** no light colour dot on the icon (the contract has no colour); icons follow the kind, not the name;
  an off heating reads „Aus“.

### Alle Geräte

Every device of the rooms in four columns (`DeviceBoard`, eight rows a column; `DeviceRow`: icon disc, name, ★ for a
favourite, value; `veil` at 55 % while unreachable). „⇅ Nach Raum“ cycles Nach Raum → Nach Name (columns „A – E“) →
Nach Typ; „Nur eingeschaltete“ keeps devices that are on (`content/HomeBoard`, pure, JVM-tested). Keys are explicit:
Up/Down in a column (scrolling by whole rows), Left/Right to the same row of the next column, the window of columns
moves by one at the ends. One watch while the first view shows; a push binds the tile, card and row that show the
device. Views are fixed and bound by index; icons are the renderings' line icons (`res/drawable/ic_home_*`, one tinted
copy per view). Devices only (the scenes are the Übersicht's row).

## Einstellungen

### The model

The settings are data (`app/…/settings/`), and `SettingsModel` is the one place every row lives (added once, there;
every setting is also in `/api/v1/config`).

- `SettingsCategory` (id, label, icon, `headings()` without building it, `items()` built when shown) and one
  `SettingItem` kind per kind of setting: `Heading`, `Note`, `Toggle` (a second line or one per state), `Choice`
  (options, `describe` for a value's line), `Slider` (0..100 in steps), `Action` (a status value, ›, `visible`, `run`),
  `Removable` (OK twice), `Info` (`stacked` for long values) and `Apps`. Getters are read where a value is shown; texts
  are made when a category is built.
- `SettingsModel.categories(host)` and `IDS` (the API's `navigate` categories). `SettingsHost` (made by
  `settingsHost(act)`) gives the model a context, `open`, the restart (config flushed, CLEAR_TASK, process killed) and
  `platform()`, the system's facts for System (`Platform`: the OS's name and version, its build date and security
  patch, the kernel's version and build date; `system/SystemInfo`: `Build` and uname(2) — SELinux keeps `/proc/version`
  from apps — asked once at the start on `Bg.cpu`, the line parsed by core `KernelVersion`), so it knows no view and the
  Tizen app words its own platform the same way. A plugin is set up where `Routes.setupOrNull` says (Profil too); `SettingsModel.loginLine` says
  when a login runs out.
- **Principles:** one row kind per kind of setting; section headings that never repeat the row under them; notes only
  where a rule is not obvious; every list fits or scrolls with the focus; removing takes OK twice; grouping by what
  people look for; platform rows only where they exist.

### Categories and rows

| Category | Section | Rows |
|---|---|---|
| **Allgemein** | Sprache | Anzeigesprache: Auto (<language>) / every bundle by its own name · „Jetzt neu starten“ (only after a change) |
| | Bedienung | Startseite: Karten (`design`) / Live-Karten (`cards`), the second line explains (`ui.startStyle`) |
| | Bereiche | a note, then one toggle each for Live-TV, Filme, Serien, Anfragen (second line „In Ansehen“, or why it does not exist), Musik, Spielen, Zuhause, Apps (`ui.navHide`, docs/navigation.md → Areas) |
| | TV-Box | Menü-Taste öffnet Navi („Kurz drücken: Navi · lang: Live-TV“) · Navi beim Einschalten (`power.showNavi`) |
| | Einrichtung | Assistent starten · Am Handy einrichten |
| **Fee** (id `look`) | – | Fee zeigen (`fairy.enabled`) · Bewegung: Lebhaft / Ruhig |
| **Klänge** | Oberfläche | Effekte · Lautstärke Effekte · Ton beim Navigieren · Ruf der Fee („Nur mit eingeschalteter Fee“ while she is off) |
| | Startseite | Hintergrundmusik („Leise, nie über anderer Wiedergabe“) · Lautstärke Hintergrundmusik |
| **Ansehen** | Wiedergabe | Player: Navi-Player / App der Mediathek (Moonfin) (`watch.player`) · Bevorzugte Audiosprache (`watch.audioLanguage`) · Auswahl pro Serie merken (`watch.rememberPerSeries`) |
| | Untertitel | Untertitel-Modus: Standard / Immer / Nur erzwungene / Aus · Untertitelsprache · Untertitel-Grösse, -Hintergrund, -Position (`watch.subtitle*`; the player's menu changes the same values) |
| **Musik** | Apps auf „Musik“ | a note; „Apps auswählen“ (`music.apps`) |
| **Apps** | Apps auf der Seite „Apps“ | a note; „Apps auswählen“: every TV app with ✓ while the Apps page shows it, OK hides it or brings it back (`apps.hidden`) |
| **Quellen** | Externe Quellen | a note; one toggle per source („Konsole · HDMI3 · weckt mit …“), „Noch keine Quellen eingerichtet.“; „Aufwecken“ (the phone page, with a home) |
| **Zuhause** | Startseite und Szenen | Am Handy anpassen · Wetter auf der Startseite (Automatisch or one of the home's weather entities, `home.weather`) · Wetterbilder (Standard / „Eigene · 12 von 16“, OK opens the phone page there) · Standardbilder verwenden (while own pictures exist) |
| | Szenen | each chosen scene, removable |
| **Dienste & Zugänge** | Dienste | one row per plugin: „bereit“ / „Einrichten“, the reason or when its login runs out as the second line; OK opens its setup where it has one |
| | Fernzugang | Tailscale with its status (OK opens its page; docs/plugins.md → Tailscale) · „Über Tailscale“ while on and in use |
| | Steuerung von aussen | REST-API (`api.rest`) · MCP für KI-Agenten (`api.mcp`), at once, the second line per state (docs/api.md) |
| | Zugänge | the paired clients („seit …“, removable), „Noch keine gekoppelten Geräte.“ |
| **System** | Navi | Version („Navi 1.83 · Build vom 5.12.2026“: the build's commit date, `BuildConfig.BUILD_TIME`) · Update („Navi 1.84 verfügbar“, OK installs; „Aktuell“, „Wird geladen …“; the second line how it will install or what failed) · Nach Updates suchen („Zuletzt gesucht: vor 2 Std.“) · Automatisch aktualisieren (`update.auto`; the three only in the sideload build, docs/install.md → Updates) · Datenschutz (the Play build's `navi.privacyUrl`, else none) · Navi als Startbildschirm (where the vendor allows another home app; not in the Play build) |
| | Android | Version („Android 12 (API 31) · Build vom 30.11.2022“: `Build.TIME`) · Sicherheitspatch · Kernel („Linux 5.10.136 · Build vom 14.10.2022“, else „· Build-Datum unbekannt“) · Android-Einstellungen · Entwickleroptionen (not in the Play build) |
| | Steuerung | Steuerung (API) · MCP (Sprachmodell) · TLS-Fingerabdruck (SHA-256) |
| | Entwicklung | Leistungsanzeige · Neu gezeichnete Bereiche · Überzeichnung (without the box shell „Braucht die Box-Freigabe (Assistent)“); `debug.*` |
| | Open Source | Navi's licence, the icons, each plugin's parts (Tailscale's Go modules): one note each, last |

„Apps auswählen“ ticks apps into `music.apps`, or (category Apps) takes them off the Apps page and back (`apps.hidden`;
the page's own „Ausblenden“ does the same).

### The page

`ui/pages/Settings.kt` (`SettingsScreen`; design 17 areas, 31–35 a category, 49/50 choice), the design's split list:

- **Areas** (`AreasPage`): the categories as rows („Allgemein ›“); the panel on the left explains the focused one (its
  first section headings, a line, „Allgemein öffnen“).
- **A category** (`CategoryPage`): its rows under its headings („Anzeigesprache · Deutsch ›“, „Effekte · An“, a volume
  with a small track); the panel explains the focused row (value, second line or the section's note) and offers its
  action (Ändern, Einschalten / Ausschalten, Öffnen, Entfernen). Toggles switch in place, volumes move with Left/Right
  in 5 % steps, removable entries take OK twice („Nochmals OK zum Entfernen“; leaving the row cancels), info rows only
  read (the TLS fingerprint can be focused to show it whole). A section of notes alone lists each note as a row that
  only reads, so the focus reaches it (`categoryEntries`, JVM-tested). Long lists scroll with the focus (`ScrollList`):
  a focused row brings what only reads right above it (its heading, System's versions) where all fit, the first rows
  scroll to the top and the last focusable one as far down as it stays whole, so rows the focus never reaches show
  again after scrolling back (owner 2026-12-05).
- **A choice** (`ChoicePage`): „<Einstellung> wählen“, what the value means, one row per value with ✓ on the chosen
  one; OK chooses and stays. The apps of a page use the same view.
- Back from a category returns to the areas; Back from a subpage (wizard, phone page, a setup) returns to the category
  it was opened from. The API's navigate opens a category (`showSection`).
- **Deviation:** Navi's ten categories instead of the design's (Anzeige, Ton, Netzwerk, Fernbedienung, Über Navi).

## Suche

`ui/pages/Search.kt` (`SearchScreen`, the header's search tool; design 16, 42, 54): the field, the keyboard (A–Z, 0–9,
Leerzeichen, ⌫ Löschen; a hardware keyboard types too) and on the right „Zuletzt gesucht“ (the last five searches that
led somewhere, kept on the box). While typing, the hits show there instead: `content/SearchRepo` asks 300 ms after the
last key the library, every ready music service and the home's rooms and devices by name, each on a worker, and drops
answers to an older query. „Alle Treffer zeigen“ opens them as cards (`SearchResultsPage`); no hits: „Keine Treffer“;
a source that failed says why (its reason in plain words), so a library that is down does not read as a spelling error.
With a ready request service (H2), the titles the library lacks follow its own hits under „Nicht in der Bibliothek“,
each with its state's chip at the right (the row's own › gives way to it); OK opens their page at the service.
OK on a hit opens it in the search's own stack (details, episodes, an album or artist, the player, a room, a device).
Deviation: the hits and „Keine Treffer“ stand beside the keyboard (16 shows only the recent searches, 42 replaces the
keyboard).

**Sprechen** (owner 2026-11-29, H1, draft h1-sprachsuche; `VoiceInput`): the bottom row is Leerzeichen · Löschen ·
Sprechen. With a speech recognition service and an audio input on the box (asked once on a worker), the first press
asks for the microphone (`RECORD_AUDIO`); listening, the field shows the microphone, „Ich höre zu …“ over the words so
far and nine loudness bars, the keys fade; OK ends and searches the words as if typed, Back cancels; nothing understood:
the fairy says so. Without a recognizer, a microphone or the permission, „Sprechen“ opens „Suche auf dem Telefon“ (the
phone page's search field; `PhoneDictation`): the phone's keyboard types or dictates, the words arrive in Suche, which
closes the phone page and searches. Left out: the draft's bubble „Sprich jetzt. OK beendet, Zurück bricht ab.“ (owner:
no hints that state the obvious).

## Profile

Owner 2026-11-29, I1 (drafts i1-profile, i1-profile-pin, i1-profil-wechseln; `content/Profiles`,
`ui/pages/ProfilesPage.kt`): a profile is an account of the media library signed in on this box
(`MediaLibrary.accounts`; Jellyfin keeps one login per account). „Wer sieht gerade fern?“ (`ProfilesScreen`, full
screen): the title centred (300; its line under it went, owner 2026-11-29), the profiles' circles of 200 in a row
(from 388) (the account's picture, else its initial
on #7899BD, #34466A or light), the name under each with a lock when it has a PIN (the profile's name in Navi, owner
2026-11-29: Jellyfin users have only a user name — verified 2026-11-29: `UserDto` of Jellyfin 10.11.0 and master has
`Name` as its only name field (`ServerName` is the server's), `UserConfiguration` none — so Navi keeps its own per account, config `profiles.names`, set on the
phone page's Profile section „Name“; without one it is derived from the user name: split at . _ - and spaces, each part
capitalised, „patrik.burkhalter“ → „Patrik Burkhalter“, a name without those stays as it is; its first word is the
first name of Start's greeting; the picker, the header's initial, Einstellungen → Profile and `GET /profiles`
`displayName` use it); the guest (`profiles.guest`) last as
„Gast“. OK switches the library's account (a PIN first: the sheet with four dots and the keypad, the remote's digits;
„Falsche PIN“ clears), drops every cached answer (`MediaRepo.accountChanged`) and opens Start: continue watching, the
list and Für dich follow the account; Spotify, Zuhause and the consoles stay shared. It asks at a cold start and after
standby (the screen-on receiver) while „Beim Start fragen“ is on and there are two or more profiles, never on the Menu
key; the header's profile tool shows the active profile's initial and opens it (the accounts row at 738) (without a media library: Einstellungen →
Dienste & Zugänge). The picker replaced the accounts page „Profil“ (owner 2026-11-29): the accounts are in Dienste &
Zugänge, one row „Konten und Dienste ›“ under the profiles leads there. PINs are Navi's own (four digits, set
on the phone page, kept as SHA-256 in the secrets); accounts are signed out on the phone page (section Profile).
**„Profil hinzufügen“** (owner 2026-12-05: „bräuchte es bei der Profilseite dafür nicht einen Button“): the row's last
circle (calm, a plus; the profiles and it centred together, 280 apart) while the library can add accounts
(`MediaLibrary.addsAccounts`), Klar and Fokus. OK opens a centred sheet over the dimmed picker (1240 wide; Klar's type
and pills, Fokus's guests-sheet sizes and `FButton`s): the title, one line, then two columns divided by a hairline —
„Hier am Fernseher“: the library's code large (Jellyfin's Quick Connect, approved in a Jellyfin app signed in with the
account that is to come; the plugin's words under it), „Am Handy“: the QR code to the phone page's Profile section
(account and password; the password is not stored). „Warte auf die Bestätigung …“ at the left of the buttons' line,
„Schliessen“ at the right, „Neuer Code“ beside it once a code expired (5 min) or failed. Quick Connect off on the server:
the left column says so, the QR way stays. The first account added either way closes the sheet and the picker focuses
it (a known account is renewed, never twice; the active profile stays until OK); Back closes it, ends the code's polling
and puts the focus back on the tile. Built in an idle moment after the picker shows (`ProfileAddSheet`, `ProfileAdd`). Einstellungen → Allgemein → Profile: „Beim Start fragen“, Gast, „Profile auf dem
Telefon“. Left out: the draft's hint line under the circles.

## The player

`app/player/`: the platform `MediaPlayer` (hardware decoders) on a `SurfaceView`, so video goes to the box's 4K video
plane and the UI plane only draws the overlay. The device's abilities come from `MediaCodecList` once
(`PlaybackDevice`); the library plugin resolves the stream (`MediaLibrary.playback`: direct play, remux or transcode)
and gets the reports (start, every 10 s while playing, every 4 min while paused, pause, stop; a stop after an error is
marked failed). Overlay per 06/36/37: title, progress with elapsed / total, the control bar; OK = pause/play,
Left/Right = −10/+30 s (held: faster), Back = stop (position saved); resume asks „Fortsetzen ab 1:24:18 / Von vorne“;
at an episode's end, the next one. Config `watch.player` = `navi` (default, when the plugin can stream) | `external`
(the library's app, Moonfin's deep link). Look: the video template with the design's tokens (`PlayerViews.Style`).

### The player's menu

Owner 2026-11-24: „die ganzen Einstellungen, die man in Jellyfin oder Moonfin machen kann“. The design has no player
menu: it is built from the video template's parts (the tokens, the rim, the music queue's dark panel).

- **Control bar** (`PlayerMenuViews.ControlBar`, one view drawing every button): ⏮ · −10 s · ⏯ · +30 s · ⏭ on the
  left, Audio · Untertitel · Qualität · Geschwindigkeit · Bild · Kapitel (with chapters) · Folgen (episodes) · Info on
  the right; 64 px round buttons, the rim for focus, the focused button's name above it. Title and progress sit 76 px
  higher than in 06 (`ControlBar.LIFT`).
- **Keys** (`PlayerActivity`): chrome away: OK = pause/play, Left/Right seek, Up/Down bring the chrome. Chrome shown:
  three focus rows (the floater — the skip pill, next episode —, the progress knob, the bar). Back: closes a menu →
  cancels a pending seek → dismisses the next episode → hides the skip pill → hides the chrome → leaves. CAPTIONS, MEDIA_AUDIO_TRACK, INFO,
  TV_ZOOM_MODE and MEDIA_PREVIOUS/NEXT act directly.
- **Panels** (`PlayerMenu`, built when opened from the stream that plays, GONE when closed; the focus lives only in a
  panel): Audio („Deutsch · E-AC3 · 5.1“); Untertitel (Aus, every track, Darstellung: Grösse, Hintergrund, Position —
  saved as the defaults — and Verzögerung ±10 s for the item; picture subtitles are burnt in by the server); Qualität
  (Original, Automatisch = the box's 60 Mbit/s, 40 … 2 Mbit/s below the file's rate; lower means a transcode);
  Geschwindigkeit (0.5–2×, pitch kept; passthrough sound cannot be sped up and the menu says so); Bild (Anpassen,
  Füllen, Strecken); Kapitel with stills; Folgen (the season's episodes); Info (method and reason, container, video,
  sound, bit rates, the decoder, the box's output and passthrough: `DeviceCaps.outputFacts`).
- **Defaults** (Einstellungen → Ansehen; never written to the server): audio language (`watch.audioLanguage`),
  subtitle mode and language (`watch.subtitleMode`/`subtitleLanguage`), „Auswahl pro Serie merken“ (a track picked
  in an episode is kept per series, the 100 most recent: `SeriesMemory`). Applied when a stream is resolved without a
  choice (`Tracks.choose`, JVM-tested); a second resolution only when the choice needs a new stream
  (`Tracks.needsNewStream`).
- **One way to a new stream** (`PlayerActivity.restream`): a track change, another quality and a fallback all ask the
  library again from where it is (`Resolution.quality` → `PlaybackDevice.withMaxBitrate`); speed, delay, picture and
  subtitle look stay.
- **Überspringen** (G1, drafts g1; `Marks`, `SkipPill`): the library's media segments — intro, recap, outro (the
  credits; „credits“ counts as outro) and preview — show „⏭ <Teil> überspringen“ at the bottom right as Einstellungen →
  Ansehen → Überspringen says per kind (`watch.skip.<type>`): „Automatisch“ (the default since 2026-12-08: the
  countdown of `watch.countdown`, 3–30 s, default 5, the same for the next episode's card, counted down in the pill: the passed part under a veil, the seconds at its end; then it skips, OK at once), „Nie“. Back hides the
  pill for that part. The credits' pill only without a next episode (films, a season's last): with one, its card takes
  the credits. The bar draws every skippable part as a lighter stretch and names the one with the pill above it. The
  settings list a kind once the library has delivered it (`watch.skipSeen`), „Fragen“ (OK skips) and „Nie“ beside it.
- **In the menu** (owner 2026-12-08): Fokus's bar shows „Audio und Untertitel“ and „Optionen ›“ on the right edge beside
  the centred transport at all times. Optionen has „Merken“ (✓ when on the list; an episode's is its series') and
  „Gesehen · nächste Folge“ / „Gesehen · beenden“ (the stop is reported first, then the item is marked watched, so its
  position does not stay as the resume point). The progress bar has a gap at each chapter's start.
- **„Schaust du noch?“** (G2, draft g2; `StillWatching`, `StillCard`): an episode without a key counts; at the
  next-episode offer of the n-th in a row (`watch.stillWatching` 2–5, default 3, 0 = Aus; Einstellungen → Ansehen →
  Pausen) and after two hours without a key, the dark card in the middle asks: „▷ Weiter“ (focused; Back too), „Stopp“
  and „Hält in 1:00 an“ counting down, then the player pauses. „Weiter“ after the episode ended starts the next one. A
  key or a `POST /player` command counts as someone there.
- **Spulen-Vorschau** (G3, draft g3; `TrickplayPreview`, `PreviewView`): while scrubbing, the library's trickplay
  picture at the target above the knob (320 px, rounded, a light rim, inside the margins) and the target's time above
  the knob instead of „Spulen“; the floaters step aside. A tile (Jellyfin: 10 × 10 pictures) is fetched once and only
  the wanted picture decoded from it (`BitmapRegionDecoder`, RGB 565, ≤ 2 tiles kept, the newest position wins on one
  thread). No trickplay data: the bar as before.
- Not built: audio delay, a second subtitle line, a bandwidth test.

### Structure and threads

- `Player.play` resolves through the library Ansehen shows (`MediaRepo.library`; with `ui.demo` `DemoLibrary`, which
  hands over to `DemoMedia`'s clips); `Player.warm` measures the decoders and reads the language table and series
  memory 5 s after the start.
- `PlaybackSession` (one per stream: prepare, resume check, seek, buffering, end, errors, reports) talks to the platform
  through `Engine` (`MediaPlayerEngine`) and to time through `Timers`, so it is JVM-tested with fakes;
  `SubtitleController`, `Marks` (the skip pill, next episode), `StillWatching`, `PlayerPrefs` and `PlayerText` (the menu's rules,
  JVM-tested).
- Threads: reports on their own thread (`Reports`); players released one after another (`Releases`), a new stream
  prepares only after them (the box has one 4K/HEVC decoder); players are made on `PlayerThread`, so the platform's
  event work runs there, while the calls that steer a stream stay on the main thread.
- **Fallback** (like Jellyfin's clients and Moonfin): a stream that does not play is asked for again with less kept
  (core `PlaybackFallback`: NONE → REMUX → TRANSCODE → the error view). `PlaybackSession.fallbackAfter` (JVM-tested)
  decides: no audio track although the source lists some, a stall (15 s; 45 s for a transcode), an error a server
  stream can fix, a picture the platform cannot decode; never for a refused token, a missing file or a dead server. A
  black shutter (`PlayerOverlay.shutter`) covers the old frame until the next stream's first.
- **Demo streams:** `python3 -I tools/demo_media/demo_media.py fetch` then `… serve` (range requests; `ui.demoMedia`,
  default `http://10.0.2.2:8642/`); `demo:movie` has tracks, chapters and Info facts, `demo:s1e1` … `s1e3` a season,
  `demo:fallback` and `serve --rate …` force the fallback ladder.

## Data (`:core`)

All with defaults, so a plugin that lacks something still compiles; the UI hides what is missing.

- `MediaLibrary`: `items(MediaQuery)`, `genres`, `years`, `details` (+ `upcoming`, `trailers`), `seasons` (+ a card
  picture), `episodes`, `nextUp`, `nextUpList`, `setFavorite`, `setPlayed`, `resetProgress`, `hideNextUp`,
  `continueWatching`, `search`, `playback`, `report`; `MediaItem` (kind, year, runtime, series, favourite, played,
  rating, age rating, resume position, a series' status and last year, premiere, trailers, counts, added, genres, last
  played); `MediaQuery` (sort and direction, filters, `nameLessThan`, `search`, the `facts` and `image` a view shows).
- `MusicService`: `features`, `albums`, `artists`, `playlists`, `stations`, `tracks`, `artist`, `queue`, `seek`,
  `shuffle`, `count`, `devices`/`transfer`, `search`, `loginExpires`. Several services may be ready at once: Musik
  merges them and shows a switch.
- `HomeControl`: `rooms()`, `turn`, `setLevel`, `setTarget`, `scenes(roomId)`, `watch` (push), `runScene`;
  `EntityState` (kind, name, level, target, current, min/max/step, unit, detail, controls, weather); scenes carry their
  room and members (`EntityInfo.roomId/members`).

## Efficiency

1. Each page is built once and rebound; no view is created per update; fixed sizes, so a rebind lays out nothing
   outside the card; texts change only when they changed.
2. Long lists recycle fixed cells (`RecyclingGrid`, `RecyclingRow`): only the visible ones plus a buffer exist. No
   AndroidX.
3. Images (`data/Images`): decoded once at display size on its own two threads (newest first, a 40 MB disk cache) as
   HARDWARE bitmaps; requests carry the display width so the server scales; a cell cancels its request when it shows
   another item, so fast scrolling fetches only what stays.
4. Focus is drawn by the focused view (rim or seam): no blur at draw time, no scale; damage stays inside the view.
5. Backgrounds: one baked bitmap per page key, crossfaded only when the key changes; panels are translucent fills, no
   blur sampling (only the subpages' glass samples a blurred copy).
6. Nothing allocates in draw code: `Fitted` texts, paths and tinted icons made when a view gets its size, glows baked
   on a worker.
7. Network only on workers; one `AsyncCache` (TTL, a cap, one request per key, a generation so an answer asked before a
   drop is not cached; emptied on `onTrimMemory`); only visible pages ask; nothing polls 10 min after the last key
   (`util/Idle`); Home Assistant pushes.
8. Memory: a pool spare drops its pictures; `Screen.dropPictures` empties pages that are not on screen, on `onStop`
   (the foreground service keeps Android from sending UI_HIDDEN) and for hidden pages when the box runs low; Start
   keeps its own.
9. Measure after every change of a page: `dumpsys gfxinfo` (or `scripts/measure.sh`) while moving the focus: 0 janky
   frames on the emulator; the player: no dropped frames from the overlay. The box is the reference (not measured
   there yet).

### Measured

Emulator, `dumpsys gfxinfo`, keys 0.35 s apart:

| What | When | Result |
|---|---|---|
| Start, art cards, 12–14 moves | 2026-11-24 | 0 janky, p50 5 / p90 7 ms |
| Start, live cards, 20 keys over cards and controls (headless, software GPU, three runs) | 2026-11-28 | 0 janky, p50 6–7 / p99 7–20 ms; no StrictMode violation |
| Ansehen row and details → similar → back (real Jellyfin) | 2026-11-24 | 0 janky, p99 9 ms |
| Alle Filme with scrolling (real Jellyfin) | 2026-11-24 | 0 janky, p99 9–11 ms (p50 17 / p99 21 ms while posters first arrive) |
| Overviews: Poster, view switches, Liste, the A–Z bar | 2026-11-24 | 0 janky; p99 12 / 11 / 10 / 22 ms; idle 12 s: 0 frames |
| Live-TV guide, 16 moves | 2026-11-24 | 0 janky, p99 10 ms |
| Musik row; album, player, back | 2026-11-24 | 0 janky, p99 11 / 12 ms |
| Zuhause Übersicht and Alle Geräte (headless, fairy off) | 2026-11-24 | 0 janky, p50 6 / p90 8 ms; idle 10 s: 0 frames |
| Einstellungen areas; a category; a choice page | 2026-11-24 | 0 janky, p99 12 / 10 / 13 ms |
| Suche: keyboard; typing with live hits | 2026-11-24 | 0 janky, p99 12 / 21 ms |
| The seam on the switch and tabs, 16 moves | 2026-11-25 | 0 janky, p99 7 ms |
| PSS on Start 12 s after a cold start; cold start | 2026-11-24 | 58.5–58.6 MB; 112–134 ms |

Watches open and close one subscription per view (Zuhause → a room → a light → Start; logcat `NaviHome`); ten rounds
details → similar → back keep the view count flat from the second round.
