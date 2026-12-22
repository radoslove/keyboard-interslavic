# Sources of the Danish wordlist (`main_da.combined`)

The downloads are not committed. To rebuild (LibreOffice dictionaries pinned to
commit `79195b017e6d70151337856c59e7d13d311d6630`, 2026-11-24):

    C=79195b017e6d70151337856c59e7d13d311d6630
    curl -sSLfo dictionary/sources_da/da_50k.txt \
      https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/da/da_50k.txt
    curl -sSLfo dictionary/sources_da/da_DK.dic \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/$C/da_DK/da_DK.dic
    curl -sSLfo dictionary/sources_da/da_DK.aff \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/$C/da_DK/da_DK.aff
    curl -sSLfo dictionary/sources_da/README_da_DK.txt \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/$C/da_DK/README_da_DK.txt
    python -m pip install spylls
    python tools/build_freq_wordlist.py da            # --no-hunspell: frequency list alone

| Source | What it gives | License |
|---|---|---|
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 `da_50k` (OpenSubtitles) | word forms and frequencies | CC BY-SA 4.0 |
| [hunspell da_DK](https://github.com/LibreOffice/dictionaries/tree/master/da_DK) (Stavekontrolden 2.9.101, 07-06-2026, © Foreningen for frit tilgængelige sprogværktøjer, based on data from Det Danske Sprog- og Litteraturselskab), read with [spylls](https://github.com/zverok/spylls) | which forms exist | GPL-2.0 / LGPL-2.1 / MPL-1.1 — lookup at build time, no text copied |

Sizes downloaded 2026-12-11: `da_DK.dic` 3 894 244 B, `da_DK.aff` 82 864 B,
`da_50k.txt` 616 396 B. Nothing from the `.dic`/`.aff` goes into the app: hunspell
only answers "is this a Danish word". A form is kept if hunspell accepts it in
lowercase (the genitive `-s` on a known stem as well); a form it accepts only
capitalised is kept as a proper name with its capital.

The resulting wordlist is a derivative of FrequencyWords and is therefore
distributed under **CC BY-SA 4.0**.

## Proper names (2026-12-22)

`tools/proper_case.py da` on Danish Wikipedia, dump 2023-11-01 (`wikimedia/wikipedia`
on Hugging Face, `20231101.da`, `train-00000-of-00002.parquet`; CC BY-SA 4.0 and GFDL), turned into
`dictionary/sources_da/dan_wikipedia_hf_20231101/` (sentences + word counts, not
committed). Recipe and the "restore from git first" rule: `dictionary/sources_nb/README.md`.
The capitalised entries of the hunspell dictionary decide which spellings are names.
1111 names restored, 118 capital-first twins, 13 lowercase forms capitalised (Odense, Aarhus, Færøerne).
Ordinary words get no capital twin; days and months stay lowercase.

