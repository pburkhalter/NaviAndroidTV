#!/usr/bin/env bash
# Install Navi on an Android TV over adb.
#   scripts/install.sh <tv-ip[:port]> [navi.apk]   (without an APK: the latest GitHub release of $NAVI_REPO, via the
#                                                  gh CLI)
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/env.sh
PKG=ch.pburkhalter.navitv
dev="$1"; [[ "$dev" == *:* ]] || dev="$dev:5555"
apk="${2:-}"
"$ADB" connect "$dev" >/dev/null
if [ -z "$apk" ]; then
  tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
  gh release download --repo "${NAVI_REPO:-pburkhalter/NaviAndroidTV}" --pattern 'navi-v*.apk' --dir "$tmp"
  apk="$(ls "$tmp"/*.apk | head -1)"
fi
"$ADB" -s "$dev" install -r "$apk"
"$ADB" -s "$dev" shell cmd package compile -m speed -f "$PKG" >/dev/null || true
# Lets the local API bring Navi or an app to the front from the background (Android 12 BAL exemption).
"$ADB" -s "$dev" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow || true
"$ADB" -s "$dev" shell am start -n "$PKG/.MainActivity" >/dev/null
echo "Navi installed on $dev; the setup wizard is open on the TV."
