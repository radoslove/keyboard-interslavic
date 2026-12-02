"""Thai for the app's try box and learning cards, beside the tables of build_gloss.py.

Thai is a language to LEARN in the app, not a keyboard language, so it gets its
own two small files and the twenty tables of build_gloss.py stay untouched:

  * gloss_th.tsv     Thai word \t Polish gloss            (Thai -> Polish)
  * gloss_pl_th.tsv  Polish forms \t th=<Thai word>        (Polish -> Thai; the app
                     reads it into the Polish table, where every language meets)

Same source and licence as build_gloss.py (Polish Wiktionary through
wiktextract, CC BY-SA 4.0). Usage:  python tools/build_gloss_th.py
"""
import gzip
import json
import os
import re

import build_gloss as bg

THAI = re.compile(r"[฀-๿]")


def main():
    th_pl = []          # (thai word, polish gloss)
    pl_th = []          # (polish keys, thai word)
    with gzip.open(bg.SRC, "rt", encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            lc = d.get("lang_code")
            if lc not in ("th", "pl") or d.get("pos") == "unknown":
                continue
            word = d.get("word") or ""
            if not word or " " in word:
                continue
            if lc == "th":
                g = ""
                for s in d.get("senses", []):
                    for gl in s.get("glosses", []):
                        g = bg.clean(gl)
                        if g:
                            break
                    if g:
                        break
                if g and not bg.GRAMMAR.search(g):
                    th_pl.append((word, g))
            else:
                tw = ""
                for t in d.get("translations", []):
                    w = (t.get("word") or "").split(",")[0].strip()
                    if t.get("lang_code") == "th" and w and len(w) <= 30 and THAI.search(w):
                        tw = w
                        break
                if not tw:
                    continue
                keys = [word] + [x.get("form", "") for x in d.get("forms", [])]
                keys = [k.lower() for k in keys if k and " " not in k and not THAI.search(k)]
                pl_th.append((keys, tw))
    # A form listed under many entries is an auxiliary (see build_gloss.py).
    count = {}
    for keys, _ in pl_th:
        for k in set(keys[1:]):
            count[k] = count.get(k, 0) + 1
    rows, seen = [], set()
    for keys, tw in pl_th:
        kept = [keys[0]] + [k for k in keys[1:] if count[k] <= bg.SHARED_MAX and k not in bg.AUX]
        kept = [k for i, k in enumerate(kept) if k not in kept[:i]]
        rows.append((kept, tw))
        seen.add(keys[0])
    # Polish words the translation tables miss, from one-word Polish glosses of
    # Thai entries (`ขอบคุณ` "dziękować" -> dziękować = ขอบคุณ).
    # Their inflected forms come from the Polish table already built
    # (`dziękować` -> `dziękuję`), so "dziękuję" finds the entry too.
    forms = {}
    with open(os.path.join(bg.OUT, "gloss_pl.tsv"), encoding="utf-8") as f:
        for line in f:
            keys = line.split("\t")[0].split(" ")
            forms.setdefault(keys[0], keys)
    for word, g in th_pl:
        k = g.lower()
        if " " not in k and k not in seen:
            seen.add(k)
            rows.append((forms.get(k, [k]), word))
    rows = [(forms.get(keys[0], keys) if len(keys) == 1 else keys, tw) for keys, tw in rows]
    first = {}
    for word, g in th_pl:
        first.setdefault(word, g)
    with open(os.path.join(bg.OUT, "gloss_th.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for word in sorted(first):
            f.write(f"{word}\t{first[word]}\n")
    with open(os.path.join(bg.OUT, "gloss_pl_th.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for keys, tw in sorted(rows):
            f.write(" ".join(keys) + f"\tth={tw}\n")
    print(f"gloss_th.tsv: {len(first)} words; gloss_pl_th.tsv: {len(rows)} entries")


if __name__ == "__main__":
    main()
