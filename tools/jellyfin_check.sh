#!/usr/bin/env bash
# Live check of the Jellyfin plugin against a real server (docs/plugins.md → Jellyfin), from the Mac.
#   tools/jellyfin_check.sh           public info, then the plugin's own calls (LiveServerTest) with the token:
#                                     items, genres, details, seasons, episodes, next up, search, PlaybackInfo with
#                                     the box's DeviceProfile, the stream / HLS playlists and a subtitle (read only)
#   tools/jellyfin_check.sh --write   … also toggles a favourite (restored) and reports a playback at the item's
#                                     saved position (resume point kept; it moves up in "Weiterschauen")
#   tools/jellyfin_check.sh login     Quick Connect: shows a code, you confirm it in a Jellyfin app, the token
#                                     goes into the token file (mode 600). The token is never printed.
# Env: JELLYFIN_URL (required, e.g. http://192.168.1.20:8096; scripts/local.env may set it),
#      JELLYFIN_TOKEN_FILE (default ~/.config/navi/jellyfin_token),
#      JELLYFIN_DEVICE_ID (default navicheck: the Mac shows up as its own Jellyfin device).
#      JELLYFIN_QC_WAIT (seconds the login waits for the confirmation, default 300; the server drops codes after ~10 min).
# The summary (it names titles of the library) stays local: plugins/jellyfin/build/jellyfin-check.txt.
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/env.sh

[ -n "${JELLYFIN_URL:-}" ] || { echo "JELLYFIN_URL is not set (e.g. JELLYFIN_URL=http://192.168.1.20:8096)" >&2; exit 1; }
export JELLYFIN_URL
export JELLYFIN_TOKEN_FILE="${JELLYFIN_TOKEN_FILE:-$HOME/.config/navi/jellyfin_token}"
export JELLYFIN_DEVICE_ID="${JELLYFIN_DEVICE_ID:-navicheck}"

if [ "${1:-}" = "login" ]; then
  mkdir -p "$(dirname "$JELLYFIN_TOKEN_FILE")"
  python3 -I - <<'PY'
import json, os, time, urllib.error, urllib.parse, urllib.request
url = os.environ["JELLYFIN_URL"].rstrip("/")
path = os.path.expanduser(os.environ["JELLYFIN_TOKEN_FILE"])
auth = 'MediaBrowser Client="Navi", Device="TV-Box", DeviceId="%s", Version="1"' % os.environ["JELLYFIN_DEVICE_ID"]

def call(method, p, body=None):
    req = urllib.request.Request(url + p, method=method, data=None if body is None else json.dumps(body).encode(),
                                 headers={"Authorization": auth, "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=10) as r:
        return json.loads(r.read() or b"{}")

init = call("POST", "/QuickConnect/Initiate", {})
print("Quick Connect code: %s  (Jellyfin → Settings → Quick Connect, within %d minutes)" % (init["Code"], int(os.environ.get("JELLYFIN_QC_WAIT", "300")) // 60), flush=True)
until = time.time() + int(os.environ.get("JELLYFIN_QC_WAIT", "300"))
while time.time() < until:
    time.sleep(2)
    try:
        ok = call("GET", "/QuickConnect/Connect?secret=" + urllib.parse.quote(init["Secret"])).get("Authenticated")
    except urllib.error.HTTPError as e:
        if e.code == 404:  # the server dropped the request (it keeps codes only a few minutes)
            raise SystemExit("code expired")
        raise
    if ok:
        r = call("POST", "/Users/AuthenticateWithQuickConnect", {"Secret": init["Secret"]})
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w") as f:
            f.write(r["AccessToken"])
        print("Signed in as %s; token stored in %s" % (r["User"]["Name"], path))
        break
else:
    raise SystemExit("code expired")
PY
  exit 0
fi

[ "${1:-}" = "--write" ] && export JELLYFIN_CHECK_WRITE=1

# Without a token: the server, its version and whether Quick Connect is on.
curl -fsS -m 10 "$JELLYFIN_URL/System/Info/Public" | python3 -I -c \
  'import json,sys; d=json.load(sys.stdin); print("server %s, Jellyfin %s" % (d["ServerName"], d["Version"]))'
echo "Quick Connect enabled: $(curl -fsS -m 10 "$JELLYFIN_URL/QuickConnect/Enabled")"

if [ ! -s "$JELLYFIN_TOKEN_FILE" ]; then
  echo "No token file $JELLYFIN_TOKEN_FILE: run tools/jellyfin_check.sh login (or write a token for Navi into it)." >&2
  exit 1
fi

report=plugins/jellyfin/build/jellyfin-check.txt
rm -f "$report"
status=0
./gradlew -q :plugins:jellyfin:testReleaseUnitTest --tests '*LiveServerTest*' --rerun || status=$?
[ -f "$report" ] && cat "$report"
[ "$status" = 0 ] || echo "LiveServerTest failed (details: plugins/jellyfin/build/reports/tests/testReleaseUnitTest/index.html)" >&2
exit "$status"
