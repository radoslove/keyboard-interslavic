"""Build dictionary/main_th.combined for Thai.

Sources: the text of the Thai Wikipedia (the `pages-articles` dump) gives the
counts, and `words_th.txt`, the word list of the PyThaiNLP project (CC0-1.0),
says which forms are words.

Thai writes no space between words, so the text is cut here: every run of
Thai signs is split into the FEWEST words of the list that cover it (signs no
word covers are stepped over). A form is kept when the text has it at least
`MIN_COUNT` times and every sign of it has a key on the Kedmanee layout (base
layer or shift). `f` is log-scaled to 1-255, the same scale as the other
wordlists.

Wikipedia is an encyclopedia, so the words of everyday talk stand low in it
(`ครับ`, `สวัสดี`). `dictionary/th_everyday.tsv` lists such words by hand in
three groups, and each gets at least the `f` of its group (`EVERYDAY`).

    python3 tools/build_th_wordlist.py            # the first MAX_SIGNS signs
    python3 tools/build_th_wordlist.py --all      # the whole dump
"""

import bz2
import math
import re
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "dictionary" / "sources_th"
DUMP = SRC / "thwiki-latest-pages-articles.xml.bz2"
OUT = ROOT / "dictionary" / "main_th.combined"
HAND = ROOT / "dictionary" / "th_everyday.tsv"
# The least `f` of a hand-listed word, by its group (1 = the core of talk).
EVERYDAY = {"1": 235, "2": 215, "3": 195}

# The letters of the layout (ios Layout.thaiBase / thaiUpper); digits,
# punctuation and the two obsolete letters are not parts of a word here.
BASE = "ๅภถุึคตจขชๆไำพะัีรนยบลฟหกดเ้่าสวงผปแอิืทมใฝ"
UPPER = "ูฎฑธํ๊ณฯญฐฤฆฏโฌ็๋ษศซฉฮฺ์ฒฬฦ"
LETTERS = set(BASE + UPPER) - set("ๅฯ")

MAX_SIGNS = 80_000_000   # Thai signs read from the dump without --all
MIN_COUNT = 5
LONGEST = 24

THAI_RUN = re.compile("[ก-ฺเ-๎]+")
REF = re.compile(r"<ref[^>]*?/>|<ref[^>]*>.*?</ref>")
TEMPLATE = re.compile(r"\{\{[^{}]*\}\}")
LINK = re.compile(r"\[\[(?:[^\[\]|]*\|)?([^\[\]|]*)\]\]")
TAG = re.compile(r"<[^>]+>|&lt;.*?&gt;")
SKIP = ("{{", "}}", "|", "!", "{|", "[[ไฟล์:", "[[File:", "[[หมวดหมู่:",
        "[[Category:", "#REDIRECT", "#เปลี่ยนทาง")


def lines(path):
    """The text lines of the articles (namespace 0), markup taken off."""
    article = inside = False
    with bz2.open(path, "rt", encoding="utf-8", errors="replace") as f:
        for line in f:
            if "<ns>" in line:
                article = "<ns>0</ns>" in line
            if not article:
                continue
            if "<text" in line:
                inside = True
                line = line.split(">", 1)[1] if ">" in line else ""
            if not inside:
                continue
            if "</text>" in line:
                inside = False
                line = line.split("</text>", 1)[0]
            s = line.strip()
            if not s or s.startswith(SKIP):
                continue
            s = REF.sub(" ", s.replace("&lt;", "<").replace("&gt;", ">"))
            s = TEMPLATE.sub(" ", TEMPLATE.sub(" ", s))
            s = TAG.sub(" ", LINK.sub(r"\1", s))
            yield s


def cutter(words):
    """Returns cut(run) -> list of words: the fewest words covering the run."""
    prefixes = {w[:i] for w in words for i in range(1, len(w) + 1)}

    def cut(run):
        n = len(run)
        # cost[i]: (signs no word covers, words) for run[i:], and the step.
        cost = [(0, 0)] * (n + 1)
        step = [1] * (n + 1)
        for i in range(n - 1, -1, -1):
            skipped, count = cost[i + 1]
            best, take = (skipped + 1, count), 0
            j = i + 1
            top = min(n, i + LONGEST)
            while j <= top and run[i:j] in prefixes:
                if run[i:j] in words:
                    skipped, count = cost[j]
                    if (skipped, count + 1) < best:
                        best, take = (skipped, count + 1), j - i
                j += 1
            cost[i], step[i] = best, take
        out, i = [], 0
        while i < n:
            if step[i]:
                out.append(run[i:i + step[i]])
                i += step[i]
            else:
                i += 1
        return out

    return cut


def main():
    whole = "--all" in sys.argv
    words = {w.strip() for w in (SRC / "words_th.txt").open(encoding="utf-8")}
    words = {w for w in words if w and all(c in LETTERS for c in w)}
    cut = cutter(words)
    counts, signs, seen = Counter(), 0, {}
    for line in lines(DUMP):
        for run in THAI_RUN.findall(line):
            signs += len(run)
            parts = seen.get(run)
            if parts is None:
                parts = cut(run)
                if len(run) <= 12:
                    seen[run] = parts
            counts.update(parts)
        if not whole and signs >= MAX_SIGNS:
            break
    ranked = sorted(((w, n) for w, n in counts.items() if n >= MIN_COUNT),
                    key=lambda x: (-x[1], x[0]))
    top = math.log(ranked[0][1])
    freq = {w: max(1, round(255 * math.log(max(n, 2)) / top)) for w, n in ranked}
    raised = 0
    for line in HAND.open(encoding="utf-8"):
        cells = line.rstrip("\n").split("\t")
        if line.startswith("#") or len(cells) < 2 or cells[1] not in EVERYDAY:
            continue
        w, least = cells[0].strip(), EVERYDAY[cells[1]]
        if not w or not all(c in LETTERS for c in w):
            print(f"not on the layout, left out: {w}")
            continue
        if freq.get(w, 0) < least:
            freq[w] = least
            raised += 1
    with OUT.open("w", encoding="utf-8", newline="\n") as f:
        f.write("dictionary=main:th,locale=th,description=ไทย "
                "(Thai Wikipedia counts, PyThaiNLP words_th),version=2\n")
        for w, n in sorted(freq.items(), key=lambda x: (-x[1], x[0])):
            f.write(f"word={w},f={n}\n")
    print(f"{signs} Thai signs read, {len(freq)} forms, "
          f"{raised} raised by hand -> {OUT}")


if __name__ == "__main__":
    main()
