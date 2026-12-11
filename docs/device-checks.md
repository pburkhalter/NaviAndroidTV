# Open device checks

What the emulator cannot show and still needs the real box (the Swisscom IP1800), a Samsung Q60R (2019) or a Frame
(2023). Tick an item off by moving its result into the doc it belongs to
(CLAUDE.md's measurement table, docs/plugins.md, docs/api.md) and deleting it here.

## From the review round of 2026-11-28

**Performance on the box** (review perf 3, 13; `scripts/measure.sh`, a calm box: `/proc/loadavg` < 1.2):
- cold and warm start (median) and the log lines `warmup: Start ready after <ms> ms` and `warmup: calm after <ms> ms
  (start <ms>, prebuild <ms>)` (2026-11-28: she waits for the pages built ahead and a calm moment; no stutter once
  she hovers);
- Fokus, fairy off (2026-12-04): the first keys right after a cold start move without a stutter (Start's colour fields
  baked ahead, `NaviBg bg theme:img:…` lines before the first key, none after it); with `debug.strictMode` the steps
  built ahead report themselves (`slow idle step <ms> ms: prebuild <page> <step>`), so the heaviest page step on the
  box can be read off;
- PSS on Start after a cold start, and again after one round of every page, Netflix and back (the `trim:` line);
  re-open the PSS to-do in CLAUDE.md if Start is still far above the 52–54 MB of 2026-11-21;
- `gfxinfo` while moving over the live cards and their inner controls, Alle Filme with posters arriving, the guide;
- the first opening of Einstellungen, Suche and Profil (now built ahead: is the prebuild's extra memory worth it?);
- the background music's start and stop (the audio focus and the playback callback are asked on the player's thread
  now) with Spotify playing on the box and elsewhere.

**Playback and the Menu key:**
- `POST /api/v1/play` after Android ended Navi's activity (low_ram): it plays in Navi's player, with the track wishes;
- the Menu key during playback: Start's Ansehen card shows the new state once the player's STOP reached Jellyfin
  (it asks again on that report);
- a `keys.map` entry `navi:<page>` on the real remote (it now starts Navi through the internal alias).

**Services:**
- Samsung remote-only pairing on the 2023 Frame (IP Control closed): status „… · ohne Eingänge“, keys work, the input
  switch names the IP Remote menu by model year;
- Home Assistant over https with a public certificate (validated, no pin, survives a renewal) and a self-signed one
  (pinned on first use);
- Spotify's web player after an SDK error (it binds again at the next play) and the `:spotify` process ending 10 min
  after the last playback;
- Fernzugang „Erneut versuchen“: the new node keeps running (no delayed kill of the fresh instance);
- Jellyfin „Abmelden“ / „Neu verbinden“ on the TV and „Abmelden“ on the phone page, then Ansehen with the new account.

**The API on the box:**
- an admin token stored before the update keeps working (it is rehashed when the API starts);
- Home Assistant through a reverse proxy stays under the limits (60 requests per 10 s and 20 failed logins per
  minute count per address, and every proxied request has the proxy's address);
- the phone page through the reverse proxy's name: its forms and uploads still pass the Origin check.

## Ansehen phase 1 (2026-11-29)

- **Long OK on the box's remote:** held OK opens a card's options after 500 ms and its release does not also click
  (the Wingo remote's OK repeats while held, or sends one down and one up: both must work); a short OK still opens or
  plays; a keyboard's Enter held does the same.
- **The real library:** „Als gesehen markieren“ on a season and on a series (all episodes), „Aus Weiterschauen
  entfernen“ (the film leaves `/UserItems/Resume`, its played state stays), „Aus „Als Nächstes“ entfernen“ (the hidden
  list in `plugins.jellyfin.nextUpHidden`; the series comes back after the next episode was watched), what other Jellyfin
  apps show afterwards.
- **First openings on the box:** the series details (built ahead with Ansehen) and Für dich's two rows while
  „Neu hinzugefügt“ scrolls in (`gfxinfo`); the options sheet's dim with its hole over a card.


## Ansehen phase 2 (2026-11-29)

- **Für dich on the box:** the page scrolling to „Weil du … geschaut hast“ and „Nochmals ansehen“ (`gfxinfo` over the
  four rows), and Einstellungen → Ansehen → Für dich moving a row with the real remote.
- **The real library:** the cast's portraits and a person's page (titles and roles from a real server), a film with
  extras and with a web trailer (the YouTube app on the box takes the `ACTION_VIEW`; without it Navi says so), the
  studios page with the real ≈ 475 studios (scrolling the grid, the stills arriving), the filters on the box: each
  answered in 21–70 ms from the Mac (2026-11-29, 162 films / 49 series), measure again from the box.
- **Collections:** the owner's server showed no BoxSets to the Navi user on 2026-11-29, and whether automatic
  collections are on is not readable without an admin; with collections made (Jellyfin: library → „Filme automatisch
  zu Sammlungen hinzufügen“, or by hand), check the pill on a film and the collection's page.
- **Skipping:** a real episode with media segments (Intro Skipper / Jellyfin 10.10+): „Intro überspringen“, a recap,
  the credits of a film with „Automatisch“, Back keeping the picture; the box's remote OK on the pill.
- **„Schaust du noch?“:** three real episodes without a key (or 2 h): the card, „Weiter“ and the countdown's pause.

## Ansehen phase 3 (2026-11-29)

- **Spulen-Vorschau:** the owner's server had no trickplay data on 2026-11-29; once it has (Jellyfin: library →
  „Trickplay-Bildextraktion“), scrub a film on the box and measure PSS before and while scrubbing (`dumpsys meminfo`;
  emulator: 69.8 MB playing, 58.0 MB after scrubbing through two tiles) and `gfxinfo` over the scrubbing.
- **Sprechen:** whether the box has a speech recognition service (`settings get secure voice_recognition_service`)
  and an audio input (the Wingo remote: is there a microphone?); without one „Sprechen“ opens the phone page — check
  that path with a real phone (dictation on its keyboard).
- **Profile:** a second Jellyfin account added on the phone page, the picker after a cold start and after standby
  (screen off and on with the remote), a PIN, switching and Weiterschauen/Liste following the account, Für dich's
  settings per account, signing an account out.
- **Profil hinzufügen (2026-12-05):** the picker's tile against the real server: Quick Connect's code approved in the
  Jellyfin app with a second account (the picker focuses the new profile, the active one stays), the same account again
  (renewed, not twice), Quick Connect switched off in Jellyfin's dashboard (the sheet says so), the QR code's phone page
  adding an account while the sheet is open (it closes and the new profile has the focus).

## Ansehen phase 4 (2026-11-29, Seerr)

Built against Seerr's v3.5.2 source and the demo only; nothing has talked to a real Seerr yet. Once the owner's server
runs Seerr ≥ 3.5 (it ran 3.3.0 on 2026-11-29, which has no Quick Connect login):

- **Login:** the Seerr address on the phone page; the wizard's or Einstellungen' Seerr step signs the active profile
  in without a click (Jellyfin's Quick Connect must be on; Seerr must know the user or import new ones). Switch to a
  second profile: Anfragen shows that person's requests (each profile its own session). A Seerr that refuses (an unknown
  user): the phone page's user and password.
- **Through the tunnel:** a friend's TV on the tailnet (the Seerr address only the tunnel knows) signs in and requests.
- **Entdecken and the search:** real posters from Seerr's image cache (`cacheImages`) or TMDB, the states' chips
  against Seerr's web page, „Nicht in der Bibliothek“ in Suche.
- **A request:** a film and a series' missing season from the details' row 2 and from Entdecken; the request in
  Meine Anfragen, approved by the server, the download's percentage and „noch n Min.“ against Seerr's own page
  (downloadStatus is parsed defensively), then „Verfügbar seit …“ and OK opening the library's title.
- **A problem:** „Problem melden“ on an episode with a note from the phone; the issue in Seerr with season, episode
  and the note; „Problem gemeldet · Ton · offen“ in Meine Anfragen.
- **CSRF protection on** (Seerr → Settings → Network): login and a request still work.
- **Performance:** Entdecken's rows of posters (`gfxinfo` while moving along a row and down), PSS on Anfragen.

## Musik (2026-11-29, Für dich, Audioausgabe, Gäste)

Built against the demo; no request went to the owner's Home Assistant and no speaker made a sound.

- **Read-only first:** `GET /api/v1/music/speakers` on the box (or MCP `navi_speakers`): the three Sonos named as Spotify
  shows them (the device names), the flat's group as one row named as its group entity, no HomePod, no Echo Dot, no TV;
  their state and volume against Home Assistant. Für dich's rows against the account (Zuletzt gehört's albums,
  playlists and artists; Deine Top-Künstler; Deine Playlists) and „Zuletzt gehört · …“ with „Weiter bei …“ while
  nothing plays.
- **Only with the owner's go, naming the speaker:** OK on that speaker in the Audioausgabe — the Sonos plays the album
  or playlist through its own Spotify (Home Assistant's `play_media` with the open.spotify.com link), Navi pauses, the
  hero and the strip follow the speaker; ⏯ ⏮ ⏭ and the volume from the hero, the strip and the row; the group row (join,
  then the leader plays); „Lautsprecher gruppieren“ join and leave; back to „Navi“ (the speaker stops).
- **Gäste:** the Wi-Fi's name and password on the phone page, the QR code joining from a phone's camera, a guest's
  Spotify finding the speakers and the box's app under the names step 3 shows.
- **Performance on the box:** Für dich's first opening, `gfxinfo` while moving along and down the rows (the strip and
  the scroll), PSS on Musik, a cover change (the colour field's bake, `NaviBg` log line).

## Android 10 (2026-12-11, minSdk 29)

- **A real Android 10 box** (emulator only so far; docs/install.md → Android 10 and 11): install by Downloader, the
  wizard, pictures whole on Start and the cards, a film with seeking and the trickplay preview, Tailscale's login and a
  film through the tunnel, frames while moving the focus, an update with Android's question. A 32-bit box loads the
  armeabi-v7a Tailscale library built for API 29: not run anywhere below Android 12 yet.
