#!/usr/bin/env python3
"""Fokus mockups: Omni, the page an agent or the API brings to the front (live tree: POST /api/v1/omni, MCP
`navi_omni`): one title, large, with its main action; Back returns to whatever showed before. Run: python3 pages_omni.py
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702

STYLE = """
.copy{position:absolute;left:var(--margin);top:300px;width:900px}
.kind{font-size:24px;color:var(--muted);font-weight:500;display:flex;align-items:center;gap:12px}
.kind i{width:9px;height:9px;border-radius:5px;background:var(--accent)}
.copy h1{font-size:96px;font-weight:700;letter-spacing:-.025em;line-height:1.02;margin:18px 0 22px}
.copy .meta{margin-bottom:22px}
.copy .desc{width:820px;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.copy .acts{display:flex;gap:16px;margin-top:44px}
.cover{position:absolute;right:var(--margin);background:center/cover;box-shadow:0 40px 90px rgba(0,0,0,.55)}
.cover.poster{top:190px;width:460px;height:690px;border-radius:12px}
.cover.square{top:250px;width:560px;height:560px;border-radius:14px}
.ask{position:absolute;left:var(--margin);bottom:64px;font-size:20px;color:var(--dim)}
"""


def omni(name, img, shape, kind, title, meta, desc, primary, secondary, now=False):
    body = f"""<div class="copy"><div class="kind">{'<i></i>' if now else ''}{kind}</div><h1>{title}</h1>
<div class="meta">{"".join(f"<span>{m}</span>" for m in meta)}</div><p class="desc">{desc}</p>
<div class="acts"><div class="btn focus">{PLAY}{primary}</div><div class="btn">{secondary}</div></div></div>
<div class="cover {shape}" style="background-image:url({A}{img})"></div>
<div class="ask">Geöffnet auf Wunsch · Zurück führt zur vorherigen Seite</div>"""
    page(name, img, path("Home", title), body, STYLE)


if __name__ == "__main__":
    omni("omni_film", "designs/clear/start_watch.jpg", "poster", "Film", "Talwärts",
         ["2022", "Drama", "1 Std 52 Min", "12+", "4K HDR · Atmos"],
         "Ein Bergführer bringt seinen Vater ein letztes Mal ins Tal, auf dem Weg, den der Vater sein Leben lang gegangen "
         "ist. Drei Tage, zwei Männer und ein Wetter, das nicht wartet.", "Abspielen", "Details")
    omni("omni_musik", "designs/clear/lake.jpg", "square", "Album", "Seenland",
         ["Lina Aurel", "2023", "10 Titel · 41 Min"],
         "Zehn ruhige Stücke über Wasser, Licht und den Morgen am See.", "Abspielen", "Zum Album")
