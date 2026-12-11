# Navi — TV launcher

A lean, native launcher for **Android TV boxes (Android TV 10 and newer)**. Its design is light and calm, with big
pictures: Start greets you with live cards — what you were watching, the album playing with ⏮ ⏯ ⏭, the console that
is on, the weather and your favourite lights. Pages for watching (Jellyfin with Navi's own player, live TV, apps),
music (Spotify), games (consoles in their scene, recently played), home (Home Assistant), search and settings; a
glowing fairy flies to whatever has focus.

Built and measured on one of the weakest boxes around, the Wingo/Swisscom IP1800 (Android TV 12, 4 × Cortex-A53,
1.5 GB RAM, `low_ram`), so it stays fast on better hardware. Samsung TVs get a sister app,
[NaviTizenTV](https://github.com/pburkhalter/NaviTizenTV): a standalone Tizen app with the same features as far as the
platform allows, no box needed.

![Navi: Start's live cards, Ansehen, Spielen with the PS5 and the Switch, Zuhause](docs/media/teaser.gif)

| | |
|:---:|:---:|
| ![Start with live cards](docs/media/start.png)<br>**Start:** live cards — continue watching, the album playing, the console that is on, the weather and two favourites | ![Ansehen, Für dich](docs/media/ansehen.png)<br>**Ansehen:** Filme, Serien, Live-TV and Apps as a switch; Für dich, Alle, Genres and Liste as tabs |
| ![A series' episodes](docs/media/serie.png)<br>**A series:** seasons and episodes, „Weiterschauen“ where you left off | ![Alle Filme as posters](docs/media/filme.png)<br>**Alle Filme:** the library as posters, wide pictures, a list or compact, sorted and filtered |
| ![The music player](docs/media/musik.png)<br>**Musik:** the full-screen player; the room line picks the speaker (Spotify Connect) | ![Spielen with the Switch](docs/media/spielen.png)<br>**Spielen:** each console in its scene, with what was played last on it |
| ![Zuhause](docs/media/zuhause.png)<br>**Zuhause:** favourites, scenes and rooms from Home Assistant; OK opens a device's controls | ![Einstellungen, Ansehen](docs/media/einstellungen.png)<br>**Einstellungen:** calm lists per area; here the player and its track defaults |

Taken on the Android TV emulator with demo data (`tools/readmeshots/readmeshots.sh`); every name and title in them is
made up or comes from the design's demo catalog.

## Features

- **Fast and small:** Kotlin and the plain Android View system; no AndroidX, no Compose, no runtime libraries but
  Kotlin's own.
  On the box: cold start ≈ 0.5 s, 0 % janky frames while moving focus (p50 9 ms at a 20 ms budget), 0 % CPU when
  idle.
- **One design** ([`docs/design.md`](docs/design.md)), light and calm with big pictures: Start, Ansehen with overviews
  and details, Musik with its full-screen player, Spielen with the consoles in their scene, Zuhause with favourites,
  scenes and device controls, Einstellungen, Suche and Profil. Its tokens and art come from Navi's design repo
  (`assets/designs/clear/design.json`); the pages, Start's cards and the API read their data from the same repositories.
- **Start** ([`docs/navigation.md`](docs/navigation.md)): live cards by default (continue watching, the current album
  with ⏮ ⏯ ⏭, the console, weather and favourites, each with its own controls) or the design's picture cards; the pages'
  sections are tabs. Remote, keyboard or mouse.
- **The fairy** (can be switched off) uses game-loop techniques: retained sprites (property-only frames), baked glow,
  a critically damped spring, an allocation-free particle pool, and an adaptive frame rate. After a minute she does
  tricks, after two she flashes like a shooting star and is gone.
- **Plugins** behind `:core` interfaces ([`docs/plugins.md`](docs/plugins.md)): Jellyfin (Navi's own player; Moonfin as
  choice or fallback), Home Assistant, Samsung TV (inputs via IP Control), HDMI-CEC, Spotify (Connect, plays on the
  box without switching apps), Swisscom TV / Wingo live TV, PlayStation and Nintendo ("Zuletzt gespielt" per console;
  unofficial, see below).
- **Local API and MCP** ([`docs/api.md`](docs/api.md)): HTTPS with Navi's own key, pairing on the TV, one token per
  client. AI agents can drive the TV and even set up services (`navi_setup_list`, `navi_setup_input`).
- **Phone setup:** the TV shows a QR code; every service is set up step by step on the phone (buttons to the
  provider pages, copy buttons, fields). Start's weather, Zuhause's scenes and favourites, and own background music too.
- **Home key:** Navi is the system home where the box allows it; on boxes whose vendor app locks the home role (the
  Swisscom box), Navi's accessibility key filter takes the remote's Menu/Home key instead.
- **Own sounds** (synthesised by `tools/soundgen`) and the background song „Waldlicht“; never over other music.
- **Remote access, optional** ([`docs/install.md`](docs/install.md)): Tailscale built in (a tsnet node in its own
  process), so a friend's TV reaches your Jellyfin through your tailnet without the Tailscale app — signed in with a
  key on the phone page. Not signed in (every TV at home), none of it is loaded or runs.
- **Language:** the UI speaks German and English (Einstellungen → Allgemein → Sprache; the system language by
  default). Page names in this README are the German ones (Ansehen = watch, Musik = music, Spielen = play, Zuhause =
  home, Einstellungen = settings).

### Unofficial plugins

The PlayStation and Nintendo plugins use the PlayStation App's and the Nintendo Store app's own sign-in (an NPSSO
cookie, a session token), not a public interface. They only read what was played recently, may stop working at any
time, and their use may be against the providers' terms: use them at your own risk. Navi is not affiliated with,
endorsed or sponsored by Sony Interactive Entertainment, Nintendo, Microsoft, Samsung, Swisscom, Spotify, Jellyfin,
Home Assistant or Tailscale; their names are used only to say what Navi works with, and the console pictures in the
repo show no brand logos.

## Other Android TV boxes

Navi runs on any Android TV 10+ box (minSdk 29). Only the Wingo/Swisscom IP1800 (Android TV 12) has been tested on
real hardware; Android 10 only on an emulator (below Android 12: no frame rate matching on Android 10, no blur behind
the resume question, Android asks at every update). This is what differs:

| | Wingo/Swisscom IP1800 | other Android TV boxes |
|---|---|---|
| Home screen | the Swisscom app is locked as home (HOME priority 2): Navi takes the Menu key through its key filter | the setup wizard offers Navi as the system home (step "Startbildschirm"; Android asks once) |
| Long press on Menu/Home | live TV (Swisscom app) | Android TV's Live Channels app if installed, otherwise nothing |
| TV inputs | Samsung TV through IP Control (port 1515), fallback HDMI-CEC | the same: TV plugin (Samsung today) or HDMI-CEC only |
| Box shell (CEC, granting permissions in the wizard) | adb over network on port 5555, allowed once on the TV | needs network debugging on port 5555 in the developer options; without it CEC is off and the Menu-key service is enabled by hand in the accessibility settings |
| Jellyfin, Home Assistant, Spotify, PlayStation, Nintendo, API/MCP, phone setup | ✓ | ✓ (independent of the box) |

Everything box-specific is behind plugins and settings (`docs/plugins.md`): nothing in the UI assumes the Swisscom box.

## Configuration

Everything is set up on the TV and on a phone; no file needs editing:

- **Setup wizard** (first start, again under Einstellungen → Allgemein → Assistent starten): home key, TV (Samsung IP
  Control or HDMI-CEC only), external sources (it detects each console's input while you switch), media library,
  Spotify and the phone page.
- **Phone page:** the TV shows a QR code and a PIN; each service is set up there step by step (addresses, logins,
  tokens, Zuhause's scenes and favourites, Start's weather, own weather pictures and background music). Tokens are
  written, never shown.
- **Einstellungen** on the TV: areas on/off, Start's style, player and track defaults, sounds, the fairy, paired
  clients, the API switches and developer tools.
- **Control API and MCP** ([`docs/api.md`](docs/api.md)): `GET/PATCH /api/v1/config` and the rest of Navi's functions
  for Home Assistant, scripts and AI agents, after pairing on the TV. Over adb, `AdminReceiver` sets config and secrets
  without the TV prompt (`docs/api.md` → Authentication).
- **Services you need yourself:** a Jellyfin server, a Home Assistant instance (Navi creates nothing there; a
  dedicated non-admin user is recommended, `tools/ha_provision.py`), a Spotify Premium account with your own Spotify
  developer app (Development Mode, the phone page walks through it), optionally a Tailscale tailnet.

## Install

On any Android TV or Google TV box: allow the app „Downloader“ to install apps and open
`https://github.com/pburkhalter/NaviAndroidTV/releases/latest/download/navi.apk` in it (the newest GitHub release,
built and signed by GitHub Actions; the same address updates). From a computer: `scripts/install.sh <tv-ip>` over adb.
Step by step, updating and releases: [`docs/install.md`](docs/install.md). On first start the setup wizard walks
through home key, TV, external sources, media library and the phone setup.

## Develop on a Mac

Everything is set up by one script and runs natively (Apple Silicon or Intel; not Docker: Docker on macOS has no
hardware virtualisation for the Android emulator).

```
scripts/setup.sh                            # once: JDK 17, Android SDK, adb, emulator, Android TV 12 device "NaviTV",
                                            # Go and the NDK (Tailscale's Go library, part of every build)
scripts/emulator.sh                         # start the emulator with a window (scripts/emulator.sh stop | headless;
                                            # PORT=5586 … headless: a second, read-only instance for parallel work)
DEVICE=emulator-5584 scripts/deploy.sh      # build, sign, install in the emulator
```

- **What gets installed:** Homebrew packages `openjdk@17` (keg-only, not on your PATH), `android-commandlinetools`,
  `android-platform-tools`, `go`; into that SDK (`/opt/homebrew/share/android-commandlinetools`) platform 36,
  build-tools, the emulator, the Android TV 12 image and the NDK of `scripts/env.sh` (≈ 3 GB); the virtual device in
  `~/.android/avd/NaviTV.avd`. Remove with `brew uninstall …` and by deleting that
  folder. `local.properties` (git-ignored) points the build at the SDK. The other scripts find JDK 17, the SDK, adb,
  Go and the NDK in these places through `scripts/env.sh` (`JAVA_HOME`, `ANDROID_HOME` and `ADB` set beforehand win).
  Go keeps its module and build caches, Headscale and the dev peer in the repo's git-ignored `build/go` (several GB
  after a few builds; delete it any time); only Go's local telemetry counters land in `~/Library/Application Support/go`.
- **One APK** for every TV (`./gradlew assembleRelease`; it builds the Go library for gradle.properties
  `navi.tailnetAbis` first). Go tests: `. scripts/env.sh; go test -C plugins/tailscale/go ./...` (one of them runs a
  whole tailnet in the process); a dev tailnet without a real one: `tools/tailnet_dev.sh up` (docs/plugins.md →
  Tailscale → Testing).
- **Using the emulator:** click into its window; arrow keys = D-pad, Enter = OK, Esc = Back; the mouse: a click is OK
  on the item under it (`scripts/emulator.sh` gives the device a touch screen for that). It has the box's Android
  version, 1920×1080 and density 320, but no Swisscom app, no HDMI-CEC and not the box's speed.
- **Signing:** `scripts/deploy.sh` signs with a release key when there is one (`NAVI_KEYSTORE`, or
  `~/.config/navi/release-signing.properties`; never in the repo, back it up; a key of your own also needs
  `NAVI_LINEAGE=`, see `docs/install.md`). Without it the APK keeps Gradle's debug signature, which installs on the
  emulator and on any TV that has no release-signed Navi yet.
- **Local settings:** `scripts/local.env` (git-ignored, sourced by `scripts/env.sh`) keeps what is only yours, e.g.
  `NAVI_BOX=192.168.1.50:5555` for `deploy.sh`/`measure.sh` without `DEVICE`, and `JELLYFIN_URL` for the tools.
- **Settings for a fresh emulator** (German, no wizard), through the adb-only admin receiver:
  ```
  adb -s emulator-5584 shell "am broadcast -a ch.pburkhalter.navitv.ADMIN -n ch.pburkhalter.navitv/.api.AdminReceiver \
    --es config '{\"ui\":{\"language\":\"de\"},\"setup\":{\"done\":true}}'"
  adb -s emulator-5584 shell am force-stop ch.pburkhalter.navitv
  ```
- **Demo content without logins:** the emulator has no Jellyfin, Spotify, PlayStation or Home Assistant; config
  `ui.demo` fills Start's live cards and every page with made-up content (a library and live TV made of the design's
  catalog and art; never on by default):
  ```
  adb -s emulator-5584 shell "am broadcast -a ch.pburkhalter.navitv.ADMIN -n ch.pburkhalter.navitv/.api.AdminReceiver \
    --es config '{\"ui\":{\"demo\":true}}'"
  ```
  With a real Jellyfin instead of the demo library (you confirm one Quick Connect code; the token stays in
  `~/.config/navi/jellyfin_token` and goes into the emulator through adb only):
  ```
  export JELLYFIN_URL=http://192.168.1.20:8096     # your server (or put it into scripts/local.env)
  tools/jellyfin_check.sh login                    # once: shows the code to confirm in a Jellyfin app
  DEVICE=emulator-5584 tools/emulator_jellyfin.sh  # after every fresh install in the emulator
  ```
  The demo library's films play from the Mac (public test clips, not in the repo):
  ```
  python3 -I tools/demo_media/demo_media.py fetch   # once: into build/demo-media
  python3 -I tools/demo_media/demo_media.py serve   # while testing the player (127.0.0.1:8642 = 10.0.2.2 in the emulator)
  ```
  The design's tokens and art come from Navi's design repo, which is not public; its output (`art/design/`,
  `app/src/main/assets/designs/clear/`) is in this repo, so nothing is needed from it to build. `python3 -I
  tools/design_sync.py <design-repo>` imports it again after a change there (macOS `sips` only).
- **The README's pictures** (`docs/media/*`): `DEVICE=emulator-5594 tools/readmeshots/readmeshots.sh` on a
  throw-away instance with demo data (`PORT=5594 scripts/emulator.sh headless`, then `DEVICE=emulator-5594
  scripts/deploy.sh`): eight screenshots and the teaser GIF, with macOS tools only (swiftc).

On a box (network debugging on, the computer's adb key accepted once on the TV):

```
DEVICE=192.168.1.50:5555 scripts/deploy.sh --start   # build, sign, install, AOT-compile, start
DEVICE=192.168.1.50:5555 scripts/measure.sh          # start times, memory, frame stats, CPU
./gradlew :core:testReleaseUnitTest :app:testReleaseUnitTest   # JVM tests (each plugin has its own too)
```

Details, decisions and the box's quirks (written for coding agents and maintainers): [`CLAUDE.md`](CLAUDE.md).

## Licence

All of the repository, code and media (pictures, sounds and the song „Waldlicht“), is under the MIT licence
([`LICENSE`](LICENSE)). The weather pictures were generated with an image model; see the provenance embedded in
`art/weather/*.png`. Shipped third-party parts — the Kotlin standard library,
Material Symbols, Tailscale's tsnet with its Go modules — and their licences are listed in [`NOTICE.md`](NOTICE.md);
their texts are in the APK (`assets/licenses/navi.txt`, `licenses/tailnet.txt`) and listed under Einstellungen →
System → Open Source.
