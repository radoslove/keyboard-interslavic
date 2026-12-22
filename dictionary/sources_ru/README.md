# Sources of the Russian wordlist (`main_ru.combined`)

The downloads are not committed. To rebuild:

    curl -sSLfo dictionary/sources_ru/ru_50k.txt \
      https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/ru/ru_50k.txt
    curl -sSLfo dictionary/sources_ru/ru.dic \
      https://raw.githubusercontent.com/wooorm/dictionaries/main/dictionaries/ru/index.dic
    curl -sSLfo dictionary/sources_ru/ru.aff \
      https://raw.githubusercontent.com/wooorm/dictionaries/main/dictionaries/ru/index.aff
    python -m pip install spylls
    python tools/build_cyrillic_wordlist.py ru

| Source | What it gives | License |
|---|---|---|
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 `ru_50k` (OpenSubtitles) | word forms and frequencies | CC BY-SA 4.0 |
| [hunspell-ru](https://github.com/wooorm/dictionaries/tree/main/dictionaries/ru) by Alexander I. Lebedev, read with [spylls](https://github.com/zverok/spylls) | which forms exist | BSD-style — lookup at build time, no text copied |

The list is written in the keyboard's INTERNAL LATIN, one character per
Cyrillic letter, for the phonetic layout (ЯШЕРТЫ): `я q`, `ш w`, `ы y`, `ч h`,
`х x`, `ц c`, `й j`, the rest on their look-alike keys; the held letters are
`ё ë`, `э ê` (on `e`), `щ ŵ` (on `w`), `ж ž` (on `z`), `ь ḃ`, `ъ ḅ` (on `b`) and
`ю ü` (on `u`). `Script` turns it back into Cyrillic.

Built 2026-11-11: **41 909 forms**; hunspell rejected 6 316 of the 50 000
(13 %, mostly names from the subtitles), and 1 775 more were not pure Cyrillic
or were stray single letters.

The resulting wordlist is a derivative of FrequencyWords and is therefore
CC BY-SA 4.0.

## Proper names (2026-12-22)

`tools/proper_case.py ru` on Russian Wikipedia, dump 2023-11-01 (`wikimedia/wikipedia`
on Hugging Face, `20231101.ru`, `train-00006-of-00021.parquet`; CC BY-SA 4.0 and GFDL). The
sentences were written into this list's internal Latin letter by letter, the capital
kept (`cross_leak.TO_CYR`), into `dictionary/sources_ru/rus_wikipedia_hf_20231101/`
(not committed); hunspell is asked in Cyrillic. Recipe and the "restore from git
first" rule: `dictionary/sources_nb/README.md`. 1174 names restored, 11
capital-first twins (Москва, Россия, Европы). Ordinary words get no capital twin; days and months stay
lowercase. The keyboard carries the capital of the internal Latin over to Cyrillic.

