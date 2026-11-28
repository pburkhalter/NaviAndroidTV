#!/usr/bin/env bash
# Signs Navi in the emulator in to Jellyfin with the Mac's token (from `tools/jellyfin_check.sh login`, confirmed once
# by Quick Connect), so the emulator shows the real library. The token goes from its file straight into
# the adb-only admin receiver; it is never printed.
#   DEVICE=emulator-5584 tools/emulator_jellyfin.sh
# Env: JELLYFIN_URL (required; scripts/local.env may set it), JELLYFIN_TOKEN_FILE (default ~/.config/navi/jellyfin_token).
set -euo pipefail
. "$(dirname "$0")/../scripts/env.sh"
DEVICE="${DEVICE:-emulator-5584}"
URL="${JELLYFIN_URL:?JELLYFIN_URL is not set (e.g. http://192.168.1.20:8096)}"
TOKEN_FILE="${JELLYFIN_TOKEN_FILE:-$HOME/.config/navi/jellyfin_token}"
[ -s "$TOKEN_FILE" ] || { echo "No token in $TOKEN_FILE: run tools/jellyfin_check.sh login first." >&2; exit 1; }
# The token belongs to the device "navicheck" (the check tool's); the emulator uses the same device id.
AUTH="MediaBrowser Client=\"Navi\", Device=\"TV-Box\", DeviceId=\"navicheck\", Version=\"1\", Token=\"$(cat "$TOKEN_FILE")\""
USER_ID="$(curl -fsS -m 10 -H "Authorization: $AUTH" "$URL/Users/Me" | python3 -I -c 'import json,sys; print(json.load(sys.stdin)["Id"])')"
RECEIVER=(am broadcast -a ch.pburkhalter.navitv.ADMIN -n ch.pburkhalter.navitv/.api.AdminReceiver)
"$ADB" -s "$DEVICE" shell "${RECEIVER[*]} --es secret jellyfin.token --es value '$(cat "$TOKEN_FILE")'" >/dev/null
"$ADB" -s "$DEVICE" shell "${RECEIVER[*]} --es config '{\"plugins\":{\"jellyfin\":{\"url\":\"$URL\",\"userId\":\"$USER_ID\",\"deviceId\":\"navicheck\"}}}'" >/dev/null
"$ADB" -s "$DEVICE" shell am force-stop ch.pburkhalter.navitv
echo "Jellyfin set up in $DEVICE ($URL); restart Navi to load it."
