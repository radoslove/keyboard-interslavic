#!/usr/bin/env python3
"""The Polish gloss table carries every verdict of dictionary/gloss_verdicts.tsv
and none of the shadow translations of abbreviations, names and letters (261210).

Measured on the built asset the way the app reads it: all lines of a key are
joined in file order and the first value per language wins.

  1. every `fix` row: the first value of `lang` for `word` is `target`, and
     `current` is gone from that word's lines;
  2. every `drop` row: `current` is gone from that word's lines;
  3. known shadows (`W` abbreviation: en `Kn`, de `B`; `ZA`: en `AS`;
     `Za`: en `Zech`; river `Tom`: ru `Томь`; letter `w`: en `w`) are gone;
  4. every overlay row names a reason, a source and a reviewer.

Negative controls, run every time: a table that still has `konto` ru
`банковский` first, and one with `w` en `Kn`, must each be rejected.

Usage:  python -X utf8 tools/test_gloss_verdicts.py
"""
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSET = ROOT / "android-app" / "app" / "src" / "main" / "assets" / "gloss_pl.tsv"
OVERLAY = ROOT / "dictionary" / "gloss_verdicts.tsv"
SHADOWS = [("w", "en", "Kn"), ("w", "de", "B"), ("za", "en", "AS"), ("za", "en", "Zech"),
           ("tom", "ru", "Томь"), ("w", "en", "w")]


def overlay():
    rows, bad = [], []
    for line in OVERLAY.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#") or line.startswith("word\t"):
            continue
        c = line.split("\t")
        if len(c) < 9 or not all(c[5:8]):
            bad.append(f"overlay row without reason/source/who: {c[:5]}")
            continue
        rows.append(c[:5])
    return rows, bad


def values(lines):
    """word -> list of (lang, value) in file order, as the app joins them."""
    out = {}
    for line in lines:
        keys, _, v = line.partition("\t")
        pairs = [p.split("=", 1) for p in v.split("|") if "=" in p]
        for k in keys.split(" "):
            out.setdefault(k, []).extend((l, w) for l, w in pairs)
    return out


def wrong(lines, rows):
    vals = values(lines)
    bad = []
    for word, lang, verdict, current, target in rows:
        got = [w for l, w in vals.get(word, []) if l == lang]
        if current in got:
            bad.append(f"{word} {lang}: `{current}` still there")
        if verdict == "fix" and (not got or got[0] != target):
            bad.append(f"{word} {lang}: first is {got[:1]}, want `{target}`")
    for word, lang, value in SHADOWS:
        if value in [w for l, w in vals.get(word, []) if l == lang]:
            bad.append(f"shadow {word} {lang}={value} still there")
    return bad


def main():
    rows, bad = overlay()
    lines = ASSET.read_text(encoding="utf-8").splitlines()
    bad += wrong(lines, rows)
    # Negative controls.
    if not wrong(["konto\tru=банковский"] + lines, rows):
        bad.append("negative control: `konto` ru `банковский` first was not caught")
    if not wrong(["w\ten=Kn"] + lines, rows):
        bad.append("negative control: shadow `w` en `Kn` was not caught")
    if bad:
        print("gloss verdicts: FAIL\n  " + "\n  ".join(bad))
        sys.exit(1)
    print(f"gloss verdicts: {len(rows)} overlay rows and {len(SHADOWS)} shadows ok, "
          "2 negative controls rejected")


if __name__ == "__main__":
    main()
