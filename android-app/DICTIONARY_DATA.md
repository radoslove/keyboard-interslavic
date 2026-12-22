# Dictionary data — provenance and scope

The apps built from this code (Interslove `com.radoslove.interslavic`, Mellomskandinavisk
`com.radoslove.interscandinavian`) bundle one wordlist per keyboard language in
`app/src/main/assets/`. Each is a list of word **forms** with frequencies — `word=…,f=…`
lines. A language's list is loaded only when that language is first used.

The app's try box also carries a **word-by-word gloss** (`gloss_<lang>.tsv`, 2026-11-15)
from the Polish Wiktionary, CC BY-SA 4.0 - see
[`dictionary/sources_wikt/README.md`](../dictionary/sources_wikt/README.md). No gloss or
translation from the Interslavic dictionary is bundled.

The wordlists of the Slavic languages pass through a reviewed **overlay**
([`dictionary/verdicts.tsv`](../dictionary/verdicts.tsv), applied by `tools/apply_verdicts.py`):
forms kept, corrected, moved lower or dropped, each with its source and reviewer. The gloss has
its own overlay ([`dictionary/gloss_verdicts.tsv`](../dictionary/gloss_verdicts.tsv)). Both overlays
and the queue of unconfirmed verdicts (`dictionary/verdicts_pending.tsv`) are under **CC BY-SA 4.0**,
like the lists they change.

Norwegian verdicts rest on Bokmålsordboka/Nynorskordboka, Universitetet i Bergen og Språkrådet,
ordbøkene.no, CC-BY 4.0 (looked up through its open API, ord.uib.no); the overlay records the form,
the finding and a link, never the dictionary text.
Frequencies of disputed Norwegian forms were cross-checked in news text: Leipzig Corpora Collection,
`nob_newscrawl_2019_100K`, CC BY 4.0 (https://wortschatz.uni-leipzig.de/en/download).

| Asset | Language | Made from | License of the list |
|---|---|---|---|
| `main_be.combined` | Belarusian | [Leipzig Corpora Collection](https://wortschatz.uni-leipzig.de/en/download) `bel_wikipedia_2021_300K` + `bel_news_2020_100K` + hunspell be_BY as a lookup only (`tools/build_cyrillic_wordlist.py be`; sources and licences: [`dictionary/sources_be/README.md`](../dictionary/sources_be/README.md)) | CC BY 4.0 |
| `main_bs.combined` | Bosnian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `bs_50k` + hunspell bs_BA as a lookup only (`tools/build_bs_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Bosnian Wikipedia](https://bs.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; `tools/proper_case.py bs`, 2026-12-22; sources and licences: [`dictionary/sources_bs/README.md`](../dictionary/sources_bs/README.md)) | CC BY-SA 4.0 |
| `main_bg.combined` | Bulgarian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `bg_50k` + hunspell-bg (bgOffice) as a lookup only (`tools/build_cyrillic_wordlist.py bg`; sources and licences: [`dictionary/sources_bg/README.md`](../dictionary/sources_bg/README.md)) | CC BY-SA 4.0 |
| `main_hr.combined` | Croatian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `hr_50k` + hunspell hr_HR as a lookup only (`tools/build_hr_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Croatian Wikipedia](https://hr.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; `tools/proper_case.py hr`, 2026-12-22; sources and licences: [`dictionary/sources_hr/README.md`](../dictionary/sources_hr/README.md)) | CC BY-SA 4.0 |
| `main_cs.combined` | Czech | FrequencyWords `cs_50k` + [hunspell cs_CZ](https://github.com/LibreOffice/dictionaries/tree/master/cs_CZ) (GPL/LGPL/MPL), read through [spylls](https://github.com/zverok/spylls) as a lookup only (`tools/build_cs_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Czech Wikipedia](https://cs.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; `tools/proper_case.py cs`, 2026-12-21) | CC BY-SA 4.0 |
| `main_da.combined` | Danish | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `da_50k` + [hunspell da_DK](https://github.com/LibreOffice/dictionaries/tree/master/da_DK) (Stavekontrolden, © Foreningen for frit tilgængelige sprogværktøjer, data from Det Danske Sprog- og Litteraturselskab; GPL-2.0 / LGPL-2.1 / MPL-1.1) as a lookup only (`tools/build_freq_wordlist.py da`; sources and licences: [`dictionary/sources_da/README.md`](../dictionary/sources_da/README.md)) | CC BY-SA 4.0 |
| `main_nl.combined` | Dutch | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `nl_50k` + hunspell nl (OpenTaal) as a lookup only (`tools/build_nl_wordlist.py`; sources and licences: [`dictionary/sources_nl/README.md`](../dictionary/sources_nl/README.md)) | CC BY-SA 4.0 |
| `main_en.combined` | English | FrequencyWords `en_50k` (`tools/build_freq_wordlist.py`) | CC BY-SA 4.0 |
| `main_fr.combined` | French | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `fr_50k` + hunspell fr 7.7 (Grammalecte) as a lookup only (`tools/build_fr_wordlist.py`; sources and licences: [`dictionary/sources_fr/README.md`](../dictionary/sources_fr/README.md)) | CC BY-SA 4.0 |
| `main_de.combined` | German | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `de_50k` + [Leipzig Corpora Collection](https://wortschatz.uni-leipzig.de/en/download) news and web + hunspell de_DE_frami as a lookup only (`tools/build_freq_wordlist.py de`; sources and licences: [`dictionary/sources_de/README.md`](../dictionary/sources_de/README.md)) | CC BY-SA 4.0 |
| `main_isc.combined` | Interscandinavian (Norwegian profile) | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `no_50k` (OpenSubtitles) + the [Interscandinavian](https://github.com/radoslove/Interscandinavian) concept forms, Bokmålsordboka-filtered; built in [keyboard-interscandinavian](https://github.com/radoslove/keyboard-interscandinavian) (`dictionary/build_combined.py`) | CC BY-SA 4.0 |
| `main_isv.combined` | Interslavic | forms machine-generated by an inflection engine from a lemma list compiled from various Interslavic lexical resources; frequencies from a text corpus | see below |
| `main_it.combined` | Italian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `it_50k` + hunspell it_IT as a lookup only (`tools/build_it_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Italian Wikipedia](https://it.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; `tools/proper_case.py it`, 2026-12-21; sources and licences: [`dictionary/sources_it/README.md`](../dictionary/sources_it/README.md)) | CC BY-SA 4.0 |
| `main_mk.combined` | Macedonian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `mk_50k` + hunspell-mk (wooorm/dictionaries) as a lookup only (`tools/build_mk_wordlist.py`; sources and licences: [`dictionary/sources_mk/README.md`](../dictionary/sources_mk/README.md)) | CC BY-SA 4.0 |
| `main_nb.combined` | Norwegian bokmål | FrequencyWords `no_50k`, Bokmålsordboka-filtered (`tools/build_freq_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Norwegian Wikipedia](https://no.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; `tools/proper_case.py nb`, 2026-12-21) | CC BY-SA 4.0 |
| `main_pl.combined` | Polish | FrequencyWords `pl_full` + [PoliMorf](https://zil.ipipan.waw.pl/PoliMorf) 0.6.7 (BSD 2-Clause) (`tools/build_pl_wordlist.py`), plus the past-personal and conditional forms PoliMorf cannot hold because their endings are agglutinants (`tools/build_pl_aglutynanty.py`, +136 577 forms, 2026-11-04), plus first names and surnames from the PESEL register ([dane.gov.pl](https://dane.gov.pl) datasets 1667 and 1681, `tools/build_pl_names.py`), plus proper names with their capital decided by mid-sentence spelling in the [Leipzig Corpora Collection](https://wortschatz.uni-leipzig.de/en/download) `pol_news_2023_1M` (CC BY 4.0, attribution: Leipzig Corpora Collection, Universität Leipzig; `tools/proper_case.py pl`, 2026-12-21) — ⚠ reuse terms of the PESEL lists still to be confirmed before a release | CC BY-SA 4.0 |
| `main_sla.combined` | Proto-Slavic | [kaikki.org](https://kaikki.org/dictionary/Proto-Slavic/) wiktextract of English Wiktionary (`tools/build_sla_wordlist.py`; sources and licences: [`dictionary/sources_sla/README.md`](../dictionary/sources_sla/README.md)) | CC BY-SA 4.0 |
| `main_ro.combined` | Romanian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `ro_50k` + hunspell ro (rospell) as a lookup only (`tools/build_ro_wordlist.py`; sources and licences: [`dictionary/sources_ro/README.md`](../dictionary/sources_ro/README.md)) | CC BY-SA 4.0 |
| `main_ru.combined` | Russian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `ru_50k` + hunspell-ru (wooorm/dictionaries) as a lookup only (`tools/build_cyrillic_wordlist.py ru`; sources and licences: [`dictionary/sources_ru/README.md`](../dictionary/sources_ru/README.md)) | CC BY-SA 4.0 |
| `main_sr.combined` | Serbian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `sr_50k` + hunspell sr-Latn as a lookup only (`tools/build_sr_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Serbian Wikipedia](https://sr.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; Cyrillic text transliterated to Latin; `tools/proper_case.py sr`, 2026-12-22; sources and licences: [`dictionary/sources_sr/README.md`](../dictionary/sources_sr/README.md)) | CC BY-SA 4.0 |
| `main_sk.combined` | Slovak | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `sk_50k` + hunspell sk_SK as a lookup only (`tools/build_sk_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Slovak Wikipedia](https://sk.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; `tools/proper_case.py sk`, 2026-12-22; sources and licences: [`dictionary/sources_sk/README.md`](../dictionary/sources_sk/README.md)) | CC BY-SA 4.0 |
| `main_sl.combined` | Slovenian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `sl_50k` + hunspell sl_SI as a lookup only (`tools/build_sl_wordlist.py`), plus proper names with their capital decided by mid-sentence spelling in [Slovene Wikipedia](https://sl.wikipedia.org) (dump 2023-11-01, CC BY-SA 4.0; `tools/proper_case.py sl`, 2026-12-22; sources and licences: [`dictionary/sources_sl/README.md`](../dictionary/sources_sl/README.md)) | CC BY-SA 4.0 |
| `main_es.combined` | Spanish | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `es_50k` + hunspell es_ES (RLA-ES) as a lookup only (`tools/build_es_wordlist.py`; sources and licences: [`dictionary/sources_es/README.md`](../dictionary/sources_es/README.md)) | CC BY-SA 4.0 |
| `main_sv.combined` | Swedish | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `sv_50k` + [hunspell sv_SE](https://github.com/LibreOffice/dictionaries/tree/master/sv_SE) (© Göran Andersson; LGPL-3.0) as a lookup only (`tools/build_freq_wordlist.py sv`; sources and licences: [`dictionary/sources_sv/README.md`](../dictionary/sources_sv/README.md)) | CC BY-SA 4.0 |
| `main_uk.combined` | Ukrainian | [FrequencyWords](https://github.com/hermitdave/FrequencyWords) `uk_50k` + hunspell-uk (brown-uk/dict_uk) as a lookup only (`tools/build_cyrillic_wordlist.py uk`; sources and licences: [`dictionary/sources_uk/README.md`](../dictionary/sources_uk/README.md)) | CC BY-SA 4.0 |

**License / ownership:** the apps' **code** is MIT (see the repository `LICENSE`). The
FrequencyWords-based lists (and the Proto-Slavic one, from Wiktionary) are distributed
under **CC BY-SA 4.0**; the Belarusian list, from the Leipzig corpora, under **CC BY 4.0**
(attribution: Leipzig Corpora Collection, Universität Leipzig). The hunspell dictionaries
only decide which forms exist; no text of them is copied into a list. For the Interslavic
list, **no ownership of, or license over, the underlying lexical data is claimed**; it is
included solely to support this free, non-commercial tool for the Interslavic language.
Individual word spellings and frequency counts are facts, not copyrightable expression.

If you are a rights-holder of any source and have a concern, please open an issue
at https://github.com/radoslove/keyboard-interslavic.
