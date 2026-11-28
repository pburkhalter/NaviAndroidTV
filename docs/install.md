# Installing Navi

Navi is sideloaded (not in the Play Store). Every APK is signed with Navi's own release key, so a newer APK always
installs over an older one and keeps the settings.

## On another TV in the house (easiest)

1. On the TV that already runs Navi: Einstellungen → System → **Auf anderem Fernseher installieren**. It shows a
   4-digit code (30 minutes).
2. On the new TV: install **Downloader** (by AFTVnews) from the Play Store and enter the address the first TV shows
   (`<box-ip>:8765/i/<code>`, or `<api.url>/i/<code>` when Navi sits behind a reverse proxy). Allow Downloader to
   install apps when Android asks.
3. Open Navi. The setup wizard starts: box permission (network debugging), Menu key, TV, sources, media library,
   then the phone page for the services (Spotify, PlayStation, Nintendo …).

The box serves its own installed APK (`GET /i/<code>`, ten wrong codes close it).

## From a computer (adb)

```
scripts/install.sh 192.168.1.42            # latest GitHub release (gh CLI), install, AOT-compile, permissions
scripts/install.sh 192.168.1.42 navi.apk   # a given APK
```

The TV needs developer options → network debugging (or USB debugging) and accepts the computer's key once.

## One APK, remote access built in

`navi-v0.52.apk` (≈ 19 MB) is the same for every TV: the Swisscom box (32-bit), newer 64-bit boxes, friends' TVs. It
carries Tailscale's Go library for both ARM ABIs, compressed; Android extracts only the TV's own at install (≈ 16 MB).
Not signed in to the remote access — every TV at home — none of it is loaded or runs (docs/plugins.md → Tailscale).

For a friend's TV outside the home, reaching your Jellyfin through your tailnet:
1. Install Navi (adb as above, or Downloader with the code of „Auf anderem Fernseher installieren“).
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

`.github/workflows/build.yml` builds the APK on every push (artifact `navi-apk`, 14 days; it installs Go and the
pinned NDK, keeps Go's module and build caches between runs and runs the Go node's tests). A tag `v*` (e.g. `v0.25`)
publishes a GitHub release with `navi-v0.25.apk`. The workflow signs with
the secrets `NAVI_KEYSTORE_B64` (the release key, PKCS12, base64) and `NAVI_KEYSTORE_PASS`; without them the APK keeps
the throwaway debug signature of the runner and will not install over a release build.

## Signing key

- Release key: `~/.config/navi/navi-release.p12` on the maintainer's Mac (password in
  `~/.config/navi/release-signing.properties`, both mode 600) and as GitHub secrets. **Back it up** (e.g. in a
  password manager): without it, no future APK installs over the existing installations. A fork signs with its own
  key (`NAVI_KEYSTORE`, `NAVI_KEY_ALIAS`, `NAVI_KEYSTORE_PASS`) and `NAVI_LINEAGE=` (empty: `signing/lineage.bin`
  proves the rotation of this project's own keys).
- `signing/lineage.bin` (in the repo, certificates only) proves the rotation from the old debug key to the release
  key (APK Signature Scheme v3, `--rotation-min-sdk-version 28`). Installs that were signed with the debug key update
  without losing data (tested on the box 2026-11-21). Debug-signed builds no longer install over them.
- `scripts/sign.sh` re-signs the Gradle output; `scripts/deploy.sh` always uses it.
