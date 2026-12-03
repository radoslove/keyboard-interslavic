"""Build dictionary/main_th.combined for Thai.

Sources (PyThaiNLP corpus files, CC0-1.0 by the PyThaiNLP project's statement):
`tnc_freq.txt`, words and their counts from the Thai National Corpus, and
`words_th.txt`, the project's list of Thai words. A form is kept when both
have it - the count gives the rank, the word list says it is a word - and
when every sign of it has a key on the Kedmanee layout (base layer or shift).
`f` is log-scaled to 1-255, the same scale as the other wordlists.

Thai writes no space between words, so this is a list of WORDS as the two
sources cut them, not of everything a sentence can hold.
"""

import math
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "dictionary" / "sources_th"
OUT = ROOT / "dictionary" / "main_th.combined"

# The letters of the layout (ios Layout.thaiBase / thaiUpper); digits,
# punctuation and the two obsolete letters are not parts of a word here.
BASE = "ๅภถุึคตจขชๆไำพะัีรนยบลฟหกดเ้่าสวงผปแอิืทมใฝ"
UPPER = "ูฎฑธํ๊ณฯญฐฤฆฏโฌ็๋ษศซฉฮฺ์ฒฬฦ"
LETTERS = set(BASE + UPPER) - set("ๅฯ")


def main():
    words = {w.strip() for w in (SRC / "words_th.txt").open(encoding="utf-8")}
    counts = {}
    for line in (SRC / "tnc_freq.txt").open(encoding="utf-8"):
        parts = line.rstrip("\n").split("\t")
        if len(parts) != 2 or not parts[1].isdigit():
            continue
        w, n = parts[0].strip(), int(parts[1])
        if w in words and w and all(c in LETTERS for c in w):
            counts[w] = max(counts.get(w, 0), n)
    ranked = sorted(counts.items(), key=lambda x: (-x[1], x[0]))
    top = math.log(ranked[0][1])
    with OUT.open("w", encoding="utf-8", newline="\n") as f:
        f.write("dictionary=main:th,locale=th,description=ไทย "
                "(PyThaiNLP tnc_freq + words_th, CC0-1.0),version=1\n")
        for w, n in ranked:
            f.write(f"word={w},f={max(1, round(255 * math.log(max(n, 2)) / top))}\n")
    print(f"{len(ranked)} forms -> {OUT}")


if __name__ == "__main__":
    main()
