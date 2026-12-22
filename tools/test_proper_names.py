#!/usr/bin/env python3
"""Gate: proper names keep their capital, ordinary words stay lowercase (owner 261221).

Checks the SHIPPED lists (android-app assets, the artifact, not the source), one
table row per language. English has its own gate (`test_en_names.py`); the other
languages join this table as their lists get the capital step
(`tools/proper_case.py <lang>`: pl, nb, it, cs, sk, sl, hr, sr, bs, mk, bg, ru, uk, be, sv, da, ro, fr).

Per language:
* `cap`   - must be in the list with the capital (country, city, name);
* `lower` - ordinary words that share a spelling with a place or a name: must
            stay in the list lowercase;
* `no_cap` - of those, the ones that must NOT get a capitalised twin either
             (`dobra` -> village Dobra, `domu` -> Dom);
* `twins` - both spellings present, the lowercase first (news over-represents
            names, so the capital never outranks a word people type).

Negative control, run every time: the same checks on the list as committed
BEFORE the capital step (git, `BEFORE` below) must fail, and a copy of the
shipped list with one capital lowercased again must fail.

    python tools/test_proper_names.py
"""
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "android-app" / "app" / "src" / "main" / "assets"
# the lists as committed before the capital step (3.14.159)
BEFORE = {"pl": "5c64a1a", "nb": "5c64a1a", "it": "5c64a1a", "cs": "5c64a1a",
          "sk": "5c64a1a", "sl": "5c64a1a", "hr": "5c64a1a", "sr": "5c64a1a", "bs": "5c64a1a",
          "mk": "5c64a1a", "bg": "5c64a1a", "ru": "5c64a1a", "uk": "5c64a1a", "be": "5c64a1a",
          "sv": "5c64a1a", "da": "5c64a1a", "ro": "5c64a1a", "fr": "5c64a1a"}

TABLE = {
    "pl": {
        "cap": ["Polska", "Polsce", "Warszawa", "Warszawie", "Niemcy", "Ukraina", "Berlin",
                "Kraków", "Europa", "Łódź", "Katowicach", "Rzeszowie", "Afryki", "Jan", "Anna"],
        "lower": ["dobra", "domu", "góry", "górze", "pan", "koło", "puszczę", "polska", "łódź",
                  "las", "wola"],
        "no_cap": ["dobra", "domu", "koło", "pan", "las", "góry"],
        "twins": ["polska", "łódź", "górze", "puszczę"],
    },
    # Bokmål writes days and months lowercase; `finn` (find) and `time` (hour)
    # are ordinary words that also name people/papers: no capital twin.
    "nb": {
        "cap": ["Norge", "Norges", "Oslo", "Bergen", "Trondheim", "Sverige", "Danmark",
                "Europa", "Stockholm", "Olav"],
        "lower": ["hus", "mandag", "januar", "finn", "gud", "time", "tom", "norsk", "odd"],
        "no_cap": ["hus", "mandag", "januar", "norsk", "finn", "time"],
        "twins": [],
    },
    # Italian writes days and months lowercase; `angelo` (angel) stays a word.
    "it": {
        "cap": ["Roma", "Italia", "Milano", "Napoli", "Francia", "Germania", "Europa",
                "Maria", "Giovanni", "Polonia"],
        "lower": ["lunedì", "gennaio", "angelo", "casa", "dio", "natale"],
        "no_cap": ["lunedì", "gennaio", "casa", "angelo"],
        "twins": [],
    },
    # Czech writes days and months lowercase; `škoda` (pity), `no` (well) and
    # `dej` (give) are ordinary words even where Wikipedia writes Škoda.
    "cs": {
        "cap": ["Praha", "Praze", "Brno", "Brně", "Česko", "Česku", "Evropa", "Evropy",
                "Německo", "Německu", "Prahy", "Josef", "Jan", "Petr"],
        "lower": ["škoda", "no", "dej", "hele", "pondělí", "leden", "dům", "opatrný", "peru"],
        "no_cap": ["škoda", "no", "dej", "hele", "pondělí", "leden", "dům", "opatrný"],
        "twins": [],
    },
    # Slovak, Slovene, Croatian, Serbian (Latin), Bosnian: days and months lowercase.
    "sk": {
        "cap": ["Bratislava", "Bratislave", "Slovensko", "Slovensku", "Praha", "Košice"],
        "lower": ["pondelok", "január", "dom", "škoda"],
        "no_cap": ["pondelok", "január", "dom", "škoda"],
        "twins": [],
    },
    "sl": {
        "cap": ["Ljubljana", "Ljubljani", "Slovenija", "Sloveniji", "Maribor"],
        "lower": ["ponedeljek", "januar", "hiša"],
        "no_cap": ["ponedeljek", "januar", "hiša"],
        "twins": [],
    },
    "hr": {
        "cap": ["Zagreb", "Zagrebu", "Split", "Europe", "Sarajevo"],
        "lower": ["ponedjeljak", "siječanj", "kuća"],
        "no_cap": ["ponedjeljak", "siječanj", "kuća"],
        "twins": [],
    },
    "sr": {
        "cap": ["Beograd", "Beogradu", "Srbije", "Srbiji"],
        "lower": ["ponedeljak", "januar", "kuća"],
        "no_cap": ["ponedeljak", "januar", "kuća"],
        "twins": [],
    },
    "bs": {
        "cap": ["Sarajevo", "Sarajevu", "Bosna", "Bosne", "Španiju"],
        "lower": ["ponedjeljak", "januar", "kuća"],
        "no_cap": ["ponedjeljak", "januar", "kuća"],
        "twins": [],
    },
    # Cyrillic lists are kept in the internal Latin of each language (Москва = `Moskva`,
    # София = `Sofiq`); the keyboard carries the capital over to Cyrillic. Days, months lowercase.
    "mk": {
        "cap": ["Makedonija", "Skopje", "Ohrid", "Evropa"],
        "lower": ["ponedelnik", "januari", "kuḱa"],
        "no_cap": ["ponedelnik", "januari", "kuḱa"],
        "twins": [],
    },
    "bg": {
        "cap": ["Sofiq", "Bylgariq", "Ewropa"],
        "lower": ["ponedelnik", "qnuari", "kyŝa"],
        "no_cap": ["ponedelnik", "qnuari", "kyŝa"],
        "twins": [],
    },
    "ru": {
        "cap": ["Moskva", "Rossiq", "Rossii"],
        "lower": ["ponedelḃnik", "qnvarḃ", "dom"],
        "no_cap": ["ponedelḃnik", "qnvarḃ", "dom"],
        "twins": [],
    },
    "uk": {
        "cap": ["Kyïv", "Ukraïna", "Ukraïny"],
        "lower": ["ponedilok", "dim"],
        "no_cap": ["ponedilok", "dim"],
        "twins": [],
    },
    "be": {
        "cap": ["Minsk", "Belarusi", "Minsku"],
        "lower": ["panqdzelak", "dom"],
        "no_cap": ["panqdzelak", "dom"],
        "twins": [],
    },
    # Swedish, Danish, Romanian, French: days and months lowercase.
    "sv": {
        "cap": ["Sverige", "Stockholm", "Göteborgs", "Paris"],
        "lower": ["måndag", "januari", "hus"],
        "no_cap": ["måndag", "januari", "hus"],
        "twins": [],
    },
    "da": {
        "cap": ["Danmark", "Odense", "Aarhus", "London"],
        "lower": ["mandag", "januar", "hus"],
        "no_cap": ["mandag", "januar", "hus"],
        "twins": [],
    },
    "ro": {
        "cap": ["România", "Moldova", "Timișoara", "Sibiu"],
        "lower": ["luni", "ianuarie", "casă"],
        "no_cap": ["luni", "ianuarie", "casă"],
        "twins": [],
    },
    "fr": {
        "cap": ["Paris", "France", "Grenoble", "Lyon"],
        "lower": ["lundi", "janvier", "maison"],
        "no_cap": ["lundi", "janvier", "maison"],
        "twins": [],
    },
}


def freqs(text):
    f = {}
    for m in re.finditer(r"^\s*word=([^,]+),f=(\d+)", text, re.M):
        f.setdefault(m.group(1), int(m.group(2)))
    return f


def cap(w):
    return w[:1].upper() + w[1:]


def check(lang, f):
    t = TABLE[lang]
    bad = [f"{lang}: no capital: {w}" for w in t["cap"] if w not in f]
    bad += [f"{lang}: lowercase word lost: {w}" for w in t["lower"] if w not in f]
    bad += [f"{lang}: capital twin of an ordinary word: {cap(w)}" for w in t["no_cap"] if cap(w) in f]
    for w in t["twins"]:
        if w not in f or cap(w) not in f:
            bad.append(f"{lang}: twin missing: {w}/{cap(w)}")
        elif f[cap(w)] >= f[w]:
            bad.append(f"{lang}: capital outranks the word people type: {cap(w)} {f[cap(w)]} >= {w} {f[w]}")
    return bad


def main():
    failed = 0
    for lang in TABLE:
        text = (ASSETS / f"main_{lang}.combined").read_text(encoding="utf-8")
        bad = check(lang, freqs(text))
        for b in bad:
            print("FAIL", b)
        print(f"{lang}: {'PASS' if not bad else 'FAIL'} ({sum(len(v) for v in TABLE[lang].values())} checks)")
        failed += bool(bad)
        # negative control 1: the list before the capital step
        if lang in BEFORE:
            old = subprocess.run(["git", "-C", str(ROOT), "show",
                                  f"{BEFORE[lang]}:dictionary/main_{lang}.combined"],
                                 capture_output=True, text=True, encoding="utf-8").stdout
            n = len(check(lang, freqs(old)))
            print(f"{lang}: control (list before the step) {'FAILS as it must' if n else 'PASSES - gate is dead'} ({n})")
            failed += not n
        # negative control 2: one capital lowercased again
        w = TABLE[lang]["cap"][0]
        broken = re.sub(rf"^(\s*)word={re.escape(w)},", rf"\1word={w.lower()},", text, flags=re.M)
        n = len(check(lang, freqs(broken)))
        print(f"{lang}: control ({w} lowercased) {'FAILS as it must' if n else 'PASSES - gate is dead'}")
        failed += not n
    print("proper names:", "PASS" if not failed else f"FAIL ({failed})")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
