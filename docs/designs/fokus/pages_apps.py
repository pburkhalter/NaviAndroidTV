#!/usr/bin/env python3
"""Mockups: „Apps“ as a top-level page of its own (owner 2026-12-04: „Apps aus Ansehen rausnehmen und als eigene Seite
via Home-Menü erreichbar machen … aufgehübscht … wie machen das andere Systeme“). Three variants in Fokus (A Raster,
B Bühne, C Regal), the chosen one's options, arranging and the full-screen Start's menu with „Apps“, and B in Klar.

The apps are made up (names, glyphs, colours); no third-party logo or trademark. Pictures are the repo's own.
Run: python3 pages_apps.py && ./render.sh $(python3 pages_apps.py --names)   (see NAMES; JPGs → docs/design/apps/)
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702,F403
from pages_benachrichtigungen import T_SEARCH, T_GEAR, T_PROFILE, T_BELL, K_CSS, k_tools  # noqa: E402

# ---- the made-up apps: glyph (white, 48 × 48), wordmark style, two colours ------------------------------------------
G = {
    "tv": '<rect x="6" y="11" width="36" height="24" rx="4" fill="none" stroke="#fff" stroke-width="3.4"/><path d="M17 41h14M24 35v6M17 4l7 7 7-7" fill="none" stroke="#fff" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"/>',
    "kino": '<circle cx="24" cy="24" r="18" fill="none" stroke="#fff" stroke-width="3.4"/><path d="M20 16v16l13-8z" fill="#fff"/>',
    "film": '<rect x="8" y="6" width="32" height="36" rx="4" fill="none" stroke="#fff" stroke-width="3.4"/><path d="M8 18h32M8 30h32" stroke="#fff" stroke-width="3"/><path d="M3 11h3M3 24h3M3 37h3M42 11h3M42 24h3M42 37h3" stroke="#fff" stroke-width="3" stroke-linecap="round"/>',
    "spark": '<path d="M24 4l4.5 13.5L42 22l-13.5 4.5L24 40l-4.5-13.5L6 22l13.5-4.5z" fill="#fff"/><circle cx="39" cy="9" r="3" fill="#fff"/>',
    "wave": '<circle cx="24" cy="30" r="4.5" fill="#fff"/><path d="M15 21a12.5 12.5 0 0 1 18 0M9 15a21 21 0 0 1 30 0" fill="none" stroke="#fff" stroke-width="3.6" stroke-linecap="round"/>',
    "moon": '<path d="M30 6a16 16 0 1 0 12 26A13 13 0 0 1 30 6z" fill="#fff"/><path d="M14 9l1.5 3.5L19 14l-3.5 1.5L14 19l-1.5-3.5L9 14l3.5-1.5z" fill="#fff"/>',
    "ball": '<circle cx="24" cy="24" r="18" fill="none" stroke="#fff" stroke-width="3.4"/><path d="M24 15l8 6-3 9h-10l-3-9z" fill="#fff"/><path d="M24 6v9M32 21l9-3M29 30l5 8M19 30l-5 8M16 21l-9-3" stroke="#fff" stroke-width="2.6"/>',
    "bars": '<path d="M8 20v8M16 13v22M24 7v34M32 15v18M40 21v6" stroke="#fff" stroke-width="4.2" stroke-linecap="round"/>',
    "phones": '<path d="M8 30v-6a16 16 0 0 1 32 0v6" fill="none" stroke="#fff" stroke-width="3.6"/><rect x="6" y="27" width="9" height="14" rx="3.5" fill="#fff"/><rect x="33" y="27" width="9" height="14" rx="3.5" fill="#fff"/>',
    "radio": '<rect x="6" y="16" width="36" height="24" rx="5" fill="none" stroke="#fff" stroke-width="3.4"/><circle cx="31" cy="28" r="5" fill="#fff"/><path d="M12 24h10M12 31h10M14 16l20-9" stroke="#fff" stroke-width="3" stroke-linecap="round"/>',
    "pad": '<path d="M14 14h20a10 10 0 0 1 9.5 7l2 8a6 6 0 0 1-10 5.5L32 31H16l-3.5 3.5a6 6 0 0 1-10-5.5l2-8A10 10 0 0 1 14 14z" fill="#fff"/><path d="M14 19v8M10 23h8" stroke="#000" stroke-opacity=".35" stroke-width="3" stroke-linecap="round"/><circle cx="32" cy="21" r="2.3" fill="#000" fill-opacity=".35"/><circle cx="36" cy="26" r="2.3" fill="#000" fill-opacity=".35"/>',
    "puzzle": '<path d="M8 14h9a5 5 0 1 1 10 0h9v9a5 5 0 1 1 0 10v9H27a5 5 0 1 0-10 0H8z" fill="#fff"/>',
    "sun": '<circle cx="18" cy="17" r="7" fill="#fff"/><path d="M18 3v3M18 28v3M4 17h3M29 17h3M8 7l2 2M26 25l2 2M8 27l2-2M26 9l2-2" stroke="#fff" stroke-width="2.6" stroke-linecap="round"/><path d="M16 42a8 8 0 0 1 1-16 11 11 0 0 1 21 3 6.5 6.5 0 0 1 0 13z" fill="#fff" stroke="#3a86d8" stroke-width="2"/>',
    "globe": '<circle cx="24" cy="24" r="18" fill="none" stroke="#fff" stroke-width="3.4"/><path d="M6 24h36M24 6c-6 6-6 30 0 36M24 6c6 6 6 30 0 36" fill="none" stroke="#fff" stroke-width="3"/>',
    "folder": '<path d="M5 12a4 4 0 0 1 4-4h10l4 5h16a4 4 0 0 1 4 4v19a4 4 0 0 1-4 4H9a4 4 0 0 1-4-4z" fill="#fff"/>',
    "gear": '<circle cx="24" cy="24" r="6" fill="none" stroke="#fff" stroke-width="3.6"/><path d="M24 5v6M24 37v6M5 24h6M37 24h6M10.5 10.5l4.3 4.3M33.2 33.2l4.3 4.3M10.5 37.5l4.3-4.3M33.2 14.8l4.3-4.3" stroke="#fff" stroke-width="4" stroke-linecap="round"/>',
}

# id: (name, group, glyph, colour 1, colour 2, wordmark font, kind line)
APPS = {
    "livetv": ("Live-TV", "Video", "tv", "#4a3fb4", "#1b1747", "sans", "Fernsehen"),
    "kino": ("Kino+", "Video", "kino", "#ff6a5e", "#9b1d47", "sans", "Filme und Serien"),
    "videothek": ("Videothek", "Video", "film", "#2fb7a4", "#124a63", "serif", "Deine Bibliothek"),
    "clipwelt": ("Clipwelt", "Video", "spark", "#86cf55", "#2b6e33", "round", "Videos"),
    "mediathek": ("Mediathek", "Video", "wave", "#3b6fe0", "#162a6e", "caps", "Sender"),
    "zwergkino": ("Zwergkino", "Video", "moon", "#ffcf4a", "#e36c1f", "round", "Für Kinder"),
    "arena": ("Arena", "Video", "ball", "#1fae7c", "#0b4f3b", "caps", "Sport live"),
    "klangwelt": ("Klangwelt", "Musik", "bars", "#c454dc", "#46198a", "sans", "Musik"),
    "hoerzeit": ("Hörzeit", "Musik", "phones", "#ff8ea6", "#b23966", "serif", "Podcasts"),
    "radio": ("Radio 360", "Musik", "radio", "#f3a845", "#9c4f10", "caps", "Radio"),
    "spielhalle": ("Spielhalle", "Spiele", "pad", "#ff9d2e", "#b8400a", "round", "Spiele"),
    "denksport": ("Denksport", "Spiele", "puzzle", "#7f86ff", "#363c9c", "sans", "Rätsel"),
    "wetter": ("Wetter", "System", "sun", "#68c2ff", "#2a73cc", "sans", "Wetter"),
    "browser": ("Browser", "System", "globe", "#8ea2b8", "#36465a", "sans", "Web"),
    "dateien": ("Dateien", "System", "folder", "#a7b1bd", "#4a5463", "sans", "Dateien"),
    "einstellungen": ("Einstellungen", "System", "gear", "#727a87", "#262a31", "sans", "Android"),
}
# the owner's order (Anordnen); Live-TV first
ROW = ["livetv", "kino", "videothek", "clipwelt", "klangwelt", "mediathek", "spielhalle", "zwergkino", "arena",
       "wetter", "browser", "radio", "hoerzeit", "denksport", "dateien", "einstellungen"]


def glyph(gid, size):
    return f'<svg viewBox="0 0 48 48" width="{size}" height="{size}">{G[gid]}</svg>'


def bg(aid):
    _, _, _, c1, c2, *_ = APPS[aid]
    return f"radial-gradient(120% 140% at 18% 12%, {c1}, {c2})"


def banner(aid, w, h, focus=False, extra="", cls=""):
    """A TV banner (16:9): the app's glyph and wordmark on its colours, like the banners apps bring along."""
    name, _, gid, _, _, font, _ = APPS[aid]
    s = h / 180
    return (f'<div class="ban {font}{" focus" if focus else ""} {cls}" style="width:{w}px;height:{h}px;background:{bg(aid)};--s:{s}">'
            f'<div class="mark">{glyph(gid, round(54 * s))}<span>{name}</span></div>{extra}</div>')


def icon(aid, size, focus=False, cls=""):
    """The square icon (rounded): the glyph alone."""
    _, _, gid, *_ = APPS[aid]
    return (f'<div class="ico{" focus" if focus else ""} {cls}" style="width:{size}px;height:{size}px;background:{bg(aid)};'
            f'border-radius:{round(size * .26)}px">{glyph(gid, round(size * .5))}</div>')


# ---- the header as on the box today (FocusHeader): the page left, bell · search · settings · profile | time --------
TIME_NOW = '<div class="time"><b>20:14</b><small>Fr., 4. Dezember</small></div>'


def tools(focus=None):
    def t(svg, key):
        return f'<div class="icon{" focus" if focus == key else ""}">{svg}</div>'
    return (f'<div class="right nb">{t(T_BELL, "bell")}{t(T_SEARCH, "search")}{t(T_GEAR, "settings")}{t(T_PROFILE, "profile")}'
            f'<span class="divider"></span>{TIME_NOW}</div>')


def head(title="Apps", focus=False):
    return f'<div class="path"><span class="seg here{" focus" if focus else ""}">{title}</span></div>' + tools()


STYLE = """
.right.nb{gap:2px}
.right.nb .icon{width:48px;height:48px;border-radius:24px;position:relative}
.right.nb .icon svg{width:48px;height:48px;stroke:var(--ink);fill:none;stroke-width:2.5;stroke-linecap:round;stroke-linejoin:round}
.right.nb .divider{width:2px;height:28px;background:rgba(154,160,170,.5);margin:0 22px}
/* banners and icons */
.ban{position:relative;flex:none;border-radius:12px;overflow:hidden;box-shadow:0 14px 34px rgba(0,0,0,.4);
  transition:none;display:flex;align-items:center;justify-content:center}
.ban::before{content:"";position:absolute;inset:0;background:linear-gradient(160deg,rgba(255,255,255,.16),rgba(255,255,255,0) 45%)}
.ban .mark{position:relative;display:flex;align-items:center;gap:calc(14px * var(--s));color:#fff}
.ban .mark span{font-size:calc(40px * var(--s));font-weight:700;letter-spacing:-.01em;text-shadow:0 2px 10px rgba(0,0,0,.18)}
.ban.serif .mark span{font-family:Georgia,serif;font-weight:400;font-style:italic;font-size:calc(44px * var(--s))}
.ban.caps .mark span{text-transform:uppercase;letter-spacing:.14em;font-weight:500;font-size:calc(32px * var(--s))}
.ban.round .mark span{font-weight:900;letter-spacing:.01em;font-size:calc(42px * var(--s))}
.ban.focus,.ico.focus{outline:3px solid var(--ink);outline-offset:5px;transform:scale(1.035);box-shadow:0 30px 60px rgba(0,0,0,.55)}
.ico{position:relative;flex:none;display:flex;align-items:center;justify-content:center;overflow:hidden;box-shadow:0 12px 28px rgba(0,0,0,.38)}
.ico::before{content:"";position:absolute;inset:0;background:linear-gradient(160deg,rgba(255,255,255,.18),rgba(255,255,255,0) 50%)}
.ico svg{position:relative}
.cap{font-size:22px;margin-top:20px;white-space:nowrap}.cap b{font-weight:500}.cap small{color:var(--muted);font-size:20px;margin-left:10px}
.manage{flex:none;border-radius:12px;border:2px dashed rgba(255,255,255,.22);display:flex;flex-direction:column;align-items:center;justify-content:center;gap:8px;color:var(--muted);font-size:21px}
.manage b{font-size:44px;font-weight:300;color:var(--ink);line-height:1}
.live{display:inline-flex;align-items:center;gap:10px}.live i{width:10px;height:10px;border-radius:5px;background:var(--accent)}
"""


def page_c(name, field, header, body, style):
    """Like build.page, but the colour field may be any CSS image (the focused app's own colours)."""
    html = f"""<!doctype html>
<html lang="de"><head><meta charset="utf-8"><title>Fokus · {name}</title>
<link rel="stylesheet" href="fokus.css">
<style>{STYLE}{style}</style></head>
<body style="--img:{field}">
  <div class="field"></div><div class="veil"></div>
  <div class="header">{header}</div>
{body}
</body></html>
"""
    open(os.path.join(HERE, name + ".html"), "w").write(html)


def field_of(aid, pic=None):
    _, _, _, c1, c2, *_ = APPS[aid]
    base = f"radial-gradient(70% 80% at 30% 35%, {c1}, {c2} 60%, #0b0c0e)"
    return f"url({A}{pic}), {base}" if pic else base


# =====================================================================================================================
# A „Raster“: Google TV / Fire TV — „Zuletzt verwendet“ large, then every app as a banner grid
# =====================================================================================================================
def raster():
    style = """
.sec{position:absolute;left:var(--margin);right:var(--margin)}
.grid5{display:grid;grid-template-columns:repeat(5,320px);gap:34px 32px}
.fade{position:absolute;left:0;right:0;bottom:0;height:170px;background:linear-gradient(180deg,rgba(11,12,14,0),rgba(11,12,14,.92));z-index:3}
.label b{color:var(--ink);font-weight:500;margin-right:10px}
"""
    recent = ["livetv", "videothek", "kino", "klangwelt"]
    caps = {"livetv": ('Live-TV', '<span class="live"><i></i>Alpen 1 · vor 2 Std.</span>')}
    rec = "".join(f'<div>{banner(a, 408, 230, focus=(i == 0))}'
                  + (f'<div class="cap"><b>{caps[a][0]}</b><small>{caps[a][1]}</small></div>' if a in caps else "") + '</div>'
                  for i, a in enumerate(recent))
    rest = [a for a in ROW if a not in recent]
    allg = "".join(banner(a, 320, 180) for a in rest[:12])
    allg += '<div class="manage" style="width:320px;height:180px"><b>+</b>Apps verwalten · 3 ausgeblendet</div>'
    body = f"""<div class="sec" style="top:150px"><div class="label"><b>Zuletzt verwendet</b></div><div class="row" style="gap:32px">{rec}</div></div>
<div class="sec" style="top:528px"><div class="label"><b>Alle Apps</b>16</div><div class="grid5">{allg}</div></div>
<div class="fade"></div>"""
    page_c("apps_a_raster", field_of("livetv"), head(), body, style)


# =====================================================================================================================
# B „Bühne“: tvOS's Top Shelf — the focused app large above, with what Navi knows of it; one row of apps below
# =====================================================================================================================
B_STYLE = """
.stage{position:absolute;inset:0;background:var(--pic) right top/auto 820px no-repeat}
.stage::after{content:"";position:absolute;inset:0;background:
  linear-gradient(90deg,var(--c0) 0,var(--c0) 28%,rgba(0,0,0,0) 70%),
  linear-gradient(0deg,var(--c0) 0,var(--c0) 26%,rgba(0,0,0,0) 52%),linear-gradient(180deg,rgba(11,12,14,.55),rgba(11,12,14,0) 22%)}
.big-mark{position:absolute;right:0;top:0;width:1280px;height:820px;display:flex;align-items:center;justify-content:center;
  padding:0 0 60px 260px;overflow:hidden;filter:blur(1.5px) saturate(1.1);
  opacity:.5;-webkit-mask-image:radial-gradient(ellipse 62% 58% at 64% 48%,#000 35%,transparent 100%)}
.big-mark::after{content:"";position:absolute;inset:0;background:linear-gradient(160deg,rgba(255,255,255,.18),rgba(255,255,255,0) 50%)}
.big-mark svg,.big-mark span{opacity:.92}
.copy{position:absolute;left:var(--margin);top:196px;width:900px;z-index:2}
.app-chip{display:flex;align-items:center;gap:16px;font-size:24px;font-weight:500}
.app-chip .ico{box-shadow:none}
.kind{font-size:22px;color:#d6d9df;margin-top:34px}
.copy h1{font-size:84px;font-weight:700;letter-spacing:-.025em;line-height:1.02;margin:12px 0 18px}
.copy .meta{color:#c9ccd2}
.copy .progress{width:420px;margin-top:22px}
.next{font-size:21px;color:var(--muted);margin-top:16px}
.acts{display:flex;gap:16px;margin-top:40px}
.btn svg.o{fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round}
.shelf{position:absolute;left:var(--margin);top:742px;right:0;z-index:2}
.shelf .row{gap:30px}
.shelf .cap{position:absolute}
.hint{position:absolute;left:var(--margin);bottom:46px;font-size:19px;color:var(--dim);z-index:2}
.dim-all .copy,.dim-all .stage,.dim-all .big-mark{filter:brightness(.45)}
"""
GUIDE = '<svg class="o" viewBox="0 0 24 24"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M3 9h18M9 9v11"/></svg>'
OPEN = '<svg class="o" viewBox="0 0 24 24"><path d="M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/></svg>'
DOTS3 = '<svg viewBox="0 0 24 24"><circle cx="5" cy="12" r="2.2"/><circle cx="12" cy="12" r="2.2"/><circle cx="19" cy="12" r="2.2"/></svg>'


def shelf(focus_i=0, order=None, moving=None, label="Deine Apps", caption=None):
    order = order or ROW
    tiles = []
    for i, a in enumerate(order[:7]):
        extra = ""
        if moving == a:
            extra = ""
        t = banner(a, 300, 169, focus=(i == focus_i), cls="moving" if moving == a else "")
        if moving == a:
            t = f'<div class="mv">{t}<span class="ar l">‹</span><span class="ar r">›</span></div>'
        cap = ""
        if i == focus_i and caption:
            cap = f'<div class="cap" style="width:600px"><b>{APPS[a][0]}</b><small>{caption}</small></div>'
        tiles.append(f'<div style="position:relative">{t}{cap}</div>')
    return f'<div class="shelf"><div class="label">{label}</div><div class="row">{"".join(tiles)}</div></div>'


def buehne_live(name="apps_b_buehne", extra_body="", dim=False, focus_btn=None):
    """Live-TV in focus: Navi knows the channel last watched and its programme now (the guide's now/next)."""
    c0 = "#141233"
    btn = lambda key, html: f'<div class="btn{" focus" if focus_btn == key else ""}">{html}</div>'
    body = f"""<div class="{'dim-all' if dim else ''}">
<div class="stage" style="--pic:url({A}designs/clear/landscape.jpg);--c0:{c0}"></div>
<div class="copy">
 <div class="app-chip">{icon("livetv", 52)}Live-TV</div>
 <div class="kind"><span class="live"><i></i>Jetzt auf Alpen 1 · 20:15 – 21:00</span></div>
 <h1>Über den Alpen</h1>
 <div class="meta"><span>Dokumentation</span><span>noch 32 Min.</span><span>Zuletzt gesehen vor 2 Std.</span></div>
 <div class="progress"><i style="width:28%"></i></div>
 <div class="next">Danach: Nachtzug · 21:00</div>
 <div class="acts">{btn("cont", PLAY + "Alpen 1 weiterschauen")}{btn("guide", GUIDE + "Programm")}{btn("more", DOTS3)}</div>
</div></div>
{shelf(0, caption="Fernsehen")}
<div class="hint">OK öffnet die App · ▲ ihre Aktionen · lange OK: Optionen</div>
{extra_body}"""
    style = B_STYLE + ".btn.sq svg{width:26px;height:26px}" + ".acts .btn:last-child{width:60px;padding:0;justify-content:center}"
    page_c(name, f"radial-gradient(80% 90% at 70% 20%, #3a3192, {c0} 60%, #0b0c0e)", head(), body, style)


def buehne_generic(name="apps_b_buehne_app"):
    """An app Navi knows nothing about: its banner blown up as the stage, when it was last opened, Öffnen."""
    aid = "kino"
    c0 = "#2a0c1c"
    body = f"""<div class="big-mark" style="background:{bg(aid)}">{glyph("kino", 200)}<span style="font-size:150px;font-weight:700;color:#fff;margin-left:40px;position:relative">Kino+</span></div>
<div class="copy">
 <div class="app-chip">{icon(aid, 52)}Filme und Serien</div>
 <h1 style="margin-top:44px">Kino+</h1>
 <div class="meta"><span>Zuletzt geöffnet gestern, 21:40</span><span>Diese Woche 4×</span></div>
 <div class="acts"><div class="btn">{OPEN}Öffnen</div><div class="btn">{DOTS3}</div></div>
</div>
{shelf(1, caption="Filme und Serien")}
<div class="hint">OK öffnet die App · ▲ ihre Aktionen · lange OK: Optionen</div>"""
    style = B_STYLE + ".acts .btn:last-child{width:60px;padding:0;justify-content:center}.acts .btn:last-child svg{width:26px;height:26px}"
    page_c(name, f"radial-gradient(80% 90% at 68% 30%, #b0274f, {c0} 62%, #0b0c0e)", head(), body, style)


def buehne_card(name, aid, kind, line, c_mid, c0, focus_i):
    """Option 1 (owner 2026-12-04: the blown-up banner looked pixelated — apps bring 320–480 px banners): the banner
    sharp as a card near its own size, the page's colour field made from its colours (soft by nature, never pixelated)."""
    title = APPS[aid][0]
    body = f"""<div class="card-stage">{banner(aid, 560, 315, cls="stage-card")}</div>
<div class="copy">
 <div class="app-chip">{icon(aid, 52)}{kind}</div>
 <h1 style="margin-top:44px">{title}</h1>
 <div class="meta"><span>{line}</span></div>
 <div class="acts"><div class="btn">{OPEN}Öffnen</div><div class="btn">{DOTS3}</div></div>
</div>
{shelf(focus_i, caption=kind)}
<div class="hint">OK öffnet die App · ▲ ihre Aktionen · lange OK: Optionen</div>"""
    style = B_STYLE + """.acts .btn:last-child{width:60px;padding:0;justify-content:center}.acts .btn:last-child svg{width:26px;height:26px}
.card-stage{position:absolute;left:1264px;top:196px;width:560px;height:315px;z-index:1}
.card-stage .stage-card{border-radius:22px;box-shadow:0 30px 80px rgba(0,0,0,.45),0 0 0 1px rgba(255,255,255,.08) inset}
.card-stage::after{content:"";position:absolute;left:6%;right:6%;top:100%;height:120px;margin-top:18px;border-radius:22px;
  background:inherit;opacity:.0}"""
    page_c(name, f"radial-gradient(75% 85% at 70% 32%, {c_mid}, {c0} 62%, #0b0c0e)", head(), body, style)


def buehne_options(name="apps_b_optionen"):
    """Long OK on a tile: the options sheet over it (like the media cards' options sheet in Ansehen)."""
    sheet = """<div class="opts">
 <div class="hd">Videothek</div>
 <div>Öffnen</div>
 <div class="focus">Anordnen</div>
 <div>Ausblenden</div>
 <hr>
 <div>App-Info<small>Android</small></div>
</div>"""
    style = """
.opts{position:absolute;left:744px;bottom:330px;width:440px;padding:12px;border-radius:18px;background:rgba(24,25,29,.97);box-shadow:0 30px 80px rgba(0,0,0,.6);z-index:6}
.opts div{height:58px;padding:0 20px;border-radius:12px;display:flex;align-items:center;font-size:23px;color:#e3e5e9}
.opts div.hd{height:48px;font-size:19px;color:var(--muted)}
.opts div small{margin-left:auto;font-size:19px;color:var(--muted)}
.opts div.focus{background:var(--ink);color:#0b0c0e}
.opts hr{border:0;height:1px;background:var(--line);margin:8px 12px}
.shelf .ban:not(.focus){filter:brightness(.45)}
.dim-all .big-mark{display:none}
"""
    _b_with(name, focus_i=2, extra=sheet, style=style, dim=True)


def buehne_arrange(name="apps_b_anordnen"):
    """„Anordnen“: the app lifts out of the row, Left/Right move it, OK puts it down, Back puts it back."""
    order = ["livetv", "videothek", "kino", "clipwelt", "klangwelt", "mediathek", "spielhalle"]
    style = """
.mv{position:relative;margin:0 34px;z-index:3}
.mv .ban{transform:translateY(-26px) scale(1.06);outline:3px solid var(--ink);outline-offset:5px;box-shadow:0 40px 70px rgba(0,0,0,.6)}
.mv .ar{position:absolute;top:44px;width:44px;height:44px;border-radius:22px;background:var(--ink);color:#0b0c0e;font-size:34px;line-height:40px;text-align:center;font-weight:500}
.mv .ar.l{left:-56px}.mv .ar.r{right:-56px}.mv .ar{top:46px;box-shadow:0 6px 16px rgba(0,0,0,.4)}
.shelf .ban:not(.moving){filter:brightness(.6)}
.slot{position:absolute;left:426px;top:812px;width:300px;height:8px;border-radius:4px;background:var(--ink);opacity:.0}
.arr-copy{position:absolute;left:var(--margin);top:250px;width:1000px;z-index:2}
.arr-copy h1{font-size:72px;font-weight:700;letter-spacing:-.02em}
.arr-copy p{font-size:26px;color:#c9ccd2;margin-top:18px;line-height:38px;font-weight:300}
.arr-copy .acts{display:flex;gap:16px;margin-top:40px}
.keys{display:flex;gap:28px;margin-top:34px;font-size:22px;color:#d6d9df}
.keys span{display:flex;align-items:center;gap:12px}
.keys kbd{min-width:44px;height:40px;padding:0 10px;border-radius:10px;border:1.5px solid rgba(255,255,255,.35);display:inline-flex;align-items:center;justify-content:center;font:500 20px Roboto,sans-serif}
"""
    body = f"""<div class="arr-copy">
 <div class="app-chip" style="display:flex;align-items:center;gap:16px;font-size:24px;font-weight:500">{icon("videothek", 52)}Videothek</div>
 <h1 style="margin-top:30px">Anordnen</h1>
 <p>Platz 2 von 16. Die Reihenfolge gilt für dieses Profil.</p>
 <div class="keys"><span><kbd>‹</kbd><kbd>›</kbd>verschieben</span><span><kbd>OK</kbd>ablegen</span><span><kbd>Zurück</kbd>abbrechen</span></div>
</div>
{shelf(1, order=order, moving="videothek", label="Deine Apps")}"""
    page_c(name, field_of("videothek"), head(), body, B_STYLE + style)


def _b_with(name, focus_i, extra, style, dim):
    """B with another tile in focus (Videothek: a client of the media library) and [extra] over it."""
    aid = "videothek"
    c0 = "#0c2630"
    body = f"""<div class="{'dim-all' if dim else ''}">
<div class="big-mark" style="background:{bg(aid)}">{glyph("film", 190)}<span style="font:italic 400 140px Georgia,serif;color:#fff;margin-left:40px;position:relative">Videothek</span></div>
<div class="copy">
 <div class="app-chip">{icon(aid, 52)}Deine Bibliothek</div>
 <h1 style="margin-top:44px">Videothek</h1>
 <div class="meta"><span>Zuletzt geöffnet vor 3 Tagen</span></div>
 <div class="acts"><div class="btn">{OPEN}Öffnen</div></div>
</div></div>
{shelf(focus_i, caption="" if dim else "Deine Bibliothek")}
{extra}"""
    page_c(name, f"radial-gradient(80% 90% at 68% 30%, #1f8a86, {c0} 62%, #0b0c0e)", head(), body, B_STYLE + style)


# =====================================================================================================================
# C „Regal“: tvOS / Shield — rounded icons with names, grouped by kind, on quiet glass shelves
# =====================================================================================================================
def regal():
    style = """
.shelves{position:absolute;left:var(--margin);right:var(--margin);top:138px}
.sh{display:flex;align-items:center;margin-bottom:20px}
.sh .gl{width:220px;flex:none;font-size:26px;font-weight:500}
.sh .gl small{display:block;font-size:19px;color:var(--muted);font-weight:400;margin-top:6px}
.sh .glass{flex:none;display:flex;gap:46px;padding:22px 34px 18px;border-radius:30px;background:rgba(255,255,255,.05);box-shadow:inset 0 0 0 1px rgba(255,255,255,.06)}
.it{width:132px;text-align:center}
.it .nm{font-size:19px;color:var(--muted);margin-top:14px;white-space:nowrap}
.it.f .nm{color:var(--ink);font-weight:500}
.ico.focus{transform:scale(1.07)}
"""
    groups = [("Video", ["livetv", "kino", "videothek", "clipwelt", "mediathek", "zwergkino", "arena"]),
              ("Musik", ["klangwelt", "hoerzeit", "radio"]),
              ("Spiele", ["spielhalle", "denksport"]),
              ("System", ["wetter", "browser", "dateien", "einstellungen"])]
    focus = "klangwelt"
    rows = []
    for g, ids in groups:
        its = "".join(f'<div class="it{" f" if a == focus else ""}">{icon(a, 132, focus=(a == focus))}<div class="nm">{APPS[a][0]}</div></div>' for a in ids)
        rows.append(f'<div class="sh"><div class="gl">{g}<small>{len(ids)} Apps</small></div><div class="glass">{its}</div></div>')
    body = f'<div class="shelves">{"".join(rows)}</div>'
    page_c("apps_c_regal", field_of("klangwelt"), head(), body, style)


# =====================================================================================================================
# The full-screen Start: „Apps“ joins the menu at the top left; its page shows the app used last
# =====================================================================================================================
def start_menu():
    style = f"""
.wall{{position:absolute;inset:0;background:url({A}designs/clear/landscape.jpg) center/cover}}
.wall::after{{content:"";position:absolute;inset:0;background:linear-gradient(90deg,rgba(8,9,12,.82),rgba(8,9,12,.25) 60%,rgba(8,9,12,.1)),
  linear-gradient(0deg,rgba(8,9,12,.8),rgba(8,9,12,0) 45%),linear-gradient(180deg,rgba(8,9,12,.55),rgba(8,9,12,0) 20%)}}
.field,.veil{{display:none}}
.menu-top{{display:flex;gap:12px;font-size:27px;font-weight:500;margin-left:-12px}}
.menu-top span{{height:52px;padding:0 12px;border-radius:26px;display:flex;align-items:center;position:relative}}
.menu-top span.focus{{background:var(--ink);color:#0b0c0e;padding:0 20px;margin:0 -8px}}
.menu-top span.new::after{{content:"";position:absolute;right:2px;top:6px;width:8px;height:8px;border-radius:4px;background:var(--accent);display:none}}
.cap2{{position:absolute;left:var(--margin);top:560px}}
.cap2 .k{{font-size:24px;font-weight:500;display:flex;align-items:center;gap:14px}}
.cap2 h1{{font-size:110px;font-weight:700;letter-spacing:-.03em;margin:14px 0 6px;line-height:1.05}}
.cap2 .l{{font-size:28px;color:#e2e4e8;font-weight:300}}
.cap2 .progress{{width:360px;margin-top:22px}}
.cap2 .acts{{display:flex;gap:16px;margin-top:34px}}
.cap2 .btn{{height:64px;font-size:24px;background:rgba(255,255,255,.14)}}
.dots{{position:absolute;left:0;right:0;bottom:62px;display:flex;justify-content:center;gap:12px}}
.dots i{{width:9px;height:9px;border-radius:5px;background:rgba(192,201,209,.5)}}.dots i.on{{background:#f6f8fa}}
.mini{{position:absolute;right:var(--margin);bottom:120px;display:flex;gap:22px;align-items:flex-end}}
.mini .lbl{{position:absolute;right:0;top:-40px;font-size:20px;color:var(--muted)}}
"""
    menu = '<div class="menu-top"><span>Ansehen</span><span>Musik</span><span>Spielen</span><span>Zuhause</span><span class="focus">Apps</span></div>'
    header = menu + tools()
    mini = "".join(banner(a, 224, 126) for a in ["videothek", "kino", "klangwelt"])
    body = f"""<div class="wall"></div>
<div class="cap2">
 <div class="k">{icon("livetv", 44)}Live-TV · zuletzt verwendet</div>
 <h1>Über den Alpen</h1>
 <div class="l">Alpen 1 · Dokumentation · noch 32 Min.</div>
 <div class="progress"><i style="width:28%"></i></div>
 <div class="acts"><div class="btn">{PLAY}Alpen 1 weiterschauen</div><div class="btn">Alle Apps ›</div></div>
</div>
<div class="mini"><span class="lbl">Ebenfalls zuletzt</span>{mini}</div>
<div class="dots"><i class="on"></i><i></i><i></i><i></i></div>"""
    page_c("apps_startmenue", "none", header, body, style)


# =====================================================================================================================
# Klar: B in Klar's tokens (light gradient + page art at 24 %, the rim on cards, the Lichtsaum on controls)
# =====================================================================================================================
def klar_tools():
    """Klar's header tools with the bell first (owner 2026-12-04), drawn with pages_benachrichtigungen's classes."""
    return k_tools("plain").replace(f'<div class="kt">{T_BELL}</div>', "").replace(
        '<div class="kh">', f'<div class="kh"><div class="kt">{T_BELL}</div>', 1)


def klar():
    css = K_CSS + STYLE.replace("var(--ink)", "#fff") + f"""
.art{{background-image:url({A}designs/clear/landscape.jpg);opacity:.32}}
.ktitle{{position:absolute;left:var(--margin);top:120px}}
.ktitle h1{{font-size:64px;font-weight:700}}.ktitle p{{font-size:24px;margin-top:6px}}
.kback{{position:absolute;left:var(--margin);top:56px;font-size:24px}}
.kstage{{position:absolute;left:var(--margin);right:var(--margin);top:262px;height:400px;border-radius:30px;overflow:hidden;
  background:url({A}designs/clear/landscape.jpg) right center/cover;box-shadow:0 30px 70px rgba(27,40,72,.25)}}
.kstage::after{{content:"";position:absolute;inset:0;background:linear-gradient(90deg,rgba(20,18,51,.9),rgba(20,18,51,.55) 45%,rgba(20,18,51,0) 75%)}}
.kc{{position:absolute;left:56px;top:46px;z-index:2;color:#fff}}
.kc .k{{display:flex;align-items:center;gap:14px;font-size:22px;font-weight:500}}
.kc h2{{font-size:62px;font-weight:700;margin:16px 0 8px;letter-spacing:-.01em}}
.kc .l{{font-size:23px;opacity:.9}}
.kc .bar{{width:380px;height:5px;border-radius:3px;background:rgba(255,255,255,.35);margin-top:18px}}.kc .bar i{{display:block;height:100%;width:28%;background:#fff;border-radius:3px}}
.kc .acts{{display:flex;gap:14px;margin-top:30px}}
.kbtn2{{height:64px;padding:0 28px;border-radius:32px;background:#ffffff40;color:#fff;display:flex;align-items:center;gap:12px;font-size:23px;font-weight:700}}
.kbtn2 svg{{width:22px;height:22px;fill:#fff}}
.krow{{position:absolute;left:var(--margin);top:772px;display:flex;gap:26px}}
.krow .lb{{position:absolute;top:-44px;font-size:24px;font-weight:700}}
.krow .ban{{border-radius:20px;box-shadow:0 14px 30px rgba(27,40,72,.25)}}
.krow .ban.focus{{outline:none;transform:none;box-shadow:0 0 0 4px #fff,0 0 0 6px #1b2848,0 20px 40px rgba(27,40,72,.3)}}
.krow .nm{{font-size:22px;font-weight:700;margin-top:18px}}
.live{{display:inline-flex;align-items:center;gap:10px}}.live i{{width:10px;height:10px;border-radius:5px;background:var(--on)}}
"""
    tiles = "".join(f'<div>{banner(a, 290, 163, focus=(i == 0))}' + ('<div class="nm">Live-TV</div>' if i == 0 else "") + '</div>'
                    for i, a in enumerate(ROW[:5]))
    body = f"""<div class="art"></div>{klar_tools()}
<div class="kback">‹ Zurück</div>
<div class="ktitle"><h1>Apps</h1><p>Wähle eine App.</p></div>
<div class="kstage"><div class="kc">
 <div class="k">{icon("livetv", 44)}<span class="live"><i></i>Live-TV · jetzt auf Alpen 1</span></div>
 <h2>Über den Alpen</h2><div class="l">Dokumentation · 20:15 – 21:00 · noch 32 Min.</div>
 <div class="bar"><i></i></div>
 <div class="acts"><div class="kbtn2">{PLAY}Alpen 1 weiterschauen</div><div class="kbtn2">Programm</div></div>
</div></div>
<div class="krow"><span class="lb">Deine Apps</span>{tiles}</div>"""
    html = f"""<!doctype html><html lang="de"><head><meta charset="utf-8"><title>Klar · apps</title><style>{css}</style></head>
<body>{body}</body></html>"""
    open(os.path.join(HERE, "apps_klar_buehne.html"), "w").write(html)


# =====================================================================================================================
NAMES = {  # HTML/PNG here → JPG in docs/design/apps/
    "apps_a_raster": "a1-raster",
    "apps_b_buehne": "b1-buehne",
    "apps_b_buehne_app": "b2-buehne-app",
    "apps_b_optionen": "b3-optionen",
    "apps_b_anordnen": "b4-anordnen",
    "apps_startmenue": "b5-startmenue",
    "apps_klar_buehne": "b6-klar",
    "apps_c_regal": "c1-regal",
    "apps_b_karte": "b7-buehne-karte",
    "apps_b_karte_musik": "b8-buehne-karte-musik",
}


def main():
    raster()
    buehne_live()
    buehne_generic()
    buehne_options()
    buehne_arrange()
    regal()
    start_menu()
    klar()
    buehne_card("apps_b_karte", "clipwelt", "Videos", "Zuletzt geöffnet heute, 18:05", "#3f7d2a", "#10240c", 3)
    buehne_card("apps_b_karte_musik", "klangwelt", "Musik", "Über Navi noch nicht geöffnet", "#7a2fa3", "#1d0a2a", 4)


if __name__ == "__main__":
    if "--names" in sys.argv:
        print(" ".join(NAMES))
    else:
        main()
