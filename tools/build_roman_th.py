"""Thai words in Latin letters, for the app's hints and try box.

  * roman_th.tsv   Thai word \t romanization with tones and vowel length \t RTGS

Source: the ENGLISH Wiktionary's Thai entries as extracted by wiktextract
(kaikki.org, `dictionary/sources_wikt/en-thai.jsonl`, CC BY-SA 4.0). Its
pronunciation module derives both lines from the spelling: the one with tone
marks and doubled long vowels (`sà-wàt-dii`), and the Royal Institute's
general system without tones or length (`sa-wat-di`). Nothing is taken from
any publisher's dictionary.

    curl -sSLfo dictionary/sources_wikt/en-thai.jsonl \\
      https://kaikki.org/dictionary/Thai/kaikki.org-dictionary-Thai.jsonl
    python tools/build_roman_th.py
"""
import json
import os

import build_gloss as bg
import ipa_alphabet

SRC = os.path.join(bg.ROOT, "dictionary", "sources_wikt", "en-thai.jsonl")


def main():
    rows = {}
    with open(SRC, encoding="utf-8") as f:
        for line in f:
            d = json.loads(line)
            word = d.get("word") or ""
            # Thai script only: the source also lists `555` (laughter).
            if not word or " " in word or word in rows or not any("\u0e00" <= c <= "\u0e7f" for c in word):
                continue
            tones = rtgs = ""
            for s in d.get("sounds", []):
                r = (s.get("roman") or "").strip()
                tag = s.get("raw_tags") or []
                if not r or "\t" in r:
                    continue
                # A line with anything but its own letters (a dash for a bound
                # form, an ellipsis) is left out.
                if tag == ["Paiboon"] and ipa_alphabet.outside(r, ipa_alphabet.THAI_ROMAN):
                    continue
                if tag == ["Paiboon"] and not tones:
                    tones = r
                elif tag == ["Royal Institute"] and not rtgs:
                    rtgs = r
            if tones or rtgs:
                rows[word] = (tones, rtgs)
    with open(os.path.join(bg.OUT, "roman_th.tsv"), "w", encoding="utf-8", newline="\n") as f:
        for w in sorted(rows):
            f.write(f"{w}\t{rows[w][0]}\t{rows[w][1]}\n")
    print(f"roman_th.tsv: {len(rows)} words")


if __name__ == "__main__":
    main()
