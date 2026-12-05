#!/usr/bin/env python3
"""Play's limits for docs/release/listing.md: title ≤ 30, short description ≤ 80, full description ≤ 4000 characters.

    python3 -I tools/storeshots/listing_check.py
"""
import pathlib
import re
import sys

text = (pathlib.Path(__file__).resolve().parents[2] / "docs/release/listing.md").read_text(encoding="utf-8")
ok = True
for section in re.split(r"^## ", text, flags=re.M)[1:]:
    name = section.splitlines()[0]
    fields = re.findall(r"^\*\*([^*]+):\*\* (.+)$", section, flags=re.M)
    blocks = re.findall(r"```\n(.*?)\n```", section, flags=re.S)
    if not fields: continue
    for (label, value), limit in zip(fields, (30, 80)):
        n = len(value.strip())
        ok &= n <= limit
        print(f"{name}: {label} {n}/{limit}{'' if n <= limit else '  TOO LONG'}")
    for b in blocks:
        n = len(b)
        ok &= n <= 4000
        print(f"{name}: description {n}/4000{'' if n <= 4000 else '  TOO LONG'}")
sys.exit(0 if ok else 1)
