# Sources of the Thai wordlist (`main_th.combined`)

The downloads are not committed. To rebuild:

    curl -sSLfo dictionary/sources_th/thwiki-latest-pages-articles.xml.bz2 \
      https://dumps.wikimedia.org/thwiki/latest/thwiki-latest-pages-articles.xml.bz2
    curl -sSLfo dictionary/sources_th/words_th.txt \
      https://raw.githubusercontent.com/PyThaiNLP/pythainlp/dev/pythainlp/corpus/words_th.txt
    python3 tools/build_th_wordlist.py --all
    python3 build_swipe_dictionary.py th

| Source | What it gives | License |
|---|---|---|
| [Thai Wikipedia](https://th.wikipedia.org), the `pages-articles` dump of 2026-12-01 | the counts: how often each word stands in the text of the articles | CC BY-SA 4.0 |
| [PyThaiNLP](https://github.com/PyThaiNLP/pythainlp) `words_th.txt` | which forms are words | CC0-1.0, as stated in the project's `corpus_license.md` |

Thai writes no space between words, so the build cuts the text itself: every
run of Thai signs is split into the fewest words of the list that cover it.
A form is kept when the text has it at least 5 times and every sign of it has
a key on the Kedmanee layout.

Built 2026-12-03 from the whole dump, about 390 million Thai signs:
**42 381 forms**.

The counts come from an encyclopedia, so words of everyday talk stand low in
them: `ครับ` near place 6 500, `สวัสดี` near place 7 900. For that,
`dictionary/th_everyday.tsv` lists 330 words of talk and chat by hand, in
three groups, and the build gives each at least the `f` of its group (235,
215, 195). 313 words were raised that way, and `ครับ` now stands at place 13.
The words and their groups were chosen by a language model and their spelling
was matched sign for sign against `words_th.txt` (two are not in it:
`ไม่ใช่`, `ไม่สบาย`).

The first build (2026-12-02) took its counts from PyThaiNLP's `tnc_freq.txt`,
which comes from the Thai National Corpus. The terms of that corpus could not
be read, so the counts were replaced.

Not checked: neither list has been read by a Thai reader.
