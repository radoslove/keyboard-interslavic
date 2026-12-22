#!/usr/bin/env python3
"""Proper names with their capital (owner 261221), from case-preserving news text.

    python3 tools/proper_case.py pl          # after the list is built, before apply_verdicts.py
    python3 tools/proper_case.py nb --dry    # counts and samples, nothing written

Which spellings are names ("the oracle"): Polish - PoliMorf forms with a capital;
other languages - their hunspell read with ONLY its capitalised entries (a copy
of the .dic in a temporary folder), so `Oslo`, `Norges`, `Warszawie` pass and
a sentence-initial `Hus` does not. The corpus is the language's Leipzig corpus
in `dictionary/sources_<lang>/` (the folder whose name starts with the ISO 639-3
code, e.g. `pol_news_2023_1M`, `nob_…`).

Polish, measured 261221:

`build_pl_wordlist.py` takes the lowercase spelling whenever PoliMorf has both
(`warszawa` = a car, `polska` = an adjective, `niemcy` <- `niemiec`), so the
capital never reached the list. PoliMorf's own tags cannot decide it: its
`geograficzna` names villages `Dobra`, `Dom`, `Koło`, `Góra`, `Wola` (tried and
rejected 261221). What decides is how often each spelling is written INSIDE a
sentence in real text: Leipzig Corpora Collection `pol_news_2023_1M`
(CC BY 4.0, sentences file; the first word of a sentence and every word after
`. ! ? :` or an opening quote is skipped, as in `leipzig_mid_de()`).

Only spellings PoliMorf has with a capital are considered. For a lowercase form
in the list whose capital is written in `share` of the mid-sentence uses:

* share >= REPLACE_SHARE and at least REPLACE_MIN capital uses -> the line
  becomes the capital (`warszawa` -> `Warszawa`, `niemcy` -> `Niemcy`);
* share >= TWIN_SHARE (or the replace share on too few uses) -> the capital is
  added as a twin right below, one point lower. The lowercase keeps first place:
  news over-represents names (`górze` 89 % capital from "Zielona Góra",
  `puszczę` 89 % from "Puszcza Białowieska"), so the capital never outranks
  a word people type (`polska` / `Polska`, `łódź` / `Łódź`);
* below that nothing changes (`dobra` 3 %, `dom` 21 %, `koło` 7 %, `pan` 20 %).

Names missing from the list altogether (capital >= REPLACE_SHARE, at least
RESTORE_MIN uses, e.g. `Katowicach`, `Rzeszowie`) come back with the frequency
of names already in the list equally common in the corpus, minus
RESTORED_NAME_PENALTY, as in
English. Run twice, the second run changes nothing.
"""

import gzip
import math
import re
import shutil
import statistics
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DICT = ROOT / "dictionary"
ISO3 = {"pl": "pol", "nb": "nob", "it": "ita", "cs": "ces", "sk": "slk", "sl": "slv",
        "hr": "hrv", "sr": "srp", "bs": "bos", "sv": "swe", "da": "dan", "ro": "ron",
        "fr": "fra", "mk": "mkd", "bg": "bul", "ru": "rus", "uk": "ukr", "be": "bel"}
HUNSPELL = {"nb": "sources_nb/nb_NO", "it": "sources_it/it_IT", "cs": "sources_cs/cs_CZ",
            "sk": "sources_sk/sk_SK", "sl": "sources_sl/sl_SI", "hr": "sources_hr/hr_HR",
            "sr": "sources_sr/sr-Latn", "bs": "sources_bs/bs_BA", "mk": "sources_mk/mk_MK",
            "bg": "sources_bg/bg", "ru": "sources_ru/ru", "uk": "sources_uk/uk", "be": "sources_be/be",
            "sv": "sources_sv/sv_SE", "da": "sources_da/da_DK", "ro": "sources_ro/ro", "fr": "sources_fr/fr"}

REPLACE_SHARE = 0.95
REPLACE_MIN = 20
TWIN_SHARE = 0.5
TWIN_MIN = 5
RESTORE_MIN = 50
RESTORED_NAME_PENALTY = 20
LEAD_SHARE = 0.99
LEAD_MIN = 100
NAME_REFS_MIN = 30
NAME_OFFSET = 14
# English words that hunspell knows as parts of names (`New` York, `South` Wales):
# never restored on their own. A list, not the English wordlist: that one has
# `maria` lowercase too (it 261221 lost `Maria` to it).
ENGLISH_PARTS = {"new", "south", "north", "east", "west", "old", "great", "united", "royal",
                 "city", "saint", "upper", "lower", "little", "big", "red", "black", "white",
                 "green", "blue", "king", "queen", "prince", "princess", "lord", "lady", "sir",
                 "street", "park", "river", "lake", "mount", "island", "bay", "beach", "valley",
                 "hill", "fort", "club", "the", "of", "and", "national", "state", "states",
                 "university", "college", "school", "hall", "house", "world", "star", "wars"}

TOK = re.compile(r"[.!?:\"„”“»«(]|[^\W\d_]+(?:-[^\W\d_]+)*")
LINE = re.compile(r"^(\s*)word=([^,]+),f=(\d+)(.*)$")


def cap(w):
    return w[:1].upper() + w[1:]


def corpus(lang):
    src = DICT / f"sources_{lang}"
    dirs = sorted(d for d in src.glob(f"{ISO3[lang]}*") if d.is_dir())
    if not dirs:
        sys.exit(f"missing Leipzig corpus in {src} (see its README.md)")
    d = dirs[0]
    return d / f"{d.name}-sentences.txt", d / f"{d.name}-words.txt"


def mid_counts(sent):
    """lowercase -> [lowercase, capitalised] uses inside sentences."""
    out = {}
    with sent.open(encoding="utf-8") as f:
        for line in f:
            start = True
            for m in TOK.finditer(line.split("\t", 1)[-1]):
                w = m.group()
                if not w[0].isalpha():
                    start = True
                    continue
                if start:
                    start = False
                    continue
                low = w.lower()
                if w == low:
                    slot = 0
                elif w == cap(low):
                    slot = 1
                else:
                    continue
                c = out.get(low)
                if c is None:
                    c = out[low] = [0, 0]
                c[slot] += 1
    return out


def morf_capitals():
    caps = set()
    with gzip.open(DICT / "sources_pl/PoliMorf-0.6.7.tab.gz", "rt", encoding="utf-8") as f:
        for line in f:
            form = line.split("\t", 1)[0]
            if form[:1].isupper() and form[1:] == form[1:].lower():
                caps.add(form)
    return caps


class HunspellNames:
    """`w in names`: hunspell built from the capitalised .dic entries only."""
    def __init__(self, base, genitive=False, script=lambda w: w):
        self.genitive = genitive
        self.script = script
        from spylls.hunspell import Dictionary
        self.tmp = tempfile.mkdtemp()
        enc = "utf-8"       # sl_SI is ISO-8859-2: the encoding is the .aff's SET line
        for l in (DICT / f"{base}.aff").read_text(encoding="latin-1").splitlines():
            if l.startswith("SET "):
                enc = l.split()[1]
                break
        dic = [l for l in (DICT / f"{base}.dic").read_text(encoding=enc).splitlines()[1:]
               if l[:1].isupper()]
        (Path(self.tmp) / "x.dic").write_text(f"{len(dic)}\n" + "\n".join(dic) + "\n", encoding=enc)
        shutil.copyfile(DICT / f"{base}.aff", Path(self.tmp) / "x.aff")
        self.d = Dictionary.from_files(str(Path(self.tmp) / "x"))
        self.memo = {}

    def __contains__(self, w):
        if w not in self.memo:
            try:
                ok = bool(self.d.lookup(self.script(w))) and w[:1].isupper()
                # Scandinavian genitive -s on a name (`Bergens`, `Norges`): the
                # nb_NO affix rules lack it, as build_nb_wordlist.py notes.
                if not ok and self.genitive and w.endswith("s") and len(w) > 3:
                    ok = bool(self.d.lookup(self.script(w[:-1])))
            except Exception:
                ok = False
            self.memo[w] = ok
        return self.memo[w]


def to_script(lang):
    """Cyrillic lists are kept in an internal Latin (bg `w` = в, ru `hto` = что);
    hunspell speaks Cyrillic, so a form is turned back before it is looked up.
    The corpus folder of these languages is already in the internal Latin."""
    sys.path.insert(0, str(ROOT / "tools"))
    from cross_leak import TO_CYR
    if lang not in TO_CYR:
        return lambda w: w
    t = TO_CYR[lang]
    return lambda w: "".join((t.get(ch.lower(), ch).upper() if ch != ch.lower()
                              else t.get(ch, ch)) for ch in w)


def common_word(lang):
    """lowercase is an ordinary word of the language: never replaced, only
    given a capital twin (`finn` = find, not only the name Finn)."""
    if lang == "pl":
        return lambda w: False          # PoliMorf decided already (pl measured 261221)
    from spylls.hunspell import Dictionary
    d = Dictionary.from_files(str(DICT / HUNSPELL[lang]))
    memo = {}
    script = to_script(lang)

    def look(w):
        if w not in memo:
            try:
                memo[w] = bool(d.lookup(script(w)))
            except Exception:
                memo[w] = False
        return memo[w]
    return look


def oracle(lang):
    return morf_capitals() if lang == "pl" else HunspellNames(HUNSPELL[lang], lang in ("nb", "da", "sv"),
                                                          to_script(lang))


def corpus_totals(words):
    tot = {}
    with words.open(encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) >= 3:
                tot[p[1].lower()] = tot.get(p[1].lower(), 0) + int(p[2])
    return tot


def decide(lines, mid, caps, tot, common=lambda w: False, scale=1.0):
    have = {}
    for i, l in enumerate(lines):
        m = LINE.match(l)
        if m:
            have.setdefault(m.group(2), i)
    replace, twins, lead = {}, {}, {}
    for w, i in have.items():
        if w != w.lower() or cap(w) in have or cap(w) not in caps:
            continue
        a, b = mid.get(w, (0, 0))
        if b < TWIN_MIN * scale:
            continue
        share = b / (a + b)
        if share >= REPLACE_SHARE and b >= REPLACE_MIN * scale and not common(w):
            replace[w] = (a, b)
        elif share >= LEAD_SHARE and b >= LEAD_MIN * scale and common(w):
            # hunspell also knows the lowercase (`peru` = to the pen, nb `odd`),
            # but the text writes the name: capital first, lowercase one lower
            lead[w] = (a, b)
        elif (share >= TWIN_SHARE or share >= REPLACE_SHARE) and not common(w):
            # an ordinary word gets no capital twin either: Wikipedia has
            # little everyday text, so `dej`, `škoda`, `no` (cs) and `finn` (nb)
            # read as names there. Polish decides by PoliMorf (common = never).
            twins[w] = (a, b)
    # frequency of a restored name: NAMES already in the list (capitalised, or
    # capitalised now) equally common in the corpus. Ordinary words gave
    # `Katowicach` 136 above `Warszawa` 103: news over-represents names.
    by_count = sorted((tot[w.lower()], int(LINE.match(lines[i]).group(3)))
                      for w, i in have.items()
                      if (w != w.lower() or w in replace) and tot.get(w.lower(), 0) > 0)
    offset = 0
    if len(by_count) < NAME_REFS_MIN:
        # a list with (almost) no names yet (it: 0): ordinary words equally
        # common in the corpus, minus what they overshoot names by
        # (median 14 on 16 785 Polish names already in the list, 261221)
        by_count = sorted((tot[w], int(LINE.match(lines[i]).group(3)))
                          for w, i in have.items() if w == w.lower() and tot.get(w, 0) > 0)
        offset = NAME_OFFSET
    english = ENGLISH_PARTS
    restore = {}
    for low, (a, b) in mid.items():
        c = cap(low)
        if low in have or c in have or b < RESTORE_MIN * scale or b / (a + b) < REPLACE_SHARE or c not in caps:
            continue
        if low in english:
            continue   # `New`, `South` from "New York", "South Wales": English words
        if len(low) < 3:
            continue   # `J`, `Kr` from "J. Kennedy", "pred Kr.": abbreviations
        if re.match(r"[ivxlc]+-", low):
            continue   # ro `V-lea` ("secolul al V-lea"): a Roman numeral, not a name
        n = tot.get(low, b)
        near = [f for t, f in by_count if 0.9 * n <= t <= 1.1 * n]
        if len(near) < 3:
            # few names that common (nb `Norge`): the 7 closest on a log scale
            near = [f for _, f in sorted(by_count, key=lambda r: abs(math.log(r[0] / n)))[:7]] or [60]
        restore[c] = max(1, int(statistics.median(near)) - offset - RESTORED_NAME_PENALTY)
    return have, replace, twins, lead, restore


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if len(args) != 1 or args[0] not in ISO3:
        sys.exit(f"usage: proper_case.py <lang> [--dry], lang in {sorted(ISO3)}")
    lang = args[0]
    dry = "--dry" in sys.argv
    LIST = DICT / f"main_{lang}.combined"
    ASSET = ROOT / f"android-app/app/src/main/assets/main_{lang}.combined"
    sent, words = corpus(lang)
    lines = LIST.read_text(encoding="utf-8").split("\n")
    mid = mid_counts(sent)
    # thresholds were set on a 1M-sentence corpus (pl); a bigger corpus scales them
    with sent.open(encoding="utf-8") as f:
        scale = max(1.0, sum(1 for _ in f) / 1_000_000)
    have, replace, twins, lead, restore = decide(lines, mid, oracle(lang), corpus_totals(words),
                                           common_word(lang), scale)
    out = []
    for l in lines:
        m = LINE.match(l)
        if not m:
            out.append(l)
            continue
        pad, w, f, tail = m.groups()
        if w in replace:
            out.append(f"{pad}word={cap(w)},f={f}{tail}")
        elif w in lead:
            out.append(f"{pad}word={cap(w)},f={f}{tail}")
            out.append(f"{pad}word={w},f={max(1, int(f) - 1)}{tail}")
        else:
            out.append(l)
            if w in twins:
                out.append(f"{pad}word={cap(w)},f={max(1, int(f) - 1)}{tail}")
    while out and out[-1] == "":
        out.pop()
    # AOSP lists (de, en, isv, nb) indent every entry with a space: same here
    pads = [LINE.match(l).group(1) for l in lines if LINE.match(l)]
    pad = max(set(pads), key=pads.count) if pads else ""
    out += [f"{pad}word={w},f={f}" for w, f in sorted(restore.items(), key=lambda x: (-x[1], x[0]))]
    print(f"{lang} (corpus x{scale:.1f}) proper names: {len(replace):,} capitalised, {len(twins):,} twins, "
          f"{len(lead):,} capital-first twins, "
          f"{len(restore):,} restored")
    if dry:
        for name, d in (("replace", replace), ("twins", twins)):
            top = sorted(d, key=lambda w: -int(LINE.match(lines[have[w]]).group(3)))[:25]
            print(f"  {name}: " + " ".join(top))
        print("  restored: " + " ".join(sorted(restore, key=lambda w: -restore[w])[:25]))
        return
    LIST.write_text("\n".join(out) + "\n", encoding="utf-8", newline="\n")
    if ASSET.parent.exists():
        shutil.copyfile(LIST, ASSET)


if __name__ == "__main__":
    main()
