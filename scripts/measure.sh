#!/usr/bin/env bash
# Measure a launcher on the TV box (DEVICE): cold/warm start (median of N), PSS, frame stats during D-pad moves, CPU.
#   scripts/measure.sh                         NaviAndroidTV
#   scripts/measure.sh com.applaunchr.tvlauncher com.applaunchr.tvlauncher/.MainActivity
#   Navi must run its AOT-compiled code (dexopt status=speed, see scripts/deploy.sh), else the numbers are not compared:
#   NAVI_UNCOMPILED=1 measures anyway.
set -euo pipefail
. "$(dirname "$0")/env.sh"

DEVICE="${DEVICE:-${NAVI_BOX:-}}"
if [ -z "$DEVICE" ]; then
  echo "No device: DEVICE=<box-ip>:5555 or DEVICE=emulator-5584 (or NAVI_BOX in scripts/local.env)" >&2; exit 1
fi
PKG="${1:-ch.pburkhalter.navitv}"
COMPONENT="${2:-$PKG/.MainActivity}"
N="${N:-5}"
a() { "$ADB" -s "$DEVICE" "$@"; }

median() { sort -n | awk '{v[NR]=$1} END {print v[int((NR+1)/2)]}'; }

echo "== $PKG"
dexopt="$(dexopt_status "$DEVICE" "$PKG")"
echo "dexopt: ${dexopt:-unknown}"
if [ "$PKG" = ch.pburkhalter.navitv ] && [ "$dexopt" != speed ] && [ -z "${NAVI_UNCOMPILED:-}" ]; then
  echo "Navi is not AOT-compiled (status=${dexopt:-unknown}): run scripts/deploy.sh (or cmd package compile -m speed -f), or NAVI_UNCOMPILED=1" >&2
  exit 1
fi
cold=()
for _ in $(seq "$N"); do
  a shell am force-stop "$PKG"
  sleep 1.5
  cold+=("$(a shell am start -W -n "$COMPONENT" | awk '/TotalTime/ {print $2}')")
  sleep 2
done
echo "cold start ms: ${cold[*]}  (median $(printf '%s\n' "${cold[@]}" | median))"

warm=()
for _ in $(seq "$N"); do
  # Bring the Swisscom home (Wingo) to the front, then come back.
  a shell am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null
  sleep 2
  warm+=("$(a shell am start -W -n "$COMPONENT" | awk '/TotalTime/ {print $2}')")
  sleep 1.5
done
echo "warm start ms: ${warm[*]}  (median $(printf '%s\n' "${warm[@]}" | median))"

sleep 3
a shell dumpsys meminfo "$PKG" | awk '/TOTAL PSS:/ {printf "PSS: %.1f MB\n", $3/1024} /Graphics:/ {printf "  graphics: %.1f MB\n", $2/1024} /Java Heap:/ {printf "  java heap: %.1f MB\n", $3/1024} /Native Heap:/ && NF==3 {printf "  native heap: %.1f MB\n", $3/1024}'

# Frame stats while moving focus.
a shell dumpsys gfxinfo "$PKG" reset >/dev/null
for k in RIGHT RIGHT RIGHT LEFT LEFT LEFT RIGHT LEFT; do
  a shell input keyevent "KEYCODE_DPAD_$k"
  sleep 0.45
done
sleep 1
a shell dumpsys gfxinfo "$PKG" | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile" | sed 's/^/  /'

# CPU while the fairy idles (first 20 s: full rate) and the process' share.
pid=$(a shell pidof "$PKG" | tr -d '\r')
if [ -n "$pid" ]; then
  a shell top -b -n 2 -d 3 -p "$pid" | awk -v p="$pid" '$1==p {cpu=$9} END {print "CPU (fairy flying/idle, % of one core): " cpu}'
fi
