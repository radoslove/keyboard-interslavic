"""Second voice for pending leak verdicts from kaikki (en.wiktionary) dumps.

For each pending remove/fix verdict (pending_medium.tsv) say:
  ZA      - Wiktionary ties the form only to the neighbour's variety (label), or the
            form is absent from the own-language dump but present in the neighbour's
  PRZECIW - Wiktionary has the form as neutral (no regional label) or as the own variety
  BRAK    - form not in the dumps, no voice
Usage: python -X utf8 wikt_sieve.py <sources_wikt dir> <pending.tsv> <out.tsv> [--selftest]
"""
import gzip, json, sys, unicodedata
from pathlib import Path

GEO = {"Croatia", "Serbia", "Bosnia", "Montenegro"}
DIAL = {"Ekavian", "Ijekavian", "Ikavian", "Kajkavian", "Chakavian", "Torlakian"}
ALL = "ALL"
VOWELS = set("aeiouAEIOUrRаеиоуАЕИОУ")
TONE = {0x300, 0x301, 0x302, 0x303, 0x304, 0x306, 0x30F, 0x311}


def norm(s):
    out = []
    for ch in unicodedata.normalize("NFD", s.lower()):
        if ord(ch) in TONE and out and out[-1] in VOWELS:
            if ord(ch) == 0x306 and out[-1] == "и":   # й
                out.append(ch)
            continue
        out.append(ch)
    return unicodedata.normalize("NFC", "".join(out))


def surfaces(r, g, d):
    """(surface, geo, dial); an alternative form carries its own label or is skipped."""
    yield r["word"], g, d
    for f in r.get("forms", []):
        t = set(f.get("tags", []))
        if t & {"table-tags", "inflection-template", "romanization"}:
            continue
        if "alternative" in t:
            fg, fd = t & GEO, t & DIAL
            if fg or fd:
                yield f.get("form", ""), (fg or ALL), (fd or ALL)
            continue
        yield f.get("form", ""), g, d


def sense_set(s, dim):
    t = set(s.get("tags", [])) & dim
    return t if t else ALL


def entry_set(r, dim):
    senses = [s for s in r.get("senses", []) if "form-of" not in s.get("tags", [])]
    if not senses:
        return None                     # pure form-of entry: carries no label
    acc = None
    for s in senses:
        ss = sense_set(s, dim)
        if ss == ALL:
            return ALL                  # one neutral sense makes the entry neutral
        acc = ss if acc is None else acc | ss
    return acc


def index(path):
    idx = {}
    for line in gzip.open(path, "rt", encoding="utf-8"):
        r = json.loads(line)
        g, d = entry_set(r, GEO), entry_set(r, DIAL)
        for w, sg, sd in surfaces(r, g, d):
            if w:
                idx.setdefault(norm(w), []).append((sg, sd))
    return idx


def union(vals):
    vals = [v for v in vals if v is not None]
    if not vals:
        return None
    if any(v == ALL for v in vals):
        return ALL
    return set().union(*vals)


def sh_voice(lang, word, sh):
    hits = sh.get(norm(word))
    if not hits:
        return "BRAK", "nie ma w zrzucie sh"
    geo, dial = union(h[0] for h in hits), union(h[1] for h in hits)
    desc = f"geo={'-' if geo is None else ('neutralne' if geo == ALL else '/'.join(sorted(geo)))}" \
           f" dial={'-' if dial is None else ('neutralne' if dial == ALL else '/'.join(sorted(dial)))}"
    if geo is None and dial is None:
        return "BRAK", "tylko hasło form-of, bez etykiety"
    own = {"hr": "Croatia", "sr": "Serbia", "bs": "Bosnia"}[lang]
    if lang in ("hr", "bs") and dial not in (None, ALL) and dial <= {"Ekavian"}:
        return "ZA", desc
    if lang == "sr" and dial not in (None, ALL) and dial <= {"Kajkavian", "Chakavian", "Ikavian"}:
        return "ZA", desc
    if geo not in (None, ALL) and own not in geo:
        return "ZA", desc
    return "PRZECIW", desc


def presence_voice(word, own, neigh, own_name, neigh_name):
    n = norm(word)
    a, b = n in own, n in neigh
    if not a and b:
        return "ZA", f"brak w {own_name}, jest w {neigh_name}"
    if a:
        return "PRZECIW", f"jest w {own_name}"
    return "BRAK", "nie ma w żadnym zrzucie"


def selftest(sh):
    cases = [("hr", "pozorište", "ZA"), ("hr", "fabrika", "ZA"), ("hr", "mleko", "ZA"),
             ("hr", "kazalište", "PRZECIW"), ("hr", "nešto", "PRZECIW"),   # negative controls
             ("sr", "kazalište", "ZA"), ("sr", "pozorište", "PRZECIW"),
             ("bs", "hleb", "ZA"), ("bs", "mlijeko", "PRZECIW")]
    bad = 0
    for lang, w, exp in cases:
        got = sh_voice(lang, w, sh)[0]
        print(f"{'OK ' if got == exp else 'BAD'} {lang} {w}: {got} (oczekiwane {exp})")
        bad += got != exp
    return bad


def main():
    src, pending, out = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    sh = index(src / "en-SerboCroatian.jsonl.gz")
    if "--selftest" in sys.argv:
        sys.exit(1 if selftest(sh) else 0)
    dumps = {k: index(src / f"en-{v}.jsonl.gz") for k, v in
             {"sk": "Slovak", "cs": "Czech", "mk": "Macedonian", "bg": "Bulgarian"}.items()}
    lines = [l for l in pending.read_text(encoding="utf-8").splitlines() if not l.startswith("#")]
    head = lines[0].split("\t")
    res = []
    for l in lines[1:]:
        r = dict(zip(head, l.split("\t")))
        if r["verdict"] not in ("remove", "fix"):
            continue
        lang, nb, w = r["lang"], r["neighbour"], r["word"]
        if lang in ("hr", "sr", "bs"):
            v, why = sh_voice(lang, w, sh)
        elif lang in ("sk", "cs"):
            v, why = presence_voice(w, dumps[lang], dumps[nb] if nb in dumps else {}, lang, nb)
        elif lang == "mk":
            neigh = dumps["bg"] if nb == "bg" else sh
            v, why = presence_voice(w, dumps["mk"], neigh, "mk", nb)
        else:
            v, why = "BRAK", "brak zrzutu dla tego języka"
        tv = ""
        if r["verdict"] == "fix" and r["target"] not in ("", "-"):
            t = norm(r["target"])
            pool = sh if lang in ("hr", "sr", "bs") else dumps.get(lang, {})
            tv = "cel jest w zrzucie" if t in pool else "celu brak w zrzucie"
        res.append([lang, nb, r["rank"], w, r["verdict"], r["target"], v, why, tv, r["reason"]])
    with out.open("w", encoding="utf-8") as o:
        o.write("lang\tneighbour\trank\tword\tverdict\ttarget\twikt\twhy\ttarget_check\treason\n")
        for x in res:
            o.write("\t".join(x) + "\n")
    from collections import Counter
    for k, n in sorted(Counter((x[0], x[6]) for x in res).items()):
        print(*k, n)


if __name__ == "__main__":
    main()
