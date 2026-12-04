#!/bin/sh
# Renders the mockups: run in docs/designs/fokus, e.g. ./render.sh start serien details musik (needs Google Chrome).
# SIZE=w,h and SCALE=n change the window (default 1920,1080 at 1), e.g. SIZE=390,844 SCALE=2 for the phone page.
C="/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
for n in "$@"; do
  "$C" --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --force-device-scale-factor="${SCALE:-1}" \
    --window-size="${SIZE:-1920,1080}" --virtual-time-budget=4000 --screenshot="$PWD/$n.png" "file://$PWD/$n.html" >/dev/null 2>&1
  echo "$n.png"
done
