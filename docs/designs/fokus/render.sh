#!/bin/sh
# Renders the mockups: run in docs/designs/fokus, e.g. ./render.sh start serien details musik (needs Google Chrome).
C="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
for n in "$@"; do
  "$C" --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --force-device-scale-factor=1 \
    --window-size=1920,1080 --virtual-time-budget=4000 --screenshot="$PWD/$n.png" "file://$PWD/$n.html" >/dev/null 2>&1
  echo "$n.png"
done
