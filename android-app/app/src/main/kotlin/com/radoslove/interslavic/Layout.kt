package com.radoslove.interslavic

import android.content.Context

/**
 * The canonical character table — the same one as `docs/ms-latin-table.md`,
 * `ios/Keyboard/Layout.swift`, `build_keyman.py` and the Android layout XML.
 * Standard orthography only (HOUSE_STYLE §1): the extended alphabet
 * (ų ė ę ȯ å ŕ ť ď ľ đ …) is deliberately absent from the Interslavic letters.
 *
 * A phone has no AltGr, so the letters live on LONGPRESS of their base key
 * — hold `c` to get `č`, the same mnemonic as AltGr+C on desktop. The three
 * digraphs sit on longpress of `d` / `l` / `n`, matching `android/isv_latin.xml`.
 *
 * The hold popup, the punctuation holds and the `123` / `#+=` pages are ported
 * from iOS (7801f4b, 559a71f) so both phones offer the same keys in the same
 * places. If that table ever changes, this file is one more place that changes
 * with it - see docs/PLATFORM_PARITY.md.
 */
object Layout {

    /** Interslavic: base letter -> the letters/digraphs reached by holding it. */
    private val isvOwn: Map<Char, List<String>> = mapOf(
        'c' to listOf("č"),
        's' to listOf("š"),
        'z' to listOf("ž"),
        'e' to listOf("ě"),
        'd' to listOf("dž"),
        'l' to listOf("lj"),
        'n' to listOf("nj"),
    )

    /** Polish keyboard: its own letters come first in the popup. */
    private val plOwn: Map<Char, List<String>> = mapOf(
        'a' to listOf("ą"), 'c' to listOf("ć"), 'e' to listOf("ę"), 'l' to listOf("ł"),
        'n' to listOf("ń"), 'o' to listOf("ó"), 's' to listOf("ś"), 'z' to listOf("ż", "ź"),
    )

    /**
     * Letters of OTHER languages, after the keyboard's own in the same popup
     * (`mañana` in a letter used to mean switching keyboards). Polish
     * first, then other Slavic, then the rest. For writing other languages only -
     * the Interslavic wordlist stays standard orthography.
     */
    private val foreign: Map<Char, List<String>> = mapOf(
        'a' to listOf("ą", "á", "ä", "à", "â", "ã", "å", "æ"),
        'c' to listOf("ć", "ç"),
        'd' to listOf("ď", "đ"),
        'e' to listOf("ę", "é", "è", "ê", "ë", "ė"),
        'i' to listOf("í", "ì", "î", "ï"),
        'l' to listOf("ł", "ľ", "ĺ"),
        'n' to listOf("ń", "ň", "ñ"),
        'o' to listOf("ó", "ô", "ö", "ò", "õ", "ø", "ő"),
        'r' to listOf("ř", "ŕ"),
        's' to listOf("ś", "ß"),
        't' to listOf("ť"),
        'u' to listOf("ú", "ů", "ü", "ù", "û", "ű"),
        'y' to listOf("ý", "ÿ"),
        'z' to listOf("ż", "ź"),
    )

    /** Norwegian: æ ø å have keys of their own, where every Norwegian keyboard
     *  has them (as in Interscandinavian); held, they give the Swedish
     *  and Danish neighbours. Accents for loanwords sit on the base letters. */
    private val nbOwn: Map<Char, List<String>> = mapOf(
        'e' to listOf("é", "è", "ê"), 'o' to listOf("ó", "ò", "ô"), 'a' to listOf("à"),
        'æ' to listOf("ä"), 'ø' to listOf("ö"), 'å' to listOf("ä", "ö"),
    )

    /** Swedish: `å ä ö` have keys of their own; held, the analogous letters of
     *  the Norwegian and Danish neighbours (`æ` on ä, `ø` on ö - owner rule
     *  261201: a new sign under its analogous letter). Accents for loanwords
     *  on the base letters, as in Norwegian (`idé`, `armé`, `müsli`). Danish
     *  uses [nbOwn]: the same letters, only `æ ø` swap places on the keys. */
    private val svOwn: Map<Char, List<String>> = mapOf(
        'e' to listOf("é", "è", "ê"), 'o' to listOf("ó", "ò", "ô"), 'a' to listOf("à"),
        'u' to listOf("ü"), 'ä' to listOf("æ"), 'ö' to listOf("ø"),
    )

    /**
     * Czech keyboard: the háček and length marks live on LONGPRESS of their base
     * letter, exactly like the Interslavic ones - a Czech national keyboard puts
     * them on the number row, but a phone has no room for a sixth row and the
     * habit `c` held -> `č` is then the same in both languages.
     *
     * Rows follow [KeyRows]: QWERTZ by default, as on every Czech keyboard
     * (reversing the earlier one-layout rule).
     *
     * Two keys carry two letters, and the ORDER is measured, not guessed - on
     * `main_cs.combined`, weighted by word frequency: ě (265 564) before é
     * (146 362), ů (73 974) before ú (21 897). `e` -> `ě` first also matches
     * the Interslavic popup, so the muscle memory carries across 🌐.
     */
    private val csOwn: Map<Char, List<String>> = mapOf(
        'a' to listOf("á"), 'c' to listOf("č"), 'd' to listOf("ď"),
        'e' to listOf("ě", "é"), 'i' to listOf("í"), 'n' to listOf("ň"),
        'o' to listOf("ó"), 'r' to listOf("ř"), 's' to listOf("š"),
        't' to listOf("ť"), 'u' to listOf("ů", "ú"), 'y' to listOf("ý"),
        'z' to listOf("ž"),
    )

    /**
     * Slovak keyboard: like Czech, every mark on LONGPRESS of its base letter.
     * Where a key carries two, the order is measured on `main_sk.combined`,
     * weighted by word frequency: á (419 386) before ä (16 380), ľ (78 351)
     * before ĺ (1 397), ô (25 172) before ó (20 768).
     */
    private val skOwn: Map<Char, List<String>> = mapOf(
        'a' to listOf("á", "ä"), 'c' to listOf("č"), 'd' to listOf("ď"),
        'e' to listOf("é"), 'i' to listOf("í"), 'l' to listOf("ľ", "ĺ"),
        'n' to listOf("ň"), 'o' to listOf("ô", "ó"), 'r' to listOf("ŕ"),
        's' to listOf("š"), 't' to listOf("ť"), 'u' to listOf("ú"),
        'y' to listOf("ý"), 'z' to listOf("ž"),
    )

    /** Slovenian keyboard: only č š ž are its own, each on its base letter. */
    private val slOwn: Map<Char, List<String>> = mapOf(
        'c' to listOf("č"), 's' to listOf("š"), 'z' to listOf("ž"),
    )

    /** Croatian and Serbian (Latin): č ć đ š ž; dž lj nj are two letters each.
     *  On `c` the order is measured on the two wordlists, weighted by word
     *  frequency: č (hr 207 263, sr 194 345) before ć (84 218, 107 492). */
    private val hrSrOwn: Map<Char, List<String>> = mapOf(
        'c' to listOf("č", "ć"), 'd' to listOf("đ"), 's' to listOf("š"), 'z' to listOf("ž"),
    )

    /** Polish keyboard: the Interslavic letters wait at the end of the popup. */
    private val isvOnPl: Map<Char, List<String>> = mapOf(
        'c' to listOf("č"), 's' to listOf("š"), 'z' to listOf("ž"), 'e' to listOf("ě"),
    )

    /** Polish in Glagolitic, held (layout v04 + iOS 0.6.30):
     *  the jotted family under q, j and i; ę ię ą ią also under the keys that
     *  contain them; v = the hard yer Ⱏ (l + Ⱏ = ł, otherwise a bare Ⱏ).
     *  Markers, read by `Script`: ď = ⰴⱐ, ḍ = a d that never joins a z,
     *  ō = otu Ⱉ. */
    private val polishGlagHolds: Map<Char, List<String>> = mapOf(
        // q: jo ⱖ first instead of ja, which is the key itself (owner 261124, iOS 151c9e6)
        'q' to listOf("ǒ", "ju", "ję", "ją"), 'j' to listOf("ja", "ju", "ję", "ją"),
        'i' to listOf("ia", "iu", "ię", "ią"), 'w' to listOf("ę", "ię", "ą", "ią"),
        'v' to listOf(Script.HARD_YER_MARK),
        'a' to listOf("ą", "ią", "ia"), 'e' to listOf("ę", "ię"),
        // d: dzelo first (261124, as in Interslavic Glagolitic)
        'c' to listOf("ć", "cz"), 'd' to listOf("ẑ", "dź", "ď", "dż", "ḍ"),
        'h' to listOf("ch"), 'l' to listOf("ł"), 'n' to listOf("ń"),
        'o' to listOf("ó", "ō"), 'r' to listOf("rz"), 's' to listOf("ś", "sz", "szcz"),
        'z' to listOf("ż", "ź"),
    )

    /** Held on `.`: punctuation our MS texts actually use. */
    val periodHold = listOf("…", "!", "„", "”", "\"", "'")

    /** Held on `.` of the LETTER layer: `,` first and over the key, then `!`,
     *  `-`, `'`, `"`, and `:` `;` last - plus `?` back in second place, next to
     *  the comma (once the comma sat over the key): the two marks reached for
     *  most are then the two nearest the thumb.
     *
     *  SEVEN marks, not eleven - and that is a measurement, not taste. The
     *  strip draws one cell per mark, at least 38dp, so eleven asked for 418dp
     *  on a row 339dp wide (1080px at density 510): the strip was clamped to
     *  the edge and the first TWO cells, `,` and `:`, ended up off the screen -
     *  which is why the comma was not where it belonged and `?` sat over the
     *  key instead.  Seven cells take 266dp and fit.
     *
     *  Nothing went out of reach, only off the letters: `?` is in the third row
     *  of the `123` page, `…` `„` `”` are held on the `.` there (`numericHold`
     *  keeps `periodHold`), `–` on its `-`. */
    val periodLetterHold = listOf(",", "?", "!", "-", "'", "\"", ":", ";")

    /** Spanish opens questions and exclamations with `¿` `¡`: they go right
     *  after their closing pair, by importance, and the two least used of the
     *  common list (`:` `;`) make room - eight cells, as everywhere. */
    private val periodLetterHoldEs = listOf(",", "?", "¿", "!", "¡", "-", "'", "\"")

    fun periodHold(lang: String): List<String> =
        if (lang == Lang.ES) periodLetterHoldEs else periodLetterHold

    /** Held on `,`: the rest of the sentence punctuation. The comma key is
     *  back beside shift (iOS `commaAccents`, owner 261202). */
    val commaHold = listOf(":", ";", "-", "–", "(", ")")


    /** Held on keys of the numeric pages; the page keeps only the frequent ones. */
    val numericHold: Map<Char, List<String>> = mapOf(
        '-' to listOf("–", "—", "_", "+", "="),
        '&' to listOf("%", "#", "*"),
        '€' to listOf("$", "£"),
        '"' to listOf("„", "”", "«", "»"),
        '(' to listOf("[", "{", "<"),
        ')' to listOf("]", "}", ">"),
        '/' to listOf("\\", "|"),
        '.' to periodHold,
        // ¿ ¡ used to wait behind the letter-layer `?`, which is gone.
        '?' to listOf("¿"),
        '!' to listOf("¡"),
        // `#+=` page, logic and sets (owner 261129, "for the logic exam"):
        // each symbol holds its stronger or bigger relative - the quantifier
        // that generalises it, its set-theory twin, the double arrow.
        '¬' to listOf("⊥", "⊤"),
        '∧' to listOf("∀", "∩"),
        '∨' to listOf("∃", "⊕", "∪"),
        '→' to listOf("⇒", "⊢", "⊨"),
        '↔' to listOf("⇔", "≡"),
        '=' to listOf("≠", "≈", "≡"),
        '<' to listOf("≤", "∈", "⊂", "⊆"),
        '>' to listOf("≥", "∋", "⊃", "⊇"),
        '$' to listOf("€", "¢"),
    )

    private val latinRows: List<String> = listOf(
        "qwertyuiop",
        "asdfghjkl",
        "zxcvbnm",
    )

    private val nbRows: List<String> = listOf(
        "qwertyuiopå",
        "asdfghjkløæ",
        "zxcvbnm",
    )

    /** Danish national layout: `å` ends the top row as in Norwegian, but the
     *  middle row ends `æ ø` (Norwegian: `ø æ`). */
    private val daRows: List<String> = listOf(
        "qwertyuiopå",
        "asdfghjklæø",
        "zxcvbnm",
    )

    /** Swedish national layout: `å` ends the top row, `ö ä` the middle row. */
    private val svRows: List<String> = listOf(
        "qwertyuiopå",
        "asdfghjklöä",
        "zxcvbnm",
    )

    /** German: `ü ö ä` are keys of their own, where every
     *  German keyboard has them, rows of 11 like Norwegian. QWERTZ is the
     *  default ([KeyRows.QWERTZ_BY_DEFAULT]); QWERTY swaps `y` and `z` only. */
    /** Spanish: `ñ` is a key, at the end of the middle row (Spanish layout). */
    private val esRows: List<String> = listOf(
        "qwertyuiop",
        "asdfghjklñ",
        "zxcvbnm",
    )

    /** French AZERTY, as on French phone keyboards: `q` and `m` in the middle
     *  row (10 keys), `w x c v b n` below, shift and backspace 2.0 wide each
     *  ([row3Side]) so every row still spans ten key widths. */
    private val frAzertyRows: List<String> = listOf(
        "azertyuiop",
        "qsdfghjklm",
        "wxcvbn",
    )

    /** Width of shift and of backspace in the third letter row. */
    fun row3Side(lang: String, national: Boolean): Float =
        when {
            // Thai: shift and backspace one key each on the 10-key row (1 + 10 + 1 = 12).
            lang == Lang.TH -> 1f
            lang == Lang.FR && national -> 2f
            // ЙЦУКЕН: 1 + 9 + 1 = 11, the width of the rows above.
            national && jcukenOffered(lang) -> 1f
            else -> 1.5f
        }

    private val deQwertzRows: List<String> = listOf(
        "qwertzuiopü",
        "asdfghjklöä",
        "yxcvbnm",
    )
    private val deQwertyRows: List<String> = listOf(
        "qwertyuiopü",
        "asdfghjklöä",
        "zxcvbnm",
    )

    /** Italian: the accented vowels held on their vowel, ordered by how often
     *  they are written (subtitle counts: è 2.6 M, à 1.1 M, ì 1.0 M, ò 0.6 M,
     *  ù 0.5 M, é 0.5 M - `perché`), so the upward flick on `e` gives `è`. */
    /** Spanish: the acute vowels held on their vowel, `ü` (pingüino) after
     *  `ú`. `ñ` is a key, not a hold. */
    private val esOwn: Map<Char, List<String>> = mapOf(
        'a' to listOf("á"), 'e' to listOf("é"), 'i' to listOf("í"),
        'o' to listOf("ó"), 'u' to listOf("ú", "ü"),
    )

    /** French: every mark held on its base letter, the most written first
     *  (é before è ê ë; à before â; ç alone on c; œ æ on o and a). */
    private val frOwn: Map<Char, List<String>> = mapOf(
        'e' to listOf("é", "è", "ê", "ë"), 'a' to listOf("à", "â", "æ"),
        'c' to listOf("ç"), 'u' to listOf("ù", "û", "ü"), 'i' to listOf("î", "ï"),
        'o' to listOf("ô", "œ"), 'y' to listOf("ÿ"),
    )

    /** Dutch: the marks held on their base letter, ordered by the weight of
     *  the forms that carry them in the wordlist (ë 14 173, ï 6 115,
     *  é 5 184, è 1 446, ö 975, ü 723, ó 583, á 389, ç 283). */
    private val nlOwn: Map<Char, List<String>> = mapOf(
        'e' to listOf("ë", "é", "è", "ê"), 'i' to listOf("ï", "í", "î"),
        'o' to listOf("ö", "ó", "ô"), 'u' to listOf("ü", "ú", "û"),
        'a' to listOf("á", "à"), 'c' to listOf("ç"),
    )

    /** Romanian: the marks on their base letter, by the weight of the forms
     *  that carry them (ă 505 028 before â 85 826 on a). */
    private val roOwn: Map<Char, List<String>> = mapOf(
        'a' to listOf("ă", "â"), 'i' to listOf("î"),
        's' to listOf("ș"), 't' to listOf("ț"),
    )

    private val itOwn: Map<Char, List<String>> = mapOf(
        'a' to listOf("à"), 'e' to listOf("è", "é"), 'i' to listOf("ì"),
        'o' to listOf("ò"), 'u' to listOf("ù"),
    )

    /** German: `ß` held on `s`; `ü ö ä` need no hold. */
    private val deOwn: Map<Char, List<String>> = mapOf(
        's' to listOf("ß"),
    )

    /** No script but Latin has a letter on `q w x`, and a foreign word inside a
     *  Cyrillic sentence is written WHOLE in Latin (`Linux`, `WhatsApp`), never
     *  as three Latin letters inside a Cyrillic word - so the way to it is the
     *  script key, not a stray key, and the same rule `variants` applies to the
     *  other foreign letters (`ñ ø ł ą` are hidden there) applies here too.
     *
     *  **Both non-Latin scripts keep the first two positions and put the `lj` and
     *  `nj` keys there** - in Cyrillic `љ` and `њ`, exactly where the Serbian and
     *  Macedonian standards have them, and in Glagolitic `ⰾⱐ` and `ⱀⱐ` (first
     *  for Cyrillic - better to have them in plain sight, and it is practised
     *  elsewhere - then by analogy for Glagolitic). Glagolitic has no single SIGN for either pair, but a two-sign
     *  key is nothing new on this keyboard: `y` has stood there as `ⱐⰹ` all along,
     *  and the key is a shortcut to the digraph, not a claim that it is a letter.
     *
     *  The key stays the character `q` inside; what it writes is `Layout.keyText`,
     *  and the glide decoder reads a route over it as the PAIR `lj`
     *  (`Dictionary.foldWord`, which also keeps the route over `l`+`j`).
     *  `x` gets nothing in either script, because `dž` is settled as two letters
     *  (`дж`, not `џ`), so that one key goes. */
    private val nonLatinRows: List<String> = listOf(
        "qwertyuiop",
        "asdfghjkl",
        "zcvbnm",
    )

    /** Serbian Cyrillic (JUS I.K1.003). The national layout IS the Latin QWERTZ
     *  one with `љ` and `њ` on `q` and `w` - the keys this keyboard already drew
     *  for Interslavic - so the thumb that knows the Serbian Latin keyboard
     *  knows this one. One position goes - Serbian has no letter on `y` - while
     *  `x` keeps the place the standard gives `џ`, which is a letter of its own
     *  and was hard to find as the second hold on `d`. It works like `љ` and
     *  `њ`: the key writes the PAIR `dž`, and the route over `d` + `ž` keeps
     *  working, so a glide has two ways through it.
     *  `з` sits where QWERTZ puts `z`, in the top row, so `ж` is held there, and
     *  the remaining marks `ђ ћ ч ш` are holds on their base letter, as every
     *  mark in this keyboard is. */
    private val srCyrillicRows: List<String> = listOf(
        "qwertzuiop",
        "asdfghjkl",
        "xcvbnm",
    )

    /** Macedonian letters on their keys. The same grid as Serbian Cyrillic -
     *  `љ` `њ` on `q` `w`, `џ` on `x`, no `y` - because the alphabets differ
     *  only in `ђ ћ` against `ѓ ќ ѕ`, and those are held on `g`, `k` and `z`.
     *  Unlike Serbian these keys carry ONE character each, not a digraph: the
     *  wordlist is already written with `ǉ ǌ ǆ` (see Script.CYRILLIC_MK). */
    private val mkCyrillicRows: List<String> = srCyrillicRows

    /** Macedonian's own letters, held on the key they fold to. */
    private val mkOwn: Map<Char, List<String>> = mapOf(
        'g' to listOf("\u01f5"), 'k' to listOf("\u1e31"),
        'z' to listOf("\u017e", "\u1e91"), 'c' to listOf("\u010d"), 's' to listOf("\u0161"),
    )

    /** Russian, phonetic: the letters on their Latin keys need all 26 of them,
     *  so the grid is the Latin QWERTY one; the held letters, in order of
     *  frequency in the wordlist. */
    private val ruOwn: Map<Char, List<String>> = mapOf(
        'e' to listOf("\u00eb", "\u00ea"), 'w' to listOf("\u0175"), 'z' to listOf("\u017e"),
        'b' to listOf("\u1e03", "\u1e05"), 'u' to listOf("\u00fc"),
    )

    /** Ukrainian homophonic (xkeyboard-config `ua(homophonic)`;
     *  iOS 0.6.5): the letters the phone lacks are held on their
     *  Latin match - \u0447 c, \u0436 z, \u044e u, \u0449 w, \u0454 e, \u0457 i, \u044c b. The apostrophe
     *  (`\u043f'\u044f\u0442\u044c`) has no key: the glide skips it, a tap takes it from the
     *  strip under `.`. */
    private val ukOwn: Map<Char, List<String>> = mapOf(
        'c' to listOf("\u010d"), 'z' to listOf("\u017e"), 'u' to listOf("\u00fc"), 'w' to listOf("\u0175"),
        'e' to listOf("\u00ea"), 'i' to listOf("\u00ef"), 'b' to listOf("\u1e03"),
    )

    /** Bulgarian traditional phonetic \u042f\u0412\u0415\u0420\u0422\u042a (xkeyboard-config `bg(phonetic)`,
     *  iOS 0.6.6): held on their Latin match, \u0448 before \u0449
     *  (frequency in the list). */
    private val bgOwn: Map<Char, List<String>> = mapOf(
        's' to listOf("\u0161", "\u015d"), 'c' to listOf("\u010d"), 'u' to listOf("\u00fc"), 'i' to listOf("\u00ec"),
    )

    /** Belarusian `by(phonetic)`: held on their Latin
     *  match, ordered by share of running words in the Leipzig corpora -
     *  ў (13.9 %) before ю (3.5 %) on u, э (7.2 %) before ё (2.2 %) on e. */
    private val beOwn: Map<Char, List<String>> = mapOf(
        's' to listOf("š"), 'c' to listOf("č"), 'u' to listOf("ŭ", "ü"), 'e' to listOf("ê", "ë"),
    )

    /** Proto-Slavic in the Wiktionary notation (iOS 0.6.5): `\u044a` `\u044c` have keys of
     *  their own (`q` `f`), the rest is held, ordered by frequency in the list:
     *  \u011b before \u0119, \u0161 before \u015b. */
    private val slaOwn: Map<Char, List<String>> = mapOf(
        'e' to listOf("\u011b", "\u0119"), 'o' to listOf("\u01eb"), 'c' to listOf("\u010d"), 's' to listOf("\u0161", "\u015b"),
        'z' to listOf("\u017e"), 'l' to listOf("\u013e"), 'n' to listOf("\u0148"), 'r' to listOf("\u0159"),
        't' to listOf("\u0165"), 'd' to listOf("\u010f"),
    )

    /** [latinRows] with `y` and `z` swapped, as on the Czech, Slovak, Slovenian,
     *  Croatian and Serbian keyboards. Only two keys move, so the grid - and with
     *  it everything the decoder measures in key widths - stays the same. */
    private val qwertzRows: List<String> = listOf(
        "qwertzuiop",
        "asdfghjkl",
        "yxcvbnm",
    )

    /**
     * ЙЦУКЕН, the national grid (owner 261201), a second layout next to the
     * phonetic one for Russian, Ukrainian and Belarusian. Rows from
     * xkeyboard-config `symbols/ru`, `ua`, `by` (basic blocks), 11 / 11 / 9:
     * the 12th column a phone has no room for goes under the hold of its
     * analogous letter (owner: "pod analogicznymi literami") - Russian ъ under
     * ь, Ukrainian ї under і, Belarusian ' under ь; ё under е and Ukrainian ґ
     * under г as on every national keyboard. Written in Cyrillic and turned
     * into the keyboard's internal Latin through the language's own table, so
     * the wordlist, the decoder and [keyText] see the same letters as in the
     * phonetic grid - only the key positions differ.
     */
    private val JCUKEN_CYR: Map<String, List<String>> = mapOf(
        Lang.RU to listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю"),
        Lang.UK to listOf("йцукенгшщзх", "фівапролджє", "ячсмитьбю"),
        Lang.BE to listOf("йцукенгшўзх", "фывапролджэ", "ячсмітьбю"),
    )
    /** Held letters of the national grid, in Cyrillic: key letter -> holds. */
    private val JCUKEN_HOLDS_CYR: Map<String, Map<String, List<String>>> = mapOf(
        Lang.RU to mapOf("е" to listOf("ё"), "ь" to listOf("ъ")),
        Lang.UK to mapOf("і" to listOf("ї"), "г" to listOf("ґ"), "ь" to listOf("'")),
        Lang.BE to mapOf("е" to listOf("ё"), "ь" to listOf("'")),
    )

    fun jcukenOffered(lang: String) = lang in JCUKEN_CYR

    /**
     * Thai Kedmanee (TIS 820-2538) as in the CLDR table of the Windows layout,
     * copied sign for sign from iOS `Layout.thaiBase` / `thaiUpper` (261203):
     * four rows of 12 / 12 / 11 / 10, and a second layer under shift - Thai has
     * no capitals. Every sign is one UTF-16 unit, so one Char per key. The
     * obsolete ฃ ฅ have no key yet.
     */
    val THAI_ROWS: List<String> = listOf("ๅ/-ภถุึคตจขช", "ๆไำพะัีรนยบล", "ฟหกดเ้่าสวง", "ผปแอิืทมใฝ")
    private val THAI_UPPER: List<String> = listOf("+๑๒๓๔ู฿๕๖๗๘๙", "๐\"ฎฑธํ๊ณฯญฐ,", "ฤฆฏโฌ็๋ษศซ.", "()ฉฮฺ์?ฒฬฦ")
    private val thaiShift: Map<Char, Char> =
        THAI_ROWS.joinToString("").zip(THAI_UPPER.joinToString("")).toMap()
    /** A sign of the shift layer, folded onto the key it sits on (the glide). */
    val thaiFold: Map<Char, Char> = thaiShift.entries.associate { (b, u) -> u to b }
    /** What a Thai key carries: under shift its second sign. */
    fun thaiKey(ch: Char, shifted: Boolean): Char = if (shifted) thaiShift[ch] ?: ch else ch
    /** Capitals, and with them the capital at the start of a sentence (iOS `hasCase`). */
    fun hasCase(lang: String) = lang != Lang.TH
    /** A space between words; Thai has none (iOS `spacedWords`). */
    fun spacedWords(lang: String) = lang != Lang.TH

    private fun internal(cyr: String, lang: String) =
        if (cyr == "'") cyr else Script.back(cyr, Script.Mode.CYRILLIC, lang)

    private val jcukenRowsCache = HashMap<String, List<String>>()
    fun jcukenRows(lang: String): List<String> = synchronized(jcukenRowsCache) {
        jcukenRowsCache.getOrPut(lang) { JCUKEN_CYR.getValue(lang).map { internal(it, lang) } }
    }

    /** Internal key -> its holds in the national grid. */
    fun jcukenHolds(lang: String): Map<Char, List<String>> =
        JCUKEN_HOLDS_CYR[lang].orEmpty().entries.associate { (k, v) ->
            internal(k, lang).single() to v.map { internal(it, lang) }
        }

    /** What the decoder needs for the national grid: its keys, and each held
     *  letter folded onto the key it is held on. */
    fun jcukenKeys(lang: String): Set<Char> = jcukenRows(lang).joinToString("").toSet()
    fun jcukenFold(lang: String): Map<Char, Char> = buildMap {
        for ((k, hs) in jcukenHolds(lang)) for (h in hs) if (h.length == 1 && h != "'") put(h[0], k)
    }

    fun letterRows(
        lang: String,
        script: Script.Mode = Script.Mode.LATIN,
        qwertz: Boolean = false,
    ): List<String> = when {
        lang == Lang.TH -> THAI_ROWS
        qwertz && jcukenOffered(lang) -> jcukenRows(lang)
        lang == Lang.DE -> if (qwertz) deQwertzRows else deQwertyRows
        lang == Lang.ES -> esRows
        lang == Lang.FR -> if (qwertz) frAzertyRows else latinRows
        lang == Lang.NB || lang == Lang.ISC -> nbRows
        lang == Lang.DA -> daRows
        lang == Lang.SV -> svRows
        script != Script.Mode.LATIN && lang == Lang.SR -> srCyrillicRows
        lang == Lang.MK -> mkCyrillicRows
        // Russian, Ukrainian, Bulgarian: their letters take all 26 Latin keys;
        // Proto-Slavic: `ъ` on `q`, `ь` on `f`, every other key its letter.
        lang == Lang.RU || lang == Lang.UK || lang == Lang.BG || lang == Lang.SLA ||
            lang == Lang.BE -> latinRows
        // Polish in Glagolitic keeps the Polish Latin grid: every key writes its
        // own letter and the script turns whole words (cz, rz, sia) into
        // Glagolitic. ⚠ Only for the NON-Latin script - iOS 0.6.12 crashed at
        // start when this branch did not say so and called itself.
        lang == Lang.PL && script != Script.Mode.LATIN -> if (qwertz) qwertzRows else latinRows
        // Czech in Glagolitic: its own Latin grid, the letters turn on the way out.
        (lang == Lang.CS || lang == Lang.SK || lang == Lang.SL || lang == Lang.HR || lang == Lang.BS) &&
            script != Script.Mode.LATIN -> if (qwertz) qwertzRows else latinRows
        // Interslavic Glagolitic, layout 261124 (owner, iOS 0593919): the Polish grid with x.
        lang == Lang.ISV && script == Script.Mode.GLAGOLITIC -> latinRows
        script != Script.Mode.LATIN -> nonLatinRows
        qwertz -> qwertzRows
        else -> latinRows
    }

    /** What a letter key WRITES, in Latin - normally its own character, but in
     *  Cyrillic and Glagolitic `q` and `w` carry the digraphs behind `љ`/`њ` and
     *  `ⰾⱐ`/`ⱀⱐ`. The keyboard stays Latin inside, so everything downstream
     *  (dictionary, glide, ranking, the `Script` converter) still sees `lj` and
     *  `nj`; the converter then writes them in the script in force, with its own
     *  context rules. */
    fun keyText(ch: Char, script: Script.Mode, lang: String = Lang.ISV): String = when {
        script == Script.Mode.LATIN -> ch.toString()
        // Russian, phonetic: every key writes its own letter (я on q, ш on w);
        // the Interslavic `lj`/`nj` keys are not part of this layout.
        // Ukrainian, Bulgarian and Proto-Slavic likewise.
        // Proto-Slavic in Glagolitic: the free w key writes ja Ⱑ (owner 261201).
        lang == Lang.SLA && script == Script.Mode.GLAGOLITIC && ch == 'w' -> "ja"
        // The other Latin Slavic languages in Glagolitic (owner 261201: no
        // Latin w, ja at hand): q w x carry what has no key. Croatian and
        // Bosnian as Serbian Cyrillic (lj nj dž), Czech and Slovak ja ju ch,
        // Slovenian ja ju dž. Typed j + a also writes Ⱑ.
        script == Script.Mode.GLAGOLITIC && ch in "qwx" &&
            (lang == Lang.HR || lang == Lang.BS) -> when (ch) { 'q' -> "lj"; 'w' -> "nj"; else -> "dž" }
        script == Script.Mode.GLAGOLITIC && ch in "qwx" &&
            (lang == Lang.CS || lang == Lang.SK || lang == Lang.SL) ->
            when (ch) { 'q' -> "ja"; 'w' -> "ju"; else -> if (lang == Lang.SL) "dž" else "ch" }
        lang == Lang.RU || lang == Lang.UK || lang == Lang.BG || lang == Lang.SLA ||
            lang == Lang.BE || lang == Lang.CS || lang == Lang.SK || lang == Lang.SL ||
            lang == Lang.HR || lang == Lang.BS -> ch.toString()
        // Polish Glagolitic, layout v04 (iOS 0.6.29): q = ja Ⱑ,
        // x = ch Ⱈ (as Keyman's Glagolitic (Phonetic)), v = the soft yer Ⱐ as the
        // Polish kreska (s + v = ś, z ź, c ć, n ń, dz dź, r rz, d ⰴⱐ; after any
        // other letter a bare Ⱐ) - inside the marker ʹ, `Script.softenPL`.
        // 261124: x = dzelo ⰷ like Interslavic Glagolitic (was ch Ⱈ; ch now joins from c + h).
        lang == Lang.PL -> when (ch) {
            'q' -> "ja"
            'x' -> "ẑ"
            'v' -> Script.SOFT_YER_MARK
            else -> ch.toString()
        }
        // Interslavic Glagolitic, layout 261124 (owner, iOS 0593919): as close to
        // Polish Glagolitic as it goes - q = ja, w = v, v = the soft yer like
        // Polish (l + v = lj, n + v = nj, else a bare Ⱐ; the keyboard turns it
        // into j after l and n), x = dzelo; lj nj under holds l n, ž under z.
        // Cyrillic keeps q = lj, w = nj.
        isvGlag(script, lang) -> when (ch) {
            'q' -> "ja"
            'w' -> "v"
            'v' -> Script.SOFT_YER_MARK
            'x' -> "ẑ"
            else -> ch.toString()
        }
        // Macedonian: one letter per key, no digraphs - the wordlist carries
        // `ǉ ǌ ǆ` as single characters. BEFORE the q/w digraph rule below:
        // standing after it, q and w wrote лј нј (owner on a55, 261201).
        lang == Lang.MK && ch == 'q' -> "ǉ"
        lang == Lang.MK && ch == 'w' -> "ǌ"
        lang == Lang.MK && ch == 'x' -> "ǆ"
        ch == 'q' -> "lj"
        ch == 'w' -> "nj"
        // Serbian only: `џ` is one letter there and has the `x` position in the
        // national layout. Interslavic writes the same sound `дж`, two letters,
        // and has no `x` key at all, so nothing changes for it.
        ch == 'x' && lang == Lang.SR -> "dž"
        else -> ch.toString()
    }

    /** `123` page - rows 1-2 as on the iOS system keyboard. Row 3 sits between
     *  `#+=` and backspace and runs from the rarest mark to the most used, so `?`
     *  and `!` are right next to backspace, nearest the thumb. */
    /** Third row: `,` sits at the right end, over the space bar's right
     *  half where the thumb already is after a held `.` (owner 261129:
     *  "przecinek blisko kciuka"); the other four moved one step left.
     *  261201 (owner): a comma at BOTH ends - the left one is where it stood
     *  before the move and the hand still went there. The `.` that stood at
     *  the left end left the row: the bottom row's `.` is enough. */
    val numericRows: List<String> = listOf(
        "1234567890",
        "-/:;()€&@\"",
        ".'!?,",
    )

    /** `#+=` page, second symbol page as on iOS. The third row used to
     *  repeat `. , ' ! ?` from the `123` page; since 261129 (owner: the most
     *  important logic symbols, for the exam) it carries negation, and, or,
     *  implication and equivalence, each holding its relatives (see
     *  [numericHold]). The second row's `€` repeated the `123` page too, so it
     *  became `$`, which before was only held on `€`. */
    val symbolRows: List<String> = listOf(
        "[]{}#%^*+=",
        "_\\|~<>\$£¥•",
        "¬∧∨→↔",
    )

    private fun own(lang: String): Map<Char, List<String>> = when (lang) {
        Lang.PL -> plOwn
        Lang.CS -> csOwn
        Lang.SK -> skOwn
        Lang.SL -> slOwn
        Lang.HR, Lang.SR, Lang.BS -> hrSrOwn
        Lang.MK -> mkOwn
        Lang.RU -> ruOwn
        Lang.UK -> ukOwn
        Lang.BG -> bgOwn
        Lang.SLA -> slaOwn
        Lang.BE -> beOwn
        Lang.NB, Lang.ISC, Lang.DA -> nbOwn
        Lang.SV -> svOwn
        Lang.DE -> deOwn
        Lang.IT -> itOwn
        Lang.ES -> esOwn
        Lang.FR -> frOwn
        Lang.NL -> nlOwn
        Lang.RO -> roOwn
        Lang.EN -> emptyMap()
        else -> isvOwn
    }

    /** The keyboard's OWN letters on [key], case applied; drives the upward flick. */
    fun longPress(key: Char, uppercase: Boolean, lang: String = Lang.MAIN): String? =
        own(lang)[key]?.firstOrNull()?.let { cased(it, uppercase) }

    /**
     * Everything the hold popup offers for a letter key, own letters first.
     * Foreign letters only in Latin: in Cyrillic or Glagolitic they would be
     * Latin letters in the middle of the other script.
     */
    fun variants(key: Char, uppercase: Boolean, lang: String, latin: Boolean,
                 titlo: Boolean = false, runes: Runes.Row? = null,
                 national: Boolean = false): List<String> {
        // Runes (261201): the row's own held runes first, then the letters -
        // but a letter that comes out as the key's own rune (é è ê on `e` are
        // all ᛖ) or as a rune already offered is the same sign twice: dropped.
        if (runes != null) {
            val base = variants(key, uppercase, lang, latin, titlo)
            val keyRune = Runes.encode(key.toString(), runes)
            return (Runes.holds(runes, key) + base)
                .distinctBy { Runes.encode(it.lowercase(), runes) }
                .filter { Runes.encode(it.lowercase(), runes) != keyRune }
        }
        // Polish Glagolitic: every letter Polish writes with more than one key
        // sits under the key it starts with (layout v04, iOS `glagHolds`).
        if (!latin && lang == Lang.PL) {
            return polishGlagHolds[key].orEmpty().map { cased(it, uppercase) } +
                titloItems(key, uppercase, lang, titlo)
        }
        // ЙЦУКЕН: its own holds - in the phonetic grid щ э ь sit under ш е б,
        // here they are keys (261201).
        val mine = if (national && jcukenOffered(lang)) jcukenHolds(lang)[key].orEmpty()
            else own(lang)[key].orEmpty()
        if (!latin && titlo && key.isLetter()) {
            // Interslavic Glagolitic 261124 (iOS 0593919): lj nj first under l n,
            // dzelo first under d, ḍ (a d that stays apart from a z) last.
            val glag = lang == Lang.ISV
            val extra = if (glag) isvGlagHolds[key].orEmpty() else emptyList()
            val tail = if (glag && key == 'd') listOf("ḍ") else emptyList()
            // distinct: on iOS lj/nj came twice (extra + own), one is enough.
            return (extra + mine + tail).distinct().map { cased(it, uppercase) } +
                titloItems(key, uppercase, lang, titlo)
        }
        if (!latin) return mine.map { cased(it, uppercase) }
        val extra = foreign[key].orEmpty() + if (lang == Lang.PL) isvOnPl[key].orEmpty() else emptyList()
        // No `ß` in Danish or Norwegian (owner 261211): it opened under a thumb
        // resting on `s` and was typed instead of the glide that followed.
        val noSharpS = lang == Lang.DA || lang == Lang.NB
        return (mine + extra.filter { it !in mine && !(noSharpS && it == "ß") })
            .distinct().map { cased(it, uppercase) }
    }

    /** Letters of the old Cyrillic orthographies (owner 261201): ѣ jat, ѫ big
     *  yus, ѳ fita, ѵ izhitsa, under the hold of the ANALOGOUS letter, and of
     *  two when the reading is ambiguous (owner: "pod analogicznymi literami,
     *  a w razie wątpliwości pod dwoma"): ѣ read e or ja, ѫ u (Russian) or the
     *  nasal o, ѳ f or th, ѵ i or v. Keyed by the key's CYRILLIC label, so it
     *  holds for every Cyrillic language whatever Latin key the letter sits on.
     *  Typed only: no wordlist knows them, a glide never produces them. */
    private val OLD_CYRILLIC = mapOf(
        "е" to "ѣ", "я" to "ѣ", "у" to "ѫ", "о" to "ѫ",
        "ф" to "ѳ", "т" to "ѳ", "и" to "ѵ", "і" to "ѵ", "в" to "ѵ",
        // In Latin too (owner 261201: "w łacince też, zamiast żeby były puste,
        // zgodnie z koncepcją" - more ways to a sign), for the languages that
        // also write Cyrillic (isv, sr): the same letters under the Latin keys.
        "e" to "ѣ", "u" to "ѫ", "o" to "ѫ", "f" to "ѳ", "t" to "ѳ", "i" to "ѵ", "v" to "ѵ",
    )

    /** The old letters held on the key labelled [label] (its Cyrillic letter). */
    fun oldCyrillic(label: String, uppercase: Boolean): List<String> =
        OLD_CYRILLIC[label.lowercase()]?.let { listOf(if (uppercase) it.uppercase() else it) } ?: emptyList()

    /** Interslavic in Glagolitic: layout 261124 (q ja, w v, v soft yer, x dzelo). */
    fun isvGlag(script: Script.Mode, lang: String) = lang == Lang.ISV && script == Script.Mode.GLAGOLITIC

    /** Interslavic Glagolitic holds that come BEFORE the letter's own (iOS `isvGlagHolds`). */
    private val isvGlagHolds: Map<Char, List<String>> = mapOf(
        'n' to listOf("nj"), 'l' to listOf("lj"), 'd' to listOf("ẑ"),
        'q' to listOf("jo", "ju", "ȧ"),
        'v' to listOf(Script.HARD_YER_MARK),
    )

    /** The three titlo items of a letter key in Glagolitic ([Titlo]): the key's
     *  own letter with each mark. None on a key that writes no Glagolitic
     *  letter or writes a yer marker (v). */
    private fun titloItems(key: Char, uppercase: Boolean, lang: String, titlo: Boolean): List<String> {
        if (!titlo) return emptyList()
        val base = cased(keyText(key.lowercaseChar(), Script.Mode.GLAGOLITIC, lang), uppercase)
        if (base == Script.SOFT_YER_MARK || base == Script.HARD_YER_MARK) return emptyList()
        if (Script.convert(base, Script.Mode.GLAGOLITIC, lang) == base) return emptyList()
        return Titlo.MARKS.map { base + it }
    }

    /** `ß` has no one-letter capital; a digraph capitalises its first letter only (`Dž`). */
    private fun cased(s: String, uppercase: Boolean): String = when {
        !uppercase -> s
        s == "ß" -> s
        else -> s.replaceFirstChar { it.uppercaseChar() }
    }
}

/**
 * QWERTY or QWERTZ, chosen per language in the settings, so everyone can
 * type the way they are used to in their own language. The
 * default is the layout of that language's own keyboards - QWERTZ for Czech and
 * Slovak (later Slovenian, Croatian, Serbian), QWERTY for the rest. Languages
 * with their own row of letters (`nb`, `isc`) have no choice to make.
 */
object KeyRows {

    /** Languages whose national keyboard is QWERTZ. */
    val QWERTZ_BY_DEFAULT = setOf(Lang.CS, Lang.SK, Lang.SL, Lang.HR, Lang.SR, Lang.BS, Lang.DE, Lang.FR)

    /** The name of the NATIONAL layout the switch turns on: QWERTZ, or AZERTY
     *  for French. The stored flag stays "qwertz" - it means "national". */
    fun nationalName(lang: String) = when {
        lang == Lang.FR -> "AZERTY"
        Layout.jcukenOffered(lang) -> "ЙЦУКЕН"
        else -> "QWERTZ"
    }

    /** The phonetic grid's name where the other choice is ЙЦУКЕН. */
    /** ...named after its own first six keys: ЯШЕРТЫ (ru), ЯШЕРТИ (uk), ЯВЕРТЫ (be). */
    fun defaultName(lang: String) =
        if (Layout.jcukenOffered(lang)) Script.convert("qwerty", Script.Mode.CYRILLIC, lang).uppercase() else "QWERTY"

    /** Languages where the choice exists at all (ЙЦУКЕН: ru uk be, 261201). */
    fun offered(lang: String) =
        lang != Lang.NB && lang != Lang.ISC && lang != Lang.ES && lang != Lang.DA && lang != Lang.SV &&
            (lang !in Lang.SINGLE_LETTER_KEYS || Layout.jcukenOffered(lang))

    private const val PREFS = "isv_collector"
    private fun key(lang: String) = "qwertz_$lang"

    fun isQwertz(context: Context, lang: String): Boolean =
        offered(lang) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(key(lang), lang in QWERTZ_BY_DEFAULT)

    fun set(context: Context, lang: String, qwertz: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(key(lang), qwertz).apply()
    }
}
