#!/usr/bin/env bash
# A throw-away tailnet on the Mac for Navi's remote access (plugins/tailscale), without the owner's tailnet:
# Headscale (built from source) as coordination server on 127.0.0.1:8180, Tailscale's public DERP relays, and a
# peer node "media" (tools/tailnet_dev/peer) that serves the demo clips, a test picture and test downloads on its
# tailnet address. The emulator reaches Headscale as http://10.0.2.2:8180.
#   tools/tailnet_dev.sh up       build (first time), start both, print the peer's addresses and a key for Navi
#   tools/tailnet_dev.sh key      a new one-off pre-auth key for Navi (1 h)
#   tools/tailnet_dev.sh approve <login URL>   approve an interactive login (the QR code's URL: …/register/<id>)
#   tools/tailnet_dev.sh nodes    the tailnet's nodes
#   tools/tailnet_dev.sh down     stop both (the state stays)
#   tools/tailnet_dev.sh clean    down, then remove all state
# Then on the emulator (docs/plugins.md → Tailscale → Testing): plugins.tailscale.controlUrl = http://10.0.2.2:8180
# (phone page or navi_setup_input), then the key; the clips need `python3 -I tools/demo_media/demo_media.py fetch`.
# Everything lives in the repo's git-ignored build/: build/go/bin (headscale, the peer), build/tailnet-dev (state).
set -euo pipefail
cd "$(dirname "$0")/.."
. scripts/env.sh
HEADSCALE_VERSION=v0.29.7
D="$NAVI_ROOT/build/tailnet-dev"
HS="$GOBIN/headscale"
PEER="$GOBIN/navi-tailnet-peer"
CFG="$D/headscale/config.yaml"
PORT=8180

build() {
  [ -x "$HS" ] || go install "github.com/juanfont/headscale/cmd/headscale@$HEADSCALE_VERSION"
  [ -f tools/tailnet_dev/peer/go.sum ] || go mod tidy -C tools/tailnet_dev/peer
  go build -C tools/tailnet_dev/peer -o "$PEER" .
}

config() {
  mkdir -p "$D/headscale" "$D/peer"
  cat > "$CFG" <<EOF
# Written by tools/tailnet_dev.sh (Headscale $HEADSCALE_VERSION, a test tailnet; plain http on the loopback).
server_url: http://127.0.0.1:$PORT
listen_addr: 127.0.0.1:$PORT
metrics_listen_addr: 127.0.0.1:9190
grpc_listen_addr: 127.0.0.1:50443
grpc_allow_insecure: false
noise:
  private_key_path: $D/headscale/noise_private.key
prefixes:
  v4: 100.64.0.0/10
  v6: fd7a:115c:a1e0::/48
  allocation: sequential
derp:
  server:
    enabled: false
  urls:
    - https://controlplane.tailscale.com/derpmap/default
  auto_update_enabled: false
disable_check_updates: true
database:
  type: sqlite
  sqlite:
    path: $D/headscale/db.sqlite
    write_ahead_log: true
log:
  level: info
policy:
  mode: file
  path: ""
dns:
  magic_dns: true
  base_domain: tailnet.test
  override_local_dns: false
  nameservers:
    global: []
# Relative to the working directory (hs() runs there): macOS limits socket paths to 104 bytes.
unix_socket: hs.sock
unix_socket_permission: "0770"
logtail:
  enabled: false
taildrop:
  enabled: false
EOF
}

hs() { (cd "$D/headscale" && "$HS" -c config.yaml "$@"); }

running() { [ -f "$D/$1.pid" ] && kill -0 "$(cat "$D/$1.pid")" 2>/dev/null; }

user_id() {
  hs users create navi >/dev/null 2>&1 || true
  hs users list -o json | python3 -I -c 'import json,sys; print(next(u["id"] for u in json.load(sys.stdin) if u["name"] == "navi"))'
}

key() { hs preauthkeys create --user "$(user_id)" --expiration 1h -o json | python3 -I -c 'import json,sys; print(json.load(sys.stdin)["key"])'; }

up() {
  build
  [ -f "$CFG" ] || config
  if ! running headscale; then
    (cd "$D/headscale" && exec nohup "$HS" -c config.yaml serve) >"$D/headscale.log" 2>&1 & echo $! > "$D/headscale.pid"
    for _ in $(seq 1 50); do curl -fs "http://127.0.0.1:$PORT/health" >/dev/null 2>&1 && break; sleep 0.2; done
  fi
  if ! running peer; then
    local k=""; [ -f "$D/peer/tailscaled.state" ] || k="$(key)"
    nohup "$PEER" -dir "$D/peer" -control "http://127.0.0.1:$PORT" -key "$k" -media "$NAVI_ROOT/build/demo-media" \
      >"$D/peer.log" 2>&1 & echo $! > "$D/peer.pid"
    for _ in $(seq 1 100); do grep -q "ready:" "$D/peer.log" 2>/dev/null && break; sleep 0.3; done
  fi
  grep "ready:" "$D/peer.log" | tail -1 | sed 's/.*ready: /peer media: /'
  echo "Navi: controlUrl http://10.0.2.2:$PORT, key $(key)"
}

down() {
  for p in peer headscale; do
    if running "$p"; then kill "$(cat "$D/$p.pid")"; fi
    rm -f "$D/$p.pid"
  done
  echo "stopped"
}

case "${1:-}" in
  up) up ;;
  key) key ;;
  approve) user_id >/dev/null; hs auth register --auth-id "${2##*/}" --user navi ;;
  nodes) hs nodes list ;;
  down) down ;;
  clean) down; rm -rf "$D"; echo "removed $D" ;;
  *) sed -n '2,14p' "$0"; exit 1 ;;
esac
