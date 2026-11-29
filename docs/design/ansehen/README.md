# Ansehen, phase 1 — the approved drafts

The owner compared Navi's Ansehen with Moonfin and Jellyfin's own app on 2026-11-29, looked at drafts in the design's
language and chose these. They are the reference for phase 1 in both apps (this one and the Samsung app, whose docs point
here). 1920 × 1080, drawn with the design repo's `render.py` helpers; the geometry in the code follows the generator,
not a measurement of the PNGs (docs/design.md → Ansehen).

| Draft | Shows |
|---|---|
| `a1-weiterschauen.jpg` | Filme → Für dich: the row „Weiterschauen“ (every started film, „noch 42 Min.“ and a bar) above „Neu hinzugefügt“ |
| `a2-als-naechstes.jpg` | Serien → Für dich: „Als Nächstes“ (the next episode of each series being watched: „S2 · F4 · Titel“, a bar when started) |
| `b-gesehen-folgen.jpg` | the episodes page: ✓ on watched thumbnails, bar and „noch 12 Min.“ on a started one, the seasons' unwatched counts, „▷ Weiterschauen“ and „✓ Gesehen“ |
| `b-gesehen-film.jpg` | the film's ✓ and progress marks on „Ähnliche Filme“ (its buttons are superseded by c2) |
| `d1-optionsmenue.jpg` | a long OK on a card: the options sheet beside it, the page dimmed except the card |
| `c1-serie-kompakt.jpg` | the series details with the compact action bar, the „Weiterschauen“ card, a hairline and the tabs |
| `c1-serie-kompakt-mehr.jpg` | the same with „⌄ Mehr“ open (row 2) |
| `c2-film-kompakt.jpg` | the film details with the compact action bar and „★ 7.4 · ab 12“ |

## The owner's decisions (2026-11-29)

- **A1/A2:** a row to continue above the existing one, with every title (not only six); the hero stays. **A4:** the old
  „Deine Auswahl“ / „Serienauswahl“ is honestly „Neu hinzugefügt“; for series sorted by the date an episode was last
  added, so new episodes of a series the library had count.
- **A3:** „Aus Weiterschauen entfernen“ forgets the resume position (Jellyfin has no hide); „Aus „Als Nächstes“
  entfernen“ is a small hidden list per series in the plugin's settings, since Jellyfin offers nothing for Next Up.
- **B:** watched / unwatched for a film or an episode, a season (a long OK on its pill: a small confirmation) or a whole
  series. On the episodes page „✓ Gesehen“ marks **the episode shown there**, short and right beside „Weiterschauen“;
  it reads „Ungesehen“ when the episode is watched.
- **C1:** series can be „Merken“-ed (Jellyfin's favourite; the „Liste“ tab).
- **D1:** a long OK (≥ 500 ms) on every media card and row of Ansehen opens the options; a short OK keeps its action.
- **E1:** a series opens its details first (title, meta line with the status chip, badges, overview, the
  „Weiterschauen“ card, the bar, the tabs Staffeln · Folgen · Ähnlich). Besetzung, Studios and Anfragen come later.
- **E3:** rating and age rating in the details' meta lines („★ 7.8 · ab 12“).
- **K1:** round 64 px icon buttons; the focused one grows into a pill with its whole label, never cut; the primary
  action („▷ Weiterschauen S2 · F4“ / Abspielen / Erneut abspielen) is always a pill with its full label, wherever the
  focus is (refinement the same day); „⌄ Mehr“ opens a
  second row (Trailer, Zufällige Folge; Anfragen and Problem melden come with Seerr). The bar's final contents: ▷ ·
  Von vorne beginnen · Merken (the bookmark) · Als gesehen markieren · Mehr — Bewerten, a Seerr watchlist, „Zur
  Wiedergabeliste“ and „Favorisieren“ are gone.
- **The tabs** are set apart from the actions above by a section gap and a hairline.
