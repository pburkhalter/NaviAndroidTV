# Navi on Google Play (Android TV)

Owner 2026-12-05: „abklären, was noch nötig ist, damit wir diese App auf dem Android Play Store für Android TV releasen
könnten … soweit möglich alles schon vorbereiten … sagen, wenn von meiner Seite noch etwas fehlt“. Researched and
prepared on 2026-12-05 on branch `feature/playstore`; nothing was uploaded, no account was created, Google was not
contacted. Every fact about Google's rules is from the sources at the end, as read on that day — re-check them in Play
Console before submitting (they change every few months).

Files: this checklist · `listing.md` (store texts de/en) · `privacy.html` (privacy policy to host) · `data-safety.md`
(Data safety, content rating, app access, foreground service, other declarations) · `graphics/` (icon, feature
graphics, TV banner, TV screenshots) · `tools/storeshots/` (how the graphics are made) · `keystore.properties.example`.

## Summary

The app itself is close: it builds as an Android App Bundle, its native library is 16 KB-aligned, it has a leanback
launcher entry and banner, works with the D-pad, has no ads, analytics or SDKs, and asks for no dangerous permission
but the microphone. What blocks the **sideload build** on Play is what makes it a box tool: its own adb key into the
box's shell, an accessibility service that remaps the Menu key and is kept enabled through WRITE_SECURE_SETTINGS (and
switches adb back on after boot), reading the Swisscom app's log, logins to PlayStation and Nintendo through
unofficial APIs. Those are not fixable by wording; so the **Play build** (`-Pnavi.play`) leaves them out, and the
sideload APK stays exactly as it is.

The longest part is the owner's: a developer account, and — for a personal account made after 2023-11-13 — a closed
test with **12 testers for 14 days** before Play allows a production release.

## Requirements and status

Legend: ✅ done · 🤖 agent can do (next session) · 👤 owner

| # | Requirement | Status |
|---|---|---|
| R1 | **Android App Bundle** (mandatory for TV, TV-G1): `./gradlew -Pnavi.play bundleRelease` → `app/build/outputs/bundle/release/app-release.aab` (21 MB; Play serves ≈ 7–8 MB per TV: one ABI's library) | ✅ built 2026-12-05 |
| R2 | **Target API**: Play's floor for Android TV apps is API **34** (new apps and updates, since 2025-08-31; the table names no 2026 TV date — phones need 36, Wear/Automotive 35 since 2026-08-31). Navi targets 34 (both builds). The TV checklist's TV-PS wants minSdk ≤ 31: Navi's is 31 | ✅ (re-check the table before uploading) |
| R3 | **64-bit and 16 KB pages** (TV checklist TV-G6, since 2026-08-01): arm64-v8a is built, `plugins/tailscale/go/build.sh` links with `max-page-size=16384`. Bundles must be archivable (TV-G1): AGP's default | ✅ |
| R4 | **Play App Signing + upload key**: the bundle is signed with the upload key from `keystore.properties` (template `keystore.properties.example`, git-ignored) or `NAVI_UPLOAD_*` env; without one it is debug-signed (fine to test, Play refuses it) | ✅ config / 👤 make the key |
| R5 | **versionCode** grows with every commit (`1000 + git rev-list --count HEAD`); a second upload of the same commit: `NAVI_VERSION_CODE=<n>`. versionName = `NAVI_VERSION` or `1.<count>` | ✅ |
| R6 | **TV quality (Tier 3 "TV ready")**: LEANBACK_LAUNCHER (TV-ML); banner 320×180 **with the app's name** (TV-BN: the Play build has its own, `app/src/play/res/drawable-xhdpi/banner.png`; the sideload's vector banner has no name); `android.software.leanback` required (Play build: TV only), touchscreen/microphone/Wi-Fi not required (Play would hide Navi from TVs without a mic or on Ethernet); D-pad everywhere (TV-DP), no Menu-key dependence in the Play build (TV-DM); WebView only, no browser (TV-WB: trailers go to the YouTube app); the player's centre/left/right/play-pause (TV-PC/PP) and pausing when Navi leaves (TV-NP). Not checked on a real TV yet: Back from Start back to the TV's home screen (TV-DB — Navi's Start deselects on Back; Android's Home key still leaves), overscan (TV-OV) | ✅ / 👤 check TV-DB on a Google TV in the internal test |
| R7 | **Opt in to Android TV** in Play Console (Test and release → Advanced settings → Form factors → Android TV) — TV apps get their own quality review | 👤 |
| R8 | **Store listing** de/en (`listing.md`, "Android TV" in the description for the opt-in), graphics (`graphics/`): icon 512×512 (32-bit PNG), feature graphic 1024×500 per language and TV banner 1280×720 (24-bit, no alpha), 6 unaltered TV screenshots 1920×1080 per language from the Play build's samples (TV-G4) | ✅ drafts / 👤 approve |
| R9 | **Privacy policy URL** (required for every app, linked in the listing **and in the app**): `privacy.html`, bilingual; fill in the 3 `[OWNER: …]` placeholders (name, postal address, e-mail — Swiss nDSG/GDPR want the controller's identity) and host it (GitHub Pages of a public repo, or any page); build with `-Pnavi.privacyUrl=<url>` (or `navi.privacyUrl=` in gradle.properties): Einstellungen → System shows it under „Datenschutz“ | ✅ draft + in-app row / 👤 fill + host |
| R10 | **Data safety form**, content rating (IARC), target audience, ads, app access, FGS declaration, advertising ID: answers in `data-safety.md` | ✅ drafts / 👤 enter |
| R11 | **Reviewer path without accounts** (TV-G5 and "App access" expect reusable credentials; demo modes are not named, so the instructions describe it): the wizard's first step has „Beispiele ansehen“ (Play build only) → Navi with the demo's made-up content (only for areas the build has plugins for: no live TV); playing a sample says the samples have no video; Einstellungen → Allgemein → Einrichtung → „Beispielinhalte“ turns it off. Tested on the emulator. Optional, safer: also give Jellyfin's public demo server in the instructions | ✅ |
| R12 | **Developer account** (US$ 25 once, credit/debit card), identity verification (legal name and address), contact e-mail/phone by code, and for a personal account the device check in the Play Console app (a physical Android 10+ phone) | 👤 |
| R13 | **Closed test** for a personal account made after 2023-11-13: ≥ 12 testers opted in for 14 continuous days, then "Apply for production" (questions about the test; Google answers in ≈ 7 days). An organisation account (D-U-N-S number) skips it | 👤 |
| R14 | **Android developer verification**: every app on a certified Android device must come from a registered, verified developer, "regardless of your app's download source" — enforced from 2026-09-30 in BR/ID/SG/TH, worldwide from 2027. Play developers are registered automatically; the sideload APK (same package, own key) needs its key registered too, or a limited-distribution registration (≤ 50 devices, no ID check), or friends use Android's "advanced flow". Whether it covers Android TV is not stated (unverified) | 👤 (also matters without Play) |
| R15 | Countries: all (or DACH first); price: free; no in-app purchases | 👤 |

## Policy findings (risk first)

| | Finding | Risk on Play | In the Play build |
|---|---|---|---|
| P1 | **Name and fairy vs. Nintendo**: "Navi" plus a glowing blue fairy with four wings that flies to the focus is recognisably *The Legend of Zelda*'s Navi (CLAUDE.md already keeps Nintendo's "Hey!" out). "Navi" alone is a common German word (satnav), but the pair in title, icon and feature graphic invites an IP complaint (Play's Intellectual Property policy; Nintendo files takedowns). | **high** (complaint-driven: may pass review, then be removed) | unchanged — **owner decides**: e.g. a listing title with more than "Navi" (drafts: „Navi – Filme, Musik, Zuhause“), an icon/feature graphic without the winged fairy (only the light), or a store name of its own |
| P2 | **Box shell over its own adb key** (`BoxShell`/`LocalAdb`: `pm grant WRITE_SECURE_SETTINGS`, `appops SYSTEM_ALERT_WINDOW`, `cmd hdmi_control`, `setprop`, `logcat`), and `SystemSettings.keepDebugging` switching **ADB back on** after boot | **blocking** (Device and Network Abuse: modifying device settings/other apps, security settings) | removed: `BoxShell` never ready, no probe of 127.0.0.1:5555, `KeyGuardian.canWrite` false, the developer-options row gone |
| P3 | **Accessibility service as a key filter** (Menu key → Navi) + `KeyGuardian` re-enabling it and removing other apps' services via WRITE_SECURE_SETTINGS | **blocking** as is ("changing user settings without permission"). Launchers are named as *not* accessibility tools; the service alone would be possible later (Projectivy and Monet Launcher do it on Play) with an in-app prominent disclosure and consent, the listing saying so, the Accessibility declaration and a video | removed (service, permission, wizard step „Fernbedienung“, settings rows); a later version may bring the service back without KeyGuardian |
| P4 | **Swisscom TV plugin**: the operator app's log through the shell, its private companion intent, its unofficial guide backend and brand names (Swisscom, Wingo, blue TV) | high | removed (plugin not in the bundle) |
| P5 | **PlayStation and Nintendo plugins**: logins with the NPSSO cookie and the Nintendo Store app's session — unofficial, against those services' terms (Device and Network Abuse: "access a service in a manner that violates its terms") | high | removed |
| P6 | **CEC plugin**: only through the box shell | — | removed |
| P7 | **SYSTEM_ALERT_WINDOW, HOME alias, power-on start from the background** | medium (the HOME alias is fine on stock Android TV, but Google TV refuses third-party launchers and the reviewer may see it as one) | removed |
| P8 | **Spotify**: Developer Terms v10 (2025-05-15) §II.1 allow "desktop computers, laptops, netbook PCs, tablets, mobile, and such other devices that we approve in writing" — a TV needs Spotify's written approval; the Developer Policy permits no commercial use, the Web Playback SDK "must not be used in commercial projects without Spotify's prior written approval", and since 2026-02 Development Mode is for "non-commercial learning, experimentation, and personal projects" (owner with Premium, ≤ 5 users per Client ID). Navi's bring-your-own-Client-ID on a Play-distributed TV app is not covered by any of it | high | **kept — the owner decides**: keep it (and perhaps ask Spotify for written approval) or leave it out (remove `SpotifyPlugin()` from `app/src/play/kotlin/…/Catalog.kt`, move its dependency in `app/build.gradle.kts` into `if (!play)`, drop the MUSIK paragraph in `listing.md` and the Spotify lines of `privacy.html` and `data-safety.md`) |
| P9 | **Foreground service `specialUse`** (ApiService: the phone page and the control API, always on) | medium: Play reviews the justification and wants a video; a persistent notification-less TV service can be questioned | kept; declaration text in `data-safety.md`. Fallback if refused: start the API only while Navi is in front (the phone page then works only with Navi open) |
| P10 | **Other names in UI and listing**: Jellyfin, Home Assistant, Samsung, Seerr, Spotify, Tailscale, YouTube appear only as "works with"; the listing says Navi is independent. The demo's consoles carry "PlayStation 5", "Nintendo Switch", "Xbox" and console likenesses (`assets/sources`, logo-free renders) | low | screenshots leave out Spielen and Musik (Musik depends on P8); consider neutral demo console names for Play (🤖, small) |
| P11 | Cleartext HTTP (`usesCleartextTraffic`) to the person's LAN services | low (allowed; the Data safety answer "encrypted in transit" must be **No**) | kept |
| P12 | Local HTTPS API on port 8765 with pairing, the phone page with PIN; MCP | low (local, user-paired); mention in app access + privacy policy | kept |
| P13 | Tailscale's tsnet node: a userspace proxy in its own process, **no `VpnService`** — the VpnService policy, written around that API, does not apply; Device and Network Abuse allows proxy *services* only as an app's core purpose, but this proxy serves Navi's own connections only | low | kept; the listing names it as remote access to the person's own library |
| P14 | `RECORD_AUDIO` for Suche's „Sprechen“: runtime prompt on first use, system recognizer, no audio kept | low | kept (+ `microphone` not required) |
| P15 | Fonts: the system's Roboto; icons Material Symbols (Apache-2.0); licences listed in Einstellungen → System; own song, own voice-free sounds, AI-generated weather pictures (provenance in README) | none | — |
| P16 | **Self-update from GitHub releases** (`update/Updater`, REQUEST_INSTALL_PACKAGES): an app from Play may not update itself any other way (Device and Network Abuse) | **blocking** | not in the build: the updater, its permission and receiver live in `app/src/full` (the Play build's `src/play/kotlin/…/update/Updater` does nothing; no rows in Einstellungen → System, nothing in the bell) |

## Recommended release path

1. **Owner decisions** (one sitting): P1 (name/icon), P8 (Spotify in or out; the research makes it high risk), account
   type (personal vs. organisation), countries. Fill in and host the privacy policy.
2. **Account**: create the Play developer account (personal: identity documents, US$ 25; organisation: D-U-N-S, can
   take 1–4 weeks to get). Verify phone/e-mail and, if asked, a device with the Play Console app.
3. **Upload key** (on the owner's Mac, never in the repo):
   `keytool -genkeypair -v -keystore ~/.config/navi/navi-upload.p12 -storetype PKCS12 -alias upload -keyalg RSA -keysize 4096 -validity 10000`,
   then `keystore.properties` from the example (mode 600), back both up in the password manager. Play App Signing
   generates and keeps the app signing key (recommended; a lost upload key can be reset by Google support).
   Do **not** reuse the sideload release key: Play-installed and sideloaded Navi then do not update over each other,
   which is wanted (they are different builds); a TV switches by uninstalling once.
4. **Create the app** in Play Console (default language German, app, free), opt in to Android TV (R7), enter the
   listing (`listing.md`, `graphics/`), App content (`data-safety.md`), then
   `NAVI_VERSION=1.0 ./gradlew -Pnavi.play bundleRelease` and upload the `.aab` to **Internal testing** (instant, no
   review; the owner's own TV via the testers' list) — check install, wizard, demo, Jellyfin on a real TV.
5. **Closed testing** (personal account): a Google Group or e-mail list with **≥ 12 testers** who opt in through the
   link and keep Navi installed for 14 days. The Play build is TV-only, so each tester needs an Android TV or Google TV
   device (a Chromecast with Google TV or a Google TV Streamer counts). Upload new builds during the test as needed; testers' feedback is part of the production application.
6. **Apply for production** (Dashboard), answer the questions, wait for Google (≈ 7 days), then a production release
   with staged rollout; the TV review runs alongside (TV quality issues come back as a separate e-mail and block only
   TV distribution).

Google's review takes "up to seven days or longer in exceptional cases", the production application "usually seven
days or less"; TV approval has no published time. Fastest dates from 2026-12-07 (if the owner starts Monday): account verified ≈ 12-09, internal test 12-09, closed test
12-10 → 12-24, production application 12-24, approval ≈ 2027-01-05 (holidays), public ≈ **mid-January 2027**. With an
organisation account or an older personal account (no closed test): ≈ **2026-12-18**.

## What the owner must do (👤)

- Decide P1 (name, icon, fairy in the store graphics), P8 (Spotify in or out, or ask Spotify for written approval),
  personal vs. organisation account.
- Create the Play developer account (US$ 25), pass identity verification; for an organisation get a D-U-N-S number.
- Make the upload key and `keystore.properties` (step 3); back them up.
- Fill in and host the privacy policy; give a public support e-mail.
- Find 12 testers with an Android TV / Google TV device for 14 days (personal account).
- Enter listing, App content and declarations; record the short FGS video (phone page + an HA call).
- Android developer verification for the sideload APK's key as well (R14), or friends' sideloads need the advanced flow.

## What an agent can do next (🤖)

- Neutral demo console names and pictures in the Play build (P10).
- A Play workflow in CI (`.github/workflows`): `-Pnavi.play bundleRelease` with `NAVI_UPLOAD_*` secrets, the bundle as
  an artifact (no upload to Play without the owner's go).
- If P1 is decided: a store icon and feature graphic without the winged fairy (`tools/storeshots/graphics.py`).
- If the FGS declaration is refused: the API only while Navi is in front (Play build).
- The Tizen app: no change needed (Play is Android-only); its i18n sync will see the new keys
  (`wizard.welcome.demo`, `settings.demo`, `settings.demo_sub`, `player.error.demo`, `settings.info.privacy`) and needs
  them in its `EXCLUDED` list.
- If P8 drops Spotify: Musik then shows the TV's music apps only; hide its Start card when there are none either.

## Sources (read 2026-12-05)

- Target API levels, incl. the TV/Wear rows: [developer.android.com/google/play/requirements/target-sdk](https://developer.android.com/google/play/requirements/target-sdk), [Play Console Help 11926878](https://support.google.com/googleplay/android-developer/answer/11926878)
- Testing requirements for new personal accounts (12 testers, 14 days): [Play Console Help 14151465](https://support.google.com/googleplay/android-developer/answer/14151465)
- Android developer verification (timeline, sideloading, limited-distribution accounts): [Understanding Android developer verification](https://support.google.com/android-developer-console/answer/16561738), [Android Developers Blog, 2026-03](https://developer.android.com/blog/posts/android-developer-verification-rolling-out-to-all-developers-on-play-console-and-android-developer-console)
- Accessibility API policy (isAccessibilityTool, declaration, 2026-01-01 update): [Play Console Help 10964491](https://support.google.com/googleplay/android-developer/answer/10964491)
- Spotify: [Developer Terms v10](https://developer.spotify.com/terms), [Developer Policy](https://developer.spotify.com/policy), [Web Playback SDK](https://developer.spotify.com/documentation/web-playback-sdk), [quota modes](https://developer.spotify.com/documentation/web-api/concepts/quota-modes);
  Development Mode: [Update on Developer Access and Platform Security, 2026-02-06](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security), [February 2026 migration guide](https://developer.spotify.com/documentation/web-api/tutorials/february-2026-migration-guide), [Web API quota updates, 2026-07-23](https://developer.spotify.com/blog/2026-07-23-web-api-quota-updates), [Extended access criteria, 2025-04-15](https://developer.spotify.com/blog/2025-04-15-updating-the-criteria-for-web-api-extended-access)
- Android TV app quality: [developer.android.com/docs/quality-guidelines/tv-app-quality](https://developer.android.com/docs/quality-guidelines/tv-app-quality); Play's TV distribution: [developer.android.com/training/tv/publishing/distribute](https://developer.android.com/training/tv/publishing/distribute)
- Play: [graphic assets](https://support.google.com/googleplay/android-developer/answer/9866151), [app access](https://support.google.com/googleplay/android-developer/answer/15748846), [Play App Signing / upload key](https://support.google.com/googleplay/android-developer/answer/9842756), [account verification](https://support.google.com/googleplay/android-developer/answer/13628312), [device verification](https://support.google.com/googleplay/android-developer/answer/14316361), [VpnService](https://support.google.com/googleplay/android-developer/answer/12564964), [Device and Network Abuse](https://support.google.com/googleplay/android-developer/answer/9888379), [Impersonation](https://support.google.com/googleplay/android-developer/answer/9888374), [developer verification guide](https://developer.android.com/developer-verification/guides)
- Policies: [Developer Program Policy](https://play.google.com/about/developer-content-policy/) (Device and Network Abuse, Intellectual Property, Impersonation, Metadata, User Data), [Data safety section](https://support.google.com/googleplay/android-developer/answer/10787469), [Foreground service types](https://support.google.com/googleplay/android-developer/answer/13392821)
