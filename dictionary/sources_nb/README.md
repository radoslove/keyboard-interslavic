# Sources of the Norwegian bokmål wordlist (`main_nb.combined`)

The downloads are not committed. To rebuild:

    curl -sSLfo dictionary/sources_nb/no_50k.txt \
      https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/no/no_50k.txt
    curl -sSLfo dictionary/sources_nb/nb_NO.dic \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/master/no/nb_NO.dic
    curl -sSLfo dictionary/sources_nb/nb_NO.aff \
      https://raw.githubusercontent.com/LibreOffice/dictionaries/master/no/nb_NO.aff
    python -m pip install spylls
    python tools/build_nb_wordlist.py
    python build_swipe_dictionary.py nb

| Source | What it gives | License |
|---|---|---|
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords) 2018 `no_50k` (OpenSubtitles) | word forms and frequencies | CC BY-SA 4.0 |
| [hunspell nb_NO](https://github.com/LibreOffice/dictionaries/tree/master/no) (Norsk ordbank), read with [spylls](https://github.com/zverok/spylls) | which forms exist | GPL — lookup, no text copied |
| [Norwegian Wikipedia](https://no.wikipedia.org) dump 2023-11-01 (`wikimedia/wikipedia` on Hugging Face, `20231101.no`, shard 0 of 3) | which spelling a name takes inside a sentence (`Norge`, `Oslo`, `finn` / `Finn`) and names the subtitles lack — `tools/proper_case.py nb` | CC BY-SA 4.0 (and GFDL) |

## Proper names (2026-12-21)

The Leipzig corpora were unreachable that evening, so the case-preserving text
is Wikipedia instead (to be redone on Leipzig `nob_…` when it is back: restore
`main_nb.combined` from git first, then run the step on the Leipzig folder - the
step only adds capitals, it never takes one back). The parquet shard cannot be
read on the Windows build machine (Smart App Control blocks pyarrow's DLL), so it was turned into a
Leipzig-style folder on a Linux box:

    curl -sSLfo p.parquet https://huggingface.co/datasets/wikimedia/wikipedia/resolve/main/20231101.no/train-00000-of-00003.parquet
    # pyarrow: one "id<TAB>sentence" line per sentence (paragraphs >= 40 chars,
    # split after . ! ? before a capital or a quote)
    #   -> dictionary/sources_nb/nob_wikipedia_hf_20231101/nob_wikipedia_hf_20231101-sentences.txt
    # word counts "rank<TAB>word<TAB>count" -> …-words.txt
    curl -sSLfo dictionary/sources_nb/nb_NO.dic https://raw.githubusercontent.com/LibreOffice/dictionaries/master/no/nb_NO.dic
    curl -sSLfo dictionary/sources_nb/nb_NO.aff https://raw.githubusercontent.com/LibreOffice/dictionaries/master/no/nb_NO.aff
    python tools/proper_case.py nb
    python tools/apply_verdicts.py

4.0 M sentences (thresholds scale x4 from the 1M-sentence Polish corpus): 33
capitalised, 18 twins, 65 capital-first twins (`Karl`/`karl`, `England`/`england`;
lowercase one lower, because hunspell knows it too), 1 894 names restored (`Norge`,
`Oslo`, `Bergen`, `Danmark` f 90). Ordinary words get no capital twin (`finn`, `time`). Gate:
`tools/test_proper_names.py`.


Built 2026-11-07: **35 835 forms** (was 49 206); hunspell rejected **13 399**
(names such as `gotham`, `dewey`, `loomis`, English such as `the`, `new`,
subtitle OCR slips such as `lkke`, `lngen`), and 766 more were other letters or
stray single letters. A form is kept only if hunspell accepts it **as
lowercase**; the genitive `-s` (`verdens`, `dagens`) is accepted on a stem
hunspell knows, because the nb_NO affix rules lack it.

Frequency bytes keep the log scale of the previous list
(`tools/build_freq_wordlist.py`): replaying real glides showed the isv-quantile
scale of the Czech builder pushes `hvordan` below `gleden`.

The resulting wordlist is a derivative of FrequencyWords and is therefore
distributed under **CC BY-SA 4.0**, not MIT.
