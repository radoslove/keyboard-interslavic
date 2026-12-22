# Sources of the Bulgarian wordlist (`main_bg.combined`)

The downloads are not committed. To rebuild:

    curl -sSLfo dictionary/sources_bg/bg_50k.txt \
      https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/bg/bg_50k.txt
    curl -sSLfo dictionary/sources_bg/bg.dic \
      https://raw.githubusercontent.com/wooorm/dictionaries/main/dictionaries/bg/index.dic
    curl -sSLfo dictionary/sources_bg/bg.aff \
      https://raw.githubusercontent.com/wooorm/dictionaries/main/dictionaries/bg/index.aff
    python -m pip install spylls
    python tools/build_cyrillic_wordlist.py bg
    python3 build_swipe_dictionary.py bg

| Source | What it gives | License |
|---|---|---|
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 `bg_50k` (OpenSubtitles) | word forms and frequencies | CC BY-SA 4.0 |
| [hunspell-bg](https://github.com/wooorm/dictionaries/tree/main/dictionaries/bg) from [bgOffice](http://bgoffice.sourceforge.net), read with [spylls](https://github.com/zverok/spylls) | which forms exist | GPL-2.0 OR LGPL-2.1 OR MPL-1.1 - lookup at build time, no text copied |

The list is in the keyboard's INTERNAL LATIN, one character per letter, for
the traditional phonetic layout ЯВЕРТЪ (xkeyboard-config `bg(phonetic)`):
`я q`, `в w`, `ъ y`, `ь x`, `ж v`, `х h`, `ц c`, the rest on their look-alike
keys; held: `ш š` and `щ ŝ` (on `s`), `ч č` (`c`), `ю ü` (`u`), `ѝ ì` (`i`).

Built 2026-11-11: **40 453 forms**; hunspell rejected 7 933 of the 50 000,
1 614 more were not pure Cyrillic or stray single letters.

The resulting wordlist is a derivative of FrequencyWords and is therefore
CC BY-SA 4.0.

## Proper names (2026-12-22)

`tools/proper_case.py bg` on Bulgarian Wikipedia, dump 2023-11-01 (`wikimedia/wikipedia`
on Hugging Face, `20231101.bg`, `train-00002-of-00003.parquet`; CC BY-SA 4.0 and GFDL). The
sentences were written into this list's internal Latin letter by letter, the capital
kept (`cross_leak.TO_CYR`), into `dictionary/sources_bg/bul_wikipedia_hf_20231101/`
(not committed); hunspell is asked in Cyrillic. Recipe and the "restore from git
first" rule: `dictionary/sources_nb/README.md`. 1074 names restored, 15
capital-first twins (София, България, Европа). Ordinary words get no capital twin; days and months stay
lowercase. The keyboard carries the capital of the internal Latin over to Cyrillic.

