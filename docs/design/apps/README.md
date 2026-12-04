# Apps — drafts

The owner's wish (2026-12-04): „Apps aus Ansehen rausnehmen und als eigene Seite via Home-Menü (oben links Navigation)
erreichbar machen. Zeige mir eine aufgehübschte Apps-Seite als Vorschlag-Rendering. Wie machen das andere Systeme, soll
toll aussehen.“ Today Apps is Ansehen's last section (`Nav.WATCH_SECTIONS`, „Ansehen · Apps“): one row of 16:9 tiles,
the app's TV banner or icon + name, from `watch.apps` (Musik has its own `music.apps`).

1920 × 1080, Fokus dark unless noted. Generator: `docs/designs/fokus/pages_apps.py` (`python3 pages_apps.py`, then
`./render.sh $(python3 pages_apps.py --names)`; the gallery lists them under „Apps“). The header is drawn as on the box
today (the page left; bell · search · settings · profile | time). **Every app is made up** (names, glyphs, colours): no
third-party logo or trademark in the repo. On the box the tiles are the apps' own banners (`ApplicationInfo.banner`,
320 × 180) or icon + name, as today. Pictures are the repo's own.

| Draft | Shows |
|---|---|
| `a1-raster.jpg` | **A „Raster“** (Google TV, Fire TV): „Zuletzt verwendet“ as four large banners, then „Alle Apps · 16“ five a row, the last tile „+ Apps verwalten · 3 ausgeblendet“; the colour field of the focused banner behind the page; the focused tile with the rim and a slight lift, one line under it („Live-TV · Alpen 1 · vor 2 Std.“) |
| `b1-buehne.jpg` | **B „Bühne“** (tvOS Top Shelf): the focused app large above the row with what Navi knows of it. Live-TV: the channel last watched and its programme now from the guide („Jetzt auf Alpen 1 · 20:15 – 21:00“, „Über den Alpen“, progress, „Danach: Nachtzug“), actions „▶ Alpen 1 weiterschauen“, „Programm“ (Navi's guide), „…“; one row „Deine Apps“ below, the next tile cut at the edge |
| `b7-buehne-karte.jpg`, `b8-buehne-karte-musik.jpg` | **built (owner 2026-12-04: „genau so“):** any other app's banner sharp as a card 560 × 315 at the right content edge, top on the chip's, over the colour field of its colours — apps bring 320–480 px banners, blown up (b2) they looked pixelated |
| `b2-buehne-app.jpg` | (replaced by b7) B with an app Navi knows nothing about (Kino+): its banner blown up softly as the stage, „Zuletzt geöffnet gestern, 21:40 · Diese Woche 4×“, „Öffnen“, „…“ |
| `b3-optionen.jpg` | B, long OK on a tile: the options sheet over it (Öffnen · Anordnen · Ausblenden | App-Info), the rest dimmed |
| `b4-anordnen.jpg` | B, „Anordnen“: the tile lifts out of the row with ‹ ›, the neighbours make room; the stage explains the keys (‹ › verschieben, OK ablegen, Zurück abbrechen) and the place („Platz 2 von 16“) |
| `b5-startmenue.jpg` | the full-screen Start: „Apps“ joins the menu at the top left (Ansehen · Musik · Spielen · **Apps** · Zuhause — owner 2026-12-04: between Spielen and Zuhause; focused = white pill as built); its page shows the app used last with its action („▶ Alpen 1 weiterschauen“, „Alle Apps ›“) and, optionally, three more recent apps as small banners |
| `b6-klar.jpg` | B in Klar: the light gradient with the page art, „‹ Zurück“, title „Apps · Wähle eine App.“, the stage as a rounded picture card, the row with Klar's rim |
| `c1-regal.jpg` | **C „Regal“** (tvOS grid, Shield): rounded square icons with their names on quiet glass shelves, grouped Video · Musik · Spiele · System; the colour field of the focused icon |

## What other systems do

- **Google TV** — a tab „Apps“ in the top bar: a row „Deine Apps“ (banners, the order is the owner's: hold OK → Move,
  or the „Reorder“ tile at the row's end), below rows of suggestions from the store. The home tab has the favourite
  apps as a row too. Strength: banners at banner size, one gesture to reorder. Weakness: the page is mostly ads.
- **Apple tvOS** — the home screen *is* the app grid: large rounded icons, five a row, folders. The top row is special:
  the focused app fills the upper third with its **Top Shelf** (its own content: continue watching, new episodes,
  or a wide banner); icons tilt with layered **parallax** and lift on focus. Reorder: hold → jiggle, move, „Ausblenden“
  is moving into a folder or deleting. Strength: calm, one shape, the content of the focused app „comes up“ — the most
  admired TV home.
- **Fire TV** — „Your Apps & Channels“: a full grid of banners, hold Menu → Move/Move to front/Uninstall; the home
  row shows the recently used and up to six pinned apps; the focused app's **hero/preview** plays above (often ads).
- **Samsung Tizen** — a bottom bar of tiles; the focused one opens a **preview row** above it (the app's content,
  „recents“); Apps opens a store-like page; edit via Down → Move/Remove.
- **Nvidia Shield / Android TV (classic)** — a favourites row of banners on the home screen plus channels per app; the
  full „Alle Apps“ grid is plain (banners, alphabetical).
- **Plex / Kodi skins** (Aeon Nox, Arctic Zephyr) — big fan art behind the focused entry, the widgets of the focused
  item above (what it last played), a single horizontal menu; app shortcuts are just more entries.

What makes them look good on a TV: **big artwork at the artwork's own shape** (banners stay 16:9, icons square), **the
focused item comes up** (lift, parallax, its colours or content behind the page), **recently used first or the owner's
order** (and hiding what is never used), and **few rows**. What does not fit Navi: ads/store rows, autoplaying
previews, a logo of its own. What fits: Fokus's colour field (baked once per item, like the item backgrounds), one
row with a hero like the full-screen Start, the fairy (Klar) flying to the focused tile.

## Recommendation: B „Bühne“

1. **It uses what Navi knows.** Live-TV's stage is real content from the guide (`LiveTvRepo`: last channel, now/next,
   progress), the same idea as tvOS's Top Shelf without needing anything from the app. For any other app the stage is
   its banner blown up softly plus „Zuletzt geöffnet …“ — never empty, never an ad.
2. **It fits the owner's few apps.** On the box there are four to eight apps. A (a grid) and C (shelves) look half
   empty with four apps (today's `box1.png` shows exactly that); B is built for one row and still scrolls for 16.
3. **It is the full-screen Start's language.** The same hero, title and action as Start's pages (b5), so „Apps“ in the
   top-left menu leads to a page that looks like where it came from. Fokus's look (path left, colour field, FButtons,
   white rim) stays intact.
4. **Cheap:** one `RecyclingRow` of banners, one baked colour field per app (the banner at 1/64, like
   `ThemeArt.field`), a hero that changes text and one picture on focus; nothing animates but a crossfade and the lift.
5. **Arranging and hiding** come from Navi's existing long-OK options sheet (`FocusItem.onLongPress`, like Ansehen's
   media cards) — no new gesture.

A is the better choice if the owner wants every app on one screen without scrolling (many apps); C if grouping matters
more than pictures (C needs categories: Android's `ApplicationInfo.category` — `CATEGORY_VIDEO`, `AUDIO`, `GAME` … —
is set by many TV apps but not all; the rest land in „Weitere“).

## Open questions

1. **What stays in Ansehen?** Proposed: Ansehen keeps Navi's own Live-TV section (the guide) and loses the section
   „Apps“; the operator's app („Live-TV“, the Swisscom app) becomes an app on the Apps page like any other (its stage
   from the guide, b1). Or should the operator's app stay in Ansehen as well (Live-TV is „watching“)?
2. **Which apps show?** Today `watch.apps` and `music.apps` are chosen lists. Proposed: every launchable leanback app
   of the box, minus a hidden list (`apps.hidden`, „Ausblenden“), so a new app appears by itself; or keep the chosen
   list („Apps auswählen“ in Einstellungen) and merge `watch.apps` + `music.apps` once?
3. **Music apps:** do they leave Musik too (one place for apps), or does Musik keep its app row and they *also* show
   here? Same for console/launcher apps of Spielen.
4. **Order:** the owner's own order (Anordnen, drafted) or recently used first (Google TV/Fire TV)? Both: the row in
   the own order, the focus on entry at the app used last? Per Navi profile (drafted: „gilt für dieses Profil“) or one
   order for the box?
5. **„Zuletzt verwendet“** needs to know launches. From Navi's own launches only (easy, misses apps started otherwise),
   or `UsageStatsManager` (`PACKAGE_USAGE_STATS`, granted once through the box shell like the other grants)?
6. **Lift on focus:** Fokus's rule so far is „no glow, no scale“ (rim only). The drafts lift the focused tile slightly
   (≈ 3.5 %, a RenderNode property, no re-record). Keep the lift for Apps only, for Fokus everywhere, or rim only?
7. **Start's menu:** „Apps“ at the end (drafted) or before Zuhause? Does Start's Apps page show the three other recent
   apps (b5's small banners) or only the last one, like the other pages?
8. **Stage content beyond Live-TV:** should a Jellyfin client app (e.g. the Moonfin fallback) show Navi's own
   „Weiterschauen“, and the Spotify app Musik's „Läuft gerade“? That would make B richer, but mixes Navi's content into
   another app's tile.
9. **Hidden apps' way back:** a last tile „+ Apps verwalten“ (A) / the end of the row in B, or only in Einstellungen →
   Ansehen → Apps (to be moved to its own category „Apps“)?
10. **Navigation model:** `apps` becomes a top-level destination in `Nav` (parent none, `navi:apps`, API/MCP navigate
    key unchanged), with its own entry in config `start` and `ui.navHide`; Klar's Start gets an Apps card too?

Sources (research 2026-12-04): Google's help „Move and rearrange Google TV screen apps“
(https://support.google.com/chromecast/answer/12390692), Apple HIG „Top Shelf“
(https://developer.apple.com/design/human-interface-guidelines/top-shelf) and „App icons“
(https://developer.apple.com/design/human-interface-guidelines/app-icons), Android's TV app icon/banner guidelines
(https://developer.android.com/design/ui/tv/guides/system/tv-app-icon-guidelines); Fire TV, Tizen, Shield and the
Kodi skins from knowledge of their current UIs.
