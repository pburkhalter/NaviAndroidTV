#!/usr/bin/env python3
"""Import the design repo's tokens and art into Navi (docs/design.md → Tokens).

Usage: python3 -I tools/design_sync.py [design-repo]      (default: ~/Development/Navi/Design)

Reads design-system/tokens.json, design-system/pages.json (Start's card crops) and design-system/assets/, writes
  art/design/<name>.jpg                          the originals, as the design repo has them
  app/src/main/assets/designs/clear/<name>.jpg          page art at display size (1280 x 720, centre crop): the launcher
                                                 bakes it at 24 % into each page's background
  app/src/main/assets/designs/clear/start_<key>.jpg     Start's tall cards, cropped like render.py crops them
  app/src/main/assets/designs/clear/design.json         tokens + art mapping (the launcher's design file; start_art: which
                                                 art each Start card shows, for the live cards' stage)
Navi's own token groups that the design's tokens.json does not have (yet), `colors` and `radii` (render.py writes those
values as literals) and `look` (Klar's words where shared code draws per design), are kept from the existing
design.json; once the design repo defines them, its values win.
Needs only macOS `sips` (no Python packages). The design repo is read-only for us: nothing is written there.
"""
import json
import math
import os
import shutil
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DESIGN = os.path.expanduser(sys.argv[1] if len(sys.argv) > 1 else "~/Development/Navi/Design")
ORIGINALS = os.path.join(ROOT, "art", "design")
OUT = os.path.join(ROOT, "app", "src", "main", "assets", "designs", "clear")

# The art render.py places every image in (1672 x 941, "slice"), and what Start's cards show of it.
ART_W, ART_H = 1672, 941
PAGE_W, PAGE_H = 1280, 720
# Start's entries in the design's order (00-start: Ansehen, Musik, Spielen, Zuhause) as Navi's destinations.
START_KEYS = ["watch", "music", "play", "home"]
# Which art a page shows (docs/design.md → Backgrounds); "watch.series" = Ansehen's series section (02-serien).
PAGES = {"start": "landscape", "watch": "landscape", "watch.series": "lake", "music": "lake", "music.grid": "landscape", "play": "landscape",
         "home": "living-room", "settings": "landscape"}
# Tokens that are art lists, not values (moved to the file's own keys; start_art only picks the art of Start's cards).
ART_TOKENS = ("assets", "tile_art", "start_art")
# Navi's own token groups (docs/design.md → Tokens; `look`: docs/designs.md → Tokens), kept from the existing
# design.json while the design lacks them.
OWN_TOKENS = ("colors", "radii", "look")


def sips(*args):
    subprocess.run(["sips", *args], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def size(path):
    out = subprocess.run(["sips", "-g", "pixelWidth", "-g", "pixelHeight", path], check=True,
                         capture_output=True, text=True).stdout.split()
    return int(out[out.index("pixelWidth:") + 1]), int(out[out.index("pixelHeight:") + 1])


def cover(src, dst, w, h, quality):
    """Scales [src] to cover w x h and crops the centre (like SVG "xMidYMid slice")."""
    iw, ih = size(src)
    s = max(w / iw, h / ih)
    sips("-s", "format", "jpeg", "-z", str(math.ceil(ih * s)), str(math.ceil(iw * s)), src, "--out", dst)
    sips("-c", str(h), str(w), dst)
    sips("-s", "formatOptions", str(quality), dst)


def start_card(src, dst, crop_x, card_w, card_h, tmp):
    """render.py: the art at 1672 x 941, the card shows viewBox (crop_x, 0, 700, 820) sliced into card_w x card_h."""
    norm = os.path.join(tmp, "norm.jpg")
    cover(src, norm, ART_W, ART_H, 95)
    s = max(card_w / 700, card_h / 820)
    vw, vh = round(card_w / s), round(card_h / s)
    x = round(crop_x + (700 - vw) / 2)
    sips("--cropOffset", "0", str(x), "-c", str(vh), str(vw), norm, "--out", dst)
    sips("-z", str(card_h), str(card_w), dst)
    sips("-s", "formatOptions", "85", dst)


def main():
    ds = os.path.join(DESIGN, "design-system")
    tokens = json.load(open(os.path.join(ds, "tokens.json"), encoding="utf-8"))
    pages = json.load(open(os.path.join(ds, "pages.json"), encoding="utf-8"))
    start = next(p for p in pages if p.get("type") == "start")
    os.makedirs(ORIGINALS, exist_ok=True)
    os.makedirs(OUT, exist_ok=True)

    art = {}
    with tempfile.TemporaryDirectory() as tmp:
        for name, file in tokens["assets"].items():
            src = os.path.join(ds, "assets", file)
            shutil.copyfile(src, os.path.join(ORIGINALS, name + os.path.splitext(file)[1].lower()))
            cover(src, os.path.join(OUT, name + ".jpg"), PAGE_W, PAGE_H, 80)
            art[name] = "designs/clear/%s.jpg" % name

        # Start's cards: four columns over the content width, 480 px tall (render.py, type "start").
        content = tokens["canvas_width"] - 2 * tokens["margin"]
        n = len(start["items"])
        card_w = round((content - tokens["card_gap"] * (n - 1)) / n)
        names = start.get("start_art", tokens["start_art"])
        crops = start.get("item_crop_x", [0, 160, 320, 480])
        start_cards = {}
        start_art = {}
        for i, key in enumerate(START_KEYS[:n]):
            name = names[i % len(names)]
            src = os.path.join(ds, "assets", tokens["assets"][name])
            start_card(src, os.path.join(OUT, "start_%s.jpg" % key), crops[i], card_w, 480, tmp)
            start_cards[key] = "designs/clear/start_%s.jpg" % key
            start_art[key] = name

    own_tokens = {k: v for k, v in tokens.items() if k not in ART_TOKENS}
    path = os.path.join(OUT, "design.json")
    if os.path.isfile(path):
        old = json.load(open(path, encoding="utf-8")).get("tokens", {})
        own_tokens.update({k: old[k] for k in OWN_TOKENS if k in old and k not in own_tokens})
    design = {
        "source": "Navi/Design design-system (tools/design_sync.py)",
        "tokens": own_tokens,
        "art": art,
        "tile_art": tokens.get("tile_art", []),
        "pages": PAGES,
        "start_cards": start_cards,
        # The same art whole (the live cards' wide picture stage, card_varianten.py).
        "start_art": start_art,
    }
    with open(path, "w", encoding="utf-8") as f:
        json.dump(design, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print("design: %d images, %d start cards → %s" % (len(art), len(start_cards), os.path.relpath(OUT, ROOT)))


if __name__ == "__main__":
    main()
