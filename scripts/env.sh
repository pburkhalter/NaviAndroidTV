# Tool locations for the scripts (sourced, not run): JDK 17 for Gradle, the Android SDK and adb.
#   . scripts/env.sh                         (scripts that cd to the repo first)
#   . "$(dirname "$0")/env.sh"               (from scripts/, without a cd)
# The defaults are where scripts/setup.sh installs them (README "Develop on a Mac"); JAVA_HOME, ANDROID_HOME and ADB
# set beforehand win.

# Gradle needs JDK 17: JAVA_HOME, else the macOS registry, else Homebrew's keg-only openjdk@17.
if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
  [ -n "$JAVA_HOME" ] || JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
fi
export JAVA_HOME
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"

# Every build (plugins/tailscale's Go node, tsnet): Homebrew's go and the NDK pinned here (scripts/setup.sh installs
# this version into the SDK). Everything Go downloads or builds stays in the repo's git-ignored build/go
# (module cache, build cache, headscale and the dev peer of tools/tailnet_dev.sh): nothing in ~. GOTOOLCHAIN=local:
# a module that wants a newer Go fails loudly instead of downloading one.
NAVI_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")/.." && pwd)"
export NAVI_NDK_VERSION=29.0.14206865
export NAVI_NDK="$ANDROID_HOME/ndk/$NAVI_NDK_VERSION"
export GOPATH="$NAVI_ROOT/build/go" GOBIN="$NAVI_ROOT/build/go/bin" GOMODCACHE="$NAVI_ROOT/build/go/pkg/mod"
export GOCACHE="$NAVI_ROOT/build/go/cache" GOFLAGS=-modcacherw GOTOOLCHAIN=local
if ! command -v go >/dev/null 2>&1 && [ -x /opt/homebrew/bin/go ]; then PATH="/opt/homebrew/bin:$PATH"; fi
# Per-developer settings that stay out of the repo: scripts/local.env (git-ignored) is sourced when it exists, e.g.
#   NAVI_BOX=192.168.1.50:5555                    # the TV box's adb address: deploy.sh and measure.sh without DEVICE
#   : "${JELLYFIN_URL:=http://192.168.1.20:8096}"  # tools/jellyfin_check.sh, tools/emulator_jellyfin.sh
# (the `: "${X:=…}"` form keeps a value set on the command line).
if [ -f "$NAVI_ROOT/scripts/local.env" ]; then . "$NAVI_ROOT/scripts/local.env"; fi
# adb: ADB, else the one on PATH, else Homebrew's (android-platform-tools), else the SDK's own.
if [ -z "${ADB:-}" ]; then
  if command -v adb >/dev/null 2>&1; then ADB="$(command -v adb)"
  elif [ -x /opt/homebrew/bin/adb ]; then ADB=/opt/homebrew/bin/adb
  else ADB="$ANDROID_HOME/platform-tools/adb"
  fi
fi

# The compiled-code state of package $2 on device $1 ("speed", "speed-profile", "run-from-apk", …; "" when unknown).
# Start times measured without compiled code are meaningless (about a quarter of the start is class verification).
# awk reads the whole dump: an early `exit` would close the pipe while `tr` still writes (Navi is rarely the last
# package), and under `set -o pipefail` that SIGPIPE (141) ends the calling script silently.
dexopt_status() {
  "$ADB" -s "$1" shell dumpsys package dexopt 2>/dev/null | tr -d '\r' \
    | awk -v p="[$2]" '$1 == p {f = 1; next} f && /^  \[/ {f = 0} f && s == "" && match($0, /status=[a-z-]+/) {s = substr($0, RSTART + 7, RLENGTH - 7)} END {print s}' \
    || true
}
