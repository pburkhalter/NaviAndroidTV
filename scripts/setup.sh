#!/usr/bin/env bash
# One-time setup of the build tools and the Android TV emulator on a Mac. Safe to run again (only adds what is missing).
#   scripts/setup.sh
# Installs with Homebrew (removable with `brew uninstall …`): openjdk@17 (keg-only, not on PATH),
# android-commandlinetools (the SDK under /opt/homebrew/share/android-commandlinetools), android-platform-tools (adb),
# go (plugins/tailscale's Go node, part of every build). Then into that SDK: platform 36, build-tools, the emulator and
# the Android TV 12 image (same Android version, 1920×1080 and density 320 as the Swisscom box), the NDK pinned in
# scripts/env.sh (the Go node's C toolchain, ≈ 3 GB) and the virtual device "NaviTV"
# (~/.android/avd). Go's own downloads and caches go to the repo's git-ignored build/go (scripts/env.sh).
# Native on purpose, not Docker: Docker on macOS has no hardware virtualisation for the Android emulator.
# The other scripts find these tools through scripts/env.sh (same paths; keep both in sync).
set -euo pipefail
cd "$(dirname "$0")/.."
command -v brew >/dev/null || { echo "Homebrew is needed: https://brew.sh" >&2; exit 1; }

for f in openjdk@17 android-commandlinetools android-platform-tools go; do
  brew list "$f" >/dev/null 2>&1 || brew install "$f"
done
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
R=/opt/homebrew/share/android-commandlinetools
. scripts/env.sh   # NAVI_NDK_VERSION
SDKM="$R/cmdline-tools/latest/bin/sdkmanager"
case "$(uname -m)" in arm64) ABI=arm64-v8a ;; *) ABI=x86 ;; esac
IMAGE="system-images;android-31;android-tv;$ABI"
yes | "$SDKM" --sdk_root="$R" --licenses >/dev/null 2>&1 || true
"$SDKM" --sdk_root="$R" "platform-tools" "platforms;android-36" "build-tools;36.1.0" "emulator" "$IMAGE" \
  "ndk;$NAVI_NDK_VERSION" >/dev/null

# The build finds the SDK through local.properties (git-ignored).
[ -f local.properties ] || echo "sdk.dir=$R" > local.properties

AVD="$HOME/.android/avd/NaviTV.avd"
if [ ! -d "$AVD" ]; then
  echo no | "$R/cmdline-tools/latest/bin/avdmanager" create avd -n NaviTV -k "$IMAGE" -d tv_1080p >/dev/null 2>&1 || true
fi
# the Mac's keyboard and mouse drive the emulator (a TV device has neither a keyboard nor a touch screen for clicks)
sed -i '' -e 's/^hw.keyboard=no$/hw.keyboard=yes/' -e 's/^hw.screen=no-touch$/hw.screen=multi-touch/' "$AVD/config.ini"
echo "ready: scripts/emulator.sh   ·   DEVICE=emulator-5584 scripts/deploy.sh"
