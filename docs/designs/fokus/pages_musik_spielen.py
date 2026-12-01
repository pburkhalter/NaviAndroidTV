#!/usr/bin/env python3
"""Fokus mockups v3, Musik and Spielen (docs/designs.md → Fokus). Writes the HTML next to this file; ./render.sh makes
the PNGs. Only the repo's own pictures and made-up titles. Run: python3 pages_musik_spielen.py
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702

PREV = '<svg viewBox="0 0 24 24"><path d="M6 5h3v14H6zM10 12l9-7v14z"/></svg>'
NEXT = '<svg viewBox="0 0 24 24"><path d="M15 5h3v14h-3zM14 12 5 5v14z"/></svg>'
SHUFFLE = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M3 7h4l10 10h4M3 17h4l3-3M14 10l3-3h4M18 4l3 3-3 3M18 14l3 3-3 3"/></svg>'
SPEAKER = '<svg viewBox="0 0 24 24"><path d="M4 9h4l5-4v14l-5-4H4z"/></svg>'
TV = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="5" width="18" height="12" rx="2"/><path d="M8 20h8"/></svg>'
BARS = '<svg class="eq" viewBox="0 0 24 24"><path d="M5 10h3v9H5zM10.5 5h3v14h-3zM16 13h3v6h-3z"/></svg>'

# A small „Läuft“ line in the header, before search: the one place where the playing music shows outside the player.
NOW = '<div class="now-line"><i></i>Stille Wasser <span>· Lina Aurel</span></div>'

COMMON = """
.now-line{margin-left:auto;font-size:22px;color:var(--ink);display:flex;align-items:center;gap:12px}
.now-line i{width:9px;height:9px;border-radius:5px;background:var(--accent)}.now-line span{color:var(--muted)}
.cap{margin-top:14px;font-size:22px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.cap small{display:block;font-size:19px;color:var(--muted);margin-top:3px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.sqr{width:226px;height:226px}
.tile{width:226px;flex:none}
.round{border-radius:50%}
.eq{width:22px;height:22px;fill:var(--accent)}
.tracks .tr{display:flex;align-items:center;gap:24px;height:64px;padding:0 20px;border-radius:12px;font-size:24px}
.tracks .tr .n{width:30px;text-align:right;color:var(--muted);font-size:21px}
.tracks .tr .t{flex:1;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.tracks .tr .t small{color:var(--muted);font-size:20px;margin-left:12px}
.tracks .tr .l{color:var(--muted);font-size:21px;font-variant-numeric:tabular-nums}
.tracks .tr.play .t,.tracks .tr.play .n{color:var(--accent)}
.tracks .tr.focus{background:var(--ink);color:#0b0c0e}.tracks .tr.focus .n,.tracks .tr.focus .l,.tracks .tr.focus small{color:#3a3d44}
.tracks .tr .th{width:48px;height:48px;border-radius:6px;background:center/cover;flex:none}
.cover-l{position:absolute;left:176px;top:170px;width:520px;height:520px;border-radius:12px;background:center/cover;box-shadow:0 40px 90px rgba(0,0,0,.5)}
.acts{position:absolute;left:176px;top:730px;display:flex;gap:16px}
.col{position:absolute;left:800px;top:160px;right:var(--margin)}
.col h1{font-size:72px;font-weight:700;letter-spacing:-.02em;margin-bottom:12px;line-height:1.05}
.col .tracks{margin-top:40px;margin-left:-20px}
"""


def tile(img, cap, sub, focus=False, cls="sqr", pos=""):
    return (f'<div class="tile"><div class="pic {cls}{" focus" if focus else ""}" style="background-image:url({A}{img}){pos}"></div>'
            f'<div class="cap">{cap}<small>{sub}</small></div></div>')


def head(*segs, now=False, views=False):
    h = path(*segs, views=views)
    return h.replace('<div class="right">', NOW + '<div class="right" style="margin-left:56px">') if now else h


# ---- Musik: Für dich ------------------------------------------------------------------------------------------
def musik_home():
    style = COMMON + """
.rows{position:absolute;left:var(--margin);top:150px}.block{margin-bottom:34px}
.artist{width:180px;flex:none;text-align:center}.artist .pic{width:180px;height:180px}.artist .cap{font-size:21px}
"""
    recent = "".join([
        tile("designs/clear/lake.jpg", "Seenland", "Lina Aurel", focus=True),
        tile("weather/night-clear.jpg", "Sternstunden", "Orbit Ensemble"),
        tile("designs/clear/start_music.jpg", "Klangräume", "Mara Wolf"),
        tile("weather/day-fog.jpg", "Nebelbank", "Lina Aurel"),
        tile("weather/day-clear.jpg", "Sommerlicht", "Die Halden"),
        tile("designs/clear/living-room.jpg", "Abendruhe", "Playlist · 42 Titel"),
        tile("weather/night-rain.jpg", "Nachtzug", "Kollektiv Süd"),
    ])
    artists = "".join(
        f'<div class="artist"><div class="pic round" style="background-image:url({A}{img}){pos}"></div><div class="cap">{n}</div></div>'
        for img, n, pos in [
            ("designs/clear/aurora.jpg", "Lina Aurel", ""), ("weather/night-thunder.jpg", "Orbit Ensemble", ""),
            ("designs/clear/start_watch.jpg", "Mara Wolf", ""), ("weather/day-partly-cloudy.jpg", "Die Halden", ""),
            ("designs/clear/kitchen.jpg", "Kollektiv Süd", ";background-position:60% 50%"), ("weather/day-sleet.jpg", "Jon Brand", ""),
            ("designs/clear/bedroom.jpg", "Feinstaub", ""), ("weather/night-fog.jpg", "Nora Lind", ""),
        ])
    mixes = "".join([
        tile("weather/day-snow.jpg", "Mix für dich 1", ""), tile("designs/clear/landscape.jpg", "Radio · Seenland", ""),
        tile("weather/night-partly-cloudy.jpg", "Zum Einschlafen", ""), tile("weather/day-rain.jpg", "Regentage", ""),
        tile("designs/clear/start_home.jpg", "Sonntagmorgen", ""), tile("weather/day-thunder.jpg", "Energie", ""),
        tile("weather/night-snow.jpg", "Winterruhe", ""),
    ])
    body = f"""<div class="rows">
 <div class="block"><div class="label">Zuletzt gehört</div><div class="row">{recent}</div></div>
 <div class="block"><div class="label">Künstler</div><div class="row" style="gap:40px">{artists}</div></div>
 <div class="block"><div class="label">Mixes und Radio</div><div class="row">{mixes}</div></div>
</div>"""
    page("musik_home", "designs/clear/lake.jpg", head("Home", "Musik", now=True), body, style)


TRACKS = [
    ("Morgenrot über dem Wasser", "3:41"), ("Stille Wasser", "4:05"), ("Schilf", "2:58"), ("Nebelbank", "5:12"),
    ("Die andere Seite", "3:33"), ("Bootssteg", "4:20"), ("Kalt und klar", "3:07"), ("Seenland", "6:02"),
    ("Abendlicht", "3:50"), ("Heimweg", "4:44"),
]


def musik_album():
    rows = "".join(
        f'<div class="tr{" play" if i == 1 else ""}"><div class="n">{BARS if i == 1 else i + 1}</div><div class="t">{t}</div><div class="l">{l}</div></div>'
        for i, (t, l) in enumerate(TRACKS))
    body = f"""<div class="cover-l" style="background-image:url({A}designs/clear/lake.jpg)"></div>
<div class="acts"><div class="btn focus">{PLAY}Abspielen</div><div class="btn">{SHUFFLE}Zufällig</div><div class="btn sq">{STAR}</div></div>
<div class="col"><h1>Seenland</h1><div class="meta"><span>Lina Aurel</span><span>2023</span><span>10 Titel · 41 Min</span></div>
<div class="tracks">{rows}</div></div>"""
    page("musik_album", "designs/clear/lake.jpg", head("Home", "Musik", "Seenland"), body, COMMON)


def musik_kuenstler():
    style = COMMON + """
.portrait{position:absolute;left:176px;top:170px;width:440px;height:440px;border-radius:50%;background:center/cover;box-shadow:0 40px 90px rgba(0,0,0,.5)}
.acts{top:660px;left:176px}
.col{left:760px}
.col .tracks{margin-top:26px}
.albums{position:absolute;left:760px;top:720px;right:0}
.albums .sqr{width:200px;height:200px}.albums .tile{width:200px}
"""
    pop = [("Stille Wasser", "Seenland", "designs/clear/lake.jpg", "4:05"), ("Nebelbank", "Seenland", "designs/clear/lake.jpg", "5:12"),
           ("Weisse Nächte", "Polarkreis", "weather/night-snow.jpg", "3:58"), ("Fernweh", "Bahnhofslieder", "weather/day-partly-cloudy.jpg", "3:21")]
    rows = "".join(
        f'<div class="tr{" play" if i == 0 else ""}"><div class="n">{BARS if i == 0 else i + 1}</div><div class="th" style="background-image:url({A}{img})"></div>'
        f'<div class="t">{t}<small>{al}</small></div><div class="l">{l}</div></div>' for i, (t, al, img, l) in enumerate(pop))
    albums = "".join([
        tile("designs/clear/lake.jpg", "Seenland", "2023"), tile("weather/night-snow.jpg", "Polarkreis", "2021"),
        tile("weather/day-partly-cloudy.jpg", "Bahnhofslieder", "2019"), tile("weather/day-fog.jpg", "Leise", "EP · 2018"),
        tile("weather/night-clear.jpg", "Erste Lichter", "2016"),
    ])
    body = f"""<div class="portrait" style="background-image:url({A}designs/clear/aurora.jpg)"></div>
<div class="acts"><div class="btn focus">{PLAY}Abspielen</div><div class="btn">{SHUFFLE}Zufällig</div></div>
<div class="col"><h1>Lina Aurel</h1><div class="meta"><span>Künstlerin</span><span>5 Alben</span><span>Ambient, Folk</span></div>
<div class="label" style="margin-top:34px;margin-bottom:0">Beliebt</div><div class="tracks">{rows}</div></div>
<div class="albums"><div class="label">Alben</div><div class="row">{albums}</div></div>"""
    page("musik_kuenstler", "designs/clear/aurora.jpg", head("Home", "Musik", "Lina Aurel"), body, style)


def musik_playlist():
    style = COMMON + """
.mosaic{position:absolute;left:176px;top:170px;width:520px;height:520px;border-radius:12px;overflow:hidden;display:grid;grid-template-columns:1fr 1fr;box-shadow:0 40px 90px rgba(0,0,0,.5)}
.mosaic div{background:center/cover}
.col .tracks .tr{height:72px}
"""
    items = [("Abendlicht", "Lina Aurel", "designs/clear/lake.jpg", "3:50"), ("Kerzenschein", "Nora Lind", "weather/night-fog.jpg", "4:12"),
             ("Langsam", "Die Halden", "weather/day-clear.jpg", "3:28"), ("Wohnzimmerkonzert", "Feinstaub", "designs/clear/bedroom.jpg", "5:01"),
             ("Ruhige See", "Orbit Ensemble", "weather/night-clear.jpg", "6:15"), ("Teelicht", "Mara Wolf", "designs/clear/start_music.jpg", "2:54"),
             ("Fensterplatz", "Jon Brand", "weather/day-rain.jpg", "3:39"), ("Gute Nacht", "Nora Lind", "weather/night-partly-cloudy.jpg", "4:30")]
    rows = "".join(
        f'<div class="tr{" focus" if i == 2 else ""}"><div class="n">{i + 1}</div><div class="th" style="background-image:url({A}{img})"></div>'
        f'<div class="t">{t}<small>{a}</small></div><div class="l">{l}</div></div>' for i, (t, a, img, l) in enumerate(items))
    mosaic = "".join(f'<div style="background-image:url({A}{i})"></div>' for i in
                     ["designs/clear/living-room.jpg", "designs/clear/lake.jpg", "weather/night-fog.jpg", "weather/day-clear.jpg"])
    body = f"""<div class="mosaic">{mosaic}</div>
<div class="acts"><div class="btn">{PLAY}Abspielen</div><div class="btn">{SHUFFLE}Zufällig</div></div>
<div class="col"><h1>Abendruhe</h1><div class="meta"><span>Playlist</span><span>42 Titel</span><span>2 Std 48 Min</span></div>
<div class="tracks">{rows}</div></div>"""
    page("musik_playlist", "designs/clear/living-room.jpg", head("Home", "Musik", "Abendruhe", now=True), body, style)


# The player behind a panel: the cover and its colour field, faded, so the panel reads as a layer over it.
PLAYER_BEHIND = f"""<div class="behind"><div class="cv" style="background-image:url({A}designs/clear/lake.jpg)"></div>
<div class="nm"><b>Stille Wasser</b><span>Lina Aurel · Seenland</span></div></div>"""
PANEL_STYLE = COMMON + """
.behind{position:absolute;left:176px;top:210px;opacity:.4}
.behind .cv{width:560px;height:560px;border-radius:14px;background:center/cover}
.behind .nm{margin-top:30px}.behind b{display:block;font-size:52px;font-weight:700}.behind span{font-size:26px;color:var(--muted)}
.panel{position:absolute;right:var(--margin);top:130px;bottom:80px;width:760px;padding:30px;border-radius:20px;background:rgba(22,23,27,.94);box-shadow:0 40px 100px rgba(0,0,0,.55)}
.panel h2{font-size:34px;font-weight:700;margin:4px 10px 6px}.panel .sub{font-size:21px;color:var(--muted);margin:0 10px 22px}
"""


def musik_audioausgabe():
    style = PANEL_STYLE + """
.dev{display:flex;align-items:center;gap:20px;height:96px;padding:0 20px;border-radius:14px;margin-bottom:6px}
.dev .ic{width:52px;height:52px;border-radius:26px;background:var(--calm);display:flex;align-items:center;justify-content:center;flex:none}
.dev .ic svg{width:26px;height:26px;fill:var(--ink);color:var(--ink)}
.dev .nm{flex:1;min-width:0}.dev .nm b{display:block;font-size:25px;font-weight:500}.dev .nm small{font-size:19px;color:var(--muted)}
.dev .vol{width:200px;display:flex;align-items:center;gap:14px;font-size:19px;color:var(--muted);font-variant-numeric:tabular-nums}
.dev .vol .progress{flex:1}
.dev.on .ic{background:rgba(245,196,107,.18)}.dev.on .ic svg{fill:var(--accent);color:var(--accent)}.dev.on .nm small{color:var(--accent)}
.dev.focus{background:var(--ink);color:#0b0c0e}.dev.focus .nm small,.dev.focus .vol{color:#3a3d44}.dev.focus .ic{background:rgba(0,0,0,.08)}
.dev.focus .ic svg{fill:#0b0c0e;color:#0b0c0e}.dev.focus .progress{background:rgba(0,0,0,.15)}.dev.focus .progress i{background:#0b0c0e}
.panel .foot{position:absolute;left:30px;right:30px;bottom:30px;display:flex;gap:14px}
"""
    devs = [("Wohnzimmer", "Läuft · Lautsprecher", 35, "on", SPEAKER), ("Navi", "Dieser Fernseher", 50, "", TV),
            ("Küche", "Bereit", 20, "focus", SPEAKER), ("Büro", "Bereit", 40, "", SPEAKER), ("Schlafzimmer", "Bereit", 15, "", SPEAKER)]
    rows = "".join(
        f'<div class="dev {c}"><div class="ic">{ic}</div><div class="nm"><b>{n}</b><small>{s}</small></div>'
        f'<div class="vol"><div class="progress"><i style="width:{v}%"></i></div>{v}</div></div>' for n, s, v, c, ic in devs)
    body = PLAYER_BEHIND + f"""<div class="panel"><h2>Audioausgabe</h2><div class="sub">Wo die Musik spielt; Links und Rechts ändern die Lautstärke.</div>
{rows}<div class="foot"><div class="btn">Gruppieren</div><div class="btn">Alle leiser</div></div></div>"""
    page("musik_audioausgabe", "designs/clear/lake.jpg", head("Home", "Musik", "Seenland", "Audioausgabe"), body, style)


def musik_warteschlange():
    style = PANEL_STYLE + """
.panel .tracks{margin:0 -10px}.panel .tracks .tr{height:74px}
.panel .cur{margin:0 10px 18px;padding:16px;border-radius:14px;background:rgba(245,196,107,.1);display:flex;align-items:center;gap:20px}
.panel .cur .th{width:64px;height:64px;border-radius:8px;background:center/cover}
.panel .cur b{display:block;font-size:25px;font-weight:500;color:var(--accent)}.panel .cur small{font-size:20px;color:var(--muted)}
"""
    nxt = [("Schilf", "Lina Aurel", "2:58"), ("Nebelbank", "Lina Aurel", "5:12"), ("Die andere Seite", "Lina Aurel", "3:33"),
           ("Bootssteg", "Lina Aurel", "4:20"), ("Kalt und klar", "Lina Aurel", "3:07"), ("Seenland", "Lina Aurel", "6:02"),
           ("Ruhige See", "Orbit Ensemble", "6:15")]
    imgs = ["designs/clear/lake.jpg"] * 6 + ["weather/night-clear.jpg"]
    rows = "".join(
        f'<div class="tr{" focus" if i == 1 else ""}"><div class="th" style="background-image:url({A}{imgs[i]})"></div>'
        f'<div class="t">{t}<small>{a}</small></div><div class="l">{l}</div></div>' for i, (t, a, l) in enumerate(nxt))
    body = PLAYER_BEHIND + f"""<div class="panel"><h2>Als Nächstes</h2><div class="sub">Aus Seenland · danach Mix für dich</div>
<div class="cur"><div class="th" style="background-image:url({A}designs/clear/lake.jpg)"></div><div style="flex:1"><b>Stille Wasser</b><small>Läuft · 1:32 von 4:05</small></div>{BARS}</div>
<div class="tracks">{rows}</div></div>"""
    page("musik_warteschlange", "designs/clear/lake.jpg", head("Home", "Musik", "Seenland", "Als Nächstes"), body, style)


# ---- Spielen ---------------------------------------------------------------------------------------------------
GAMES = [("weather/night-clear.jpg", "Sternenpfad", "Vor 2 Std"), ("weather/day-thunder.jpg", "Sturmwache", "Gestern"),
         ("designs/clear/landscape.jpg", "Gipfelsturm", "Vor 3 Tagen"), ("weather/night-snow.jpg", "Frostbiss", "Letzte Woche"),
         ("weather/day-clear.jpg", "Sonnenfeld", "Letzte Woche"), ("designs/clear/kitchen.jpg", "Koch-Chaos", "Vor 2 Wochen"),
         ("weather/night-fog.jpg", "Nebelland", "Im Oktober")]
GAME_STYLE = """
.game{width:226px;flex:none}.game .pic{width:226px;height:300px}
.state{display:flex;align-items:center;gap:10px;font-size:21px;color:var(--muted)}
.state i{width:10px;height:10px;border-radius:5px;background:var(--dim)}.state.on{color:var(--accent)}.state.on i{background:var(--accent)}
"""


def game(img, t, when, focus=False):
    return (f'<div class="game"><div class="pic{" focus" if focus else ""}" style="background-image:url({A}{img})"></div>'
            f'<div class="cap">{t}<small>{when}</small></div></div>')


SWITCH_GAMES = [("weather/day-partly-cloudy.jpg", "Wolkeninsel", "Heute"), ("designs/clear/living-room.jpg", "Hausgeister", "Gestern"),
                ("weather/day-snow.jpg", "Schneeballschlacht", "Vor 4 Tagen"), ("designs/clear/lake.jpg", "Seeufer", "Letzte Woche"),
                ("weather/night-thunder.jpg", "Donnerritt", "Letzte Woche"), ("designs/clear/bedroom.jpg", "Traumwandler", "Im November"),
                ("weather/day-rain.jpg", "Pfützenhüpfer", "Im Oktober")]
CONSOLES = {
    "ps5": ("sources/ps5_shot.png", "PlayStation 5", "Bereit · HDMI 3", True, GAMES),
    "switch": ("sources/switch_shot.png", "Switch 2", "Aus · weckt über Zuhause", False, SWITCH_GAMES),
    "xbox": ("sources/xbox_shot.png", "Xbox", "Aus · HDMI 1", False, GAMES[3:] + GAMES[:3]),
}


def spielen(name="spielen", ids=("ps5", "switch"), focus="ps5"):
    """The consoles stand free (Klar's scene, owner 2026-12-01). The focus is the console itself: in full light on a soft
    floor, the others dimmed; Left/Right change it. OK starts the focused console (wakes it, switches the TV to it);
    Down reaches its buttons, then „Zuletzt gespielt“, which follows the focused console. No console page of its own.
    One console stands in the middle; from three on they turn into a carousel with the focused one in the middle."""
    style = COMMON + GAME_STYLE + """
.stage{position:absolute;left:0;right:0;top:120px;height:720px}
.con{position:absolute;top:0;width:760px;text-align:center}
.con .shot{width:760px;height:507px;background:center/contain no-repeat;position:relative;z-index:1}
.con .floor{position:absolute;left:130px;right:130px;top:440px;height:90px;border-radius:50%;background:radial-gradient(closest-side,rgba(255,255,255,.24),rgba(255,255,255,0))}
.con.dim .shot{opacity:.38;filter:saturate(.5)}.con.dim .floor{opacity:0}
.con b{display:block;font-size:34px;font-weight:500;margin-top:4px}.con.dim b{color:var(--muted)}
.con .st{margin-top:8px;font-size:22px;color:var(--muted);display:inline-flex;align-items:center;gap:10px}
.con .st.on{color:var(--accent)}.con .st i{width:9px;height:9px;border-radius:5px;background:currentColor}
.con .hint{font-size:20px;color:var(--dim);margin-top:10px}
.con .buttons{display:flex;gap:16px;justify-content:center;margin-top:20px}
.con.dim .hint,.con.dim .buttons{display:none}
.con.solo{width:780px}.con.solo .shot{width:780px;height:520px}.con.solo .floor{left:140px;right:140px;top:452px}
.recent{position:absolute;left:var(--margin);top:900px}
"""
    n = len(ids)
    fi = ids.index(focus)
    if n == 1:
        xs = [(1920 - 780) // 2]
    elif n == 2:
        xs = [190, 970]
    else:  # carousel: the focused one in the middle, its neighbours cut at the edges
        xs = [580 + (i - fi) * 820 for i in range(n)]
    cons = []
    for i, cid in enumerate(ids):
        img, title, state, on, _ = CONSOLES[cid]
        cls = "con" + (" solo" if n == 1 else "") + ("" if cid == focus else " dim")
        cons.append(f"""<div class="{cls}" style="left:{xs[i]}px"><div class="floor"></div><div class="shot" style="background-image:url({A}{img})"></div>
  <b>{title}</b><div class="st{' on' if on else ''}"><i></i>{state}</div><div class="hint">OK startet die Konsole</div>
  <div class="buttons"><div class="btn">Ausschalten</div><div class="btn">Quellen</div></div></div>""")
    games = "".join(game(*g) for g in CONSOLES[focus][4])
    body = f"""<div class="stage">{"".join(cons)}</div>
<div class="recent"><div class="label">Zuletzt gespielt · {CONSOLES[focus][1]}</div><div class="row">{games}</div></div>"""
    page(name, "designs/clear/console.jpg", head("Home", "Spielen"), body, style)


def spielen_quellen():
    style = COMMON + """
.list{position:absolute;left:var(--margin);right:var(--margin);top:170px}
.src{display:flex;align-items:center;gap:30px;height:124px;padding:0 24px;border-radius:14px;margin-bottom:10px}
.src .pic{width:180px;height:100px;box-shadow:none}
.src .hd{width:120px;font-size:22px;color:var(--muted);font-weight:500;letter-spacing:.06em}
.src .nm{flex:1}.src .nm b{display:block;font-size:28px;font-weight:500}.src .nm small{font-size:21px;color:var(--muted)}
.src .st{font-size:21px;color:var(--muted)}.src .st.on{color:var(--accent)}
.src.focus{background:var(--ink);color:#0b0c0e}.src.focus .hd,.src.focus small,.src.focus .st{color:#3a3d44}
.src .blank{width:180px;height:100px;border-radius:8px;border:2px dashed var(--line)}
"""
    srcs = [("HDMI 1", "Blu-ray", "Wiedergabe von Disc", "Aus", "", "weather/night-clear.jpg", False),
            ("HDMI 2", "Spiel-PC", "Büro · über Kabel", "Online", "on", "designs/clear/start_watch.jpg", False),
            ("HDMI 3", "Konsole", "Weckt die Konsole zuerst", "Bereit", "on", "designs/clear/console.jpg", True),
            ("HDMI 4", "TV-Box", "Navi und Live-TV", "Läuft hier", "on", "designs/clear/aurora.jpg", False)]
    rows = "".join(
        f'<div class="src{" focus" if f else ""}"><div class="hd">{h}</div><div class="pic" style="background-image:url({A}{img})"></div>'
        f'<div class="nm"><b>{n}</b><small>{d}</small></div><div class="st {c}">{s}</div></div>' for h, n, d, s, c, img, f in srcs)
    body = f'<div class="list"><div class="label">Eingänge am Fernseher</div>{rows}</div>'
    page("spielen_quellen", "designs/clear/console.jpg", head("Home", "Spielen", "Quellen"), body, style)


def spielen_hdmi():
    style = COMMON + """
.field{opacity:.45}
.center{position:absolute;left:0;right:0;top:360px;text-align:center}
.center .ring{width:120px;height:120px;margin:0 auto 40px;border-radius:60px;border:3px solid var(--line);border-top-color:var(--ink)}
.center h1{font-size:56px;font-weight:700;letter-spacing:-.01em}
.center p{font-size:26px;color:var(--muted);margin-top:14px;font-weight:300}
.hint{position:absolute;left:0;right:0;bottom:70px;text-align:center;font-size:21px;color:var(--dim)}
.hint b{color:var(--muted);font-weight:500;border:1.5px solid var(--dim);border-radius:6px;padding:2px 10px;margin:0 6px}
.header .path,.header .right{opacity:.6}
"""
    body = """<div class="center"><div class="ring"></div><h1>Wechselt zu HDMI 3 …</h1><p>Konsole · der Fernseher schaltet gleich um</p></div>
<div class="hint"><b>Zurück</b> bleibt bei Navi</div>"""
    page("spielen_hdmi", "designs/clear/console.jpg", head("Home", "Spielen", "PlayStation 5"), body, style)


if __name__ == "__main__":
    musik_home()
    musik_album()
    musik_kuenstler()
    musik_playlist()
    musik_audioausgabe()
    musik_warteschlange()
    spielen()
    spielen("spielen_switch", focus="switch")
    spielen("spielen_eine", ids=("ps5",))
    spielen("spielen_karussell", ids=("ps5", "switch", "xbox"), focus="switch")
    spielen_quellen()
    spielen_hdmi()
