#!/usr/bin/env python3
"""Fokus mockups, Ansehen group (docs/designs.md → Fokus): Ansehen, Filme (three views + Darstellung), a movie's
details and its chapters, Live-TV, Apps, the player, its menu and the resume question. Run: python3 pages_ansehen.py
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702,F403

PREV = '<svg viewBox="0 0 24 24"><path d="M6 5h3v14H6zM10 12l9-7v14z"/></svg>'
NEXT = '<svg viewBox="0 0 24 24"><path d="M15 5h3v14h-3zM14 12 5 5v14z"/></svg>'


def back10(n):
    return (f'<svg viewBox="0 0 24 24" class="skip"><path d="M12 5a7 7 0 1 1-7 7" fill="none" stroke="currentColor" stroke-width="2"/>'
            f'<path d="M12 2v6L8 5z"/><text x="12" y="15.5" text-anchor="middle" font-size="7" font-weight="700" font-family="Roboto">{n}</text></svg>')


def fwd(n):
    return (f'<svg viewBox="0 0 24 24" class="skip"><path d="M12 5a7 7 0 1 0 7 7" fill="none" stroke="currentColor" stroke-width="2"/>'
            f'<path d="M12 2v6l4-3z"/><text x="12" y="15.5" text-anchor="middle" font-size="7" font-weight="700" font-family="Roboto">{n}</text></svg>')


MOVIES = [  # (picture, title, title style, background-position, year, genre, length, line)
    ("designs/clear/start_watch.jpg", "Talwärts", "", "", "2022", "Drama", "1 Std 52 Min", "Ein Bergführer bringt seinen Vater ein letztes Mal ins Tal."),
    ("weather/night-thunder.jpg", "Vor dem Sturm", "serif", "", "2023", "Thriller", "1 Std 41 Min", "Eine Nacht, ein Gewitter und drei Menschen, die einander nicht trauen."),
    ("designs/clear/lake.jpg", "Stilles Ufer", "serif", "", "2021", "Drama", "2 Std 4 Min", "Zwei Schwestern verkaufen das Haus am See, in dem sie aufgewachsen sind."),
    ("weather/day-clear.jpg", "Sommerferien", "", "", "2024", "Komödie", "1 Std 35 Min", "Eine Familie, ein Wohnwagen und kein einziger Plan."),
    ("designs/clear/living-room.jpg", "Das letzte Fest", "serif", "", "2020", "Drama", "1 Std 58 Min", "Zum Achtzigsten kommen alle, auch die, die niemand eingeladen hat."),
    ("weather/night-clear.jpg", "Sternwarte", "top", "", "2023", "Science-Fiction", "2 Std 11 Min", "Ein Signal aus dem All, und nur eine Astronomin glaubt daran."),
    ("designs/clear/console.jpg", "Level 7", "top", "", "2024", "Action", "1 Std 47 Min", "Ein Spiel, das zu gut weiss, wer es spielt."),
    ("weather/day-fog.jpg", "Nebelwald", "serif", "", "2019", "Mystery", "1 Std 49 Min", "Im Wald verschwinden Wanderer, und der Förster schweigt."),
    ("designs/clear/kitchen.jpg", "Am Küchentisch", "serif", "", "2022", "Komödie", "1 Std 31 Min", "Ein Kochkurs für Männer, die nie gekocht haben."),
    ("weather/day-snow.jpg", "Neuschnee", "", "", "2021", "Familie", "1 Std 28 Min", "Ein Hund, ein Schlitten und das grösste Rennen des Winters."),
    ("designs/clear/bedroom.jpg", "Zimmer 12", "serif", ";background-position:30% 50%", "2020", "Thriller", "1 Std 44 Min", "Ein Hotelzimmer, das niemand buchen will."),
    ("designs/clear/landscape.jpg", "Über den Alpen", "", ";background-position:20% 50%", "2024", "Abenteuer", "2 Std 2 Min", "Zu Fuss von Wien nach Nizza, mit einem Esel."),
    ("weather/day-rain.jpg", "Regenzeit", "", "", "2018", "Romantik", "1 Std 39 Min", "Sie warten beide unter demselben Vordach, jeden Dienstag."),
    ("weather/night-snow.jpg", "Schneegrenze", "top", "", "2023", "Thriller", "1 Std 53 Min", "Die Grenze ist geschlossen, der Pass nicht."),
    ("designs/clear/aurora.jpg", "Polarnacht", "", ";background-position:62% 50%", "2022", "Dokumentation", "1 Std 26 Min", "Sechs Monate Dunkelheit in einem Dorf am Ende der Welt."),
    ("weather/day-thunder.jpg", "Donnerwetter", "", "", "2021", "Komödie", "1 Std 33 Min", "Eine Hochzeit im Freien. Der Wetterbericht hat gelogen."),
    ("designs/clear/start_music.jpg", "Klangräume", "", "", "2023", "Musik", "1 Std 37 Min", "Ein Orchester probt in einer leeren Kathedrale."),
    ("weather/night-partly-cloudy.jpg", "Mondkinder", "serif", "", "2024", "Familie", "1 Std 30 Min", "Zwei Kinder wollen den Mond besuchen. Sie bauen eine Leiter."),
    ("weather/day-sleet.jpg", "Graupel", "", "", "2019", "Drama", "1 Std 46 Min", "Ein Bauernhof im April, und der Winter will nicht gehen."),
    ("weather/night-rain.jpg", "Nachtzug", "serif", "", "2020", "Krimi", "1 Std 51 Min", "Paris – Wien, Abteil 4, ein Toter und sechs Zeugen."),
    ("weather/day-partly-cloudy.jpg", "Wolkenbilder", "serif", "", "2022", "Romantik", "1 Std 42 Min", "Ein Maler und eine Meteorologin streiten über den Himmel."),
]
MOVIE_ROWS = [("Neu", MOVIES[0:7]), ("Drama", MOVIES[7:14]), ("Komödie", MOVIES[14:21])]

# A panel lifted over the page (Darstellung, the player's choices): one row in focus, the chosen value marked, not white.
PANEL_STYLE = """
.panel{position:absolute;z-index:6;padding:22px;border-radius:18px;background:rgba(24,25,29,.985);box-shadow:0 30px 80px rgba(0,0,0,.55)}
.panel h3{font-size:20px;color:var(--muted);font-weight:500;margin:4px 8px 12px}
.seg3{display:flex;gap:8px;margin-bottom:14px}.seg3 div{flex:1;height:52px;border-radius:26px;background:var(--calm);display:flex;align-items:center;justify-content:center;font-size:21px;color:var(--muted)}
.seg3 .on{background:rgba(255,255,255,.2);color:var(--ink);font-weight:500}
.prow{display:flex;align-items:center;min-height:56px;padding:8px 14px;border-radius:12px;font-size:22px}
.prow span{margin-left:auto;color:var(--muted)}
.prow.focus{background:var(--ink);color:#0b0c0e}.prow.focus span{color:#3a3d44}
.prow i{margin-left:auto;width:50px;height:28px;border-radius:14px;background:rgba(255,255,255,.2);position:relative}
.prow i::after{content:"";position:absolute;left:3px;top:3px;width:22px;height:22px;border-radius:11px;background:var(--ink)}
.prow i.on{background:var(--accent)}.prow i.on::after{left:25px;background:#0b0c0e}
.prow.focus i{background:rgba(0,0,0,.2)}.prow.focus i::after{background:#0b0c0e}
.prow .ok{width:24px;height:24px;stroke:var(--ink);fill:none;stroke-width:2.5;margin-left:auto}
.prow.focus .ok{stroke:#0b0c0e}
.prow small{display:block;font-size:17px;color:var(--muted);margin-top:2px}.prow.focus small{color:#3a3d44}
.az{display:flex;flex-wrap:wrap;gap:4px;padding:8px 6px 2px}.az b{width:30px;height:34px;display:flex;align-items:center;justify-content:center;font-size:18px;font-weight:500;color:var(--muted);border-radius:8px}
.az b.on{color:var(--ink);background:rgba(255,255,255,.14)}
.psep{height:1px;background:var(--line);margin:10px 8px}
"""


def poster(img, t, cls="", pos="", focus=False, w=212, h=318):
    f = " focus" if focus else ""
    return (f'<div class="pic poster shade{f}" style="width:{w}px;height:{h}px;background-image:url({A}{img}){pos}">'
            f'<div class="t {cls}">{t}</div></div>')


# ---- Ansehen: one page of rows; every row's label leads to its section (Filme, Serien, Live-TV, Apps) ----------
def ansehen():
    style = """
.rows{position:absolute;left:var(--margin);top:150px;right:0}.block{margin-bottom:34px}
.label{display:flex;align-items:center;gap:10px}.label em{font-style:normal;color:var(--dim)}
.wide{width:402px;height:226px}
.cap{margin-top:14px;font-size:22px;white-space:nowrap}.cap small{display:block;font-size:19px;color:var(--muted);margin-top:3px}
"""
    def wide(img, cap, sub, prog=None, focus=False, pos=""):
        p = f'<div class="progress"><i style="width:{prog}%"></i></div>' if prog else ""
        return (f'<div><div class="pic wide{" focus" if focus else ""}" style="background-image:url({A}{img}){pos}">{p}</div>'
                f'<div class="cap">{cap}<small>{sub}</small></div></div>')
    films = "".join(poster(m[0], m[1], m[2], m[3]) for m in MOVIES[0:7])
    series = "".join(poster(img, t, c, p) for img, t, c, p, *_ in [
        ("weather/night-fog.jpg", "Die Stille dazwischen", "serif", ""), ("designs/clear/aurora.jpg", "Nordlicht", "", ";background-position:62% 50%"),
        ("designs/clear/kitchen.jpg", "Haus am Hang", "serif", ""), ("weather/day-rain.jpg", "Regenzeit", "", ""),
        ("designs/clear/bedroom.jpg", "Zimmer 12", "serif", ""), ("weather/night-snow.jpg", "Schneegrenze", "top", ""),
        ("designs/clear/start_watch.jpg", "Talwärts", "", "")])
    body = f"""<div class="rows">
 <div class="block"><div class="label">Weiterschauen</div><div class="row">
  {wide("designs/clear/aurora.jpg", "Nordlicht", "S2 · F4 · 18 Min übrig", 58, True)}
  {wide("designs/clear/start_watch.jpg", "Talwärts", "Film · 40 Min übrig", 64)}
  {wide("weather/night-fog.jpg", "Die Stille dazwischen", "F7 · 31 Min übrig", 22)}
  {wide("designs/clear/landscape.jpg", "Über den Alpen", "Teil 2 · 12 Min übrig", 80, pos=";background-position:30% 50%")}
 </div></div>
 <div class="block"><div class="label">Filme<em>›</em></div><div class="row">{films}</div></div>
 <div class="block"><div class="label">Serien<em>›</em></div><div class="row">{series}</div></div>
</div>"""
    page("ansehen", "designs/clear/aurora.jpg", path("Home", "Ansehen"), body, style)


# ---- Filme: the overview in its three views, and the Darstellung panel ----------------------------------------
GRID_STYLE = ".grid{position:absolute;left:var(--margin);top:150px}.block{margin-bottom:36px}"


def filme_grid(dim=False):
    rows = "".join(
        f'<div class="block"><div class="label">{n}</div><div class="row">'
        + "".join(poster(m[0], m[1], m[2], m[3], focus=(n == "Neu" and i == 1 and not dim)) for i, m in enumerate(ms))
        + "</div></div>" for n, ms in MOVIE_ROWS)
    return f'<div class="grid"{" style=opacity:.4" if dim else ""}>{rows}</div>'


def filme():
    page("filme", MOVIES[1][0], path("Home", "Filme", views=True), filme_grid(), GRID_STYLE)


def filme_breitbild():
    style = """
.grid{position:absolute;left:var(--margin);top:150px}.block{margin-bottom:30px}
.w{width:402px}.w .pic{height:226px}.w .tt{font-size:23px;margin-top:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.w .sub{font-size:19px;color:var(--muted);margin-top:4px}
"""
    def tile(m, focus=False):
        return (f'<div class="w"><div class="pic{" focus" if focus else ""}" style="background-image:url({A}{m[0]}){m[3]}"></div>'
                f'<div class="tt">{m[1]}</div><div class="sub">{m[4]} · {m[5]} · {m[6]}</div></div>')
    rows = "".join(f'<div class="block"><div class="label">{n}</div><div class="row">'
                   + "".join(tile(m, n == "Neu" and i == 1) for i, m in enumerate(ms[:4])) + "</div></div>"
                   for n, ms in MOVIE_ROWS)
    page("filme_breitbild", MOVIES[1][0], path("Home", "Filme", views=True), f'<div class="grid">{rows}</div>', style)


def filme_liste():
    style = """
.list{position:absolute;left:var(--margin);top:146px;width:1728px}
.li{display:flex;align-items:center;gap:28px;height:148px;padding:0 20px;border-radius:14px}
.li.focus{background:rgba(255,255,255,.1);outline:3px solid var(--ink);outline-offset:2px}
.li .pic{width:84px;height:126px;box-shadow:none}
.li .tt{flex:1;min-width:0}.li .tt b{display:block;font-size:26px;font-weight:500}
.li .tt .m{font-size:20px;color:var(--muted);margin-top:6px}
.li .tt span{display:block;font-size:21px;color:#c4c8cf;font-weight:300;margin-top:8px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.li .r{width:150px;text-align:right;font-size:22px}.li .r small{display:block;font-size:17px;color:var(--muted)}
.li .s{width:34px}.li .s .ok{width:26px;height:26px;stroke:var(--muted);fill:none;stroke-width:2.5}
"""
    rates = ["8,1", "7,4", "7,9", "6,8", "7,2", "8,3"]
    rows = "".join(
        f'<div class="li{" focus" if i == 1 else ""}"><div class="pic" style="background-image:url({A}{m[0]}){m[3]}"></div>'
        f'<div class="tt"><b>{m[1]}</b><div class="m">{m[4]} · {m[5]} · {m[6]}</div><span>{m[7]}</span></div>'
        f'<div class="r">{rates[i]}<small>Community</small></div><div class="s">{CHECK if i in (2, 4) else ""}</div></div>'
        for i, m in enumerate(MOVIES[0:6]))
    page("filme_liste", MOVIES[1][0], path("Home", "Filme", views=True), f'<div class="list">{rows}</div>', style)


def filme_darstellung():
    letters = "".join(f'<b{" class=on" if c == "S" else ""}>{c}</b>' for c in "#ABCDEFGHIJKLMNOPQRSTUVWXYZ")
    pnl = f"""<div class="panel" style="right:var(--margin);top:118px;width:460px">
<h3>Darstellung</h3><div class="seg3"><div class="on">Poster</div><div>Breitbild</div><div>Liste</div></div>
<div class="prow">Sortieren<span>Zuletzt hinzugefügt ›</span></div>
<div class="prow">Gruppieren<span>Genre ›</span></div>
<div class="prow focus">Nur ungesehene<i></i></div>
<div class="prow">Nur Favoriten<i></i></div>
<div class="psep"></div><h3>Springen zu</h3><div class="az">{letters}</div></div>"""
    page("filme_darstellung", MOVIES[1][0], path("Home", "Filme", views=True), filme_grid(dim=True) + pnl, GRID_STYLE + PANEL_STYLE)


# ---- A movie's details: poster left, chapters right ------------------------------------------------------------
FILM_STYLE = DET_STYLE + f"""
.poster-l{{background-image:url({A}designs/clear/start_watch.jpg);background-position:50% 50%}}
.poster-l .t{{letter-spacing:.22em}}
"""


def film_page(name, chapter, body, button_focus=True):
    chapters = "".join(f'<div{" class=on" if c == chapter else ""}>{c}</div>' for c in ("Übersicht", "Ähnliche", "Besetzung", "Extras"))
    head = f"""<div class="poster-l"><div class="t">Talwärts</div></div>
<div class="acts"><div class="btn{" focus" if button_focus else ""}">{PLAY}Weiter bei 1:12</div><div class="btn sq">{STAR}</div><div class="btn sq"><svg viewBox="0 0 24 24" style="width:26px;height:26px"><circle cx="5" cy="12" r="2.2"/><circle cx="12" cy="12" r="2.2"/><circle cx="19" cy="12" r="2.2"/></svg></div></div>
<div class="col"><h1>Talwärts</h1><div class="meta"><span>2022</span><span>Drama</span><span>1 Std 52 Min</span><span>12+</span><span>4K HDR · Atmos</span></div></div>
<div class="parts">{chapters}</div>"""
    page(name, "designs/clear/start_watch.jpg", path("Home", "Filme", "Talwärts"), head + body, FILM_STYLE)


def film_details():
    film_page("film_details", "Übersicht", """<div class="body">
 <p class="desc">Ein Bergführer bringt seinen Vater ein letztes Mal ins Tal, auf dem Weg, den der Vater sein Leben lang
 gegangen ist. Drei Tage, zwei Männer, die einander nie viel zu sagen hatten, und ein Wetter, das nicht wartet.</p>
 <div class="facts"><span>Regie</span><div>Clara Imboden</div><span>Mit</span><div>Paul Gerber<br>Matthias Ruch<br>Elena Sutter</div></div>
 <div class="score"><div><b>8,1/10</b><small>Community</small></div><div><b>89 %</b><small>Kritiken</small></div></div>
</div>""")


def details_aehnliche():
    style_extra = """<style>.sim{display:flex;gap:32px}.sim .cap{margin-top:14px;font-size:21px;width:180px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.sim .cap small{display:block;font-size:18px;color:var(--muted);margin-top:3px}</style>"""
    items = [MOVIES[2], MOVIES[7], MOVIES[18], MOVIES[11]]
    tiles = "".join(f'<div>{poster(m[0], m[1], m[2], m[3], focus=(i == 0), w=180, h=270)}<div class="cap">{m[1]}<small>{m[4]} · {m[5]}</small></div></div>'
                    for i, m in enumerate(items))
    film_page("details_aehnliche", "Ähnliche", f'{style_extra}<div class="body" style="top:410px"><div class="sim">{tiles}</div></div>', button_focus=False)


def details_besetzung():
    # No people photos in the library's demo: initials on a disc in the picture's own colours (Jellyfin has photos
    # for most people; the disc is the fallback, and the layout is the same with a photo).
    style_extra = """<style>.cast{display:grid;grid-template-columns:repeat(2,400px);gap:10px 24px}
.p{display:flex;align-items:center;gap:20px;height:96px;padding:0 14px;border-radius:14px}
.p.focus{background:var(--ink);color:#0b0c0e}.p.focus small{color:#3a3d44}
.p i{width:68px;height:68px;border-radius:34px;flex:none;display:flex;align-items:center;justify-content:center;font-style:normal;font-size:24px;font-weight:500;color:var(--ink);background:rgba(255,255,255,.12)}
.p.focus i{background:rgba(0,0,0,.12);color:#0b0c0e}
.p b{display:block;font-size:24px;font-weight:500}.p small{display:block;font-size:19px;color:var(--muted);margin-top:4px}</style>"""
    people = [("PG", "Paul Gerber", "Jonas Ammann"), ("MR", "Matthias Ruch", "Vater Ammann"), ("ES", "Elena Sutter", "Lea"),
              ("NB", "Nina Bärtschi", "Hüttenwartin"), ("CI", "Clara Imboden", "Regie"), ("DF", "David Frei", "Drehbuch"),
              ("SK", "Simon Kälin", "Kamera"), ("AL", "Anja Lutz", "Musik")]
    cards = "".join(f'<div class="p{" focus" if i == 0 else ""}"><i>{ini}</i><div><b>{n}</b><small>{r}</small></div></div>'
                    for i, (ini, n, r) in enumerate(people))
    film_page("details_besetzung", "Besetzung", f'{style_extra}<div class="body" style="top:404px"><div class="cast">{cards}</div></div>', button_focus=False)


# ---- Live-TV: the guide, quiet: the focused programme above, channels as text marks, a now line -------------------
def live_tv():
    px_per_min = 11.6   # 30 min = 348 px
    x0 = 300            # where 20:00 starts (after the channel column)
    def x(mins):
        return x0 + mins * px_per_min
    chans = [
        ("ALP", "Alpen TV", [(-30, 35, "Bergwetter"), (35, 100, "Polarnacht", "focus"), (100, 160, "Hüttengeschichten")]),
        ("EINS", "Eins", [(-60, 15, "Tagesschau"), (15, 75, "Der Bergdoktor"), (75, 160, "Zimmer 12")]),
        ("ZWEI", "Zwei", [(-20, 45, "Nachtzug"), (45, 105, "Quizabend"), (105, 160, "Spätnachrichten")]),
        ("KINO", "Kino+", [(-45, 70, "Vor dem Sturm"), (70, 160, "Sternwarte")]),
        ("DOKU", "Doku", [(-10, 50, "Ein Jahr im Eis"), (50, 110, "Seenland"), (110, 160, "Wolkenbilder")]),
        ("SPORT", "Sport", [(-30, 90, "Ski alpin: Abfahrt"), (90, 160, "Eishockey live")]),
    ]
    now = 14  # 20:14
    rows = []
    for ri, (mark, name, progs) in enumerate(chans):
        cells = []
        for p in progs:
            a, b, t = max(p[0], 0), min(p[1], 131), p[2]
            if b <= 0:
                continue
            cls = "cell" + (" focus" if len(p) > 3 else "") + (" past" if p[1] <= now else "") + (" live" if p[0] <= now < p[1] else "")
            left, width = x(a) - x0, (b - a) * px_per_min - 8
            cells.append(f'<div class="{cls}" style="left:{left:.0f}px;width:{width:.0f}px"><span>{t}</span></div>')
        rows.append(f'<div class="ch"><div class="mark"><b>{mark}</b><small>{name}</small></div><div class="lane">{"".join(cells)}</div></div>')
    ruler = "".join(f'<span style="left:{x(m) - x0:.0f}px">{20 + (m // 60)}:{m % 60:02d}</span>' for m in (0, 30, 60, 90))
    style = f"""
.top{{position:absolute;left:var(--margin);top:146px;width:1100px}}
.top .label{{color:var(--muted);font-size:21px;margin-bottom:8px}}
.top h2{{font-size:52px;font-weight:700;letter-spacing:-.01em;margin-bottom:10px}}
.top .desc{{font-size:22px;line-height:32px;width:900px;margin-top:12px}}
.guide{{position:absolute;left:var(--margin);right:var(--margin);top:440px}}
.ruler{{position:relative;height:34px;margin-left:{x0 - 96}px;font-size:19px;color:var(--muted)}}.ruler span{{position:absolute;top:0}}
.ch{{display:flex;height:80px;margin-bottom:8px}}
.mark{{width:{x0 - 96 - 20}px;margin-right:20px;display:flex;align-items:center;gap:14px}}
.mark b{{width:76px;height:44px;border-radius:8px;background:rgba(255,255,255,.1);display:flex;align-items:center;justify-content:center;font-size:15px;letter-spacing:.06em;font-weight:700}}
.mark small{{font-size:20px;color:var(--muted)}}
.lane{{position:relative;flex:1;overflow:hidden}}
.cell{{position:absolute;top:0;height:80px;border-radius:10px;background:rgba(255,255,255,.07);padding:0 18px;display:flex;align-items:center;font-size:22px;white-space:nowrap;overflow:hidden}}
.cell span{{overflow:hidden;text-overflow:ellipsis}}
.cell.past{{background:rgba(255,255,255,.03);color:var(--dim)}}
.cell.live{{background:rgba(255,255,255,.11)}}
.cell.focus{{background:var(--ink);color:#0b0c0e;font-weight:500}}
.now{{position:absolute;top:400px;bottom:86px;left:{x(now) - 1:.0f}px;width:2px;background:var(--accent);z-index:3}}
.now::before{{content:"20:14";position:absolute;top:44px;left:-28px;font-size:17px;font-weight:700;color:#0b0c0e;background:var(--accent);border-radius:6px;padding:2px 6px}}
"""
    body = f"""<div class="top"><div class="label">Alpen TV · 20:35 – 21:40 · Dokumentation</div><h2>Polarnacht</h2>
<div class="meta"><span>beginnt in 21 Min</span><span>2022</span><span>16:9 HD</span></div>
<p class="desc">Sechs Monate Dunkelheit in einem Dorf am Ende der Welt: wie man lebt, wenn die Sonne nicht aufgeht.</p></div>
<div class="guide"><div class="ruler">{ruler}</div>{"".join(rows)}</div><div class="now"></div>"""
    page("live_tv", "designs/clear/aurora.jpg", path("Home", "Live-TV"), body, style)


# ---- Apps: neutral tiles with the app's name, no logos ------------------------------------------------------------
def apps():
    style = """
.rows{position:absolute;left:var(--margin);top:150px}.block{margin-bottom:40px}
.app{width:402px;height:226px;border-radius:var(--radius);display:flex;align-items:flex-end;padding:22px 24px;font-size:30px;font-weight:700;letter-spacing:-.01em;position:relative;box-shadow:0 12px 30px rgba(0,0,0,.35)}
.app small{position:absolute;left:24px;top:20px;font-size:17px;font-weight:500;letter-spacing:.08em;text-transform:uppercase;opacity:.7}
.app.focus{outline:3px solid var(--ink);outline-offset:5px}
.cap{margin-top:12px;font-size:19px;color:var(--muted)}
"""
    def app(name, kind, bg, focus=False, cap=""):
        return (f'<div><div class="app{" focus" if focus else ""}" style="background:{bg}"><small>{kind}</small>{name}</div>'
                f'<div class="cap">{cap}</div></div>')
    body = f"""<div class="rows">
 <div class="block"><div class="label">Zuletzt geöffnet</div><div class="row">
  {app("Live-TV", "Fernsehen", "linear-gradient(135deg,#3a2a5c,#16122a)", True, "Zuletzt: Alpen TV")}
  {app("Videothek", "Filme und Serien", "linear-gradient(135deg,#5c1f2a,#1d0c12)", cap="Gestern")}
  {app("Mediathek", "Sender", "linear-gradient(135deg,#1f4a5c,#0b1a22)", cap="Vor 3 Tagen")}
  {app("Videos", "Clips", "linear-gradient(135deg,#5c3a1f,#22150b)", cap="Letzte Woche")}
 </div></div>
 <div class="block"><div class="label">Alle Apps</div><div class="row">
  {app("Jellyfin-Client", "Bibliothek", "linear-gradient(135deg,#2a3f5c,#0e1522)")}
  {app("Kinder", "Sendungen", "linear-gradient(135deg,#2f5c3a,#0f2214)")}
  {app("Sport", "Live", "linear-gradient(135deg,#5c4a1f,#221b0b)")}
  {app("Browser", "Web", "linear-gradient(135deg,#3d3f46,#15161a)")}
 </div></div>
</div>"""
    page("apps", "designs/clear/aurora.jpg", path("Home", "Apps"), body, style)


# ---- The player: full screen, the overlay only while a key was pressed -------------------------------------------
PLAYER_STYLE = f"""
.video{{position:absolute;inset:0;background:url({A}weather/night-thunder.jpg) center/cover}}
.shade-top{{position:absolute;left:0;right:0;top:0;height:260px;background:linear-gradient(180deg,rgba(0,0,0,.7),rgba(0,0,0,0))}}
.shade-bot{{position:absolute;left:0;right:0;bottom:0;height:460px;background:linear-gradient(0deg,rgba(0,0,0,.85),rgba(0,0,0,0))}}
.ptitle{{position:absolute;left:var(--margin);top:56px}}.ptitle b{{display:block;font-size:40px;font-weight:700}}
.ptitle span{{font-size:24px;color:#c4c8cf}}
.ptime{{position:absolute;right:var(--margin);top:56px;text-align:right}}.ptime b{{font-size:26px;font-weight:400}}
.ptime small{{display:block;font-size:18px;color:var(--muted)}}
.pbar{{position:absolute;left:var(--margin);right:var(--margin);bottom:200px}}
.pbar .progress{{height:6px}}.pbar .progress i{{position:relative}}
.pbar .knob{{position:absolute;top:-7px;width:20px;height:20px;border-radius:10px;background:var(--ink)}}
.pbar .t{{display:flex;justify-content:space-between;margin-top:14px;font-size:22px;color:#c4c8cf;font-variant-numeric:tabular-nums}}
.ctl{{position:absolute;left:0;right:0;bottom:70px;display:flex;justify-content:center;align-items:center;gap:26px}}
.ctl span{{width:76px;height:76px;border-radius:38px;background:rgba(255,255,255,.12);display:flex;align-items:center;justify-content:center;color:var(--ink)}}
.ctl span svg{{width:32px;height:32px;fill:currentColor}}
.ctl span .skip{{width:38px;height:38px}}
.ctl span.big{{width:96px;height:96px;border-radius:48px}}.ctl span.big svg{{width:38px;height:38px}}
.ctl span.focus{{background:var(--ink);color:#0b0c0e}}
"""


def player_frame(ctl_focus=True):
    return f"""<div class="video"></div><div class="shade-top"></div><div class="shade-bot"></div>
<div class="ptitle"><b>Nordlicht</b><span>Staffel 2 · Folge 4 · Die lange Nacht</span></div>
<div class="ptime"><b>20:14</b><small>endet um 20:32</small></div>
<div class="pbar"><div class="progress"><i style="width:62%"></i></div><div class="knob" style="left:calc(62% - 10px)"></div>
<div class="t"><span>29:46</span><span>−18:14</span></div></div>"""


def player():
    body = player_frame() + f"""<div class="ctl"><span>{PREV}</span><span>{back10(10)}</span><span class="big focus">{PAUSE}</span>
<span>{fwd(30)}</span><span>{NEXT}</span></div>"""
    page("player", "weather/night-thunder.jpg", "", body, PLAYER_STYLE)


def player_menu():
    style = PLAYER_STYLE + PANEL_STYLE + """
.bar{position:absolute;left:var(--margin);right:var(--margin);bottom:56px;display:flex;gap:10px;justify-content:center}
.bar div{height:52px;padding:0 24px;border-radius:26px;font-size:21px;color:#c4c8cf;display:flex;align-items:center}
.bar .on{background:rgba(255,255,255,.2);color:var(--ink);font-weight:500}
.pbar{bottom:150px}
"""
    tabs = "".join(f'<div{" class=on" if t == "Audio" else ""}>{t}</div>' for t in
                   ("Audio", "Untertitel", "Qualität", "Geschwindigkeit", "Bild", "Kapitel", "Folgen", "Info"))
    tracks = [("Deutsch · E-AC3 · 5.1", "Standard", "cur"), ("Englisch · E-AC3 · 5.1", "Original", "focus"),
              ("Deutsch · AAC · Stereo", "", ""), ("Englisch · AAC · Stereo", "Audiodeskription", "")]
    rows = "".join(f'<div class="prow{" focus" if s == "focus" else ""}"><div>{t}{f"<small>{n}</small>" if n else ""}</div>'
                   f'{CHECK if s == "cur" else ""}</div>' for t, n, s in tracks)
    body = player_frame() + f"""<div class="bar">{tabs}</div>
<div class="panel" style="left:calc(50% - 540px);bottom:128px;width:440px"><h3>Audio</h3>{rows}</div>"""
    body = body.replace('style="left:calc(50% - 540px);bottom:128px;', 'style="left:450px;bottom:250px;')
    page("player_menu", "weather/night-thunder.jpg", "", body, style)


# ---- The resume question: over the item's colour field, nothing else --------------------------------------------
def weiter_frage():
    style = f"""
.q{{position:absolute;left:0;right:0;top:250px;display:flex;flex-direction:column;align-items:center;text-align:center}}
.q .still{{width:560px;height:315px;border-radius:12px;background:url({A}weather/night-thunder.jpg) center/cover;position:relative;box-shadow:0 40px 90px rgba(0,0,0,.5)}}
.q .still .progress{{position:absolute;left:16px;right:16px;bottom:16px}}
.q h2{{font-size:44px;font-weight:700;margin-top:36px}}
.q .sub{{font-size:24px;color:#c4c8cf;margin-top:8px}}
.q .buttons{{display:flex;gap:16px;margin-top:40px}}
"""
    body = f"""<div class="q"><div class="still"><div class="progress"><i style="width:48%"></i></div></div>
<h2>Nordlicht</h2><div class="sub">Staffel 2 · Folge 4 · Die lange Nacht</div>
<div class="buttons"><div class="btn focus">{PLAY}Weiter bei 23:14</div><div class="btn">Von vorne</div></div></div>"""
    page("weiter_frage", "weather/night-thunder.jpg", path("Home", "Serien", "Nordlicht", "Folgen"), body, style)


if __name__ == "__main__":
    ansehen()
    filme()
    filme_breitbild()
    filme_liste()
    filme_darstellung()
    film_details()
    details_aehnliche()
    details_besetzung()
    live_tv()
    apps()
    player()
    player_menu()
    weiter_frage()
