#!/usr/bin/env python3
"""Mockups: notifications (owner 2026-12-04) — a bell in the header tools of both designs, a dot while something is
unread, OK opens a compact list under it (Back closes it, the focus returns to the bell). Only two kinds of entries:
„<Titel> ist verfügbar.“ (a request finished downloading; OK opens its details) and a configured service's problem
(with its one action; gone by itself when the service is back), plus „Alle löschen“. Filter „Meine · Alle“ where the
request account may see other profiles' requests. Read state and filter per Navi profile; nothing pops up during
playback.

Fokus pages use build.py's page and fokus.css; the Klar pages are styled after Klar's drafts (docs/design/ansehen) and
its tokens (app/src/main/assets/designs/clear/design.json). Only the repo's own pictures, made-up titles and names.
Run: python3 pages_benachrichtigungen.py && ./render.sh benachrichtigungen_… (see NAMES)
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702,F403
import build  # noqa: E402
from pages_aktionen import STYLE as ACT_STYLE, DOTS  # noqa: E402

# ---- the header tools, drawn like HeaderTool.kt (centre-based, 2.5 px strokes in a 48 px circle) ------------------
def _svg(d):
    return f'<svg viewBox="-24 -24 48 48">{d}</svg>'


T_SEARCH = _svg('<circle cx="-2.5" cy="-0.5" r="8"/><path d="M3.5 5.5 10.5 12.5"/>')
T_GEAR = _svg('<path d="M0-9V9M-9 0H9M-6.5-6.5 6.5 6.5M6.5-6.5-6.5 6.5"/>')
T_PROFILE = _svg('<circle cx="0" cy="-5" r="5"/><path d="M-9 11C-8 4 8 4 9 11"/>')
T_BELL = _svg('<path d="M-8 6V-1a8 8 0 0 1 16 0V6l2.2 3.2H-10.2z"/><path d="M-3 12.6a3 3 0 0 0 6 0"/>')
BELL_BIG = T_BELL.replace('viewBox="-24 -24 48 48"', 'viewBox="-16 -16 32 32"')

# Line icons for the service rows (24 px box).
I_LIBRARY = '<svg viewBox="0 0 24 24"><rect x="3" y="5" width="18" height="12" rx="2"/><path d="M8 21h8M3 3l18 18"/></svg>'
I_HOME = '<svg viewBox="0 0 24 24"><path d="M3.5 11 12 4l8.5 7M6 9.5V20h12V9.5"/><path d="M3 3l18 18"/></svg>'
I_MUSIC = '<svg viewBox="0 0 24 24"><path d="M9 18V6l10-2v12"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="16.5" cy="16" r="2.5"/></svg>'
I_TUNNEL = '<svg viewBox="0 0 24 24"><circle cx="6" cy="12" r="2.5"/><circle cx="18" cy="6" r="2.5"/><circle cx="18" cy="18" r="2.5"/><path d="M8.3 11 15.7 7M8.3 13l3.2 1.8"/></svg>'
I_TRASH = '<svg viewBox="0 0 24 24"><path d="M4 7h16M9 7V4.5h6V7M6.5 7l1 13h9l1-13M10 11v6M14 11v6"/></svg>'


# ---- what the list holds --------------------------------------------------------------------------------------------
# (picture, title line, kind, by, when, unread)
MINE = [
    ("weather/night-clear.jpg", "Sternenpfad", "Film", "dir", "vor 12 Min.", True),
    ("designs/clear/landscape.jpg", "Hochland · Staffel 2", "Serie", "dir", "vor 2 Std.", True),
    ("weather/night-fog.jpg", "Die Nebelfrau", "Film", "dir", "gestern", False),
]
ALL = [
    MINE[0],
    ("designs/clear/aurora.jpg", "Polarstation", "Serie", "Leo", "vor 40 Min.", False),
    MINE[1],
    ("designs/clear/kitchen.jpg", "Familienrat · Staffel 3", "Serie", "Leo", "heute, 14:05", False),
    MINE[2],
]
# (icon, title, line, action); the catalogue of service problems (not every one is drawn)
P_HOME = (I_HOME, "Home Assistant nicht erreichbar", "Zuhause · seit 19:52", "Erneut versuchen")
P_SPOTIFY = (I_MUSIC, "Spotify-Anmeldung abgelaufen", "Musik · seit heute Morgen", "Einrichten ›")
P_LIBRARY = (I_LIBRARY, "Mediathek nicht erreichbar", "Jellyfin antwortet nicht · seit 20:02", "Erneut versuchen")
P_TUNNEL = (I_TUNNEL, "Fernzugang getrennt", "Tailscale · seit 18:30", "Erneut verbinden")


# =====================================================================================================================
# Fokus
# =====================================================================================================================
F_STYLE = """
/* the header tools as built (FocusHeader: 48 px circles 50 apart, a divider 22 px from the tools and the clock) */
.right.nb{gap:2px}
.right.nb .icon{width:48px;height:48px;border-radius:24px;position:relative}
.right.nb .icon svg{width:48px;height:48px;stroke:var(--ink);fill:none;stroke-width:2.5;stroke-linecap:round;stroke-linejoin:round}
.right.nb .icon.focus svg{stroke:#0b0c0e}
.right.nb .icon.open{background:rgba(255,255,255,.2)}
.right.nb .divider{width:2px;height:28px;background:rgba(154,160,170,.5);margin:0 22px}
.dot{position:absolute;right:8px;top:8px;width:12px;height:12px;border-radius:6px;background:var(--accent);box-shadow:0 0 0 3px #101114}
.icon.focus .dot{box-shadow:0 0 0 3px var(--ink)}
.icon.open .dot{box-shadow:0 0 0 3px #3a3b3f}
.dimpage{filter:brightness(.38)}

/* the list: a compact panel anchored under the bell, its right edge on the content edge */
.np{position:absolute;right:var(--margin);top:112px;width:700px;padding:26px 22px 22px;border-radius:20px;
  background:rgba(24,25,29,.97);box-shadow:0 40px 100px rgba(0,0,0,.6);z-index:6}
.np .hd{display:flex;align-items:center;padding:0 12px 0 14px;margin-bottom:14px}
.np .hd h2{font-size:28px;font-weight:600}.np .hd .new{font-size:20px;color:var(--muted);margin-left:14px}
.seg{margin-left:auto;display:flex;gap:6px}
.seg span{height:44px;padding:0 20px;border-radius:22px;display:flex;align-items:center;font-size:20px;font-weight:500;color:#c4c8cf}
.seg span.on{background:rgba(255,255,255,.2);color:var(--ink)}
.seg span.focus{background:var(--ink);color:#0b0c0e}
.np .lb{font-size:19px;color:var(--muted);margin:12px 14px 6px}
.nr{display:flex;align-items:center;gap:20px;height:104px;padding:0 16px;border-radius:14px}
.nr .pic{width:56px;height:84px;border-radius:6px;box-shadow:none}
.nr .ib{width:56px;height:56px;margin:0 0 0 0;border-radius:14px;background:rgba(255,255,255,.08);display:flex;align-items:center;justify-content:center;flex:none}
.nr .ib svg{width:28px;height:28px;stroke:var(--ink);fill:none;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round}
.nr .tt{flex:1;min-width:0}
.nr .tt b{display:block;font-size:23px;font-weight:500;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.nr .tt small{display:block;font-size:19px;color:var(--muted);margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.nr .ud{width:10px;height:10px;border-radius:5px;background:var(--accent);flex:none}
.nr .go{font-size:20px;font-weight:500;color:#d9dce1;white-space:nowrap;height:44px;padding:0 18px;border-radius:22px;background:var(--calm);display:flex;align-items:center}
.nr.focus{background:var(--ink);color:#0b0c0e}
.nr.focus .tt small{color:#3a3d44}.nr.focus .ib{background:rgba(11,12,14,.08)}.nr.focus .ib svg{stroke:#0b0c0e}
.nr.focus .go{background:rgba(11,12,14,.1);color:#0b0c0e}
.nr.focus .ud{box-shadow:0 0 0 2px var(--ink)}
.np hr{border:0;height:1px;background:var(--line);margin:12px 14px 18px}
.np .ft{display:flex;align-items:center;padding:0 0 0 2px}
.np .ft .btn{height:52px;font-size:21px;padding:0 24px}
.np .ft .btn svg{width:22px;height:22px;fill:none;stroke:currentColor;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round}
.np .ft small{margin-left:auto;margin-right:14px;font-size:18px;color:var(--dim)}
.empty{text-align:center;padding:46px 40px 40px}
.empty .bb{width:84px;height:84px;border-radius:42px;background:rgba(255,255,255,.06);margin:0 auto 22px;display:flex;align-items:center;justify-content:center}
.empty .bb svg{width:44px;height:44px;stroke:var(--muted);fill:none;stroke-width:1.6;stroke-linecap:round;stroke-linejoin:round}
.empty b{display:block;font-size:26px;font-weight:500}
.empty small{display:block;font-size:20px;color:var(--muted);margin-top:10px;line-height:29px}
"""


def f_tools(bell="dot", focus=None):
    """The tools as FocusHeader draws them, with the bell between the profile and the divider. [bell]: dot / plain / open."""
    def tool(svg, key, extra=""):
        cls = "icon" + (" focus" if focus == key else "") + (" open" if key == "bell" and bell.startswith("open") else "")
        return f'<div class="{cls}">{svg}{extra}</div>'
    dot = '<i class="dot"></i>' if bell in ("dot", "open-dot") else ""
    return (f'<div class="right nb">{tool(T_SEARCH, "search")}{tool(T_GEAR, "settings")}{tool(T_PROFILE, "profile")}'
            f'{tool(T_BELL, "bell", dot)}<span class="divider"></span>{TIME}</div>')


def f_row(item, focus=False, alle=False):
    img, title, kind, by, when, unread = item
    by_txt = "angefragt von dir" if by == "dir" else f"angefragt von {by}"
    ud = '<i class="ud"></i>' if unread else ""
    return (f'<div class="nr{" focus" if focus else ""}"><div class="pic" style="background-image:url({A}{img})"></div>'
            f'<div class="tt"><b>{title} ist verfügbar.</b><small>{kind} · {by_txt} · {when}</small></div>{ud}</div>')


def f_problem(p, focus=False):
    icon, title, line, action = p
    return (f'<div class="nr{" focus" if focus else ""}"><div class="ib">{icon}</div>'
            f'<div class="tt"><b>{title}</b><small>{line}</small></div><div class="go">{action}</div></div>')


def f_panel(items, problems, focus=0, filt="Meine", new=2, seg_focus=None, clear_focus=False):
    """[focus]: index of the focused row over items then problems (None: none)."""
    seg = "".join(f'<span class="{" ".join(c for c in ("on" if s == filt else "", "focus" if s == seg_focus else "") if c)}">{s}</span>'
                  for s in ("Meine", "Alle"))
    rows, i = [], 0
    if items:
        rows.append('<div class="lb">Jetzt verfügbar</div>')
        for it in items:
            rows.append(f_row(it, focus == i)); i += 1
    if problems:
        rows.append('<div class="lb">Dienste</div>')
        for p in problems:
            rows.append(f_problem(p, focus == i)); i += 1
    if not items and not problems:
        rows.append(f'<div class="empty"><div class="bb">{BELL_BIG}</div><b>Keine Benachrichtigungen</b>'
                    '<small>Angefragte Titel erscheinen hier, sobald sie verfügbar sind,<br>und Störungen deiner Dienste.</small></div>')
    newtxt = f'<span class="new">{new} neu</span>' if new else ""
    foot = ""
    if items:
        foot = (f'<hr><div class="ft"><div class="btn{" focus" if clear_focus else ""}">{I_TRASH}Alle löschen</div>'
                f'<small>Störungen bleiben, bis der Dienst zurück ist</small></div>')
    return f'<div class="np"><div class="hd"><h2>Benachrichtigungen</h2>{newtxt}<div class="seg">{seg}</div></div>{"".join(rows)}{foot}</div>'


def _capture(fn, *a, **kw):
    """Runs one of build.py's page functions and returns what it would have written (its body and style)."""
    got = {}
    orig = build.page
    build.page = lambda name, img, header, body, style="": got.update(name=name, img=img, header=header, body=body, style=style)
    try:
        fn(*a, **kw)
    finally:
        build.page = orig
    return got


def f_home(name, bell="dot", tool_focus=None, panel="", card_focus=True):
    """Home as the owner chose it (home_live_einheitlich), the bell in the tools; [panel] over the dimmed page."""
    h = _capture(build.home_live, "x")
    body = h["body"].replace("Zuletzt: Sternenpfad", "Zuletzt: Funkenflug")
    if not card_focus:
        body = body.replace('class="lc focus"', 'class="lc"')
    if panel:
        body = f'<div class="dimpage">{body}</div>{panel}'
    header = '<div class="path"><span class="seg here">Home</span></div>' + f_tools(bell, tool_focus)
    page(name, h["img"], header, body, h["style"] + F_STYLE)


def f_details(name):
    """After OK on „Sternenpfad ist verfügbar.“: its details, the focus on Abspielen, the list closed and read."""
    style = ACT_STYLE + F_STYLE + f""".poster-l{{background:url({A}weather/night-clear.jpg) 50% 50%/cover}}
.poster-l .t{{letter-spacing:.18em}}
.chip{{display:inline-flex;align-items:center;gap:8px;height:36px;padding:0 16px;border-radius:18px;font-size:19px;font-weight:500;background:rgba(255,255,255,.1);color:#d9dce1;margin-top:18px}}
.chip i{{width:9px;height:9px;border-radius:5px;background:var(--accent)}}
.btn.sq svg.dots{{width:26px;height:26px}}"""
    dots = f'<div class="btn sq"><svg class="dots" viewBox="0 0 24 24">{DOTS[DOTS.index(">") + 1:-6]}</svg></div>'
    body = f"""<div class="poster-l"><div class="t">Sternenpfad</div></div>
<div class="acts"><div class="btn focus">{PLAY}Abspielen</div><div class="btn sq">{STAR}</div>{dots}</div>
<div class="col"><h1>Sternenpfad</h1><div class="meta"><span>2025</span><span>Abenteuer</span><span>1 Std 58 Min</span><span>12+</span><span>4K · 5.1</span></div>
<div class="chip"><i></i>Neu verfügbar · angefragt von dir</div></div>
<div class="parts"><div class="on">Übersicht</div><div>Ähnliche</div><div>Besetzung</div></div>
<div class="body">
 <p class="desc">Zwei Geschwister folgen in einer Winternacht den Sternen über den Pass, weil ihr Grossvater behauptet, dort oben
 warte jemand seit fünfzig Jahren auf ein Zeichen. Eine Reise durch Schnee, Erinnerung und eine sehr lange Nacht.</p>
 <div class="facts"><span>Regie</span><div>Nora Baumgartner</div><span>Mit</span><div>Timo Hasler<br>Ella Frei<br>Kurt Odermatt</div></div>
 <div class="score"><div><b>7,9/10</b><small>Community</small></div><div><b>86 %</b><small>Kritiken</small></div></div>
</div>"""
    header = build.path("Home", "Filme", "Sternenpfad").split('<div class="right">')[0] + f_tools("plain")
    page(name, "weather/night-clear.jpg", header, body, style)


# =====================================================================================================================
# Klar (docs/design.md; tokens from designs/clear/design.json): light gradient with the page's art at 24 %, ink text,
# the header tools search · settings · profile · divider · clock, the Lichtsaum on controls, the rim on cards and rows.
# =====================================================================================================================
K_CSS = f"""
@import url("https://fonts.googleapis.com/css2?family=Roboto:wght@400;500;700&display=swap");
:root{{--ink:#1b2848;--muted:#263653;--calm:#ffffff55;--chosen:#ffffff88;--focus-fill:#ffffff99;--lift:#ffffffc4;
  --primary:#f8f9ff;--on:#f6c56b;--margin:112px;--scrim:#1b28482e}}
*{{box-sizing:border-box;margin:0;padding:0}}
html,body{{width:1920px;height:1080px;overflow:hidden}}
body{{font-family:Roboto,Arial,sans-serif;color:var(--ink);background:linear-gradient(180deg,#d6d9ec,#a8b2ce);position:relative;-webkit-font-smoothing:antialiased}}
.art{{position:absolute;inset:0;background:url({A}designs/clear/landscape.jpg) center/cover;opacity:.3}}
/* header tools (HeaderTools: 48 px circles on one centre line at y 70, the divider, the clock) */
.kh{{position:absolute;right:var(--margin);top:46px;height:48px;display:flex;align-items:center;gap:2px;z-index:7}}
.kt{{width:48px;height:48px;border-radius:24px;position:relative;display:flex;align-items:center;justify-content:center}}
.kt svg{{width:48px;height:48px;stroke:var(--ink);fill:none;stroke-width:2.5;stroke-linecap:round;stroke-linejoin:round}}
.kt.seam{{background:var(--lift);box-shadow:0 0 0 2px #fff,0 0 26px 8px rgba(255,255,255,.75),0 5px 10px rgba(27,40,72,.18)}}
.kt.open{{background:var(--chosen)}}
.kt .dot{{position:absolute;right:8px;top:8px;width:12px;height:12px;border-radius:6px;background:var(--on);box-shadow:0 0 0 3px #fff}}
.kdiv{{width:2px;height:28px;background:var(--ink);opacity:.7;margin:0 18px 0 22px}}
.clock{{font-size:26px}}
/* Start */
.title{{position:absolute;left:var(--margin);top:132px}}
.title h1{{font-size:64px;font-weight:700;letter-spacing:-.01em}}
.title p{{font-size:26px;margin-top:10px}}
.cards{{position:absolute;left:var(--margin);top:318px;display:flex;gap:24px}}
.lc{{width:406px;height:550px;border-radius:26px;background:var(--chosen);position:relative}}
.lc.rim{{box-shadow:0 0 0 4px #fff,0 0 0 6px var(--ink)}}
.lc h3{{position:absolute;left:28px;top:26px;font-size:28px;font-weight:700}}
.lc .st{{position:absolute;left:28px;top:66px;font-size:21px}}
.lc .stage{{position:absolute;left:28px;top:105px;width:350px;height:198px;border-radius:14px;background:center/cover;overflow:hidden}}
.lc .stage.sq{{width:198px}}
.lc .bar{{position:absolute;left:14px;right:14px;bottom:12px;height:5px;border-radius:3px;background:rgba(255,255,255,.45)}}
.lc .bar i{{display:block;height:100%;width:40%;border-radius:3px;background:#fff}}
.lc .l1{{position:absolute;left:28px;top:322px;font-size:29px;font-weight:700}}
.lc .l2{{position:absolute;left:28px;top:364px;font-size:21px}}
.lc .row{{position:absolute;left:24px;right:24px;top:446px;height:76px;display:flex;gap:12px;align-items:center}}
.wb{{flex:1;height:76px;border-radius:24px;background:var(--calm);display:flex;align-items:center;padding:0 24px;font-size:23px;font-weight:700}}
.wb span{{margin-left:auto;font-weight:400}}
.kb{{width:64px;height:64px;border-radius:32px;background:var(--calm);display:flex;align-items:center;justify-content:center}}
.kb svg{{width:26px;height:26px;fill:var(--ink)}}
.mt{{flex:1;height:76px;border-radius:24px;background:var(--calm);padding:12px 18px;position:relative}}
.mt.on{{background:var(--primary)}}
.mt small{{display:block;font-size:18px}}.mt b{{display:block;font-size:22px;margin-top:4px}}
.mt::after{{content:"›";position:absolute;right:16px;top:24px;font-size:22px}}
.temp{{position:absolute;left:28px;top:322px;font-size:29px;font-weight:700}}
.scrim{{position:absolute;inset:0;background:var(--scrim);z-index:5}}
/* the list: Klar's sheet (sheet_top → sheet_bottom, panel radius), rows with the rim, controls with the Lichtsaum */
.kp{{position:absolute;right:var(--margin);top:110px;width:720px;padding:28px 24px 24px;border-radius:28px;z-index:6;
  background:linear-gradient(180deg,rgba(225,228,241,.86),rgba(198,205,225,.86));backdrop-filter:blur(36px) saturate(1.2);
  box-shadow:0 0 0 1px rgba(255,255,255,.6) inset,0 30px 80px rgba(27,40,72,.28)}}
.kp .hd{{display:flex;align-items:center;padding:0 10px 0 14px;margin-bottom:12px}}
.kp h2{{font-size:30px;font-weight:700}}.kp .new{{font-size:20px;margin-left:14px;opacity:.75}}
.kseg{{margin-left:auto;display:flex;gap:4px;padding:4px;border-radius:26px;background:var(--calm)}}
.kseg span{{height:44px;padding:0 20px;border-radius:22px;display:flex;align-items:center;font-size:20px;font-weight:500}}
.kseg span.on{{background:#fff;font-weight:700}}
.kp .lb{{font-size:20px;font-weight:700;margin:14px 16px 6px;opacity:.7}}
.kr{{display:flex;align-items:center;gap:20px;height:104px;padding:0 16px;border-radius:16px}}
.kr.rim{{background:#fff;box-shadow:0 0 0 2px var(--ink)}}
.kr .pic{{width:56px;height:84px;border-radius:8px;background:center/cover;flex:none}}
.kr .ib{{width:56px;height:56px;border-radius:28px;background:var(--calm);display:flex;align-items:center;justify-content:center;flex:none}}
.kr .ib svg{{width:28px;height:28px;stroke:var(--ink);fill:none;stroke-width:2;stroke-linecap:round;stroke-linejoin:round}}
.kr .tt{{flex:1;min-width:0}}.kr .tt b{{display:block;font-size:24px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}}
.kr .tt small{{display:block;font-size:20px;margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}}
.kr .ud{{width:12px;height:12px;border-radius:6px;background:var(--on);box-shadow:0 0 0 2px #fff;flex:none}}
.kr .go{{font-size:20px;font-weight:700;white-space:nowrap}}
.kp hr{{border:0;height:1px;background:#1b284833;margin:12px 14px 18px}}
.kp .ft{{display:flex;align-items:center}}
.kbtn{{height:56px;padding:0 26px;border-radius:28px;background:var(--calm);display:flex;align-items:center;gap:12px;font-size:22px;font-weight:500}}
.kbtn svg{{width:22px;height:22px;stroke:var(--ink);fill:none;stroke-width:2;stroke-linecap:round;stroke-linejoin:round}}
.kp .ft small{{margin-left:auto;margin-right:14px;font-size:18px;opacity:.7}}
"""

PREV = '<svg viewBox="0 0 24 24"><path d="M6 5h2.5v14H6zM9.5 12 19 5v14z"/></svg>'
NEXT = '<svg viewBox="0 0 24 24"><path d="M15.5 5H18v14h-2.5zM14.5 12 5 5v14z"/></svg>'


def k_tools(bell="dot", focus=None):
    def tool(svg, key, extra=""):
        cls = "kt" + (" seam" if focus == key else "") + (" open" if key == "bell" and bell.startswith("open") else "")
        return f'<div class="{cls}">{svg}{extra}</div>'
    dot = '<i class="dot"></i>' if bell in ("dot", "open-dot") else ""
    return (f'<div class="kh">{tool(T_SEARCH, "search")}{tool(T_GEAR, "settings")}{tool(T_PROFILE, "profile")}'
            f'{tool(T_BELL, "bell", dot)}<span class="kdiv"></span><span class="clock">20:14</span></div>')


def k_start(card_focus=True):
    rim = " rim" if card_focus else ""
    return f"""<div class="title"><h1>Guten Abend.</h1><p>Was möchtest du heute erleben?</p></div>
<div class="cards">
 <div class="lc{rim}"><h3>Ansehen</h3><div class="st">Weiterschauen</div>
  <div class="stage" style="background-image:url({A}designs/clear/aurora.jpg)"><div class="bar"><i style="width:58%"></i></div></div>
  <div class="l1">Nordlicht</div><div class="l2">S2 · F4 · Die lange Nacht</div>
  <div class="row"><div class="wb">Weiter ansehen<span>›</span></div></div></div>
 <div class="lc"><h3>Musik</h3><div class="st">Läuft · Wohnzimmer</div>
  <div class="stage sq" style="background-image:url({A}designs/clear/lake.jpg)"></div>
  <div class="l1">Stille Wasser</div><div class="l2">Lina Aurel</div>
  <div class="row" style="justify-content:center;gap:48px"><div class="kb">{PREV}</div><div class="kb">{PAUSE}</div><div class="kb">{NEXT}</div></div></div>
 <div class="lc"><h3>Spielen</h3><div class="st">Konsole bereit</div>
  <div class="stage" style="background-image:url({A}designs/clear/console.jpg);background-position:70% 50%"></div>
  <div class="l1">PlayStation 5</div><div class="l2">Zuletzt: Funkenflug</div>
  <div class="row"><div class="wb">Konsole öffnen<span>›</span></div></div></div>
 <div class="lc"><h3>Zuhause</h3><div class="st">Zuhause in Balance</div>
  <div class="stage" style="background-image:url({A}weather/night-partly-cloudy.jpg)"></div>
  <div class="temp">12°</div><div class="l2">Bergdorf · Leicht bewölkt</div>
  <div class="row"><div class="mt on"><small>Deckenlicht</small><b>75 %</b></div><div class="mt"><small>Jalousien</small><b>40 %</b></div></div></div>
</div>"""


def k_row(item, focus=False):
    img, title, kind, by, when, unread = item
    by_txt = "angefragt von dir" if by == "dir" else f"angefragt von {by}"
    ud = '<i class="ud"></i>' if unread else ""
    return (f'<div class="kr{" rim" if focus else ""}"><div class="pic" style="background-image:url({A}{img})"></div>'
            f'<div class="tt"><b>{title} ist verfügbar.</b><small>{kind} · {by_txt} · {when}</small></div>{ud}</div>')


def k_problem(p, focus=False):
    icon, title, line, action = p
    return (f'<div class="kr{" rim" if focus else ""}"><div class="ib">{icon}</div>'
            f'<div class="tt"><b>{title}</b><small>{line}</small></div><div class="go">{action}</div></div>')


def k_panel(items, problems, focus=0, filt="Meine", new=2):
    seg = "".join(f'<span class="{"on" if s == filt else ""}">{s}</span>' for s in ("Meine", "Alle"))
    rows, i = ['<div class="lb">Jetzt verfügbar</div>'], 0
    for it in items:
        rows.append(k_row(it, focus == i)); i += 1
    rows.append('<div class="lb">Dienste</div>')
    for p in problems:
        rows.append(k_problem(p, focus == i)); i += 1
    return (f'<div class="kp"><div class="hd"><h2>Benachrichtigungen</h2><span class="new">{new} neu</span><div class="kseg">{seg}</div></div>'
            f'{"".join(rows)}<hr><div class="ft"><div class="kbtn">{I_TRASH}Alle löschen</div>'
            f'<small>Störungen bleiben, bis der Dienst zurück ist</small></div></div>')


def k_page(name, body):
    html = f"""<!doctype html>
<html lang="de"><head><meta charset="utf-8"><title>Klar · {name}</title>
<style>{K_CSS}</style></head>
<body><div class="art"></div>
{body}
</body></html>
"""
    open(os.path.join(HERE, name + ".html"), "w").write(html)


# =====================================================================================================================
NAMES = {
    # name of the HTML/PNG here → the JPG in docs/design/benachrichtigungen/
    "benachrichtigungen_fokus_glocke": "b1-fokus-glocke",
    "benachrichtigungen_fokus_glocke_fokus": "b2-fokus-glocke-fokus",
    "benachrichtigungen_fokus_liste": "b3-fokus-liste",
    "benachrichtigungen_fokus_liste_alle": "b4-fokus-liste-alle",
    "benachrichtigungen_fokus_alle_loeschen": "b5-fokus-alle-loeschen",
    "benachrichtigungen_fokus_leer": "b6-fokus-leer",
    "benachrichtigungen_klar_glocke": "b7-klar-glocke",
    "benachrichtigungen_klar_glocke_fokus": "b8-klar-glocke-fokus",
    "benachrichtigungen_klar_liste": "b9-klar-liste",
    "benachrichtigungen_fokus_details": "b10-fokus-details",
}


def main():
    # Fokus
    f_home("benachrichtigungen_fokus_glocke")
    f_home("benachrichtigungen_fokus_glocke_fokus", tool_focus="bell", card_focus=False)
    f_home("benachrichtigungen_fokus_liste", bell="open-dot", card_focus=False,
           panel=f_panel(MINE, [P_HOME], focus=0))
    f_home("benachrichtigungen_fokus_liste_alle", bell="open-dot", card_focus=False,
           panel=f_panel(ALL, [P_HOME], focus=None, filt="Alle", seg_focus="Alle"))
    f_home("benachrichtigungen_fokus_alle_loeschen", bell="open-dot", card_focus=False,
           panel=f_panel(MINE, [P_HOME, P_SPOTIFY], focus=None, clear_focus=True))
    f_home("benachrichtigungen_fokus_leer", bell="open", card_focus=False,
           panel=f_panel([], [], focus=None, new=0, seg_focus="Meine"))
    f_details("benachrichtigungen_fokus_details")
    # Klar
    k_page("benachrichtigungen_klar_glocke", k_tools("dot") + k_start(True))
    k_page("benachrichtigungen_klar_glocke_fokus", k_tools("dot", focus="bell") + k_start(False))
    k_page("benachrichtigungen_klar_liste", k_tools("open-dot") + k_start(False) + '<div class="scrim"></div>'
           + k_panel(MINE, [P_SPOTIFY], focus=0))


if __name__ == "__main__":
    main()
