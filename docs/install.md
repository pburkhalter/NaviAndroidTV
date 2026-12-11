# Installing Navi

Navi is sideloaded (not in the Play Store yet; the Play build and its checklist: `docs/release/play-store.md`). Every
APK is signed with Navi's own release key, so a newer APK always installs over an older one and keeps the settings.
Every Android TV and Google TV box takes a sideloaded APK (Android 10 or newer, e.g. a yallo TV Box, a Chromecast with
Google TV, an Nvidia Shield).

## On the TV, without a computer (Downloader)

1. **Downloader:** install the app „Downloader“ (by AFTVnews) from the Play Store on the box.
2. **Allow it to install apps:** Einstellungen → Geräteeinstellungen (Google TV: Apps) → Sicherheit & Einschränkungen →
   Unbekannte Quellen → Downloader on. On Google TV this entry appears only with the developer options: Einstellungen →
   System → Info → „Android TV OS-Build“ seven times OK (older Android TV: Geräteeinstellungen → Info → Build).
3. **Download Navi:** in Downloader, enter the address
   `https://github.com/pburkhalter/NaviAndroidTV/releases/latest/download/navi.apk`, then „Installieren“ and „Öffnen“.
   The setup wizard starts (box permission, Menu key, TV, sources, media library, then the phone page for the services).
   Downloader may delete the APK file afterwards, and „Unbekannte Quellen“ may be switched off again.

**Updating:** Navi updates itself (below, „Updates“). By hand: the same address in Downloader (it always gives the
newest release) and „Installieren“ over the installed Navi; the settings stay. A release's `SHA256SUMS` holds the files'
SHA-256 for checking a download on a computer (`shasum -a 256 -c SHA256SUMS`).

**Android developer verification (from 2027):** Google requires every app on a certified Android device to come from a
registered developer, sideloaded ones too (enforced in a few countries since 2026-09-30, worldwide from 2027; whether
Android TV is covered is not stated). Until Navi's release key is registered (`docs/release/play-store.md` → R14), a
box may refuse the install or ask for Android's „advanced flow“ (a one-time confirmation in the box's settings).

## A fresh install's preset

Owner 2026-12-11 („Default … wie bei meiner Box, alles identisch, aber ohne Live-TV“, „Fee aus“): a fresh install
starts as the owner's box looks and behaves (`Config.defaults()`), every item an ordinary setting to change:

| | Preset | Where to change |
|---|---|---|
| Design | Fokus, dark | Einstellungen → Aussehen |
| Start | full screen; Ansehen, Musik, Spielen, Zuhause (no Apps card) | Einstellungen → Allgemein → Bedienung |
| Fairy | off | Einstellungen → Fee |
| Sounds | volume 10, background music on at 20 | Einstellungen → Klänge |
| Filme, Serien | compact, by name, genres as a row | the page's „Darstellung“ |
| Folgen | seasons with covers and details | the details' „Darstellung“ |
| Sound and subtitles | the language Navi starts in; subtitles off | Einstellungen → Ansehen |

Nothing of a household is in it (services, sources, profiles, Zuhause), and no live TV: that needs its plugin. An
installed Navi keeps its settings through updates; only a config written for the first time gets the preset.

## Android 10 and 11

Since 2026-12-11 (owner: „können wir das nicht auf Android 10 lauffähig machen?“, a friend's box) the one APK installs
from Android 10 (minSdk 29); newer APIs are asked for at run time (`Build.VERSION.SDK_INT`), no AndroidX. Below
Android 12:

- the display's frame rate is not matched to the film on Android 10 (`Surface.setFrameRate` is Android 11's; Android
  11 gets the wish without „always“);
- no blur behind Fokus's resume question (the picture steps back further instead);
- an update is never silent: Android asks „Installieren?“ each time (no box shell: the bell, then the question);
- no starting-window colours (`values-v31/themes.xml`; the window background shows);
- pictures are cut in software (`Images.cover`): ImageDecoder's crop of a scaled picture left half of it empty on the
  Android 10 emulator.

Tested on an Android 10 phone emulator image at 1920 × 1080 (arm64; Google ships no Android TV 10 image for Apple
Silicon): wizard, Start, the pages with demo data, the player with seeking and the trickplay preview, the Tailscale
node up to its login QR code. Not tested: a real Android 10 box, a 32-bit one, Android 11.

## Updates (Navi updates itself)

Owner 2026-12-05 („Können sich Sideload-Apps automatisch updaten?“ → „ja go“). The sideload build only: the Play build
has none of it (Play forbids an app updating itself; `app/src/play/kotlin/…/update/Updater.kt` is an empty stand-in,
the permission and the receiver are in `app/src/full/AndroidManifest.xml` only). Code: `app/src/full/kotlin/…/update/`
(`Updater`, `UpdateRules` — JVM-tested in `app/src/testFull` —, `UpdateReceiver`).

- **Check:** a minute after a start and then every hour Navi looks whether a check is due (the last one a day ago;
  `update.lastCheck`; a failed one waits 3 hours): one anonymous request for
  `releases/latest/download/version.json` (`{"versionCode","versionName","tag","apk","sha256"}`, every release since
  the updater carries it). A release without it: GitHub's API for the latest tag, `SHA256SUMS` for the hash, the tag
  compared with the versionName. Only a higher versionCode is an update. Offline or GitHub's rate limit: quietly again
  later (said only after „Nach Updates suchen“).
- **Download and checks:** with `update.auto` (default on) at once, else when „Jetzt aktualisieren“ is pressed:
  `navi-<tag>.apk` into Navi's cache, its SHA-256 against `version.json` (or `SHA256SUMS`), then Android's own reading
  of the APK: Navi's package, the announced (and a higher) versionCode, and signed by the installed Navi's key or one it
  rotated to (APK Signature Scheme v3's lineage, `signing/lineage.bin`). Anything else is refused with its reason.
- **Install, the quietest way first:**
  1. **The box shell** (Navi's own adb key, where the box allowed it in the wizard): the APK streamed into
     `/data/local/tmp`, its copy's SHA-256 checked, then `pm install -r -i ch.pburkhalter.navitv` in a shell session of
     its own (`setsid`), so it outlives Navi's process; when Navi was in front, `am start` brings it back on Start after
     a successful install. No question at all; Navi becomes the installer of record.
  2. **Android's PackageInstaller**: silent on Android 12+ when Navi is the installer of record (after one install
     through the box shell or a confirmed one) and „Unbekannte Apps installieren“ is on for Navi
     (`setRequireUserAction(USER_ACTION_NOT_REQUIRED)` with the install-time permission
     `UPDATE_PACKAGES_WITHOUT_USER_ACTION`); otherwise Android asks „Installieren?“. Without that permission „Jetzt aktualisieren“ opens Android's page for it once (where the box
     has it); back in Navi the install goes on.
  3. **Downloader**: the address above, said by the fairy and shown under Einstellungen → System → Update.
- **When by itself** (`update.auto` on and a quiet way, 1 or the silent 2): when nothing plays — Navi's player is closed
  and the box plays no sound (a film or music in any app, Navi's Spotify player too) — and nobody pressed a key in Navi
  for 10 minutes (the idle rule): either Navi is in front on one of its pages (never the wizard, a setup, pairing or the
  profile picker; it comes back on Start) or it is behind another app or the TV's own screens since then (it starts
  fresh when it is next opened). Never right after a start. Asked every minute while an update waits. An automatic
  install never shows Android's question: if Android wants to ask, the update waits in the bell. A failed install is
  not tried again by itself for that release (`update.failed`; „Jetzt aktualisieren“ still can).
- **Otherwise** the bell shows „Navi 1.53 ist verfügbar“ with „Jetzt aktualisieren“ (its dot until the list was opened),
  and Einstellungen → System → Navi has „Update · Navi 1.53 verfügbar“ (OK installs) or „Aktuell“, „Nach Updates
  suchen“ (when it last looked) and „Automatisch aktualisieren“. After any update (also by Downloader or adb) Navi says
  once „Aktualisiert auf Navi 1.53“ (`update.seenCode`).
- **Testing (debug builds only):** `update.source` names another release server (`http://10.0.2.2:<port>` from the
  emulator) with the same paths (`/releases/latest/download/version.json`, `/releases/download/<tag>/<apk>`); a release
  build always asks GitHub. A fork's releases: `-Pnavi.updateRepo=<owner>/<repo>`.

## From a computer (adb)

```
scripts/install.sh 192.168.1.42            # latest GitHub release (gh CLI), install, AOT-compile, permissions
scripts/install.sh 192.168.1.42 navi.apk   # a given APK
```

The TV needs developer options → network debugging (or USB debugging) and accepts the computer's key once. Then open
Navi: the setup wizard starts (box permission, Menu key, TV, sources, media library, then the phone page for the
services). Navi itself no longer hands out its APK to another TV (owner 2026-12-04: „Auf anderem Fernseher
installieren unnötig“).

## One APK, remote access built in

`navi-v0.52.apk` (≈ 19 MB) is the same for every TV: the Swisscom box (32-bit), newer 64-bit boxes, friends' TVs. It
carries Tailscale's Go library for both ARM ABIs, compressed; Android extracts only the TV's own at install (≈ 16 MB).
Not signed in to the remote access — every TV at home — none of it is loaded or runs (docs/plugins.md → Tailscale).

For a friend's TV outside the home, reaching your Jellyfin through your tailnet:
1. Install Navi (adb as above).
2. Create a key in the Tailscale admin console (Settings → Keys → Generate auth key): **one-off** (not reusable),
   **pre-approved**, with a tag for guests (e.g. `tag:guest`, which your ACL lets reach only the media server, e.g.
   `tag:media:443`). It is valid for registration only (1–90 days) and Navi deletes it after the TV connected;
   tagged devices have no key expiry.
3. The media library's address on the phone page: e.g. `https://play.example.com` (a name that resolves to the media
   server's tailnet address) or the server's MagicDNS name; Navi sends it through Tailscale.
4. The wizard's media library step cannot reach it yet and offers „Fernzugang einrichten“ (also: Einstellungen →
   Dienste & Zugänge → Fernzugang → Tailscale). „Schlüssel am Handy“ shows a QR code to the phone page; the friend pastes
   the key there. „Verbunden · 100.x.y.z · <tailnet>“ appears within seconds; „Fertig“, and Quick Connect follows.

Alternatively the friend signs in with their own Tailscale account (QR code on the TV); that takes a user seat.

## Releases (GitHub Actions)

`.github/workflows/build.yml` runs on every push and pull request: Go's tests, the JVM unit tests
(`testReleaseUnitTest`) and the APK (artifact `navi-apk`, 14 days; it installs Go and the pinned NDK and keeps Go's
module and build caches between runs). Pushes to main are signed with the release key; a pull request's build keeps
the runner's throwaway debug signature (no secrets for a pull request's code). A tag `v*` publishes a GitHub release:

- `navi-v1.0.apk` (`scripts/install.sh` downloads this one), `navi.apk` (the same file under a stable name, for the
  link `releases/latest/download/navi.apk` above), `version.json` (versionCode, versionName, tag, APK name and SHA-256
  for Navi's self-update: Updates above) and `SHA256SUMS`;
- notes: the commits since the previous tag;
- versionName = the tag without `v` (`1.0`), versionCode = 1000 + the commit count (full history).

**From the Mac, without Actions** (owner 2026-12-11: „CI kein Guthaben mehr, lokal bauen und pushen“):
`scripts/release.sh v1.4` runs the same tests, builds with the tag as the version, signs with the release key of
`scripts/sign.sh`, writes the same four files into `build/release/v1.4/`, pushes the tag and publishes the release with
the gh CLI (`--dry-run`: the files only, nothing tagged or pushed; `--no-tests`). It wants a clean tree whose HEAD is
origin/main. The tag's own Actions run, if it runs at all, finds the release published and leaves it alone.

Cutting a release with Actions (the maintainer): `git tag v1.0 && git push origin v1.0`. Again for an existing tag (e.g. after
adding the secrets): Actions → Build → Run workflow → the tag; it replaces the release's files. A tag without the
release key fails instead of publishing a debug-signed APK.

The secrets (repository → Settings → Secrets and variables → Actions): `NAVI_KEYSTORE_B64` (the release key, PKCS12,
base64), `NAVI_KEYSTORE_PASS` (its password) and, only if the key's alias is not `navi`, `NAVI_KEY_ALIAS`. The
maintainer sets them from the Mac, the values never on a command line or screen:

```
base64 -i ~/.config/navi/navi-release.p12 | gh secret set NAVI_KEYSTORE_B64 --repo pburkhalter/NaviAndroidTV
sed -n 's/^storePassword=//p' ~/.config/navi/release-signing.properties | tr -d '\n' \
  | gh secret set NAVI_KEYSTORE_PASS --repo pburkhalter/NaviAndroidTV
# optional (without it: navi)
sed -n 's/^keyAlias=//p' ~/.config/navi/release-signing.properties | tr -d '\n' \
  | gh secret set NAVI_KEY_ALIAS --repo pburkhalter/NaviAndroidTV
gh secret list --repo pburkhalter/NaviAndroidTV        # names and dates only
```

## Signing key

- Release key: `~/.config/navi/navi-release.p12` on the maintainer's Mac (password in
  `~/.config/navi/release-signing.properties`, both mode 600) and as GitHub secrets. **Back it up** (e.g. in a
  password manager): without it, no future APK installs over the existing installations. A fork signs with its own
  key (`NAVI_KEYSTORE`, `NAVI_KEY_ALIAS`, `NAVI_KEYSTORE_PASS`) and `NAVI_LINEAGE=` (empty: `signing/lineage.bin`
  proves the rotation of this project's own keys; in a fork's workflow too). A new key (keytool asks for the password;
  then the backup and the secrets as above):
  `keytool -genkeypair -keystore ~/.config/navi/navi-release.p12 -storetype PKCS12 -alias navi -keyalg RSA -keysize 4096
  -validity 10000 -dname "CN=Navi"`, `chmod 600` it, and `release-signing.properties` with `storeFile=`,
  `storePassword=`, `keyAlias=navi`.
- `signing/lineage.bin` (in the repo, certificates only) proves the rotation from the old debug key to the release
  key (APK Signature Scheme v3, `--rotation-min-sdk-version 28`). Installs that were signed with the debug key update
  without losing data (tested on the box 2026-11-21). Debug-signed builds no longer install over them.
- `scripts/sign.sh` re-signs the Gradle output; `scripts/deploy.sh` always uses it.
