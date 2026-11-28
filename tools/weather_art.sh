#!/bin/sh
# Start's weather pictures (Zuhause's live card, docs/design.md → Start): the owner's default set without a
# town (2026-11-28), one per condition by day and by night, made with macOS tools only (sips):
#   art/weather/<id>.png (the originals, 1672 × 941; ids day-clear … night-thunder, data/WeatherArt.kt)
#     → app/src/main/assets/weather/<id>.jpg (960 × 540, JPEG 85)
# Own pictures replace single ids on a box (PUT /api/v1/weather/<id> or the phone page), never in the repo. The Tizen
# app copies the results (src/Navi/res/weather). Run after a new original:
#   tools/weather_art.sh
set -e
cd "$(dirname "$0")/.."
out=app/src/main/assets/weather
mkdir -p "$out"
for f in art/weather/*.png; do
  sips -s format jpeg -s formatOptions 85 -z 540 960 "$f" --out "$out/$(basename "$f" .png).jpg" >/dev/null
done
ls "$out" | wc -l
