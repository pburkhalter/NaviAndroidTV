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
                   onShow(), onBackground() (what samples the background), pageInset() (the subpages' edge)
theme/Theme        the current design's tokens: assets/designs/<id>/design.json, modes.<mode> laid over tokens
theme/ThemeArt     the baked page backgrounds (gradient top → bottom + the page's art at 24 %), artOf()
assets/designs/<id>/   design.json and the design's own pictures
```

- **Config:** `ui.design` (`clear` by default, also for an unknown id), `ui.designMode` (`dark`/`light` where the design
  has both; "" = its first). Einstellungen → Aussehen → Design / Helligkeit, then „Jetzt neu starten“ (like the
  language: the tokens, baked backgrounds and glows are built once per process). `PATCH /api/v1/config` sets both.
- **Fairy:** each design says whether she is on in a fresh setup (`Design.fairyByDefault`). `fairy.enabled` unset =
  that default; switching the design removes it, so the new design's default applies until the owner switches her.
- **Modes:** `design.json` → `modes.<mode>` holds the tokens that differ (colours, `colors`, any length); a group
  (`colors`, `radii`, `type_scale`) is merged key by key, everything else replaced (`Theme.overlay`, JVM-tested).
- **Pages:** a kit builds its own `Screen`s from the shared building blocks (`StackScreen`/`StackPage`, `RecyclingGrid`,
  `RecyclingRow`, `FocusItem`, …) and the repositories. A kit may delegate pages it does not have yet to another
  design's kit (`FocusKit` does to `ClearKit`): those pages then draw with the new design's tokens.
- **Performance rules hold for every design** (CLAUDE.md → Performance rules): one baked background texture per page,
  nothing loading or allocating on the main thread or in draw code, glows inside the bounds, recycling for long lists.

### Adding a design

1. `assets/designs/<id>/design.json` (tokens; `modes` if it has dark and light; `art`, `tile_art`, `pages` for page
   backgrounds, all optional).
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
    search, profile, the time with the date. Nothing else.
  - **Home** (Klar's live cards, reduced): „Guten Abend.“ and one line; the entries (config `start`, here Serien, Filme,
    Musik, Spielen, Zuhause) as tall pictures with the area's name above and two live lines below, a dot where
    something plays; the focused card's action („Weiter ansehen“, ⏯ …) appears under it, reached with Down. No card
    backgrounds, no buttons on the others.
  - **Serien / Filme:** the owner's reference grid: small genre labels, posters 212 × 318, seven per row.
  - **Details:** poster left with „Weiter · S2 F4“ and ☆; right the title, one meta line, the chapters Übersicht ·
    Folgen › · Ähnliche · Besetzung and the open chapter beside them. „Folgen“ opens its own view (the path grows).
  - **Folgen** over the whole width, the seasons as text tabs, three views (the view icon opens „Darstellung“:
    Bilder · Raster · Liste, Beschreibung zeigen, Gesehene ausblenden, Neueste zuerst; remembered per library like
    Klar's overviews): **Bilder** large 760 × 428 stills in a row with title, length and description; **Raster** the
    whole season at once, four per row; **Liste** full-width rows with still, title, one line, length, seen mark or
    progress.
  - **Musik-Player:** the cover large on its own colour field, title, artist, album, the room line in the accent (opens
    the Audioausgabe), ⏮ ⏯ ⏭ and the queue, a thin progress line, „Als Nächstes“.
  - **Focus:** a picture's rim (3 px white, 5 px gap); a button, path part or row fills white with dark text; no glow,
    no scale. One accent (`#f5c46b`) only where something plays or is on.
- **Every page (2026-12-01, owner: „rendere mir alle Seiten, die es geben kann“):** 46 renderings, generators
  `build.py` (Home, Serien, Details, Folgen), `pages_ansehen.py`, `pages_musik_spielen.py`, `pages_zuhause_system.py`
  (`python3 <file>`), all in `index.html` (`python3 -I gallery.py`). Decisions taken there: Ansehen is a page of rows
  whose labels („Filme ›“) open the section (path „Home · Filme“); panels (Darstellung, player menu, Audioausgabe,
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
  in the middle and the neighbours cut at the edges (`spielen_karussell`).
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
  date. `DesignKit.pageBack = false`: Klar's views shown under Fokus drop their „‹ Zurück“. The colour field
  (`ThemeArt.field`): the page's or item's picture decoded at 1/64 and stretched (the blur), under a radial veil of the
  design's bottom colour; pages without a picture get the design's gradient. Until Fokus has its own buttons, Klar's
  focused controls get a translucent fill (`focus_lift`), so their light text stays readable.
- **Fokus's own pages (2026-12-01, `ui/focus`, registry `FocusPages`):** Home (`FocusHome`, `FocusHomeCard`: Klar's
  live cards minimal, every action an `FButton`/`FRound`, Musik's cover on a stretched copy of itself), Ansehen
  (`FocusWatch*`: a `WatchScreen` whose details, Alle and episodes are Fokus's — genre rows of posters, the details with
  poster, ▶ ☆ … as wide as the poster and the „…“ list (Von vorne, Trailer when there is one, gesehen/ungesehen), the
  chapters; Folgen as its own view, Bilder), Musik (`FocusMusic*`: Klar's MusicScreen with Fokus's player and album
  page through `MusicViews`), Spielen (`FocusPlay`: free-standing consoles, focus = light and floor, carousel by
  translation, „Quellen“, recently played following the focus). Shared hooks, additive: `StackHost.openItem/openAll/
  openEpisodes` (Klar: false), `WatchScreen` open, `MusicViews`, `ThemeArt.field` for `cover:` keys.
  **Still Klar's pages in Fokus's tokens:** Ansehen's Für dich/Live-TV/Apps/Anfragen, Musik's Für dich/library/
  Audioausgabe/Gäste, Zuhause, Einstellungen, Suche, Profil, the subpages, the video player. **Missing:** Folgen
  Raster/Liste and the Darstellung panel, the „Ansehen“ rows page, Version and Audio & Untertitel before playing (no
  `:core` call yet), „Ausschalten“ for consoles (no plugin call), ☆ for albums; Search's and Home's own detail pages are
  still Klar's (they have their own stack hosts); Up from Spielen's consoles reaches search, not the path.
- **Complete (2026-12-01 evening, owner „mache fertig, komplett“):** every page has Fokus's own look — Home,
  Ansehen (rows page, Filme/Serien with Darstellung: Poster/Breitbild/Liste/Kompakt, sort, filters, A–Z; details with
  „…“: Von vorne, Trailer, Audio & Untertitel before playing, gesehen; Folgen Bilder/Raster/Liste; Live-TV, Apps,
  Anfragen with their sheets and the title page), Musik (Für dich, grids, artist, album/playlist, all tracks, player,
  queue, Audioausgabe, grouping, Gäste), Spielen (free-standing consoles, Quellen, HDMI), Zuhause (overview, room,
  controls, scenes, Alle Geräte, favourites edit), Einstellungen (+ choice and order pages), Suche, Profil, the subpages
  (wizard, phone page, pairing) and the video player (overlay, text menu bar, panels, resume question with still).
  Klar's controls under Fokus: `focusSolid`/`focusInk`, `GlassCard.flat`. **Not possible yet (no `:core`/plugin
  call):** „Version“, switching a console off, a light's colour temperature, a blind's stop. **Untested:** the light
  mode on real pages, the HDMI view, the pairing prompt with a real request.
- **Next:** the owner's feedback on the mockups, then Fokus's own pages one by one in `ui/focus` (dark first).
