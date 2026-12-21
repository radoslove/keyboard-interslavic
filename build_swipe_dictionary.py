#!/usr/bin/env python3
"""Compile the wordlist into the binary the swipe decoder reads at runtime.

    python3 build_swipe_dictionary.py          # isv
    python3 build_swipe_dictionary.py pl       # the Polish keyboard
    python3 build_swipe_dictionary.py en       # the English keyboard
    python3 build_swipe_dictionary.py nb       # Norwegian: 29 keys, format version 2
    python3 build_swipe_dictionary.py ru jcuken  # the national grid: ru uk be

Source is `dictionary/main_isv.combined` - the same 248 840 forms shipped to
Android. Nothing is pruned. The 5.2 MB cut we made for Keyman in August was
forced by the trie format, not by the data: as a flat blob the whole lexicon is
3.2 MB, which a keyboard extension can hold without noticing. That matters,
because pruning by frequency also drops rarer forms of common paradigms, and a
swipe decoder that cannot produce `pisala` is a swipe decoder that is wrong
about Interslavic.

The file is READ IN PLACE - the decoder never parses it up front. Entries are
grouped into 676 buckets keyed by (first letter, last letter), so a gesture only
touches the handful of buckets whose endpoints its path could plausibly have,
and startup cost is zero.

Layout (little endian):

    magic     8    "ISVSWIPE"
    version   2    1 (26 keys a-z) or 2
    keys      1    ONLY in version 2: number of keys K (29 for nb: a-z å ø æ)
    count     4    number of entries
    offsets   4*(K*K+1)  byte offset of each bucket into the entry blob,
                     plus a terminator, relative to the blob start
    blob      ...  entries, grouped by bucket, each bucket sorted by
                   descending frequency:
                       freq     1   1..255, as in the source
                       keyLen   1   letters in the folded key sequence
                       wordLen  1   bytes of UTF-8 in the display form
                       keys     n   0..K-1, index into 'a'..'z' (+ 'åøæ')
                       word     m   UTF-8, WITH its diacritics

The key sequence is folded to the base letters because the accented letters are
not keys - `č` lives on longpress of `c`, so a finger spelling `červeny` crosses
exactly the same keys as `cerveny`. Folding here rather than at runtime is what
lets the decoder work in plain key indices and still emit correct orthography.
"""

import re
import struct
import unicodedata
import sys
from pathlib import Path

LANG = sys.argv[1] if len(sys.argv) > 1 else "isv"
SRC = Path(f"dictionary/main_{LANG}.combined")
OUT = Path(f"ios/Keyboard/Resources/{LANG}_swipe.bin")

# The four standard-orthography letters, mapped to the key they are held on.
# HOUSE_STYLE §1: the extended alphabet does not exist here, so this is the
# complete set - if that ever changes, this table and Layout.accents change
# together.
FOLD = {"č": "c", "š": "s", "ž": "z", "ě": "e"}
if LANG == "pl":
    # Polish letters on longpress of their base key, as on every Polish
    # phone keyboard. `ł` is folded here explicitly: Unicode does not treat it
    # as `l` with a diacritic, so no generic folding would.
    FOLD = {"ą": "a", "ć": "c", "ę": "e", "ł": "l", "ń": "n",
            "ó": "o", "ś": "s", "ź": "z", "ż": "z"}
if LANG == "cs":
    # Czech: the fifteen letters with diacritics held on thirteen base keys,
    # as on Android 3.5.31. Rows (QWERTY or QWERTZ) do not matter here: the
    # file stores LETTER indices, and the keyboard measures where each sits.
    FOLD = {"á": "a", "č": "c", "ď": "d", "é": "e", "ě": "e", "í": "i",
            "ň": "n", "ó": "o", "ř": "r", "š": "s", "ť": "t", "ú": "u",
            "ů": "u", "ý": "y", "ž": "z"}
if LANG == "sk":
    # Slovak: seventeen letters with marks on fourteen base keys, as on
    # Android (Layout.skOwn). `ä` sits on `a` here - on the Norwegian keyboard
    # it folds to its own `æ` key, which Slovak does not have.
    FOLD = {"á": "a", "ä": "a", "č": "c", "ď": "d", "é": "e", "í": "i",
            "ĺ": "l", "ľ": "l", "ň": "n", "ó": "o", "ô": "o", "ŕ": "r",
            "š": "s", "ť": "t", "ú": "u", "ý": "y", "ž": "z"}
if LANG == "es":
    # Spanish: the acute vowels and `ü` held on their vowel (Android
    # Layout.esOwn); `ñ` is a key of its own and is not folded.
    FOLD = {"á": "a", "é": "e", "í": "i", "ó": "o", "ú": "u", "ü": "u"}
if LANG == "fr":
    # French (Android Layout.frOwn, Dictionary.foldBase): every mark held on
    # its base letter, the ligatures on o and a. `'` and `-` are written but
    # never drawn (`peut-être`, `aujourd'hui`).
    FOLD = {"é": "e", "è": "e", "ê": "e", "ë": "e", "à": "a", "â": "a",
            "æ": "a", "ç": "c", "ù": "u", "û": "u", "ü": "u", "î": "i",
            "ï": "i", "ô": "o", "œ": "o", "ÿ": "y"}
if LANG == "nl":
    # Dutch (Android Layout.nlOwn): the marks held on their base letter; the
    # apostrophe inside a word (`auto's`, `zo'n`) and `-` are not drawn.
    FOLD = {"ë": "e", "é": "e", "è": "e", "ê": "e", "ï": "i", "í": "i",
            "î": "i", "ö": "o", "ó": "o", "ô": "o", "ü": "u", "ú": "u",
            "û": "u", "á": "a", "à": "a", "ç": "c"}
if LANG == "ro":
    # Romanian (Android Layout.roOwn): ă â on a, î on i, ș ț on s t, the old
    # cedilla ş ţ with them; `-` (`s-a`, `într-o`) is not drawn.
    FOLD = {"ă": "a", "â": "a", "î": "i", "ș": "s", "ş": "s", "ț": "t",
            "ţ": "t"}
if LANG == "it":
    # Italian: the accented vowels held on their vowel (Android Layout.itOwn).
    FOLD = {"à": "a", "è": "e", "é": "e", "ì": "i", "í": "i", "î": "i",
            "ò": "o", "ó": "o", "ù": "u", "ú": "u"}
if LANG == "sl":
    # Slovenian: only č š ž of its own (Android Layout.slOwn).
    FOLD = {"č": "c", "š": "s", "ž": "z"}
if LANG in ("hr", "sr", "bs"):
    # Croatian, Serbian (Latin) and Bosnian: č ć đ š ž (Android Layout.hrSrOwn).
    # `đ` is folded by hand - Unicode does not see it as `d` with a mark.
    FOLD = {"č": "c", "ć": "c", "đ": "d", "š": "s", "ž": "z"}
if LANG == "mk":
    # Macedonian: the wordlist is already in the keyboard's internal Latin
    # (tools/build_mk_wordlist.py, one character per Cyrillic letter). The
    # letters with no Latin base fold onto the key they are drawn on - the
    # digraph keys q w x for ǉ ǌ ǆ, holds on g k z for ǵ ḱ ẑ (Android
    # Dictionary.foldBase).
    FOLD = {"ǉ": "q", "ǌ": "w", "ǆ": "x", "ǵ": "g", "ḱ": "k", "ẑ": "z",
            "č": "c", "š": "s", "ž": "z"}
if LANG == "ru":
    # Russian's internal Latin (tools/build_cyrillic_wordlist.py, phonetic
    # layout): the held letters fold onto their key (Android Dictionary.foldBase).
    FOLD = {"ë": "e", "ê": "e", "ŵ": "w", "ž": "z", "ḃ": "b", "ḅ": "b", "ü": "u"}
if LANG == "sla":
    # Proto-Slavic (tools/build_sla_wordlist.py): the list is in internal Latin,
    # `ъ` `ь` already on their keys `q` `f`; the held letters fold to their base.
    FOLD = {"č": "c", "ď": "d", "ě": "e", "ę": "e", "ľ": "l", "ň": "n",
            "ǫ": "o", "ř": "r", "š": "s", "ś": "s", "ť": "t", "ž": "z"}
if LANG == "uk":
    # Ukrainian's internal Latin (tools/build_cyrillic_wordlist.py); covers both
    # measured arrangements, whose held letters never collide.
    FOLD = {"ê": "e", "ï": "i", "ü": "u", "č": "c", "š": "s", "ŝ": "s",
            "ĝ": "g", "ž": "z", "ŵ": "w", "ḃ": "b"}
if LANG == "bg":
    # Bulgarian's internal Latin (tools/build_cyrillic_wordlist.py); covers both
    # measured arrangements, whose held letters never collide.
    FOLD = {"č": "c", "š": "s", "ŝ": "s", "ü": "u", "ì": "i", "ŵ": "w",
            "ḃ": "b", "ä": "a"}
if LANG == "be":
    # Belarusian's internal Latin (tools/build_cyrillic_wordlist.py BE_A,
    # `by(phonetic)`): the held letters fold onto their key (Android
    # Dictionary.foldBase); the apostrophe (`сям'я`) is skipped as in uk.
    FOLD = {"š": "s", "č": "c", "ŭ": "u", "ü": "u", "ê": "e", "ë": "e"}
if LANG == "en":
    # Plain a-z: a form with any other letter (`café`) cannot be swiped and
    # is left out, as on Android.
    FOLD = {}
if LANG in ("nb", "isc", "da"):
    # Norwegian: æ ø å are KEYS (rows of 11, as on Android 3.5.8), so they
    # are key indices 26-28, not folded. Held accents fold to their base;
    # the Swedish/Danish ä ö held on æ ø fold to those keys.
    # Danish (Android 3.13): the same letters and holds, only `æ ø` swap
    # places on the keys - the file stores letters, not positions.
    FOLD = {"é": "e", "è": "e", "ê": "e", "ó": "o", "ò": "o", "ô": "o",
            "à": "a", "ä": "æ", "ö": "ø"}
if LANG == "sv":
    # Swedish (Android 3.13, Layout.svOwn): å ö ä are KEYS, key indices 26-28.
    # Held accents fold to their base, `ü` (müsli) to u; the Norwegian and
    # Danish æ ø held on ä ö fold to those keys.
    FOLD = {"é": "e", "è": "e", "ê": "e", "ó": "o", "ò": "o", "ô": "o",
            "à": "a", "ü": "u", "æ": "ä", "ø": "ö"}
if LANG == "de":
    # German: ü ö ä are KEYS (rows of 11, Android 3.9.18+), key indices 26-28;
    # `ß` is held on `s`. Loanword accents (Café, Señor) fold to their base
    # through NFD below. Case is kept in the display form: nouns stay capital.
    FOLD = {"ß": "s"}
ALPHA = "abcdefghijklmnopqrstuvwxyz" + (
    "åøæ" if LANG in ("nb", "isc", "da") else "åöä" if LANG == "sv"
    else "üöä" if LANG == "de"
    else "ñ" if LANG == "es" else "")

# ЙЦУКЕН (261201, Android 3.12.80), the national grid of ru uk be next to the
# phonetic one: a second file, `<lang>_jcuken_swipe.bin`. Every letter of the
# grid is a key of its own - the letters outside a-z get the indices after 25,
# in the order of the rows (iOS `Layout.jcukenKeys` must list them the same
# way) - and a held letter folds onto the key it is held on (ё on е, ъ on ь,
# ї on і, ґ on г). Rows and holds mirror `Layout.JCUKEN_CYR` / `JCUKEN_HOLDS_CYR`
# and `tools/swipe_eval.py`.
JCUKEN = len(sys.argv) > 2 and sys.argv[2] == "jcuken"
JCUKEN_CYR = {
    "ru": ["йцукенгшщзх", "фывапролджэ", "ячсмитьбю"],
    "uk": ["йцукенгшщзх", "фівапролджє", "ячсмитьбю"],
    "be": ["йцукенгшўзх", "фывапролджэ", "ячсмітьбю"],
}
JCUKEN_HELD = {"ru": {"ё": "е", "ъ": "ь"}, "uk": {"ї": "і", "ґ": "г"}, "be": {"ё": "е"}}
if JCUKEN:
    sys.path.insert(0, str(Path(__file__).resolve().parent / "tools"))
    import build_cyrillic_wordlist as _bcw
    _T = _bcw.TABLES[LANG]
    _grid = "".join(_T[c] for row in JCUKEN_CYR[LANG] for c in row)
    ALPHA += "".join(c for c in _grid if c not in ALPHA)
    # Only the held letters fold: the phonetic grid's folds (щ onto ш) do
    # not hold here, where those letters are keys.
    FOLD = {_T[held]: _T[on] for held, on in JCUKEN_HELD[LANG].items()}
    OUT = Path(f"ios/Keyboard/Resources/{LANG}_jcuken_swipe.bin")
# Thai (261202): the 45 keys of the Kedmanee base layer are the key indices,
# in the order of the rows (iOS `Layout.thaiBase` must list them the same
# way); a sign of the shift layer folds onto the key it sits on, as a held
# letter does elsewhere. No a-z at all.
TH_BASE = "ๅ/-ภถุึคตจขช" "ๆไำพะัีรนยบล" "ฟหกดเ้่าสวง" "ผปแอิืทมใฝ"
TH_UPPER = "+๑๒๓๔ู฿๕๖๗๘๙" "๐\"ฎฑธํ๊ณฯญฐ," "ฤฆฏโฌ็๋ษศซ." "()ฉฮฺ์?ฒฬฦ"
if LANG == "th":
    ALPHA = TH_BASE
    FOLD = dict(zip(TH_UPPER, TH_BASE))
KEYS = len(ALPHA)
INDEX = {c: i for i, c in enumerate(ALPHA)}


def fold(word):
    """Display form -> key letters, or None if it cannot be typed on the layout."""
    out = []
    for ch in word.lower():
        if ch == "'":
            continue               # Ukrainian apostrophe: written, never drawn
        if ch == "-" and LANG in ("fr", "nl", "ro"):
            continue               # peut-être, s-a: written, never drawn
        ch = FOLD.get(ch, ch)
        if ch not in INDEX and LANG == "de":
            ch = unicodedata.normalize("NFD", ch)[0]
        if ch not in INDEX or (JCUKEN and ch not in _grid):
            return None            # not a key of this grid
        out.append(INDEX[ch])
    return out


def main():
    if not SRC.exists():
        sys.exit(f"missing source: {SRC}")

    entries = []
    skipped = 0
    for line in SRC.open(encoding="utf-8"):
        m = re.match(r"\s*word=(\S+?),f=(\d+)", line)
        if not m:
            continue
        word, freq = m.group(1), int(m.group(2))
        keys = fold(word)
        if keys is None or not keys:
            skipped += 1
            continue
        entries.append((keys, word, min(max(freq, 1), 255)))

    buckets = {}
    for keys, word, freq in entries:
        buckets.setdefault((keys[0], keys[-1]), []).append((freq, keys, word))

    blob = bytearray()
    offsets = []
    for first in range(KEYS):
        for last in range(KEYS):
            offsets.append(len(blob))
            # Descending frequency so the likeliest reading of an ambiguous
            # path is also the one found first.
            for freq, keys, word in sorted(buckets.get((first, last), []),
                                           key=lambda e: -e[0]):
                utf8 = word.encode("utf-8")
                if len(keys) > 255 or len(utf8) > 255:
                    continue
                blob += struct.pack("<BBB", freq, len(keys), len(utf8))
                blob += bytes(keys)
                blob += utf8
    offsets.append(len(blob))

    # Version 1 = the 26 keys a-z (every file before nb). Version 2 adds one
    # byte, the number of keys, so a layout with own keys (å ø æ) gets
    # KEYS x KEYS buckets and old files stay readable unchanged.
    if KEYS == 26:
        header = b"ISVSWIPE" + struct.pack("<HI", 1, len(entries))
    else:
        header = b"ISVSWIPE" + struct.pack("<HBI", 2, KEYS, len(entries))
    header += struct.pack(f"<{len(offsets)}I", *offsets)

    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_bytes(header + blob)

    used = sum(1 for b in buckets.values() if b)
    print(f"{len(entries)} forms -> {OUT} ({OUT.stat().st_size / 1024 / 1024:.2f} MB)")
    print(f"{used} of {KEYS * KEYS} buckets used, largest {max(len(b) for b in buckets.values())}")
    if skipped:
        print(f"{skipped} forms skipped (not typeable on the letter layout)")


if __name__ == "__main__":
    main()
