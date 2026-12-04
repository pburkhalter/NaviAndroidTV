#!/usr/bin/env python3
"""Writes index.html: every rendered Fokus mockup (*.png here), grouped by area, to look through in a browser.

Run after ./render.sh: python3 -I gallery.py && open index.html
"""
import os

HERE = os.path.dirname(os.path.abspath(__file__))
# Areas in Navi's order; a page belongs to the first prefix it starts with.
GROUPS = [
    ("Home", ["home"]),
    ("Apps", ["apps"]),
    ("Ansehen", ["ansehen", "anfragen", "serien", "filme", "details", "film_details", "folgen", "live_tv", "weiter_frage", "player", "omni"]),
    ("Musik", ["musik"]),
    ("Spielen", ["spielen"]),
    ("Zuhause", ["zuhause"]),
    ("System", ["einstellungen", "suche", "profil", "assistent", "handy", "koppeln"]),
    ("Einrichtung", ["einrichtung"]),
    ("Benachrichtigungen", ["benachrichtigungen"]),
]


def main():
    pngs = sorted(f[:-4] for f in os.listdir(HERE) if f.endswith(".png"))
    seen, sections = set(), []
    for title, prefixes in GROUPS:
        names = [n for p in prefixes for n in pngs if (n == p or n.startswith(p + "_")) and n not in seen]
        seen.update(names)
        if names:
            sections.append((title, names))
    rest = [n for n in pngs if n not in seen]
    if rest:
        sections.append(("Weitere", rest))
    figs = lambda names: "".join(
        f'<figure><a href="{n}.png" target="_blank"><img src="{n}.png" loading="lazy" alt="{n}"></a><figcaption>{n}</figcaption></figure>'
        for n in names)
    body = "".join(f"<h2>{t} <small>{len(ns)}</small></h2><div class=g>{figs(ns)}</div>" for t, ns in sections)
    total = sum(len(ns) for _, ns in sections)
    open(os.path.join(HERE, "index.html"), "w").write(f"""<!doctype html><html lang="de"><head><meta charset="utf-8">
<title>Fokus · alle Seiten</title><style>
body{{margin:0;padding:40px 48px;background:#0b0c0e;color:#f2f3f5;font:16px/1.4 -apple-system,Helvetica,Arial,sans-serif}}
h1{{font-size:28px;margin:0 0 4px}}p{{color:#9aa0aa;margin:0 0 24px}}
h2{{font-size:20px;margin:36px 0 14px}}h2 small{{color:#6b707a;font-weight:400}}
.g{{display:grid;grid-template-columns:repeat(auto-fill,minmax(440px,1fr));gap:22px}}
figure{{margin:0}}img{{width:100%;aspect-ratio:16/9;display:block;border-radius:8px;box-shadow:0 10px 30px rgba(0,0,0,.5)}}
figcaption{{margin-top:8px;color:#9aa0aa;font-size:14px}}a:focus img,a:hover img{{outline:3px solid #f2f3f5;outline-offset:4px}}
</style></head><body><h1>Fokus · alle Seiten</h1><p>{total} Renderings, dunkel, 1920 × 1080 · Klick öffnet in voller Grösse</p>{body}</body></html>
""")
    print(f"index.html: {total} pages")


if __name__ == "__main__":
    main()
