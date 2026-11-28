# Spotify Connect: why other speakers are missing, and what works (research, 2026-11-22)

**Question (owner):** Navi's Musik page only offers "TV-Box 1" as a Spotify device, while the Spotify app also shows
the home's Sonos-family speakers (IKEA Symfonisk) and a phone. Why, and does librespot or anything else still work in Nov 2026?

**Decision (owner, 2026-11-22):** leave it as it is for now; this file keeps the research.

## Facts measured in a home network
- Web API `GET /me/player/devices` (what Navi uses): only "TV-Box 1" (the box's Spotify app).
- mDNS `_spotify-connect._tcp` on the LAN: the Sonos speakers (RINCON_…) plus other Connect devices.
- Home Assistant already has them as `media_player` entities (Sonos integration).

## Why the Spotify app sees them and Navi does not
The Spotify app finds Connect devices on the LAN (mDNS) and wakes them with a local ZeroConf `addUser` carrying an
encrypted credentials blob of the signed-in account; only then does the device log in and appear in the account's
device list. Only official Spotify clients and certified hardware (eSDK partners) can create that blob. Third-party
apps get the Web API, which can only list and transfer to devices that are already logged in. A phone is listed
only while its Spotify app runs; a Sonos speaker only while it is active.

## librespot and relatives (state 2026-11)
- librespot: last release v0.8.0 (2025-11-10), commits on `dev` until 2026-11-07. Password login gone since 2024;
  OAuth uses Spotify's own desktop client id. Since ~2026-08-10 Login5 rejects tokens of other client ids
  (INVALID_CREDENTIALS). Since late 2025 "audio key error" for newer accounts, no workaround (README warning 2026-11-07,
  issue #1649 locked). Spotify (via Volumio forum, 2026-11-19): eSDK v1 devices are being phased out. A receiver
  only; it cannot wake other ZeroConf devices.
- go-librespot (v0.10.7, 2026-11-18): can control Connect devices since v0.10.6, but only ones already logged in
  (same limit as the Web API); same key/Login5 problems. spotifyd v0.4.2 (2025-11), raspotify 0.48.4 (2026-10):
  librespot-based. librespot-java: unmaintained.
- Spotify Soloist (official, 2026-08-13): headless Connect receiver for Linux/Raspberry Pi, macOS/Windows; not
  Android; own API key from a Premium account, builds expire after 90 days. Does not wake other devices.

## Home Assistant options
- SpotifyPlus (v1.0.225, 2026-10-29): wakes ZeroConf devices incl. Sonos with an OAuth token for Spotify's desktop
  client id (created once on a PC, expires after 6 months). Works today but impersonates the official app — outside
  Spotify's terms, can break like Login5 did in August. Without that token it plays via the local Sonos queue (SoCo).
- spotcast (Mincka/spotcast v6.6.7): same desktop identity; wakes Chromecast only, not Sonos.
- Music Assistant: librespot path broken for new accounts; Soloist engine is the default since 2.11 (streams to
  Sonos itself); heavy, beta, one stream per account.

## What works reliably for Sonos/Symfonisk (recommended path if picked up again)
Home Assistant's Sonos integration (local UPnP, port 1400) accepts `spotify:` URIs and open.spotify.com links in
`media_player.play_media`; the speaker plays them through its own Spotify link (SoCo ShareLink, `AddURIToQueue`).
Requires Spotify linked once in the Sonos app. Local, legitimate, maintained (SoCo v0.32.4, 2026-11-21). Limits:
"Liked songs" on Sonos broken (HA #163711); playlists, albums and tracks work; the Web API does not see this
playback. Navi would offer the speakers as extra outputs next to the TV box, control them through the HA entities,
and could later talk to port 1400 directly (own `sonos` plugin).

## Related findings for Navi's Spotify plugin
- Since 2026-07-20 refresh tokens of third-party apps expire 6 months after login (`400 invalid_grant`); Navi shows
  "Anmeldung abgelaufen" already — a reminder before expiry (store the login date) would help.
- Development Mode (since 2026-02/03): Premium owner, at most 5 users, private non-commercial use.
- `/search` limit maximum is now 10 (Navi uses 5).

## Sources
- librespot: [Releases](https://github.com/librespot-org/librespot/releases),
  [README warning](https://github.com/librespot-org/librespot/blob/dev/README.md),
  [#1649 audio key](https://github.com/librespot-org/librespot/issues/1649),
  [#1737 INVALID_CREDENTIALS](https://github.com/librespot-org/librespot/issues/1737),
  [PR #1847](https://github.com/librespot-org/librespot/pull/1847)
- go-librespot: [Releases](https://github.com/devgianlu/go-librespot/releases),
  [#364 Login5](https://github.com/devgianlu/go-librespot/issues/364)
- [Volumio: Spotify on eSDK v1](https://community.volumio.com/t/2026-spotify-plugin/77605/30)
- [Spotify Soloist](https://developer.spotify.com/blog/2026-08-13-introducing-spotify-soloist)
- SpotifyPlus: [Releases](https://github.com/thlucas1/homeassistantcomponent_spotifyplus/releases),
  [#246](https://github.com/thlucas1/homeassistantcomponent_spotifyplus/issues/246),
  [#254](https://github.com/thlucas1/homeassistantcomponent_spotifyplus/issues/254)
- [Mincka/spotcast](https://github.com/Mincka/spotcast) ·
  [Music Assistant: Spotify](https://www.music-assistant.io/music-providers/spotify/)
- [HA Sonos integration](https://www.home-assistant.io/integrations/sonos/) ·
  [HA #163711](https://github.com/home-assistant/core/issues/163711) ·
  [SoCo PR #1017 ShareLink](https://github.com/SoCo/SoCo/pull/1017)
- Spotify: [Developer Policy](https://developer.spotify.com/policy),
  [Refresh token expiration](https://developer.spotify.com/blog/2026-06-18-refresh-token-expiration),
  [Feb 2026 migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide),
  [ZeroConf API (eSDK)](https://developer.spotify.com/documentation/commercial-hardware/implementation/guides/zeroconf)
