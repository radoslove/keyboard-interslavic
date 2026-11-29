#!/usr/bin/env python3
"""The gloss tables answer the common English words with their equivalent.

`where` came out as "o miejscu" (the context label written before a colon on
the Wiktionary page) and `you` as "często przed gerund" until 261129. The app
reads the FIRST line of a word, so that is what is checked here.

Negative control, run every time: the same check must REJECT a table that
still has the old first line for `where`.
"""

from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "android-app" / "app" / "src" / "main" / "assets"

EXPECT_EN = {
    "where": "gdzie", "when": "kiedy", "why": "dlaczego", "how": "jak",
    "who": "kto", "which": "który", "there": "tam", "here": "tu",
    "you": "ty", "is": "być", "are": "być", "was": "być", "were": "być",
}
# Entry counts measured 261129 after the fix; a rebuild may grow a table,
# a drop of more than 1 % means a filter started throwing words away.
MIN_ROWS = {"en": 20_400, "pl": 14_900, "de": 45_600, "uk": 28_700}


def first_lines(rows):
    first = {}
    for line in rows:
        keys, _, gloss = line.rstrip("\n").partition("\t")
        for k in keys.split(" "):
            first.setdefault(k, gloss)
    return first


def wrong(rows):
    first = first_lines(rows)
    return [f"{w}: {first.get(w)!r} (want {g!r})" for w, g in EXPECT_EN.items() if first.get(w) != g]


def main():
    bad = []
    en = (ASSETS / "gloss_en.tsv").read_text(encoding="utf-8").splitlines()
    bad += wrong(en)
    for lang, floor in MIN_ROWS.items():
        n = len((ASSETS / f"gloss_{lang}.tsv").read_text(encoding="utf-8").splitlines())
        if n < floor:
            bad.append(f"gloss_{lang}.tsv: {n} rows < {floor}")
    # Negative control: the old first line must be caught.
    if not wrong(["where\to miejscu"] + en):
        bad.append("negative control: the old `where` line was not caught")
    if bad:
        print("gloss: FAIL\n  " + "\n  ".join(bad))
        sys.exit(1)
    print(f"gloss: {len(EXPECT_EN)} words ok, row floors ok, negative control rejected")


if __name__ == "__main__":
    main()
