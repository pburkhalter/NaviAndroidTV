# Navi's designs

Navi can carry several designs (owner 2026-12-01: „ein zweites Design … muss modular sein“, look and layout). A design
is its tokens and art plus the code that lays out its pages; everything else is shared: the page stack, Back, the Menu
key, focus parking, the fairy, sounds, the API, the data (`content/` repositories, `summary/` sources), the settings
model and the subpages (wizard, phone page, pairing, setup). Android first; the Tizen app follows later.

| id | Name | Modes | Fairy (fresh) | Pages | Spec |
|---|---|---|---|---|---|
| `clear` | Klar | one | on | `ui/pages` (`ClearKit`) | `docs/design.md` |
| `focus` | Fokus | `dark` (default), `light` | off | `ui/focus` (`FocusKit`) | this file → Fokus |

## How it fits together

```
theme/Designs      the registry: id → name, description, modes, fairy default, kit factory (the one place naming kits)
theme/DesignKit    what a design provides: start(), screen(key), backgroundKey(), isBright(), decorate() (header),
                   onShow(), onBackground() (what samples the background), pageInset() (the subpages' edge),
                   sectionHasFocus()/sectionPart() (its header's section switch, for Back)
theme/Theme        the current design's tokens: assets/designs/<id>/design.json, modes.<mode> laid over tokens
theme/ThemeArt     the baked page backgrounds (gradient top → bottom + the page's art at 24 %), artOf()
host/Screen        design-neutral: crumbs() (the path), views() (the looks), sections() (Section/Sections: a page's
                   section switch, Ansehen's and Musik's), which a design's header draws its own way
ui/kit             pieces any design may use, drawn only from Theme tokens: FocusItem, FixedLayer, ScrollLayer,
                   BaselineText, Fitted, paints (Basics), EdgeFade (the scroll fade), RecyclingGrid/RecyclingRow,
                   CoverGrid, RoundImage, MediaCard, HeaderTool, Glyphs, MetaLine, ScrollList/SlotText, FButton/FRound
                   (PillButtons), DateClock, INK_ON_LIGHT
ui/stack           the page stack: StackScreen, StackPage + StackHost, Sheet (the base of a sheet over a view)
ui/pages           Klar's look (ClearKit and its pages, which other kits may still show)
ui/start           Start's layouts for every design: StartStyles (ui.startStyle; the kit supplies its live and art
                   cards), SpotlightStart (full-screen)
assets/designs/<id>/   design.json and the design's own pictures
```

- **Config:** `ui.design` (`clear` by default, also for an unknown id), `ui.designMode` (`dark`/`light` where the design
  has both; "" = its first). Einstellungen → Aussehen → Design / Helligkeit, then „Jetzt neu starten“ (like the
  language: the tokens, baked backgrounds and glows are built once per process). `PATCH /api/v1/config` sets both.
- **Fairy:** each design says whether she is on in a fresh setup (`Design.fairyByDefault`: Klar on, Fokus off; a fresh install's preset
  stores her off, docs/install.md → A fresh install's preset). `fairy.enabled` unset =
  that default; switching the design removes it, so the new design's default applies until the owner switches her.
- **Modes:** `design.json` → `modes.<mode>` holds the tokens that differ (colours, `colors`, any length); a group
  (`colors`, `radii`, `type_scale`) is merged key by key, everything else replaced (`Theme.overlay`, JVM-tested).
- **Tokens for the look (`tokens.look`):** where shared code draws differently per design, it reads a word from the
  design's tokens (`Theme`), never the design's id. A missing or unknown word is Klar's.

  | Token | Klar | Fokus | Read by |
  |---|---|---|---|
  | `look.background` | `art` (gradient + page art at 24 %, item photos) | `field` (the content's picture as a colour field) | `Theme.fieldBackground`: `ThemeArt.bake/bakeScale`, Ansehen's hero art |
  | `look.player` | `glass` (night-blue panels, the rim) | `minimal` (black panels, focused controls white, title at the top) | `Theme.minimalPlayer` → the player's `Style.minimal` (overlay, menu, resume question) |
  | `look.hdmi` | `margin` (on the left margin, „‹ Quelle“) | `centre` (centred, the path leads back) | `Theme.centredHdmi`: Spielen's HDMI view |
  | `look.play` | `scene` (the consoles in their scene) | `free` (the consoles stand free: Karussell or Liste) | `Theme.freeConsoles`: Einstellungen → Quellen offers `play.look` |

  `Theme.spotlight()` (the full-screen Start's dark tokens) still reads Fokus's design.json by name.
- **Secondary text (owner 2026-12-06: „mach das“, readable on the light colour field):** three tokens, so no page
  decides by mode. Measured on the emulator (demo, light): 1.4–3.4 : 1 before, 4.9–7.2 : 1 on the usual fields after
  (3.4–4.0 on the darkest, Spielen's and a dark cover's, where even the ink reaches only ≈ 3.6).

  | Token | Klar, Fokus dark | Fokus light | Theme · used for |
  |---|---|---|---|
  | `muted` | the grey (#9aa0aa dark) | the ink at 85 % (`#16181dd9`; translucent, the field's hue shows through) | `muted`: secondary text on the page's ground — captions' second lines, meta and credits lines, section labels, list rows' second lines and values, tab counts, inactive path parts and sections, the clock's date, Folgen's lines, Spielen's state lines |
  | `muted_soft` | — (= `muted` at 75 %) | the ink at 70 % | `mutedSoft`: dimmed once more (Spielen: the state line of a console not chosen) |
  | `muted_surface` | — (= `muted`) | the grey `#5d636e` (≥ 4.6 : 1 on `panel_solid`) | `mutedSurface`: secondary text on a solid surface — sheets, every „Darstellung“ (`FRow(surface = true)`), the toast, the bell's list, the pairing dialog, Audioausgabe's and the group's panel, Gäste's sheet |
- **Bell (owner 2026-12-04, drafts `docs/design/benachrichtigungen/`):** the first of the header tools in every
  design (Fokus: the first of the four tools that never move, bell · search · settings · profile; a page's own tool —
  the views tool — stands left of it, owner 2026-12-06), always shown; while something is unread
  for the active profile the whole bell is in `on` (line, a faint fill) with a dot, and its focused disc is `on` too
  (owner 2026-12-11, variants A + D; other people's titles count while the filter is „Alle“). Data in `content/Notifications` (+ `NotificationsModel`: per profile, 30 days, a baseline at
  the first sync; `NotificationsSources`: `RequestsSource` = `MediaRequests.availableRequests`/`seesAllRequests`,
  `ServiceProblems` = logins run out, the tunnel cut off while signed in, a server without any answer; the file
  `files/notifications.json`), polled at the start, after a profile switch, when the list opens and every 5 min while
  Navi is in front and not idle. Behaviour in `ui/kit/NotifyBell` (dot, open/close, Back to the bell, another page
  closes it, a title opens its details, a problem its one action), the list's layout and keys in `ui/kit/NotifyPanel`
  (a newer Navi on top with „Jetzt aktualisieren“, problems, then „Jetzt verfügbar“, „Alle löschen“ with the hint that problems stay; `NotifyRow`,
  `NotifyButton`: solid where `focus_solid` is set, else rim and seam); a design gives the bell a place in its header
  and subclasses the panel (`FocusNotifyPanel`, `ClearNotifyPanel`: top, width, veil). Nothing pops up by itself.
- **Shared code names no design:** outside `ui/<id>/` only `theme/Designs` names a kit; shared pages reach a design
  through `DesignKit` (`act.kit`) and `Screen`'s hooks, and a design's page extends the shared one where it differs
  (`FocusMusicScreen : MusicScreen` overrides `sections()`). `grep -rn "navitv.ui.focus" app/src/main/kotlin | grep -v
  "/ui/focus/"` lists only `theme/Designs.kt`.
- **Pages:** a kit builds its own `Screen`s from the shared building blocks (`ui/stack`: `StackScreen`/`StackPage`;
  `ui/kit`: `RecyclingGrid`, `RecyclingRow`, `FocusItem`, `MediaCard`, …) and the repositories. A view keeping pictures
  of its own implements `ui/kit`'s `HoldsPictures`, so dropping them names no design's classes. Still Klar's inside the
  stack: `StackPage`'s `back()`/`tabGroup()`/`heading()` helpers build Klar's views (`ui/pages`), and the status and
  loading views (`ClearParts`) are Klar's. A kit may delegate pages it does not have yet to another
  design's kit (`FocusKit` does to `ClearKit`): those pages then draw with the new design's tokens.
- **One scroll fade (owner 2026-12-05: „wenn Content overflowt, weil wir scrollen müssen, den gleichen Fade-Effekt
  überall“; Fokus's Musik was the reference):** every surface whose content scrolls up and down — `ScrollLayer`,
  `ScrollList`, `RecyclingGrid` — draws through `ui/kit/EdgeFade`: content cut by its bottom edge fades out over the last
  38 px (`EDGE_FADE_BOTTOM`), by its top edge once scrolled over 28 px (`EDGE_FADE_TOP`). It is an alpha mask, so it
  matches any background (a colour field, Klar's art, dark or light); it shows only while something crosses the edge,
  never reaches above the top of the content it cuts (the focused row next to it stays opaque), and its opacity
  depends only on the distance from the edge. Only the strip goes through an offscreen layer. Lists and grids reach the
  content's bottom line (`rowsHeight`: `CONTENT_BOTTOM`, a `RecyclingGrid` takes the whole height it is given), so a
  row that does not fit any more peeks in there, faded; the focus moves through whole rows. Fokus's scrolling pages
  end at `CONTENT_BOTTOM` like Musik (Ansehen's Für dich, Filme/Serien, Folgen); Klar's keep the design's lines (most
  at the screen's edge). A design's own scrolling view uses `EdgeFade` too; a `ScrollLayer(fade = false)` is a hard
  edge. Sideways rows (`RecyclingRow`) do not fade (Musik's don't); Fokus's genre row (`FocusTabStrip`) has its own
  40 px side fade with arrows.
- **Performance rules hold for every design** (CLAUDE.md → Performance rules): one baked background texture per page,
  nothing loading or allocating on the main thread or in draw code, glows inside the bounds, recycling for long lists.

### Adding a design

1. `assets/designs/<id>/design.json` (tokens; `modes` if it has dark and light; `tokens.look` where it draws shared
   views differently; `art`, `tile_art`, `pages` for page backgrounds, all optional).
2. A kit implementing `DesignKit` in `ui/<id>/` (start with `DesignKit by ClearKit(theme)` and replace page by page).
3. One `Design(...)` line in `Designs.all`, its texts `design.<id>` / `design.<id>_sub` in every `i18n/<lang>.json`.

## Fokus

Owner 2026-12-01: „absolut minimal, content steht im Fokus“; ideas from two references the owner showed (a dark
streaming UI with a hero and a poster grid, a full-screen now-playing view): the content's own pictures large, chrome
reduced to one header line (the path back to Home, search, the time), plain dark (or light) surfaces, no page art, one accent at most.

- **State (2026-12-01):** the structure only. `FocusKit` shows Klar's pages with Fokus's tokens (dark: near black
  `#101114 → #050506`, light: `#f4f5f7 → #e6e8ec`; radii 8–14 px, margin 96 px); the demo pictures come from Klar's art.
- **Mockups v3, dark (2026-12-01; owner on v2: no chooser menus, the path runs „Home · Serien · <Titel>“ back to Home;
  Home closer to Klar but minimal; the episodes need more room and view modes):** `docs/designs/fokus/` — `home`,
  `serien`, `serien_pfad`, `details`, `folgen_bilder`, `folgen_raster`, `folgen_liste`, `musik`. `build.py` writes the
  HTML (`python3 -I build.py`), `./render.sh <name>` the PNG (headless Chrome), `fokus.css` the shared look. Only the
  repo's own art and made-up titles.
  - **Background everywhere:** the colour field of the content in focus (its picture blurred far and darkened; in Navi
    baked once per item at small size, like the item backgrounds today), crossfading slowly with the focus.
  - **Header, left: the path.** „Home“ alone on Home, else „Home · Serien · Nordlicht · Folgen“. Every part is a place:
    Up from the top row reaches the last part, Left/Right walk the parts, OK goes there (`serien_pfad`: „Home“ in
    focus). No menus. Back goes one part up; the Menu key goes Home. **Right:** the view icon where a page has views,
    search, profile, the time with the date. Nothing else. (Since 2026-12-06: bell · search · settings · profile always
    in these places, a page's tool left of the bell — owner: „zusätzliche reihen sich links an“ —; the time and the
    short date on one line, „11:18  So. 06.12“, the date lighter and muted; `DateClock`, the full-screen Start's the same
    (owner 2026-12-06: „Start analog Seiten“); Klar's clock keeps its two lines.)
  - **Home** (Klar's live cards, reduced): „Guten Abend.“ and one line; the entries (config `start`, here Serien, Filme,
    Musik, Spielen, Zuhause) as tall pictures with the area's name above and two live lines below, a dot where
    something plays; the focused card's action („Weiter ansehen“, ⏯ …) appears under it, reached with Down. No card
    backgrounds, no buttons on the others.
  - **Serien / Filme:** the owner's reference grid: small genre labels, posters 212 × 318, seven per row. **Genre row**
    (owner 2026-12-05, mockups of real screenshots with the row composed in): the Darstellung panel's „Genres ‹ Im Menü
    | Als Leiste ›“ (per library, `watch.views.<key>.genres` = `row`; default Im Menü, today's „Genre“ row in the
    panel). Als Leiste: „Alle“ and the library's genres as Anfragen's text tabs (`TextTab`) in one row under the
    header (`TabStrip`, y 136, 56 high: the tabs a pool of 24 made with the page, flush with the content (owner
    2026-12-05: „soll bündig sein“): at the start the first tab's text on the margin like Anfragen's, at the end the
    last tab (its focused pill too) ending on the content's right edge; while more lies one way „‹“/„›“ stand at that edge, the tabs clipped
    32 px inside it with a 40 px soft fade; scrolling with the focus, never a sliver of the first or last tab); OK chooses (like Anfragen's tabs) — the same genre filter the panel sets, so the panel then
    has no „Genre“ row; „Alle“ is the overview by genre. The chosen tab keeps its line while the focus is below; Up
    from the content lands on it, Up from the row goes to the header's path, Down from the header to it. Everything
    below moves down 84 px. **A–Z-Leiste ‹ An | Aus ›** (owner 2026-12-05, per library `watch.views.<key>.letters` =
    `off`, absent = right): beside a grid sorted by name the bar stands at the right (56 px, 24 from the grid); off, the
    cells keep the size they have beside it and the gaps widen until the last column ends on the content's right edge
    (`LibraryView.fit`: cell = (W − 80 − (n−1)·g) / n, gap = (width − n·cell) / (n−1), width W − 80 beside the bar, W
    without; a list row takes the width); a bar at the left is one more `BarSide` entry, not offered yet (owner deciding;
    shots exist): the bar at the margin from the grid's top, the grid 80 px later to the right edge, the title details
    and the genre row staying at the margin. Switching moves the same cells (`RecyclingGrid.reshape` with other gaps only). Klar keeps its own way (the „Genres“ tab with its genre tiles and the panel's filter).
  - **Details, variant E (owner 2026-12-06: „Variante E mit der Übersicht E1c; Folgen und Staffeln sind ein Reiter,
    umschaltbar über das Ansichts-Icon“; 23 mockups and the rules in the session's `details-e`, superseding the
    chapters and the episodes page of their own):** under the header a row of text tabs like the genre row
    (`TabStrip` with `chooseOnFocus` and small counts): a series Übersicht · Folgen 22 · Besetzung · Ähnliche · Extras 4,
    a film without Folgen; a tab without content is left out. Up from the content's first row → the chosen tab,
    Left/Right on the row change the tab and its content shows at once, Down → the content (Folgen: the next episode),
    Back in the content → the row, Back on the row leaves; Up from the row → the path. OK plays, a long OK opens options.
    **Übersicht (E1c):** poster 400 × 600, title 84, one meta line with ★, three lines of overview, „Regie/Idee … · Mit
    …“, then ▷ „Weiter · S2 F4 · noch 18 Min.“ / „Weiter bei 1:12 · noch 40 Min.“, a film's round ✓ (watched or not at
    once, the toast offers „Rückgängig“), ☆, ⋯ (series: Von vorne S1 F1, Zufällige Folge | Serie als gesehen/ungesehen |
    the request service's actions; film: Von vorne, Trailer when there is one | the request service's actions). No
    „Als Nächstes“ card, no score column. **Besetzung** a grid of portraits (eight a row; OK the person's page),
    **Ähnliche** a poster grid (OK their details, Back returns to the tab), **Extras** the library's trailers and extras
    as 16:9 stills (▷ length on them; OK plays).
  - **Folgen** (`FolgenTab`): one tab, three looks in the header's view tool („Darstellung“, only on this tab):
    **Liste** (default; `RecyclingList`: every episode of every season, each season's head between — only text: name,
    ✓ when complete, „3 von 8 gesehen · F4 angefangen“; Up from its first episode focuses it like a row with „OK ·
    Optionen der Staffel“; Left/Right jump to the previous/next season; it starts at the next episode's season),
    **Bilder** (a row of 400 × 225 stills per season, the seasons stacked with the same heads; Down to the next season's
    row, Up to the head) and **Staffeln** (owner 2026-12-06: „vertikal scrollen und so verkleinern, dass mindestens 6
    sichtbar sind … mit Fadeout“: a vertical `RecyclingGrid` from y 250 to the content's bottom, the row that does not
    fit cut there with the scroll fade; „Staffeln als“ **Cover** — 168 × 252 cards with the progress in the picture, bar
    and ✓, as many a row as fit (`EpisodeLogic.columns`: five beside the details, nine without), two rows and the third
    cut; fewer seasons than a row fill it with larger cards, 24 apart, up to 280 × 420 with larger lines (owner
    2026-12-06: „volle Breite … aber da muss ja immer noch die Staffel etc. angeschrieben sein“; `EpisodeLogic.cardShape`:
    two or three seasons large, eight without the details 189 px across the whole width); every card always has its name
    („Staffel 3“, season 0 „Specials“ when the library names none) and its state under it — or **Liste** — 112 px rows in the episode lines' style: a 60 × 90 picture, name with ✓, „3 von 5 gesehen · F4
    angefangen“, a 220 px bar at the right, six rows and the seventh cut; „Details rechts“ (on by default) the column at
    x 1120 with the season's state, its next episode and ▷ Weiterschauen · F4, ✓ Staffel gesehen, ⋯ — Right from a
    row's last card —, off the grid takes the content's width; OK on a season shows Liste from it, Back returns to it, a
    long OK its options, Up from the first row the tabs). Darstellung also has Reihenfolge (Älteste/Neueste zuerst),
    Gesehene ausblenden, Beschreibung zeigen, the group „Staffeln“ (Staffeln als, Details rechts; only while Staffeln is
    the look, the panel's lines change in place when the look does) and „Springen zu“ a season; per profile for every
    series (`watch.episodes.<account>`: `look`, `text`, `hideSeen`, `newestFirst`, `seasons` covers/list,
    `seasonInfo`). The demo's „Leuchtfeuer“ has nine seasons. A season's options: Weiterschauen F4, Von vorne F1, Staffel als gesehen / ungesehen;
    an episode's (never empty): Weiterschauen/Abspielen, Von vorne, Als gesehen/ungesehen, „Bis hier gesehen“. A mark
    asks one question only when more than one episode or a saved position changes (`AskSheet`: no dim, the episodes
    that change outlined), then a toast („Staffel 2 als gesehen markiert · Weiter mit S3 F1“). Rules JVM-tested
    (`EpisodeLogic`).
  - **Darstellung panels** (`LooksPanel`, owner 2026-12-06: „mit Buttons etc … damit diese sauber und effektiv
    nutzbar sind“; Filme/Serien and Folgen): section labels, a segmented row of pills for the look (chosen lighter,
    focused white), switches (accent track when on), choices „Name … Wert ›“ (Left/Right step; Sortieren, Genre, Jahr
    open their list on OK, ✓ on the current value), chips (Springen zu), hairlines, an action (Zurücksetzen). Changes
    apply at once, the panel stays open and the page behind it dims; Back closes a list, then the panel, the focus
    back where it came from.
  - **Musik-Player:** the cover large on its own colour field, title, artist, album, the room line in the accent (opens
    the Audioausgabe), ⏮ ⏯ ⏭ and the queue, a thin progress line, „Als Nächstes“.
  - **Focus:** a picture's rim (3 px white, 5 px gap); a button, path part or row fills white with dark text; no glow,
    no scale. One accent (`#f5c46b`) only where something plays or is on.
- **Every page (2026-12-01, owner: „rendere mir alle Seiten, die es geben kann“):** 46 renderings, generators
  `build.py` (Home, Serien, Details, Folgen), `pages_ansehen.py`, `pages_musik_spielen.py`, `pages_zuhause_system.py`
  (`python3 <file>`), all in `index.html` (`python3 -I gallery.py`). Decisions taken there: Ansehen is a page of rows
  whose labels („Filme ›“) open the section (path „Home · Filme“; keys: Down from a card to the nearest card of the next row, Up first to its row's label, then to the card left above, Left/Right on a label stay — `FocusRowKeys`; Musik's Für dich the same, its covers and round artists by place, Up from the first label to the playback controls); panels (Darstellung, player menu, Audioausgabe,
  queue) open over the page and grow the path; a focused slider is a rimmed row; pages without content art take a
  calm picture (Zuhause the room, settings a night sky); pairing and messages are dialogs over whatever shows.
- **Owner 2026-12-01 on all pages:** the header keeps the profile next to search; „Wer schaut?“ shows only the
  profiles in the middle (accounts live in Einstellungen → Dienste & Zugänge); the consoles stand free on the page with
  their own renders (Klar's scene): the focused one lit on a soft floor with its actions under it, the others dimmed.
- **Owner's choices (2026-12-01):** Home = `home_live_einheitlich` (Klar's live cards, minimal, every action one
  shape; Musik's cover centred on its own blurred cover); the details' further actions = a „…“ button next to ☆ whose
  list is exactly as wide as the cover (`film_details_mehr`: Von vorne abspielen, Trailer, Audio & Untertitel, Version |
  Als gesehen markieren; `details_mehr` for a series: Von vorne · S1 F1, Trailer, Audio & Untertitel | Serie als
  gesehen markieren). No „In Moonfin öffnen“ (the player choice stays in Einstellungen → Ansehen).
- **Spielen (owner 2026-12-01):** no console page; the consoles stand free and the focus is the console itself (full
  light on a soft floor, the others dimmed), Left/Right change it, OK starts it (wakes it, switches the TV), Down reaches
  „Ausschalten“ and „Quellen“, then „Zuletzt gespielt · <Konsole>“, which follows the focus. One console stands in the
  middle (`spielen_eine`), two side by side (`spielen`, `spielen_switch`), three or more as a carousel with the focused one
  in the middle and the neighbours cut at the edges (`spielen_karussell`). *Replaced 2026-12-06 (below).*
- **Spielen without a card (owner 2026-12-06, mockups `spielen-frei` T1–T3, S4, U1/U2; `FocusConsolesPage`):** each
  console's transparent render (`sources/<id>_shot.png`, its slight reflection part of the picture) stands free on the
  colour field; without a render its card art (rounded), without any picture a calm card with its short name. The one
  used last comes first (`content/ConsoleOrder`, the same rule as Vollbild's Spielen: online, else Navi's last switch
  unless a game was played since, else the last game's console, else the first). Two looks, config `play.look`
  (Einstellungen → Quellen → Spielen → „Konsolen zeigen als“; owner: „beide Varianten einbauen … in den Einstellungen …
  die Ansicht wechseln“), the page follows it when it shows next:
  **Karussell** (default) — all consoles the same size on one line, no depth, no floor, no scaling: two a centred pair
  (640, 120 apart; the one used last at the left), three across the content (560, 24 apart), four and more 460 wide
  from the margin out over the right edge, scrolling with the focus, dots for the count. The console's NAME is its
  button (a pill, white when focused), its state line under it; the others at 42 % and desaturated, their names plain
  (`muted`; their state lines `muted_soft` — light mode: the ink at 85 %/70 %, see Secondary text above).
  Left/Right walk, OK puts the console on the TV (wake + switch, the HDMI view), Down → its games, Up → the header.
  **Liste** — „Konsolen“ at the left as rows (name + state line; focused white with „⎚ OK · wechseln“, the chosen one a
  soft fill while the focus is on its games), the chosen console large at the right (1060 × 640); Up/Down walk and the
  large one follows, OK starts, Down from the last row → the games, Up from the first → the header.
  Both: the colour field (after 250 ms rest) and „Zuletzt gespielt auf <Konsole>“ follow the chosen console. Every
  showing (from Start, the Menu key's `navi:play`, Back from a page above) chooses the one used last again and puts the
  first focus on it, never where the page was left; keys pressed while the consoles are laid out walk from there. The state
  line is always state and input („Verbunden · HDMI 3“, „Aus · HDMI 2“, „… · Eingang noch nicht erkannt“), never the
  wake path (owner: „Dieses spezielle Wecken … müssen wir da nicht extra aufzeigen“); the accent dot only for a console
  that is on. No „Quellen“, no switch buttons on the page (owner: „den Knopf für die Quelle brauchen wir gar nicht, denn
  das machen wir über die Einstellungen“): Einstellungen → Quellen.
- **From the live tree (2026-11-29 features, `pages_anfragen.py`):** Anfragen as a destination of its own („Home ·
  Anfragen“: `anfragen_entdecken`, `anfragen_meine`; a title only the service knows `anfragen_titel` under „Home ·
  Anfragen · <Titel>“; the sheets `anfragen_senden`, `anfragen_problem`), a library series with seasons missing
  (`details_serie_fehlt`: „◐ Teilweise verfügbar“, the request actions on top of its „…“ list), Musik's `musik_gaeste`,
  the profile PIN `profil_pin`; Omni (the live tree's page an agent or the API brings to the front, `POST /api/v1/omni`,
  MCP `navi_omni`, still uncommitted there): `omni_film`, `omni_musik` — the title large on its colour field, the cover
  at the right, Abspielen and Details / Zum Album, a quiet line „Geöffnet auf Wunsch · Zurück führt zur vorherigen Seite“. „⚠ Problem gemeldet“ in white (owner 2026-12-01: no second colour).
- **Klar's functions in Fokus (check 2026-12-01):** kept: play/resume, Merken (☆), similar titles, episodes with
  seasons, the overviews' Poster/Breitbild/Liste, sort, „Nur ungesehene“/„Nur Favoriten“, A–Z, Live-TV, Apps, the
  player and its menu. **Not drawn yet, to add:** Klar's „Kompakt“ view and the size (Klein/Mittel/Gross), the filters
  Genre, Jahr and „Angefangen“, „Gilt für alle Filme/Serien“; the Genres page („Nach Genre entdecken“); „Deine Liste“
  (the saved titles: ☆ saves, but no page shows them yet). **New in Fokus, need the plugin contract first** (`:core`
  has no call for them today, Jellyfin has the API): Trailer, Version (media sources), Als gesehen markieren; „Von vorne“
  and „Audio & Untertitel“ already exist (`Player.play` fromStart, audio/subtitle wishes).
- **Built (2026-12-01, worktree `design-fokus`):** Fokus's chrome. `FocusHeader` (ui/focus): the path from Home
  (`Screen.crumbs`: a destination's title, a stack's views by their heading's title or `StackPage.crumb`, the library its
  section; every part focusable, OK goes back there via `StackScreen.popToIndex`), search, profile, the time over the
  date. A page with sections (`Screen.sections`: Ansehen's „Für dich · Filme · Serien · Anfragen · Live-TV“, Musik's
  „Für dich · Alben · … · Gäste“) shows them centred on the line, and the path and the sections never both stand at
  full length (owner 2026-12-05: „nur kollapsen auf das aktuelle Item …, wenn wir links das Menü fokussieren, damit es
  nie Platzprobleme gibt“): while the focus is on the content, a section or a tool, the path shows only its last part
  („Ansehen ›“) and the sections stand whole — the current one in ink with its line (Fokus's chosen tab, like Anfragen's
  „Entdecken · Meine Anfragen“), the others muted, a focused one the solid pill; only while the path has the focus does
  it stand whole and the sections fold to the current one („‹ Filme ›“), a 160 ms bounds-and-fade transition both ways
  (`FocusHeader.arrange`). Up from the content lands on the current section, never on the path or a tool above it
  (`FocusHeader.addFocusables`). Measured at 1080p (German, the longest): Ansehen's sections 648–1272 px, Musik's
  582–1337 px, the folded path ends at 223 px, the first tool starts at 1391 px (with „Darstellung“) or 1441 px (since
  the one-line clock, 2026-12-06: 1372 px with the views tool, else the bell at 1422 px).
  `DesignKit.pageBack = false`: Klar's views shown under Fokus drop their „‹ Zurück“. The colour field
  (`ThemeArt.field`): the page's or item's picture decoded at 1/64 and stretched (the blur), under a radial veil of the
  design's bottom colour; pages without a picture get the design's gradient. Until Fokus has its own buttons, Klar's
  focused controls get a translucent fill (`focus_lift`), so their light text stays readable.
- **Fokus's own pages (2026-12-01, `ui/focus`, registry `FocusPages`):** Home (`FocusHome`, `FocusHomeCard`: Klar's
  live cards minimal, every action an `FButton`/`FRound` — a `centred` FButton centres its sign and label as one group,
  owner 2026-12-05 —, Musik's cover on a stretched copy of itself), Ansehen
  (`FocusWatch*`: a `WatchScreen` whose details and Alle are Fokus's — genre rows of posters, the details with their
  tabs, variant E above; an episode or `openEpisodes` opens its series' details on Folgen), Musik (`FocusMusic*`: Klar's MusicScreen with Fokus's player and album
  page through `MusicViews`), Spielen (`FocusPlay`: free-standing consoles — since 2026-12-06 Karussell or Liste,
  above —, recently played following the focus). Shared hooks, additive: `StackHost.openItem/openAll/
  openEpisodes` (Klar: false), `WatchScreen` open, `MusicViews`, `ThemeArt.field` for `cover:` keys.
  **Still Klar's pages in Fokus's tokens:** Ansehen's Für dich/Live-TV/Anfragen, Musik's Für dich/library/
  Audioausgabe/Gäste, Zuhause, Einstellungen, Suche, Profil, the subpages, the video player. **Missing:** Folgen
  Raster/Liste and the Darstellung panel, the „Ansehen“ rows page, Version and Audio & Untertitel before playing (no
  `:core` call yet), „Ausschalten“ for consoles (no plugin call), ☆ for albums; Search's and Home's own detail pages are
  still Klar's (they have their own stack hosts); Up from Spielen's consoles reaches search, not the path.
- **Complete (2026-12-01 evening, owner „mache fertig, komplett“):** every page has Fokus's own look — Home,
  Ansehen (rows page, Filme/Serien with Darstellung: Poster/Breitbild/Liste/Kompakt, sort, filters, A–Z; details with
  „…“: Von vorne, Trailer, Audio & Untertitel before playing, gesehen; Folgen Bilder/Raster/Liste; Live-TV,
  Anfragen with their sheets and the title page), Musik (Für dich, grids, artist, album/playlist, all tracks, player,
  queue, Audioausgabe, grouping, Gäste), Spielen (free-standing consoles, Quellen, HDMI), Zuhause (overview, room,
  controls, scenes, Alle Geräte, favourites edit), Einstellungen (+ choice and order pages), Suche, Profil, the subpages
  (wizard, phone page, pairing) and the video player (overlay, text menu bar, panels, resume question with still).
  Klar's controls under Fokus: `focusSolid`/`focusInk`, `GlassCard.flat`. **Not possible yet (no `:core`/plugin
  call):** „Version“, switching a console off, a light's colour temperature, a blind's stop. **Untested:** the light
  mode on real pages, the HDMI view, the pairing prompt with a real request.
- **Apps (owner 2026-12-04, drafts `docs/design/apps/`, variant B „Bühne“):** Apps left Ansehen and is a page of its own
  in both designs (docs/design.md → Apps, docs/navigation.md → Apps): Fokus's stage is baked into the page's colour field
  (`ThemeArt.STAGE`, `theme/StageArt`; any other app: its banner as a sharp card over its colour field, b7), its banners lift 3.5 % on focus (an exception to „no scale“, for Apps
  only; `AppTile(lift)`); Klar shows the stage as a picture card and keeps its rim. The full-screen Start has „Apps“
  between Spielen and Zuhause (owner 2026-12-04), and its Live-TV slide a „Programm“ button.
- **Next:** the owner's feedback on the mockups, then Fokus's own pages one by one in `ui/focus` (dark first).
