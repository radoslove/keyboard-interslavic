"""An everyday example word for every sign of the Thai alphabet cards.

  * roman_th_signs.tsv   sign \t Thai word \t pl=...|en=...|de=...

The word is the most frequent one that has the sign, a one-word Polish gloss
(gloss_th.tsv) and a reading in Latin letters (roman_th.tsv); for a consonant,
a word that BEGINS with it, since the card teaches its sound at the start of a
syllable. The other languages come through the Polish entry (gloss_pl.tsv),
as everywhere in the app. Frequency: the keyboard's Thai list when the
checkout has one, else the shorter word first.

Usage:  python tools/build_th_signs.py   (after build_gloss_th.py and build_roman_th.py)
"""
import os
import re

import build_gloss as bg

CONSONANTS = "กขฃคฅฆงจฉชซฌญฎฏฐฑฒณดตถทธนบปผฝพฟภมยรลวศษสหฬอฮ"
VOWELS = "ะัาำิีึืุูเแโใไ"
TONES = "่้๊๋"
# The meaning through the Polish entry took a wrong sense or a wrong homograph
# for these (`i` the letter gave `et`, `ktoś` for ตัว): the sense of the Thai
# word itself, Polish and English, read against the English Wiktionary
# (reviewed 261205 by a model, not by a Thai reader). Their other languages
# are left out - they came through the wrong Polish word - so the card falls
# back to English there.
FIX = {"ของ": ("rzecz", "thing"), "ฆ่า": ("zabić", "kill"), "กฎหมาย": ("prawo", "law"),
       "กฎเกณฑ์": ("zasady, reguły", "rules"), "ตัว": ("ciało", "body"), "ภาษา": ("język", "language"),
       "ยา": ("lek", "medicine"), "วัน": ("dzień", "day"), "และ": ("i", "and"), "คิด": ("myśleć", "think"),
       "ใน": ("w", "in"), "การ": ("praca, sprawa", "work, matter"), "อยู่": ("być (gdzieś)", "be (somewhere)"),
       "บอก": ("powiedzieć", "tell"), "พระ": ("mnich", "monk"),
       "ฐิติ": ("utrzymanie (środki do życia)", "livelihood"), "ไม่": ("nie", "not"),
       "ปฏิบัติ": ("wykonywać", "carry out"), "ทำ": ("robić", "do, make")}


def main():
    gloss = {}
    with open(os.path.join(bg.OUT, "gloss_th.tsv"), encoding="utf-8") as f:
        for line in f:
            w, _, g = line.rstrip("\n").partition("\t")
            if g and " " not in g and len(g) <= 20:
                gloss[w] = g
    roman = set()
    with open(os.path.join(bg.OUT, "roman_th.tsv"), encoding="utf-8") as f:
        for line in f:
            roman.add(line.split("\t")[0])
    pl = {}
    with open(os.path.join(bg.OUT, "gloss_pl.tsv"), encoding="utf-8") as f:
        for line in f:
            keys, _, val = line.rstrip("\n").partition("\t")
            pl.setdefault(keys.split(" ")[0], val)
    rank = {}
    path = os.path.join(bg.ROOT, "dictionary", "main_th.combined")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                m = re.match(r"\s*word=([^,]+),", line)
                if m:
                    rank.setdefault(m.group(1), len(rank))
    words = [w for w in gloss if w in roman and 1 < len(w) <= 8]
    words.sort(key=lambda w: (rank.get(w, 10 ** 9), len(w), w))
    rows = []
    for sign in CONSONANTS + VOWELS + TONES:
        starts = sign in CONSONANTS
        pick = next((w for w in words if (w.startswith(sign) if starts else sign in w)), None)
        if pick is None and starts:
            pick = next((w for w in words if sign in w), None)
        if pick is None:
            continue
        tr = ["pl=" + gloss[pick]]
        for part in pl.get(gloss[pick].lower(), "").split("|"):
            if "=" in part and not part.startswith("th="):
                tr.append(part)
        if pick in FIX:
            tr = ["pl=" + FIX[pick][0], "en=" + FIX[pick][1]]
        rows.append((sign, pick, "|".join(tr)))
    with open(os.path.join(bg.OUT, "roman_th_signs.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for r in rows:
            f.write("\t".join(r) + "\n")
    print(f"roman_th_signs.tsv: {len(rows)} of {len(CONSONANTS + VOWELS + TONES)} signs"
          + ("" if rank else " (no frequency list: shortest word first)"))


if __name__ == "__main__":
    main()
