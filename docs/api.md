# Navi control API and MCP

Navi runs a small HTTPS server on the TV box (port **8765**, foreground service `ApiService`). It serves a REST API
(`/api/v1/…`), an MCP endpoint (`/mcp`, Streamable HTTP, JSON responses) with the same functions, and the phone
setup page (`/setup`), so Home Assistant, scripts or a language model can drive the launcher. REST and MCP can each be
switched off on the TV (see Switching the API off).

- Box address: `https://<box-ip>:8765`, e.g. `https://192.168.1.50:8765` (self-signed, see TLS).
- Optionally a name with a valid certificate in front of it, e.g. `https://navi.example.com` (a reverse proxy such as
  Caddy forwards to the box; config `api.url` makes Navi print and QR-encode this address).

## TLS

The server key is an EC P-256 key generated in the box's Android keystore (it never leaves the box), with a
self-signed certificate valid for 20 years (`api/ServerTls.kt`). `GET /api/v1/health` and the pairing answer show its
SHA-256 fingerprint (`tlsSha256`); clients that talk to the box directly pin it. Through a reverse proxy clients
see the proxy's certificate; the proxy talks TLS to the box. `api.tls: false` switches back to plain HTTP
(debugging only).

## Authentication and pairing

- `Authorization: Bearer <token>`: a paired client's token, or the admin token (secret `api`, set over adb, kept as
  its SHA-256 only; one stored as itself before 2026-11-28 is rehashed when the API starts).
- A client IP in config `api.allow` — never for proxied requests (`X-Forwarded-For`/`Forwarded`), because the
  proxy shares its IP with Home Assistant, and never for a browser's (an `Origin` header, or the box addressed by a
  name instead of its IP: a page that rebinds its own name to the box would get the API without a token).
- Open: `GET /api/v1/health`, the pairing requests (while REST is on), `/setup` (PIN from the TV). No loopback
  exemption: every app on the box could otherwise use the API; on-box provisioning goes through `AdminReceiver` (adb
  only).
- What a caller may do (`api/Access.kt`): everything below with any of the three, except `PUT /api/v1/secrets/…`
  and the clients routes (`/api/v1/clients`), which need the admin token (`403` otherwise: a paired client could
  otherwise plant an admin token or mint itself tokens that outlive its revocation, or swap a service's token or revoke
  other clients). Services are set up on the phone page or with `navi_setup_input`: a paired client sets a service's
  plain values and runs its actions there, but a secret field or input, an address and a plugin's protected keys
  (`Plugin.protectedKeys`, e.g. Tailscale's `controlUrl`, `hosts`, `authKey`) need the admin token (`403` "'<plugin>.<key>'
  can only be set with the admin token or on the phone setup page"): a paired client could otherwise swap a token or
  route a service's token-bearing requests through its own tailnet. A key the plugin does not offer is `400`
  („unknown key '<key>' for <plugin>“), on the phone page too.
- A page of another site gets nothing: an API or MCP request whose `Origin` is not its own (`Host`) is `403`
  „cross-origin request refused“ (the MCP spec asks servers to check it), and a `POST`/`PUT` under `/setup` whose
  `Origin` (else `Sec-Fetch-Site`) is not its own is `403` (the phone page's CSRF guard beside its `SameSite=Lax`
  cookie: behind a reverse proxy's name every site of the domain is "same-site"). Every answer carries `Cache-Control:
  no-store` (but the image proxy's own), `X-Content-Type-Options: nosniff` and `Referrer-Policy: no-referrer`; the
  phone page adds `Content-Security-Policy: default-src 'none'; style-src 'self'; script-src 'self'; img-src blob:;
  connect-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'` (no inline code: its stylesheet and
  script are its own files) and `X-Frame-Options: DENY`; its links are http(s) only, with `rel="noopener noreferrer"`.
- Limits per client address (the Tizen app's): 60 requests per 10 s (`429` "too many requests"), and 20 failed logins
  (a request without a valid token) per minute, after which every API request of that address is `429` „too many
  failed logins, try again in a minute“ until the minute has passed.
- Errors are `{"ok":false,"error":"…"}` with `400` (a bad argument: the text says what is allowed), `401`, `403` (with
  `"code":"disabled"`: REST is switched off, see Switching the API off), `404`
  (nothing found), `409` (not possible now: no player, Navi not in front, no TV paired), `429` (the limits above),
  `500` „internal error“ (the detail only in Navi's log), `502` (a device or service did not answer; its own words
  without any stored secret), `503` (Navi's main thread did not answer within 3 s). Exceptions kept from before: `401` is
  `{"error":"unauthorized"}`, an unknown path `{"error":"not found","see":"docs/api.md"}`, `POST /api/v1/tools/<name>`
  always answers `200` with `{"ok":false,"error"}` when the tool fails.
- Every argument is checked before anything runs (`api/ApiArgs.kt`, the same for REST bodies and MCP arguments, every
  route): types, ranges, lengths, the allowed names; unknown arguments are refused, and a missing or empty target is
  `400` („app missing“, „target missing“, „keys missing“, „name missing“, „entity missing“, „text missing“: a Home
  Assistant automation with an empty variable must not start the first app or switch to the first input). Numbers and
  booleans may also come as text (`"30"`, `"true"`: Home Assistant's templates write them so).
- Where tokens are sent never changes over `PATCH /api/v1/config` (`403`): `api.*` and each plugin's protected keys
  (`Plugin.protectedKeys`: its address fields, e.g. `plugins.jellyfin.url`, `plugins.homeassistant.url`,
  `plugins.samsungtv.host`, and certificate pins and ports such as `wsCertSha256`, `ipCertSha256`, `ipPort`), also not
  by removing or replacing `plugins` or a plugin's section. They change on the TV, on the phone page (or
  `navi_setup_input`), or over adb. A new address there removes that plugin's tokens (log in again); an address is
  stored without its trailing `/`, and one that is no `http(s)://host[:port][/path]` or bare host is refused.
- Every connection is bounded (`api/HttpServer.kt`): request line and headers within 10 s in total, small bodies
  ≤ 64 KB within 10 s (`413` above), the answer taken within 15 s plus its size at 64 KB/s (the APK ≈ 3 min; a peer
  that stops reading is closed: socket timeouts bound reads only), at most 16 connections waiting for the three
  workers. Uploads (`PUT
  /api/v1/music`, `PUT /setup/music`, ≤ 25 MB; `PUT /api/v1/weather/<id>` and
  `PUT /setup/weather/<id>`, ≤ 10 MB, `413` above) are authorized from their headers before
  the body is read (`401` otherwise, `403` "disabled" while REST is off), then streamed to a file; `Expect:
  100-continue` is answered. The music file must be audio by its first bytes (MP4/M4A, MP3, Ogg, FLAC, WAV; `400` „Not
  an audio file …“ otherwise).

**Pairing** (one token per client, revocable on the TV under Einstellungen → Dienste & Zugänge; stored only as SHA-256).
The TV shows a request at once only while Navi is in front; over another app or the player it waits until Navi is
opened next (within the request's 120 s). At most three open requests, one per address every 5 s, six per 10 minutes
in all (`429`).

```sh
B=https://navi.example.com
curl -s -X POST $B/api/v1/pair -H 'Content-Type: application/json' -d '{"name":"Home Assistant"}'
# → {"id":"…","code":"4821","expiresIn":120}; the TV shows "„Home Assistant“ möchte Navi steuern" with the code
curl -s $B/api/v1/pair/<id>      # poll: pending → once {"status":"approved","token":"…","tlsSha256":"…"}
```

**Provisioning without the TV prompt** (adb = owner): the admin receiver issues a client token and returns it as
the broadcast's result data, so it can be piped straight into a secret store without being shown:

```sh
(umask 077; adb shell am broadcast -a ch.pburkhalter.navitv.ADMIN -n ch.pburkhalter.navitv/.api.AdminReceiver \
  --es client "My agent" | sed -n 's/.*data="\([A-Za-z0-9_-]*\)".*/\1/p' > navi_agent_token)   # never on screen
```

The admin token (`--es secret api --es value …`, kept as its hash) and config patches (`--es config '<json>'`) work as
before.
**Plugin secrets out, for another Navi** (adb = owner): `--es export "homeassistant.token,psn.npsso,…"` returns the named
plugin secrets (never `api`; unknown or empty names left out) as one JSON object in the result data;
`tools/copy_secrets.py` hands them to a Tizen TV's developer route `/plugin/<id>` (with this Mac's developer token,
header `X-Navi-Dev-Token` from `~/.config/navi-tizen/dev_token`; plain HTTP, home LAN only) without printing them. Spotify is
never copied: it rotates its refresh token, so two devices sharing one would sign each other out.
`AdminReceiver` requires the `DUMP` permission, which only adb shell and the system hold.

**Clients with the admin token** (no TV prompt; listed and revocable on the TV like a paired client; at most 50):

```sh
curl -s -X POST $B/api/v1/clients -H "Authorization: Bearer $ADMIN" -d '{"name":"Home Assistant"}'
# → {"ok":true,"id":"QG1QQdol4gkr","name":"Home Assistant","token":"…"}   (the token is shown this once)
curl -s $B/api/v1/clients -H "Authorization: Bearer $ADMIN"            # → {"clients":[{"id","name","created"}]}
curl -s -X DELETE $B/api/v1/clients/QG1QQdol4gkr -H "Authorization: Bearer $ADMIN"   # 404 when unknown
```

`name`: 1–40 characters without control characters.

## Switching the API off

Einstellungen → Dienste & Zugänge → Steuerung von aussen has two switches, config `api.rest` and
`api.mcp` (default `true`), applied from the next request on (`api/ApiSwitch.kt`):

| Off | What stops | Answer |
|---|---|---|
| „REST-API“ (`api.rest`) | every `/api/…` route except health: Home Assistant's Navi commands, other frontends' data, scripts; pairing (`/api/v1/pair…`), the tools' REST twins (`/api/v1/tools/<name>`), the image proxy, uploads, `/api/v1/config` | `403 {"ok":false,"error":"<text>","code":"disabled"}` |
| „MCP für KI-Agenten“ (`api.mcp`) | `/mcp` | each request in the POST (one or a batch): a JSON-RPC error with its id, HTTP `200`: `{"jsonrpc":"2.0","id":1,"error":{"code":-32003,"message":"<text>","data":{"code":"disabled"}}}`; a POST with no request in it (notifications only, no JSON-RPC): `403` with the same error and `"id":null`; `GET /mcp`: the REST answer |

- The switch is checked before any token, so every caller gets the same answer, the admin token included: a
  switched-off API is never switched back on through itself. `api.*` is a protected key (`PATCH /api/v1/config`
  answers `403` for it while REST is on; MCP has no config tool). The way back: the TV, or adb
  (`--es config '{"api":{"rest":true}}'`, `AdminReceiver`).
- `code` (REST) and `error.data.code` (MCP) are stable for clients; the text is in the box's UI language, for the
  person who wonders why a command stopped („Die REST-API ist in Navi ausgeschaltet (Einstellungen → Dienste & Zugänge
  → Steuerung von aussen).“).
- Why MCP answers with a JSON-RPC error and HTTP `200`: every MCP client takes it as the answer to its `initialize` or
  `tools/call` and shows the message; an HTTP error status leaves some client libraries waiting for an answer that
  never comes. The Streamable HTTP transport's own rule (an HTTP error, optionally with an id-less JSON-RPC error) is
  kept for POSTs without a request.
- Always on, whatever the switches say: `GET /api/v1/health` (it says which part is on, so a client tells "switched
  off" from "offline"), the phone setup page `/setup` (PIN; needed to set Navi up), the plugins' login callbacks
  (`/callback/<plugin>`, part of the phone setup), the HTTPS server itself and `AdminReceiver` (adb).
- The tools' REST twins follow REST, not MCP: with MCP off and REST on, `POST /api/v1/tools/<name>` still runs.
- Paired client tokens stay while a part is off; they work again as soon as it is switched on.
- `api.enabled` (adb only, read when the API service starts) is the whole server: `false` means no port at all, not
  even the phone page. The switches above leave the server running.

```sh
curl -s $B/api/v1/health          # → {"ok":true,"version":"…","rest":false,"mcp":true,"tls":true,"tlsSha256":"…"}
curl -s $B/api/v1/state -H "Authorization: Bearer $T"
# → 403 {"ok":false,"error":"Die REST-API ist in Navi ausgeschaltet (…).","code":"disabled"}
```

## REST v1

| Method | Path | Body | Does |
|---|---|---|---|
| GET | `/api/v1/health` | – | `{"ok":true,"version":…,"rest":true,"mcp":true,"tls":…,"tlsSha256":…}`, open and always on (`rest`/`mcp`: the switches, see Switching the API off) |
| GET | `/api/v1/state` | – | Navi in front (`visible`), visible page (`screen`, e.g. `watch`), the focused item (`focused`), `player` (short, see Player), `tv` (as `/tv/state`, at most 5 s old), `version`, plugin status (`plugins`) |
| GET | `/api/v1/apps` | – | installed apps (`package`, `label`): the Apps page's first in its order (`page: true`), then its hidden ones (`hidden: true`), then the other launchable ones (`page: false`) |
| POST | `/api/v1/launch` | `{"app":"Netflix"}` | starts an app (name, part of a name, or package, the Apps page's names first: „Live-TV“ resumes live TV in the operator's app; `package` is taken for `app` too; empty: `400`); Navi records it for the Apps page („Zuletzt geöffnet“) |
| POST | `/api/v1/omni` | `{"kind":"music","query":"Self Control"}` | shows a title in the foreground, `play:true` opens its player |
| POST | `/api/v1/navigate` | `{"screen":"series","view":"poster"}` | Navi to the front on a destination, a view, an item's details, a settings category, Back or Start (see Navigation) |
| POST | `/api/v1/keys` | `{"keys":["down","ok"]}` | presses the remote's keys in Navi (its pages or its player) while Navi is in front (see Keys) |
| POST | `/api/v1/play` | `{"continue":true}` | plays from the media library in Navi's player (see Playback) |
| GET | `/api/v1/library?kind=&query=&genre=&unplayed=&resumable=&sort=&reversed=&year=&limit=` | – | searches and lists the media library: `{total, items}` (see Library) |
| GET | `/api/v1/library/genres?kind=` | – | the library's genres `{genres: [{id, name}]}` (see Library) |
| GET | `/api/v1/library/continue?limit=` | – | the „Weiterschauen“ list (see Library) |
| GET | `/api/v1/library/item/<itemId>` | – | an item's details; a series with its seasons and next-up episode (see Library) |
| POST | `/api/v1/library/item/<itemId>/played` | `{"played": true}` | marks it watched or not (a season or series: all its episodes) (see Library) |
| POST | `/api/v1/library/item/<itemId>/favorite` | `{"favorite": true}` | puts it on the list („Merken“) or takes it off (see Library) |
| GET | `/api/v1/player` | – | what the player plays: position, tracks, speed, quality, picture (see Player); `{"active":false}` without one |
| POST | `/api/v1/player` | `{"action":"pause"}` | controls the player: pause … next episode, seek, tracks, speed, quality, picture (see Player); `409` without one |
| POST | `/api/v1/tv/power` | `{"on":true}` | the TV on (its local API, else HDMI-CEC) or to standby (see TV) |
| POST | `/api/v1/tv/volume` | `{"level":20}`, `{"step":+2}`, `{"mute":true}` | the TV's volume (see TV) |
| GET | `/api/v1/tv/state` | – | `{"power","input","volume","muted"}` as the TV tells (null = unknown; see TV) |
| POST | `/api/v1/tv/source` | `{"target":"ps5"}` | TV input via Samsung IP Control: `box` (also `tv-box`, `tvbox`, `kabelbox`, `wingo`, `navi`, `live`, `livetv`), a source's id, name or short name, else a part of its name (3 letters or more), `HDMI1`…`HDMI4`, `TV`; anything else `400` with the possible ones |
| POST | `/api/v1/tv/keys` | `{"keys":["KEY_VOLUP"]}` | Samsung remote keys: 1–20 of `KEY_…` or `WAIT:<ms>` (pauses), else `400` (the Tizen app's rule) |
| GET / POST | `/api/v1/clients` | – / `{"name":"Home Assistant"}` | admin token only: the paired clients / a new client token without the TV prompt (see Authentication) |
| DELETE | `/api/v1/clients/<id>` | – | admin token only: removes a client (its token stops working at once) |
| GET | `/api/v1/requests` | – | the active profile's requests and reported problems at the request service (H2, Seerr): `{requests, issues}` (see Requests) |
| POST | `/api/v1/requests` | `{"query":"Dune"}`, `{"tmdbId":1399,"kind":"series","seasons":[3]}` | requests a title the library lacks (see Requests) |
| GET / DELETE | `/api/v1/notifications` | `?profile=<id>` (optional) | the bell's list of a profile (the active one by default): problems of configured services and requested titles now in the library; `DELETE` clears its titles (see Notifications) |
| GET | `/api/v1/profiles` | – | the profiles (I1): `id`, `name` (the library's user name), `displayName` (the person's name in Navi), `active`, `pin`, `guest`; `ask` (Navi asks after switching on) |
| POST | `/api/v1/profiles/active` | `{"id":"…"}` | makes a profile active (admin token only: it passes the PIN; `403` else, `404` unknown) |
| POST | `/api/v1/fairy/say` | `{"text":"Die Wäsche ist fertig","seconds":8}` | fairy speech bubble (text ≤ 200 characters, `seconds` 1–60, default 6, else `400`); over other apps as an overlay |
| POST | `/api/v1/home/scene` | `{"name":"Moodlight"}` | runs a configured Zuhause scene (by label or entity) |
| GET | `/api/v1/home` | – | `{ready, weather, favorites, scenes}`: Start's weather (`{entity, label, display, value, active, available, canActivate}` or null) and the favourites with their state, the scenes `{label, icon}` (for other frontends and agents; `tiles` is gone since 2026-11-28) |
| POST | `/api/v1/home/activate` | `{"entity":"light.x"}` | switches an entity like OK on its control: any entity the home plugin can switch (Home Assistant: light, switch, input_boolean, fan, cover, media_player, climate, group, script, scene, button), not only the favourites — an API client controls the whole home |
| GET | `/api/v1/music` | – | now playing, shelves, devices (of the service that plays, else the first ready one) |
| GET | `/api/v1/music/devices` | – | Connect devices only |
| POST | `/api/v1/music/play` | `{"uri":…,"context":…,"device":…,"service":…}` | plays an item on a device (`service`: a music plugin's id; default the one that plays, else the first ready) |
| POST | `/api/v1/music/control` / `transfer` | `{"action":"pause","service":…}` / `{"device":…,"service":…}` | controls playback (`action`: toggle, play, pause, next, previous; anything else 400) / moves it to a device; `service` as for play |
| GET | `/api/v1/music/speakers` | – | the home's speakers (owner 2026-11-29; Home Assistant: the Sonos players and the home's groups of them): `{speakers:[{id, name, group, members (a group), available, playing, title, artist, album, volume, grouped}]}` (states as the pages know them, else asked once; a group plays when any member plays, its track is that member's and its `volume` its quietest member's) |
| POST | `/api/v1/music/speakers` | `{"speaker":"media_player.x","action":"send"}` | `action`: `send` (what plays now in Navi's music — its album or playlist, else the track; or `uri` — plays there through the home, and the service's own playback pauses), `play`, `pause`, `toggle`, `next`, `previous`, `volume` (+ `volume` 0–100; on a group every member gets the value), `group` (+ `members`: speaker ids that join it), `ungroup`; `400` for anything else, `404` an unknown speaker |
| GET | `/api/v1/games/recent?source=ps5` | – | recently played on that source (the pages' data: the accounts are asked at most every 5 min) |
| GET | `/api/v1/tv/guide?from=<epoch ms>&hours=<1..6>` | – | live TV programme guide (see below); defaults: now, 3 h |
| GET | `/api/v1/image?url=https://…&w=200&h=200[&fit=1][&format=png]` | – | a public https picture for other frontends on weak hardware (the Tizen app no longer asks the box), cached on the box: default cropped to exactly w×h (16..1280) as JPEG (covers); `fit=1` scaled to fit inside w×h, never enlarged, no crop; `format=png` PNG with transparency (logos). See below |
| GET | `/api/v1/weather` | – | Start's weather pictures: `{"ok":true,"ids":[…16 ids…],"own":[ids with an own picture]}` (see Weather pictures) |
| PUT | `/api/v1/weather/<id>` | JPEG/PNG bytes (≤ 10 MB) | an own picture for one id; `400` for an unknown id, a body that is no JPEG/PNG (by its first bytes) or one larger than 8000 px on a side; a picture larger than 960 × 540 is stored as the phone page sends it (scaled to cover, centred, a JPEG) |
| DELETE | `/api/v1/weather` / `/api/v1/weather/<id>` | – | every own picture / one: the default ones again (`400` for an unknown id) |
| GET | `/api/v1/config` | – | the whole config (no secrets) |
| PATCH | `/api/v1/config` | JSON patch | deep merge; `null` removes a key (see Config below); a `home.scenes[i]` the home plugin does not run as a scene is `400` |
| PUT | `/api/v1/secrets/<name>` | value | admin token only: `api`, `guests.wifi` (the guests' Wi-Fi password, Musik → Gäste; its name is config `guests.ssid`) or a plugin secret such as `jellyfin.token`, `homeassistant.token` |
| POST | `/api/v1/tools/<name>` | arguments | runs any MCP tool (also plugin tools) |

### Omni (`POST /api/v1/omni`, MCP `navi_omni`)

Provide a `query` with `kind` set to `movie`, `series` or `music`, or provide a known video library `itemId`.
The title opens on its own foreground page. Back returns to the previous Navi screen. With `play:true`, the relevant
player opens and starts playback. `navi_open_screen` also accepts `{"screen":"omni","itemId":"…"}` for a known video.

### Navigation (`POST /api/v1/navigate`)

`screen` is a destination of the navigation model (docs/navigation.md): the pages `start`, `watch`, `music`, `play`,
`home`, `apps`, `settings` and Ansehen's sections `for_you`, `live`, `movies`, `series`, `requests` (`apps` was Ansehen's
section until 2026-12-04 and is the Apps page now: the same key, so old callers keep working). A section opens Ansehen at that
section; `for_you` opens it at its first one (Für dich is the first tab of Filme and Serien), `watch` as it was left. A
destination that does not exist on this box (`live` without a ready live TV plugin, `movies`/`series` without a media
library, `requests` without a ready request service (Seerr), anything listed in `ui.navHide` or Ansehen with all of its sections hidden; Start and Einstellungen cannot be
hidden) answers `400`. The subpages `phone` and `setup:<plugin>` are not destinations; they open with a Back
chip. The same keys work for the Menu key mapping (`keys.map`, action `navi:<key>`, e.g.
`{"code":3,"short":"navi:for_you","long":"live"}` opens Für dich instead of Start).

Besides `screen` (default `start`), one of:

| Body | Does |
|---|---|
| `{"screen":"movies"\|"series","view":"poster"\|"wide"\|"list"\|"compact"}` | stores the look as that library's `watch.views.<library>.view` (like its Darstellung panel) and opens its „Alle“ overview in it |
| `{"screen":"home","view":"overview"\|"all"}` | Zuhause: Übersicht or Alle Geräte |
| `{"screen":"settings","category":"…"}` | Einstellungen at a category: `general`, `look`, `sounds`, `watch`, `music`, `sources`, `home`, `services`, `system` |
| `{"itemId":"…"}` | the item's details page: Filmdetails for a movie, the episodes of a series (an episode: its series' episodes); `404` for an unknown item |
| `{"back":true}` | one step back, like the remote's Back (also in the player); `409` while Navi is not in front |
| `{"home":true}` | Start with nothing selected, like the Menu key (ends the player; also leaves the setup wizard, which keeps the remote's Menu key for its key test, as `{"screen":"start"}` does) |

A view for another screen, a category without `screen: settings`, or `back`/`home`/`itemId` together with anything
else is `400`.

```sh
curl -s -X POST $B/api/v1/navigate -H "Authorization: Bearer $T" -d '{"screen":"series"}'
curl -s -X POST $B/api/v1/navigate -H "Authorization: Bearer $T" -d '{"screen":"series","view":"poster"}'
curl -s -X POST $B/api/v1/navigate -H "Authorization: Bearer $T" -d '{"itemId":"0f3c…"}'
curl -s -X POST $B/api/v1/navigate -H "Authorization: Bearer $T" -d '{"home":true}'
curl -s -X PATCH $B/api/v1/config -H "Authorization: Bearer $T" -d '{"ui":{"startStyle":"cards"}}'   # or "design"
curl -s -X PATCH $B/api/v1/config -H "Authorization: Bearer $T" \
  -d '{"watch":{"views":{"series":{"view":"compact","size":"small","sort":"name","reverse":false,"filters":["unplayed"],"genre":null,"year":0}}}}'
```

Start's entries (config `start`) are shown as live cards (`ui.startStyle` = `cards`, the default) or as the design's
art cards (`design`; any other value reads as it, docs/design.md → Start). Applies at once (Einstellungen: Allgemein →
Bedienung → Startseite; the entries: „Karten auf der Startseite“).

`watch.views.<library>` (`movies`, `series`) is how the overview grids (Alle, a genre's titles, Liste) show that
library, as its „Darstellung“ panel sets it (docs/design.md → Overview views): `view` = `wide` | `poster` (default) |
`list` | `compact`, `size` = `large` | `medium` (default) | `small`, `sort` = `name` (default) | `added` | `released` |
`rating` | `played` with `reverse` (the other way round: Z–A, the oldest first …), `filters` (any of `unplayed`,
`favorites`, `resumable`), `genre` (`{"id","name"}`), `year`, `genres` = `"row"` (Fokus: the genres as a row of
tabs under the header instead of the panel's „Genre“ row; absent = in the panel) and `letters` = `"off"` (Fokus: no A–Z
bar beside a grid sorted by name; absent = `"right"`). Unknown values read as the default; a page reads it
when it opens (a patch shows the next time). `ui.coverSize` is gone (2026-11-24): the size is the panel's, per library.

### Playback (`POST /api/v1/play`)

Plays in Navi's own player (docs/design.md → The player); when Android ended Navi's activity meanwhile (the box is
`low_ram`), Navi starts and plays from there, with the same start and track wishes. The library's app when it cannot
stream to Navi or config `watch.player` is `external` (then `GET /player` stays inactive). An id the library refuses
(not one of its own) is `404` like an unknown one. Exactly one of:

| Body | Plays |
|---|---|
| `{"query":"Dune"}` | the library search's first hit |
| `{"itemId":"…"}` | that item |
| `{"continue":true}` | the first „Weiterschauen“ item |
| `{"series":"Slow Horses","next":true}` | that series' next-up episode (the resumed one or the next unwatched; `next` may be left out) |

A series found by `query` or `itemId` plays its next-up episode. Every play **resumes at the saved position without the
resume question** (nobody may be at the TV to answer it); `"fromStart":true` starts at the beginning. Optional
`"audio"`: a track index or a language code (`de`, `en`, `deu` …) and `"subtitle"`: an index, a code or `"off"` choose
the tracks where the item has them (else the person's defaults of Einstellungen → Ansehen apply); `"autoPlay":false`
opens the item's details in the library's app instead (as before).

Answers `{"ok":true,"title":"Slow Horses S2E3 · …","itemId":"…","message":"Playing '…'."}`. Nothing that matches is
`404` with a message **in the box's UI language** (a voice assistant may say it as it is), e.g. „Es gibt nichts zum
Weiterschauen.“, „Keine Serie „X“ gefunden.“, „Von „X“ gibt es keine nächste Folge.“, „Nichts gefunden für „X“.“,
„Diesen Titel gibt es in der Mediathek nicht.“; no library set up is `409`.

```sh
curl -s -X POST $B/api/v1/play -H "Authorization: Bearer $T" -d '{"continue":true}'
curl -s -X POST $B/api/v1/play -H "Authorization: Bearer $T" -d '{"series":"Slow Horses","next":true,"audio":"de","subtitle":"off"}'
curl -s -X POST $B/api/v1/play -H "Authorization: Bearer $T" -d '{"query":"Dune","fromStart":true}'
```

### Library (`GET /api/v1/library…`)

Read only but for `played` and `favorite` (nothing changes on the TV), for a language model that chooses before anything plays — the voice wishes „Spiel
was Lustiges, das wir noch nicht gesehen haben“, „Mach weiter mit der Serie von gestern“, „Gibt es neue Folgen von …?“.
The answers come through `content/MediaRepo` like the pages' (the same 5-minute cache, the demo library with
`ui.demo`); `itemId` is what `/play` (`{"itemId":…}`) and `/navigate` (the details page) take. Arguments are query
parameters (MCP: the same names as arguments), checked by `api/ApiArgs`; an empty one (`genre=`) counts as not given,
an unknown one is `400`. `409` while no library is set up, `502` when it does not answer.

`GET /api/v1/library` — every parameter optional:

| Parameter | Values |
|---|---|
| `kind` | `movie` \| `series`; left out = movies and series together |
| `query` | words of the title (the server's own search, Jellyfin `searchTerm`) |
| `genre` | a genre's `id` or its name, any case, umlauts as they come (`Komödie`, `komoedie`, `komodie`); Navi finds it in the genre list (without `kind`: of both); an unknown one is `404` in the box's UI language: `{"ok":false,"error":"Genre „Western“ nicht gefunden."}` |
| `unplayed` | `true`: only what was not watched (a series: with episodes not watched) |
| `resumable` | `true`: started and not finished (a series: being watched, i.e. it has a next episode); needs `kind` |
| `sort` | `name` (A–Z, default), `added` (newest in the library first), `released` (newest first), `rating` (best first), `played` (the last watched first: Jellyfin `DatePlayed`, for series `SeriesDatePlayed`; needs `kind`) |
| `reversed` | `true`: the sort the other way round |
| `year` | released in that year (1870–2100) |
| `limit` | 1–30, default 10 (no paging: `total` says how many match) |

```json
{"total": 24, "items": [
  {"itemId": "…", "kind": "series", "title": "Aurora", "year": 2025, "genres": ["Drama", "Abenteuer"], "rating": 7.1,
   "ageRating": "CH-12", "runtimeMinutes": null, "overview": "≤ 200 characters, cut after a word …", "played": false,
   "favorite": false, "progressPercent": 53, "remainingMinutes": null, "unplayedEpisodes": 7,
   "lastPlayed": "2026-11-24T15:25:19+01:00"}
]}
```

`kind` `movie` | `series` (`episode` only where an item is one); unknown values are `null`. `rating` 0–10 (one
decimal), `ageRating` as the library has it („CH-12“, „FSK-16“, „TV-MA“; the pages write an age as „ab 12“),
`favorite` on the household's list („Merken“), `progressPercent` how far it is watched (a series: its episodes; `null` =
not started; the spec's „played percentage“), `remainingMinutes` what is left of a started movie or episode,
`unplayedEpisodes` a series' episodes not watched yet (`null` for a movie), `lastPlayed` ISO 8601 in the box's time
zone, to the second (`null` = never). Jellyfin keeps no last played date on a series itself: Navi takes its episodes' latest from the 200
episodes played last (one request more, only for this API; a series not among them has `null`).

`GET /api/v1/library/genres?kind=` → `{"genres":[{"id":"…","name":"Komödie"}]}`, the names as the server has them
(German); without `kind` the genres of movies and series together, each name once.

`GET /api/v1/library/continue?limit=` (1–30, default 10) → the „Weiterschauen“ list, the last watched first (what
`/play` `{"continue":true}` starts is the first):

```json
[{"itemId": "…", "kind": "episode", "title": "Die verlorene Stadt", "series": "Aurora", "season": 2, "episode": 4,
  "progressPercent": 42, "lastPlayed": "2026-11-24T15:25:19+01:00"}]
```

`title` is an episode's own title; a movie has `series`, `season`, `episode` `null`.

`GET /api/v1/library/item/<itemId>` → the same facts as a list item with the whole `overview` (no `lastPlayed`), and
for a series its seasons, `status` (`continuing` | `ended`), `endYear` (an ended series' last year), the next-up episode
(the one `/play` plays for it) and `upcoming` (its next episode not aired yet, with its `date`, when the library knows
one); `null` for the others. Every item also names `cast` (up to 10: `personId`, `name`, `role` or null, `kind`:
`actor`, `director`, `writer`, `producer`, `guest_star`, `other`), its `collection` (`{id, name, part, of}`, null when
none), `extras` (how many) and `trailer` (`local`, `web` or null). `404` in the box's UI language for an unknown item
(„Diesen Titel gibt es in der Mediathek nicht.“).

```json
{"itemId": "…", "kind": "series", "title": "Aurora", "year": 2023, "genres": ["Drama"], "rating": 7.1,
 "ageRating": "CH-12", "runtimeMinutes": null, "overview": "…", "played": false, "favorite": false,
 "progressPercent": 53, "remainingMinutes": null, "unplayedEpisodes": 7,
 "seasons": [{"id": "…", "number": 2, "episodeCount": 5, "unplayed": 2, "played": false}],
 "status": "continuing", "endYear": null,
 "nextUp": {"itemId": "…", "season": 2, "episode": 4, "title": "Die verlorene Stadt"},
 "upcoming": {"itemId": "…", "season": 4, "episode": 1, "title": "Neue Ufer", "date": "2027-01-14T00:00:00+01:00"},
 "cast": [{"personId": "…", "name": "Lena Varga", "role": "Mara Venn", "kind": "actor"}],
 "collection": null, "extras": 0, "trailer": "web"}
```

`episodeCount` without missing episodes, `unplayed` those not watched, `played` all of them watched (all three `null`
when the library does not know).

**Marking** (owner 2026-11-29, Ansehen phase 1; the pages' „Als gesehen markieren“ and „Merken“, on the media server):
`POST /api/v1/library/item/<itemId>/played` with `{"played": true|false}` marks a movie, an episode, a season (its id
from the details' `seasons`) or a whole series with all its episodes; `POST /api/v1/library/item/<itemId>/favorite`
with `{"favorite": true|false}` puts a movie or series on the list or takes it off. Both answer
`{"ok": true, "itemId": "…", "title": "…", "played"|"favorite": …}`; the item id only in the path (a body with
`itemId` is `400`), the state is required (`400` without it), `404` for an unknown item. The pages show it at their
next look (the repository's answers about it are dropped).

```sh
curl -s "$B/api/v1/library?genre=Komödie&unplayed=true&limit=5" -H "Authorization: Bearer $T"
curl -s "$B/api/v1/library?kind=series&sort=played&limit=3" -H "Authorization: Bearer $T"
curl -s "$B/api/v1/library?kind=series&query=Aurora" -H "Authorization: Bearer $T"
curl -s "$B/api/v1/library/item/0f3c…" -H "Authorization: Bearer $T"
curl -s -X POST "$B/api/v1/library/item/0f3c…/played" -H "Authorization: Bearer $T" -d '{"played":true}'
```

### Requests (`GET` / `POST /api/v1/requests`)

Owner 2026-11-29 (Ansehen phase 4, H2): films and series the library lacks, through the request service (the `seerr`
plugin; with `ui.demo` the demo's), as the **active profile** (each profile has its own Seerr login). Without a ready
service both answer `409` (`api.requests.unavailable`, in the box's UI language).

`GET /api/v1/requests` answers the person's requests and reported problems, the newest first:

```json
{"requests": [{"id": 1, "title": {"kind": "series", "tmdbId": 1399, "title": "Nordstern", "year": 2023,
   "status": "processing", "progressPercent": 62, "itemId": null}, "seasons": [2], "is4k": false, "state": "approved",
   "running": true, "progressPercent": 62, "minutesLeft": 14, "requestedAt": "2026-11-24T13:35:11+01:00",
   "availableAt": null}],
 "issues": [{"id": 3, "title": {"kind": "series", "tmdbId": 20000, "title": "Aurora", "year": 2023, "status": "available",
   "progressPercent": null, "itemId": "…"}, "kind": "audio", "season": 2, "episode": 4, "open": true,
   "createdAt": "2026-11-29T13:28:00+01:00"}]}
```

A title's `status`: `available`, `partial` (some seasons), `requested`, `processing` (approved, downloading or being
searched), `blocked`, `unknown` (nobody asked for it); `itemId` is the library's item when it has the title (play or
show it with the library's tools). A request's `state`: `pending`, `approved`, `declined`, `failed`, `completed`;
`running` is what Meine Anfragen counts as „Laufend“; `progressPercent` and `minutesLeft` only while it downloads.

`POST /api/v1/requests` asks for a title: `query` (its name: the service's best hit, a title of exactly that name first;
`kind` narrows it) or `tmdbId` with `kind` (`movie` or `series`); a series' `seasons` (numbers; left out: every missing
season), `is4k` (only when the server offers it). It answers `{"ok": true, "message": "„Dune“ ist angefragt.", "title":
{…}}`; `404` when nothing is found, `409` when the service says no (in the library already, requested already, nothing
left to request, not allowed for the account) — the messages in the box's UI language, as `/play`'s, since a voice
assistant says them. Arguments are checked in `ApiArgs.request` (`400`: neither or both of `query` and `tmdbId`,
`tmdbId` without `kind`, `seasons` for a film or out of 1–999, unknown keys).

```sh
curl -s "$B/api/v1/requests" -H "Authorization: Bearer $T"
curl -s -X POST "$B/api/v1/requests" -H "Authorization: Bearer $T" -d '{"query":"Dune","kind":"movie"}'
curl -s -X POST "$B/api/v1/requests" -H "Authorization: Bearer $T" -d '{"tmdbId":1399,"kind":"series","seasons":[3,4]}'
```

### Notifications (`GET` / `DELETE /api/v1/notifications`, MCP `navi_notifications`)

Owner 2026-12-04 (the bell, `docs/design/benachrichtigungen/`): per Navi profile (the library account; `?profile=` names
another, `_` is the bell without any profile), what the TV's bell lists. Only two kinds: **problems** of configured,
used services (`unreachable`: the media library, Home Assistant or the request service gives no answer at all;
`login`: a login ran out, e.g. Spotify's; `disconnected`: the remote access is on and signed in but not connected) —
box-wide, they go by themselves once the service is back — and **titles that became available** after a request
(Seerr; requests are approved by the server, so nothing else of them is told). The answer is what Navi last polled
while it was in front (at the start, after a profile switch, when the bell opens, every 5 minutes unless idle); the API
never polls by itself.

```json
{"profile": "…", "unread": 1, "filter": "mine", "seesAll": true,
 "problems": [{"id": "homeassistant", "kind": "unreachable", "service": "Home Assistant", "area": "Zuhause",
   "text": "Home Assistant nicht erreichbar", "since": "2026-12-04T19:52:00+01:00", "action": "retry"}],
 "available": [{"requestId": 42, "kind": "series", "tmdbId": 20000, "title": "Hochland", "seasons": [2],
   "text": "Hochland · Staffel 2 ist verfügbar.", "itemId": "…", "requestedBy": null, "mine": true,
   "at": "2026-12-04T20:02:00+01:00", "read": false}]}
```

A newer Navi (the sideload build's self-update, docs/install.md → Updates) adds `"update": {"version": "1.53", "text":
"Navi 1.53 ist verfügbar"}` (counted in `unread` until the list was opened after it was found); the TV's list shows it
first with „Jetzt aktualisieren“.

`unread` is the bell's mark (the profile's own unread titles and problems since the list was last opened; other
people's titles count only while the filter is `all` and `seesAll`). `seesAll`: the request login may see everyone's requests (Seerr: admin, „Manage
requests“ or „View requests“), so the TV offers „Meine · Alle“ (`filter`); `available` always lists every kept title
with `mine` and `requestedBy` (the Navi profile's name for that account, else Seerr's; null for one's own). `text` is
in the box's UI language (a voice assistant says it); `itemId` opens the title with the library's tools. Titles are
kept 30 days. `DELETE` (MCP `action: "clear"`) removes the profile's titles (`{"ok": true, "cleared": 2, …}` with the
list after it; they never come back), problems stay. Arguments in `ApiArgs.notifications` (`400`: a malformed profile,
unknown keys, MCP `action` other than `list`/`clear`). The file is `files/notifications.json` on the box.

```sh
curl -s "$B/api/v1/notifications" -H "Authorization: Bearer $T"
curl -s -X DELETE "$B/api/v1/notifications?profile=<id>" -H "Authorization: Bearer $T"
```

### Player (`GET` / `POST /api/v1/player`)

`GET` (`player/PlayerRemote.kt`; `{"active":false}` while no player plays):

```json
{
  "active": true, "state": "playing", "itemId": "…", "title": "Ferne Sterne",
  "series": "Nordlicht", "season": 1, "episode": 2,
  "positionMs": 1245000, "durationMs": 3180000, "paused": false, "method": "direct",
  "audio": {"current": 1, "tracks": [{"index": 1, "language": "de", "label": "Deutsch · E-AC3 · 5.1"},
                                    {"index": 2, "language": "en", "label": "Englisch · AAC · Stereo"}]},
  "subtitle": {"current": null, "tracks": [{"index": 3, "language": "de", "label": "Deutsch · Extern"}]},
  "speed": 1, "quality": "auto", "fit": "fit"
}
```

`state`: `loading` (a stream is on its way), `asking` (the resume question of a play from the pages), `playing` (also
while paused: see `paused`), `error`. `series`/`season`/`episode` are null for a movie; `method`: `direct`, `remux`,
`transcode`; a track's `index` is the library's (what `audio`/`subtitle` take), `language` ISO 639-1 where known,
`label` in the box's UI language; `subtitle.current` null = off; `quality`: `original`, `auto` or the limit in Mbit/s;
`fit`: `fit`, `fill`, `stretch`. `GET /state` carries `player` short: `active`, `state`, `itemId`, `title`, `positionMs`,
`durationMs`, `paused`.

`POST` takes exactly one of (each does what the remote or the player menu does, the chrome shows it; like a key it
tells „Schaust du noch?“ that someone is there):

| Body | Does |
|---|---|
| `{"action":"pause"\|"resume"\|"toggle"}` | pause / play (`409` while it loads or asks where to resume) |
| `{"action":"stop"}` | ends playback (the position is reported; Navi shows the page it came from) |
| `{"action":"next"\|"previous"}` | the next episode (`409` without one) / the episode before (in its season, else the season before; `409` for a movie, nothing happens at the very first episode) |
| `{"action":"forward"\|"back","seconds":N}` | seeks by N seconds (1–3600; default 30 forward, 10 back) |
| `{"seekMs":N}` / `{"seekPercent":P}` | seeks to a position (kept a second before the end) / to P % (0–100) |
| `{"audio":1}` / `{"audio":"de"}` | an audio track by index or language (a server stream asks the server for a new one); `404` when there is none |
| `{"subtitle":3}` / `{"subtitle":"de"}` / `{"subtitle":"off"}` | subtitles by index or language (a full text track before forced and picture ones), or off |
| `{"speed":1.5}` | 0.5, 0.75, 1, 1.25, 1.5 or 2 (`409` when the platform refuses it: sound passed through plays only at 1×) |
| `{"quality":"original"\|"auto"\|N}` | the bit rate limit, N in Mbit/s: 40, 20, 10, 6, 4, 2 (a new stream from here) |
| `{"fit":"fit"\|"fill"\|"stretch"}` | how the picture fills the screen |

A track change or another quality is refused with `409` while the previous one is still on its way. A pick of a track
in a series is remembered for its other episodes like one made in the menu (Einstellungen → „Auswahl pro Serie merken“).

```sh
curl -s $B/api/v1/player -H "Authorization: Bearer $T"
curl -s -X POST $B/api/v1/player -H "Authorization: Bearer $T" -d '{"action":"forward","seconds":60}'
curl -s -X POST $B/api/v1/player -H "Authorization: Bearer $T" -d '{"subtitle":"de"}'
```

### Keys (`POST /api/v1/keys`)

`{"keys":["up","down","left","right","ok","back","menu","play_pause"]}` (1–16 keys; also `play`, `pause`, `stop`,
`next`, `previous`, `rewind`, `fast_forward`, `info`, `captions`; `{"key":"ok"}` for one). Each key is pressed and
released in Navi's window that has the focus — its pages or its player — 200 ms apart, exactly like the remote
(`Instrumentation.sendKeySync`: the system delivers it only to Navi's own windows, never to another app). `menu` is
Navi's Start like the Menu key (that key itself belongs to the system; like `navigate` home it also leaves the setup
wizard); the next keys wait until Start is in front.
`409` while Navi is not in front (another app has the screen or the focus); the keys before it were pressed.

### TV (`POST /api/v1/tv/power`, `POST /api/v1/tv/volume`, `GET /api/v1/tv/state`)

Through the TV plugin chosen in the wizard (`tv.plugin`, today Samsung's IP Control; `system/TvControl.kt`):

| Call | Does |
|---|---|
| `POST /tv/power {"on":true}` | IP Control `powerControl powerOn`; when that fails (the TV's network sleeps in standby) HDMI-CEC One Touch Play from the box wakes it (and shows the box) |
| `POST /tv/power {"on":false}` | IP Control `powerOff` (the remote's KEY_POWER where the TV lacks it). Only the TV, unless config `tv.powerOffBox` is `true`: then the box goes to standby too (`input keyevent KEYCODE_SLEEP` through the box shell; with HDMI-CEC that also tells the TV) |
| `POST /tv/volume {"level":20}` | volume 0–100 (`directVolumeControl`; else the volume keys from the reported volume) |
| `POST /tv/volume {"step":+2}` | 1–20 steps up or down (`"step":-3`; also as text `"+2"`) |
| `POST /tv/volume {"mute":true}` | mute on/off (`muteControl`; else KEY_MUTE when the state differs) |
| `GET /tv/state` | `{"power":true,"input":"HDMI4","volume":11,"muted":false}`, each null when unknown |

`power` is inferred: IP Control answers only while the TV is on, so a TV that cannot be reached (refused, no route,
timeout) reads as `false`; no TV paired reads all null. `409` when no TV is paired or the plugin cannot do it, `502`
when the TV refused or did not answer. `GET /tv/state` asks the TV (≈ 50 ms on; up to the 4 s connect timeout in
standby); `GET /state`'s `tv` is at most 5 s old and never waits longer than 1.5 s (else the last answer). Not yet
verified on a Q60R (2019): the IP Control methods for power, volume and mute come from the reference below
(measured on a Frame 2024); where the 2019 TV lacks one, the remote-key fallback applies.

```sh
curl -s -X POST $B/api/v1/tv/power -H "Authorization: Bearer $T" -d '{"on":true}'
curl -s -X POST $B/api/v1/tv/volume -H "Authorization: Bearer $T" -d '{"step":-2}'
curl -s $B/api/v1/tv/state -H "Authorization: Bearer $T"
```

### Config (`GET` / `PATCH /api/v1/config`)

`PATCH` deep-merges: objects merge, other values replace, `null` removes. Refused before anything changes: the
protected keys above (`403`), `version` (Navi's own; an older number would put the config aside at the next start),
a `keys.map` that is not a list of `{code, short, long, longMs, double}` with known actions, and a `start` that lists
anything but top-level pages and Filme/Serien (`watch`, `movies`, `series`, `music`, `play`, `home`, `apps`, `settings`; another
section such as `live` opens from Ansehen) (`400`). Navi writes the file shortly after the last change (coalesced, durable: a power cut leaves the old or
the new file); a file that does not parse is kept as `config.json.bad-<time>`, never overwritten.

Keys without a switch in Einstellungen (API or adb only):

| Key | Default | Does |
|---|---|---|
| `watch.library` | the first media library | plugin id of the library shown on Ansehen (`jellyfin`) |
| `watch.liveTv` | the first live TV plugin | plugin id of the live TV (`swisscomtv`) |
| `box.showOnOpen` | `true` | opening Navi (Menu key, `navigate`) puts the TV on the box (TV input API, else HDMI-CEC) |
| `tv.powerOffBox` | `false` | `POST /api/v1/tv/power {"on":false}` also sends the box to standby |
| `keys.map` | Menu: short Navi, long Live-TV, double system menu | Menu key mapping (see Navigation above) |
| `ui.demo` | off | demo data for every area whose plugin is not ready (Start's cards and the pages) |
| `home.weather`, `home.scenes[]` | none | Start's weather (an entity id; "" = the home's first weather entity; an old `home.tiles` seeds it once and goes, its other tiles becoming `home.favorites` when there are none); scenes `{label, icon, service, entity, confirm}`: `service` is the home plugin's own word for how the scene runs (Home Assistant: `script.turn_on`), `""` = the entity's natural action (what the phone page stores). The home plugin decides what may run as a scene (`HomeControl.sceneProblem`; Home Assistant: an entity of scene, script, automation, button, input_button, input_boolean, light or switch, and only its natural service — `scene/script.turn_on`, `automation.trigger`, `button.press`, `turn_on`/`turn_off`/`toggle` of the last three); `PATCH` answers `400` „home.scenes[i]: '<service>' is not a scene action for '<entity>'“, and a stored scene of another kind does not run |
| `apps.order[]`, `apps.hidden[]` | `[]`, `[]` | the Apps page's order (packages; apps not in it follow, a new one at the end) and the apps it leaves out (its „Ausblenden“, Einstellungen → Apps); one per box. A config without `apps` is seeded once from the old `watch.apps` (docs/navigation.md → Apps) |
| `home.favorites[]` | none | Zuhause's favourites: entity ids of devices and scenes in their order, at most 6 (more are ignored); set on the control pages, ordered on the edit page and the phone page (docs/design.md → Zuhause favourites) |

Keys read in several places have a typed accessor in `data/Config.kt` that owns the default and the validation
(`ui.startStyle` → `cards` when unset, `keys.enabled`, `tv.plugin`, `box.source`, `sound.*`).

### Debug tools (config `debug`)

Einstellungen → System → Entwicklung (`app/.../debug/`); all off by default, each applies at once (`strictMode`,
adb/API only: at the next process start).

| Key | Effect |
|---|---|
| `debug.perfOverlay` | Navi's performance plate, top right, once a second: frames the activity's window rendered (an idle UI shows 0 fps), janky frames (`TOTAL_DURATION > DEADLINE`) in that second and since it is on, frame time p50 / p90 / max, GPU time (mean; "–" where the driver gives none, e.g. the emulator), CPU of the process without the plate's own thread (100 % = one core), the display's refresh rate; every 5 s PSS with its graphics part, Java and native heap; the page and its number of views; with `dirtyRegions` on, the share of the screen redrawn in that second. Frame data from `Window.addOnFrameMetricsAvailableListener` on its own thread; the plate is a sub-window that is never focused and is not counted in the activity's frame metrics. |
| `debug.dirtyRegions` | What each frame of Navi redraws flashes magenta (150 ms): the views that invalidate or change a RenderNode property, reported by the activity's root view group, drawn in a full-screen sub-window that is idle when nothing changes. Works without EGL partial updates (HWUI's own `debug.hwui.show_dirty_regions` shows nothing on the emulator). While it flashes, its frames share Navi's RenderThread: read frame times with it off. |
| `debug.overdraw` | HWUI's overdraw colours in every app (`debug.hwui.overdraw` = `show`, then `service call activity 1599295570` so running apps reload it), set through the box shell: only with `box.shellAuthorized`. Global and not persistent: re-applied when Navi starts with it on, cleared when switched off. |
| `debug.strictMode` | adb/API only (no settings row), read when the process starts: a change applies at the next start. StrictMode on the main thread (disk reads and writes, network, unbuffered I/O, slow calls; logcat tag `StrictMode` with the stack) and every message of the main looper that runs `debug.slowMessageMs` or longer, with the main thread's stacks sampled every quarter of that while it ran (tag `NaviStrict`), and every key press with the focus it found, whether a view took it and how long it took, 300 ms and 2.5 s after the last press where the focus ended (tag `NaviKeys`: a press that left the focus where it was is a lost key). Off: nothing is registered. A release build's stacks are obfuscated: `retrace` (cmdline-tools) with `app/build/outputs/mapping/<variant>/mapping.txt`. |
| `debug.slowMessageMs` | The slow-message threshold of `debug.strictMode` in ms (default 16; a frame at 50 Hz is 20 ms). The emulator's CPU is several times faster than the box's: 3 there shows what would cost a frame on the box. |
| `debug.libraryDelayMs` | adb/API only, read when the process starts, 0 (off) by default: every request of the media library waits this long ± half at random on its worker before it runs (`MediaRepo`), so the emulator's demo library, which answers from memory, answers like the box's Jellyfin over the LAN (400 shows keys pressed while data arrives). Never on the box. |

```sh
curl -s -X PATCH $B/api/v1/config -H "Authorization: Bearer $T" -d '{"debug":{"perfOverlay":true,"dirtyRegions":true}}'
```

### Image proxy (`GET /api/v1/image`)

| Parameter | Values | Default |
|---|---|---|
| `url` | an `https://` URL on a public address (no home-network hosts, see below) | required |
| `w`, `h` | 16 … 1280 (px) | required |
| `fit` | `0`: scaled to cover w×h and centre-cropped to exactly w×h; `1`: scaled to fit inside w×h keeping the aspect, never enlarged, no crop (the result may be smaller than w×h) | `0` |
| `format` | `jpeg` (`jpg`) or `png` (keeps transparency) | `jpeg` |

Answers `image/jpeg` or `image/png` with `Cache-Control: max-age=604800`; errors as JSON (`400` bad parameters, `403`
non-public host, `502` upstream failed, larger than 12 MB or not an image). The host is resolved once and the box
connects to exactly the checked address (no second lookup that could answer with a home address); every address must
be public (not loopback, private, link-local, CGNAT 100.64/10, IPv6 unique local fc00::/7, multicast); redirects
(≤ 3) are checked the same way. Each URL, size and mode is cached on its own. Channel logos
for a frontend whose own downloader fails Swisscom's TLS (as the Samsung TVs' did), e.g. a logo for a 120×60 box:
`/api/v1/image?url=https%3A%2F%2Fservices.sg101.prd.sctv.ch%2Fcontent%2Fimages%2Ftv%2Fchannel%2F399_image_7_W176.png&w=120&h=60&fit=1&format=png`.

### Live TV programme guide (`GET /api/v1/tv/guide`)

For other frontends and agents; stable format. `from` (epoch ms, default now, clamped to −24 h … +7 days) and `hours`
(1–6, default 3; anything else, or text that is no number, is `400`). All times are UTC epoch milliseconds. Channels are the ones shown in Navi
(config `plugins.swisscomtv.channels`), in lineup order; `programs` are the broadcasts overlapping `from` … `to`,
sorted by `start` (the first may start before `from`), empty when the guide has nothing (or `epg` is off). Like the
pages (`content/LiveTvRepo`): `400` while no live TV can be used (the plugin not ready, e.g. its app missing).
`last` is the id of the channel watched last (Navi started it, or the Swisscom app tuned it later — the remote's own
zapping, read from its log), absent when unknown; Navi's guide and full-screen Start begin there.

```json
{
  "from": 1795304301000,
  "to": 1795311501000,
  "last": "399",
  "channels": [
    {
      "id": "399", "number": 1, "name": "SRF 1",
      "logo": "https://services.sg101.prd.sctv.ch/content/images/tv/channel/399_image_7_W176.png",
      "programs": [
        {"title": "Lost in Translation: Zwischen den Welten", "start": 1795301100000, "end": 1795307100000},
        {"title": "The Sugarland Express", "start": 1795307100000, "end": 1795313400000}
      ]
    },
    {
      "id": "25", "number": 4, "name": "Das Erste",
      "logo": "https://services.sg101.prd.sctv.ch/content/images/tv/channel/25_image_7_W176.png",
      "programs": [
        {"title": "Die Diplomatin", "start": 1795300500000, "end": 1795305900000, "subtitle": "Böses Spiel"}
      ]
    }
  ]
}
```

`logo` is present only when it is an http(s) address (a `content://` logo exists only on the box); `subtitle` (an
episode title) only when known. The box caches the guide (whole hours per channel, refreshed at most every 5 min, ≈ 7 h
kept), so polling every few minutes is cheap. MCP: `navi_tv_guide` (`from`, `hours`) returns the same JSON.

Plugin tools as REST, e.g. live TV:

```sh
curl -s -X POST $B/api/v1/tools/navi_tv_channel -H "Authorization: Bearer $T" -d '{"channel":"SRF 1"}'
curl -s -X POST $B/api/v1/tools/navi_tv_channels -H "Authorization: Bearer $T" -d '{}'
curl -s -X POST $B/api/v1/tools/navi_tv_live -H "Authorization: Bearer $T" -d '{"action":"live"}'
```

Tailscale (docs/plugins.md → Tailscale) adds `tailscale_status` and `tailscale_fetch` (diagnostics through
the tunnel: `{"url":"http://100.64.0.1/big/64"}`, `"kind":"image"` or `"websocket"`; tailnet hosts only). Its setup
goes through the phone page, or `navi_setup_input` with the admin token: `tailscale/authKey`, `tailscale/controlUrl`,
`tailscale/hosts` are protected keys (a paired client must not route Navi's requests into its own tailnet).

Errors: see Authentication above (`{"ok":false,"error":"…"}`, the text is meant for a person or a model).

## MCP

`POST /mcp` speaks JSON-RPC 2.0 (`initialize`, `tools/list`, `tools/call`, `ping`; protocol versions 2024-11-05,
2025-03-26, 2025-06-18). Notifications (no `id` member) get `202`; `"id": null` is a request, answered with id null. A
body that is no JSON is `-32700` „parse error“ at HTTP `200`, a batch of more than 20 messages `-32600` „batch too
large“ (the Tizen app's rules). Tool errors carry no stored secret. `GET /mcp` returns `405` (no SSE stream). Switched off on the TV
(`api.mcp`), every request gets a JSON-RPC error `-32003` with `data.code` `"disabled"` (see Switching the API off).
The launcher's tools (`api/McpTools.kt`) carry typed JSON schemas (integers with ranges, enums, `anyOf`
integer/string for tracks, `additionalProperties: false`) and run through the same argument checks and actions as
REST: a refusal comes back as `isError: true` with the same text. Every tool is also `POST /api/v1/tools/<name>`.
Admin-only routes (clients, secrets) have no tool.

| Tool | REST | Arguments |
|---|---|---|
| `navi_get_state` | `GET /state` | – |
| `navi_open_screen` | `POST /navigate` | `screen` (a destination or `phone`, `setup:<plugin>`), `view`, `category`; or alone `itemId`, `back`, `home` (see Navigation) |
| `navi_list_apps` | `GET /apps` | – |
| `navi_launch_app` | `POST /launch` | `app` |
| `navi_play_media` | `POST /play` | one of `query`, `itemId`, `continue`, `series` (+ `next`); `fromStart`, `audio`, `subtitle` (see Playback; resumes without the question) |
| `navi_library_search` | `GET /library` | all optional: `kind`, `query`, `genre` (id or name), `unplayed`, `resumable`, `sort`, `reversed`, `year`, `limit` (see Library) |
| `navi_library_genres` | `GET /library/genres` | `kind` (optional) |
| `navi_continue_watching` | `GET /library/continue` | `limit` (optional) |
| `navi_item_details` | `GET /library/item/<itemId>` | `itemId` |
| `navi_set_played` | `POST /library/item/<itemId>/played` | `itemId`, `played` (both required) |
| `navi_set_favorite` | `POST /library/item/<itemId>/favorite` | `itemId`, `favorite` (both required) |
| `navi_request_media` | `POST /requests` | one of `query` or `tmdbId` (+ `kind`); `seasons`, `is4k` (see Requests) |
| `navi_my_requests` | `GET /requests` | – |
| `navi_notifications` | `GET` / `DELETE /notifications` | `profile` (optional), `action` `list` (default) or `clear` (see Notifications) |
| `navi_player_state` | `GET /player` | – |
| `navi_player_control` | `POST /player` | one of `action` (+ `seconds`), `seekMs`, `seekPercent`, `audio`, `subtitle`, `speed`, `quality`, `fit` |
| `navi_keys` | `POST /keys` | `keys`: a list of key names |
| `navi_tv_power` | `POST /tv/power` | `on` |
| `navi_tv_volume` | `POST /tv/volume` | one of `level`, `step`, `mute` |
| `navi_tv_state` | `GET /tv/state` | – |
| `navi_tv_source` | `POST /tv/source` | `target` (`box`, `ps5`, `switch`, `HDMI1`…`HDMI4`, `TV`) |
| `navi_fairy_say` | `POST /fairy/say` | `text`, `seconds` (1–60, optional) |
| `navi_home_scene` | `POST /home/scene` | `name` |
| `navi_speakers` | `GET /music/speakers` | – |
| `navi_speaker` | `POST /music/speakers` | `speaker`, `action` (both required); `volume`, `members`, `uri` as for REST |
| `navi_tv_guide` | `GET /tv/guide` | `from` (epoch ms, optional), `hours` (1–6, optional): the programme guide, same JSON |
| `navi_setup_list` | – | – (per plugin: status and the phone-page steps: text, link, copy, input `key`) |
| `navi_setup_input` | – | `plugin`, `key`, `value` (e.g. `spotify`/`clientId`, `nintendo`/`link`, `jellyfin`/`sign_out`); secret fields and inputs, addresses and protected keys only with the admin token (see Authentication) |
| `tv_key` (plugin samsungtv) | – | `key` |
| `tv_input` (plugin samsungtv) | – | `input` (`HDMI1`…`HDMI4`, `TV`) |
| `tv_state` (plugin samsungtv) | – | – (IP Control's raw `getTVStates`; `navi_tv_state` is the stable form) |
| `home_state` (plugin homeassistant) | – | `entities` |
| `navi_tv_channel` (plugin swisscomtv) | – | `channel`: a name (`SRF 1`, `srf zwei`), a lineup number (`2`) or `id:<Swisscom id>`; puts the TV on the box and starts the channel |
| `navi_tv_channels` (plugin swisscomtv) | – | – (the channels shown in Navi: number, name, id, `now`/`next` with ISO times when the guide has them) |
| `navi_tv_live` (plugin swisscomtv) | – | `action` (optional): `live` (default, last channel), `guide`, `next`, `previous`, `recordings`, `home` |

Plugins' tools (`home_rooms`, `music_*` …) take text arguments; `tools/list` shows them all with their schemas.

```sh
curl -s -X POST $B/mcp -H "Authorization: Bearer $T" -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
curl -s -X POST $B/mcp -H "Authorization: Bearer $T" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"navi_player_control","arguments":{"action":"back","seconds":5}}}'
# → {"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"Seeked back 5 s."}],"isError":false}}
```

## Home Assistant

**As MCP client:** HA's built-in MCP client integration can do OAuth only, not a fixed bearer token; a custom
component with a small MCP client of its own and a token is the way for Navi. Do not put HA's IP into `api.allow`
when a reverse proxy runs on the same host: the proxy shares that IP.

**As REST commands** (package YAML, token from `secrets.yaml`):

```yaml
rest_command:
  navi_say:
    url: https://navi.example.com/api/v1/fairy/say
    method: POST
    headers: { Authorization: !secret navi_api_bearer }
    content_type: application/json
    payload: '{"text": "{{ text }}"}'
  navi_open:
    url: https://navi.example.com/api/v1/navigate
    method: POST
    headers: { Authorization: !secret navi_api_bearer }
    content_type: application/json
    payload: '{"screen": "{{ screen }}"}'
  navi_player:
    url: https://navi.example.com/api/v1/player
    method: POST
    headers: { Authorization: !secret navi_api_bearer }
    content_type: application/json
    payload: '{"action": "{{ action }}"}'
  navi_continue:
    url: https://navi.example.com/api/v1/play
    method: POST
    headers: { Authorization: !secret navi_api_bearer }
    content_type: application/json
    payload: '{"continue": true}'
```

A token for Home Assistant: `POST /api/v1/clients {"name":"Home Assistant"}` with the admin token (Authentication
above), or the TV's pairing. Polling: `GET /api/v1/state` (one call: page, player short, TV at most 5 s old) or
`GET /api/v1/player` while something plays; both are cheap (no network unless the TV state is older than 5 s).

## TV inputs: local API

The Samsung QE65Q60R (2019) ignores the WebSocket keys `KEY_HDMI1..4`, but it has a second local service:
**Samsung IP Control**, JSON-RPC 2.0 over HTTPS on port **1515** (1516 on 2020+ TVs, "IP Remote" must be on).
Navi pairs with it once (`createAccessToken`, "Zulassen" on the TV) and uses:

- `inputSourceControl` with `inputSource` = `HDMI1`…`HDMI4` / `TV`: switches the input directly;
- `getTVStates`: current input, volume, mute (the wizard uses it to detect a console's input; `/tv/state`);
- `powerControl` (`power`: `powerOn`/`powerOff`), `directVolumeControl` (`volume`: 0–100), `muteControl` (`mute`:
  `muteOn`/`muteOff`) for `/tv/power` and `/tv/volume` (from the reference below; not yet tried on the Q60R, the
  remote's keys stand in where it answers "method not found").

Quirks on this TV: the request (headers and compact JSON body) must arrive in one write, `Accept: application/json`
is required, and TLS only offers DHE with a weak group or plain RSA key exchange (Android uses RSA). Reference:
`IP_Control_Protocol_Reference.md` in [TheFab21/ha-samsungtv-smart](https://github.com/TheFab21/ha-samsungtv-smart).

Routing in Navi (config): `box.source` (`samsungtv:HDMI4`) and `sources[].source` (e.g. `samsungtv:HDMI3`; external
sources with `category` `console`/`player`/`other`/`live`, config key `consoles` before v6), `tv.plugin` = the chosen TV
plugin. `HDMI1`…`HDMI4` in `navi_tv_source` go through the chosen TV plugin. If the TV
API fails, "box" falls back to HDMI-CEC One Touch Play from the box. SmartThings (cloud) is not used.
`sources[].wake` = a Home device (entity id) whose natural action wakes the source first, e.g. the Home Assistant
button of an ESP32 that wakes a Switch 2 over Bluetooth (`button.switch_2_wake`). `/tv/source` and a console started from
Spielen press it before the TV switches, also while the input is unknown; a failed wake is logged and does not stop the
switch. It is chosen on the phone page („Quellen aufwecken“).

## Phone setup page

`https://navi.example.com/setup` (QR code on the TV, PIN filled in; Einstellungen → Allgemein → „Am
Handy einrichten“, or the QR code of a plugin's setup or a wizard step: `/setup?pin=…&at=<section>#<section>`). The
first visit with the right PIN starts a 30-minute session (cookie `navi_setup`, HttpOnly, SameSite=Lax, path `/setup`,
Secure over https), so logins that leave the page and come back need no PIN again; five wrong PINs close it. Tokens are
written, never shown.

**One page, top to bottom** (`api/setup/`; `WebSetup` is the facade the rest of Navi uses):
- The TV's name, then the „now“ card: during the setup wizard the step the TV shows („Gerade am Fernseher · Schritt 8
  von 10“ and its title, `WebSetup.tvStep`, set by the wizard) with one button to its section; without a wizard the
  section the TV's QR code opened („Vom Fernseher geöffnet“), else „3 von 5 eingerichtet“ and the next open service.
- **Einrichtung:** one section per plugin with phone steps, in the wizard's order (Samsung, CEC, Tailscale, Jellyfin,
  Spotify, Home Assistant), then Seerr, PlayStation, Nintendo, Swisscom TV. **Anpassen:** Zuhause (Start's weather: one
  of the home's weather entities or „Automatisch“; which scripts/scenes are scenes; the favourites: every device and
  scene once, checkboxes in their order, ↑ ↓ move a row, the first six checked count), Quellen aufwecken (with enabled
  sources: the Home device each one's wake presses, `sources[].wake`), Profile, Wetterbilder (see Weather pictures),
  Hintergrundmusik (own file, only on the box), Gäste-WLAN (Musik → Gäste's QR code: the name, config `guests.ssid`,
  and the password, the secret `guests.wifi`, never shown; an empty password field keeps the stored one, „Offenes WLAN“
  stores none). **Werkzeuge:** Suche (H1) and, while the TV's sheet waits, a problem's Notiz (H2).
- Each section is a `<details>`: its summary is the title, the short status as a chip (`PluginStatus.short`, else the
  status' first part ≤ 24 characters) and one line; compact when done („Ändern“), open when the TV or the address
  (`at`) points at it, a save came from it, or (with neither) it is the first open service.
- A plugin's steps (`Plugin.phoneSteps()`): done ones (✓) first; the plugin's own numbering („1. …“) as numbered steps;
  links to the provider's pages, values with „Kopieren“ (the Spotify redirect URI), fields with „Einfügen“ beside them
  (the clipboard where the browser lets the page read it, else the field focused with a hint); consecutive fields of
  the plugin (`Plugin.fields`) are one form (Home Assistant's address and token, „Verbinden“), other inputs keep their
  own button (`PhoneStep.Input.button`, „Speichern“ by default). A saved secret's field stays empty with
  „gespeichert“ (empty keeps it). The first action is the section's one primary button; an action whose key signs out,
  removes or resets (and „Abmelden“, „… entfernen“, „Standardbilder verwenden“) is outlined in red. Touch targets are
  ≥ 44 px; nothing is wider than the screen at 320 px.

**Saving.** Every form posts as before and the server answers `303` to `/setup?at=<section>#<section>`; the message
(„<Dienst> ist verbunden.“ when the save connected the service, then a success view with „Weiter: <next open service>“)
is kept in the session and shown once in that section — never taken from the address. Without JavaScript that is the
whole flow. With it, the page's own script (`/setup/app.js`, with `/setup/app.css`; served without a session, nothing
secret, cached by their hash) saves with `fetch`, follows the redirect and swaps in only that section (other sections
keep what was typed), and asks `GET /setup/now` (`{"sig":…}`: the wizard's step and the sections' statuses, hashed)
every 4 s while visible to refresh the top card and the summaries when the TV went on.

Routes: `POST /setup` (`pin`, `at`), `POST /setup/input` (`plugin`, then `v.<key>` per field in order — an address
before its token, empty ones are left as they are — or `key`, `value`, `action=1` for a button), `POST /setup/home`
(`weather`; `scene` checkboxes; `fav` in page order with `favs=1`, else the favourites stay), `POST /setup/wake`
(`wake.<source id>` = entity id or "" per source), `PUT /setup/weather/<id>` (one scaled JPEG), `POST /setup/weather/remove`,
`PUT /setup/music` (raw file, header `X-Name`), `POST /setup/music/remove`, `POST /setup/guests` (`ssid` ≤ 32 bytes,
`password` 8–63 characters or empty, `open=1`; a synchronizer token `guest_form_token` instead of the origin check),
`POST /setup/guests/remove`, `POST /setup/search` (`q` ≤ 100 characters: Suche's dictation, H1; answers that nobody
waits when Suche did not ask), `POST /setup/note`, `POST /setup/profiles/add` (`name`, `password`: an account signed
in as a profile; the password is not stored), `POST /setup/profiles/name` (`account`, `name`), `POST
/setup/profiles/pin` (`account`, `pin`: four digits, empty removes it), `POST /setup/profiles/remove` (`account`:
signed out on this box), `GET /setup/now`. A key the plugin does not offer is refused; the session may set secrets,
addresses and protected keys (as the TV's own menus).

An agent session does the same through MCP (`navi_setup_list`, `navi_setup_input`): it reads the steps, hands login
links to the human, and writes the values it gets back — plain values and actions with its paired token, secrets,
addresses and protected keys only with the admin token (the human types those on the phone page otherwise). An
`http://` address outside the home network (no private or tailnet address, no `.local`/`.lan`/`.home.arpa` …) is saved
with a warning on the page: its token would cross the internet in the clear.

## Weather pictures

Start's Zuhause live card shows a picture of the weather (docs/design.md → Start): one per condition by
day and by night, 16 ids `day-clear`, `day-partly-cloudy`, `day-cloudy`, `day-fog`, `day-rain`, `day-sleet`,
`day-snow`, `day-thunder` and the same with `night-`. The condition is the home plugin's (core `WeatherCondition`; Home
Assistant: sunny/clear-night → clear, partlycloudy/windy → partly-cloudy, cloudy/windy-variant/exceptional → cloudy, fog,
rainy/pouring → rain, snowy-rainy/hail → sleet, snowy, lightning(-rainy) → thunder, anything else → cloudy); night is
Navi's sun at config `location.lat/lon` below the horizon (or Home Assistant's clear-night). The default set ships with
Navi (`assets/weather/<id>.jpg`, Navi's own pictures, without a town; `tools/weather_art.sh` makes them from
`art/weather/<id>.png`). An own picture replaces one id on this box (`files/weather/<id>.jpg`, never in the repo); the
others stay default. The card shows a new one at once (its address carries a stamp, so the image cache never keeps the
old one).

```sh
curl -s $B/api/v1/weather -H "Authorization: Bearer $T"
# → {"ok":true,"ids":["day-clear",…,"night-thunder"],"own":["day-clear"]}
curl -s -X PUT $B/api/v1/weather/day-clear -H "Authorization: Bearer $T" --data-binary @my-sunny-day.jpg
curl -s -X DELETE $B/api/v1/weather -H "Authorization: Bearer $T"          # all own pictures: the defaults again
```

The phone page's section „Wetterbilder“ takes up to 16 files at once: each file's name (without extension, any case)
says its id, either the id itself or the design packages' names `tag-`/`nacht-` + `sonnig`, `klar` (both clear),
`teilbewoelkt`, `bedeckt`, `nebel`, `regen`, `schneeregen`, `schnee`, `gewitter` (`data/WeatherArt.ALIASES`). The page
scales each to 960 × 540 (cover) in a canvas, sends it as a JPEG (quality 0.85) and then says „12 Bilder gespeichert“
and „Nicht erkannt: …“; „Standardbilder verwenden“ removes the own ones. On the TV: Einstellungen → Zuhause →
„Wetterbilder“ (Standard / „Eigene · 12 von 16“; OK opens the phone page there) and, while own pictures exist,
„Standardbilder verwenden“.

## Own background music

Navi plays its own song „Waldlicht“ (made for Navi) on Start when Einstellungen → Klänge → Hintergrundmusik is on.
`PUT /api/v1/music` (raw audio, header `X-Name`) or the phone page stores an own file in the app's files
(`music_custom.bin`, never in the repo) that replaces it; removing it goes back to Waldlicht.
