#!/usr/bin/env python3
"""Gate for the pronunciation tables (assets/ipa_<lang>.tsv, ipa_signs.tsv, roman_th.tsv).

* shape     every row is `word \\t ipa`, no empty cell, no space in the word,
            no word twice, NFC;
* alphabet  every character of an IPA cell is on the list in ipa_alphabet.py:
            the chart of the International Phonetic Association plus the
            named extras of the Polish Wiktionary - so no ASCII apostrophe,
            colon or g, no capitals or digits (SAMPA), no Greek but β θ χ,
            no Cyrillic; the Thai line with tones has its own short list;
* known     a short list of words keeps its known pronunciation (the pipeline
            still reads the source the same way);
* floor     no language lost more than a tenth of its words since FLOOR;
* signs     every sign has an example, the example's IPA contains the sign,
            and the example is a row of that language's table;
* roman     roman_th.tsv: three cells, a Thai word, Latin lines without Thai.

Negative control, run every time: each check is fed a broken copy and must
FAIL. A gate nobody has seen fail looks the same as a dead one.

    python3 tools/test_ipa.py
"""
import glob
import os
import sys
import unicodedata

import ipa_alphabet

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "android-app", "app", "src", "main", "assets")
GREEK_OK = set("βθχ")
KNOWN = {("pl", "czytać"): "ˈt͡ʃɨtat͡ɕ", ("pl", "woda"): "ˈvɔda", ("de", "Haus"): "haʊ̯s",
         ("en", "water"): "ˈwɔːtə", ("th", "ขอบคุณ"): "kʰɔ̀ːp.kʰun", ("th", "หนังสือ"): "nǎŋ.sɯ̌ː", ("fr", "tu"): "ty"}
FLOOR = {"de": 28756, "fr": 18240, "it": 17324, "es": 15267, "pl": 12024, "en": 10245,
         "ru": 2735, "hr": 2280, "nl": 1909, "th": 17000, "ro": 1221, "cs": 840}


def bad_char(ch):
    o = ord(ch)
    if ch in "':g\"@{}\\&%" or ch.isdigit() or "A" <= ch <= "Z":
        return True
    if 0x0400 <= o <= 0x04FF:
        return True
    if 0x0370 <= o <= 0x03FF and ch not in GREEK_OK:
        return True
    return False


def read(path):
    with open(path, encoding="utf-8") as f:
        return [line.rstrip("\n").split("\t") for line in f]


def check_table(lang, rows):
    errs, seen = [], set()
    for r in rows:
        if len(r) != 2 or not r[0] or not r[1] or " " in r[0]:
            errs.append(f"{lang}: shape {r!r}")
            continue
        if r[0] in seen:
            errs.append(f"{lang}: twice {r[0]}")
        seen.add(r[0])
        if unicodedata.normalize("NFC", r[1]) != r[1]:
            errs.append(f"{lang}: not NFC {r[0]}")
        b = [ch for ch in r[1] if bad_char(ch)] or ipa_alphabet.outside(r[1])
        if b:
            errs.append(f"{lang}: not IPA {r[0]} {r[1]} ({''.join(b)})")
    return errs


def check_known(tables):
    return [f"known: {l} {w} is {tables.get(l, {}).get(w)!r}, not {v!r}"
            for (l, w), v in KNOWN.items() if tables.get(l, {}).get(w) != v]


def check_floor(tables):
    return [f"floor: {l} has {len(tables.get(l, {}))}, floor {n}"
            for l, n in FLOOR.items() if len(tables.get(l, {})) < n * 0.9]


def check_signs(rows, tables):
    errs = []
    for r in rows:
        if len(r) != 2 or not r[0] or not r[1]:
            errs.append(f"signs: shape {r!r}")
            continue
        for part in r[1].split("|"):
            lang, _, rest = part.partition("=")
            word, _, ipa = rest.rpartition(":")
            if r[0] not in ipa:
                errs.append(f"signs: {r[0]} not in {part}")
            if tables.get(lang, {}).get(word if lang == "de" else word.lower()) != ipa:
                errs.append(f"signs: {part} is not a row of ipa_{lang}.tsv")
    return errs


def check_roman(rows):
    errs = []
    thai = lambda s: any(0x0E00 <= ord(c) <= 0x0E7F for c in s)
    for r in rows:
        if len(r) != 3 or not thai(r[0]) or not (r[1] or r[2]) or thai(r[1]) or thai(r[2]):
            errs.append(f"roman: {r!r}")
        elif ipa_alphabet.outside(r[1], ipa_alphabet.THAI_ROMAN):
            errs.append(f"roman: outside its alphabet {r[0]} {r[1]}")
    return errs


def main():
    raw, tables, errs = {}, {}, []
    for path in sorted(glob.glob(os.path.join(OUT, "ipa_*.tsv"))):
        name = os.path.basename(path)[4:-4]
        if name == "signs":
            continue
        raw[name] = read(path)
        tables[name] = {r[0]: r[1] for r in raw[name] if len(r) == 2}
        errs += check_table(name, raw[name])
    signs = read(os.path.join(OUT, "ipa_signs.tsv"))
    roman = read(os.path.join(OUT, "roman_th.tsv"))
    errs += check_known(tables) + check_floor(tables) + check_signs(signs, tables) + check_roman(roman)

    # Negative control: every check must catch its own kind of damage.
    dead = []
    for label, broken in [("sampa", [["test", "\"tEst@m@nt"]]), ("apostrophe", [["casa", "'kaza"]]),
                          ("greek", [["algo", "alγo"]]), ("cyrillic", [["на", "nа"]]),
                          ("off the chart", [["haute", "´ot"]]), ("twice", [["a", "a"], ["a", "a"]]), ("space", [["a b", "a"]]), ("shape", [["a"]])]:
        if not check_table("x", broken):
            dead.append(label)
    if not check_known({}):
        dead.append("known")
    if not check_floor({"de": {}}):
        dead.append("floor")
    if not check_signs([["ʃ", "pl=dom:dɔm"]], {"pl": {"dom": "dɔm"}}):
        dead.append("signs-contains")
    if not check_signs([["ʃ", "pl=już:juʃ"]], {"pl": {}}):
        dead.append("signs-row")
    if (not check_roman([["hello", "a", "b"]]) or not check_roman([["ไม่", "ไม่", ""]])
            or not check_roman([["ไม่", "mâi…", "mai"]])):
        dead.append("roman")
    for d in dead:
        errs.append(f"negative control did not fail: {d}")

    for e in errs[:40]:
        print("FAIL", e)
    if errs:
        print(f"{len(errs)} problems")
        sys.exit(1)
    print(f"ok   ipa: {len(tables)} languages, {sum(len(t) for t in tables.values())} words, "
          f"{len(signs)} signs, {len(roman)} Thai readings; negative control 13/13")


if __name__ == "__main__":
    main()
