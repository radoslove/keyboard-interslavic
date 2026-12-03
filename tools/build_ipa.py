"""Pronunciation (IPA) for the app's try box and learning cards.

  * ipa_<lang>.tsv   word \t IPA, for the words the gloss tables and the ready
                     sets already hold (exact headwords only: a form never
                     borrows its lemma's pronunciation)
  * ipa_signs.tsv    IPA sign \t lang=word:ipa|lang=word:ipa ...  - the signs
                     worth learning, each with a frequent example word per
                     language; the app builds the "learn IPA" cards from it

Same source and licence as build_gloss.py (Polish Wiktionary through
wiktextract, CC BY-SA 4.0). The source's `ipa` field also holds other
notations and slips; `sieve` keeps IPA only and says why it dropped the rest.

Usage:  python tools/build_ipa.py
"""
import collections
import gzip
import json
import os
import re
import unicodedata

import build_gloss as bg
import ipa_alphabet

LANGS = bg.LANGS + ["pl", "th"]
NOT_IPA_TAGS = {"Slavic-alphabet", "SAMPA"}
FIX = {"'": "ˈ", "’": "ˈ", ":": "ː", "g": "ɡ", "γ": "ɣ", "ε": "ɛ", "∫": "ʃ", "ǀ": "|", "ǝ": "ə"}
# Not IPA signs, though frequent in one language's entries.
NOT_SIGNS = {"ș", "n̦"}
GREEK_OK = set("βθχ")
# Latin letters that mean something else in IPA than a learner expects.
TRAPS = set("jxyc")
SIGN_MIN = 300
EXAMPLE_LANGS = ["pl", "en", "de", "fr", "es", "it", "nl", "ro", "hr", "cs", "sk", "ru"]


def sieve(raw):
    """A clean IPA string, or (None, reason)."""
    s = raw.strip()
    s = re.sub(r"^[/\[]|[/\]]$", "", s).strip()
    s = re.sub(r"\(([^)]*)\)", "", s)          # optional sounds: wɔːtə(r)
    s = s.split(",")[0].strip()
    if not s or len(s) > 40:
        return None, "empty or long"
    if " " in s:
        return None, "phrase"
    s = "".join(FIX.get(ch, ch) for ch in s)
    s = "".join(ch for ch in unicodedata.normalize("NFD", s) if ch not in ipa_alphabet.STRIP)
    s = unicodedata.normalize("NFC", s)
    if s.startswith("-") or s.endswith("-"):
        return None, "affix"
    for ch in s:
        o = ord(ch)
        if 0x0400 <= o <= 0x04FF:
            return None, "cyrillic letter"
        if 0x0370 <= o <= 0x03FF and ch not in GREEK_OK:
            return None, "greek letter"
        if ch.isdigit() or ch in '"@{}\\&%' or ("A" <= ch <= "Z"):
            return None, "not IPA (SAMPA?)"
    bad = ipa_alphabet.outside(s)
    if bad:
        return None, "outside the alphabet " + "".join(sorted(set(bad)))
    return s, ""


def wanted():
    """lang -> the words whose pronunciation the app can show."""
    w = {l: set() for l in LANGS}
    for l in LANGS:
        for name in (f"gloss_{l}.tsv",) + (("gloss_pl_th.tsv",) if l == "pl" else ()):
            path = os.path.join(bg.OUT, name)
            if not os.path.exists(path):
                continue
            with open(path, encoding="utf-8") as f:
                for line in f:
                    keys, _, val = line.rstrip("\n").partition("\t")
                    w[l].update(keys.split(" "))
                    if l == "pl":
                        for part in val.split("|"):
                            tl, _, tw = part.partition("=")
                            if tl in w and tw:
                                w[tl].add(tw if tl == "de" else tw.lower())
    with open(os.path.join(bg.OUT, "learn_sets.tsv"), encoding="utf-8") as f:
        head = f.readline().rstrip("\n").split("\t")
        for line in f:
            cells = line.rstrip("\n").split("\t")
            for h, c in zip(head[2:], cells[2:]):
                if h in w and c:
                    w[h].add(c if h == "de" else c.lower())
    return w


def rank(lang):
    path = os.path.join(bg.ROOT, "dictionary", f"main_{lang}.combined")
    out = {}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                m = re.match(r"\s*word=([^,]+),", line)
                if m:
                    out.setdefault(m.group(1).lower(), len(out))
    return out


# Thai: the English Wiktionary's entries (en-thai.jsonl), not the Polish one's.
# It has a pronunciation for ten times as many words and every syllable has
# its tone, where the Polish Wiktionary left some out (`nǎŋ.sɯː` for
# หนังสือ, the second rising tone missing - owner 261203). It writes the tone
# as tone letters after the syllable; they are rewritten here, one for one,
# into the marks the Polish Wiktionary uses, so Thai reads like the rest:
# mid - no mark, low à, falling â, high á, rising ǎ.
THAI_TONES = {"˧": "", "˨˩": "\u0300", "˥˩": "\u0302", "˦˥": "\u0301", "˩˩˦": "\u030C"}
THAI_VOWELS = set("aeiouɯɤɔɛæ")


def thai_ipa():
    path = os.path.join(bg.ROOT, "dictionary", "sources_wikt", "en-thai.jsonl")
    out = {}
    if not os.path.exists(path):
        return out
    with open(path, encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            word = d.get("word") or ""
            if not word or " " in word or word in out or not all("\u0e00" <= c <= "\u0e7f" for c in word):
                continue
            raw = next((x["ipa"] for x in d.get("sounds", []) if x.get("ipa")), "")
            syllables = []
            for syl in raw.strip("/[]").strip(".").split("."):
                m = re.match(r"^([^˥˦˧˨˩]+)([˥˦˧˨˩]+)$", syl)
                if not m or m.group(2) not in THAI_TONES:
                    syllables = []
                    break
                body = m.group(1).replace("\u031A", "")       # the unreleased mark: left out
                at = next((i for i, ch in enumerate(body) if ch in THAI_VOWELS), None)
                if at is None:
                    syllables = []
                    break
                syllables.append(body[:at + 1] + THAI_TONES[m.group(2)] + body[at + 1:])
            if not syllables:
                continue
            clean, _ = sieve(".".join(syllables))
            if clean:
                out[word] = clean
    return out


def signs_of(ipa):
    """Split into signs: a tie bar joins two letters, a mark stays on its letter."""
    out = []
    for ch in ipa:
        if out and (unicodedata.category(ch) == "Mn" or out[-1].endswith("͡")):
            out[-1] += ch
        else:
            out.append(ch)
    return out


def main():
    want = wanted()
    ipa = {l: {} for l in LANGS}
    dropped = collections.Counter()
    with gzip.open(bg.SRC, "rt", encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            lc = d.get("lang_code")
            if lc not in ipa:
                continue
            word = d.get("word") or ""
            key = word if lc == "de" else word.lower()
            if not word or " " in word or key not in want[lc] or key in ipa[lc]:
                continue
            for s in d.get("sounds", []):
                raw = s.get("ipa")
                tags = set(s.get("tags") or [])
                if not raw or tags & NOT_IPA_TAGS or (tags == {"plural"}):
                    continue
                clean, why = sieve(raw)
                if clean:
                    ipa[lc][key] = clean
                    break
                dropped[(lc, why)] += 1
    thai = thai_ipa()
    if thai:
        ipa["th"] = thai
        want["th"] = set(thai)
    total = 0
    for l in LANGS:
        if not ipa[l]:
            continue
        path = os.path.join(bg.OUT, f"ipa_{l}.tsv")
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            for w in sorted(ipa[l]):
                f.write(f"{w}\t{ipa[l][w]}\n")
        total += os.path.getsize(path)
        print(f"ipa_{l}.tsv: {len(ipa[l])} of {len(want[l])} words")
    print(f"total {total // 1024} kB; dropped: " + ", ".join(f"{l} {w} {n}" for (l, w), n in dropped.most_common(8)))

    # The signs to learn: counted over the languages with examples, Thai left
    # out (its tone marks would make a sign of every vowel with every tone).
    count = collections.Counter()
    example = collections.defaultdict(dict)
    for l in EXAMPLE_LANGS:
        r = rank(l)
        per = collections.Counter()
        found = collections.defaultdict(dict)
        for w, p in ipa[l].items():
            if not (2 <= len(w) <= 9) or not w.isalpha() or "‿" in p:
                continue
            pos = r.get(w.lower(), 10 ** 9)
            for s in set(signs_of(p)):
                per[s] += 1
                best = found[s].get(l)
                # A word the keyboard list knows: a frequent, real example.
                if pos < 30000 and (best is None or (pos, len(w)) < best[0]):
                    found[s][l] = ((pos, len(w)), w, p)
        # A sign rare in this language is a slip or a loanword there (`ʁ` under
        # English `merit`): it is neither counted nor given as an example.
        floor = max(30, len(ipa[l]) // 100)
        for s, n in per.items():
            if n >= floor:
                count[s] += n
                if l in found[s]:
                    example[s][l] = found[s][l]
    rows = []
    for s, n in count.most_common():
        plain = len(s) == 1 and "a" <= s <= "z"
        if n < SIGN_MIN or (plain and s not in TRAPS) or s in ".|‿" or s in NOT_SIGNS:
            continue
        ex = [f"{l}={example[s][l][1]}:{example[s][l][2]}" for l in EXAMPLE_LANGS if l in example[s]]
        if ex:
            rows.append((s, ex))
    with open(os.path.join(bg.OUT, "ipa_signs.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for s, ex in rows:
            f.write(s + "\t" + "|".join(ex) + "\n")
    print(f"ipa_signs.tsv: {len(rows)} signs")


if __name__ == "__main__":
    main()
