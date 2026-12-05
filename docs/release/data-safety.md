# Play Console declarations (drafts)

The answers for Play Console → Policy → App content, for the Play build (`-Pnavi.play`, docs/release/play-store.md).
They must stay in step with `docs/release/privacy.html` and the code: re-check them when a plugin, a permission or a
network call is added.

## What the Play build sends where (the basis of every answer)

| Data | Where it goes | Why |
|---|---|---|
| Service addresses, logins (tokens), profile names, PINs, settings, own weather pictures, notification list, app launches, picture cache | **nowhere**: app-private storage on the TV (`allowBackup=false`) | the app's function |
| Library queries, playback progress, watched marks, the device's name | the person's own **Jellyfin** server | watching |
| Device states and commands | the person's own **Home Assistant** | Zuhause |
| Requests, problem reports (with an optional note) | the person's own **Seerr**; posters from **image.tmdb.org** (sees the IP address) | Anfragen |
| OAuth login, library queries, playback control; the Web Playback SDK in a WebView | **Spotify** (accounts.spotify.com, api.spotify.com, sdk.scdn.co), with the person's own Client ID (out if the owner drops Spotify, play-store.md → P8) | Musik |
| Input and volume commands | the person's **Samsung TV** on the LAN | inputs |
| Device name, WireGuard keys, IP addresses (only once remote access is set up) | **Tailscale**'s coordination server or the person's own (Headscale) | Fernzugang |
| Trailer link | the **YouTube** app (an intent; nothing sent by Navi) | trailers |
| Speech | Android's **system speech recognizer** (Navi gets text only; no audio stored or sent by Navi) | Suche → Sprechen |
| What Navi shows (pages, library, apps list, home states) | **paired clients** on the LAN (REST/MCP, the person allows each on the TV) and the phone page (PIN) | control API |

No analytics, crash reporting, advertising or developer server: the build has no third-party SDK at all (no
dependencies beyond Kotlin's standard library; Tailscale's tsnet is built without logtail).

## Data safety form

Google counts data as *collected* when the app transmits it off the device, also to a server the developer does not
run; *shared* is a transfer to a third party. Data sent to the person's own servers at their request and data
processed only on the device are the cases to argue. Google exempts data "only processed locally" and "a user's upload
to their own cloud storage account that your app never accesses"; data sent to servers the person runs (Jellyfin,
Home Assistant, Seerr, their own tailnet) is not named — by that analogy it is likely not *collected*, since the
developer never receives it. The recommended, conservative answers declare it anyway (an alternative is "No data
collected" with that reasoning, which a reviewer may question):

1. **Does your app collect or share any of the required user data types?** Yes.
2. **Is all of the user data collected by your app encrypted in transit?** No — Jellyfin, Home Assistant and Seerr may
   be plain `http://` on the home network (the person's choice; Spotify, Tailscale and TMDB are HTTPS).
3. **Do you provide a way for users to request that their data is deleted?** Yes — in the app: clear the app's data or
   uninstall; the privacy policy says so (the developer holds none).
4. **Data types** (each: *collected*, not *shared*; processed *not ephemerally*; collection **required** for the
   function the person sets up — answer "optional" where the form allows, since every service is optional):

| Category → type | Collected | Purpose | Notes |
|---|---|---|---|
| Personal info → User IDs | yes | App functionality, Account management | the library's user ID, the Spotify user ID, profile names |
| App activity → App interactions | yes | App functionality | playback progress and watched marks to the person's Jellyfin |
| App activity → Other user-generated content | yes | App functionality | Seerr requests and problem notes |
| App info and performance → none | no | | no crash logs or diagnostics leave the TV |
| Device or other IDs | yes | App functionality | the device name/ID Jellyfin and Tailscale register |
| Audio → Voice or sound recordings | **no** | | the system recognizer hears, Navi receives text only (Google: data handled by the OS service is not the app's collection) |
| Location | no | | the weather place is typed by the person (config), no location API |
| Financial, health, contacts, messages, photos, files, calendar, web history | no | | |

Not *shared*: every transfer goes to a service the person chose and logged in to (Google's exception: "transfers
the user initiates and reasonably expects"; see play-store.md → Data safety).

## Content rating (IARC questionnaire)

Category: **All other app types** (not a game, not social, not a store). Answers: no violence, sexual content,
language, controlled substances, gambling or horror *by the app itself*; **users can interact or exchange content: no**
(no chat, no user profiles visible to others); **shares the user's location: no**; **allows purchases: no**;
**unrestricted internet access: yes** (it shows content from the person's own servers, which the app does not
control). Expected rating: PEGI 3 / USK 0 / Everyone, possibly with the descriptor *Unrestricted internet*.

## Other declarations

| Declaration | Answer |
|---|---|
| Privacy policy | URL of the hosted `docs/release/privacy.html`; Play also wants it in the app: build with `-Pnavi.privacyUrl=<url>` (Einstellungen → System shows it) |
| Ads | No ads |
| App access | Some functionality is restricted → instructions (below) |
| Target audience and content | 18 and over (or 13+); not designed for children; no "Teacher approved" |
| News app | No |
| COVID-19 contact tracing / status | No |
| Government app | No |
| Financial features | None |
| Health apps | None |
| Data safety | as above |
| Foreground service permissions | `FOREGROUND_SERVICE_SPECIAL_USE`: see below |
| Advertising ID | not used (no ad SDK; target 34+ needs the declaration "No") |

### App access (instructions for the reviewer)

```
Navi works with the user's own services (a Jellyfin media server, optionally Home Assistant, Seerr, a Samsung TV),
so there is no login for Navi itself and no test account we could provide.

To review without any account: on the first screen of the setup assistant ("Welcome to Navi"), press Right and choose
"Look at samples" ("Beispiele ansehen"). Navi then opens with made-up films, series and smart home devices. All
pages, menus and settings can be used; playing a sample film shows a message that the samples have no video.

The samples can be switched off later in Settings → General → Setup → "Sample content".
```

### Foreground service (`specialUse`)

```
Type: specialUse. Navi runs one foreground service (ApiService) that hosts a local HTTPS server on the home network:
the phone setup page (logins and addresses are typed on the phone, not with the TV remote) and the control API that
devices the user paired on the TV (Home Assistant automations, voice and AI assistants) use to open pages, start
playback and read what Navi shows. It must answer while another app (e.g. a video app) is in front and cannot be
deferred or scheduled: requests come from other devices at any time. The user can switch the API off in Settings →
Services & access. Without it the TV could not be set up from a phone or controlled by the home automation.
```

The declaration needs a short video of the feature (Play Console asks for a link): the phone page opening from the QR
code and a Home Assistant call opening a page while another app is in front.
