#!/usr/bin/env python3
"""Google Play's graphics for the TV listing (docs/release/play-store.md → Graphics), from the repo's own art:

    python3 -I tools/storeshots/graphics.py

writes the Play build's launcher banner (app/src/play/res/drawable-xhdpi/banner.png) and into docs/release/graphics/:
icon-512.png (the app icon: the launcher icon's dusk gradient and fairy, full bleed —
Play rounds it itself), feature-1024x500-<lang>.png and tv-banner-1280x720.png (art/design/landscape.jpg under the dusk
gradient, the fairy and the name). Headless Chrome draws each page; Python's standard library only.
"""
import base64
import pathlib
import subprocess
import struct
import tempfile
import zlib

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "docs/release/graphics"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# The fairy of res/drawable/ic_launcher.xml (viewport 96, centre 48,48): four wings and the glowing body.
FAIRY = """
<defs>
  <radialGradient id="body" cx="48" cy="48" r="12" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="#FFFFFF"/><stop offset="0.5" stop-color="#E0F0FF"/><stop offset="1" stop-color="#80B8FF" stop-opacity="0"/>
  </radialGradient>
  <radialGradient id="halo" cx="48" cy="48" r="34" gradientUnits="userSpaceOnUse">
    <stop offset="0" stop-color="#96C8FF" stop-opacity="0.45"/><stop offset="1" stop-color="#96C8FF" stop-opacity="0"/>
  </radialGradient>
</defs>
<circle cx="48" cy="48" r="34" fill="url(#halo)"/>
<path d="M48,48 C43,34 30,24 26,30 C22,37 37,45 48,48Z" fill="#D8E8FF" fill-opacity="0.6"/>
<path d="M48,48 C53,34 66,24 70,30 C74,37 59,45 48,48Z" fill="#D8E8FF" fill-opacity="0.6"/>
<path d="M48,48 C41,53 33,62 36,65 C40,68 46,57 48,48Z" fill="#D8E8FF" fill-opacity="0.47"/>
<path d="M48,48 C55,53 63,62 60,65 C56,68 50,57 48,48Z" fill="#D8E8FF" fill-opacity="0.47"/>
<circle cx="48" cy="48" r="12" fill="url(#body)"/>
"""

FONT = "Roboto, 'Helvetica Neue', Arial, sans-serif"


def fairy_svg(size: int) -> str:
    return f'<svg width="{size}" height="{size}" viewBox="0 0 96 96">{FAIRY}</svg>'


def icon() -> str:
    return f"""<html><body style="margin:0;width:512px;height:512px;overflow:hidden;
        background:linear-gradient(180deg,#0E1330 0%,#2E2C60 60%,#4A3C6C 100%);display:flex;align-items:center;justify-content:center">
        {fairy_svg(512)}</body></html>"""


def scene(w: int, h: int, title_px: int, sub_px: int, fairy_px: int, subtitle: str) -> str:
    art = base64.b64encode((ROOT / "art/design/landscape.jpg").read_bytes()).decode()
    return f"""<html><body style="margin:0;width:{w}px;height:{h}px;overflow:hidden;position:relative;font-family:{FONT}">
      <div style="position:absolute;inset:0;background:url(data:image/jpeg;base64,{art}) center/cover"></div>
      <div style="position:absolute;inset:0;background:linear-gradient(90deg,rgba(14,19,48,0.92) 0%,rgba(30,30,72,0.70) 45%,rgba(46,44,96,0.15) 100%)"></div>
      <div style="position:absolute;left:{int(w*0.07)}px;top:0;bottom:0;display:flex;align-items:center;gap:{int(w*0.02)}px">
        <div style="margin-left:-{fairy_px//6}px">{fairy_svg(fairy_px)}</div>
        <div>
          <div style="color:#fff;font-size:{title_px}px;font-weight:700;letter-spacing:-0.01em;line-height:1">Navi</div>
          <div style="color:#E3E8FF;font-size:{sub_px}px;margin-top:{sub_px//2}px;max-width:{int(w*0.62)}px;line-height:1.3">{subtitle}</div>
        </div>
      </div></body></html>"""


def launcher_banner() -> str:
    """The Play build's leanback banner (320×180 at xhdpi): Play's TV checklist (TV-BN) wants the app's name on it."""
    return f"""<html><body style="margin:0;width:320px;height:180px;overflow:hidden;font-family:{FONT};
        background:linear-gradient(180deg,#0E1330 0%,#2E2C60 55%,#6A4A70 100%);display:flex;align-items:center;justify-content:center;gap:6px">
        <div style="margin-left:-18px">{fairy_svg(120)}</div>
        <div style="color:#fff;font-size:64px;font-weight:700;letter-spacing:-0.01em">Navi</div></body></html>"""


def render(html: str, w: int, h: int, name, alpha: bool = False):
    with tempfile.TemporaryDirectory() as d:
        page = pathlib.Path(d, "page.html")
        page.write_text(html, encoding="utf-8")
        subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
                        f"--window-size={w},{h}", f"--screenshot={OUT / name}"]
                       + [page.as_uri()],
                       check=True, capture_output=True)
    if alpha: with_alpha(OUT / name)
    print(OUT / name)


def with_alpha(path: pathlib.Path):
    """Play asks for the icon as a 32-bit PNG: Chrome's opaque RGB PNG rewritten as RGBA (alpha 255 everywhere)."""
    data = path.read_bytes()
    pos, idat, ihdr = 8, b"", None
    while pos < len(data):
        n = struct.unpack(">I", data[pos:pos + 4])[0]
        kind, body = data[pos + 4:pos + 8], data[pos + 8:pos + 8 + n]
        if kind == b"IHDR": ihdr = body
        elif kind == b"IDAT": idat += body
        pos += 12 + n
    w, h, depth, colour = struct.unpack(">IIBB", ihdr[:10])
    if colour == 6: return
    assert depth == 8 and colour == 2 and ihdr[12] == 0, "an 8-bit RGB PNG without interlacing"
    raw, bpp, stride = zlib.decompress(idat), 3, w * 3
    prev, rows, i = bytearray(stride), [], 0
    for _ in range(h):
        f, line = raw[i], bytearray(raw[i + 1:i + 1 + stride]); i += 1 + stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0
            b, c = prev[x], prev[x - bpp] if x >= bpp else 0
            if f == 1: line[x] = (line[x] + a) & 255
            elif f == 2: line[x] = (line[x] + b) & 255
            elif f == 3: line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c; pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append(line); prev = line
    out = b"".join(b"\0" + b"".join(bytes(r[x:x + 3]) + b"\xff" for x in range(0, stride, 3)) for r in rows)

    def chunk(kind, body): return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))
    path.write_bytes(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
                     + chunk(b"IDAT", zlib.compress(out, 9)) + chunk(b"IEND", b""))


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    render(icon(), 512, 512, "icon-512.png", alpha=True)
    # One per listing language (Play takes a feature graphic per language); the TV banner only names the app.
    for lang, line in (("de", "Filme, Serien und dein Zuhause auf einen Blick"), ("en", "Films, series and your home at a glance")):
        render(scene(1024, 500, 120, 30, 220, line), 1024, 500, f"feature-1024x500-{lang}.png")
    render(scene(1280, 720, 170, 0, 300, ""), 1280, 720, "tv-banner-1280x720.png")
    render(launcher_banner(), 320, 180, ROOT / "app/src/play/res/drawable-xhdpi/banner.png")
