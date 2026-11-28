#!/usr/bin/env python3
"""Create (or reuse) the non-admin Home Assistant user "Navi TV", mint a long-lived token for it and hand the token
straight to the TV box via adb. The token is never printed or written to disk.

Usage: python3 -I tools/ha_provision.py --ha http://192.168.1.20:8123 --device 192.168.1.50:5555
                                        [--admin-token-file ~/.config/navi/ha_admin_token]
Needs a Home Assistant admin token in that file (only used to create the user / set its password).
"""
import argparse
import base64
import json
import os
import secrets
import socket
import struct
import subprocess
import urllib.parse
import urllib.request

USER_NAME = "Navi TV"
USERNAME = "navi-tv"


class WS:
    """Minimal plain-text WebSocket client (HA on the LAN, ws://)."""

    def __init__(self, url):
        u = urllib.parse.urlparse(url)
        self.sock = socket.create_connection((u.hostname, u.port or 80), timeout=10)
        key = base64.b64encode(secrets.token_bytes(16)).decode()
        req = (f"GET {u.path} HTTP/1.1\r\nHost: {u.hostname}:{u.port}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
               f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n")
        self.sock.sendall(req.encode())
        head = b""
        while b"\r\n\r\n" not in head:
            head += self.sock.recv(1)
        if b" 101 " not in head.split(b"\r\n")[0]:
            raise RuntimeError("websocket upgrade failed")
        self.next_id = 1

    def _recv_exact(self, n):
        b = b""
        while len(b) < n:
            c = self.sock.recv(n - len(b))
            if not c:
                raise RuntimeError("closed")
            b += c
        return b

    def recv(self):
        while True:
            b0, b1 = self._recv_exact(2)
            op = b0 & 0x0F
            n = b1 & 0x7F
            if n == 126:
                n = struct.unpack(">H", self._recv_exact(2))[0]
            elif n == 127:
                n = struct.unpack(">Q", self._recv_exact(8))[0]
            data = self._recv_exact(n)
            if op == 1:
                return json.loads(data.decode())
            if op == 8:
                raise RuntimeError("closed by server")

    def send(self, obj):
        data = json.dumps(obj).encode()
        mask = secrets.token_bytes(4)
        hdr = bytes([0x81])
        n = len(data)
        if n < 126:
            hdr += bytes([0x80 | n])
        elif n < 65536:
            hdr += bytes([0x80 | 126]) + struct.pack(">H", n)
        else:
            hdr += bytes([0x80 | 127]) + struct.pack(">Q", n)
        self.sock.sendall(hdr + mask + bytes(b ^ mask[i % 4] for i, b in enumerate(data)))

    def auth(self, token):
        assert self.recv()["type"] == "auth_required"
        self.send({"type": "auth", "access_token": token})
        r = self.recv()
        if r["type"] != "auth_ok":
            raise RuntimeError("auth failed")

    def call(self, msg):
        msg = dict(msg, id=self.next_id)
        self.next_id += 1
        self.send(msg)
        while True:
            r = self.recv()
            if r.get("id") == msg["id"]:
                if not r.get("success", False):
                    raise RuntimeError(f"{msg['type']}: {r.get('error')}")
                return r.get("result")


def post_json(url, obj):
    req = urllib.request.Request(url, json.dumps(obj).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=10) as r:
        return json.load(r)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--ha", required=True, help="Home Assistant's address, e.g. http://192.168.1.20:8123")
    ap.add_argument("--admin-token-file", default=os.path.expanduser("~/.config/navi/ha_admin_token"))
    ap.add_argument("--device", required=True, help="the box's adb serial, e.g. 192.168.1.50:5555")
    ap.add_argument("--adb", default="/opt/homebrew/bin/adb")
    a = ap.parse_args()
    ws_url = a.ha.replace("http", "ws", 1) + "/api/websocket"
    admin_token = open(a.admin_token_file).read().strip()
    # The token's client: the box's address (HA lists the token under it).
    client_id = "http://%s/" % a.device.rsplit(":", 1)[0]

    admin = WS(ws_url)
    admin.auth(admin_token)
    users = admin.call({"type": "config/auth/list"})
    user = next((u for u in users if u.get("name") == USER_NAME), None)
    password = secrets.token_urlsafe(24)
    if user is None:
        user = admin.call({"type": "config/auth/create", "name": USER_NAME, "group_ids": ["system-users"], "local_only": True})["user"]
        admin.call({"type": "config/auth_provider/homeassistant/create", "user_id": user["id"], "username": USERNAME, "password": password})
        print(f"created user '{USER_NAME}' (non-admin, local only)")
    else:
        admin.call({"type": "config/auth_provider/homeassistant/admin_change_password", "user_id": user["id"], "password": password})
        print(f"reusing user '{USER_NAME}', password rotated")

    # Log in as the new user (login flow), then mint a long-lived token over its own websocket session.
    flow = post_json(a.ha + "/auth/login_flow", {"client_id": client_id, "handler": ["homeassistant", None], "redirect_uri": client_id})
    res = post_json(a.ha + f"/auth/login_flow/{flow['flow_id']}", {"client_id": client_id, "username": USERNAME, "password": password})
    if res.get("type") != "create_entry":
        raise SystemExit(f"login failed: {res.get('errors')}")
    form = urllib.parse.urlencode({"grant_type": "authorization_code", "code": res["result"], "client_id": client_id}).encode()
    with urllib.request.urlopen(urllib.request.Request(a.ha + "/auth/token", form), timeout=10) as r:
        session = json.load(r)
    del password

    me = WS(ws_url)
    me.auth(session["access_token"])
    # Replace an earlier "Navi TV-Box" token of this user (names must be unique).
    tokens = me.call({"type": "auth/refresh_tokens"})
    for t in tokens:
        if t.get("type") == "long_lived_access_token" and t.get("client_name") == "Navi TV-Box":
            me.call({"type": "auth/delete_refresh_token", "refresh_token_id": t["id"]})
    token = me.call({"type": "auth/long_lived_access_token", "client_name": "Navi TV-Box", "lifespan": 3650})

    r = subprocess.run([a.adb, "-s", a.device, "shell", "am", "broadcast", "-a", "ch.pburkhalter.navitv.ADMIN",
                        "-n", "ch.pburkhalter.navitv/.api.AdminReceiver", "--es", "secret", "homeassistant.token", "--es", "value", token],
                       capture_output=True, text=True)
    del token
    print("token handed to the box" if "result=1" in r.stdout else "adb broadcast failed")

    # Last: drop the login sessions (this closes our own websocket, which is fine). Only the long-lived token stays.
    try:
        for t in tokens:
            if t.get("client_id") == client_id and t.get("type") == "normal":
                me.call({"type": "auth/delete_refresh_token", "refresh_token_id": t["id"]})
    except RuntimeError:
        pass


if __name__ == "__main__":
    main()
