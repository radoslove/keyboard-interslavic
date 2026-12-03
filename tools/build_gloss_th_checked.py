"""Polish -> Thai for the commonest Polish words the dictionaries leave out.

The Wiktionaries give no Thai for `dobrze`, `proszę`, `dziękuję`, `jak`. Here a
language model PROPOSES one everyday Thai word and the English word a
dictionary gives as its meaning (dictionary/th_proposed.tsv: Polish, Thai,
English), and this script KEEPS a row only when the English Wiktionary's own
entry of that Thai word names that English word in its glosses, the entry is
not marked vulgar, obsolete, archaic or royal, and the Polish Wiktionary has
no Thai for the word already. What does not pass is left out and listed.

Writes gloss_pl_th_checked.tsv (shape of gloss_pl_th.tsv). The pairing is the
model's, the meaning of each Thai word is the English Wiktionary's
(CC BY-SA 4.0); the app reads this file last.

Usage:  python tools/build_gloss_th_checked.py
"""
import json
import os
import re

import build_gloss as bg

PROPOSED = os.path.join(bg.ROOT, "dictionary", "th_proposed.tsv")
THAI_SRC = os.path.join(bg.ROOT, "dictionary", "sources_wikt", "en-thai.jsonl")
BAD = {"vulgar", "obsolete", "archaic", "royal", "dated", "rare"}
# English words that also stand for their nearest forms in a gloss.
SAME = {"be": {"be", "am", "is", "are"}, "ok": {"ok", "okay"}, "parents": {"parents", "parent"}}


def main():
    words, bad = {}, set()
    with open(THAI_SRC, encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            w = d.get("word") or ""
            for s in d.get("senses", []):
                tags = set(s.get("tags") or [])
                if tags & BAD:
                    continue
                for g in s.get("glosses", []):
                    words.setdefault(w, set()).update(re.findall(r"[a-z']+", g.lower()))
            if w not in words:
                bad.add(w)
    have, forms = set(), {}
    for name in ("gloss_pl_th.tsv",):
        with open(os.path.join(bg.OUT, name), encoding="utf-8") as f:
            for line in f:
                have.update(line.split("\t")[0].split(" "))
    with open(os.path.join(bg.OUT, "gloss_pl.tsv"), encoding="utf-8") as f:
        for line in f:
            keys = line.split("\t")[0].split(" ")
            forms.setdefault(keys[0], keys)
    rows, refused = [], []
    with open(PROPOSED, encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) != 3 or p[0].startswith("#"):
                continue
            pl, th, en = p
            if pl in have:
                continue
            if th not in words:
                refused.append((pl, th, en, "no entry" if th not in bad else "marked entry"))
            elif not (SAME.get(en, {en}) & words[th]):
                refused.append((pl, th, en, "the entry does not say so"))
            else:
                rows.append((forms.get(pl, [pl]), th))
    with open(os.path.join(bg.OUT, "gloss_pl_th_checked.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for keys, th in sorted(rows):
            f.write(" ".join(keys) + f"\tth={th}\n")
    print(f"gloss_pl_th_checked.tsv: {len(rows)} kept, {len(refused)} refused")
    for r in refused:
        print("  refused:", *r)


if __name__ == "__main__":
    main()
