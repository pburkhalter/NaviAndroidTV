#!/usr/bin/env bash
# Build the release APK, install it on the TV box (DEVICE), AOT-compile it and grant what the launcher needs.
#   scripts/deploy.sh            build + install
#   scripts/deploy.sh --start    … and start the launcher
#   scripts/deploy.sh --no-build install the last build
set -euo pipefail
cd "$(dirname "$0")/.."

. scripts/env.sh
DEVICE="${DEVICE:-${NAVI_BOX:-}}"
if [ -z "$DEVICE" ]; then
  echo "No device: DEVICE=<box-ip>:5555 or DEVICE=emulator-5584 (or NAVI_BOX in scripts/local.env)" >&2; exit 1
fi
PKG=ch.pburkhalter.navitv

build=1
start=0
for a in "$@"; do
  case "$a" in
    --start) start=1 ;;
    --no-build) build=0 ;;
  esac
done

case "$DEVICE" in *:*) "$ADB" connect "$DEVICE" >/dev/null ;; esac   # network devices only (not the emulator)
BUILT=app/build/outputs/apk/release/app-release.apk
APK=app/build/outputs/apk/navi.apk

if [ "$build" = 1 ]; then
  ./gradlew -q assembleRelease
fi
[ -f "$BUILT" ] || { echo "no APK: $BUILT" >&2; exit 1; }
# Navi's release key (the box rejects the debug signature since the key rotation).
scripts/sign.sh "$BUILT" "$APK"
ls -l "$APK" | awk '{printf "APK: %.0f KB\n", $5/1024}'

"$ADB" -s "$DEVICE" install -r "$APK" >/dev/null
# Full AOT: no JIT warm-up, no interpreter jank on the A53 cores. "Success" alone does not mean it is in use (seen on
# a read-only emulator: the code went to dalvik-cache, the app still ran from the APK), so the dexopt state is shown.
echo "compile: $("$ADB" -s "$DEVICE" shell cmd package compile -m speed -f "$PKG" | tr -d '\r')"
echo "dexopt: $(dexopt_status "$DEVICE" "$PKG")"
# Lets the local API bring the launcher or an app to the front from the background (Android 12 BAL exemption).
"$ADB" -s "$DEVICE" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow
echo "installed $PKG on $DEVICE"

if [ "$start" = 1 ]; then
  "$ADB" -s "$DEVICE" shell am start -W -n "$PKG/.MainActivity" | grep -E "TotalTime|Status"
fi
