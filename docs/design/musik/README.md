# Musik — the approved drafts

The owner chose variant A for Musik on 2026-11-29 (variant B was rejected), with the Audioausgabe (C) and the guests'
sheet (D). 1280 × 720 drafts drawn in the design's language; the geometry in the code is at 1920 × 1080 and follows the
drafts (docs/design.md → Musik). The speaker names are the drafts' examples.

| Draft | Shows |
|---|---|
| `musik-a-spielt.jpg` | Für dich while something plays: the hero with „Jetzt läuft“, the output chip, the progress, ⏮ · „⏸ Pause“ · ⏭ · ⛶, and „Zuletzt gehört“ |
| `musik-a-reihe.jpg` | the same with the focus in „Zuletzt gehört“ |
| `musik-a-nichts-laeuft.jpg` | nothing playing: „Zuletzt gehört · gestern“, „Weiter bei „Lichtung“ · 2:14“, „▷ Weiterhören“, shuffle, „Album öffnen“ |
| `musik-a-weiter-unten.jpg` | scrolled to the lower rows: the place beside „‹ Zurück“ (the built page adds the „Jetzt läuft“ strip with ⏯ there) |
| `musik-c-audioausgabe.jpg` | the Audioausgabe: the service's devices, the home's speakers with state and volume, „Lautsprecher gruppieren“ |
| `musik-d-gaeste.jpg` | „Gäste“: the Wi-Fi as a QR code, three steps, „Läuft gerade bei Gästen“ |
| `vol-a-hero-ruhig.jpg` | the active output's volume on Für dich (variant A): a round 🔈 at the end of ⏮ ⏯ ⏭ ⛶ |
| `vol-a-hero-fokus.jpg` | the same focused: grown into „🔈 ‹ 35 % ›“, Left/Right change it |
| `vol-a-player-gruppe.jpg` | the full-screen player: the round 🔈 after ⏮ ⏯ ⏭ grown into „🔈 ‹ 20 % ›“, the room line „<Gruppe> · 3 Lautsprecher ›“, the cover's colour field behind it |

## The owner's decisions (2026-11-29)

- Für dich is Musik's start view; the rows are Zuletzt gehört, Deine Top-Künstler, Deine Playlists — nothing editorial
  (Spotify's Development Mode has none).
- ⏯ is always a labelled pill; ⛶ „Player öffnen“ is round and shows its label when focused; the full player stays.
- The slim „Jetzt läuft“ strip stays at the top when the page is scrolled („ja streifen stehen lassen“).
- The backdrop is the cover as a colour field (decoded at 24 × 24), never its lettering.
- Speakers: the Sonos through Home Assistant, always listed, named as Spotify shows them (the Sonos room = the Home
  Assistant device's name), and the home's group of them as one row. Draft C's HomePod row is gone (owner: a home hub
  in a cupboard, never used for music); the Echo Dots are voice satellites without Spotify and are not listed.
- Guests use the main Wi-Fi; no Spotify login on the TV.
- The volume of the active output: variant A everywhere (owner 2026-11-29, after first choosing a slider on the page):
  a round 🔈 at the end of the controls that grows into „🔈 ‹ 35 % ›“ when focused; steps of 5 (from an odd value to the
  next multiple of 5); a group shows its quietest member and sets every member.
