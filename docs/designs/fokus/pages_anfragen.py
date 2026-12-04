#!/usr/bin/env python3
"""Fokus mockups: the pages of the live tree the first Fokus round lacked — Anfragen (the request service), Musik's
Gäste sheet and a profile's PIN (docs/design.md of the live tree → Anfragen, Gäste, Profile). Writes the HTML next to
this file; ./render.sh makes the PNGs. Only the repo's own pictures, made-up titles. Run: python3 pages_anfragen.py
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from build import *  # noqa: E401,E702
from pages_aktionen import STYLE as ACT_STYLE, DOTS  # noqa: E402
from pages_zuhause_system import qr  # noqa: E402

PLUS = '<svg viewBox="0 0 24 24"><path d="M11 5h2v6h6v2h-6v6h-2v-6H5v-2h6z"/></svg>'

COMMON = """
.tabs2{position:absolute;left:var(--margin);top:148px;display:flex;gap:44px;font-size:26px;font-weight:500;color:var(--muted)}
.tabs2 .on{color:var(--ink);position:relative}.tabs2 .on::after{content:"";position:absolute;left:0;right:0;bottom:-12px;height:3px;border-radius:2px;background:var(--ink)}
.chip{display:inline-flex;align-items:center;gap:7px;height:32px;padding:0 13px;border-radius:16px;font-size:17px;font-weight:500;
  background:rgba(11,12,14,.72);color:var(--ink);white-space:nowrap}
.chip.run{color:var(--accent)}.chip.mut{color:#c4c8cf}.chip.add{background:rgba(242,243,245,.92);color:#0b0c0e}
.sheet{position:absolute;z-index:6;border-radius:22px;background:rgba(24,25,29,.97);box-shadow:0 40px 100px rgba(0,0,0,.6);padding:40px 44px}
.sheet h2{font-size:40px;font-weight:700;letter-spacing:-.01em}
.sheet .lead{font-size:22px;color:var(--muted);margin-top:8px}
.sheet hr{border:0;height:1px;background:var(--line);margin:24px 0}
.dimpage{filter:brightness(.42)}
.btnrow{display:flex;gap:16px;justify-content:flex-end;margin-top:30px}
"""


def poster(img, title, chip, focus=False, pos=""):
    return (f'<div class="pp"><div class="pic poster shade{" focus" if focus else ""}" style="background-image:url({A}{img}){pos}">'
            f'<div class="t">{title}</div><div class="cw">{chip}</div></div><div class="cap">{title}</div></div>')


CHIPS = {
    "ok": '<span class="chip mut">✓ Verfügbar</span>',
    "part": '<span class="chip mut">◐ Teilweise</span>',
    "asked": '<span class="chip mut">🕓 Angefragt</span>',
    "load": '<span class="chip run">⤓ 45 %</span>',
    "add": '<span class="chip add">+ Anfragen</span>',
    "soon": '<span class="chip mut">📅 ab 14. Jan.</span>',
}


# ---- Anfragen · Entdecken ---------------------------------------------------------------------------------------
def anfragen_entdecken():
    style = COMMON + """
.search{position:absolute;left:var(--margin);top:232px;width:920px;height:72px;border-radius:36px;background:var(--calm);display:flex;align-items:center;gap:18px;padding:0 30px;font-size:24px;color:var(--muted)}
.search svg{width:26px;height:26px;stroke:var(--muted);fill:none;stroke-width:2}
.hint{position:absolute;left:1046px;top:256px;font-size:21px;color:var(--dim)}
.rows{position:absolute;left:var(--margin);top:350px}.block{margin-bottom:30px}
.pp{width:212px;flex:none}.pp .poster .t{display:none}
.cw{position:absolute;left:10px;top:10px}
.cap{margin-top:12px;font-size:21px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.pp .progress{position:absolute;left:10px;right:10px;bottom:10px}
"""
    pop = [("designs/clear/aurora.jpg", "Polarstation", "add", True), ("weather/night-fog.jpg", "Die Nebelfrau", "ok", False),
           ("designs/clear/kitchen.jpg", "Familienrat", "part", False), ("weather/day-thunder.jpg", "Gewitterfront", "load", False),
           ("designs/clear/landscape.jpg", "Hochland", "asked", False), ("weather/night-snow.jpg", "Eisnacht", "add", False),
           ("designs/clear/bedroom.jpg", "Spätes Licht", "add", False)]
    soon = [("weather/day-clear.jpg", "Sommerhaus", "soon"), ("weather/night-clear.jpg", "Orbit", "soon"),
            ("designs/clear/lake.jpg", "Der stille See", "add"), ("weather/day-rain.jpg", "Regenbogen", "soon"),
            ("designs/clear/living-room.jpg", "Daheim", "add"), ("weather/day-fog.jpg", "Grauzone", "soon"),
            ("weather/night-rain.jpg", "Letzter Zug", "add")]
    def row(items):
        out = []
        for it in items:
            img, t, c = it[0], it[1], it[2]
            p = poster(img, t, CHIPS[c], focus=len(it) > 3 and it[3])
            if c == "load":
                p = p.replace('<div class="cw">', '<div class="progress"><i style="width:45%"></i></div><div class="cw">')
            out.append(p)
        return "".join(out)
    body = f"""<div class="tabs2"><span class="on">Entdecken</span><span>Meine Anfragen</span></div>
<div class="search">{SEARCH}Titel suchen</div><div class="hint">Bibliothek und Seerr</div>
<div class="rows">
 <div class="block"><div class="label">Beliebt</div><div class="row">{row(pop)}</div></div>
 <div class="block"><div class="label">Demnächst</div><div class="row">{row(soon)}</div></div>
</div>"""
    page("anfragen_entdecken", "designs/clear/aurora.jpg", path("Home", "Anfragen"), body, style)


# ---- Anfragen · Meine Anfragen ----------------------------------------------------------------------------------
def anfragen_meine():
    style = COMMON + """
.pills{position:absolute;left:var(--margin);top:232px;display:flex;gap:12px}
.pills span{height:52px;padding:0 24px;border-radius:26px;background:var(--calm);display:flex;align-items:center;gap:10px;font-size:22px;font-weight:500}
.pills span b{font-weight:400;color:var(--muted)}
.pills span.on{background:rgba(255,255,255,.2)}
.list{position:absolute;left:var(--margin);right:var(--margin);top:322px}
.rq{display:flex;align-items:center;gap:28px;height:118px;padding:0 20px;border-radius:14px}
.rq.focus{background:var(--ink);color:#0b0c0e}.rq.focus small,.rq.focus .hint2{color:#3a3d44}
.rq .pic{width:68px;height:102px;box-shadow:none;border-radius:6px}
.rq .tt{flex:1;min-width:0}.rq .tt b{display:block;font-size:26px;font-weight:500}.rq .tt small{display:block;font-size:20px;color:var(--muted);margin-top:6px}
.rq .st{width:520px;text-align:right}.rq .st .s{font-size:22px;font-weight:500}
.rq .st .s.run{color:var(--accent)}.rq .st .s.warn{color:var(--ink)}
.rq .hint2{font-size:19px;color:var(--muted);margin-top:6px}
.rq .bar{margin:10px 0 0 auto;width:320px}
"""
    rows = [
        ("weather/day-thunder.jpg", "Gewitterfront", "Film · angefragt am 26. Nov.", '<div class="s run">⤓ Wird heruntergeladen · 62 %</div><div class="progress bar"><i style="width:62%"></i></div><div class="hint2">noch 14 Min.</div>', False),
        ("designs/clear/kitchen.jpg", "Familienrat", "Serie · Staffel 2 · angefragt am 24. Nov.", '<div class="s">🕓 Wartet auf Freigabe</div>', True),
        ("designs/clear/landscape.jpg", "Hochland", "Serie · Staffel 1 · angefragt am 20. Nov.", '<div class="s">🔍 Freigegeben · wird gesucht</div><div class="hint2">Noch keine Quelle gefunden</div>', False),
        ("weather/night-fog.jpg", "Die Nebelfrau", "Film · angefragt am 12. Nov.", '<div class="s">✓ Verfügbar seit gestern ›</div><div class="hint2">In der Bibliothek</div>', False),
        ("designs/clear/aurora.jpg", "Nordlicht", "Problem · Staffel 2, Folge 4 · gemeldet vor 2 Min.", '<div class="s warn">⚠ Problem gemeldet</div><div class="hint2">Ton · offen</div>', False),
    ]
    items = "".join(f'<div class="rq{" focus" if f else ""}"><div class="pic" style="background-image:url({A}{img})"></div>'
                    f'<div class="tt"><b>{t}</b><small>{sub}</small></div><div class="st">{st}</div></div>' for img, t, sub, st, f in rows)
    body = f"""<div class="tabs2"><span>Entdecken</span><span class="on">Meine Anfragen</span></div>
<div class="pills"><span class="on">Alle <b>7</b></span><span>Laufend <b>3</b></span><span>Verfügbar <b>3</b></span><span>Probleme <b>1</b></span></div>
<div class="list">{items}</div>"""
    page("anfragen_meine", "designs/clear/kitchen.jpg", path("Home", "Anfragen", "Meine Anfragen"), body, style)


# ---- A title only the service knows, its request and problem sheets ----------------------------------------------
TITLE_STYLE = ACT_STYLE + COMMON + f"""
.poster-l{{background:url({A}designs/clear/kitchen.jpg) 40% 50%/cover}}
.poster-l .t{{letter-spacing:.2em}}
.notyet{{font-size:22px;color:var(--muted);margin-bottom:14px}}
.col .chip{{margin-left:6px;vertical-align:3px}}
.dots{{width:26px;height:26px}}
.acts .btn{{white-space:nowrap;font-size:22px}}
"""


def title_page(name, acts, extra="", dim=False, crumbs=("Home", "Anfragen", "Familienrat"), meta_chip=CHIPS["part"].replace("Teilweise", "Teilweise verfügbar")):
    head = f"""<div class="{'dimpage' if dim else ''}"><div class="poster-l"><div class="t">Familienrat</div></div>
<div class="acts">{acts}</div>
<div class="col"><div class="notyet">Noch nicht vollständig in der Bibliothek.</div><h1>Familienrat</h1>
<div class="meta"><span>Serie · 2023</span><span>Komödie</span><span>3 Staffeln</span><span>12+</span></div><div style="margin-top:16px">{meta_chip}</div></div>
<div class="parts"><div class="on">Übersicht</div><div>Staffeln</div><div>Ähnliche</div></div>
<div class="body">
 <p class="desc">Jeden Sonntag sitzt die Familie Hug am Küchentisch und entscheidet gemeinsam, wer im Haus was zu sagen hat.
 Bis die Grossmutter eine Abstimmung verliert und auszieht.</p>
 <div class="facts"><span>Idee</span><div>Rahel Stöckli</div><span>Mit</span><div>Nora Kuhn<br>Beat Aregger<br>Lina Wyss</div></div>
</div></div>{extra}"""
    page(name, "designs/clear/kitchen.jpg", path(*crumbs), head, TITLE_STYLE)


def dots_btn(lit=False):
    style = ' style="background:rgba(255,255,255,.28)"' if lit else ""
    return f'<div class="btn sq"{style}><svg class="dots" viewBox="0 0 24 24">{DOTS[DOTS.index(">") + 1:-6]}</svg></div>'


def anfragen_titel():
    # A title the service knows and the library lacks wholly: „+ Anfragen“ is its primary; „…“ holds „Problem melden“.
    page_acts = f'<div class="btn focus">{PLUS}Fehlende Staffeln anfragen</div>{dots_btn()}'
    title_page("anfragen_titel", page_acts)


def anfragen_senden():
    style_rows = """
<style>.sheet.req{left:560px;top:150px;width:800px}
.cr{display:flex;align-items:center;gap:20px;height:64px;padding:0 18px;border-radius:12px;font-size:24px}
.cr i{width:30px;height:30px;border-radius:8px;border:2px solid var(--dim);display:flex;align-items:center;justify-content:center;font-style:normal;font-size:20px;font-weight:700;flex:none}
.cr i.on{background:var(--ink);border-color:var(--ink);color:#0b0c0e}.cr i.mut{border-color:transparent;color:var(--dim)}
.cr span{flex:1}.cr small{font-size:20px;color:var(--muted)}
.cr.focus{background:var(--ink);color:#0b0c0e}.cr.focus small{color:#3a3d44}.cr.focus i.on{background:#0b0c0e;color:var(--ink);border-color:#0b0c0e}
.cr.dis span{color:var(--muted)}
.note{font-size:20px;color:var(--muted);margin-top:18px}
</style>"""
    rows = [("on", "Alle Staffeln", "", False, False), ("mut", "Staffel 1", "vorhanden", False, True),
            ("mut", "Staffel 2", "angefragt", False, True), ("on", "Staffel 3", "5 Folgen", True, False),
            ("", "Staffel 4", "ab 14. Jan.", False, False)]
    cr = "".join(f'<div class="cr{" focus" if f else ""}{" dis" if d else ""}"><i class="{c}">{"✓" if c else ""}</i><span>{t}</span><small>{s}</small></div>'
                 for c, t, s, f, d in rows)
    sheet = f"""{style_rows}<div class="sheet req"><h2>Serie anfragen</h2><div class="lead">Familienrat · Fehlendes wird über Seerr in die Bibliothek geladen.</div><hr>
{cr}<hr><div class="cr"><i></i><span>In 4K anfragen</span><small>zusätzlich</small></div>
<div class="note">Den Stand siehst du unter Anfragen → Meine Anfragen.</div>
<div class="btnrow"><div class="btn">Abbrechen</div><div class="btn">Anfrage senden</div></div></div>"""
    title_page("anfragen_senden", f'<div class="btn">{PLUS}Fehlende Staffeln anfragen</div>{dots_btn()}', sheet, dim=True)


def anfragen_problem():
    style_rows = """
<style>.sheet.prob{left:560px;top:170px;width:800px}
.about{display:flex;align-items:center;gap:16px;font-size:24px;margin-bottom:10px}.about span{color:var(--muted)}
.about b{font-weight:500;height:52px;padding:0 22px;border-radius:26px;background:var(--calm);display:flex;align-items:center;gap:14px}
.kind{display:flex;align-items:center;gap:20px;height:72px;padding:0 18px;border-radius:12px}
.kind b{width:160px;font-size:24px;font-weight:500}.kind small{font-size:20px;color:var(--muted)}
.kind.focus{background:var(--ink);color:#0b0c0e}.kind.focus small{color:#3a3d44}
.notel{display:flex;justify-content:space-between;font-size:22px;padding:0 18px;color:#d9dce1}.notel small{color:var(--muted);font-size:20px}
</style>"""
    kinds = [("Bild", "Ruckelt, falsches Format, fehlt", False), ("Ton", "Fehlt, verschoben, falsche Sprache", True),
             ("Untertitel", "Fehlen, verschoben, falsch", False), ("Anderes", "Alles andere", False)]
    ks = "".join(f'<div class="kind{" focus" if f else ""}"><b>{k}</b><small>{d}</small></div>' for k, d, f in kinds)
    sheet = f"""{style_rows}<div class="sheet prob"><h2>Problem melden</h2><div class="lead">Geht an die Verwaltung der Bibliothek (Seerr).</div><hr>
<div class="about"><span>Betrifft</span><b>‹ Staffel 2, Folge 4 ›</b></div><hr>{ks}<hr>
<div class="notel">Notiz hinzufügen <small>optional, am Handy ›</small></div>
<div class="btnrow"><div class="btn">Abbrechen</div><div class="btn">Melden</div></div></div>"""
    title_page("anfragen_problem", f'<div class="btn">{PLAY}Weiter · S2 F4</div><div class="btn sq">{STAR}</div>{dots_btn(True)}', sheet,
               dim=True, crumbs=("Home", "Serien", "Familienrat"))


def details_serie_fehlt():
    # A library series with seasons missing: its badge says so, the „…“ list (as wide as the cover) holds the requests.
    menu = """<div class="menu">
 <div class="focus">Fehlende Staffeln anfragen</div>
 <div>Problem melden</div>
 <hr>
 <div>Von vorne · S1 F1</div>
 <div>Trailer</div>
 <div>Audio &amp; Untertitel<small>Deutsch 5.1</small></div>
 <hr>
 <div>Serie als gesehen markieren</div>
</div>"""
    acts = f'<div class="btn">{PLAY}Weiter · S2 F4</div><div class="btn sq">{STAR}</div>{dots_btn(True)}'
    head = f"""<div class="dim"><div class="poster-l"><div class="t">Familienrat</div></div></div>
<div class="acts">{acts}</div>
<div class="col"><h1>Familienrat</h1><div class="meta"><span>2023</span><span>Komödie</span><span>3 Staffeln · 14 Folgen</span><span>12+</span></div>
<div style="margin-top:16px">{CHIPS["part"].replace("Teilweise", "Teilweise verfügbar")}</div></div>
<div class="parts"><div class="on">Übersicht</div><div>Folgen<small>›</small></div><div>Ähnliche</div><div>Besetzung</div></div>
<div class="body">
 <p class="desc">Jeden Sonntag sitzt die Familie Hug am Küchentisch und entscheidet gemeinsam, wer im Haus was zu sagen hat.
 Bis die Grossmutter eine Abstimmung verliert und auszieht.</p>
 <div class="facts"><span>Idee</span><div>Rahel Stöckli</div><span>Mit</span><div>Nora Kuhn<br>Beat Aregger<br>Lina Wyss</div></div>
</div>{menu}"""
    page("details_serie_fehlt", "designs/clear/kitchen.jpg", path("Home", "Serien", "Familienrat"), head,
         TITLE_STYLE + ".parts small{margin-left:10px;color:var(--dim);font-size:22px}.menu{bottom:252px}")


# ---- Musik · Gäste ----------------------------------------------------------------------------------------------
def musik_gaeste():
    style = COMMON + f"""
.under{{position:absolute;inset:0;filter:brightness(.35)}}
.under .cv{{position:absolute;left:300px;top:210px;width:560px;height:560px;border-radius:14px;background:url({A}designs/clear/lake.jpg) center/cover}}
.under h1{{position:absolute;left:940px;top:330px;font-size:76px;font-weight:700}}
.sheet.g{{left:260px;top:210px;width:1400px;padding:52px 60px 56px}}
.gwrap{{display:flex;gap:60px;margin-top:28px}}
.gq{{flex:none;text-align:center}}.gq small{{display:block;font-size:20px;color:var(--muted);margin-top:14px}}
.gs{{flex:1}}
.gs ol{{list-style:none;padding:0;margin:0;counter-reset:s}}
.gs li{{counter-increment:s;display:flex;gap:18px;font-size:24px;line-height:34px;margin-bottom:22px;color:#e3e5e9}}
.gs li::before{{content:counter(s);width:38px;height:38px;flex:none;border-radius:19px;background:var(--calm);display:flex;align-items:center;justify-content:center;font-size:19px;color:var(--muted)}}
.gs li small{{display:block;font-size:20px;color:var(--muted);line-height:28px}}
.playing{{margin-top:12px;display:flex;align-items:center;gap:18px;padding:18px 20px;border-radius:16px;background:rgba(255,255,255,.05)}}
.playing .c{{width:64px;height:64px;border-radius:8px;background:url({A}weather/day-clear.jpg) center/cover;flex:none}}
.playing .tt{{flex:1}}.playing .tt b{{display:block;font-size:23px;font-weight:500}}.playing .tt small{{font-size:19px;color:var(--accent)}}
.rb{{width:56px;height:56px;border-radius:28px;background:var(--calm);display:flex;align-items:center;justify-content:center;font-size:26px}}
.rb svg{{width:22px;height:22px;fill:var(--ink)}}.rb.focus{{background:var(--ink)}}.rb.focus svg{{fill:#0b0c0e}}
.vol{{font-size:22px;width:70px;text-align:center;color:#d9dce1}}
"""
    body = f"""<div class="sheet g"><h2>Gäste</h2><div class="lead">Musik vom eigenen Handy auf unsere Lautsprecher, ohne Anmeldung am Fernseher.</div>
<div class="gwrap">
 <div class="gq">{qr(size=300, seed=11)}<small>Gäste-WLAN · Passwort ••••••••</small></div>
 <div class="gs"><ol>
  <li><div>Mit dem WLAN verbinden<small>Code mit der Handy-Kamera scannen</small></div></li>
  <li><div>Spotify öffnen<small>Auf dem eigenen Handy, eigenes Konto</small></div></li>
  <li><div>Lautsprecher wählen<small>Wohnzimmer, Küche, Büro oder TV-Box</small></div></li>
 </ol>
 <div class="label" style="margin-top:6px">Läuft gerade bei Gästen</div>
 <div class="playing"><div class="c"></div><div class="tt"><b>Sommerlicht · Die Halden</b><small>● Küche</small></div>
  <div class="rb focus">{PAUSE}</div><div class="rb">−</div><div class="vol">40 %</div><div class="rb">+</div></div>
 </div>
</div></div>"""
    page("musik_gaeste", "designs/clear/lake.jpg", path("Home", "Musik", "Gäste"), body, style)


# ---- Profile · PIN -----------------------------------------------------------------------------------------------
def profil_pin():
    style = COMMON + """
.who{position:absolute;left:0;right:0;top:150px;text-align:center}
.who .d{width:150px;height:150px;border-radius:50%;margin:0 auto;display:flex;align-items:center;justify-content:center;font-size:60px;font-weight:500;background:linear-gradient(135deg,#8f5a3b,#46291d)}
.who b{display:block;font-size:30px;font-weight:500;margin-top:20px}.who small{display:block;font-size:21px;color:var(--muted);margin-top:6px}
.dots4{position:absolute;left:0;right:0;top:470px;display:flex;justify-content:center;gap:28px}
.dots4 i{width:22px;height:22px;border-radius:11px;border:2px solid var(--muted)}.dots4 i.f{background:var(--ink);border-color:var(--ink)}
.pad{position:absolute;left:50%;top:550px;margin-left:-213px;display:grid;grid-template-columns:repeat(3,130px);gap:18px}
.pad div{height:90px;border-radius:45px;background:var(--calm);display:flex;align-items:center;justify-content:center;font-size:34px;font-weight:400}
.pad div.focus{background:var(--ink);color:#0b0c0e}.pad div.e{background:none}.pad div.x{font-size:26px;color:var(--muted)}
.tip{position:absolute;left:0;right:0;top:1010px;text-align:center;font-size:20px;color:var(--dim)}
"""
    keys = ["1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫"]
    pad = "".join(f'<div class="{"focus" if k == "5" else ("e" if k == "" else ("x" if k == "⌫" else ""))}">{k}</div>' for k in keys)
    body = f"""<div class="who"><div class="d">L</div><b>Leo</b><small>PIN eingeben</small></div>
<div class="dots4"><i class="f"></i><i class="f"></i><i></i><i></i></div>
<div class="pad">{pad}</div>
<div class="tip">Die Zifferntasten der Fernbedienung gehen auch</div>"""
    page("profil_pin", "weather/night-partly-cloudy.jpg", path("Home", "Profil", "Leo"), body, style)


if __name__ == "__main__":
    anfragen_entdecken()
    anfragen_meine()
    anfragen_titel()
    anfragen_senden()
    anfragen_problem()
    details_serie_fehlt()
    musik_gaeste()
    profil_pin()
