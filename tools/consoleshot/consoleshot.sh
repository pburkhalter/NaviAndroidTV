#!/bin/sh
# Spielen: the consoles' product pictures (renderings 16-a1 and 17-a2b), made from the owner's freestanding
# renderings (2026-11-27) with macOS tools only (swiftc):
#   art/sources/<id>_render.png (the device and its controller on a transparent 1672 × 941 canvas)
#     → app/src/main/assets/sources/<id>_shot.png
# stage.swift places each on the page's stage with its floor shadow and reflection (ConsoleStage in ui/pages/Play.kt
# draws the haze behind it). The Tizen app copies the results (its design sync tool). Run after a new rendering:
#   tools/consoleshot/consoleshot.sh
set -e
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
swiftc -O tools/consoleshot/stage.swift -o "$tmp/stage" 2>/dev/null
out=app/src/main/assets/sources
for id in ps5 switch xbox; do
  "$tmp/stage" "art/sources/${id}_render.png" "$out/${id}_shot.png"
done
ls -l "$out"/*_shot.png
