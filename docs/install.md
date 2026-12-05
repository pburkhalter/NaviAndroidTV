# Installing Navi

Navi is sideloaded (not in the Play Store yet; the Play build and its checklist: `docs/release/play-store.md`). Every
APK is signed with Navi's own release key, so a newer APK always installs over an older one and keeps the settings.
Every Android TV and Google TV box takes a sideloaded APK (Android 12 or newer, e.g. a yallo TV Box, a Chromecast with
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

**Updating:** the same address in Downloader (it always gives the newest release) and „Installieren“ over the installed
Navi; the settings stay. A release's `SHA256SUMS` holds the files' SHA-256 for checking a download on a computer
(`shasum -a 256 -c SHA256SUMS`).

**Android developer verification (from 2027):** Google requires every app on a certified Android device to come from a
registered developer, sideloaded ones too (enforced in a few countries since 2026-09-30, worldwide from 2027; whether
Android TV is covered is not stated). Until Navi's release key is registered (`docs/release/play-store.md` → R14), a
box may refuse the install or ask for Android's „advanced flow“ (a one-time confirmation in the box's settings).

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
  link `releases/latest/download/navi.apk` above) and `SHA256SUMS`;
- notes: the commits since the previous tag;
- versionName = the tag without `v` (`1.0`), versionCode = 1000 + the commit count (full history).

Cutting a release (the maintainer): `git tag v1.0 && git push origin v1.0`. Again for an existing tag (e.g. after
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
