#!/bin/bash
# The README's pictures (docs/media/<page>.png, teaser.gif) from a running Navi with demo
# data, with macOS tools only (swiftc): png8.swift makes 256-colour PNGs 1280 wide, mp4gif.swift the teaser GIF from
# a screenrecord video. Use a throw-away emulator instance without logins (README → Develop on a Mac): the script sets
# live cards, demo data, German and Zuhause favourites there, points the plugins at 127.0.0.1 (nothing answers there:
# the pictures show demo data only) and restarts Navi.
#   DEVICE=emulator-5594 tools/readmeshots/readmeshots.sh [shots|teaser]   (both without an argument)
set -euo pipefail
cd "$(dirname "$0")/../.."
. scripts/env.sh
case "${DEVICE:-}" in emulator-*) ;; *) echo "DEVICE must be an emulator instance (emulator-<port>)" >&2; exit 1 ;; esac
PKG=ch.pburkhalter.navitv
mode="${1:-all}"
out=docs/media
port=""
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"; [ -z "$port" ] || "$ADB" -s "$DEVICE" forward --remove tcp:$port >/dev/null 2>&1 || true' EXIT
adb() { "$ADB" -s "$DEVICE" "$@"; }
swiftc -O tools/readmeshots/png8.swift -o "$tmp/png8" 2>/dev/null
swiftc -O tools/readmeshots/mp4gif.swift -o "$tmp/mp4gif" 2>/dev/null

# The config through the adb-only admin receiver (it may set the plugins' addresses), then an API client for this run
# (the token stays in $tmp) on a free local port.
cfg='{"ui":{"startStyle":"cards","demo":true,"language":"de"},"setup":{"done":true},
"plugins":{"jellyfin":{"url":"http://127.0.0.1:8096"},"homeassistant":{"url":"http://127.0.0.1:8123"},
"samsungtv":{"host":"127.0.0.1"}},"home":{"favorites":["light.living_room","cover.jalousie_wohnzimmer",
"climate.heizung_schlafzimmer","switch.kaffeemaschine","scene.filmabend","light.esstisch"]}}'
adb shell "am broadcast -a $PKG.ADMIN -n $PKG/.api.AdminReceiver --es config '${cfg//$'\n'/}'" >/dev/null
(umask 077; adb shell am broadcast -a $PKG.ADMIN -n $PKG/.api.AdminReceiver --es client readmeshots \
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
shot() { adb exec-out screencap -p > "$tmp/shot.png"; "$tmp/png8" "$tmp/shot.png" "$out/$1.png" 1280; }
# A fresh process: no page remembers a focus, and the language applies. The prebuild needs ~10 s after start.
restart() {
  adb shell am force-stop $PKG; sleep 1
  adb shell am start -W -n $PKG/.MainActivity >/dev/null; sleep 12
}

if [ "$mode" != teaser ]; then
  restart
  nav '{"home":true}' 1; keys '"down"' 3;                           shot start
  nav '{"screen":"for_you"}';                                         shot ansehen
  nav '{"itemId":"s0"}';                                              shot serie
  nav '{"screen":"movies","view":"poster"}';                          shot filme
  nav '{"screen":"music"}'; keys '"up"' 0.6; keys '"ok"' 3;          shot musik
  nav '{"screen":"play"}'; keys '"right"' 3;                          shot spielen
  nav '{"screen":"home","view":"overview"}';                          shot zuhause
  nav '{"screen":"settings","category":"watch"}';                     shot einstellungen
fi

if [ "$mode" != shots ]; then
  restart
  adb shell rm -f /sdcard/navi-teaser.mp4
  adb shell screenrecord --size 1280x720 --bit-rate 16000000 --time-limit 40 /sdcard/navi-teaser.mp4 &
  rec=$!
  sleep 2.4                     # Start, nothing selected, the fairy hovers
  keys '"down"' 0.9             # the Ansehen card
  nav '{"screen":"for_you"}' 1.5
  keys '"back","back"' 0.9      # the tabs, then Start
  keys '"right","right"' 0.8    # the Spielen card
  keys '"ok"' 1.5               # Spielen: the PS5 in the scene
  keys '"right"' 1.5            # the Switch
  keys '"back"' 0.8
  keys '"right"' 0.7            # the Zuhause card
  keys '"ok"' 1.5               # Zuhause with its favourites
  keys '"back","back"' 1.2
  adb shell pkill -INT screenrecord
  wait $rec || true
  sleep 1
  adb pull /sdcard/navi-teaser.mp4 "$tmp/teaser.mp4" >/dev/null
  adb shell rm -f /sdcard/navi-teaser.mp4
  "$tmp/mp4gif" "$tmp/teaser.mp4" "$out/teaser.gif" 960 12.5 1.7
fi
ls -l "$out"
