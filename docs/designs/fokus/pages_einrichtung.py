#!/usr/bin/env python3
"""Einrichtung (drafts, 2026-12-04): a rethought first-run wizard and a review of the phone page `/setup`.

TV frames (1920 × 1080) are drawn in the look the wizard really has: it is a subpage (`WizardScreen` on
`SubpageScreen`), shared by both skins, on the subpages' dark gradient (Klar's `dark_top` → `dark_bottom`) with glass
cards — Klar is the default design, so a first start always shows this look. One frame shows the same step in Fokus's
look (its near-black field, flat controls, the path „Home · Einrichtung“). The phone frames (390 × 844, rendered at 2×)
show `/setup` as WebSetup.kt builds it today (its STYLE reproduced) and the proposed page.

Only the repo's own pictures and made-up names and addresses (192.168.1.x, example.com). Run:
  python3 -I pages_einrichtung.py && ./render.sh einrichtung_e01_willkommen …   (TV)
  SIZE=390,844 SCALE=2 ./render.sh einrichtung_h1_handy_heute …                 (phone; see README in docs/design/einrichtung)
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702,F403
from pages_zuhause_system import qr  # noqa: E402

# ---- the wizard's steps, in the proposed order ------------------------------------------------------------------
# key, label on the rail, required
STEPS = [
    ("welcome", "Willkommen", False),
    ("box", "Box-Freigabe", False),
    ("remote", "Fernbedienung", False),
    ("tv", "Fernseher", False),
    ("sources", "Quellen", False),
    ("tunnel", "Fernzugang", False),
    ("library", "Mediathek", True),
    ("spotify", "Spotify", False),
    ("home", "Zuhause", False),
    ("done", "Fertig", False),
]
KEYS = [k for k, _, _ in STEPS]


def ic(d, sw=1.8):
    return f'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round">{d}</svg>'


I_CHECK = ic('<path d="M5 12.5 10 17l9-10"/>', 2.6)
I_DASH = ic('<path d="M7 12h10"/>', 2.4)
I_ARROW = ic('<path d="M5 12h14M13 6l6 6-6 6"/>', 2.2)
I_BACK = ic('<path d="M15 5l-7 7 7 7"/>', 2.2)
I_TV = ic('<rect x="3" y="5" width="18" height="12" rx="2"/><path d="M8 21h8"/>')
I_PHONE = ic('<rect x="7" y="2.5" width="10" height="19" rx="2.5"/><path d="M11 18.5h2"/>')
I_SERVER = ic('<rect x="4" y="4" width="16" height="7" rx="1.5"/><rect x="4" y="13" width="16" height="7" rx="1.5"/><path d="M8 7.5h.01M8 16.5h.01"/>', 2)
I_TUNNEL = ic('<path d="M3 19a9 9 0 0 1 18 0"/><path d="M7 19a5 5 0 0 1 10 0"/><path d="M12 4v3"/>')
I_HDMI = ic('<path d="M4 9h16v4l-2 3H6l-2-3z"/><path d="M8 12h8"/>')
I_PAD = ic('<path d="M7 7h10a5 5 0 0 1 4.8 6.3l-1 3.6a2.4 2.4 0 0 1-4 1L15 16H9l-1.8 1.9a2.4 2.4 0 0 1-4-1l-1-3.6A5 5 0 0 1 7 7z"/><path d="M7.5 10.5v3M6 12h3"/>')
I_PLAYER = ic('<circle cx="12" cy="12" r="8.5"/><circle cx="12" cy="12" r="2"/>')
I_PLUS = ic('<path d="M12 5v14M5 12h14"/>', 2.2)
I_KEY = ic('<circle cx="8" cy="15" r="4"/><path d="M11 12l8-8M16 7l3 3"/>')
I_GLOBE = ic('<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"/>')
I_HOME = ic('<path d="M4 11l8-7 8 7v9H4z"/><path d="M10 20v-5h4v5"/>')
I_MUSIC = ic('<path d="M9 18V6l11-2v12"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="17.5" cy="16" r="2.5"/>')
I_FILM = ic('<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4"/>')
I_LOCK = ic('<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>')
I_LANG = ic('<path d="M4 6h9M8.5 4v2M6 6c0 4 3 7 6 8M11 6c-.5 3.5-3 6.5-6 8"/><path d="M13 20l4-9 4 9M14.5 17h5"/>')
I_SHIELD = ic('<path d="M12 3l8 3v6c0 4.5-3.5 8-8 9-4.5-1-8-4.5-8-9V6z"/><path d="M8.5 12l2.5 2.5 4.5-5"/>')
I_REMOTE = ic('<rect x="7" y="2.5" width="10" height="19" rx="5"/><circle cx="12" cy="8" r="2.2"/><path d="M10 14h.01M14 14h.01M10 17h.01M14 17h.01"/>')

# The look of a subpage: the dark gradient with glass (Klar, the default) and the same in Fokus.
STYLE = """
html,body{font-family:Roboto,"Helvetica Neue",Arial,sans-serif}
body.klar{background:linear-gradient(135deg,#101d39 0%,#1d2c4b 48%,#344764 100%)}
body.klar::before{content:"";position:absolute;inset:0;background:radial-gradient(900px 600px at 78% 40%,rgba(160,190,255,.10),transparent 70%),radial-gradient(700px 500px at 10% 95%,rgba(120,150,220,.08),transparent 70%)}
body.fokus{background:#0b0c0e}
body.fokus::before{content:"";position:absolute;inset:0;background:radial-gradient(1500px 1100px at 35% 40%,#16171b,#0b0c0e 55%,#050506)}
:root{--dimtext:#c6cee4;--faint:rgba(198,206,228,.55);--accent:#f5c46b;--ok:#7fd8a3;--m:112px}
body.fokus{--dimtext:#c4c8cf;--faint:#6b707a;--m:96px}
.ico svg{width:100%;height:100%}

/* glass: a 9 % white tint, a rim light at the top; the focus: brighter, a crisp white rim, the soft glow */
.glass{background:linear-gradient(180deg,rgba(255,255,255,.12),rgba(255,255,255,.07));border-radius:28px;box-shadow:inset 0 1px 0 rgba(255,255,255,.22),inset 0 0 0 1px rgba(255,255,255,.08),0 30px 70px rgba(5,10,25,.35)}
body.fokus .glass{background:rgba(255,255,255,.055);box-shadow:none;border-radius:14px}
.f{background:rgba(255,255,255,.24)!important;box-shadow:0 0 0 2px #fff,0 0 34px rgba(220,232,255,.55),0 14px 30px rgba(5,10,25,.4)!important;transform:scale(1.035)}
body.fokus .f{background:#f2f3f5!important;color:#0b0c0e!important;box-shadow:none!important;transform:none}
body.fokus .f .sub,body.fokus .f .val,body.fokus .f .ico{color:#0b0c0e!important}

/* the rail: every step named, done ✓, skipped –, the current one in the accent */
.rail{position:absolute;left:var(--m);right:var(--m);top:54px;display:flex;align-items:flex-start;z-index:3}
.rail .st{flex:1;display:flex;flex-direction:column;align-items:center;position:relative;font-size:18px;color:var(--faint);text-align:center}
.rail .st::before{content:"";position:absolute;top:15px;left:-50%;right:50%;height:2px;background:rgba(255,255,255,.14);z-index:-1}
.rail .st:first-child::before{display:none}
.rail .st.done::before,.rail .st.cur::before,.rail .st.skip::before,.rail .st.nn::before{background:rgba(255,255,255,.5)}
.rail .dot{width:32px;height:32px;border-radius:16px;border:2px solid rgba(255,255,255,.22);display:flex;align-items:center;justify-content:center;font-size:15px;font-weight:500;margin-bottom:10px;background:#1a2643}
body.fokus .rail .dot{background:#0d0e11}body.fokus .rail .done .dot{background:#f2f3f5;border-color:#f2f3f5;color:#0b0c0e}
.rail .dot svg{width:18px;height:18px}
.rail .done{color:#e9edf7}.rail .done .dot{background:#e9edf7;border-color:#e9edf7;color:#16213d}
.rail .cur{color:#fff;font-weight:500}.rail .cur .dot{border-color:var(--accent);color:var(--accent);box-shadow:0 0 0 5px rgba(245,196,107,.18)}
.rail .skip .dot,.rail .nn .dot{border-style:dashed;border-color:rgba(255,255,255,.45);color:rgba(255,255,255,.7)}
.rail .req{display:block;font-size:14px;color:var(--accent);margin-top:2px}
.rail small{display:block;font-size:14px;margin-top:2px;color:var(--faint)}

/* left: the step in words; right: the step's panel */
.left{position:absolute;left:var(--m);top:220px;width:760px}
.kick{font-size:22px;color:var(--faint);margin-bottom:16px;display:flex;align-items:center;gap:12px}
.kick b{font-weight:500;color:var(--dimtext)}
.tag{font-size:17px;padding:4px 12px;border-radius:14px;background:rgba(255,255,255,.12);color:var(--dimtext)}
.tag.req{background:rgba(245,196,107,.18);color:var(--accent)}
.left h1{font-size:62px;font-weight:700;letter-spacing:-.015em;line-height:1.08;margin-bottom:22px}
.left p{font-size:25px;line-height:38px;color:var(--dimtext);font-weight:300}
.left p + p{margin-top:16px}
.nums{margin-top:30px;list-style:none;counter-reset:s}
.nums li{counter-increment:s;display:flex;gap:18px;font-size:23px;line-height:33px;margin-bottom:14px;color:#e2e7f3}
.nums li::before{content:counter(s);width:34px;height:34px;flex:none;border-radius:17px;background:rgba(255,255,255,.12);display:flex;align-items:center;justify-content:center;font-size:18px;color:var(--dimtext)}
.panel{position:absolute;left:960px;right:var(--m);top:220px;padding:44px 48px}
.panel h3{font-size:22px;color:var(--faint);font-weight:500;margin-bottom:20px}
.status{display:flex;align-items:center;gap:16px;font-size:26px;font-weight:500}
.status .spin{width:28px;height:28px;border-radius:14px;border:3px solid rgba(255,255,255,.2);border-top-color:#fff}
.status .okc{width:40px;height:40px;border-radius:20px;background:var(--ok);color:#0f2a1c;display:flex;align-items:center;justify-content:center}
.status .okc svg{width:24px;height:24px}
.hint{font-size:21px;line-height:31px;color:var(--faint);margin-top:12px}

/* buttons: glass pills; the bar at the bottom: Zurück left, Überspringen and Weiter right */
.btn2{height:64px;padding:0 32px;border-radius:32px;display:inline-flex;align-items:center;gap:14px;font-size:24px;font-weight:500;background:rgba(255,255,255,.11);box-shadow:inset 0 1px 0 rgba(255,255,255,.2)}
body.fokus .btn2{background:rgba(255,255,255,.08);box-shadow:none;height:60px}
.btn2 .ico{width:24px;height:24px;display:inline-block}
.btn2.off{opacity:.32}
.bar{position:absolute;left:var(--m);right:var(--m);bottom:64px;display:flex;align-items:center;gap:18px;z-index:3}
.bar .sp{flex:1}
.bar .why{font-size:20px;color:var(--faint);margin-right:8px}
.acts{display:flex;gap:16px;margin-top:38px;flex-wrap:wrap}

/* rows (choices, lists) */
.opt{display:flex;align-items:center;gap:22px;min-height:88px;padding:16px 26px;border-radius:18px;background:rgba(255,255,255,.07);margin-bottom:14px}
body.fokus .opt{border-radius:12px}
.opt .ico{width:36px;height:36px;color:var(--dimtext);flex:none}
.opt .tt{flex:1;min-width:0}.opt .tt b{display:block;font-size:25px;font-weight:500}
.opt .sub{display:block;font-size:19px;color:var(--faint);margin-top:4px}
.opt .val{font-size:21px;color:var(--dimtext);white-space:nowrap}
.opt .val.ok{color:var(--ok)}
.opt .val.acc{color:var(--accent)}
.opt.dim{opacity:.5}
.chev{width:22px;height:22px;color:var(--faint)}
.toast{position:absolute;left:var(--m);bottom:160px;padding:16px 26px;border-radius:18px;background:rgba(10,16,32,.82);box-shadow:inset 0 0 0 1px rgba(255,255,255,.12);font-size:21px;color:var(--dimtext);z-index:4;display:flex;gap:14px;align-items:center}
.toast b{color:#fff;font-weight:500}
.code{font-size:104px;font-weight:300;letter-spacing:.16em;line-height:1;margin:6px 0 4px}
.qrbox{display:flex;gap:40px;align-items:center}.qrbox svg{flex:none}
.qrbox .url{font-size:20px;color:var(--dimtext);margin-top:14px;word-break:break-all}
.pinline{font-size:21px;color:var(--faint);margin-top:24px}.pinline b{font-size:40px;color:#fff;letter-spacing:.2em;font-weight:400;margin-left:10px}
.checks{margin-top:8px}
.ck{display:flex;align-items:center;gap:18px;font-size:23px;padding:12px 0;color:var(--dimtext)}
.ck i{width:34px;height:34px;border-radius:17px;flex:none;display:flex;align-items:center;justify-content:center;border:2px solid rgba(255,255,255,.25);font-style:normal;font-size:16px}
.ck i svg{width:18px;height:18px}
.ck.done{color:#fff}.ck.done i{background:var(--ok);border-color:var(--ok);color:#0f2a1c}
.ck.cur{color:#fff;font-weight:500}.ck.cur i{border-color:var(--accent);color:var(--accent)}
.ck small{margin-left:auto;font-size:19px;color:var(--faint);font-weight:400}
.sep{height:1px;background:rgba(255,255,255,.12);margin:26px 0}
"""


def rail(cur, done=(), skip=(), nn=()):
    out = []
    for i, (k, label, req) in enumerate(STEPS):
        cls, mark = "", str(i + 1)
        if k in done:
            cls, mark = "done", I_CHECK
        elif k in skip:
            cls, mark = "skip", I_DASH
        elif k in nn:
            cls, mark = "nn", I_DASH
        if k == cur:
            cls, mark = "cur", str(i + 1)
        extra = '<span class="req">nötig</span>' if req and k not in done else ""
        extra += "<small>übersprungen</small>" if k in skip and k != cur else ""
        extra += "<small>nicht nötig</small>" if k in nn and k != cur else ""
        out.append(f'<div class="st {cls}"><div class="dot">{mark}</div>{label}{extra}</div>')
    return '<div class="rail">' + "".join(out) + "</div>"


def btn(label, focus=False, icon="", off=False, after=False):
    i = f'<span class="ico">{icon}</span>' if icon else ""
    cls = "btn2" + (" f" if focus else "") + (" off" if off else "")
    return f'<div class="{cls}">{"" if after else i}{label}{i if after else ""}</div>'


def bar(back=True, skip=True, next_on=False, focus=None, why="", next_label="Weiter"):
    """The bottom bar: „‹ Zurück“ (Back does the same), „Überspringen“ while the step is open and optional, „Weiter ›“
    once it is done (dimmed while it is not)."""
    b = btn("Zurück", focus == "back", I_BACK) if back else ""
    w = f'<span class="why">{why}</span>' if why else ""
    s = btn("Überspringen", focus == "skip") if skip else ""
    n = btn(next_label, focus == "next", I_ARROW, off=not next_on, after=True)
    return f'<div class="bar">{b}<div class="sp"></div>{w}{s}{n}</div>'


def opt(icon, title, sub="", val="", focus=False, cls="", vcls="", chev=False):
    s = f'<span class="sub">{sub}</span>' if sub else ""
    v = f'<span class="val {vcls}">{val}</span>' if val else ""
    c = f'<span class="chev">{ic("<path d=\'M9 5l7 7-7 7\'/>", 2.2)}</span>' if chev else ""
    i = f'<span class="ico">{icon}</span>' if icon else ""
    return f'<div class="opt{" f" if focus else ""} {cls}">{i}<div class="tt"><b>{title}</b>{s}</div>{v}{c}</div>'


def ck(state, text, note=""):
    mark = I_CHECK if state == "done" else ""
    n = f"<small>{note}</small>" if note else ""
    return f'<div class="ck {state}"><i>{mark}</i>{text}{n}</div>'


def left(n, title, text, req=False, extra="", kind=None):
    tag = '<span class="tag req">nötig</span>' if req else f'<span class="tag">{kind or "optional"}</span>'
    if kind == "":
        tag = ""
    return f'<div class="left"><div class="kick"><b>Schritt {n} von {len(STEPS)}</b>{tag}</div><h1>{title}</h1>{text}{extra}</div>'


def wpage(name, body, style="", look="klar"):
    """A wizard frame: no header tools (a subpage); in Fokus the path names it and leads back."""
    head = ""
    if look == "fokus":
        head = '<div class="header" style="top:24px">' + path("Home", "Einrichtung") + "</div>"
    html = f"""<!doctype html>
<html lang="de"><head><meta charset="utf-8"><title>Einrichtung · {name}</title>
<link rel="stylesheet" href="fokus.css">
<style>{STYLE}{style}</style></head>
<body class="{look}">{head}
{body}
</body></html>
"""
    open(os.path.join(HERE, "einrichtung_" + name + ".html"), "w").write(html)


def remote_svg(hot="home", rings=True, w=230):
    """A plain remote (no brand): the hot key glows in the accent with rings while Navi listens."""
    keys = {"home": (115, 300), "back": (70, 300), "menu": (160, 300)}
    hx, hy = keys.get(hot, keys["home"])
    ring = "".join(f'<circle cx="{hx}" cy="{hy}" r="{r}" fill="none" stroke="#f5c46b" stroke-opacity="{o}" stroke-width="3"/>'
                   for r, o in ((34, .55), (52, .3), (72, .14))) if rings else ""
    small = "".join(f'<circle cx="{x}" cy="{y}" r="13" fill="rgba(255,255,255,.16)"/>' for x, y in
                    ((70, 300), (160, 300), (70, 380), (115, 380), (160, 380), (70, 430), (115, 430), (160, 430)) if (x, y) != (hx, hy))
    return f"""<svg width="{w}" height="{w * 2.35:.0f}" viewBox="0 0 230 540">
<rect x="20" y="10" width="190" height="520" rx="64" fill="rgba(255,255,255,.08)" stroke="rgba(255,255,255,.28)" stroke-width="2"/>
<circle cx="115" cy="62" r="9" fill="rgba(255,255,255,.3)"/>
<circle cx="115" cy="175" r="68" fill="rgba(255,255,255,.1)" stroke="rgba(255,255,255,.25)" stroke-width="2"/>
<circle cx="115" cy="175" r="30" fill="rgba(255,255,255,.18)"/>
{small}
<circle cx="{hx}" cy="{hy}" r="18" fill="#f5c46b"/>
<path d="M{hx - 8} {hy + 1}l8-7 8 7v8h-16z" fill="#1a2643"/>
{ring}
<rect x="85" y="480" width="60" height="10" rx="5" fill="rgba(255,255,255,.14)"/>
</svg>"""


# ---- the frames -------------------------------------------------------------------------------------------------
def e01_willkommen():
    text = ('<p>In ein paar Minuten ist Navi eingerichtet. Nur die Mediathek ist nötig; alles andere kannst du '
            'überspringen und später unter Einstellungen nachholen.</p>')
    langs = f"""<div class="kick" style="margin-top:44px"><b>Sprache</b></div>
<div class="acts" style="margin-top:0">{btn("Deutsch", icon=I_CHECK)}{btn("English")}{btn("Automatisch")}</div>
<div class="acts">{btn("Los geht's", True, I_ARROW, after=True)}</div>"""
    rows = "".join(
        f'<div class="ck"><i>{n}</i>{label}<small>{note}</small></div>' for n, label, note in [
            (2, "Box-Freigabe", "einmal „Zulassen“"), (3, "Fernbedienung", "Taste wählen"), (4, "Fernseher", "koppeln"),
            (5, "Quellen", "Konsolen, Player"), (6, "Fernzugang", "nur wenn nötig"), (7, "Mediathek (Jellyfin)", "nötig"),
            (8, "Spotify", "am Handy"), (9, "Zuhause (Home Assistant)", "am Handy")])
    panel = f'<div class="panel glass"><h3>Das richten wir ein · etwa 5 Minuten</h3><div class="checks">{rows}</div></div>'
    body = rail("welcome") + f'<div class="left"><h1 style="font-size:76px;margin-top:6px">Willkommen bei Navi</h1>{text}{langs}</div>' + panel
    wpage("e01_willkommen", body)


def e02_box():
    text = ('<p>Damit Navi die Taste der Fernbedienung übernehmen und den Fernseher per HDMI-CEC auf die Box holen kann, '
            'braucht es einmal Rechte auf dieser Box. Sie bleiben im Heimnetz.</p>')
    extra = f'<ol class="nums"><li>„Freigeben“ wählen.</li><li>Android fragt „USB-Debugging zulassen?“</li><li>„Immer zulassen“ anhaken, dann „Zulassen“.</li></ol><div class="acts">{btn("Freigeben", True, I_SHIELD)}</div>'
    dlg = """<div style="margin-top:30px;border-radius:14px;background:#202124;padding:30px 34px;box-shadow:0 20px 50px rgba(0,0,0,.45)">
<div style="font-size:26px;font-weight:500;margin-bottom:12px">USB-Debugging zulassen?</div>
<div style="font-size:19px;color:#bdc1c6;line-height:28px">Fingerabdruck des RSA-Schlüssels des Computers:<br><span style="font-family:monospace;font-size:16px">3A:9C:…:E1:07</span></div>
<div style="display:flex;align-items:center;gap:14px;margin-top:20px;font-size:20px"><span style="width:24px;height:24px;border-radius:4px;background:#8ab4f8;display:flex;align-items:center;justify-content:center;color:#202124">✓</span>Von diesem Computer immer zulassen</div>
<div style="display:flex;justify-content:flex-end;gap:34px;margin-top:22px;font-size:20px;font-weight:500;color:#8ab4f8"><span>ABBRECHEN</span><span style="background:rgba(138,180,248,.2);padding:6px 14px;border-radius:6px">ZULASSEN</span></div></div>"""
    panel = (f'<div class="panel glass"><h3>So sieht die Frage aus</h3>{dlg}'
             '<p class="hint" style="margin-top:26px">„Computer“ ist hier Navi selbst (127.0.0.1). Nur auf Boxen, auf denen Navi nicht '
             'der Startbildschirm sein darf; sonst entfällt der Schritt.</p></div>')
    body = rail("box", done={"welcome"}) + left(2, "Box-Freigabe", text, extra=extra, kind="nur auf dieser Box") + panel + bar()
    wpage("e02_box_freigabe", body)


def e03_taste():
    text = '<p>Welche Taste soll Navi öffnen? Das ist nicht auf jeder Fernbedienung dieselbe.</p>'
    extra = f"""<div class="acts">{btn("Menü-Taste nehmen", icon=I_HOME)}{btn("Navi als Startbildschirm", off=True)}</div>
<p class="hint" style="margin-top:18px;font-size:20px">„Navi als Startbildschirm“ nur, wo die Box es erlaubt (hier nicht).</p>"""
    panel = f"""<div class="panel glass" style="display:flex;gap:56px;align-items:center;min-height:620px">
<div style="flex:none">{remote_svg()}</div>
<div><div class="status" style="font-size:40px;font-weight:700;line-height:1.15">Drücke die Taste, die Navi öffnen soll</div>
<p class="hint" style="font-size:23px;line-height:34px;margin-top:20px">Einmal kurz drücken. Meist die Home- oder Menü-Taste; auch eine freie Taste geht.</p>
<div class="status" style="margin-top:34px;font-size:22px;font-weight:400;color:var(--dimtext)"><span class="spin"></span>Navi hört zu · noch 25 s</div></div></div>"""
    body = (rail("remote", done={"welcome", "box"}) + left(3, "Fernbedienung", text, extra=extra) + panel
            + bar(focus="skip"))
    wpage("e03_fernbedienung_taste", body)


def e04_erkannt():
    text = '<p>Erkannt. Jetzt bestimmst du, was ein kurzer, ein langer und ein doppelter Druck tun.</p>'
    key = """<div style="display:flex;align-items:center;gap:22px;margin-bottom:30px">
<div style="width:84px;height:84px;border-radius:42px;background:#f5c46b;display:flex;align-items:center;justify-content:center;color:#1a2643"><span class="ico" style="width:40px;height:40px;display:block">""" + I_HOME + """</span></div>
<div><div style="font-size:34px;font-weight:700">Menü-Taste</div><div class="hint" style="margin-top:4px">KEYCODE_HOME · kommt sonst nie bei einer App an</div></div></div>"""
    choose = """<div style="display:flex;align-items:center;gap:10px"><span style="opacity:.6">‹</span><b style="font-weight:500">Live-TV</b><span style="opacity:.6">›</span></div>"""
    rows = (opt("", "Kurz drücken", "Startseite, von überall", "Navi öffnen", vcls="")
            + opt("", "Lang drücken", "länger als 0,6 s", choose, focus=True)
            + opt("", "Zweimal drücken", "innert 0,3 s", "Systemmenü der Box"))
    more = '<p class="hint" style="margin-top:18px">Zur Wahl: Navi öffnen · Live-TV · Ansehen · Musik · Zuhause · Systemmenü · Nichts</p>'
    panel = f'<div class="panel glass">{key}{rows}{more}</div>'
    extra = f'<div class="acts">{btn("Andere Taste")}</div>'
    body = (rail("remote", done={"welcome", "box"}) + left(3, "Fernbedienung", text, extra=extra) + panel
            + bar(skip=True, next_on=True, next_label="Testen"))
    wpage("e04_fernbedienung_erkannt", body)


def e05_test():
    text = '<p>Probier es aus. Navi zeigt nur an, was passieren würde; es öffnet während des Tests nichts.</p>'
    panel = f"""<div class="panel glass" style="display:flex;gap:56px;align-items:center;min-height:560px">
<div style="flex:none">{remote_svg(w=190)}</div>
<div style="flex:1"><h3>Probedruck</h3><div class="checks">
{ck("done", "Kurz · Navi öffnen", "erkannt")}{ck("done", "Lang · Live-TV", "erkannt")}{ck("cur", "Zweimal · Systemmenü", "jetzt zweimal drücken")}</div>
<div class="sep"></div><p class="hint" style="margin-top:0">Klappt etwas nicht? „Zurück“ ändert die Belegung; mehr Tasten unter Einstellungen → Allgemein → Fernbedienung.</p></div></div>"""
    body = (rail("remote", done={"welcome", "box"}) + left(3, "Taste testen", text) + panel
            + bar(next_on=True, focus="next"))
    wpage("e05_fernbedienung_test", body)


def e06_fernseher():
    text = '<p>Navi schaltet damit den Fernseher ein, wählt den Eingang der Box und steuert die Lautstärke, lokal und ohne Cloud.</p>'
    rows = (opt(I_TV, "Wohnzimmer-TV", "Samsung · 192.168.1.40 · im Netz gefunden", "Koppeln", focus=True, chev=True)
            + opt(I_TV, "Schlafzimmer", "Samsung · 192.168.1.41 · im Netz gefunden", chev=True)
            + opt(I_HDMI, "Anderer Fernseher", "nur HDMI-CEC: einschalten und auf die Box holen", chev=True)
            + opt(I_PHONE, "Nicht dabei?", "Adresse am Handy eingeben", chev=True))
    panel = f'<div class="panel glass"><h3>Welcher Fernseher steht hier?</h3>{rows}</div>'
    body = rail("tv", done={"welcome", "box", "remote"}) + left(4, "Fernseher", text) + panel + bar()
    wpage("e06_fernseher_waehlen", body)


def e07_koppeln():
    text = '<p>Navi schaltet damit den Fernseher ein, wählt den Eingang der Box und steuert die Lautstärke, lokal und ohne Cloud.</p>'
    tvmock = """<div style="position:relative;height:250px;border-radius:12px;background:linear-gradient(135deg,#1d2a44,#0c1222);box-shadow:inset 0 0 0 6px #05070c;margin-bottom:30px;overflow:hidden">
<div style="position:absolute;right:28px;bottom:26px;width:330px;padding:18px 20px;border-radius:8px;background:rgba(240,242,246,.95);color:#1a1d24">
<div style="font-size:18px;font-weight:700">Navi möchte sich verbinden</div><div style="font-size:15px;margin-top:6px;color:#4a4f5a">Gerät zulassen?</div>
<div style="display:flex;gap:10px;margin-top:14px;font-size:15px"><span style="padding:6px 16px;border-radius:5px;background:#2e5fd8;color:#fff">Zulassen</span><span style="padding:6px 16px;border-radius:5px;background:#d9dce3">Ablehnen</span></div></div>
<div style="position:absolute;left:24px;top:20px;font-size:17px;color:rgba(255,255,255,.5)">Am Fernseher</div></div>"""
    panel = f"""<div class="panel glass">{tvmock}
<div class="checks">{ck("done", "Eingänge (IP Control)", "zugelassen")}{ck("cur", "Tasten und Lautstärke", "jetzt „Zulassen“ wählen")}</div>
<p class="hint">Mit der Samsung-Fernbedienung. Navi wartet 30 Sekunden auf die zweite Frage.</p></div>"""
    body = rail("tv", done={"welcome", "box", "remote"}) + left(4, "Wohnzimmer-TV koppeln", text) + panel + bar(focus="skip")
    wpage("e07_fernseher_koppeln", body)


def e08_quellen():
    text = ('<p>Konsolen und Abspielgeräte am Fernseher. Wähle eine und schalte am Fernseher auf sie: Navi erkennt den '
            'Eingang und schaltet zurück.</p>')
    rows = (opt(I_TV, "Diese Box", "Navi", "HDMI 4", vcls="ok", cls="dim")
            + opt(I_PAD, "PlayStation 5", "Konsole", "HDMI 3 ✓", vcls="ok")
            + opt(I_PAD, "Nintendo Switch", "Konsole · schalte jetzt am Fernseher darauf", '<span class="status" style="font-size:21px;font-weight:400;gap:10px"><span class="spin" style="width:22px;height:22px"></span>wartet</span>', focus=True)
            + opt(I_PLAYER, "Blu-ray-Player", "Abspielgerät · ausgeblendet", "–")
            + opt(I_PLUS, "Neue Quelle", "Konsole, Abspielgerät, Kamera, Laptop …", chev=True))
    panel = f'<div class="panel glass"><h3>Externe Quellen · Eingänge</h3>{rows}<p class="hint">Mit der Fernbedienung des Fernsehers über „Quelle“. OK auf einer Zeile: Eingang erkennen, Kategorie, ausblenden.</p></div>'
    body = rail("sources", done={"welcome", "box", "remote", "tv"}) + left(5, "Quellen", text) + panel + bar()
    wpage("e08_quellen", body)


def e09_fernzugang_qr():
    text = ('<p>Im Heimnetz hat Navi keinen Jellyfin-Server gefunden. Steht er in einem anderen Zuhause, verbindet Navi '
            'über Tailscale, ohne eigene App.</p><p>Im eigenen Heimnetz brauchst du das nicht: dann überspringen und '
            'die Adresse bei der Mediathek eingeben.</p>')
    extra = f'<div class="acts">{btn("Schlüssel am Handy", icon=I_KEY)}</div>'
    panel = f"""<div class="panel glass"><h3>Bei Tailscale anmelden</h3><div class="qrbox">{qr(29, 300, 11)}
<div><div class="status" style="font-size:28px">Mit dem Handy scannen</div><p class="hint">Bei Tailscale anmelden und das Gerät „navi-wohnzimmer“ hinzufügen. Danach verbindet sich der Fernseher von selbst.</p>
<div class="url">login.tailscale.com/a/7f3c…</div></div></div>
<div class="sep"></div><div class="status" style="font-size:22px;font-weight:400;color:var(--dimtext)"><span class="spin"></span>Wartet auf die Anmeldung …</div></div>"""
    body = (rail("tunnel", done={"welcome", "box", "remote", "tv"}, skip={"sources"}) + left(6, "Fernzugang", text, extra=extra, kind="nur wenn nötig")
            + panel + bar(focus="skip"))
    wpage("e09_fernzugang_qr", body)


def e10_fernzugang_ok():
    text = ('<p>Der Fernseher ist im Tailnet. Navi schickt nur die Verbindungen zur Mediathek durch den Tunnel; '
            'alles andere geht direkt.</p>')
    panel = f"""<div class="panel glass"><div class="status"><span class="okc">{I_CHECK}</span>Verbunden</div>
<p class="hint">3 Geräte im Tailnet online</p><div class="sep"></div>
{opt(I_SERVER, "media.example.com", "Jellyfin · über Tailscale erreichbar", "gefunden", vcls="ok")}
<p class="hint">Bei der Mediathek gleich als Server vorgeschlagen.</p></div>"""
    body = (rail("tunnel", done={"welcome", "box", "remote", "tv"}, skip={"sources"}) + left(6, "Fernzugang", text, kind="nur wenn nötig")
            + panel + bar(skip=False, next_on=True, focus="next"))
    wpage("e10_fernzugang_verbunden", body)


def e11_mediathek_server():
    text = '<p>Navis Filme und Serien kommen von deinem Jellyfin-Server. Wähle ihn; angemeldet wird gleich danach.</p>'
    rows = (opt(I_SERVER, "Mediathek", "Jellyfin 10.11 · 192.168.1.20:8096 · im Heimnetz gefunden", "Verbinden", focus=True, chev=True)
            + opt(I_TUNNEL, "Über Fernzugang", "einen Server im Tailnet wählen (richtet Tailscale ein)", chev=True)
            + opt(I_PHONE, "Andere Adresse", "am Handy eingeben, z. B. https://jellyfin.example.com", chev=True))
    panel = f'<div class="panel glass"><h3>Welcher Server?</h3>{rows}</div>'
    body = (rail("library", done={"welcome", "box", "remote", "tv"}, skip={"sources"}, nn={"tunnel"}) + left(7, "Mediathek", text, req=True)
            + panel + bar(skip=False, why="Ohne Mediathek geht es nicht weiter"))
    wpage("e11_mediathek_server", body)


def e12_quick_connect(look="klar", name="e12_mediathek_quick_connect"):
    text = '<p>Melde dich mit Quick Connect an: ohne Passwort, mit dem Gerät, auf dem du Jellyfin schon nutzt.</p>'
    extra = '<ol class="nums"><li>Jellyfin am Handy oder Computer öffnen.</li><li>Profil → Quick Connect.</li><li>Den Code eingeben und „Autorisieren“.</li></ol>'
    extra += f'<div class="acts">{btn("Stattdessen mit Passwort am Handy", True, I_PHONE)}</div>'
    panel = f"""<div class="panel glass" style="text-align:center;padding:56px 48px"><h3>Quick-Connect-Code</h3>
<div class="code">482 913</div><p class="hint">gilt noch 4:12 · Server: Mediathek (192.168.1.20)</p>
<div class="sep"></div><div class="status" style="justify-content:center;font-size:22px;font-weight:400;color:var(--dimtext)"><span class="spin"></span>Warte auf Bestätigung …</div>
<p class="hint" style="font-size:19px">Navi geht weiter, sobald der Code bestätigt ist.</p></div>"""
    body = (rail("library", done={"welcome", "box", "remote", "tv"}, skip={"sources"}, nn={"tunnel"}) + left(7, "Bei Jellyfin anmelden", text, req=True, extra=extra)
            + panel + bar(skip=False, why="Ohne Mediathek geht es nicht weiter"))
    if look == "fokus":
        body = body.replace('<div class="rail">', '<div class="rail" style="top:120px">').replace('top:220px', 'top:270px')
    wpage(name, body, look=look, style=".left{top:220px}" if look == "klar" else ".left,.panel{top:280px}")


def e13_mediathek_ok():
    text = '<p>Weitere Konten der Mediathek werden Profile; die wählst du später oben rechts unter „Profil“.</p>'
    panel = f"""<div class="panel glass"><div class="status"><span class="okc">{I_CHECK}</span>Verbunden als Anna</div>
<p class="hint">Mediathek · Jellyfin 10.11 · 192.168.1.20</p><div class="sep"></div>
{opt(I_FILM, "Filme", "412 Titel")}{opt(I_FILM, "Serien", "58 Serien · 1 240 Folgen")}
{opt(PROFILE.replace('<svg', '<svg fill="none" stroke="currentColor" stroke-width="1.8"'), "Profile", "3 Konten gefunden: Anna, Ben, Kinder", "später wählen")}</div>"""
    body = (rail("library", done={"welcome", "box", "remote", "tv"}, skip={"sources"}, nn={"tunnel"}) + left(7, "Mediathek verbunden", text, req=True)
            + panel + bar(skip=False, next_on=True, focus="next"))
    wpage("e13_mediathek_verbunden", body)


def e14_spotify():
    text = ('<p>Musik spielt in Navi selbst, Spotify ist ein Dienst dafür. Spotify verlangt einmal eine eigene, kostenlose '
            'Entwickler-App; das geht am Handy in vier Schritten.</p>')
    panel = f"""<div class="panel glass"><div class="qrbox">{qr(29, 260, 23)}
<div><div class="status" style="font-size:28px">Mit dem Handy scannen</div><p class="hint">Die Seite führt durch die Schritte; dieser Fernseher folgt.</p>
<div class="pinline">PIN<b>391 742</b></div></div></div>
<div class="sep"></div><div class="checks">
{ck("done", "Spotify-App anlegen")}{ck("done", "Client-ID einfügen")}{ck("cur", "Mit Spotify anmelden", "am Handy …")}{ck("", "Adresse einfügen", "nur falls nötig")}</div></div>"""
    body = (rail("spotify", done={"welcome", "box", "remote", "tv", "library"}, skip={"sources"}, nn={"tunnel"}) + left(8, "Spotify", text)
            + panel + bar(focus="skip"))
    wpage("e14_spotify", body)


def e15_zuhause():
    text = ('<p>Licht, Szenen und das Wetter auf der Startseite kommen aus Home Assistant. Navi braucht dafür die Adresse '
            'und einen Langzeit-Token, am besten von einem eigenen Benutzer ohne Admin-Rechte.</p>')
    panel = f"""<div class="panel glass"><div class="qrbox">{qr(29, 260, 31)}
<div><div class="status" style="font-size:28px">Mit dem Handy scannen</div><p class="hint">Adresse und Token tippst du am Handy; den Token zeigt Navi nie an.</p>
<div class="pinline">PIN<b>391 742</b></div></div></div>
<div class="sep"></div>
{opt(I_HOME, "Home Assistant", "http://192.168.1.20:8123 · im Netz gefunden", "Adresse ✓", vcls="ok")}
{opt(I_LOCK, "Langzeit-Token", "HA → Profil → Sicherheit → Token erstellen", "wartet …", vcls="acc")}</div>"""
    toast = f'<div class="toast"><span class="ico" style="width:24px;height:24px;display:inline-block">{I_DASH}</span><b>Spotify übersprungen</b> · später unter Einstellungen → Dienste &amp; Zugänge</div>'
    body = (rail("home", done={"welcome", "box", "remote", "tv", "library"}, skip={"sources", "spotify"}, nn={"tunnel"}) + left(9, "Zuhause", text)
            + panel + toast + bar(focus="skip"))
    wpage("e15_zuhause", body)


def e16_fertig():
    rows = (opt(I_LANG, "Sprache", "Deutsch", "✓", vcls="ok")
            + opt(I_SHIELD, "Box-Freigabe", "erteilt", "✓", vcls="ok")
            + opt(I_REMOTE, "Fernbedienung", "Menü-Taste: kurz Navi · lang Live-TV · zweimal Systemmenü", "✓", vcls="ok")
            + opt(I_TV, "Fernseher", "Wohnzimmer-TV gekoppelt · Box an HDMI 4", "✓", vcls="ok")
            + opt(I_PAD, "Quellen", "übersprungen · Einstellungen → Quellen", "später", cls="dim")
            + opt(I_TUNNEL, "Fernzugang", "nicht nötig: Server im Heimnetz", "–", cls="dim")
            + opt(I_FILM, "Mediathek", "Jellyfin · angemeldet als Anna", "✓", vcls="ok")
            + opt(I_MUSIC, "Spotify", "übersprungen · Einstellungen → Dienste & Zugänge", "später", cls="dim")
            + opt(I_HOME, "Zuhause", "Home Assistant verbunden · 24 Geräte, 5 Szenen", "✓", vcls="ok"))
    style = ".panel .opt{min-height:70px;padding:10px 24px;margin-bottom:8px}.panel .opt .tt b{font-size:22px}.panel .opt .sub{font-size:17px}.panel .opt .ico{width:30px;height:30px}"
    text = '<p>Navi ist bereit. Was du übersprungen hast, holst du jederzeit nach: Einstellungen → Allgemein → Assistent starten, oder direkt beim Dienst.</p>'
    extra = f'<div class="acts">{btn("Zu Navi", True, I_ARROW, after=True)}{btn("Übersprungenes einrichten")}</div>'
    panel = f'<div class="panel glass" style="top:200px;padding:32px 36px"><h3 style="margin-bottom:14px">Eingerichtet</h3>{rows}</div>'
    body = (rail("done", done={"welcome", "box", "remote", "tv", "library", "home"}, skip={"sources", "spotify"}, nn={"tunnel"})
            + left(10, "Fertig", text, extra=extra, kind="") + panel)
    wpage("e16_fertig", body, style)


# ---- the phone page `/setup` ------------------------------------------------------------------------------------
# Today: WebSetup.STYLE verbatim, the sections in PluginRegistry's order with their PhoneSteps (texts from de.json).
TODAY_CSS = """:root{color-scheme:dark}body{margin:0;font:16px/1.45 system-ui,-apple-system,sans-serif;background:#0e1330;color:#eef2ff}
main{max-width:560px;margin:0 auto;padding:18px 16px 48px}h1{font-size:24px;margin:6px 0 2px}h2{font-size:19px;margin:0;display:flex;justify-content:space-between;align-items:center;gap:8px}
p{color:#c6cee4;margin:8px 0}section{border:1px solid #2c3566;border-radius:16px;margin:16px 0;padding:14px}
.badge{font-size:13px;font-weight:600;padding:3px 10px;border-radius:99px;background:#3a3420;color:#ffd98a;white-space:nowrap}.badge.ok{background:#1f3a2a;color:#9fe0b5}
a.btn,button{display:block;width:100%;box-sizing:border-box;padding:13px;border:0;border-radius:12px;background:#cfe2ff;color:#0e1330;font-size:16px;font-weight:600;text-align:center;text-decoration:none;margin:8px 0}
button.small{display:inline-block;width:auto;padding:8px 14px;margin:0 0 0 8px;font-size:14px}
label{display:block;margin:10px 0 4px;font-weight:500}input[type=text],input[type=password],input:not([type]),select{width:100%;box-sizing:border-box;padding:12px;border-radius:10px;border:1px solid #3a4580;background:#151b40;color:#fff;font-size:16px}
small{color:#9aa5c8;display:block;margin-top:4px}.copy{display:flex;align-items:center;background:#151b40;border-radius:10px;padding:8px 8px 8px 12px;margin:8px 0}
.copy code{flex:1;word-break:break-all;font-size:14px}.done{color:#9fe0b5;font-weight:600}.msg{padding:12px;border-radius:10px;background:#3a1f2a}.msg.ok{background:#1f3a2a}
.check{display:flex;align-items:center;gap:10px;padding:6px 0}.check input{width:22px;height:22px}.muted{color:#9aa5c8}
.check .check{flex:1;padding:0;margin:0}.field{display:flex;align-items:center;gap:8px}.field input{flex:1;min-width:0}.field button.small{margin:0}
html,body{width:390px}"""


def field(label, value="", secret=False, hint=""):
    v = "" if secret else value
    t = "password" if secret else "text"
    h = f"<small>{hint}</small>" if hint else ""
    return (f'<form><label>{label}</label><div class="field"><input type="{t}" value="{v}"><button type="button" class="small">Einfügen</button></div>'
            f'{h}<button type="button">Speichern</button></form>')


def today_sections(msg_at=None):
    s = []
    s.append('<section id="jellyfin"><h2>Jellyfin<span class="badge">Nicht eingerichtet · Adresse am Handy eingeben</span></h2>'
             + field("Jellyfin-Adresse", hint="z. B. http://192.168.1.20:8096")
             + '<p>Verbinden: am Fernseher unter Einstellungen → Dienste &amp; Zugänge → Jellyfin (Quick Connect).</p></section>')
    s.append('<section id="homeassistant"><h2>Home Assistant<span class="badge">Nicht eingerichtet · am Handy einrichten</span></h2>'
             + field("Home-Assistant-Adresse", hint="z. B. http://192.168.1.20:8123")
             + field("Langzeit-Token", secret=True, hint="HA → Profil → Sicherheit → Token erstellen (am besten für einen eigenen Benutzer ohne Admin-Rechte)") + "</section>")
    s.append('<section id="samsungtv"><h2>Samsung-Fernseher<span class="badge">Nicht gekoppelt</span></h2>'
             + field("IP-Adresse des Fernsehers", hint="z. B. 192.168.1.30") + "</section>")
    msg = '<p class="msg ok">Gespeichert.</p>' if msg_at == "spotify" else ""
    s.append('<section id="spotify"><h2>Spotify<span class="badge">Nicht eingerichtet · am Handy einrichten</span></h2>' + msg
             + "<p>Spotify braucht einmalig eine eigene, kostenlose Entwickler-App. Nötig ist Spotify Premium. Die App bleibt im „Development Mode“ und gilt für das Spotify-Konto, mit dem du sie anlegst: Nimm das Konto, das auf dem Fernseher Musik hören soll.</p>"
             + '<a class="btn">1. Spotify-Entwicklerportal öffnen</a>'
             + "<p>Dort mit dem Spotify-Konto anmelden und „Create app“ tippen. App name: „Navi“, App description: frei (z. B. „Navi auf dem Fernseher“). Bei „Redirect URIs“ genau diese Adresse eintragen und „Add“ tippen:</p>"
             + '<label>Redirect-URI</label><div class="copy"><code>https://192.168.1.10:8765/callback/spotify</code><button type="button" class="small">Kopieren</button></div>'
             + "<p>Bei „Which API/SDKs are you planning to use?“ „Web API“ ankreuzen, den Bedingungen zustimmen und „Save“ tippen. Dann in der App „Settings“ öffnen und die „Client ID“ kopieren. Hast du schon eine App (z. B. für Home Assistant), trage dort nur diese Redirect-URI zusätzlich ein.</p>"
             + field("2. Client-ID hier einfügen und speichern", hint="Die Client-ID ist nicht geheim; ein Client-Secret braucht Navi nicht.")
             + "<p>Sobald die Client-ID gespeichert ist, geht es hier mit der Anmeldung weiter.</p></section>")
    s.append('<section id="psn"><h2>PlayStation<span class="badge">Nicht angemeldet · am Handy anmelden</span></h2>'
             + "<p>Am besten in einem privaten Browserfenster (Inkognito); danach schliessen, ohne dich abzumelden: Abmelden macht das NPSSO ungültig.</p>"
             + '<a class="btn">1. Bei PlayStation anmelden</a><a class="btn">2. NPSSO anzeigen</a>' + field("3. NPSSO einfügen", secret=True) + "</section>")
    s.append('<section id="nintendo"><h2>Nintendo<span class="badge">Nicht angemeldet · am Handy anmelden</span></h2>'
             + '<a class="btn">1. Bei Nintendo anmelden</a><p>2. Nach der Anmeldung zeigt Nintendo „Diese Person auswählen“: lange auf den Knopf drücken und „Link kopieren“ wählen.</p>'
             + field("3. Kopierten Link einfügen", hint="Er beginnt mit npf71b963c1b7b6d119://auth") + "</section>")
    s.append('<section id="home"><h2>Zuhause<span class="badge ok">anpassbar</span></h2><p class="muted">Zuerst Home Assistant einrichten.</p></section>')
    s.append('<section id="weather"><h2>Wetterbilder<span class="badge ok">Standardbilder</span></h2><p>Wähle bis zu 16 Bilder. Die Dateinamen sagen, wofür sie sind: tag-sonnig, tag-teilbewoelkt, tag-bedeckt, tag-nebel, tag-regen, tag-schneeregen, tag-schnee, tag-gewitter und dasselbe mit nacht- (nacht-klar statt nacht-sonnig). Fehlende Bilder bleiben die Standardbilder.</p><button type="button">Bilder wählen</button></section>')
    s.append('<section id="music"><h2>Hintergrundmusik<span class="badge ok">Waldlicht</span></h2><p>Auf der Startseite spielt leise „Waldlicht“, wenn unter Einstellungen → Klänge die Hintergrundmusik an ist (nie, während andere Musik läuft). Eine eigene Datei (MP3, M4A, OGG; bis 24 MB) ersetzt es; sie bleibt nur auf der Box.</p><button type="button">Datei wählen</button></section>')
    s.append('<section id="guests"><h2>Gäste-WLAN</h2><p>Für den QR-Code unter Musik → Gäste: das WLAN, in dem die Lautsprecher sind.</p><label>WLAN-Name</label><input type="text"><label>Passwort</label><input type="password"><button type="button">Speichern</button></section>')
    s.append('<section id="search"><h2>Suche</h2><p>Tippe oder diktiere mit dem Mikrofon der Tastatur; der Fernseher sucht danach.</p><input type="text"><button type="button">Suchen</button></section>')
    return s


def phone_today(name, scroll_to=None, msg_at=None):
    secs = today_sections(msg_at)
    if scroll_to:  # opened with #<anchor>: the browser scrolls there (drawn as the view from that section on)
        secs = secs[next(i for i, x in enumerate(secs) if f'id="{scroll_to}"' in x):]
        body = "".join(secs).replace("<section", '<section style="margin-top:0"', 1)
    else:
        body = '<h1>Navi einrichten</h1><p>Jeder Dienst Schritt für Schritt. Gespeicherte Token werden nie angezeigt.</p>' + "".join(secs)
    js = ""
    html = f"""<!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Navi einrichten</title><style>{TODAY_CSS}</style></head><body><main>{body}</main>{js}</body></html>"""
    open(os.path.join(HERE, "einrichtung_" + name + ".html"), "w").write(html)


# The proposal: Navi's own look (the dark gradient, glass cards), an overview first, one service per page.
NEW_CSS = """:root{color-scheme:dark;--ink:#fff;--dim:#c6cee4;--faint:#8f9bbb;--ok:#7fd8a3;--acc:#f5c46b;--card:rgba(255,255,255,.075);--line:rgba(255,255,255,.12)}
*{box-sizing:border-box;margin:0;padding:0}
html,body{width:390px;min-height:844px;overflow-x:hidden}
body{font:16px/1.45 Roboto,system-ui,-apple-system,sans-serif;color:var(--ink);background:linear-gradient(160deg,#101d39 0%,#1d2c4b 55%,#2b3c5b 100%) fixed;-webkit-font-smoothing:antialiased}
main{padding:0 16px 120px}
.top{display:flex;align-items:center;gap:12px;height:56px;margin:8px 0 4px}
.top .back{width:44px;height:44px;border-radius:22px;background:var(--card);display:flex;align-items:center;justify-content:center;margin-left:-4px}
.top .back svg,.row .ch svg{width:20px;height:20px}
.top .who{font-size:15px;color:var(--faint);display:flex;align-items:center;gap:8px}
.top .who i{width:8px;height:8px;border-radius:4px;background:var(--ok)}
h1{font-size:30px;line-height:1.15;font-weight:700;letter-spacing:-.01em;margin:6px 0 8px}
.lead{color:var(--dim);font-size:16px}
.now{margin:22px 0 8px;padding:18px;border-radius:20px;background:linear-gradient(135deg,rgba(245,196,107,.20),rgba(245,196,107,.07));box-shadow:inset 0 0 0 1px rgba(245,196,107,.35)}
.now small{display:block;font-size:13px;font-weight:600;letter-spacing:.06em;text-transform:uppercase;color:var(--acc)}
.now b{display:block;font-size:20px;margin:4px 0 2px}.now p{color:var(--dim);font-size:15px}
.cta{display:flex;align-items:center;justify-content:center;gap:8px;height:52px;border-radius:26px;background:#f2f4fa;color:#14203b;font-size:17px;font-weight:600;margin-top:14px;width:100%}
.cta.sec{background:var(--card);color:var(--ink);box-shadow:inset 0 0 0 1px var(--line)}
.cta svg{width:20px;height:20px}
h2{font-size:13px;font-weight:600;letter-spacing:.06em;text-transform:uppercase;color:var(--faint);margin:26px 4px 10px}
.list{border-radius:20px;background:var(--card);overflow:hidden}
.row{display:flex;align-items:center;gap:14px;min-height:64px;padding:10px 14px 10px 16px;border-top:1px solid var(--line)}
.row:first-child{border-top:0}
.row .ic{width:38px;height:38px;border-radius:12px;background:rgba(255,255,255,.1);display:flex;align-items:center;justify-content:center;flex:none}
.row .ic svg{width:22px;height:22px}
.row .tx{flex:1;min-width:0}.row .tx b{display:block;font-size:17px;font-weight:500}.row .tx span{display:block;font-size:14px;color:var(--faint);white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.chip{font-size:13px;font-weight:600;padding:4px 10px;border-radius:12px;white-space:nowrap}
.chip.ok{background:rgba(127,216,163,.16);color:var(--ok)}.chip.open{background:rgba(245,196,107,.16);color:var(--acc)}.chip.opt{background:rgba(255,255,255,.08);color:var(--faint)}
.row .ch{color:var(--faint);display:flex}
.foot{font-size:13px;color:var(--faint);text-align:center;margin-top:26px}
.prog{display:flex;gap:6px;margin:14px 0 4px}.prog i{flex:1;height:5px;border-radius:3px;background:rgba(255,255,255,.15)}.prog i.d{background:var(--ok)}.prog i.c{background:var(--acc)}
.stp{position:relative;padding:0 0 0 48px;margin-top:18px}
.stp .n{position:absolute;left:0;top:0;width:34px;height:34px;border-radius:17px;display:flex;align-items:center;justify-content:center;font-size:15px;font-weight:600;background:rgba(255,255,255,.1);color:var(--dim)}
.stp.d .n{background:var(--ok);color:#0f2a1c}.stp.c .n{background:var(--acc);color:#2a1f05}
.stp .n svg{width:18px;height:18px}
.stp b{display:block;font-size:17px;font-weight:600;line-height:34px}.stp.d b{color:var(--dim);font-weight:500}
.stp .card{margin-top:8px;padding:16px;border-radius:18px;background:var(--card);box-shadow:inset 0 0 0 1px var(--line)}
.stp .card p{color:var(--dim);font-size:15px}.stp.t b{color:var(--faint);font-weight:500}
.stp::before{content:"";position:absolute;left:16px;top:40px;bottom:-14px;width:2px;background:var(--line)}
.stp:last-child::before{display:none}
.fl{display:block;font-size:14px;font-weight:600;color:var(--dim);margin:18px 0 8px}
.in{display:flex;align-items:center;height:54px;border-radius:14px;background:rgba(0,0,0,.22);box-shadow:inset 0 0 0 1px rgba(255,255,255,.16);padding:0 6px 0 14px;font-size:16px}
.in.okb{box-shadow:inset 0 0 0 2px rgba(127,216,163,.65)}
.in span{flex:1;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.in .ph{color:var(--faint)}
.in .pb{height:42px;padding:0 14px;border-radius:10px;background:rgba(255,255,255,.12);display:flex;align-items:center;font-size:15px;font-weight:600}
.note{font-size:14px;color:var(--faint);margin-top:6px}.note.ok{color:var(--ok)}
.lnk{display:flex;align-items:center;gap:8px;height:48px;color:#bcd2ff;font-size:16px;font-weight:500}
.lnk svg{width:18px;height:18px}
.sticky{position:fixed;left:0;width:390px;bottom:0;padding:12px 16px 26px;background:linear-gradient(180deg,rgba(29,44,75,0),rgba(29,44,75,.96) 30%)}
.big{width:96px;height:96px;border-radius:48px;background:var(--ok);color:#0f2a1c;display:flex;align-items:center;justify-content:center;margin:70px auto 22px}
.big svg{width:52px;height:52px}
.center{text-align:center}
.tvline{display:flex;align-items:center;gap:12px;padding:14px 16px;border-radius:16px;background:var(--card);margin-top:22px;font-size:15px;color:var(--dim)}
.tvline svg{width:22px;height:22px;flex:none}"""

CHEV = ic('<path d="M9 5l7 7-7 7"/>', 2.2)


def nrow(icon, title, sub, chip, cls):
    return (f'<div class="row"><div class="ic">{icon}</div><div class="tx"><b>{title}</b><span>{sub}</span></div>'
            f'<span class="chip {cls}">{chip}</span><span class="ch">{CHEV}</span></div>')


def phone_new(name, body, sticky=""):
    html = f"""<!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Navi einrichten</title><link rel="preconnect" href="https://fonts.googleapis.com"><link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Roboto:wght@300;400;500;600;700&display=swap">
<style>{NEW_CSS}</style></head><body><main>{body}</main>{sticky}</body></html>"""
    open(os.path.join(HERE, "einrichtung_" + name + ".html"), "w").write(html)


def h3_start():
    body = f"""<div class="top"><div class="who"><i></i>Wohnzimmer-TV · verbunden</div></div>
<h1>Navi einrichten</h1><p class="lead">Was du hier speicherst, geht direkt auf den Fernseher. Token zeigt Navi nie wieder an.</p>
<div class="now"><small>Gerade am Fernseher · Schritt 8 von 10</small><b>Spotify</b><p>4 kurze Schritte, etwa 3 Minuten.</p>
<div class="cta">Spotify einrichten {I_ARROW}</div></div>
<h2>Einrichtung</h2><div class="list">
{nrow(I_FILM, "Mediathek", "Jellyfin · Anna", "verbunden", "ok")}
{nrow(I_TV, "Fernseher", "Wohnzimmer-TV", "gekoppelt", "ok")}
{nrow(I_MUSIC, "Spotify", "Konto mit Premium", "offen", "open")}
{nrow(I_HOME, "Home Assistant", "Licht, Szenen, Wetter", "offen", "open")}
{nrow(I_TUNNEL, "Fernzugang", "Tailscale, ausser Haus", "optional", "opt")}
{nrow(I_PAD, "Konsolen", "PlayStation, Nintendo", "optional", "opt")}</div>
<h2>Anpassen</h2><div class="list">
{nrow(I_HOME, "Zuhause", "Favoriten, Szenen, Wetter", "", "opt").replace('<span class="chip opt"></span>', "")}
{nrow(I_GLOBE, "Wetterbilder", "Standardbilder", "", "opt").replace('<span class="chip opt"></span>', "")}
{nrow(I_MUSIC, "Hintergrundmusik · Gäste-WLAN", "Waldlicht · kein WLAN", "", "opt").replace('<span class="chip opt"></span>', "")}
{nrow(PROFILE.replace('<svg', '<svg fill="none" stroke="currentColor" stroke-width="1.8"'), "Profile", "Anna, Ben, Kinder", "", "opt").replace('<span class="chip opt"></span>', "")}</div>
<p class="foot">Sitzung gilt noch 28 Minuten · PIN 391 742</p>"""
    phone_new("h4_handy_neu_start", body)


def h4_schritt():
    body = f"""<div class="top"><div class="back">{I_BACK}</div><div class="who">Übersicht</div></div>
<h1>Spotify</h1><p class="lead">Gehört zu Schritt 8 am Fernseher. Nötig: Spotify Premium.</p>
<div class="prog"><i class="d"></i><i class="d"></i><i class="c"></i><i></i></div><p class="note">Schritt 3 von 4</p>
<div class="stp d"><div class="n">{I_CHECK}</div><b>Entwickler-App angelegt</b></div>
<div class="stp d"><div class="n">{I_CHECK}</div><b>Client-ID gespeichert</b></div>
<div class="stp c"><div class="n">3</div><b>Mit Spotify anmelden</b>
<div class="card"><p>Melde dich mit dem Konto an, dem die App gehört, und tippe auf „Zustimmen“. Danach kommst du hierher zurück.</p>
<div class="cta">Mit Spotify anmelden {I_ARROW}</div>
<div class="lnk">Redirect-URI nochmals prüfen {CHEV}</div></div></div>
<div class="stp t"><div class="n">4</div><b>Nur falls nötig: Adresse einfügen</b></div>"""
    phone_new("h5_handy_neu_schritt", body)


def h5_zuhause():
    body = f"""<div class="top"><div class="back">{I_BACK}</div><div class="who">Übersicht</div></div>
<h1>Home Assistant</h1><p class="lead">Gehört zu Schritt 9 am Fernseher.</p>
<label class="fl">Adresse</label><div class="in okb"><span>http://192.168.1.20:8123</span><div class="pb">Einfügen</div></div>
<p class="note ok">✓ Home Assistant antwortet · im Netz gefunden</p>
<label class="fl">Langzeit-Token</label><div class="in"><span class="ph">eyJhbGciOi… einfügen</span><div class="pb">Einfügen</div></div>
<p class="note">Am besten für einen eigenen Benutzer ohne Admin-Rechte. Navi speichert ihn nur auf der Box.</p>
<div class="lnk">Token in Home Assistant erstellen {CHEV}</div>
<div class="tvline">{I_TV}Der Fernseher zeigt „Adresse ✓ · Token wartet“.</div>"""
    sticky = f'<div class="sticky"><div class="cta" style="margin:0">Verbinden</div></div>'
    phone_new("h6_handy_neu_feld", body, sticky)


def h6_erfolg():
    body = f"""<div class="top"><div class="back">{I_BACK}</div><div class="who">Übersicht</div></div>
<div class="center"><div class="big">{I_CHECK}</div><h1>Spotify ist verbunden</h1>
<p class="lead">Angemeldet als anna@example.com. Musik spielt jetzt auf dem Fernseher über „Navi“.</p></div>
<div class="tvline">{I_TV}Der Fernseher geht gleich weiter zu Schritt 9: Zuhause.</div>
<h2>Als Nächstes</h2><div class="list">{nrow(I_HOME, "Home Assistant", "Licht, Szenen, Wetter", "offen", "open")}</div>"""
    sticky = f'<div class="sticky"><div class="cta" style="margin:0">Weiter: Home Assistant {I_ARROW}</div><div class="cta sec" style="margin-top:10px">Zur Übersicht</div></div>'
    phone_new("h7_handy_neu_erfolg", body, sticky)


if __name__ == "__main__":
    for f in (e01_willkommen, e02_box, e03_taste, e04_erkannt, e05_test, e06_fernseher, e07_koppeln, e08_quellen,
              e09_fernzugang_qr, e10_fernzugang_ok, e11_mediathek_server, e12_quick_connect, e13_mediathek_ok,
              e14_spotify, e15_zuhause, e16_fertig, h3_start, h4_schritt, h5_zuhause, h6_erfolg):
        f()
    e12_quick_connect(look="fokus", name="e17_fokus_quick_connect")
    phone_today("h1_handy_heute")
    phone_today("h2_handy_heute_ganz")
    phone_today("h3_handy_heute_spotify", scroll_to="spotify", msg_at="spotify")
