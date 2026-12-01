#!/usr/bin/env python3
"""Fokus mockups v3, dark: Zuhause and the system pages (settings, search, profile, wizard, phone page, pairing).

Uses build.py's page/path helpers; only the repo's own pictures and made-up names. Run: python3 pages_zuhause_system.py
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702,F403
import random

ROOM_LIVING = "designs/clear/living-room.jpg"
ROOM_KITCHEN = "designs/clear/kitchen.jpg"
ROOM_BED = "designs/clear/bedroom.jpg"
NEUTRAL = "weather/night-clear.jpg"


def ic(d):
    return f'<svg viewBox="0 0 24 24">{d}</svg>'


BULB = ic('<path d="M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z"/>')
BLINDS = ic('<path d="M4 4h16M5 4v16M19 4v16M5 8h14M5 12h14M5 16h14"/>')
THERMO = ic('<path d="M10 14V5a2 2 0 0 1 4 0v9a4 4 0 1 1-4 0z"/>')
PLUG = ic('<path d="M9 3v5M15 3v5M7 8h10v3a5 5 0 0 1-10 0zM12 16v5"/>')
SCENE = ic('<path d="M12 3l1.8 4.6L18 9l-4.2 1.4L12 15l-1.8-4.6L6 9l4.2-1.4zM18 15l.8 2.2L21 18l-2.2.8L18 21l-.8-2.2L15 18l2.2-.8z"/>')
TV = ic('<rect x="3" y="5" width="18" height="12" rx="2"/><path d="M8 21h8"/>')
SPEAKER = ic('<path d="M4 9h4l5-4v14l-5-4H4zM16 9a4 4 0 0 1 0 6"/>')
GRIP = ic('<path d="M8 6h.01M8 12h.01M8 18h.01M16 6h.01M16 12h.01M16 18h.01"/>')
CLOSE = ic('<path d="M6 6l12 12M18 6 6 18"/>')
PLUS = ic('<path d="M12 5v14M5 12h14"/>')
MINUS = ic('<path d="M5 12h14"/>')
DEL = ic('<path d="M9 6h11v12H9l-6-6zM12 9l5 6M17 9l-5 6"/>')

# Shared bits of these pages (icons as strokes, tiles, rows, sliders, dialogs).
BASE = """
.buttons{display:flex;gap:16px}
.ico svg{width:100%;height:100%;stroke:currentColor;fill:none;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round}
.tile{background:var(--calm);border-radius:14px;padding:22px 22px 20px;display:flex;flex-direction:column}
.tile .ico{width:38px;height:38px;color:var(--muted)}
.tile b{font-size:23px;font-weight:500;margin-top:auto;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.tile small{font-size:19px;color:var(--muted);margin-top:4px}
.tile.on .ico,.tile.on small{color:var(--accent)}
.tile.focus{background:var(--ink);color:#0b0c0e}.tile.focus .ico,.tile.focus small{color:#0b0c0e}
.tile.focus.on small{color:#7a5a12}
.h{font-size:21px;color:var(--muted);margin-bottom:14px}
.rowi{display:flex;align-items:center;gap:20px;height:68px;padding:0 20px;border-radius:12px;font-size:23px}
.rowi .ico{width:30px;height:30px;color:var(--muted);flex:none}
.rowi .v{margin-left:auto;color:var(--muted);font-size:21px}
.rowi.on .ico,.rowi.on .v{color:var(--accent)}
.rowi.focus{background:var(--ink);color:#0b0c0e}.rowi.focus .ico,.rowi.focus .v{color:#0b0c0e}
.slider{position:relative;height:10px;border-radius:5px;background:rgba(255,255,255,.18)}
.slider i{position:absolute;left:0;top:0;bottom:0;border-radius:5px;background:var(--ink)}
.slider u{position:absolute;top:50%;width:30px;height:30px;margin:-15px 0 0 -15px;border-radius:15px;background:var(--ink);box-shadow:0 2px 10px rgba(0,0,0,.4)}
.ctl{padding:24px 28px 30px;border-radius:16px;margin-bottom:18px}
.ctl .top{display:flex;font-size:23px;margin-bottom:22px}.ctl .top span{margin-left:auto;color:var(--muted)}
.ctl.focus{background:rgba(255,255,255,.1);outline:3px solid var(--ink);outline-offset:2px}
.ctl.focus .top span{color:var(--ink)}
.dim{position:absolute;inset:0;background:rgba(6,7,9,.35);z-index:4}
.dialog{position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);width:760px;padding:52px 56px 48px;border-radius:22px;background:rgba(24,25,29,.96);box-shadow:0 40px 120px rgba(0,0,0,.6);z-index:5}
.dialog h2{font-size:44px;font-weight:700;letter-spacing:-.01em;margin-bottom:14px}
.dialog p{font-size:23px;line-height:34px;color:#c4c8cf;font-weight:300}
.dialog .buttons{display:flex;gap:16px;margin-top:40px}
.dialog .note{font-size:19px;color:var(--muted);margin-top:26px}
.sub{font-size:24px;color:var(--muted);margin-top:8px;font-weight:300}
"""


def tile(icon, name, state, on=False, focus=False, w=None, h=150):
    cls = "tile" + (" on" if on else "") + (" focus" if focus else "")
    size = f"width:{w}px;" if w else ""
    return f'<div class="{cls}" style="{size}height:{h}px"><span class="ico">{icon}</span><b>{name}</b><small>{state}</small></div>'


def rowi(icon, name, value, on=False, focus=False):
    cls = "rowi" + (" on" if on else "") + (" focus" if focus else "")
    return f'<div class="{cls}"><span class="ico">{icon}</span>{name}<span class="v">{value}</span></div>'


# ---- Zuhause: favourites above the rooms ------------------------------------------------------------------
def zuhause():
    style = BASE + """
.wrap{position:absolute;left:var(--margin);right:var(--margin);top:150px}
.favs{display:grid;grid-template-columns:repeat(6,1fr);gap:24px;margin-bottom:46px}
.rooms{display:flex;gap:40px}
.room{width:402px}.room .pic{height:380px}
.room .cap{margin-top:16px;font-size:25px;font-weight:500}.room .cap small{display:block;font-size:20px;color:var(--muted);font-weight:400;margin-top:4px}
.room .cap small b{color:var(--accent);font-weight:400}
"""
    favs = "".join([
        tile(BULB, "Deckenlicht", "An · 70 %", on=True, focus=True),
        tile(SCENE, "Kino", "Szene"),
        tile(BLINDS, "Rollo Wohnzimmer", "40 % zu"),
        tile(THERMO, "Heizung", "21,5° · heizt", on=True),
        tile(BULB, "Leselampe", "Aus"),
        tile(SCENE, "Gute Nacht", "Szene"),
    ])
    def room(img, name, on, total, pos=""):
        state = f'<b>{on} von {total} an</b>' if on else f'Alles aus · {total} Geräte'
        return f'<div class="room"><div class="pic" style="background-image:url({A}{img}){pos}"></div><div class="cap">{name}<small>{state}</small></div></div>'
    body = f"""<div class="wrap">
 <div class="h">Favoriten</div><div class="favs">{favs}</div>
 <div class="h">Räume</div><div class="rooms">
  {room(ROOM_LIVING, "Wohnzimmer", 2, 6)}{room(ROOM_KITCHEN, "Küche", 1, 4)}{room(ROOM_BED, "Schlafzimmer", 0, 3)}{room("weather/day-partly-cloudy.jpg", "Balkon", 0, 2)}
 </div>
</div>"""
    page("zuhause", ROOM_LIVING, path("Home", "Zuhause", views=True), body, style)


# ---- Alle Geräte: every device in room columns --------------------------------------------------------------
def zuhause_alle():
    style = BASE + """
.state{position:absolute;right:var(--margin);top:150px;font-size:21px;color:var(--muted)}
.state b{color:var(--ink);font-weight:500}
.cols{position:absolute;left:var(--margin);right:var(--margin);top:150px;display:grid;grid-template-columns:repeat(4,1fr);gap:40px}
.cols .h{display:flex;align-items:baseline;gap:10px;font-size:24px;color:var(--ink);font-weight:500;margin:0 0 16px 20px}
.cols .h small{font-size:19px;color:var(--muted);font-weight:400}
.rowi{height:64px;font-size:22px;padding:0 18px;gap:16px}.rowi .ico{width:28px;height:28px}.rowi .v{font-size:19px}
"""
    cols = [
        ("Wohnzimmer", "2 an", [(BULB, "Deckenlicht", "70 %", True), (BULB, "Leselampe", "Aus", False), (BLINDS, "Rollo", "40 % zu", False),
                                (THERMO, "Heizung", "21,5°", True), (TV, "Fernseher", "Aus", False), (SPEAKER, "Lautsprecher", "Aus", False)]),
        ("Küche", "1 an", [(BULB, "Arbeitslicht", "100 %", True), (BULB, "Tischlampe", "Aus", False), (PLUG, "Kaffeemaschine", "Aus", False),
                           (PLUG, "Geschirrspüler", "Aus", False)]),
        ("Schlafzimmer", "alles aus", [(BULB, "Nachtlicht", "Aus", False), (BLINDS, "Rollo", "Offen", False), (THERMO, "Heizung", "18°", False)]),
        ("Balkon", "alles aus", [(BULB, "Lichterkette", "Aus", False), (PLUG, "Steckdose", "Aus", False)]),
    ]
    out = []
    for ci, (name, sub, devs) in enumerate(cols):
        rows = "".join(rowi(i, n, v, on=o, focus=(ci == 0 and k == 0)) for k, (i, n, v, o) in enumerate(devs))
        out.append(f'<div><div class="h">{name}<small>{sub}</small></div>{rows}</div>')
    body = f'<div class="cols" style="top:200px">{"".join(out)}</div><div class="state">Nach Raum · <b>Alle Geräte</b> · 15</div>'
    page("zuhause_alle", ROOM_LIVING, path("Home", "Zuhause", "Alle Geräte", views=True), body, style)


# ---- A room: its picture, devices and scenes -------------------------------------------------------------
def zuhause_raum():
    style = BASE + """
.hero{position:absolute;left:var(--margin);top:150px;width:560px}
.hero .pic{height:470px}
.hero h1{font-size:56px;font-weight:700;letter-spacing:-.02em;margin-top:30px}
.hero .sub b{color:var(--accent);font-weight:400}
.right2{position:absolute;left:760px;right:var(--margin);top:150px}
.devs{display:grid;grid-template-columns:repeat(3,1fr);gap:24px;margin-bottom:46px}
.scenes{display:flex;gap:16px}
"""
    devs = "".join([
        tile(BULB, "Deckenlicht", "An · 70 %", on=True, focus=True, h=210),
        tile(BULB, "Leselampe", "Aus", h=210),
        tile(BLINDS, "Rollo", "40 % zu", h=210),
        tile(THERMO, "Heizung", "21,5° · heizt", on=True, h=210),
        tile(TV, "Fernseher", "Aus", h=210),
        tile(SPEAKER, "Lautsprecher", "Aus", h=210),
    ])
    body = f"""<div class="hero"><div class="pic" style="background-image:url({A}{ROOM_LIVING})"></div>
<h1>Wohnzimmer</h1><div class="sub"><b>2 von 6 an</b> · 21,5° · 48 % Luftfeuchte</div></div>
<div class="right2"><div class="h">Geräte</div><div class="devs">{devs}</div>
<div class="h">Szenen</div><div class="scenes"><div class="btn">Kino</div><div class="btn">Lesen</div><div class="btn">Putzlicht</div><div class="btn">Alles aus</div></div></div>"""
    page("zuhause_raum", ROOM_LIVING, path("Home", "Zuhause", "Wohnzimmer"), body, style)


# ---- Control pages: the device's sign left, its controls right (like the details page) --------------------
CTRL_STYLE = BASE + """
.sign{position:absolute;left:176px;top:250px;width:420px;height:420px;border-radius:50%;display:flex;align-items:center;justify-content:center}
.sign .ico{width:150px;height:150px}
.acts{position:absolute;left:176px;top:760px;display:flex;gap:16px}
.col{position:absolute;left:720px;top:220px;right:var(--margin)}
.col h1{font-size:72px;font-weight:700;letter-spacing:-.02em}
.col .sub{margin-bottom:44px}
.col .sub b{color:var(--accent);font-weight:400}
.segm{display:flex;gap:10px}.segm div{height:56px;padding:0 30px;border-radius:28px;background:var(--calm);display:flex;align-items:center;font-size:22px}
.segm .cur{box-shadow:inset 0 0 0 2px var(--accent);color:var(--accent)}
.btn .ico{width:24px;height:24px}
"""


def zuhause_licht():
    body = f"""<div class="sign" style="background:radial-gradient(circle,rgba(245,196,107,.55),rgba(245,196,107,.12) 60%,rgba(245,196,107,0) 72%)"><span class="ico" style="color:var(--accent)">{BULB}</span></div>
<div class="acts"><div class="btn">{STAR}Zu Favoriten</div></div>
<div class="col"><h1>Deckenlicht</h1><div class="sub">Wohnzimmer · <b>An</b></div>
 <div class="ctl"><div class="top">Ein / Aus</div><div class="segm"><div class="cur">An</div><div>Aus</div></div></div>
 <div class="ctl focus"><div class="top">Helligkeit<span>70 %</span></div><div class="slider"><i style="width:70%"></i><u style="left:70%"></u></div></div>
 <div class="ctl"><div class="top">Farbtemperatur<span>2700 K · warm</span></div><div class="slider" style="background:linear-gradient(90deg,#f7b25a,#fff4e0,#cfe2ff)"><u style="left:22%"></u></div></div>
</div>"""
    page("zuhause_licht", ROOM_LIVING, path("Home", "Zuhause", "Wohnzimmer", "Deckenlicht"), body, CTRL_STYLE)


def zuhause_rollo():
    style = CTRL_STYLE + """
.win{position:absolute;left:216px;top:240px;width:340px;height:460px;border-radius:12px;overflow:hidden;background:url(%sweather/day-clear.jpg) center/cover;box-shadow:0 30px 70px rgba(0,0,0,.45)}
.win .bl{position:absolute;left:0;right:0;top:0;height:40%%;background:repeating-linear-gradient(180deg,#d9d4cb 0 22px,#b9b3a8 22px 25px)}
.win .bl::after{content:"";position:absolute;left:0;right:0;bottom:-6px;height:8px;background:#8d877c}
""" % A
    body = f"""<div class="win"><div class="bl"></div></div>
<div class="acts"><div class="btn">{STAR}Zu Favoriten</div></div>
<div class="col"><h1>Rollo</h1><div class="sub">Wohnzimmer · 40 % geschlossen</div>
 <div class="ctl"><div class="top">Bewegen</div><div class="buttons"><div class="btn">Auf</div><div class="btn">Stopp</div><div class="btn focus">Zu</div></div></div>
 <div class="ctl"><div class="top">Position<span>40 % zu</span></div><div class="slider"><i style="width:40%"></i><u style="left:40%"></u></div></div>
</div>"""
    page("zuhause_rollo", ROOM_LIVING, path("Home", "Zuhause", "Wohnzimmer", "Rollo"), body, style)


def zuhause_heizung():
    style = CTRL_STYLE + """
.ring{position:absolute;left:176px;top:240px;width:420px;height:420px}
.ring .val{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center}
.ring .val b{font-size:104px;font-weight:300;letter-spacing:-.03em}.ring .val small{font-size:22px;color:var(--muted);margin-top:4px}
.pm{display:flex;align-items:center;gap:30px}.pm .btn{width:72px;height:72px;padding:0;justify-content:center;border-radius:36px}
.pm .btn .ico{width:30px;height:30px}.pm b{font-size:44px;font-weight:300}
"""
    # A ring from 10° to 30°; the target 21.5° as an accent arc.
    import math
    r, cx = 190, 210
    def arc(frac):
        a0, a1 = math.radians(135), math.radians(135 + 270 * frac)
        x0, y0 = cx + r * math.cos(a0), cx + r * math.sin(a0)
        x1, y1 = cx + r * math.cos(a1), cx + r * math.sin(a1)
        return f'M{x0:.1f} {y0:.1f} A{r} {r} 0 {1 if 270 * frac > 180 else 0} 1 {x1:.1f} {y1:.1f}'
    svg = (f'<svg width="420" height="420"><path d="{arc(1)}" stroke="rgba(255,255,255,.16)" stroke-width="16" fill="none" stroke-linecap="round"/>'
           f'<path d="{arc(0.575)}" stroke="#f5c46b" stroke-width="16" fill="none" stroke-linecap="round"/></svg>')
    body = f"""<div class="ring">{svg}<div class="val"><b>21,5°</b><small>Im Raum 20,8°</small></div></div>
<div class="acts"><div class="btn">{STAR}Zu Favoriten</div></div>
<div class="col"><h1>Heizung</h1><div class="sub">Wohnzimmer · <b>heizt</b></div>
 <div class="ctl"><div class="top">Zieltemperatur</div><div class="pm"><div class="btn"><span class="ico">{MINUS}</span></div><b>21,5°</b><div class="btn focus"><span class="ico">{PLUS}</span></div></div></div>
 <div class="ctl"><div class="top">Betrieb</div><div class="segm"><div class="cur">Heizen</div><div>Auto</div><div>Eco</div><div>Aus</div></div></div>
</div>"""
    page("zuhause_heizung", ROOM_LIVING, path("Home", "Zuhause", "Wohnzimmer", "Heizung"), body, style)


# ---- A scene's confirmation over the room ----------------------------------------------------------------
def zuhause_szene():
    style = BASE + ".dialog .ico{display:block;width:56px;height:56px;color:var(--accent);margin-bottom:26px}"
    body = f"""<div class="dim"></div><div class="dialog"><span class="ico">{SCENE}</span>
<h2>Szene Kino starten?</h2><p>Dimmt das Deckenlicht auf 10 %, schaltet die Leselampe aus und schliesst das Rollo im Wohnzimmer.</p>
<div class="buttons"><div class="btn focus">Starten</div><div class="btn">Abbrechen</div></div></div>"""
    page("zuhause_szene", ROOM_LIVING, path("Home", "Zuhause", "Wohnzimmer"), body, style)


# ---- Favourites: order, remove, add ----------------------------------------------------------------------
def zuhause_favoriten():
    style = BASE + """
.list{position:absolute;left:var(--margin);top:160px;width:1100px}
.fav{display:flex;align-items:center;gap:22px;height:80px;padding:0 22px;border-radius:14px;font-size:24px}
.fav .ico{width:30px;height:30px;color:var(--muted);flex:none}
.fav .n{width:30px;color:var(--muted);font-size:21px;text-align:right}
.fav small{color:var(--muted);font-size:20px;margin-left:14px}
.fav .x{margin-left:auto;display:flex;gap:28px;color:var(--muted);font-size:20px}
.fav.focus{background:var(--ink);color:#0b0c0e}.fav.focus .ico,.fav.focus .n,.fav.focus small,.fav.focus .x{color:#0b0c0e}
.fav.add{color:var(--muted)}
.side{position:absolute;left:1300px;right:var(--margin);top:170px}
.side h2{font-size:40px;font-weight:700;margin-bottom:12px}
.side p{font-size:22px;line-height:34px;color:#c4c8cf;font-weight:300}
.keys{margin-top:30px;display:grid;grid-template-columns:auto 1fr;gap:12px 18px;font-size:20px;color:var(--muted)}
.keys b{color:var(--ink);font-weight:500;padding:4px 12px;border-radius:8px;background:var(--calm);text-align:center}
"""
    items = [(BULB, "Deckenlicht", "Wohnzimmer"), (SCENE, "Kino", "Szene"), (BLINDS, "Rollo", "Wohnzimmer"),
             (THERMO, "Heizung", "Wohnzimmer"), (BULB, "Leselampe", "Wohnzimmer")]
    rows = "".join(
        f'<div class="fav{" focus" if i == 1 else ""}"><span class="n">{i + 1}</span><span class="ico">{GRIP}</span>'
        f'<span class="ico">{icon}</span>{name}<small>{room}</small>'
        f'<span class="x">{"Verschieben · Entfernen" if i == 1 else ""}</span></div>'
        for i, (icon, name, room) in enumerate(items))
    rows += f'<div class="fav add"><span class="n"></span><span class="ico">{PLUS}</span>Favorit hinzufügen<small>5 von 6</small></div>'
    body = f"""<div class="list">{rows}</div>
<div class="side"><h2>Favoriten</h2><p>Sie stehen oben in Zuhause und die ersten zwei auf Home. Höchstens sechs.</p>
<div class="keys"><b>OK</b><span>aufnehmen und mit ▲ ▼ verschieben</span><b>◀</b><span>entfernen</span></div></div>"""
    page("zuhause_favoriten", ROOM_LIVING, path("Home", "Zuhause", "Favoriten"), body, style)


# ---- Einstellungen: a split list ------------------------------------------------------------------------
SET_STYLE = BASE + """
.list{position:absolute;left:var(--margin);top:150px;width:720px}
.list .rowi{height:66px}
.list .hd{font-size:20px;color:var(--muted);margin:22px 0 8px 20px}
.list .hd:first-child{margin-top:0}
.list .rowi .v{font-size:21px}
.panel2{position:absolute;left:960px;right:var(--margin);top:150px}
.panel2 h2{font-size:52px;font-weight:700;letter-spacing:-.01em;margin-bottom:10px}
.panel2 .parts{font-size:22px;color:var(--muted);margin-bottom:28px}
.panel2 p{font-size:23px;line-height:35px;color:#c4c8cf;font-weight:300;width:760px}
.opts{margin-top:36px;width:620px}
.opts div{display:flex;align-items:center;height:64px;padding:0 22px;border-radius:12px;font-size:23px;color:#d9dce1}
.opts div small{margin-left:14px;color:var(--muted);font-size:19px}
.opts .cur::after{content:"";margin-left:auto;width:10px;height:10px;border-radius:5px;background:var(--ink)}
.tg{width:56px;height:30px;border-radius:15px;background:rgba(255,255,255,.2);position:relative;margin-left:auto}
.tg::after{content:"";position:absolute;left:4px;top:4px;width:22px;height:22px;border-radius:11px;background:var(--ink)}
.tg.on{background:var(--accent)}.tg.on::after{left:30px;background:#0b0c0e}
.rowi.focus .tg{background:rgba(0,0,0,.25)}
"""
SETTINGS = [("Allgemein", "Sprache, Bedienung, Bereiche, TV-Box, Einrichtung"), ("Aussehen", "Design, Helligkeit, Fee"),
            ("Klänge", "Effekte, Lautstärke, Musik auf Home"), ("Ansehen", "Wiedergabe, Untertitel, Apps"), ("Musik", "Apps"),
            ("Quellen", "Konsolen und Eingänge"), ("Zuhause", "Wetter, Szenen, Wetterbilder"),
            ("Dienste & Zugänge", "Mediathek, Spotify, Konsolen, Fernzugang, Geräte"), ("System", "Version, Adressen, Android, Entwicklung")]


def einstellungen():
    rows = "".join(rowi("", n, "›", focus=(i == 0)).replace('<span class="ico"></span>', "") for i, (n, _) in enumerate(SETTINGS))
    body = f"""<div class="list">{rows}</div>
<div class="panel2"><h2>Allgemein</h2><div class="parts">Sprache · Bedienung · Bereiche · TV-Box · Einrichtung</div>
<p>Die Anzeigesprache, was Home zeigt, welche Bereiche es gibt, die Menü-Taste der Fernbedienung, Navi beim Einschalten und der Einrichtungsassistent.</p></div>"""
    page("einstellungen", NEUTRAL, path("Home", "Einstellungen"), body, SET_STYLE)


def einstellungen_aussehen():
    def r(n, v, focus=False, toggle=None):
        t = f'<span class="tg{" on" if toggle else ""}"></span>' if toggle is not None else f'<span class="v">{v}</span>'
        return f'<div class="rowi{" focus" if focus else ""}">{n}{t}</div>'
    rows = ('<div class="hd">Design</div>' + r("Design", "Fokus", focus=True) + r("Helligkeit", "Dunkel")
            + '<div class="hd">Fee</div>' + r("Fee zeigen", "", toggle=False) + r("Bewegung", "Lebhaft"))
    body = f"""<div class="list">{rows}</div>
<div class="panel2"><h2>Design</h2><div class="parts">Gilt nach einem Neustart</div>
<p>Wie Navi aussieht und wie die Seiten aufgebaut sind. Inhalte, Einstellungen und Logins bleiben gleich.</p>
<div class="opts"><div>Klar<small>Helle Seiten, Live-Karten</small></div><div class="cur">Fokus<small>Minimal, die Inhalte im Vordergrund</small></div></div></div>"""
    page("einstellungen_aussehen", NEUTRAL, path("Home", "Einstellungen", "Aussehen"), body, SET_STYLE)


# ---- Suche: keyboard left, live hits right --------------------------------------------------------------
def suche():
    style = BASE + """
.kb{position:absolute;left:var(--margin);top:150px;width:620px}
.input{font-size:52px;font-weight:500;padding-bottom:16px;border-bottom:2px solid var(--line);margin-bottom:28px;display:flex;align-items:center}
.input i{width:3px;height:52px;background:var(--ink);margin-left:4px}
.keys{display:grid;grid-template-columns:repeat(7,1fr);gap:10px}
.keys div{height:66px;border-radius:12px;background:var(--calm);display:flex;align-items:center;justify-content:center;font-size:26px}
.keys .w2{grid-column:span 2}.keys .w3{grid-column:span 3}
.keys .focus{background:var(--ink);color:#0b0c0e}
.keys .ico{width:28px;height:28px}
.recent{margin-top:34px}.recent .h{margin-bottom:12px}
.recent span{display:inline-block;height:46px;line-height:46px;padding:0 20px;border-radius:23px;background:var(--calm);font-size:20px;margin:0 8px 10px 0;color:#d9dce1}
.hits{position:absolute;left:820px;right:var(--margin);top:150px}
.hits .row{gap:28px;margin-bottom:36px}
.hits .poster{width:168px;height:252px}
.hits .wide{width:300px;height:168px}
.hits .sq{width:168px;height:168px}
.cap{margin-top:12px;font-size:20px}.cap small{display:block;color:var(--muted);font-size:18px;margin-top:2px}
"""
    keys = "".join(f"<div>{c}</div>" for c in "abcdefghijklmn") + "".join(
        f'<div{" class=focus" if c == "o" else ""}>{c}</div>' for c in "opqrstuvwxyzäöü")
    keys += f'<div class="w3">Leerzeichen</div><div class="w2">123</div><div><span class="ico">{DEL}</span></div>'
    def pst(img, t, sub, pos=""):
        return f'<div><div class="pic poster" style="background-image:url({A}{img}){pos}"></div><div class="cap">{t}<small>{sub}</small></div></div>'
    def sq(img, t, sub):
        return f'<div><div class="pic sq" style="background-image:url({A}{img})"></div><div class="cap">{t}<small>{sub}</small></div></div>'
    body = f"""<div class="kb"><div class="input">nor<i></i></div><div class="keys">{keys}</div>
<div class="recent"><div class="h">Zuletzt gesucht</div><span>Seenland</span><span>Lina Aurel</span><span>Krimi</span><span>Sternenpfad</span></div></div>
<div class="hits">
 <div class="h">Serien und Filme</div><div class="row">
  {pst("designs/clear/aurora.jpg", "Nordlicht", "Serie · 2024", ";background-position:62% 50%")}
  {pst("weather/night-snow.jpg", "Nordwand", "Film · 2021")}
  {pst("weather/day-snow.jpg", "Im Norden", "Doku · 2023")}
  {pst("designs/clear/start_watch.jpg", "Norden ruft", "Film · 2019")}
 </div>
 <div class="h">Musik</div><div class="row">
  {sq("designs/clear/lake.jpg", "Nordufer", "Lina Aurel")}{sq("weather/night-clear.jpg", "Nordstern", "Orbit Ensemble")}{sq("weather/day-fog.jpg", "Nordwind", "Die Halden")}{sq("designs/clear/start_music.jpg", "Nora Lind", "Künstlerin")}
 </div>
</div>"""
    page("suche", "designs/clear/aurora.jpg", path("Home", "Suche"), body, style)


# ---- Profil: who is watching, and the accounts -----------------------------------------------------------
def profil():
    # Owner 2026-12-01: minimal, only the profiles in the middle (the accounts live in Einstellungen → Dienste).
    style = BASE + """
.ask{position:absolute;left:0;right:0;top:250px;text-align:center;font-size:56px;font-weight:700;letter-spacing:-.02em}
.who{position:absolute;left:0;right:0;top:420px;display:flex;justify-content:center;gap:72px}
.pf{text-align:center;width:220px}.pf .d{width:220px;height:220px;border-radius:50%;display:flex;align-items:center;justify-content:center;font-size:80px;font-weight:500}
.pf .d.focus{outline:3px solid var(--ink);outline-offset:7px}
.pf b{display:block;font-size:28px;font-weight:500;margin-top:28px}.pf.add b{color:var(--muted)}
"""
    def p(ini, name, bg, focus=False, dim=False):
        return (f'<div class="pf{" add" if dim else ""}"><div class="d{" focus" if focus else ""}" style="background:{bg}">{ini}</div><b>{name}</b></div>')
    body = f"""<div class="ask">Wer schaut?</div>
<div class="who">
 {p("M", "Mia", "linear-gradient(135deg,#3b6e8f,#1d3346)", focus=True)}
 {p("L", "Leo", "linear-gradient(135deg,#8f5a3b,#46291d)")}
 {p("G", "Gast", "linear-gradient(135deg,#55595f,#2a2c30)")}
 {p("+", "Hinzufügen", "var(--calm);color:var(--muted)", dim=True)}
</div>"""
    page("profil", "weather/night-partly-cloudy.jpg", path("Home", "Profil"), body, style)


# ---- Subpages: the wizard, the phone page, a pairing ------------------------------------------------------
def qr(n=29, size=380, seed=7):
    """A made-up QR-like picture (finder squares and random modules); it encodes nothing."""
    rnd = random.Random(seed)
    m = size / (n + 8)
    cells = []
    def finder(x, y):
        cells.append(f'<rect x="{(x + 4) * m}" y="{(y + 4) * m}" width="{7 * m}" height="{7 * m}" fill="#0b0c0e"/>')
        cells.append(f'<rect x="{(x + 5) * m}" y="{(y + 5) * m}" width="{5 * m}" height="{5 * m}" fill="#fff"/>')
        cells.append(f'<rect x="{(x + 6) * m}" y="{(y + 6) * m}" width="{3 * m}" height="{3 * m}" fill="#0b0c0e"/>')
    for y in range(n):
        for x in range(n):
            if (x < 8 and y < 8) or (x > n - 9 and y < 8) or (x < 8 and y > n - 9):
                continue
            if rnd.random() < 0.48:
                cells.append(f'<rect x="{(x + 4) * m:.2f}" y="{(y + 4) * m:.2f}" width="{m + .3:.2f}" height="{m + .3:.2f}" fill="#0b0c0e"/>')
    finder(0, 0); finder(n - 7, 0); finder(0, n - 7)
    return f'<svg width="{size}" height="{size}" style="background:#fff;border-radius:18px">{"".join(cells)}</svg>'


SUB_STYLE = BASE + """
.steps{position:absolute;left:var(--margin);top:160px;display:flex;align-items:center;gap:12px;font-size:20px;color:var(--muted)}
.steps i{width:36px;height:6px;border-radius:3px;background:rgba(255,255,255,.18)}.steps i.done{background:var(--ink)}.steps i.cur{background:var(--accent)}
.steps span{margin-left:12px}
.txt{position:absolute;left:var(--margin);top:250px;width:820px}
.txt h1{font-size:68px;font-weight:700;letter-spacing:-.02em;margin-bottom:22px}
.txt p{font-size:25px;line-height:38px;color:#c4c8cf;font-weight:300}
.txt ol{margin:30px 0 0 0;padding:0;list-style:none;counter-reset:s}
.txt li{counter-increment:s;display:flex;gap:18px;font-size:23px;line-height:34px;margin-bottom:14px;color:#d9dce1}
.txt li::before{content:counter(s);width:34px;height:34px;flex:none;border-radius:17px;background:var(--calm);display:flex;align-items:center;justify-content:center;font-size:18px;color:var(--muted)}
.txt .buttons{margin-top:46px}
.code{position:absolute;left:1120px;top:250px;width:620px;text-align:center}
.code .big{font-size:120px;font-weight:300;letter-spacing:.18em;margin:10px 0}
.code small{font-size:21px;color:var(--muted)}
.code .url{margin-top:26px;font-size:24px;color:#d9dce1}
"""


def assistent():
    steps = "".join(f'<i class="{"done" if k < 2 else "cur" if k == 2 else ""}"></i>' for k in range(7))
    body = f"""<div class="steps">{steps}<span>Schritt 3 von 7</span></div>
<div class="txt"><h1>Fernseher koppeln</h1><p>Navi schaltet den Fernseher ein und wählt den Eingang der Box. Dafür muss der Fernseher Navi einmal erlauben.</p>
<ol><li>Fernseher einschalten, im selben Netz wie die Box.</li><li>Auf dem Fernseher „Zulassen“ wählen, sobald die Frage erscheint.</li><li>Navi prüft die Verbindung und geht weiter.</li></ol>
<div class="buttons"><div class="btn focus">Koppeln</div><div class="btn">Überspringen</div></div></div>
<div class="code"><small>Gefunden im Netz</small><div class="big" style="font-size:60px;letter-spacing:0;font-weight:500;margin:18px 0 6px;white-space:nowrap">Wohnzimmer-TV</div><small>Samsung · 192.168.1.40 · wartet auf „Zulassen“</small></div>"""
    page("assistent", "weather/night-partly-cloudy.jpg", path("Home", "Einrichtung", "Fernseher"), body, SUB_STYLE)


def handy():
    body = f"""<div class="txt" style="top:190px"><h1>Auf dem Handy einrichten</h1><p>Adressen, Logins und Schlüssel tippst du bequemer auf dem Handy. Was du dort speicherst, kommt direkt auf diese Box.</p>
<ol><li>Den Code mit der Handy-Kamera scannen.</li><li>Die PIN unten eingeben.</li><li>Dienste wählen und ihre Angaben eintragen.</li></ol>
<div class="buttons"><div class="btn focus">Fertig</div></div></div>
<div class="code" style="top:170px">{qr()}<div class="url">https://192.168.1.20:8765/setup</div><small style="display:block;margin-top:30px">PIN</small><div class="big" style="font-size:84px;margin:0">3 9 1 7</div></div>"""
    page("handy", NEUTRAL, path("Home", "Einstellungen", "Handy"), body, SUB_STYLE)


def koppeln():
    style = BASE + ".dialog .ico{display:block;width:56px;height:56px;color:var(--ink);margin-bottom:26px}.dialog .who{font-size:26px;margin-top:22px}.dialog .who small{display:block;font-size:20px;color:var(--muted);margin-top:4px}"
    LINK = ic('<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>')
    body = f"""<div class="dim"></div><div class="dialog"><span class="ico">{LINK}</span>
<h2>Ein Gerät möchte Navi steuern</h2><p>Es kann danach Seiten öffnen, abspielen und Zuhause schalten.</p>
<div class="who">Hausautomation<small>192.168.1.30 · eben angefragt</small></div>
<div class="buttons"><div class="btn focus">Zulassen</div><div class="btn">Ablehnen</div></div>
<div class="note">Entziehen kannst du es unter Einstellungen · Dienste &amp; Zugänge.</div></div>"""
    page("koppeln", "designs/clear/aurora.jpg", '<div class="path"><span class="seg here">Home</span></div>' + right(), body, style)


if __name__ == "__main__":
    for f in (zuhause, zuhause_alle, zuhause_raum, zuhause_licht, zuhause_rollo, zuhause_heizung, zuhause_szene, zuhause_favoriten,
              einstellungen, einstellungen_aussehen, suche, profil, assistent, handy, koppeln):
        f()
