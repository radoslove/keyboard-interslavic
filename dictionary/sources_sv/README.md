# Sources of the Swedish wordlist (`main_sv.combined`)

The downloads are not committed. To rebuild (LibreOffice dictionaries pinned to
commit `79195b017e6d70151337856c59e7d13d311d6630`, 2026-11-24):

    C=79195b017e6d70151337856c59e7d13d311d6630
    curl -sSLfo dictionary/sources_sv/sv_50k.txt \
      https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/sv/sv_50k.txt
    curl -sSLfo dictionary/sources_sv/sv_SE.dic \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/$C/sv_SE/dictionaries/sv_SE.dic
    curl -sSLfo dictionary/sources_sv/sv_SE.aff \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/$C/sv_SE/dictionaries/sv_SE.aff
    curl -sSLfo dictionary/sources_sv/LICENSE_en_US.txt \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/$C/sv_SE/LICENSE_en_US.txt
    python -m pip install spylls
    python tools/build_freq_wordlist.py sv            # --no-hunspell: frequency list alone

| Source | What it gives | License |
|---|---|---|
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 `sv_50k` (OpenSubtitles) | word forms and frequencies | CC BY-SA 4.0 |
| [hunspell sv_SE](https://github.com/LibreOffice/dictionaries/tree/master/sv_SE) (© 2003-19 Göran Andersson), read with [spylls](https://github.com/zverok/spylls) | which forms exist | LGPL-3.0 — lookup at build time, no text copied |

Sizes downloaded 2026-12-11: `sv_SE.dic` 3 938 932 B, `sv_SE.aff` 18 582 B,
`sv_50k.txt` 623 913 B. Nothing from the `.dic`/`.aff` goes into the app: hunspell
only answers "is this a Swedish word". A form is kept if hunspell accepts it in
lowercase (the genitive `-s` on a known stem as well); a form it accepts only
capitalised is kept as a proper name with its capital.

The resulting wordlist is a derivative of FrequencyWords and is therefore
distributed under **CC BY-SA 4.0**.

## Proper names (2026-12-22)

`tools/proper_case.py sv` on Swedish Wikipedia, dump 2023-11-01 (`wikimedia/wikipedia`
on Hugging Face, `20231101.sv`, shards 1-4 of 5; CC BY-SA 4.0 and GFDL), turned into
`dictionary/sources_sv/swe_wikipedia_hf_20231101/` (sentences + word counts, not
committed). Recipe and the "restore from git first" rule: `dictionary/sources_nb/README.md`.
The capitalised entries of the hunspell dictionary decide which spellings are names.
561 names restored, 120 capital-first twins, 39 lowercase forms capitalised (Sverige, Stockholm, Göteborgs; `paris` → `Paris`).
Ordinary words get no capital twin; days and months stay lowercase.

