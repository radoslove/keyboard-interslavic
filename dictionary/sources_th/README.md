# Sources of the Thai wordlist (`main_th.combined`)

The downloads are not committed. To rebuild:

    B=https://raw.githubusercontent.com/PyThaiNLP/pythainlp/dev/pythainlp/corpus
    curl -sSLfo dictionary/sources_th/tnc_freq.txt $B/tnc_freq.txt
    curl -sSLfo dictionary/sources_th/words_th.txt $B/words_th.txt
    python3 tools/build_th_wordlist.py
    python3 build_swipe_dictionary.py th

| Source | What it gives | License |
|---|---|---|
| [PyThaiNLP](https://github.com/PyThaiNLP/pythainlp) `tnc_freq.txt` | words and their counts, from the Thai National Corpus | CC0-1.0, as stated in the project's `corpus_license.md` |
| PyThaiNLP `words_th.txt` | which forms are words | CC0-1.0, same statement |

Built 2026-12-02: **25 619 forms**. A form is kept when both files have it and
every sign of it has a key on the Kedmanee layout. Thai writes no space between
words, so the list holds words as the two sources cut them.

Not checked: the licence of the Thai National Corpus itself, from which the
counts were taken, and the list has not been read by a Thai reader.
