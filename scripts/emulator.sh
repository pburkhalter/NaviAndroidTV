#!/usr/bin/env bash
# Android TV 12 emulator for UI work on the Mac (Apple Silicon): same version, resolution and density as the
# Swisscom box (1920×1080 @ 320). No Swisscom app, no HDMI-CEC, not representative for performance.
#   scripts/emulator.sh            start with a window (once), wait for boot, print the adb serial; the owner reviews
#                                  and drives it there (arrow keys = D-pad, Enter = OK, Esc = Back)
#   scripts/emulator.sh headless   start without a window (CI, agents)
#   scripts/emulator.sh stop       shut it down
#   PORT=5586 scripts/emulator.sh headless   a second, throw-away instance of the same device (read-only: nothing it
#                                  installs survives a restart) for a parallel agent; serial emulator-5586
# Then: DEVICE=emulator-5584 scripts/deploy.sh --no-build ; adb -s emulator-5584 exec-out screencap -p > shot.png
# One-time setup: scripts/setup.sh (Homebrew + Android SDK + the "NaviTV" device; see README "Develop on a Mac").
set -euo pipefail
. "$(dirname "$0")/env.sh"
R="$ANDROID_HOME"
PORT="${PORT:-5584}"
SERIAL=emulator-$PORT
# Further instances run read-only (the device's data belongs to the first one). The first one too when another
# instance already holds the device (it was started earlier): then nothing it installs survives its restart.
extra=(); [ "$PORT" = 5584 ] || extra=(-read-only)
if [ "$PORT" = 5584 ] && "$ADB" devices | grep -q '^emulator-'; then
  extra=(-read-only); echo "another emulator runs: emulator-5584 starts read-only (installs last until it stops)" >&2
fi
if [ "${1:-}" = "stop" ]; then "$ADB" -s $SERIAL emu kill >/dev/null 2>&1 || true; echo "stopped"; exit 0; fi
# The Mac's keyboard must reach the emulator (avdmanager creates TV devices with hw.keyboard=no): arrow keys = D-pad.
# Its mouse too: a TV device has no touch screen, so clicks in the window were dropped (Navi: click = OK).
CFG="$HOME/.android/avd/NaviTV.avd/config.ini"
[ -f "$CFG" ] && sed -i '' -e 's/^hw.keyboard=no$/hw.keyboard=yes/' -e 's/^hw.screen=no-touch$/hw.screen=multi-touch/' "$CFG"
if ! "$ADB" -s $SERIAL get-state >/dev/null 2>&1; then
  if [ "${1:-}" = "headless" ]; then view=(-no-window -gpu swiftshader_indirect); else view=(-gpu host); fi
  ANDROID_SDK_ROOT="$R" ANDROID_HOME="$R" nohup "$R/emulator/emulator" -avd NaviTV "${view[@]}" -no-audio -no-boot-anim \
    -no-snapshot-save ${extra[@]+"${extra[@]}"} -port "$PORT" >"/tmp/navi-emulator-$PORT.log" 2>&1 &
fi
for _ in $(seq 1 60); do
  [ "$("$ADB" -s $SERIAL shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ] && { echo "$SERIAL ready"; exit 0; }
  sleep 3
done
echo "emulator did not boot (see /tmp/navi-emulator-$PORT.log)" >&2; exit 1
