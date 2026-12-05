#!/bin/bash
# Google Play's TV screenshots (docs/release/play-store.md → Graphics): 1920×1080 JPEGs per language from the Play build
# with its demo content, into docs/release/graphics/screenshots/<lang>/. Like tools/readmeshots: a throw-away emulator
# instance only (its installs vanish), Navi installed and cleared first, demo data only — never a real account.
#   ./gradlew -Pnavi.play assembleRelease
#   PORT=5660 scripts/emulator.sh headless
#   adb -s emulator-5660 uninstall ch.pburkhalter.navitv; adb -s emulator-5660 install app/build/outputs/apk/release/app-release.apk
#   DEVICE=emulator-5660 tools/storeshots/storeshots.sh [de en]
# Spielen and Live-TV stay out of the pictures: the demo consoles carry other companies' names and devices, and the
# Play build has no live TV plugin (its guide is the demo's only).
set -euo pipefail
cd "$(dirname "$0")/../.."
. scripts/env.sh
case "${DEVICE:-}" in emulator-*) ;; *) echo "DEVICE must be an emulator instance (emulator-<port>)" >&2; exit 1 ;; esac
PKG=ch.pburkhalter.navitv
langs=("$@"); [ ${#langs[@]} -gt 0 ] || langs=(de en)
port=""
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"; [ -z "$port" ] || "$ADB" -s "$DEVICE" forward --remove tcp:$port >/dev/null 2>&1 || true' EXIT
adb() { "$ADB" -s "$DEVICE" "$@"; }
admin() { adb shell "am broadcast -a $PKG.ADMIN -n $PKG/.api.AdminReceiver $1" >/dev/null; }

(umask 077; adb shell am broadcast -a $PKG.ADMIN -n $PKG/.api.AdminReceiver --es client storeshots \
  | sed -n 's/.*data="\([A-Za-z0-9_-]*\)".*/\1/p' > "$tmp/token")
[ -s "$tmp/token" ] || { echo "no API token from $DEVICE (is Navi installed?)" >&2; exit 1; }
port=$(adb forward tcp:0 tcp:8765)
api() {
  local body=(); [ -z "${3:-}" ] || body=(-d "$3")
  curl -sk -o /dev/null -X "$1" "https://127.0.0.1:$port$2" -H "Authorization: Bearer $(cat "$tmp/token")" \
    -H 'Content-Type: application/json' ${body[@]+"${body[@]}"}
}
keys() { api POST /api/v1/keys "{\"keys\":[$1]}"; sleep "$2"; }
nav() { api POST /api/v1/navigate "$1"; sleep "${2:-3}"; }
shot() { adb exec-out screencap -p > "$tmp/shot.png"; sips -s format jpeg -s formatOptions 90 "$tmp/shot.png" --out "$out/$1.jpg" >/dev/null; }
restart() {
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 14
}

for lang in "${langs[@]}"; do
  out=docs/release/graphics/screenshots/$lang
  mkdir -p "$out"
  cfg='{"ui":{"startStyle":"cards","demo":true,"language":"'$lang'","navHide":["play"]},"setup":{"done":true},
"home":{"favorites":["light.living_room","cover.jalousie_wohnzimmer","climate.heizung_schlafzimmer",
"switch.kaffeemaschine","scene.filmabend","light.esstisch"]}}'
  admin "--es config '${cfg//$'\n'/}'"
  restart
  nav '{"home":true}' 1; keys '"down"' 3;                           shot 01-start
  nav '{"screen":"for_you"}';                                         shot 02-ansehen
  nav '{"itemId":"s0"}';                                              shot 03-serie
  nav '{"screen":"movies","view":"poster"}';                          shot 04-filme
  nav '{"screen":"music"}'; keys '"up"' 0.6; keys '"ok"' 3;          shot 05-musik
  nav '{"screen":"home","view":"overview"}';                          shot 06-zuhause
  nav '{"screen":"settings","category":"watch"}';                     shot 07-einstellungen
done
ls -l docs/release/graphics/screenshots/*
