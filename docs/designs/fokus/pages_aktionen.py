#!/usr/bin/env python3
"""Fokus mockups: where a details page keeps its other actions (owner 2026-12-01: „neben dem Favoriten-Button noch
Platz … hinter einem Kombi-Button verstecken mit Pfeil gegen unten? oder andere Idee“). Three variants of the movie
details: A split button with a chevron, B a „…“ button, C the actions as a quiet text line. Run: python3 pages_aktionen.py
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702
from pages_ansehen import FILM_STYLE  # noqa: E402

CHEV = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9.5l6 6 6-6"/></svg>'
DOTS = '<svg viewBox="0 0 24 24"><circle cx="5" cy="12" r="2.2"/><circle cx="12" cy="12" r="2.2"/><circle cx="19" cy="12" r="2.2"/></svg>'

STYLE = FILM_STYLE + """
.split{display:flex;height:60px;border-radius:30px;overflow:hidden;background:var(--ink);color:#0b0c0e}
.split .main{display:flex;align-items:center;gap:12px;padding:0 26px 0 30px;font-size:24px;font-weight:500}
.split .main svg{width:24px;height:24px;fill:currentColor}
.split .more{width:62px;display:flex;align-items:center;justify-content:center;border-left:1.5px solid rgba(11,12,14,.18)}
.split .more svg{width:26px;height:26px}
.split.sel{background:var(--calm);color:var(--ink)}.split.sel .more{border-left-color:var(--line)}
.split.sel .more.focus{background:var(--ink);color:#0b0c0e}
.btn.sq svg.dots{width:26px;height:26px}
.menu{position:absolute;left:176px;bottom:252px;width:470px;padding:12px;border-radius:18px;background:rgba(24,25,29,.96);box-shadow:0 30px 80px rgba(0,0,0,.55);z-index:6}
.menu div{height:58px;padding:0 20px;border-radius:12px;display:flex;align-items:center;font-size:23px;color:#e3e5e9}
.menu div small{margin-left:auto;font-size:19px;color:var(--muted)}
.menu div.focus{background:var(--ink);color:#0b0c0e}.menu div.focus small{color:#3a3d44}
.menu hr{border:0;height:1px;background:var(--line);margin:8px 12px}
.dim .poster-l{filter:brightness(.55)}
.quiet{position:absolute;left:176px;top:930px;display:flex;gap:6px;font-size:22px}
.quiet span{height:46px;padding:0 18px;border-radius:23px;display:flex;align-items:center;color:var(--muted)}
.quiet span:first-child{margin-left:-18px}
.quiet span.focus{background:var(--ink);color:#0b0c0e}
"""

MENU = """<div class="menu">
 <div class="focus">Von vorne abspielen</div>
 <div>Trailer</div>
 <div>Audio &amp; Untertitel<small>Deutsch 5.1</small></div>
 <div>Version<small>4K HDR</small></div>
 <hr>
 <div>Als gesehen markieren</div>
</div>"""
MENU_SERIES = """<div class="menu">
 <div class="focus">Von vorne · S1 F1</div>
 <div>Trailer</div>
 <div>Audio &amp; Untertitel<small>Deutsch 5.1</small></div>
 <hr>
 <div>Serie als gesehen markieren</div>
</div>"""


def details(name, acts, extra="", dim=False):
    head = f"""<div class="{'dim' if dim else ''}"><div class="poster-l"><div class="t">Talwärts</div></div></div>
<div class="acts">{acts}</div>
<div class="col"><h1>Talwärts</h1><div class="meta"><span>2022</span><span>Drama</span><span>1 Std 52 Min</span><span>12+</span><span>4K HDR · Atmos</span></div></div>
<div class="parts"><div class="on">Übersicht</div><div>Ähnliche</div><div>Besetzung</div><div>Extras</div></div>
<div class="body">
 <p class="desc">Ein Bergführer bringt seinen Vater ein letztes Mal ins Tal, auf dem Weg, den der Vater sein Leben lang
 gegangen ist. Drei Tage, zwei Männer, die einander nie viel zu sagen hatten, und ein Wetter, das nicht wartet.</p>
 <div class="facts"><span>Regie</span><div>Clara Imboden</div><span>Mit</span><div>Paul Gerber<br>Matthias Ruch<br>Elena Sutter</div></div>
 <div class="score"><div><b>8,1/10</b><small>Community</small></div><div><b>89 %</b><small>Kritiken</small></div></div>
</div>{extra}"""
    page(name, "designs/clear/start_watch.jpg", path("Home", "Filme", "Talwärts"), head, STYLE)


def series(name, acts, extra=""):
    head = f"""<div class="dim"><div class="poster-l" style="background:url({A}designs/clear/aurora.jpg) 62% 50%/cover"><div class="t">Nordlicht</div></div></div>
<div class="acts">{acts}</div>
<div class="col"><h1>Nordlicht</h1><div class="meta"><span>2024</span><span>Drama, Mystery</span><span>3 Staffeln · 22 Folgen</span><span>16+</span><span>4K HDR · 5.1</span></div></div>
<div class="parts"><div class="on">Übersicht</div><div>Folgen<small>›</small></div><div>Ähnliche</div><div>Besetzung</div></div>
<div class="body">
 <p class="desc">Als im Bergdorf der Strom ausfällt, bleibt Mira mit einer Nachricht allein, die sie nicht hätte lesen sollen. Drei Winter, ein Dorf, das schweigt, und ein Licht am Himmel, das jede Nacht näher kommt.</p>
 <div class="facts"><span>Idee</span><div>Anna Keller</div><span>Mit</span><div>Lea Brunner<br>Jonas Imhof<br>Sara Tanner</div></div>
 <div class="score"><div><b>8,4/10</b><small>Community</small></div><div><b>92 %</b><small>Kritiken</small></div></div>
</div>{extra}"""
    page(name, "designs/clear/aurora.jpg", path("Home", "Serien", "Nordlicht"), head, STYLE + ".parts small{margin-left:10px;color:var(--dim);font-size:22px}")


DOTS_BTN = f'<div class="btn sq" style="background:rgba(255,255,255,.28)"><svg class="dots" viewBox="0 0 24 24">{DOTS[DOTS.index(">") + 1:-6]}</svg></div>'

if __name__ == "__main__":
    # Owner 2026-12-01: variant B, the „…“ next to the star; its list as wide as the cover; no „In Moonfin öffnen“.
    details("film_details_mehr", f'<div class="btn">{PLAY}Weiter bei 1:12</div><div class="btn sq">{STAR}</div>{DOTS_BTN}', MENU, dim=True)
    series("details_mehr", f'<div class="btn">{PLAY}Weiter · S2 F4</div><div class="btn sq">{STAR}</div>{DOTS_BTN}', MENU_SERIES)
