# Source of the try-box gloss (`assets/gloss_<lang>.tsv`)

The download is not committed. To rebuild:

    curl -sSLfo dictionary/sources_wikt/pl-extract.jsonl.gz \
      https://kaikki.org/dictionary/downloads/pl/pl-extract.jsonl.gz
    python tools/build_gloss.py

| Source | What it gives | License |
|---|---|---|
| [Polish Wiktionary](https://pl.wiktionary.org) as extracted by [wiktextract](https://github.com/tatuylonen/wiktextract) ([kaikki.org](https://kaikki.org/plwiktionary/)) | Polish definitions of words in other languages (`Haus` -> `dom`), translation tables of Polish entries, inflection tables | CC BY-SA 4.0 (and GFDL) |

Built 2026-11-15 from the extract of 2026-10-30: one line per entry (its forms,
a tab, the gloss); Polish kept to the 15 000 entries whose forms the Polish
keyboard list ranks highest, English to 20 000. The gloss files are a derivative
of Wiktionary and are distributed under **CC BY-SA 4.0**, not MIT; the app names
the source under the gloss.

## Second voice for leak verdicts (`tools/wikt_sieve.py`)

English-Wiktionary extracts per language, used to confirm reviewer verdicts on
cross-standard leaks (Serbo-Croatian regional labels Croatia / Serbia / Bosnia,
Ekavian / Ijekavian; presence in Slovak/Czech and Macedonian/Bulgarian):

    for L in Serbo-Croatian Slovak Czech Macedonian Bulgarian Russian Ukrainian Belarusian; do N=${L//-/}
      curl -sSLfo dictionary/sources_wikt/en-$N.jsonl.gz \
        https://kaikki.org/dictionary/$L/kaikki.org-dictionary-$N.jsonl.gz; done
    python -X utf8 tools/wikt_sieve.py dictionary/sources_wikt dictionary/verdicts_pending.tsv out.tsv --selftest
    python -X utf8 tools/wikt_sieve.py dictionary/sources_wikt dictionary/verdicts_pending.tsv out.tsv

`verdicts_pending.tsv` = reviewer verdicts of medium/low confidence that are NOT in
`verdicts.tsv`. A pending verdict enters `verdicts.tsv` only when the sieve says ZA
(Wiktionary ties the form to the neighbour only). An unlabelled entry is NOT a
contradiction, just no confirmation. Downloaded 2026-12-10; CC BY-SA 4.0.

## Modifications

The gloss files are **modified** from the Wiktionary extract: one sense per entry, stress
marks removed for ru/uk/be, and single reviewed corrections listed in
`dictionary/gloss_verdicts.tsv` (applied by `tools/build_gloss.py`). They stay under CC BY-SA 4.0.

Russian, Ukrainian and Belarusian (261210): presence of a reviewed `keep` form in the
language's own extract is the second source for `keep` verdicts in `ru` and `be`.
