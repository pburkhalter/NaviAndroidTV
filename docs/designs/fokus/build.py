#!/usr/bin/env python3
"""Writes the Fokus mockups (docs/designs.md → Fokus) as HTML next to this file; ./render.sh turns them into PNGs.

Only the repo's own pictures (Klar's art, the weather pictures) and made-up titles. Run: python3 -I build.py
"""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
A = "../../../app/src/main/assets/"

SEARCH = '<svg viewBox="0 0 24 24"><circle cx="10.5" cy="10.5" r="6.5"/><path d="M15.5 15.5 21 21"/></svg>'
VIEWS = '<svg viewBox="0 0 24 24"><rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><rect x="13" y="13" width="7" height="7" rx="1.5"/></svg>'
PLAY = '<svg viewBox="0 0 24 24"><path d="M7 4.5v15l12.5-7.5z"/></svg>'
PAUSE = '<svg viewBox="0 0 24 24"><path d="M6 5h4v14H6zM14 5h4v14h-4z"/></svg>'
STAR = '<svg viewBox="0 0 24 24"><path d="M12 3.5l2.6 5.5 6 .7-4.4 4.1 1.2 5.9L12 16.8 6.6 19.7l1.2-5.9L3.4 9.7l6-.7z"/></svg>'
CHECK = '<svg class="ok" viewBox="0 0 24 24"><path d="M5 12.5 10 17l9-10"/></svg>'
PROFILE = '<svg viewBox="0 0 24 24"><circle cx="12" cy="8" r="4"/><path d="M4 21c1.5-4 4.5-6 8-6s6.5 2 8 6"/></svg>'
TIME = '<div class="time"><b>20:14</b><small>Mo., 1. Dezember</small></div>'


def right(views=False, focus=None):
    v = f'<div class="icon{" focus" if focus == "views" else ""}">{VIEWS}</div>' if views else ""
    p = f'<div class="icon{" focus" if focus == "profile" else ""}">{PROFILE}</div>'
    return f'<div class="right">{v}<div class="icon">{SEARCH}</div>{p}{TIME}</div>'


def path(*segs, focus=None, views=False, rfocus=None):
    """The path: every part is a place to go back to (Left/Right walk it, OK goes there); no menus."""
    parts = []
    for i, s in enumerate(segs):
        cls = "seg" + (" here" if i == len(segs) - 1 else "") + (" focus" if focus == i else "")
        parts.append(f'<span class="{cls}">{s}</span>')
    return '<div class="path">' + '<span class="sep">·</span>'.join(parts) + "</div>" + right(views, rfocus)


def page(name, img, header, body, style=""):
    html = f"""<!doctype html>
<html lang="de"><head><meta charset="utf-8"><title>Fokus · {name}</title>
<link rel="stylesheet" href="fokus.css">
<style>{style}</style></head>
<body style="--img:url({A}{img})">
  <div class="field"></div><div class="veil"></div>
  <div class="header">{header}</div>
{body}
</body></html>
"""
    open(os.path.join(HERE, name + ".html"), "w").write(html)


# ---- Home: Klar's live cards, reduced to picture + two lines; the action only under the focused one -------------
def home():
    style = """
.hello{position:absolute;left:var(--margin);top:150px}
.hello h1{font-size:64px;font-weight:700;letter-spacing:-.02em}
.hello p{font-size:26px;color:var(--muted);margin-top:8px;font-weight:300}
.cards{position:absolute;left:var(--margin);right:var(--margin);top:348px;display:flex;gap:32px}
.c{flex:1;min-width:0}
.c .what{font-size:22px;color:var(--muted);margin-bottom:14px;display:flex;align-items:center;gap:10px}
.c .what i{width:9px;height:9px;border-radius:5px;background:var(--accent)}
.c .pic{height:400px;box-shadow:0 24px 50px rgba(0,0,0,.4)}
.c .l1{font-size:27px;font-weight:500;margin-top:20px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.c .l2{font-size:21px;color:var(--muted);margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.c .act{margin-top:22px}
.temp{position:absolute;left:22px;bottom:18px;font-size:64px;font-weight:300;text-shadow:0 2px 16px rgba(0,0,0,.45)}
.mini{display:flex;gap:10px;margin-top:22px}.mini span{height:48px;padding:0 18px;border-radius:24px;background:var(--calm);font-size:20px;display:flex;align-items:center}
.mini span.on{color:var(--accent)}
"""
    def card(what, img, l1, l2, focus=False, live=False, extra="", pos=""):
        dot = "<i></i>" if live else ""
        return (f'<div class="c"><div class="what">{dot}{what}</div>'
                f'<div class="pic{" focus" if focus else ""}" style="background-image:url({A}{img}){pos}">{extra}</div>'
                f'<div class="l1">{l1}</div><div class="l2">{l2}</div>')
    body = f"""<div class="hello"><h1>Guten Abend.</h1><p>Was möchtest du heute sehen?</p></div>
<div class="cards">
  {card("Serien", "designs/clear/aurora.jpg", "Nordlicht", "S2 · F4 · 18 Min übrig", focus=True,
        extra='<div class="progress"><i style="width:58%"></i></div>', pos=";background-position:60% 50%")}
    <div class="act"><div class="btn" style="height:52px;font-size:22px">{PLAY}Weiter ansehen</div></div></div>
  {card("Filme", "designs/clear/landscape.jpg", "Über den Alpen", "Neu in deiner Bibliothek", pos=";background-position:30% 50%")}</div>
  {card("Musik", "designs/clear/lake.jpg", "Stille Wasser", "Lina Aurel · Wohnzimmer", live=True)}</div>
  {card("Spielen", "designs/clear/console.jpg", "Konsole bereit", "Zuletzt: Sternenpfad")}</div>
  {card("Zuhause", "weather/night-partly-cloudy.jpg", "Leicht bewölkt", "3 Lichter an", extra='<div class="temp">12°</div>')}</div>
</div>"""
    page("home", "designs/clear/aurora.jpg", '<div class="path"><span class="seg here">Home</span></div>' + right(), body, style)


# ---- Serien: the owner's reference grid -----------------------------------------------------------------------
GRID = [
    ("Drama", [("weather/night-fog.jpg", "Die Stille dazwischen", "serif"), ("designs/clear/aurora.jpg", "Nordlicht", "", ";background-position:62% 50%", True),
               ("designs/clear/kitchen.jpg", "Haus am Hang", "serif"), ("weather/day-rain.jpg", "Regenzeit", ""),
               ("designs/clear/bedroom.jpg", "Zimmer 12", "serif", ";background-position:30% 50%"), ("weather/night-snow.jpg", "Schneegrenze", "top"),
               ("designs/clear/start_watch.jpg", "Talwärts", "")]),
    ("Dokumentation", [("designs/clear/lake.jpg", "Seenland", ""), ("weather/day-snow.jpg", "Ein Jahr im Eis", "serif"),
                       ("designs/clear/landscape.jpg", "Über den Alpen", "", ";background-position:20% 50%"), ("weather/night-clear.jpg", "Sternstunden", "top"),
                       ("weather/day-fog.jpg", "Nebelwald", "serif"), ("designs/clear/start_music.jpg", "Klangräume", ""),
                       ("weather/day-partly-cloudy.jpg", "Wolkenbilder", "serif")]),
    ("Familie", [("designs/clear/living-room.jpg", "Zuhause", ""), ("weather/day-clear.jpg", "Sommerferien", ""),
                 ("weather/night-partly-cloudy.jpg", "Mondkinder", "serif"), ("weather/day-thunder.jpg", "Donnerwetter", ""),
                 ("designs/clear/console.jpg", "Level 7", "top"), ("weather/day-sleet.jpg", "Graupel", ""), ("weather/night-rain.jpg", "Nachtzug", "serif")]),
]


def serien(name="serien", seg_focus=None):
    def poster(img, t, cls="", extra="", focus=False):
        f = " focus" if focus and seg_focus is None else ""
        return f'<div class="pic poster shade{f}" style="background-image:url({A}{img}){extra}"><div class="t {cls}">{t}</div></div>'
    rows = "".join(f'<div class="block"><div class="label">{n}</div><div class="row">{"".join(poster(*p) for p in ps)}</div></div>' for n, ps in GRID)
    style = ".grid{position:absolute;left:var(--margin);top:150px}.block{margin-bottom:36px}"
    page(name, "designs/clear/aurora.jpg", path("Home", "Serien", focus=seg_focus, views=True), f'<div class="grid">{rows}</div>', style)


# ---- Details: poster left, chapters right (owner's example) -------------------------------------------------
DET_STYLE = f"""
.poster-l{{position:absolute;left:176px;top:170px;width:420px;height:630px;border-radius:10px;background:url({A}designs/clear/aurora.jpg) 62% 50%/cover;box-shadow:0 40px 90px rgba(0,0,0,.5)}}
.poster-l .t{{position:absolute;left:0;right:0;bottom:40px;text-align:center;font-size:30px;font-weight:700;letter-spacing:.3em;text-transform:uppercase}}
.acts{{position:absolute;left:176px;top:840px;display:flex;gap:16px}}
.col{{position:absolute;left:720px;top:160px;right:var(--margin)}}
.col h1{{font-size:76px;font-weight:700;letter-spacing:-.02em;margin-bottom:14px}}
.parts{{position:absolute;left:720px;top:400px;width:240px}}
.parts div{{height:56px;display:flex;align-items:center;font-size:26px;color:var(--muted);padding-left:22px;border-left:3px solid transparent;margin-bottom:8px}}
.parts .on{{color:var(--ink);border-left-color:var(--ink)}}
.parts small{{margin-left:10px;color:var(--dim);font-size:22px}}
.body{{position:absolute;left:1000px;top:408px;right:var(--margin)}}
.facts{{display:grid;grid-template-columns:150px 1fr;row-gap:10px;font-size:22px;margin-top:30px}}.facts span{{color:var(--muted)}}
.score{{display:flex;gap:80px;margin-top:40px}}.score b{{display:block;font-size:34px;font-weight:500}}.score small{{font-size:19px;color:var(--muted)}}

/* owner 2026-12-01: the three buttons together as wide as the cover */
.acts{{width:420px}}.acts .btn:first-child{{flex:1;justify-content:center;padding:0 20px}}"""


def details():
    body = f"""<div class="poster-l"><div class="t">Nordlicht</div></div>
<div class="acts"><div class="btn focus">{PLAY}Weiter · S2 F4</div><div class="btn sq">{STAR}</div><div class="btn sq"><svg viewBox="0 0 24 24" style="width:26px;height:26px"><circle cx="5" cy="12" r="2.2"/><circle cx="12" cy="12" r="2.2"/><circle cx="19" cy="12" r="2.2"/></svg></div></div>
<div class="col"><h1>Nordlicht</h1><div class="meta"><span>2024</span><span>Drama, Mystery</span><span>3 Staffeln · 22 Folgen</span><span>16+</span><span>4K HDR · 5.1</span></div></div>
<div class="parts"><div class="on">Übersicht</div><div>Folgen<small>›</small></div><div>Ähnliche</div><div>Besetzung</div></div>
<div class="body">
 <p class="desc">Als im Bergdorf der Strom ausfällt, bleibt Mira mit einer Nachricht allein, die sie nicht hätte lesen sollen. Drei Winter, ein Dorf, das schweigt, und ein Licht am Himmel, das jede Nacht näher kommt.</p>
 <div class="facts"><span>Idee</span><div>Anna Keller</div><span>Mit</span><div>Lea Brunner<br>Jonas Imhof<br>Sara Tanner</div></div>
 <div class="score"><div><b>8,4/10</b><small>Community</small></div><div><b>92 %</b><small>Kritiken</small></div></div>
</div>"""
    page("details", "designs/clear/aurora.jpg", path("Home", "Serien", "Nordlicht"), body, DET_STYLE)


# ---- Folgen: a view of their own over the whole width, three ways to show them ---------------------------------
EPS = [
    (1, "weather/night-snow.jpg", "Rückkehr", "Mira kommt nach zehn Jahren zurück ins Dorf, das sie nie vermisst hat.", "51 Min", "seen"),
    (2, "designs/clear/bedroom.jpg", "Das leere Zimmer", "Im Haus der Mutter ist ein Zimmer abgeschlossen, und niemand hat den Schlüssel.", "47 Min", "seen"),
    (3, "weather/night-fog.jpg", "Nebel über dem See", "Mira folgt der Spur zum alten Bootshaus und findet mehr, als sie wollte.", "49 Min", "seen"),
    (4, "weather/night-thunder.jpg", "Die lange Nacht", "Der Strom fällt aus, die Nachricht bleibt. Eine Nacht, in der alle Türen offen stehen.", "18 Min übrig", 58),
    (5, "designs/clear/kitchen.jpg", "Am Tisch", "Ein Abendessen, bei dem niemand isst und jeder etwas verschweigt.", "44 Min", None),
    (6, "weather/day-snow.jpg", "Neuschnee", "Die Spuren sind weg, die Fragen nicht. Jonas bricht sein Schweigen.", "47 Min", None),
    (7, "designs/clear/living-room.jpg", "Besuch", "Eine Fremde klopft an, und sie kennt Miras Namen.", "50 Min", None),
    (8, "weather/night-clear.jpg", "Nordlicht", "Das Licht steht über dem Dorf. Was es will, weiss jetzt jeder.", "58 Min", None),
]
EP_STYLE = """
.seasons{position:absolute;left:var(--margin);top:148px;display:flex;gap:44px;font-size:26px;font-weight:500;color:var(--muted)}
.seasons .on{color:var(--ink);position:relative}.seasons .on::after{content:"";position:absolute;left:0;right:0;bottom:-12px;height:3px;border-radius:2px;background:var(--ink)}
.seasons small{font-weight:400;color:var(--dim);margin-left:8px;font-size:22px}
.eps{position:absolute;left:var(--margin);top:232px;right:0}
.num{font-size:21px;color:var(--muted);margin-right:6px}
.ok{width:26px;height:26px;stroke:var(--ink);fill:none;stroke-width:2.5}
.badge-seen{position:absolute;right:12px;top:12px;width:34px;height:34px;border-radius:17px;background:rgba(0,0,0,.55);display:flex;align-items:center;justify-content:center}
.badge-seen .ok{width:20px;height:20px;stroke-width:3}
"""
SEASONS = '<div class="seasons"><span>Staffel 1</span><span class="on">Staffel 2</span><span>Staffel 3</span></div>'


def ep_marks(state):
    if state == "seen":
        return f'<span class="badge-seen">{CHECK}</span>'
    if isinstance(state, int):
        return f'<div class="progress"><i style="width:{state}%"></i></div>'
    return ""


def folgen_bilder():
    style = EP_STYLE + """
.big{width:760px;flex:none}.big .pic{height:428px}
.big .tt{font-size:28px;font-weight:500;margin-top:22px}.big .sub{font-size:21px;color:var(--muted);margin-top:6px}
.big .d{font-size:22px;line-height:33px;color:#c4c8cf;font-weight:300;margin-top:14px;width:720px}
"""
    tiles = "".join(
        f'<div class="big"><div class="pic{" focus" if n == 4 else ""}" style="background-image:url({A}{img})">{ep_marks(st)}</div>'
        f'<div class="tt"><span class="num">{n}</span>{t}</div><div class="sub">{d}</div><div class="d">{desc}</div></div>'
        for n, img, t, desc, d, st in EPS[2:6])
    body = f'{SEASONS}<div class="eps"><div class="row" style="margin-left:-800px">{tiles}</div></div>'
    page("folgen_bilder", "weather/night-thunder.jpg", path("Home", "Serien", "Nordlicht", "Folgen", views=True), body, style)


def folgen_raster(panel=True):
    style = EP_STYLE + """
.grid4{display:grid;grid-template-columns:repeat(4,402px);gap:34px 40px}
.g .pic{height:226px}.g .tt{font-size:23px;margin-top:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.g .sub{font-size:19px;color:var(--muted);margin-top:4px}
.panel{position:absolute;right:var(--margin);top:118px;width:420px;padding:22px;border-radius:18px;background:rgba(24,25,29,.95);box-shadow:0 30px 80px rgba(0,0,0,.55);z-index:6}
.panel h3{font-size:20px;color:var(--muted);font-weight:500;margin:4px 8px 12px}
.seg3{display:flex;gap:8px;margin-bottom:18px}.seg3 div{flex:1;height:52px;border-radius:26px;background:var(--calm);display:flex;align-items:center;justify-content:center;font-size:21px}
.seg3 .on{background:var(--ink);color:#0b0c0e}
.tg{display:flex;align-items:center;height:56px;padding:0 8px;font-size:22px}.tg i{margin-left:auto;width:50px;height:28px;border-radius:14px;background:rgba(255,255,255,.2);position:relative}
.tg i::after{content:"";position:absolute;left:3px;top:3px;width:22px;height:22px;border-radius:11px;background:var(--ink)}.tg i.on{background:var(--accent)}.tg i.on::after{left:25px;background:#0b0c0e}
"""
    tiles = "".join(
        f'<div class="g"><div class="pic{" focus" if n == 4 and not panel else ""}" style="background-image:url({A}{img})">{ep_marks(st)}</div>'
        f'<div class="tt"><span class="num">{n}</span>{t}</div><div class="sub">{d}</div></div>'
        for n, img, t, desc, d, st in EPS)
    pnl = """<div class="panel"><h3>Darstellung</h3><div class="seg3"><div>Bilder</div><div class="on">Raster</div><div>Liste</div></div>
<div class="tg">Beschreibung zeigen<i class="on"></i></div><div class="tg">Gesehene ausblenden<i></i></div><div class="tg">Neueste zuerst<i></i></div></div>""" if panel else ""
    body = f'{SEASONS}<div class="eps"><div class="grid4"{" style=opacity:.5" if panel else ""}>{tiles}</div></div>{pnl}'
    page("folgen_raster", "weather/night-thunder.jpg", path("Home", "Serien", "Nordlicht", "Folgen", views=True, rfocus="views" if panel else None), body, style)


def folgen_liste():
    style = EP_STYLE + """
.list{width:1728px}
.li{display:flex;align-items:center;gap:28px;height:132px;padding:0 20px;border-radius:14px}
.li.focus{background:rgba(255,255,255,.1);outline:3px solid var(--ink);outline-offset:2px}
.li .n{width:34px;font-size:26px;color:var(--muted);text-align:right}
.li .pic{width:192px;height:108px;box-shadow:none}
.li .tt{flex:1;min-width:0}.li .tt b{display:block;font-size:26px;font-weight:500}
.li .tt span{display:block;font-size:21px;color:var(--muted);margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.li .d{width:180px;text-align:right;font-size:21px;color:var(--muted)}.li .m{width:34px}
"""
    rows = "".join(
        f'<div class="li{" focus" if n == 4 else ""}"><div class="n">{n}</div><div class="pic" style="background-image:url({A}{img})">'
        f'{ep_marks(st) if isinstance(st, int) else ""}</div><div class="tt"><b>{t}</b><span>{desc}</span></div><div class="d">{d}</div>'
        f'<div class="m">{CHECK if st == "seen" else ""}</div></div>'
        for n, img, t, desc, d, st in EPS[:6])
    body = f'{SEASONS}<div class="eps"><div class="list">{rows}</div></div>'
    page("folgen_liste", "weather/night-thunder.jpg", path("Home", "Serien", "Nordlicht", "Folgen", views=True), body, style)


# ---- Home with Klar's live cards, minimal; every action one shape (owner's choice 2026-12-01) -------------------
def home_live(name="home_live_einheitlich"):
    """Klar's live cards (header, picture, two lines, action row) kept minimal; every action in one shape (owner
    2026-12-01: „verschiedene Button-Designs, angleichen?“): pills of one height with a leading sign, round buttons of
    the same height for the player, the favourites as pills whose sign lights in the accent when on. Musik's cover sits
    in the middle of a full-width stage of itself, blurred (Klar's music card)."""
    style = """
.hello{position:absolute;left:var(--margin);top:150px}
.hello h1{font-size:64px;font-weight:700;letter-spacing:-.02em}
.hello p{font-size:26px;color:var(--muted);margin-top:8px;font-weight:300}
.cards{position:absolute;left:var(--margin);right:var(--margin);top:330px;display:flex;gap:28px}
.lc{flex:1;min-width:0;height:560px;border-radius:18px;background:rgba(255,255,255,.055);padding:26px 24px 24px;display:flex;flex-direction:column}
.lc.focus{outline:3px solid var(--ink);outline-offset:5px}
.lc h3{font-size:28px;font-weight:600}.lc .sub{font-size:20px;color:var(--muted);margin-top:4px;display:flex;align-items:center;gap:9px}
.lc .sub i{width:8px;height:8px;border-radius:4px;background:var(--accent)}
.lc .stage{margin-top:20px;height:210px;border-radius:10px;background:center/cover;position:relative;overflow:hidden}
.lc .stage .progress{position:absolute;left:12px;right:12px;bottom:12px}
.lc .stage.cover{background:none}
.lc .stage.cover .blur{position:absolute;inset:-40px;background:var(--c) center/cover;filter:blur(28px) saturate(1.3);opacity:.9}
.lc .stage.cover .blur::after{content:"";position:absolute;inset:0;background:rgba(11,12,14,.25)}
.lc .stage.cover .art{position:absolute;left:50%;top:15px;width:180px;height:180px;margin-left:-90px;border-radius:8px;background:var(--c) center/cover;box-shadow:0 14px 30px rgba(0,0,0,.45)}
.lc .l1{font-size:27px;font-weight:500;margin-top:20px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.lc .l2{font-size:20px;color:var(--muted);margin-top:5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.lc .row{margin-top:auto;display:flex;gap:12px}
.pill{height:56px;flex:1;min-width:0;border-radius:28px;background:var(--calm);display:flex;align-items:center;justify-content:flex-start;gap:12px;padding:0 20px;font-size:22px;font-weight:500;white-space:nowrap}
.pill svg{width:20px;height:20px;fill:var(--ink);flex:none}
.pill.on svg{fill:var(--accent)}
.pill span{overflow:hidden;text-overflow:ellipsis}
.row.two .pill{padding:0 16px;gap:10px;font-size:21px}
.round{width:56px;height:56px;border-radius:28px;background:var(--calm);display:flex;align-items:center;justify-content:center}
.round svg{width:22px;height:22px;fill:var(--ink)}
.ctl{justify-content:center}
.temp{position:absolute;left:18px;bottom:12px;font-size:52px;font-weight:300;text-shadow:0 2px 14px rgba(0,0,0,.45)}
"""
    PREV = '<svg viewBox="0 0 24 24"><path d="M6 5h3v14H6zM10 12l9-7v14z"/></svg>'
    NEXT = '<svg viewBox="0 0 24 24"><path d="M15 5h3v14h-3zM14 12 5 5v14z"/></svg>'
    BULB = '<svg viewBox="0 0 24 24"><path d="M12 2.5a6.5 6.5 0 0 0-3.8 11.8c.5.4.8 1 .8 1.6V17h6v-1.1c0-.6.3-1.2.8-1.6A6.5 6.5 0 0 0 12 2.5zM9 19h6v1.2c0 .7-.6 1.3-1.3 1.3h-3.4c-.7 0-1.3-.6-1.3-1.3z"/></svg>'
    SPARK = '<svg viewBox="0 0 24 24"><path d="M12 2l1.8 6.2L20 10l-6.2 1.8L12 18l-1.8-6.2L4 10l6.2-1.8zM19 15l.9 2.6 2.6.9-2.6.9L19 22l-.9-2.6-2.6-.9 2.6-.9z"/></svg>'
    PAD = '<svg viewBox="0 0 24 24"><path d="M7 7h10a5 5 0 0 1 4.8 6.3l-1 3.6a2.4 2.4 0 0 1-4 1L15 16H9l-1.8 1.9a2.4 2.4 0 0 1-4-1l-1-3.6A5 5 0 0 1 7 7zm0 3v1.5H5.5V13H7v1.5h1.5V13H10v-1.5H8.5V10zm9 .5a1 1 0 1 0 0 2 1 1 0 0 0 0-2zm2 2a1 1 0 1 0 0 2 1 1 0 0 0 0-2z"/></svg>'
    cover = f"--c:url({A}designs/clear/lake.jpg)"
    body = f"""<div class="hello"><h1>Guten Abend.</h1><p>Was möchtest du heute sehen?</p></div>
<div class="cards">
 <div class="lc focus"><h3>Ansehen</h3><div class="sub">Weiterschauen</div>
  <div class="stage" style="background-image:url({A}designs/clear/aurora.jpg)"><div class="progress"><i style="width:58%"></i></div></div>
  <div class="l1">Nordlicht</div><div class="l2">S2 · F4 · Die lange Nacht</div>
  <div class="row"><div class="pill">{PLAY}<span>Weiter ansehen</span></div></div></div>
 <div class="lc"><h3>Musik</h3><div class="sub"><i></i>Läuft · Wohnzimmer</div>
  <div class="stage cover" style="{cover}"><div class="blur"></div><div class="art"></div></div>
  <div class="l1">Stille Wasser</div><div class="l2">Lina Aurel</div>
  <div class="row ctl"><div class="round">{PREV}</div><div class="round">{PAUSE}</div><div class="round">{NEXT}</div></div></div>
 <div class="lc"><h3>Spielen</h3><div class="sub">Konsole bereit</div>
  <div class="stage" style="background-image:url({A}designs/clear/console.jpg);background-position:70% 50%"></div>
  <div class="l1">PlayStation 5</div><div class="l2">Zuletzt: Sternenpfad</div>
  <div class="row"><div class="pill">{PAD}<span>Konsole öffnen</span></div></div></div>
 <div class="lc"><h3>Zuhause</h3><div class="sub">3 Lichter an</div>
  <div class="stage" style="background-image:url({A}weather/night-partly-cloudy.jpg)"><div class="temp">12°</div></div>
  <div class="l1">Leicht bewölkt</div><div class="l2">Heute 4° bis 13°</div>
  <div class="row two"><div class="pill on">{BULB}<span>Deckenlicht</span></div><div class="pill">{SPARK}<span>Kino</span></div></div></div>
</div>"""
    page(name, "designs/clear/aurora.jpg", '<div class="path"><span class="seg here">Home</span></div>' + right(), body, style)


if __name__ == "__main__":
    home()
    home_live()
    serien()
    serien("serien_pfad", seg_focus=0)
    details()
    folgen_bilder()
    folgen_raster()
    folgen_liste()
