"""Build the offline word-by-word gloss of the app's try box (assets/gloss_<lang>.tsv).

Source: the POLISH Wiktionary as extracted by wiktextract (kaikki.org,
`dictionary/sources_wikt/pl-extract.jsonl.gz`, CC BY-SA 4.0 / GFDL). Its entries
for foreign words are defined in Polish (`Haus` -> `dom`), and its Polish entries
carry translation tables. So:

  * a keyboard language other than Polish -> `gloss_<lang>.tsv`: forms \t Polish gloss
  * Polish -> `gloss_pl.tsv`: forms \t `de=Haus|cs=dům|...` (first translation of
    the first sense, for every keyboard language that has one)

Inflected forms come from the entries' inflection tables where Wiktionary has
them (Polish, Czech, Russian ...); German has none there, so the app falls back
on cutting a few endings. Polish entries are limited to the ones whose forms the Polish keyboard list
knows, the most frequent first, to keep the asset small. One line per entry:
all its forms, a tab, the gloss.

Usage:  python tools/build_gloss.py
"""
import gzip
import json
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..")
SRC = os.path.join(ROOT, "dictionary", "sources_wikt", "pl-extract.jsonl.gz")
OUT = os.path.join(ROOT, "android-app", "app", "src", "main", "assets")

# Every keyboard language the Polish Wiktionary defines in Polish (es fr it nl ro
# added 261118, da sv 261211). Not isv: its glosses need the dictionary team's consent.
LANGS = ["be", "bg", "bs", "cs", "da", "de", "en", "es", "fr", "hr", "it", "mk", "nb", "nl", "ro", "ru", "sk", "sl", "sr", "sv", "uk"]
# Languages added later ride along: they never change which sense of a Polish
# entry is taken, which entries are kept or their order, so adding one leaves
# every other column as it was (261211: da and sv moved ~600 translations of
# other languages - `pić` lost es `beber` - by tipping the sense count).
ADDED = {"da", "sv"}


def core(tr):
    return sum(1 for l in tr if l not in ADDED)


PL_MAX_ENTRIES = 15000
# A form listed under more entries than this is an auxiliary, not a form of each.
SHARED_MAX = 8
# Verbs whose forms ARE the auxiliaries (`jest`, `był`, `będzie`): never thinned.
AUX = {"bym", "byś", "by", "byśmy", "byście", "będę", "będziesz", "będzie", "będziemy",
       "będziecie", "będą", "był", "była", "było", "byli", "były", "niech", "niechaj"}
FORM_OF = re.compile(r"(?:od:?|zaimka osobowego)\s+(\w+)\s*$")
KEEP_ALL = {"być", "byt", "biti", "byť", "быть", "бути", "быць", "съм", "sein", "werden", "be"}
# English, kept to the entries its keyboard list ranks highest (size).
EN_MAX_ENTRIES = 20000
# A gloss saying the headword is an abbreviation's expansion or a name.
NAMEISH = re.compile(r"→|^(imię|od imion|od imienia|nazwisko)")
# A gloss that is no Polish word: Cyrillic letters or a `zob.` pointer (261210).
NOT_POLISH = re.compile(r"[\u0400-\u04ff]|^zob\b")


# Reviewer verdicts on single translations of a Polish entry (261210), an
# overlay like dictionary/verdicts.tsv: (word, lang, current) -> target, or
# drop when the target is empty. Each row carries its source and reviewer.
OVERLAY = os.path.join(ROOT, "dictionary", "gloss_verdicts.tsv")


def load_overlay():
    rows = {}
    with open(OVERLAY, encoding="utf-8") as f:
        for line in f:
            if line.startswith("#") or line.startswith("word\t") or not line.strip():
                continue
            c = line.rstrip("\r\n").split("\t")
            word, lang, verdict, current, target = c[:5]
            if verdict not in ("fix", "drop") or (verdict == "fix") != bool(target):
                raise SystemExit(f"gloss_verdicts.tsv: bad row {c[:5]}")
            rows[(word, lang, current)] = target
    return rows


# A letter's own entry (`w`: "dwudziesta ósma litera polskiego alfabetu")
# gave `w` -> en `w`, de `w` beside the preposition (261210).
LETTER = re.compile(r"litera .*alfabetu|majuskuła")


# Plain errors in the source, fixed here until the per-language review keeps
# its own verdicts (261118, `slawista` sample): (Polish word, language) -> word.
FIXES = {
    ("krzak", "uk"): "кущ",   # Wiktionary had the Polish word in Cyrillic letters, "Кшак"
    ("teraz", "nb"): "nå",    # Wiktionary had "nu" (Danish, old Riksmål), not bokmål
}


# Russian, Ukrainian and Belarusian Wiktionary entries mark the stress
# (`ста́вити`, `ко́мната`); nobody types it, so a key or a gloss with it is never
# matched and shows the mark to the reader (261210). Only the combining acute
# and grave go: `й`, `ё`, `ў`, `ї` are letters of their own and stay.
STRESSED = {"ru", "uk", "be"}
STRESS = re.compile("[́̀]")


def unstress(lang, w):
    return STRESS.sub("", w) if lang in STRESSED else w


def one_sense(translations, langs):
    """The translations of ONE sense of a Polish entry: the sense that has the
    most keyboard languages, the earlier one on a tie. Taking the first
    translation of every language separately mixed the senses: `wystawa` gave
    `shop window` beside `Ausstellung` (261118, `slawista` sample)."""
    by_sense = {}
    order = []
    for t in translations:
        tl, tw = t.get("lang_code"), t.get("word", "")
        if tl not in langs or not tw or len(tw) > 30:
            continue
        s = t.get("sense_index") or ""
        if s not in by_sense:
            by_sense[s] = {}
            order.append(s)
        by_sense[s].setdefault(tl, unstress(tl, tw.split(",")[0].strip()))
    if not by_sense:
        return "", {}
    best = max(order, key=lambda s: (core(by_sense[s]), -order.index(s)))
    if not core(by_sense[best]):
        return "", {}
    return best, by_sense[best]


GRAMMAR = re.compile(r"\b(lp|lm|forma|czasownika|przymiotnika|rzeczownika|zaimka|czas przeszły|"
                     r"stopień (wyższy|najwyższy)|imiesłów|tryb|dopełniacz|celownik|biernik|"
                     r"narzędnik|miejscownik|wołacz|liczba mnoga)\b")


def clean(g):
    """`(w złożeniach) dotyczący domu, domowy` -> `dotyczący domu`."""
    g = re.sub(r"\([^)]*\)", "", g)
    g = re.sub(r"\[[^\]]*\]", "", g)
    # Before a colon stands the context, after it the equivalent:
    # `o miejscu: gdzie` gave English `where` = "o miejscu" (261129), and
    # `how`, `over`, `were` the same way.
    # A form page's own label (`lm od: airman`) stays whole: GRAMMAR later
    # swaps it for the lemma's gloss.
    if ":" in g and not GRAMMAR.search(g.split(":")[0]):
        g = g.rsplit(":", 1)[1]
    g = re.split(r"[;,]", g)[0]
    g = re.sub(r"\s+", " ", g).strip(" .-–")
    # A gloss that names a form (`2. lp forma ... czasownika to be`) is
    # swapped for its lemma's gloss later, so its length does not count.
    return g if 0 < len(g) <= (80 if GRAMMAR.search(g) else 40) else ""


def pl_list(lang="pl"):
    path = os.path.join(ROOT, "dictionary", f"main_{lang}.combined")
    rank = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            m = re.match(r"\s*word=([^,]+),f=(\d+)", line)
            if m and m.group(1).lower() not in rank:
                rank[m.group(1).lower()] = len(rank)
    return rank


def main():
    gloss = {l: [] for l in LANGS}   # (keys, gloss) per entry
    trans = []                        # (keys, {lang: word}) per Polish entry
    form_of = {}                      # Polish form -> the lemmas it is a form of
    form_lemma = {}                   # (lang, head, gloss) of a form -> its lemma
    names = {l: set() for l in LANGS}        # (head, gloss) kept out of the X -> Polish table
    capital = {l: set() for l in LANGS}      # (head, gloss) of capitalised headwords
    ambiguous, plain = set(), set()          # indices into `trans`: several senses or one
    shadow = set()                           # capitalised / abbreviation / name entries
    overlay = load_overlay()
    with gzip.open(SRC, "rt", encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            lc = d.get("lang_code")
            if d.get("pos") == "unknown":
                continue
            word = d.get("word") or ""
            keys = [word] + [x.get("form", "") for x in d.get("forms", [])]
            keys = [k for k in keys if k and " " not in k]
            if not keys:
                continue
            if lc in gloss:
                # A plain gloss first; one with a context before a colon
                # (`często przed gerund: twój` under `you`) only when the
                # entry has nothing else (`o miejscu: gdzie` under `where`).
                g = ""
                gls = [gl for s in d.get("senses", []) for gl in s.get("glosses", [])]
                for gl in sorted(gls, key=lambda x: ":" in re.sub(r"\([^)]*\)", "", x)):
                    g = clean(gl)
                    # Not a Polish word: a pointer (`zob. М’янма`) or the source
                    # language's own lemma (`перелякати`), `slawista` 261210.
                    if g and NOT_POLISH.search(g):
                        g = ""
                    if g:
                        break
                if not g:
                    continue
                keys = [unstress(lc, k) for k in keys]
                g = unstress(lc, g)   # `od вони́`, `заціка́вити`: the gloss names a source word
                gloss[lc].append((keys if lc == "de" else [k.lower() for k in keys], g))
                # A name or abbreviation, lowercased, posed as a word: "IS"
                # (information system) and "Is" (Isaiah) answered English
                # "is" (261127). Kept for filling Polish -> X, left out of the
                # X -> Polish table: an abbreviation in capitals, or a
                # capitalised headword glossed as an expansion ("Book of
                # Isaiah → Iz") or a name ("imię męskie"). `Russia` -> `Rosja`
                # stays: the keyboard lists are lowercase, so frequency cannot
                # tell a name from a word.
                if lc != "de" and len(word) > 1 and word[:1].isupper() and (
                        word.isupper() or NAMEISH.search(g)):
                    names[lc].add((word.lower(), g))
                if lc != "de" and word[:1].isupper():
                    capital[lc].add((word.lower(), g))
            elif lc == "pl":
                _, tr = one_sense(d.get("translations", []), gloss)
                for (ow, ol, oc), target in overlay.items():
                    if word.lower() == ow and tr.get(ol) == oc:
                        if target:
                            tr[ol] = target
                        else:
                            del tr[ol]
                senses = [gl for s_ in d.get("senses", []) for gl in s_.get("glosses", [])]
                if senses and all(LETTER.search(gl) for gl in senses):
                    tr = {}
                    shadow.add(len(trans))   # nor filled from the other direction
                elif word[:1].isupper() or d.get("pos") in ("abbrev", "name"):
                    # `W` (abbreviation: en `Kn`, de `B`), `Tom` (river: ru
                    # `Томь`), `ZA` (en `AS`) lowercased onto a common word.
                    shadow.add(len(trans))
                for (pw, tl), fixed in FIXES.items():
                    if word.lower() == pw and tl in tr:
                        tr[tl] = fixed
                # Filling a missing language from the other direction (below)
                # cannot tell which sense it fills; it is safe only for an
                # entry with one sense or no translation table at all.
                (ambiguous if len(d.get("senses", [])) > 1 and core(tr) else plain).add(len(trans))
                trans.append(([k.lower() for k in keys], tr))
                # A Polish FORM page (`mam`: "1. os. lp od: mieć", `mną`: "... zaimka
                # osobowego ja") names the lemmas the form belongs to.
                for s_ in d.get("senses", []):
                    for gl in s_.get("glosses", []):
                        fm = FORM_OF.search(gl)
                        if fm:
                            form_of.setdefault(word.lower(), set()).add(fm.group(1).lower())
    # Inflection tables list analytic forms word by word (`będę polemizował`,
    # `polemizowałbym`), so auxiliaries - `będę`, `był`, `by`, `bym` - turned up
    # as forms of every verb and `był` came out as `polemizować` (2026-11-15).
    # A form shared by many entries is such a helper: it stays only with the
    # entry whose headword it is.
    def drop_shared(rows, low):
        count = {}
        for keys, _ in rows:
            for k in set(keys[1:]):
                count[k] = count.get(k, 0) + 1
        heads = {keys[0] for keys, _ in rows}
        out = []
        for keys, v in rows:
            head = keys[0]
            if head in KEEP_ALL:          # the auxiliaries' own verb keeps them
                out.append((keys, v))
                continue
            kept = [head] + [k for k in keys[1:] if count.get(k, 0) <= SHARED_MAX and k not in AUX and
                             # a headword of its own that begins differently
                             # (`by`, `bym` under `polemizować`) is not this
                             # word's form; `jest` keeps its own entry. The
                             # FIRST letter decides, not the first two: those
                             # threw `mam` and `ma` out of `mieć` ("ja mam" was
                             # not translated).
                             not (len(k) <= 3 and k in heads and k[0] != head[0])]
            out.append((kept, v))
        return out
    for l in gloss:
        gloss[l] = drop_shared(gloss[l], l != "de")
    # A capitalised, abbreviation or name entry gives way to the common word
    # with the same lowercase key: its translations are dropped, and the
    # other direction may not fill it either.
    common = {keys[0] for i, (keys, _) in enumerate(trans) if i not in shadow}
    for i in shadow:
        keys, _ = trans[i]
        if keys and keys[0] in common:
            trans[i] = (keys, {})
            ambiguous.add(i)
    # An entry with no table of its own is not filled from the other direction
    # when another entry with the same headword has one: the filled line came
    # first and gave `za` en `the` beside the preposition's `behind` (261210).
    # (An entry whose headword other entries share was also kept out, 261210;
    # owner 261210 took that back: it cost 8 % of the translations, `tom` bg/cs
    # among them, and the abbreviation shadows go by their own filter.)
    tabled = {keys[0] for keys, tr in trans if core(tr)}
    heads = {}
    for keys, _ in trans:
        if keys:
            heads[keys[0]] = heads.get(keys[0], 0) + 1
    for i, (keys, tr) in enumerate(trans):
        if keys and not core(tr) and keys[0] in tabled:
            ambiguous.add(i)
    trans = drop_shared(trans, True)
    # A form whose own page says whose form it is goes to that entry only:
    # `mną` sat under `miąć` ("ze mną" came out as `knittern`) and was missing
    # under `ja` (2026-11-16).
    fixed = []
    for keys, tr in trans:
        head = keys[0]
        kept = [head] + [k for k in keys[1:] if k not in form_of or head in form_of[k]]
        kept += [k for k, ls in form_of.items() if head in ls and k not in kept and len(ls) == 1]
        fixed.append((kept, tr))
    trans = fixed
    # A gloss that only DESCRIBES a form (`3. lp czasownika sein`, `czas
    # przeszły prosty czasownika finden`) is replaced by the gloss of the word
    # it names (`sein` -> `być`); one that names nothing usable is dropped, so
    # the word stays as typed instead of grammar talk (2026-11-15: `ist` came
    # out as `3. lp czasownika sein`).
    from_form = {l: set() for l in LANGS}    # (head, gloss) taken from the lemma
    for l, rows in gloss.items():
        lemma = {}
        for keys, g in rows:
            lemma.setdefault(keys[0] if l == "de" else keys[0].lower(), g)
        fixed = []
        for keys, g in rows:
            if GRAMMAR.search(g):
                m = re.search(r"(\S+)$", g)
                named = m.group(1) if m else ""
                g = lemma.get(named) or lemma.get(named.lower()) or ""
                if not g or GRAMMAR.search(g):
                    continue
                from_form[l].add((keys[0], g))
                form_lemma[(l, keys[0], g)] = named.lower()
            fixed.append((keys, g))
        gloss[l] = fixed
    # Polish -> X where the Polish entry has no translation into X: the X
    # entries whose whole Polish gloss is that Polish word (`hvor` -> `gdzie`).
    rev = {l: {} for l in LANGS}
    for l, rows in gloss.items():
        for keys, g in rows:
            # A form answered by its lemma is no word to fill with:
            # `biec` -> it `corrente` instead of `correre` (261129).
            if " " not in g and (keys[0], g) not in from_form[l]:
                rev[l].setdefault(g.lower(), keys[0])
    filled = []
    for i, (keys, tr) in enumerate(trans):
        tr = dict(tr)
        for l in LANGS:
            if i in ambiguous:
                break
            if l not in tr and keys and keys[0] in rev[l]:
                tr[l] = rev[l][keys[0]]
        if core(tr):
            filled.append((keys, tr))
    trans = filled
    # One line per ENTRY: its forms, a tab, the gloss. A form listed under two
    # entries belongs to the first (the app reads the file top down).
    os.makedirs(OUT, exist_ok=True)
    en_rank = pl_list("en")
    ranked = [(min((en_rank[k] for k in keys if k in en_rank), default=None), keys, g)
              for keys, g in gloss["en"]]
    # The cap is for words; a form answered by its lemma (`were` -> `być`)
    # rides along, or the forms would push rarer words out (261129).
    # The exception to "a tie goes to the form": an -ing word with an entry of
    # its own goes before the participle when the lemma's gloss is no verb
    # (`evening` came out as `równy` from `to even`, `boring` as `nudziarz`,
    # `booking` as `książka` - iPhone 13, 261204) or when the word is commoner
    # than its lemma (`wedding`, `during`). `doing`, `seeing` stay verbs.
    def own_first(t):
        head = t[1][0]
        if not head.endswith("ing"):
            return False
        pairs = [(h, g, lem) for (l, h, g), lem in form_lemma.items() if l == "en" and h == head] \
            if head not in ing_forms else ing_forms[head]
        for h, g, lem in pairs:
            verb = re.search(r"(ć|c)( się)?$", g.split(",")[0].strip()) is not None
            if not verb or en_rank.get(lem, 10**9) > en_rank.get(head, 10**9):
                return True
        return False
    ing_forms = {}
    for (l, h, g), lem in form_lemma.items():
        if l == "en" and h.endswith("ing"):
            ing_forms.setdefault(h, []).append((h, g, lem))
    words = [t for t in ranked if t[0] is not None and (t[1][0], t[2]) not in from_form["en"]]
    forms = [t for t in ranked if t[0] is not None and (t[1][0], t[2]) in from_form["en"]]
    gloss["en"] = [(k, g) for r, k, g in sorted(sorted(words, key=lambda t: t[0])[:EN_MAX_ENTRIES] + forms,
                                                # a tie goes to the form: `are` is `być` before the unit `ar`
                                                key=lambda t: (t[0], ((t[1][0], t[2]) not in from_form["en"]) != own_first(t)))]
    for l, rows in gloss.items():
        with open(os.path.join(OUT, f"gloss_{l}.tsv"), "w", encoding="utf-8", newline="\n") as f:
            rows = [(keys, g) for keys, g in rows if (keys[0], g) not in names[l]]
            # The word before the name: the first line wins, so `May` (maj)
            # went before `may` (móc). Capitalised headwords go last.
            rows = sorted(rows, key=lambda r: (r[0][0], r[1]) in capital[l])
            for keys, g in rows:
                f.write(" ".join(dict.fromkeys(keys)) + "\t" + g + "\n")
        print(f"gloss_{l}.tsv: {len(rows):,} entries")
    rank = pl_list()
    # An entry that is only a FORM page of a bigger entry (`mam` -> cs `mám`,
    # `jest` -> cs `jest`, beside `mieć` and `być`) went first and hid the
    # verb's translations (2026-11-16); it gives way to that entry.
    parent = {}
    for keys, tr in trans:
        for k in keys[1:]:
            if k != keys[0]:
                parent[k] = max(parent.get(k, 0), core(tr))
    trans = [(keys, tr) for keys, tr in trans
             if not (keys[0] in parent and core(tr) <= 3 and parent[keys[0]] > 2 * core(tr))]
    # A word with an entry of its own is looked up there, not under another
    # entry that lists it as a form: `pole` under the rare `poła` (`Schoß`),
    # `wino` under `wina`, `droga` under `drogi` (2026-11-16).
    # Only when that entry is at least half as rich: `były` stays with `być`
    # beside the thin adjective, `ryby` with `ryba` beside the zodiac sign.
    own = {}
    for keys, tr in trans:
        own[keys[0]] = max(own.get(keys[0], 0), core(tr))
    trans = [([keys[0]] + [k for k in keys[1:] if 2 * own.get(k, 0) < core(tr)], tr)
             for keys, tr in trans]
    kept = []
    for keys, tr in trans:
        best = min((rank[k] for k in keys if k in rank), default=None)
        if best is not None:
            kept.append((best, keys, tr))
    kept.sort(key=lambda t: (t[0], -core(t[2])))   # a tie goes to the richer entry
    kept = kept[:PL_MAX_ENTRIES]
    with open(os.path.join(OUT, "gloss_pl.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for _, keys, tr in kept:
            f.write(" ".join(dict.fromkeys(keys)) + "\t" +
                    "|".join(f"{l}={w}" for l, w in sorted(tr.items())) + "\n")
    print(f"gloss_pl.tsv: {len(kept):,} entries (of {len(trans):,} with a translation)")

if __name__ == "__main__":
    main()
