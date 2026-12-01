#!/usr/bin/env python3
"""Gate for the runic rows of the keyboard (2026-11-29).

Checks, row by row:

* canon      the Kotlin table equals the canon in docs/runic-table-<lang>.md
             (every row a language types in is listed in that language's file);
* complete   every letter a-z æ ø å ä ö has runes in every row;
* block      every rune is in U+16A0-U+16EA (Unicode 3.0; the Franks Casket
             runes U+16F1-U+16F8 came with Unicode 7.0 and are kept out);
* shared     a rune shared by two letters is on the row's allowed list -
             a new collision is a typo, not a variant;
* back       every single rune a row writes has a letter in BACK_ORDER, so
             text the keyboard did not write reads back as letters;
* labels     the row labels differ from each other;
* holds      the futhorc's held runes (Runes.FUTHORC_HOLDS) equal the canon's
             "Holds" table, are in the block, and none of them is already a
             letter's rune in that row (it would be the same sign twice);
* parity     Kotlin and Swift tables, labels and back orders are identical for
             every row both have; a row only Kotlin has must be listed in
             IOS_PENDING (and the gate fails once Swift has it but differs).

Negative control, run every time: each check is fed a broken copy (a letter
removed, a rune outside the block, a new collision, a missing back letter, a
duplicate label, Kotlin and Swift apart, code and canon apart) and must FAIL.
A gate nobody has seen fail looks the same as a dead one.

    python3 tools/test_runes.py
"""

import copy
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
KT = ROOT / "android-app/app/src/main/kotlin/com/radoslove/interslavic/Runes.kt"
SWIFT = ROOT / "ios/Keyboard/Runes.swift"
DOCS = ROOT / "docs"

LETTERS = "abcdefghijklmnopqrstuvwxyzæøåäö"
ROWS = ["elder", "young", "medieval", "futhorc"]
# Rows the language TYPES in (Runes.rows); its canon file must list them.
LANG_ROWS = {"nb": ["elder", "young", "medieval"], "en": ["elder", "futhorc"]}
# Rows Android has and iOS does not yet: the iOS port is due.
IOS_PENDING = {"futhorc"}
# Runes a row may give to more than one letter, and to exactly which letters.
SHARED = {
    "elder": {"ᚲ": "ckq", "ᚢ": "uy", "ᚹ": "vw", "ᚨᛖ": "æä", "ᛟᛖ": "øö"},
    "young": {"ᛁ": "eij", "ᚴ": "cgkqx", "ᛏ": "dt", "ᛒ": "bp", "ᚢ": "uvwyøö",
              "ᛋ": "sz", "ᛅ": "aæä", "ᚬ": "oå"},
    "medieval": {"ᛁ": "ij", "ᛅ": "æä", "ᚯ": "øö"},
    "futhorc": {"ᚫ": "æä", "ᚯ": "øö"},
}


def kt_data(src):
    tables = {}
    for r in ROWS:
        m = re.search(r"private val " + r.upper() + r" = mapOf\((.*?)\n    \)", src, re.S)
        if m:
            tables[r] = dict(re.findall(r"'(.)' to \"([^\"]+)\"", m.group(1)))
    labels = {r.lower(): v for r, v in re.findall(r"Row\.([A-Z]+) -> \"([^\"]+)\"", src)}
    back = {r.lower(): v for r, v in re.findall(r"Row\.([A-Z]+) to \"([^\"]+)\"", src)}
    holds = {}
    m = re.search(r"private val FUTHORC_HOLDS = mapOf\((.*?)\n    \)", src, re.S)
    if m:
        for k, lst in re.findall(r"'(.)' to listOf\(([^)]*)\)", m.group(1)):
            holds[k] = re.findall(r'"([^"]+)"', lst)
    return {"tables": tables, "labels": labels, "back": back, "holds": holds}


def swift_data(src):
    tables = {}
    for r in ROWS:
        m = re.search(r"private static let " + r + r": \[Character: String\] = \[(.*?)\n    \]", src, re.S)
        if m:
            tables[r] = dict(re.findall(r"\"(.)\": \"([^\"]+)\"", m.group(1)))
    labels = dict(re.findall(r"case \.([a-z]+): return \"([^\"]+)\"", src))
    back = dict(re.findall(r"\.([a-z]+): \"([^\"]+)\"", src))
    return {"tables": tables, "labels": labels, "back": back}


def canon_data(texts):
    """{lang: {row: table}} from the docs."""
    out = {}
    for lang, text in texts.items():
        rows = {}
        for part in re.split(r"^## Row `", text, flags=re.M)[1:]:
            name = part.split("`", 1)[0]
            body = part.split("\n## ", 1)[0]   # the row's own table, not the Holds after it
            rows[name] = dict(re.findall(r"^\| (\S) \| (\S+) \| U\+", body, re.M))
        for part in re.split(r"^## Holds `", text, flags=re.M)[1:]:
            name = part.split("`", 1)[0]
            h = {}
            for k, r in re.findall(r"^\| (\S) \| (\S) \| U\+", part.split("\n## ", 1)[0], re.M):
                h.setdefault(k, []).append(r)
            rows["holds_" + name] = h
        out[lang] = rows
    return out


def check(kt, sw, canon):
    errs = []
    t = kt["tables"]
    for r in ROWS:
        if r not in t:
            errs.append(f"kotlin: row {r} missing")
    for r, tab in t.items():
        for ch in LETTERS:
            if ch not in tab:
                errs.append(f"complete {r}: no rune for {ch}")
        for ch, runes in tab.items():
            for c in runes:
                if not 0x16A0 <= ord(c) <= 0x16EA:
                    errs.append(f"block {r}: {ch} -> U+{ord(c):04X}")
        by = {}
        for ch, runes in tab.items():
            by.setdefault(runes, []).append(ch)
        allowed = SHARED.get(r, {})
        for runes, chs in by.items():
            if len(chs) > 1 and "".join(sorted(chs)) != "".join(sorted(allowed.get(runes, ""))):
                errs.append(f"shared {r}: {runes} = {''.join(sorted(chs))} not allowed")
        order = kt["back"].get(r, "")
        for runes in {v for v in tab.values() if len(v) == 1}:
            if not any(tab.get(k) == runes for k in order):
                errs.append(f"back {r}: {runes} reads back as nothing")
    labs = [kt["labels"].get(r) for r in ROWS]
    if None in labs or len(set(labs)) != len(labs):
        errs.append(f"labels: {labs}")
    for lang, rows in LANG_ROWS.items():
        for r in rows:
            c = canon.get(lang, {}).get(r)
            if c is None:
                errs.append(f"canon {lang}: row {r} not in docs/runic-table-{lang}.md")
            elif c != t.get(r):
                diff = sorted(k for k in set(c) | set(t.get(r, {})) if c.get(k) != t.get(r, {}).get(k))
                errs.append(f"canon {lang} {r}: code differs at {''.join(diff)}")
    holds = kt.get("holds", {})
    if holds != canon.get("en", {}).get("holds_futhorc"):
        errs.append(f"holds: kotlin {holds} != canon {canon.get('en', {}).get('holds_futhorc')}")
    letter_runes = set(t.get("futhorc", {}).values())
    for k, runes in holds.items():
        for h in runes:
            if len(h) != 1 or not 0x16A0 <= ord(h) <= 0x16EA:
                errs.append(f"holds block: {k} -> {h!r}")
            if h in letter_runes:
                errs.append(f"holds: {h} under {k} is already a letter's rune in futhorc")
    for r in ROWS:
        if r not in sw["tables"]:
            if r not in IOS_PENDING:
                errs.append(f"parity: swift has no row {r}")
            continue
        if sw["tables"][r] != t.get(r):
            errs.append(f"parity {r}: swift table differs from kotlin")
        if sw["labels"].get(r) != kt["labels"].get(r):
            errs.append(f"parity {r}: label differs")
        if sw["back"].get(r) != kt["back"].get(r):
            errs.append(f"parity {r}: back order differs")
    return errs


def negative(kt, sw, canon):
    """Each mutation must make check() fail; returns the ones that did not."""
    def m_remove(k, s, c): del k["tables"]["futhorc"]["q"]
    def m_block(k, s, c): k["tables"]["futhorc"]["q"] = "ᛴ"
    def m_collide(k, s, c): k["tables"]["futhorc"]["v"] = "ᚠ"
    def m_back(k, s, c): k["back"]["futhorc"] = k["back"]["futhorc"].replace("a", "")
    def m_label(k, s, c): k["labels"]["futhorc"] = k["labels"]["young"]
    def m_parity(k, s, c): s["tables"]["elder"]["j"] = "ᛄ"
    def m_canon(k, s, c): c["en"]["futhorc"]["j"] = "ᛄ"
    def m_pending(k, s, c): s["tables"]["futhorc"] = dict(k["tables"]["futhorc"], j="ᛄ")
    def m_hold_canon(k, s, c): k["holds"]["t"] = ["ᛞ"]
    def m_hold_dup(k, s, c):
        k["holds"]["a"] = ["ᚪ"]
        c["en"]["holds_futhorc"]["a"] = ["ᚪ"]
    missed = []
    for f in (m_remove, m_block, m_collide, m_back, m_label, m_parity, m_canon, m_pending,
              m_hold_canon, m_hold_dup):
        k, s, c = copy.deepcopy(kt), copy.deepcopy(sw), copy.deepcopy(canon)
        f(k, s, c)
        if not check(k, s, c):
            missed.append(f.__name__)
    return missed


def main():
    kt = kt_data(KT.read_text(encoding="utf-8"))
    sw = swift_data(SWIFT.read_text(encoding="utf-8"))
    canon = canon_data({l: (DOCS / f"runic-table-{l}.md").read_text(encoding="utf-8") for l in LANG_ROWS})
    errs = check(kt, sw, canon)
    missed = negative(kt, sw, canon)
    for e in errs:
        print("FAIL", e)
    for m in missed:
        print("FAIL negative control did not fire:", m)
    pend = sorted(r for r in IOS_PENDING if r not in sw["tables"])
    if pend:
        print("note: iOS still lacks", ", ".join(pend), "(port due on iOS)")
    if errs or missed:
        sys.exit(1)
    print(f"ok runes: {len(kt['tables'])} rows, canon {sorted(LANG_ROWS)}, 10/10 negative controls fired, "
          f"{sum(map(len, kt['holds'].values()))} held runes")


if __name__ == "__main__":
    main()
