# Einrichtung — drafts for a rethought setup wizard and the phone page

Drafts only (2026-12-04), nothing decided yet. The owner asked to rethink the first-run setup: every step skippable
except the media library, a new remote-control step, the remote access with a QR code, Home Assistant in the wizard,
and a summary at the end; plus a review of the phone page `/setup`.

Generator: `docs/designs/fokus/pages_einrichtung.py` (uses `build.py`'s helpers like the other `pages_*.py`):

```
cd docs/designs/fokus
python3 -I pages_einrichtung.py
./render.sh einrichtung_e01_willkommen …                       # TV, 1920 × 1080
SIZE=390,844 SCALE=2 ./render.sh einrichtung_h1_handy_heute …    # phone, 390 × 844 at 2×
SIZE=390,5600 ./render.sh einrichtung_h2_handy_heute_ganz        # the whole page today (cropped to 4800 px)
sips -s format jpeg -s formatOptions 82 <png> --out ../../design/einrichtung/<name>.jpg
```

**Look.** The wizard is a subpage (`WizardScreen` on `SubpageScreen`), the same screen in both skins. A first start
always runs in Klar (the default design), so the TV frames are drawn on the subpages' dark gradient (Klar's
`dark_top #101d39` → `dark_bottom #344764`) with glass cards and the glass focus (white rim + soft glow). The fairy
(Klar) is not drawn; she flies to the focus as everywhere. `e17` shows the same step in Fokus's look: its near-black
field, flat controls (focused = white fill, dark text) and the path „Home · Einrichtung“, which Fokus keeps over
subpages. Only the repo's own pictures; names and addresses are made up (192.168.1.x, example.com).

## TV: the wizard

| Draft | Shows |
|---|---|
| `e1-willkommen.jpg` | Welcome with the language (Deutsch · English · Automatisch) and what comes, „nötig“ only at the Mediathek; focus „Los geht's“ |
| `e2-box-freigabe.jpg` | Box permission (only on a box where Navi cannot be the home app): the three moves and what Android's „USB-Debugging zulassen?“ looks like; focus „Freigeben“ |
| `e3-fernbedienung-taste.jpg` | NEW Fernbedienung, listening: „Drücke die Taste, die Navi öffnen soll“, a plain remote with the key in the accent, „Navi hört zu · noch 25 s“; shortcut „Menü-Taste nehmen“, „Navi als Startbildschirm“ where the box allows it |
| `e4-fernbedienung-erkannt.jpg` | Key detected (Menü-Taste, KEYCODE_HOME): kurz / lang / zweimal, each a row with ‹ value ›; focus on „Lang drücken · Live-TV“; „Testen ›“ |
| `e5-fernbedienung-test.jpg` | Test: kurz ✓, lang ✓, zweimal waiting; Navi only shows what would happen |
| `e6-fernseher-waehlen.jpg` | Fernseher: TVs found in the network (proposed discovery), „Anderer Fernseher (nur HDMI-CEC)“, „Nicht dabei? Adresse am Handy“ |
| `e7-fernseher-koppeln.jpg` | Pairing: what the TV asks, the two „Zulassen“ (inputs ✓, keys waiting) |
| `e8-quellen.jpg` | Quellen as a list instead of today's pill rows: the box's own input, PS5 on HDMI 3 ✓, Switch detecting („schalte jetzt am Fernseher darauf“), a hidden one, „Neue Quelle“ |
| `e9-fernzugang-qr.jpg` | Fernzugang when no server was found at home: Tailscale login as QR, „Schlüssel am Handy“ as the other way; the rail shows Quellen skipped |
| `e10-fernzugang-verbunden.jpg` | Connected: devices online, the library server it reaches (offered at the Mediathek) |
| `e11-mediathek-server.jpg` | Mediathek (required): the server found at home, „Über Fernzugang“, „Andere Adresse am Handy“; no „Überspringen“, „Weiter“ dimmed with „Ohne Mediathek geht es nicht weiter“; Fernzugang „nicht nötig“ on the rail |
| `e12-mediathek-quick-connect.jpg` | Quick Connect: the code big, how long it holds, the three moves; „Stattdessen mit Passwort am Handy“ |
| `e13-mediathek-verbunden.jpg` | Success: „Verbunden als Anna“, the libraries, other accounts become profiles; focus „Weiter“ |
| `e14-spotify.jpg` | Spotify: QR + PIN, its four steps following the phone (2 done, 3 waiting) |
| `e15-zuhause-uebersprungen.jpg` | Zuhause (Home Assistant) right after Spotify was skipped: the toast „Spotify übersprungen · später unter …“, the rail's dashed step; QR, address found ✓, token waiting |
| `e16-fertig.jpg` | Summary: every step with ✓ / später / –, where to catch up; „Zu Navi“, „Übersprungenes einrichten“ |
| `e17-fokus-quick-connect.jpg` | `e12` in Fokus's look |

Shared pieces: a **rail** naming every step (✓ done, dashed – skipped or not needed, the current one in the accent,
„nötig“ under Mediathek) replaces today's anonymous segments; the step's words left, its live panel right (the
`SetupPanel`'s place in Fokus today); one bottom bar on every step: „‹ Zurück“ left, „Überspringen“ and „Weiter ›“
right. „Überspringen“ shows while an optional step is open, „Weiter“ is dimmed until the step is done (then it takes
the focus and „Überspringen“ goes). The focus starts on the step's own action (Freigeben, a found TV, a found server);
on a step the phone drives (Fernzugang, Spotify, Zuhause) it rests on „Überspringen“ and the TV moves on by itself when
the phone is done (2 s of ✓ first).

## Proposed order

1. **Willkommen · Sprache** — a language change restarts Navi and comes back to step 2 (texts are built once).
2. **Box-Freigabe** — only where needed (the Swisscom box: Menu key, CEC, overlay); otherwise the step is gone and
   step 3 offers „Navi als Startbildschirm“ (today's separate „Startbildschirm“ step).
3. **Fernbedienung** (optional, new) — needs 2: the Home/Menu key reaches only the accessibility key filter
   (`KeyService`), so Navi switches the service on first and then listens. Writes one `keys.map` rule
   (`code`, `short`, `long`, `longMs`, `double`; `KeyRules` has all of it already). Replaces today's „Menü-Taste“.
4. **Fernseher** (optional) — TV plugin and pairing, or HDMI-CEC only. Reads the box's input after pairing (as today).
5. **Quellen** (optional) — only with a TV that switches inputs; skipped by itself after „nur HDMI-CEC“.
6. **Fernzugang** (only when needed) — skipped by itself („nicht nötig“) when a Jellyfin server answers in the home
   network; otherwise offered before the library, so the library step can use the tunnel at once. The library step
   keeps today's „Über Fernzugang verbinden“ for a typed address that does not answer.
7. **Mediathek** (required) — server (found, through the tunnel, or typed on the phone), then Quick Connect (or user +
   password on the phone page, which `signIn` already supports).
8. **Spotify** (optional) — QR + its four steps, as today.
9. **Zuhause** (optional) — Home Assistant address + token on the phone (QR straight to its section).
10. **Fertig** — summary; `setup.done`.

Today's catch-all step „Adressen und Zugänge“ goes away: each step brings its own QR to its own phone page.

## Findings in today's wizard (code)

- **Dead end for Jellyfin and Samsung:** their flows end with „Zuerst die Jellyfin-Adresse eingeben. Am Handy
  eintragen, dann nochmals verbinden.“ (`JellyfinPlugin.setup`, `SamsungTvPlugin.setup`) without a QR code, while the
  wizard's phone step („Adressen und Zugänge“) comes *after* them. A first start without an address cannot finish the
  library step without going ahead and back.
- The step bar (`StepBar`) has no names; the step count changes with the box (Startbildschirm, Seerr, music services),
  so „Schritt 5 von 11“ says little.
- „Überspringen“ and the step's action change places and labels (`next` is Überspringen / Weiter / Fertig); the
  Klar layout centres the buttons at the bottom, Fokus puts them under the text.
- Externe Quellen is a choice of pills like „PS5 · Konsole: HDMI3“ and a second choice per source (detect, category →,
  hide, back): many presses, no overview.
- Seerr is a wizard step today (after the library); the owner's list does not have it.

## Phone page `/setup`

| Draft | Shows |
|---|---|
| `h1-handy-heute.jpg` | Today, as opened from the QR (WebSetup's STYLE verbatim, de texts): the top of the page |
| `h2-handy-heute-ganz.jpg` | Today, the whole page (≈ 4800 px at 390 px width; Zuhause, Quellen aufwecken and Profile shortened) |
| `h3-handy-heute-spotify.jpg` | Today, opened at `#spotify` after a save („Gespeichert.“ in the section) |
| `h4-handy-neu-start.jpg` | Proposal, start: which TV, „Gerade am Fernseher · Schritt 8 von 10 · Spotify“ with one big button, then Einrichtung (status chips: verbunden / offen / optional) and Anpassen |
| `h5-handy-neu-schritt.jpg` | Proposal, a step page: „Gehört zu Schritt 8 am Fernseher“, progress 3 of 4, done steps collapsed, the current one with its one primary button |
| `h6-handy-neu-feld.jpg` | Proposal, fields: address checked inline („✓ Home Assistant antwortet“), paste inside the field, a link to where the token is made, what the TV shows, „Verbinden“ fixed at the bottom |
| `h7-handy-neu-erfolg.jpg` | Proposal, success: big ✓, the account, „Der Fernseher geht gleich weiter zu Schritt 9“, „Weiter: Home Assistant“ |

Issues found (WebSetup.kt and the plugins' `phoneSteps`):

1. **No overview, one long page.** Every plugin section plus Zuhause, Quellen aufwecken, Wetterbilder,
   Hintergrundmusik, Gäste-WLAN, Profile and Suche follow each other (≈ 4800 px on a 390 px phone). The TV's anchor only
   scrolls; nothing says which part the TV sent you to or what is still open.
2. **Status badges overflow at phone width.** `.badge{white-space:nowrap}` holds the plugin's whole status text
   („Nicht eingerichtet · Adresse am Handy eingeben“) beside the heading, so the heading wraps and the badge runs past
   the right edge (visible in h1/h2): the page scrolls sideways or zooms out. The badge should be the short status
   (`PluginStatus.short`), the long one a line below.
3. **No link to the TV step.** The page never names the wizard step or the TV (several TVs at home), and nothing tells
   the person that the TV moved on. The PIN page tells everyone to go to „Einstellungen → Allgemein → Am Handy
   einrichten“, also when they came from the wizard.
4. **Jellyfin on the phone sends you elsewhere:** after the address it says „Verbinden: am Fernseher unter
   Einstellungen → Dienste & Zugänge → Jellyfin (Quick Connect)“, not back to the wizard step the person is in.
5. **One button style for everything.** Links, saves, „Bei PlayStation anmelden“ and „Abmelden“ (Jellyfin) are the
   same full-width light button; the destructive action looks like the primary one. Each field has its own „Speichern“
   (Home Assistant: two forms, two saves, two page reloads for one connection).
6. **Small targets.** „Einfügen“ / „Kopieren“ are `button.small` (14 px text, 8 px padding ≈ 34 px high), under the
   44 px a finger needs; the checkboxes are 22 px.
7. **Every save reloads the page** (POST → 303 → `#anchor`): the scroll position jumps, a typed but unsaved field
   elsewhere is lost, and the message sits inside the section where it may be out of sight. No check before saving
   (an address that does not answer is only found later).
8. **A saved secret looks unsaved:** secret fields are always empty after saving (only the guest Wi-Fi says
   „gespeichert – leer lassen“); the person cannot tell whether the token is there.
9. **Long instructions as prose.** Spotify's section is five paragraphs between buttons; numbering is the plugin's own
   (Spotify, PSN, Nintendo number their steps, Home Assistant does not), and finished steps stay at full length.
10. **No success state.** Done is one green „✓ …“ line in the section; nothing suggests the next open service.
11. **Setup and everyday tools mixed:** Suche (dictation) and a problem's Notiz live on the same page as logins.
12. Look: its own navy (`#0e1330`, `#cfe2ff` buttons), not Navi's; dark only (fine for a TV companion, but say so).

The proposal keeps the server-rendered page, its CSP and its session/PIN; it adds a start view and one page per service
(`/setup` and `/setup/<plugin>` or `#<plugin>` with the rest hidden), the short status as a chip, one primary action per
step, inline checks (the same `phoneInput` answers, sent with `fetch` and the page's own script), and a success view
that names the next step. The TV's QR carries the step (`#spotify`), so the page opens there with the overview one tap
away.

## Open questions

1. **Mediathek required — always?** What about a TV that only wants Live-TV/Spotify, or the demo? Allow „Später“ behind
   a confirmation, or really no way past?
2. **Discovery is new:** Jellyfin's UDP auto-discovery (port 7359), Samsung via SSDP, Home Assistant via mDNS
   (`_home-assistant._tcp`). It removes the phone for addresses in most homes. Add it?
3. **Fernzugang before the library, skipping itself when a server answers at home** — or only inside the library step
   (today's branch) and not on the rail at all?
4. **Box-Freigabe** as its own step, or asked just in time inside Fernbedienung / Fernseher?
5. **Fernbedienung:** one key in the wizard (more under Einstellungen)? Which actions to offer for long/double (Live-TV
   only with a live TV plugin, Systemmenü only on the Swisscom box)? Does a key the firmware eats (a Netflix key) need a
   „nicht erkannt“ path?
6. **Seerr, PlayStation, Nintendo, profiles:** out of the wizard (Einstellungen → Dienste & Zugänge), or optional steps
   after Spotify?
7. **Language:** switch with a restart in step 1 and resume at step 2?
8. **Phone page:** one service per page as proposed, or keep one page with collapsible sections? Light mode for the
   phone? Should Suche/Notiz move to their own small pages?
9. **Tizen app:** the same wizard there (its own key step does not apply on a Samsung TV)?
