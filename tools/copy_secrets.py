#!/usr/bin/env python3
"""Copies plugin logins from Navi on the Android box to Navi on a Samsung (Tizen) TV, without showing them.

The box hands the named secrets out over adb only (AdminReceiver `--es export`, docs/api.md → Provisioning); the TV
takes each plugin's secrets on its developer server (`POST http://<tv>:8765/plugin/<id>` with {"secrets": {…}}), which
answers only requests with this Mac's developer token (header X-Navi-Dev-Token, read from the file the Tizen repo's
scripts/deploy.sh made: ~/.config/navi-tizen/dev_token, or $NAVI_TIZEN_CERT/dev_token, or $NAVI_DEV_TOKEN_FILE; a
build without it has no developer server). That server speaks plain HTTP: run this on the home LAN only. Only names
and the plugins' status are printed, never a value or the token.

Spotify and PlayStation refresh tokens are never copied: both services rotate them, so two devices sharing one sign
each other out (seen on the Frame, 2026-11-28: „Anmeldung abgelaufen“ the next day). PlayStation gets the NPSSO only
(each device makes its own tokens from it); Jellyfin keeps the TV's own Quick Connect login.

    python3 -I tools/copy_secrets.py <tv-ip> --box <adb-serial> [--only homeassistant.token,…]
"""
import argparse
import json
import os
import shutil
import subprocess
import sys
import urllib.error
import urllib.request

NAMES = ["homeassistant.token", "psn.npsso", "nintendo.session", "samsungtv.token", "samsungtv.ipcontrol"]
DEV_HEADER = "X-Navi-Dev-Token"


def dev_token():
    """This Mac's token for the TV's developer server (the Tizen repo's tools/devtoken.py rule), from its file only."""
    f = os.environ.get("NAVI_DEV_TOKEN_FILE") or os.path.join(
        os.environ.get("NAVI_TIZEN_CERT") or os.path.join(os.path.expanduser("~"), ".config", "navi-tizen"), "dev_token")
    try:
        with open(f, encoding="ascii") as fh:
            token = "".join(fh.read().split())
    except (OSError, UnicodeDecodeError):
        token = ""
    if not token:
        sys.exit(f"no developer token in {f} (the Tizen repo's scripts/deploy.sh makes it)")
    return token


def adb_path():
    home = os.environ.get("ANDROID_HOME", "/opt/homebrew/share/android-commandlinetools")
    for p in (os.path.join(home, "platform-tools", "adb"), shutil.which("adb") or ""):
        if p and os.path.exists(p):
            return p
    sys.exit("adb not found (source scripts/env.sh)")


def export(serial, names):
    """The box's secrets as {name: value}; the broadcast's output never reaches the terminal."""
    out = subprocess.run(
        [adb_path(), "-s", serial, "shell", "am", "broadcast", "-a", "ch.pburkhalter.navitv.ADMIN",
         "-n", "ch.pburkhalter.navitv/.api.AdminReceiver", "--es", "export", ",".join(names)],
        capture_output=True, text=True, timeout=30)
    text = out.stdout
    start = text.find('data="')
    end = text.rfind('"')
    if out.returncode != 0 or start < 0 or end <= start + 6:
        sys.exit("the box gave no secrets (is its Navi new enough, and adb authorized?)")
    return json.loads(text[start + 6:end])


def main():
    a = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    a.add_argument("tv", help="the Tizen TV's address (its developer server on :8765)")
    a.add_argument("--box", default=os.environ.get("NAVI_BOX"), required="NAVI_BOX" not in os.environ,
                   help="the box's adb serial, e.g. 192.168.1.50:5555 (default: $NAVI_BOX)")
    a.add_argument("--only", default=",".join(NAMES), help="comma-separated secret names")
    args = a.parse_args()
    rotating = ("spotify.", "psn.refresh")
    names = [n.strip() for n in args.only.split(",") if n.strip() and not n.strip().startswith(rotating)]
    token = dev_token()
    secrets = export(args.box, names)
    by_plugin = {}
    for name, value in secrets.items():
        plugin, _, key = name.partition(".")
        by_plugin.setdefault(plugin, {})[key] = value
    for name in names:
        if name not in secrets:
            print(f"{name}: not on the box (skipped)")
    for plugin, values in by_plugin.items():
        body = json.dumps({"secrets": values}).encode()
        req = urllib.request.Request(f"http://{args.tv}:8765/plugin/{plugin}", data=body, method="POST",
                                     headers={DEV_HEADER: token, "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                p = json.load(r).get("plugin", {})
            print(f"{plugin}: {', '.join(sorted(values))} copied → {'ready' if p.get('ready') else 'not ready'}"
                  f" · {p.get('status', '')}")
        except urllib.error.HTTPError as e:
            print(f"{plugin}: refused ({e.code}: {e.read()[:200].decode('utf-8', 'replace')})")
        except OSError as e:
            print(f"{plugin}: TV not reached ({e})")


if __name__ == "__main__":
    main()
