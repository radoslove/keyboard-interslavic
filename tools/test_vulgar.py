#!/usr/bin/env python3
"""Gate for the swearing lists (android-app/.../assets/vulgar_<lang>.txt, 2026-11-30).

While the swearing switch is off (the default) the keyboard neither offers nor
glides a word that matches its language's list. Two ways that goes wrong
silently, both checked here for every language:

* a list stops catching the swearing it was written for  -> MUST_HIT
* a list starts catching an ordinary word                -> MUST_MISS
  (each one below was caught by a draft once: `upotrijebio` "used" by a
  `jeb` with no anchor, `sramota` "shame" by `sra`, `muiere` "woman",
  `hoera` "hooray", `podebel` "plump", `сябар` "friend", `Schlamperei`,
  `chianti`, `follón`, `zoccoli`, `себе`, `obcuje`, `zakochuje`...)

Cyrillic words are written in Cyrillic and converted to the internal Latin
the wordlist is stored in, exactly as the lists were. Negative control, run
every time: a list with a catch-all pattern added must fail MUST_MISS, and an
empty list must fail MUST_HIT.

    python3 tools/test_vulgar.py
"""

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "android-app/app/src/main/assets"
sys.path.insert(0, str(ROOT / "tools"))
import build_cyrillic_wordlist as bcw  # noqa: E402
import build_mk_wordlist as bmk  # noqa: E402

TABLES = dict(bcw.TABLES)
TABLES["mk"] = bmk.TRANSLIT

MUST_HIT = {
    "pl": ["kurwa", "pierdolić", "zajebiście", "chuj", "pizda", "piździe", "gówno", "skurwysyn", "posrany", "ruchać", "kurewsko", "pedzio", "wydymać"],
    "en": ["fuck", "motherfucker", "bullshit", "asshole", "bitch", "cocksucker", "blowjob", "batshit"],
    "isv": ["jebati", "pizda", "kurva", "govno", "posrany", "mudak", "kurec"],
    "cs": ["kurva", "píča", "hovno", "srát", "zmrd", "zkurvený", "děvka", "kunda", "šoustat"],
    "sk": ["chuj", "sračka", "čurák", "skurvený", "prdel", "šukať"],
    "sl": ["drek", "srati", "pofukan"],
    "hr": ["jebati", "pička", "kurac", "govno", "sranje", "srati", "drolja", "seronja"],
    "bs": ["jebati", "kurva"],
    "sr": ["jebati", "kurva"],
    "de": ["ficken", "scheiße", "arschloch", "hurensohn", "wichser", "nutte", "schwuchtel"],
    "nl": ["neuken", "klootzak", "godverdomme", "kut", "flikker", "kloten"],
    "fr": ["putain", "merde", "connard", "enculé", "salope", "chier", "enfoiré", "salaud"],
    "it": ["cazzo", "minchia", "stronzo", "vaffanculo", "puttana", "coglione", "rompicoglioni", "pompino"],
    "es": ["puta", "joder", "coño", "mierda", "gilipollas", "follar", "polla", "puñeta"],
    "ro": ["pula", "pizda", "futut", "căcat", "curva", "pule", "târfă"],
    "nb": ["faen", "helvete", "jævla", "fitte", "knulle", "dritt", "jævel", "rævhøl", "fitta", "pule"],
    "isc": ["faen", "helvete", "jævla", "knulle", "jævel", "satans"],
    "da": ["fanden", "helvede", "lort", "kusse", "fisse", "kneppe", "røvhul", "pisse", "luder"],
    "sv": ["fan", "jävla", "helvete", "fitta", "knulla", "kuk", "skit", "hora", "rövhål"],
    "ru": ["хуй", "пизда", "ебать", "блядь", "сука", "говно", "трахнуть", "охуеть", "бля", "долбоёб"],
    "uk": ["хуй", "пизда", "сука", "лайно", "шлюха", "мудак", "бля"],
    "bg": ["путка", "курва", "ебан", "шибан", "еби"],
    "mk": ["ебам", "пичка", "курва", "гомно", "срање", "пизда", "сере", "еби"],
    "be": ["хуй", "сука"],
}
MUST_MISS = {
    "pl": ["zakochuje", "przesłuchuje", "dowcip", "ciotka", "ciotunia", "obcuje", "dupleks", "pedał", "kurs", "srebro", "ruchami", "uruchamia", "dymami", "ciułać"],
    "en": ["cock", "dick", "cocktail", "scunthorpe", "shitake", "class", "wankel"],
    "isv": ["sramota", "sram", "kurs", "upotrijebiti", "hljeb", "sravniti", "srasti", "sraka", "zasramiti", "strahuj"],
    "cs": ["kurs", "kohout", "srovnat", "kundera", "prcek", "smrdět"],
    "sk": ["kurs", "kohút", "smrdí", "smrdieť"],
    "sl": ["kurs", "serija", "srajca", "sram", "ritem"],
    "hr": ["upotrijebio", "hljeba", "serija", "kurs", "serum", "sram", "osramotiti", "mudar"],
    "bs": ["upotrijebio", "hljeba"],
    "sr": ["upotrijebio", "hljeba"],
    "de": ["marsch", "schlamperei", "fiktion", "hurra", "harsch", "schicken"],
    "nl": ["hoera", "lullig_", "kuttenberg_", "sleten", "kanker"],
    "fr": ["chianti", "consul", "concert", "chien", "bitume", "connaître", "salopette"],
    "it": ["zoccoli", "culto", "scopa", "merdiana", "cazzuola", "puttanesca", "figo", "fico"],
    "es": ["follón", "folleto", "disputa", "computadora", "follaje"],
    "ro": ["muiere", "viitor", "curs", "curat", "pulover", "curvatură", "cacatua"],
    "nb": ["horisont", "kukkeluku", "helvetesild", "drittlei", "pult"],
    "isc": ["horisont", "helvetesild", "fan", "pult"],
    "da": ["røver", "pistol", "piske", "knep", "skidt", "pikant", "kusine", "fiske", "helvedesild", "satanisk"],
    "sv": ["fanns", "fana", "fanatisk", "jävig", "horisont", "skitig", "rövare", "pissoar"],
    "ru": ["небо", "себя", "хлеб", "сравнение", "странный", "мудрый", "педикюр", "трахея", "бляха"],
    "uk": ["небо", "себе", "хліб", "лайнер", "трахея"],
    "bg": ["небе", "себе", "педалите", "лайнер", "пич", "духай"],
    "mk": ["небо", "курс", "подебел", "себе", "себастијан", "серена", "шупа", "посрамоти"],
    "be": ["неба", "сябе", "сябар"],
}


def internal(word, lang):
    t = TABLES.get(lang)
    if not t:
        return word
    return "".join(t.get(c, c) for c in word.lower())


def load(lang):
    lines = (ASSETS / f"vulgar_{lang}.txt").read_text(encoding="utf-8").splitlines()
    return [l.strip() for l in lines if l.strip() and not l.strip().startswith("#")]


def check(lang, pats):
    errs = []
    rx = re.compile("|".join(f"(?:{p})" for p in pats)) if pats else None
    hit = lambda w: bool(rx and rx.search(internal(w, lang).lower()))  # noqa: E731
    errs += [f"{lang}: misses {w!r}" for w in MUST_HIT.get(lang, []) if not hit(w)]
    errs += [f"{lang}: catches ordinary {w!r}" for w in MUST_MISS.get(lang, []) if hit(w)]
    return errs


def main():
    langs = sorted(p.stem.split("_", 1)[1] for p in ASSETS.glob("vulgar_*.txt"))
    errs = []
    for lang in langs:
        pats = load(lang)
        for p in pats:
            try:
                re.compile(p)
            except re.error as e:
                errs.append(f"{lang}: bad pattern {p!r}: {e}")
        errs += check(lang, pats)
    missing = sorted(set(MUST_HIT) - set(langs))
    errs += [f"{l}: no vulgar_{l}.txt" for l in missing]
    # Negative controls: a catch-all must trip MUST_MISS, an empty list MUST_HIT.
    neg_all = all(check(l, load(l) + ["."]) for l in langs if MUST_MISS.get(l))
    neg_empty = all(check(l, []) for l in langs if MUST_HIT.get(l))
    for e in errs:
        print("FAIL", e)
    if not neg_all:
        print("FAIL negative control: a catch-all pattern went unnoticed")
    if not neg_empty:
        print("FAIL negative control: an empty list went unnoticed")
    if errs or not (neg_all and neg_empty):
        sys.exit(1)
    print(f"ok vulgar: {len(langs)} languages, both negative controls fired")


if __name__ == "__main__":
    main()
