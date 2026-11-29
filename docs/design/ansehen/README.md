# Ansehen — the approved drafts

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

## Phase 2 (owner 2026-11-29: „die Renderings alle gut, setze nun um“)

| Draft | Shows |
|---|---|
| `a5-weil-du.jpg` | Serien → Für dich: „Weil du <Titel> geschaut hast“ under the other rows, the page scrolled (the header stays) |
| `a6-nochmals.jpg` | „Nochmals ansehen“: finished titles with ✓ and „gesehen im Oktober“ / „alle 2 Staffeln gesehen“ |
| `a7-fuer-dich-anpassen.jpg` | Einstellungen → Ansehen → Für dich: rows on/off and their order (⇅) |
| `e2-besetzung.jpg` | the series details' tab „Besetzung“: round portraits, „als <Rolle>“, „+12 Alle ansehen“ |
| `e2-person.jpg` | a person: portrait, „Schauspiel · geboren 1989 · Bern“, the bio, „Bekannt aus · n Titel in deiner Bibliothek“ |
| `e5-sammlung.jpg` | a collection: its films in order, „Weiterschauen: Teil 2 · noch 38 Min.“, „Alle als gesehen markieren“ |
| `e5-teil-der-sammlung.jpg` | a film's pill „Teil der Sammlung „Die Orion-Reihe“ · Film 2 von 3 ›“ |
| `e6-extras.jpg` | the film details' row „Extras · 4“ with a ▷ on each card |
| `f1-filter.jpg` | the Darstellung panel's filters: 4K, HDR, Untertitel vorhanden; Tonsprache, Altersfreigabe „bis 12“, Studio, Genre, Jahr; „12 von 36 Titeln“, Zurücksetzen |
| `f5-studios.jpg`, `f5-studio-seite.jpg` | the tab „Studios“ (series: „Sender“): logo-free tiles by count; a studio's titles, newest first |
| `g1-ueberspringen.jpg`, `g1-automatisch.jpg` | the player's „⏭ Abspann überspringen“, its part named on the bar; „Automatisch“ counting down in the pill |
| `g1-g2-einstellungen.jpg` | Einstellungen → Ansehen → Überspringen (Fragen / Automatisch / Nie per part) and Pausen („Schaust du noch? · nach 3 Folgen“) |
| `g2-schaust-du-noch.jpg` | „Schaust du noch?“ with Weiter, Stopp and „Hält in 0:45 an“ |

### Built differently from the drafts (phase 2)

- **No HDR chip (F1):** Jellyfin's items cannot be filtered by HDR; the chips are 4K and Untertitel vorhanden.
- **No hint line under the A7 list:** the owner's rule (no hints that state the obvious); the panel says how it works.
- **Studios (F5)** open a page of their own from the tab, like Genres (the draft drew the grid under the library's tabs).
- **The film details** have their rows Extras · Besetzung · Ähnliche Filme (those there are), and scroll like Für dich
  in a lower row; the drafts showed one row each.
- **„Schaust du noch?“ (G2)** asks at the next episode's offer of the third quiet episode (the card takes the next
  episode's card's place) and after two hours without a key; „Hält in 1:00 an“ counts down, then the player pauses.
- **Skip rows (G1)** show only for the kinds of parts the library has delivered so far.

## Phase 3

| Draft | Shows |
|---|---|
| `g3-spulen-vorschau.jpg` | the picture at the target above the knob while scrubbing, its time under it |
| `h1-sprachsuche.jpg` | Suche listening: „Ich höre zu …“, the words so far, the loudness bars; „Sprechen“ in the keyboard's bottom row |
| `i1-profile.jpg` | „Wer sieht gerade fern?“: the profiles' circles, a lock for a PIN, „Gast“ last |
| `i1-profile-pin.jpg` | the PIN: four dots and the keypad |
| `i1-profil-wechseln.jpg` | the header's profile tool with the active profile's initial |

### Built differently from the drafts (phase 3)

- No hint bubble in H1 („Sprich jetzt. OK beendet, Zurück bricht ab.“) and no hint line under the profiles in I1
  (owner: no hints that state the obvious).
- H1 without a recognizer or microphone on the box: „Sprechen“ opens the phone page's search field (QR code).
- I1's picker is a page of its own without the header's tools and clock.

## Phase 4 (Seerr, H2)

| Draft | Shows |
|---|---|
| `s1-anfrage-dialog.jpg` | „Serie anfragen“: Alle Staffeln, the seasons the library has (✓ vorhanden) and those to tick (5 Folgen, ab 14. Jan.), „In 4K anfragen“ |
| `s2-entdecken.jpg` | Ansehen → Anfragen → Entdecken: the field, „Treffer für „Nord““ and „Beliebt“ as posters with their state's chips |
| `s3-meine-anfragen.jpg` | Meine Anfragen: Alle · Laufend · Verfügbar · Probleme and the list with the download's bar, „Wartet auf Freigabe“, „Verfügbar seit gestern“, a problem |
| `s4-problem-melden.jpg` | „Problem melden“: Betrifft ‹ Staffel 2, Folge 4 ›, Bild · Ton · Untertitel · Anderes, the note on the phone |

Plus c1-serie-kompakt-mehr's Seerr parts: row 2's „+ Fehlende Staffeln anfragen“ and „⚠ Problem melden“, the chip
„◐ Teilweise verfügbar“, the season cards „Fehlt“ and „Demnächst“.

### Built differently from the drafts (phase 4)

- Typing happens on Suche's keyboard page (Entdecken's field opens it for Seerr alone; Back brings the query and its
  hits back as „Treffer für …“).
- „Demnächst“ is a row of its own under „Beliebt“ instead of a link beside it.
- No tab „Anfragen“ in the series details (c1-mehr): row 2's actions, the chip and the season cards carry it.
- The request and problem sheets dim the whole page, also the button they came from.
- A film's request sheet has the 4K choice only (when the server offers 4K) and „Anfrage senden“ has the focus.
