#!/usr/bin/env bash
# Builds libnavitailnet.so (Navi's tailnet node: Go + tsnet, plugins/tailscale/go) per ABI into <out>/<abi>/.
#   plugins/tailscale/go/build.sh <out-dir> [abi …]      default ABIs: armeabi-v7a arm64-v8a x86_64
# Gradle runs it for every build (plugins/tailscale/build.gradle.kts, task buildTailnetLibrary).
# Tools: Homebrew's go and the pinned NDK (scripts/setup.sh installs both, scripts/env.sh finds them); every download
# and build cache stays in the repo's git-ignored build/go.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
. "$here/../../../scripts/env.sh"
out="$1"; shift
abis=("$@"); [ ${#abis[@]} -gt 0 ] || abis=(armeabi-v7a arm64-v8a x86_64)
command -v go >/dev/null || { echo "build.sh: Go is missing (scripts/setup.sh)" >&2; exit 1; }
[ -d "$NAVI_NDK" ] || { echo "build.sh: NDK $NAVI_NDK_VERSION is missing (scripts/setup.sh)" >&2; exit 1; }
case "$(uname -s)" in Darwin) host=darwin-x86_64 ;; *) host=linux-x86_64 ;; esac
bin="$NAVI_NDK/toolchains/llvm/prebuilt/$host/bin"

# Only what a proxy node needs (measured on armeabi-v7a: 15.4 MB for the first four, 15.9 MB with all):
# userspace networking (netstack), MagicDNS names (dns), the state notifications (ipnbus), direct paths through NATs
# (nattraversal, +0.4 MB portmapper for UPnP/NAT-PMP routers: relayed DERP traffic is far slower on a 32-bit CPU),
# the cached netmap for a quick reconnect after the idle stop (cachenetmap, 54 KB), subnet routes (useroutes) and the
# health warnings of the status line (health, 93 KB). Everything else is left out, among it logtail: no logs go to
# log.tailscale.com. See docs/plugins.md → Tailscale.
# (licenses.sh reads this line.)
FEATURES="netstack,dns,ipnbus,nattraversal,portmapper,cachenetmap,useroutes,health"
TAGS="$(go run -C "$here" tailscale.com/cmd/featuretags --min --add="$FEATURES")"

for abi in "${abis[@]}"; do
  arm=()
  case "$abi" in
    armeabi-v7a) goarch=arm; cc=armv7a-linux-androideabi29-clang; arm=(GOARM=7) ;;
    arm64-v8a)   goarch=arm64; cc=aarch64-linux-android29-clang ;;
    x86_64)      goarch=amd64; cc=x86_64-linux-android29-clang ;;
    *) echo "build.sh: unknown ABI $abi" >&2; exit 1 ;;
  esac
  mkdir -p "$out/$abi"
  # -s -w: no symbol table and DWARF; -trimpath and an empty build id: the same sources give the same bytes.
  # 16 KB pages: Android 15+ devices may use them (harmless on 4 KB ones).
  env CGO_ENABLED=1 GOOS=android GOARCH="$goarch" ${arm[@]+"${arm[@]}"} CC="$bin/$cc" \
    go build -C "$here" -trimpath -buildmode=c-shared -tags "$TAGS" \
      -ldflags "-s -w -buildid= -extldflags=-Wl,-z,max-page-size=16384" -o "$out/$abi/libnavitailnet.so" .
  rm -f "$out/$abi/libnavitailnet.h"
done
