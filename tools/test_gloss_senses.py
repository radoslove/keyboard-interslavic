#!/usr/bin/env python3
"""The gloss tables give ONE meaning per entry and no stress marks (261210).

Measured on the built assets, not on the builder:

  1. `gloss_pl.tsv`: every line's translations come from ONE sense of a Polish
     Wiktionary entry with that headword. Before 261210 each language took its
     own first translation, so `wystawa` said `shop window` in English and
     `Ausstellung` in German. A translation that is in none of the entry's
     senses was filled from the other direction and does not count.
  2. `gloss_ru|uk|be.tsv` and the ru/uk/be values in `gloss_pl.tsv`: no
     combining acute or grave (`ста́вити`).
  3. Every `gloss_<lang>.tsv` other than Polish: the gloss is one meaning, no
     `,` or `;` list.

Negative controls, run every time: a mixed-sense `wystawa` line, a stressed
`ста́вити` and a listed gloss must each be caught.

Usage:  python -X utf8 tools/test_gloss_senses.py   (about a minute: reads the dump)
"""
import gzip
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "android-app" / "app" / "src" / "main" / "assets"
SRC = ROOT / "dictionary" / "sources_wikt" / "pl-extract.jsonl.gz"
STRESS = re.compile("[́̀]")
STRESSED = ("ru", "uk", "be")
XLANGS = ["be", "bg", "bs", "cs", "de", "en", "es", "fr", "hr", "it", "mk", "nb", "nl", "ro",
          "ru", "sk", "sl", "sr", "uk"]


def norm(w):
    return STRESS.sub("", w.split(",")[0].strip())


def load_senses():
    """headword -> list of entries, each {lang: {word: set(sense)}}."""
    out = {}
    with gzip.open(SRC, "rt", encoding="utf-8") as f:
        for line in f:
            if '"lang_code": "pl"' not in line:
                continue
            d = json.loads(line)
            if d.get("lang_code") != "pl":
                continue
            e = {}
            # An entry with no table of its own was filled from the other
            # direction: nothing to check its line against, it passes.
            for t in d.get("translations", []):
                tl, tw = t.get("lang_code"), t.get("word", "")
                if tw:
                    e.setdefault(tl, {}).setdefault(norm(tw), set()).add(t.get("sense_index") or "")
            # Keyed the way the builder keys a line: the first form without
            # a space (a phrase's line starts with its first one-word form).
            keys = [d.get("word") or ""] + [x.get("form", "") for x in d.get("forms", [])]
            keys = [k for k in keys if k and " " not in k]
            if keys:
                out.setdefault(keys[0].lower(), []).append(e)
    return out


def mixed(lines, senses):
    """Lines whose known translations need more than one sense."""
    bad = []
    for line in lines:
        keys, _, val = line.partition("\t")
        head = keys.split(" ")[0]
        pairs = [p.split("=", 1) for p in val.split("|") if "=" in p]
        ok = False
        for e in senses.get(head, []):
            # A translation with no sense number cannot be placed: it fits any.
            sets = [e[l][w] for l, w in pairs if l in e and w in e[l] and "" not in e[l][w]]
            if not sets or set.intersection(*sets):
                ok = True
                break
        if not ok and senses.get(head):
            bad.append(line[:100])
    return bad


def stressed(lines, values_only):
    bad = []
    for line in lines:
        if values_only:
            vals = [p for p in line.partition("\t")[2].split("|") if p[:2] in STRESSED]
            if any(STRESS.search(v) for v in vals):
                bad.append(line[:100])
        elif STRESS.search(line):
            bad.append(line[:100])
    return bad


def listed(lines):
    return [l[:100] for l in lines if re.search(r"[,;]", l.partition("\t")[2])]


def read(lang):
    return (ASSETS / f"gloss_{lang}.tsv").read_text(encoding="utf-8").splitlines()


def main():
    senses = load_senses()
    pl = read("pl")
    fails = []
    m = mixed(pl, senses)
    s = stressed(pl, True)
    for lang in STRESSED:
        s += [f"{lang}: {x}" for x in stressed(read(lang), False)]
    li = []
    for lang in XLANGS:
        li += [f"{lang}: {x}" for x in listed(read(lang))]
    for name, rows in (("mixed senses", m), ("stress marks", s), ("listed glosses", li)):
        print(f"{name}: {len(rows)}")
        if rows:
            fails.append(f"{name}: {len(rows)}, e.g. {rows[:3]}")
    # Negative controls: each must be caught.
    if not mixed(["wystawa\ten=shop window|de=Ausstellung"], senses):
        fails.append("negative control: mixed-sense `wystawa` not caught")
    if not stressed(["stawiać\tuk=ста́вити"], True) or not stressed(["ста́вити\tstawiać"], False):
        fails.append("negative control: stressed `ста́вити` not caught")
    if not listed(["dom\tdom, budynek"]):
        fails.append("negative control: listed gloss not caught")
    if mixed(["wystawa\ten=exhibition|de=Ausstellung"], senses):
        fails.append("positive control: one-sense `wystawa` rejected")
    print(f"pl lines: {len(pl)}")
    if fails:
        print("gloss senses: FAIL\n  " + "\n  ".join(fails))
        sys.exit(1)
    print("gloss senses: PASS (3 negative controls caught, 1 positive passed)")


if __name__ == "__main__":
    main()
