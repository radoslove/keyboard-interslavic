package com.radoslove.interslavic

import android.content.Context

/**
 * The script the keyboard WRITES in: Latin (default), Cyrillic or Glagolitic.
 *
 * Everything inside the keyboard stays Latin - the dictionary, the glide decoder,
 * the usage ranking, the user's own words. Only three things cross this boundary:
 * key labels, the text committed to the editor, and the text read back from
 * before the cursor (turned back into Latin to look it up). The letters sit on
 * the same keys as in Latin (c -> ц, hold for ч), so a glide drawn for `ljubov`
 * is decoded exactly as before and written out as `љубов` or `ⰾⱓⰱⱁⰲ`.
 *
 * Standard orthography only (docs/ms-latin-table.md). Source: the community
 * transliterator medzuslovjansky/js-utils (MIT), packages/translit; details and
 * open questions in docs/script-tables.md.
 *   Cyrillic   = latn2cyrl `core` (shared by every converter there), standard
 *                letters: lj -> љ, nj -> њ, ě -> є, y -> ы, j -> ј; dž = д + ж
 *   Glagolitic = the ORIGINAL interslavic-dictionary.com converter ("v1", ported
 *                1:1 as latn2glag2), not the newer latn2glag: m -> ⱞ, y -> ⱐⰹ,
 *                ja/ju/jo -> ⱝ/ⱓ/ⱖ, j before another vowel -> ⰹ, a softening j
 *                after l/n with no vowel after it -> ⱐ (lj -> ⰾⱐ). v1 is what
 *                readers of the dictionary have seen; its one known artefact (a
 *                stray ⱏ inside `zsk`) is not reproduced.
 *
 * Letters with no counterpart (q, w, x) pass through unchanged.
 */
object Script {

    /** MORSE is chosen like the others but is never what [mode] returns: in
     *  Morse the keyboard works in the language's own first script and
     *  [Morse.Conn] turns the text into dots and dashes at the editor. */
    enum class Mode { LATIN, CYRILLIC, GLAGOLITIC, RUNES_E, RUNES_B, RUNES_A, RUNES_F, MORSE }

    /** The rune row of a choice, or null. Runes (Norwegian only, 261118) work
     *  like Morse: never what [mode] returns, [Runes.Conn] writes them. */
    fun runeRow(m: Mode): Runes.Row? = when (m) {
        Mode.RUNES_E -> Runes.Row.ELDER
        Mode.RUNES_B -> Runes.Row.YOUNG
        Mode.RUNES_A -> Runes.Row.MEDIEVAL
        Mode.RUNES_F -> Runes.Row.FUTHORC
        else -> null
    }

    /** The choice that writes rune row [r]. */
    fun runeMode(r: Runes.Row): Mode = when (r) {
        Runes.Row.ELDER -> Mode.RUNES_E
        Runes.Row.YOUNG -> Mode.RUNES_B
        Runes.Row.MEDIEVAL -> Mode.RUNES_A
        Runes.Row.FUTHORC -> Mode.RUNES_F
    }

    /** All rune rows, oldest first (owner 261127, futhorc 261129): elder
     *  futhark, younger futhark, medieval runes, Anglo-Saxon futhorc. Which of
     *  them a language types in is [Runes.rows]. */
    val RUNE_MODES = Runes.Row.values().map { runeMode(it) }

    /** The rune row the keyboard writes now, or null. */
    fun runes(context: Context): Runes.Row? = runeRow(chosen(context))

    private fun outsideOnly(m: Mode) = m == Mode.MORSE || runeRow(m) != null

    private const val PREFS = "isv_collector"
    private const val KEY = "script"

    /**
     * The scripts a language offers. Serbian is the second one to get this key
     * (2026-11-10): Serbs write the same language in both alphabets, the state
     * standard for the Cyrillic keyboard (JUS I.K1.003) IS the Latin QWERTZ
     * layout with `љ` and `њ` on `q` and `w` - which this keyboard already drew
     * for Interslavic - and the two alphabets map one to one, so no second
     * wordlist is needed. Two modes, not three: Serbian has no Glagolitic.
     */
    fun offered(lang: String): List<Mode> = when (lang) {
        Lang.ISV -> listOf(Mode.LATIN, Mode.CYRILLIC, Mode.GLAGOLITIC)
        // Glagolitic for every Slavic language written in Cyrillic (owner
        // 261201): an added alphabet, Cyrillic stays the default.
        Lang.SR -> listOf(Mode.LATIN, Mode.CYRILLIC, Mode.GLAGOLITIC)
        // Polish in Glagolitic: an add-on alphabet, Latin stays the default
        // (iOS 0.6.12).
        Lang.PL -> listOf(Mode.LATIN, Mode.GLAGOLITIC)
        // Czech in Glagolitic (owner 261201), built like Polish.
        Lang.CS, Lang.SK, Lang.SL, Lang.HR, Lang.BS -> listOf(Mode.LATIN, Mode.GLAGOLITIC)
        // Cyrillic ONLY: there is no Latin Macedonian to offer, so the script
        // key does not appear and the keyboard opens in Cyrillic. The wordlist
        // is already in the internal Latin (tools/build_mk_wordlist.py); the
        // alphabet the user sees is this one.
        Lang.MK -> listOf(Mode.CYRILLIC, Mode.GLAGOLITIC)
        Lang.RU, Lang.UK, Lang.BG, Lang.BE -> listOf(Mode.CYRILLIC, Mode.GLAGOLITIC)
        // Proto-Slavic is Latin, but `ъ` `ь` live on `q` `f` inside, so it goes
        // through the same one-mode table as Russian; no script key is shown.
        // Glagolitic as an added alphabet (owner 261201).
        Lang.SLA -> listOf(Mode.CYRILLIC, Mode.GLAGOLITIC)
        else -> listOf(Mode.LATIN)
    }

    /** What the script key and the panels offer: the alphabets, then Morse
     *  for every language that has a Morse table. */
    fun choices(lang: String): List<Mode> =
        offered(lang) +
            Runes.rows(lang).map { runeMode(it) } +
            (if (Morse.has(lang)) listOf(Mode.MORSE) else emptyList())

    /** Each language remembers its own script. Interslavic keeps the old key, so
     *  nobody's chosen alphabet is lost to this change. */
    private fun prefKey(lang: String) = if (lang == Lang.ISV) KEY else KEY + "_" + lang

    /** The chosen script of the language being typed; Latin for the languages
     *  that offer nothing else. */
    fun mode(context: Context): Mode = mode(context, Lang.current(context))

    fun mode(context: Context, lang: String): Mode {
        val c = chosen(context, lang)
        return if (outsideOnly(c)) offered(lang).first() else c
    }

    /** The choice itself, Morse included. */
    fun chosen(context: Context): Mode = chosen(context, Lang.current(context))

    fun chosen(context: Context, lang: String): Mode {
        val can = choices(lang)
        // One script = that script, which for Macedonian is Cyrillic, not Latin.
        if (can.size < 2) return can.first()
        val m = when (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(prefKey(lang), "latin")) {
            "cyrillic" -> Mode.CYRILLIC
            "glagolitic" -> Mode.GLAGOLITIC
            "morse" -> Mode.MORSE
            "runes_e" -> Mode.RUNES_E
            "runes_a" -> Mode.RUNES_A
            "runes_b" -> Mode.RUNES_B
            "runes_f" -> Mode.RUNES_F
            else -> Mode.LATIN
        }
        return if (m in can) m else can.first()
    }

    /** The keyboard writes Morse now. */
    fun morse(context: Context): Boolean = chosen(context) == Mode.MORSE

    /** How a letter (in the keyboard's Latin) is shown on a key or in a
     *  popup: in the script, and in Morse the letter over its code. */
    fun label(context: Context, latin: String): String {
        val shown = out(context, latin)
        runes(context)?.let { return Runes.encode(shown, it) }
        return if (morse(context)) Morse.keyLabel(shown, Lang.current(context)) else shown
    }

    fun setMode(context: Context, mode: Mode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(prefKey(Lang.current(context)), mode.name.lowercase()).apply()
    }

    /** [lang]'s script, set before switching to it (the app's write tab). */
    fun setMode(context: Context, lang: String, mode: Mode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(prefKey(lang), mode.name.lowercase()).apply()
    }

    /** The next script this language has, wrapping round; the script key next to 🌐. */
    fun next(context: Context): Mode {
        val can = choices(Lang.current(context))
        val m = can[(can.indexOf(chosen(context)) + 1) % can.size]
        setMode(context, m)
        return m
    }

    /** The label of the script key: the first three letters of the current alphabet,
     *  the same convention as `?123`/`ABC` and the ABC/АБВ switch on Serbian keyboards. */
    fun keyLabel(context: Context): String = name(chosen(context))

    /** ABC / АБВ / ⰀⰁⰂ / ·−− (Morse for "W", the shortest code that looks
     *  like Morse at a glance and is not one of the letters' own). */
    fun name(m: Mode): String = when (m) {
        Mode.LATIN -> "ABC"
        Mode.CYRILLIC -> "АБВ"
        Mode.GLAGOLITIC -> "ⰀⰁⰂ"
        Mode.RUNES_E -> Runes.label(Runes.Row.ELDER)
        Mode.RUNES_B -> Runes.label(Runes.Row.YOUNG)
        Mode.RUNES_A -> Runes.label(Runes.Row.MEDIEVAL)
        Mode.RUNES_F -> Runes.label(Runes.Row.FUTHORC)
        Mode.MORSE -> "·−"
    }

    // ---- Cyrillic: a flat table, two-letter keys tried first -------------------

    private val CYRILLIC = linkedMapOf(
        "lj" to "љ", "nj" to "њ",
        "a" to "а", "b" to "б", "c" to "ц", "č" to "ч", "d" to "д", "e" to "е", "ě" to "є",
        "f" to "ф", "g" to "г", "h" to "х", "i" to "и", "j" to "ј", "k" to "к", "l" to "л",
        "m" to "м", "n" to "н", "o" to "о", "p" to "п", "r" to "р", "s" to "с", "š" to "ш",
        "t" to "т", "u" to "у", "v" to "в", "y" to "ы", "z" to "з", "ž" to "ж",
    )

    /**
     * Serbian Cyrillic: the standard, fully reversible pairing of the two
     * Serbian alphabets. Its own table rather than the Interslavic one, because
     * the two disagree where it matters: Interslavic has `ě` and `y` (`є`, `ы`),
     * which Serbian does not, Serbian has `ć` and `đ` (`ћ`, `ђ`), which stand on
     * their own letters here, and `dž` is ONE letter (`џ`) in Serbian while
     * Interslavic writes it `дж`.
     *
     * ⚠ Open, and the same class of problem as the Interslavic `-nje`: a `d`
     * that ends a prefix before a `ž` is not `џ` (`nadživeti` is `надживети`,
     * not `наџивети`). Telling the two apart needs the morpheme boundary, not a
     * table, so the two-letter rule wins for now - as it does in every other
     * converter that works letter by letter.
     */
    private val CYRILLIC_SR = linkedMapOf(
        "lj" to "љ", "nj" to "њ", "dž" to "џ",
        "a" to "а", "b" to "б", "c" to "ц", "č" to "ч", "ć" to "ћ", "d" to "д", "đ" to "ђ",
        "e" to "е", "f" to "ф", "g" to "г", "h" to "х", "i" to "и", "j" to "ј", "k" to "к",
        "l" to "л", "m" to "м", "n" to "н", "o" to "о", "p" to "п", "r" to "р", "s" to "с",
        "š" to "ш", "t" to "т", "u" to "у", "v" to "в", "z" to "з", "ž" to "ж",
    )

    /**
     * Macedonian: the internal Latin of `tools/build_mk_wordlist.py` back into
     * Cyrillic. Every letter is ONE character on both sides, which is the whole
     * point - the usual transliteration writes `љ њ џ` as `lj nj dž`, and
     * Macedonian spells those sequences as two letters too (`илјада`
     * "thousand", `волја`, `инјекција`, `надживее`: 49 forms in the 50 000 of
     * the frequency list), so a pair-based table could not be turned back.
     * `ǉ ǌ ǆ` fold onto the `q w x` keys, where these letters sit in the
     * Cyrillic layouts of this family, and `ǵ ḱ ẑ` onto `g k z`, where they are
     * held.
     */
    private val CYRILLIC_MK = linkedMapOf(
        "a" to "\u0430", "b" to "\u0431", "v" to "\u0432", "g" to "\u0433",
        "d" to "\u0434", "\u01f5" to "\u0453", "e" to "\u0435", "\u017e" to "\u0436",
        "z" to "\u0437", "\u1e91" to "\u0455", "i" to "\u0438", "j" to "\u0458",
        "k" to "\u043a", "l" to "\u043b", "\u01c9" to "\u0459", "m" to "\u043c",
        "n" to "\u043d", "\u01cc" to "\u045a", "o" to "\u043e", "p" to "\u043f",
        "r" to "\u0440", "s" to "\u0441", "t" to "\u0442", "\u1e31" to "\u045c",
        "u" to "\u0443", "f" to "\u0444", "h" to "\u0445", "c" to "\u0446",
        "\u010d" to "\u0447", "\u01c6" to "\u045f", "\u0161" to "\u0448",
    )

    /**
     * Russian on the phonetic layout: the internal Latin of
     * `tools/build_cyrillic_wordlist.py` back into Cyrillic, one character on
     * each side. The letter of a key is the letter it writes (я on q, ш on w,
     * ы on y, ч on h, х on x, ц on c, й on j); the held ones carry a mark that
     * folds onto their key: ё ë and э ê on e, щ ŵ on w, ж ž on z, ь ḃ and ъ ḅ
     * on b, ю ü on u.
     */
    private val CYRILLIC_RU = linkedMapOf(
        "a" to "а", "b" to "б", "v" to "в", "g" to "г", "d" to "д", "e" to "е",
        "ë" to "ё", "ž" to "ж", "z" to "з", "i" to "и", "j" to "й", "k" to "к",
        "l" to "л", "m" to "м", "n" to "н", "o" to "о", "p" to "п", "r" to "р",
        "s" to "с", "t" to "т", "u" to "у", "f" to "ф", "x" to "х", "c" to "ц",
        "h" to "ч", "w" to "ш", "ŵ" to "щ", "ḅ" to "ъ", "y" to "ы", "ḃ" to "ь",
        "ê" to "э", "ü" to "ю", "q" to "я",
    )

    /** Ukrainian, homophonic (`tools/build_cyrillic_wordlist.py` UK_B; iOS
     *  `ukrainianPairs`): one character on each side; the apostrophe passes
     *  through as it is. */
    private val CYRILLIC_UK = linkedMapOf(
        "a" to "а", "b" to "б", "v" to "в", "h" to "г", "g" to "ґ", "d" to "д",
        "e" to "е", "ê" to "є", "ž" to "ж", "z" to "з", "y" to "и", "i" to "і",
        "ï" to "ї", "j" to "й", "k" to "к", "l" to "л", "m" to "м", "n" to "н",
        "o" to "о", "p" to "п", "r" to "р", "s" to "с", "t" to "т", "u" to "у",
        "f" to "ф", "x" to "х", "c" to "ц", "č" to "ч", "w" to "ш", "ŵ" to "щ",
        "ḃ" to "ь", "ü" to "ю", "q" to "я",
    )

    /** Bulgarian, traditional phonetic (`tools/build_cyrillic_wordlist.py`
     *  BG_A; iOS `bulgarianPairs`): one character on each side. */
    private val CYRILLIC_BG = linkedMapOf(
        "a" to "а", "b" to "б", "w" to "в", "g" to "г", "d" to "д", "e" to "е",
        "v" to "ж", "z" to "з", "i" to "и", "ì" to "ѝ", "j" to "й", "k" to "к",
        "l" to "л", "m" to "м", "n" to "н", "o" to "о", "p" to "п", "r" to "р",
        "s" to "с", "t" to "т", "u" to "у", "f" to "ф", "h" to "х", "c" to "ц",
        "č" to "ч", "š" to "ш", "ŝ" to "щ", "y" to "ъ", "x" to "ь", "ü" to "ю",
        "q" to "я",
    )

    /** Belarusian, `by(phonetic)` (`tools/build_cyrillic_wordlist.py` BE_A):
     *  one character on each side; the apostrophe passes through. */
    private val CYRILLIC_BE = linkedMapOf(
        "a" to "а", "b" to "б", "w" to "в", "g" to "г", "d" to "д", "e" to "е",
        "ë" to "ё", "v" to "ж", "z" to "з", "i" to "і", "j" to "й", "k" to "к",
        "l" to "л", "m" to "м", "n" to "н", "o" to "о", "p" to "п", "r" to "р",
        "s" to "с", "t" to "т", "u" to "у", "ŭ" to "ў", "f" to "ф", "h" to "х",
        "c" to "ц", "č" to "ч", "š" to "ш", "y" to "ы", "x" to "ь", "ê" to "э",
        "ü" to "ю", "q" to "я",
    )

    /** Proto-Slavic: only the two yers differ from the internal Latin; every
     *  other letter passes through unchanged (iOS `protoSlavicPairs`). */
    private val CYRILLIC_SLA = linkedMapOf("q" to "ъ", "f" to "ь")

    /** The Cyrillic table of [lang]. */
    private fun cyrTable(lang: String) = when (lang) {
        Lang.SR -> CYRILLIC_SR
        Lang.MK -> CYRILLIC_MK
        Lang.RU -> CYRILLIC_RU
        Lang.UK -> CYRILLIC_UK
        Lang.BG -> CYRILLIC_BG
        Lang.SLA -> CYRILLIC_SLA
        Lang.BE -> CYRILLIC_BE
        else -> CYRILLIC
    }

    // ---- Glagolitic (v1): letters + the j rules below ----------------------------

    private val GLAG_LETTERS = mapOf(
        'a' to "ⰰ", 'b' to "ⰱ", 'c' to "ⱌ", 'č' to "ⱍ", 'd' to "ⰴ", 'e' to "ⰵ", 'ě' to "ⱑ",
        // f = ⱚ and y = ⱏⰹ (hard yer + i) like Polish Glagolitic (owner 261124,
        // iOS 0593919; were ⱇ and ⱐⰹ - old text still reads back).
        'f' to "ⱚ", 'g' to "ⰳ", 'h' to "ⱈ", 'i' to "ⰻ", 'k' to "ⰽ", 'l' to "ⰾ", 'm' to "ⱞ",
        'n' to "ⱀ", 'o' to "ⱁ", 'p' to "ⱂ", 'r' to "ⱃ", 's' to "ⱄ", 'š' to "ⱎ", 't' to "ⱅ",
        'u' to "ⱆ", 'v' to "ⰲ", 'y' to "ⱏⰹ", 'z' to "ⰸ", 'ž' to "ⰶ",
        // dzelo, from the x key and hold d (261124, like Polish): marker ẑ.
        'ẑ' to "ⰷ",
        // the old ja ligature ⱝ, from hold q (261124): marker ȧ.
        'ȧ' to "ⱝ",
        // a d that does NOT join a following z, from hold d: marker ḍ.
        'ḍ' to "ⰴ",
        // bare yers from the v key (layout 261124), markers like Polish.
        'ʹ' to "ⱐ", 'ʺ' to "ⱏ",
    )
    /** ja is Ⱑ like in Polish Glagolitic (owner 261124; it was ⱝ). Ⱑ is also ě,
     *  so reading back decides by the letter before it ([jaFromJat]). */
    private val J_LIGATURE = mapOf('a' to "ⱑ", 'u' to "ⱓ", 'o' to "ⱖ")
    private val VOWELS = setOf('a', 'e', 'ě', 'i', 'o', 'u', 'y')

    /** Latin text -> the current script. Case follows the source: `Lj` -> `Љ`, `LJUBOV` -> `ЉУБОВ`. */
    fun out(context: Context, latin: String): String {
        // A titlo popup item: the letter in the script, the mark over it.
        Titlo.split(latin)?.let { (base, mark) ->
            return Titlo.apply(convert(base, mode(context), Lang.current(context)), mark)
        }
        return convert(latin, mode(context), Lang.current(context))
    }

    fun convert(latin: String, m: Mode, lang: String = Lang.ISV): String = when {
        latin.isEmpty() || m == Mode.LATIN -> latin
        m == Mode.MORSE -> Morse.encode(convert(latin, offered(lang).first(), lang), lang)
        runeRow(m) != null -> Runes.encode(convert(latin, offered(lang).first(), lang), runeRow(m)!!)
        m == Mode.CYRILLIC -> cyrillic(latin, cyrTable(lang))
        lang == Lang.PL -> glagoliticPL(latin)
        lang in GLAG_VIA_CYRILLIC -> cyrToGlag(cyrillic(latin, cyrTable(lang)), lang)
        lang == Lang.SLA -> glagList(latin, GLAG_SLA_LIST)
        lang in LATIN_GLAG -> glagList(latin, LATIN_GLAG.getValue(lang))
        else -> glagolitic(latin)
    }

    // ---- Glagolitic for the Cyrillic languages (owner 261201) -------------------
    //
    // Through the language's own Cyrillic, letter by letter, as the Latin
    // transliteration would go through Interslavic and Polish Glagolitic
    // (owner 261201: no signs of their own): и ⰻ, й ⰹ, м ⱞ, ф ⱚ, ы ⱏⰹ, я ⱑ,
    // ю ⱓ, ё ⱖ, ъ ⱏ, ь ⱐ; љ ⰾⱐ, њ ⱀⱐ, џ ⰴⰶ; soft consonants with the soft
    // yer as Polish ć ⱌⱐ, dź ⰷⱐ: ћ ⱌⱐ, ђ ⰷⱐ, ќ ⰽⱐ, ѓ ⰳⱐ; щ šč ⱎⱍ (Bulgarian
    // št ⱎⱅ); Ukrainian и y ⱏⰹ, і i ⰻ, ї ji ⰹⰻ, є je ⰹⰵ; ў ŭ and э è with the
    // Latin mark over the letter. Left for later: ґ the djerv ⰼ.
    // A rare pair reads back as the letter (ш+ч as щ, д+ж as џ, й+е as є).

    private val GLAG_VIA_CYRILLIC = setOf(Lang.RU, Lang.UK, Lang.BE, Lang.BG, Lang.MK, Lang.SR)

    private val GLAG_CYR_COMMON = mapOf(
        "а" to "ⰰ", "б" to "ⰱ", "в" to "ⰲ", "г" to "ⰳ", "д" to "ⰴ", "е" to "ⰵ",
        "ж" to "ⰶ", "з" to "ⰸ", "и" to "ⰻ", "й" to "ⰹ", "к" to "ⰽ", "л" to "ⰾ",
        "м" to "ⱞ", "н" to "ⱀ", "о" to "ⱁ", "п" to "ⱂ", "р" to "ⱃ", "с" to "ⱄ",
        "т" to "ⱅ", "у" to "ⱆ", "ф" to "ⱚ", "х" to "ⱈ", "ц" to "ⱌ", "ч" to "ⱍ",
        "ш" to "ⱎ", "щ" to "ⱎⱍ", "ъ" to "ⱏ", "ы" to "ⱏⰹ", "ь" to "ⱐ", "ю" to "ⱓ",
        "я" to "ⱑ", "ё" to "ⱖ",
    )

    /** Serbian and Macedonian have no й щ ъ ы ь ю я ё: their ј љ њ must not
     *  share a sign with one of them. */
    private val GLAG_CYR_SOUTH = GLAG_CYR_COMMON - setOf("й", "щ", "ъ", "ы", "ь", "ю", "я", "ё")

    private val GLAG_CYR: Map<String, Map<String, String>> = mapOf(
        Lang.RU to GLAG_CYR_COMMON + mapOf("э" to "ⰵ̀"),
        Lang.UK to GLAG_CYR_COMMON - setOf("ы", "ъ", "ё") +
            mapOf("и" to "ⱏⰹ", "і" to "ⰻ", "ї" to "ⰹⰻ", "є" to "ⰹⰵ", "ґ" to "ⰼ"),
        // Belarusian has і, not и: the ordinary ⰻ.
        Lang.BE to GLAG_CYR_COMMON - setOf("и", "щ", "ъ") +
            mapOf("і" to "ⰻ", "ў" to "ⱆ̆", "э" to "ⰵ̀"),
        Lang.BG to GLAG_CYR_COMMON - setOf("ы", "ё") + mapOf("щ" to "ⱎⱅ", "ѝ" to "ⰻ̀"),
        Lang.MK to GLAG_CYR_SOUTH + mapOf("ј" to "ⰹ", "ѓ" to "ⰳⱐ", "ќ" to "ⰽⱐ", "ѕ" to "ⰷ",
            "љ" to "ⰾⱐ", "њ" to "ⱀⱐ", "џ" to "ⰴⰶ"),
        Lang.SR to GLAG_CYR_SOUTH + mapOf("ј" to "ⰹ", "ђ" to "ⰷⱐ", "ћ" to "ⱌⱐ",
            "љ" to "ⰾⱐ", "њ" to "ⱀⱐ", "џ" to "ⰴⰶ"),
    )

    /** Proto-Slavic (internal Latin: q = ъ, f = ь, x = ch) in Glagolitic,
     *  letter by letter (owner 261201): the nasals take the old yuses (ę ⱔ,
     *  ǫ ⱘ), ě the jat ⱑ, y = ⱏⰻ as in Old Church Slavonic (ⱏⰹ would read
     *  as ъ + j, 1 273 forms of the list); the soft consonants keep
     *  the Latin mark over the letter (ľ ⰾ̌, ś ⱄ́), because ⰾⱐ would read as
     *  l + ь, which Proto-Slavic also writes. h (one word) shares ⱈ with x. */
    private val GLAG_SLA = mapOf(
        'a' to "ⰰ", 'b' to "ⰱ", 'c' to "ⱌ", 'č' to "ⱍ", 'd' to "ⰴ", 'ď' to "ⰴ\u030C",
        'e' to "ⰵ", 'ę' to "ⱔ", 'ě' to "ⱑ", 'f' to "ⱐ", 'g' to "ⰳ", 'h' to "ⱈ",
        'i' to "ⰻ", 'j' to "ⰹ", 'k' to "ⰽ", 'l' to "ⰾ", 'ľ' to "ⰾ\u030C", 'm' to "ⱞ",
        'n' to "ⱀ", 'ň' to "ⱀ\u030C", 'o' to "ⱁ", 'p' to "ⱂ", 'q' to "ⱏ", 'r' to "ⱃ",
        'ř' to "ⱃ\u030C", 's' to "ⱄ", 'ś' to "ⱄ\u0301", 'š' to "ⱎ", 't' to "ⱅ",
        'ť' to "ⱅ\u030C", 'u' to "ⱆ", 'v' to "ⰲ", 'x' to "ⱈ", 'y' to "ⱏⰻ", 'z' to "ⰸ",
        'ž' to "ⰶ", 'ǫ' to "ⱘ",
    )
    /** ja is Ⱑ as in Interslavic and Polish Glagolitic (owner 261201: the w
     *  key, which Proto-Slavic does not use, writes it); Ⱑ is also ě, so
     *  reading back decides by the letter before it ([jaFromJat]). */
    private val GLAG_SLA_LIST: List<Pair<String, String>> =
        listOf("ja" to "ⱑ") + GLAG_SLA.entries.map { it.key.toString() to it.value }
    private val GLAG_SLA_BACK =
        (listOf("ⱝ" to "ja") + GLAG_SLA.filterKeys { it != 'h' }.entries.map { it.value to it.key.toString() })
            .sortedByDescending { it.first.length }

    /** Czech in Glagolitic (owner 261201), the way Polish is: ch ⱈ, h ⱒ,
     *  ja ⱑ, ju ⱓ, ě ⱑ (Ⱑ reads ja at the start and after a vowel, ě after a
     *  consonant), ř ⱃⱐ like Polish rz, ď ť ň with the soft yer like Polish
     *  ď ć ń, long vowels with the acute (á ⰰ́), ů with the ring (ⱆ̊), y ⱏⰹ.
     *  w writes v's ⰲ, x ⰽⱄ, q ⰽ: foreign letters, they read back as v ks k. */
    private val CZECH_GLAG: List<Pair<String, String>> = listOf(
        "já" to "ⱑ\u0301", "ja" to "ⱑ", "ju" to "ⱓ", "ch" to "ⱈ", "dž" to "ⰴⰶ",
        "ř" to "ⱃⱐ", "ď" to "ⰴⱐ", "ť" to "ⱅⱐ", "ň" to "ⱀⱐ", "ě" to "ⱑ",
        "č" to "ⱍ", "š" to "ⱎ", "ž" to "ⰶ",
        "á" to "ⰰ\u0301", "é" to "ⰵ\u0301", "í" to "ⰻ\u0301", "ó" to "ⱁ\u0301",
        "ú" to "ⱆ\u0301", "ů" to "ⱆ\u030A", "ý" to "ⱏⰹ\u0301", "y" to "ⱏⰹ",
        "h" to "ⱒ", "a" to "ⰰ", "b" to "ⰱ", "c" to "ⱌ", "d" to "ⰴ", "e" to "ⰵ",
        "f" to "ⱚ", "g" to "ⰳ", "i" to "ⰻ", "j" to "ⰹ", "k" to "ⰽ", "l" to "ⰾ",
        "m" to "ⱞ", "n" to "ⱀ", "o" to "ⱁ", "p" to "ⱂ", "r" to "ⱃ", "s" to "ⱄ",
        "t" to "ⱅ", "u" to "ⱆ", "v" to "ⰲ", "z" to "ⰸ",
        "w" to "ⰲ", "x" to "ⰽⱄ", "q" to "ⰽ",
    )
    private val LAT_BASE: List<Pair<String, String>> = listOf(
        "a" to "ⰰ", "b" to "ⰱ", "c" to "ⱌ", "d" to "ⰴ", "e" to "ⰵ", "f" to "ⱚ",
        "g" to "ⰳ", "i" to "ⰻ", "j" to "ⰹ", "k" to "ⰽ", "l" to "ⰾ", "m" to "ⱞ",
        "n" to "ⱀ", "o" to "ⱁ", "p" to "ⱂ", "r" to "ⱃ", "s" to "ⱄ", "t" to "ⱅ",
        "u" to "ⱆ", "v" to "ⰲ", "z" to "ⰸ", "y" to "ⱏⰹ",
        "č" to "ⱍ", "š" to "ⱎ", "ž" to "ⰶ", "ja" to "ⱑ", "ju" to "ⱓ",
        "w" to "ⰲ", "x" to "ⰽⱄ", "q" to "ⰽ",
    )

    /** Croatian, Bosnian and Slovenian in Glagolitic (owner 261201): as
     *  Serbian through its Cyrillic - h ⱈ, lj ⰾⱐ, nj ⱀⱐ, dž ⰴⰶ, ć ⱌⱐ, đ ⰷⱐ.
     *  Slovak as Czech, without ě: ľ ⰾⱐ, ĺ ⰾ́, ŕ ⱃ́, ä ⰰ̈, ô ⱁ̂, dz ⰷ. */
    private val SOUTH_GLAG = LAT_BASE + listOf(
        "h" to "ⱈ", "lj" to "ⰾⱐ", "nj" to "ⱀⱐ", "dž" to "ⰴⰶ", "ć" to "ⱌⱐ", "đ" to "ⰷⱐ")
    private val SLOVAK_GLAG = LAT_BASE + listOf(
        "ch" to "ⱈ", "h" to "ⱒ", "dž" to "ⰴⰶ", "dz" to "ⰷ",
        "ľ" to "ⰾⱐ", "ĺ" to "ⰾ\u0301", "ŕ" to "ⱃ\u0301", "ď" to "ⰴⱐ", "ť" to "ⱅⱐ", "ň" to "ⱀⱐ",
        "á" to "ⰰ\u0301", "ä" to "ⰰ\u0308", "é" to "ⰵ\u0301", "í" to "ⰻ\u0301",
        "ó" to "ⱁ\u0301", "ô" to "ⱁ\u0302", "ú" to "ⱆ\u0301", "ý" to "ⱏⰹ\u0301")

    private val LATIN_GLAG: Map<String, List<Pair<String, String>>> = mapOf(
        Lang.CS to CZECH_GLAG, Lang.SK to SLOVAK_GLAG,
        Lang.HR to SOUTH_GLAG, Lang.BS to SOUTH_GLAG, Lang.SL to SOUTH_GLAG,
    )
    /** Back to Latin: w x q are foreign and read back as v ks k; Ⱑ is ja
     *  (in Czech also ě, by the letter before it - [jaFromJat]). */
    private val LATIN_GLAG_BACK: Map<String, List<Pair<String, String>>> = LATIN_GLAG.mapValues { (lang, list) ->
        val keep = list.filter { it.first !in setOf("w", "x", "q") &&
            !(lang == Lang.CS && it.first in setOf("ja", "já")) }
        ((if (lang == Lang.CS) listOf("ⱝ" to "ja", "ⱝ\u0301" to "já") else emptyList()) +
            keep.map { it.second to it.first }).sortedByDescending { it.first.length }
    }

    private val CZECH_GLAG_BACK =
        (listOf("ⱝ" to "ja", "ⱝ\u0301" to "já") +
            CZECH_GLAG.filter { it.first !in setOf("w", "x", "q", "ja", "já") }.map { it.second to it.first })
            .sortedByDescending { it.first.length }

    /** [latin] through [list] (Latin -> Glagolitic, longest first), case kept. */
    private fun glagList(latin: String, list: List<Pair<String, String>>): String {
        val caps = allCaps(latin)
        val low = latin.lowercase()
        if (low.length != latin.length) return latin
        val sorted = list.sortedByDescending { it.first.length }
        val sb = StringBuilder()
        var i = 0
        outer@ while (i < low.length) {
            for ((lat, gl) in sorted) {
                if (low.startsWith(lat, i)) {
                    sb.append(cased(gl, latin[i], caps))
                    i += lat.length
                    continue@outer
                }
            }
            sb.append(latin[i]); i++
        }
        return sb.toString()
    }

    private val GLAG_CYR_BACK: Map<String, List<Pair<String, String>>> =
        GLAG_CYR.mapValues { (_, m) -> reversed(m) }

    private fun cyrToGlag(cyr: String, lang: String): String {
        val table = GLAG_CYR.getValue(lang)
        val caps = allCaps(cyr)
        val sb = StringBuilder()
        for (ch in cyr) {
            val mapped = table[ch.lowercaseChar().toString()]
            sb.append(if (mapped == null) ch.toString() else cased(mapped, ch, caps))
        }
        return sb.toString()
    }

    private fun cased(mapped: String, source: Char, allCaps: Boolean): String = when {
        !source.isUpperCase() -> mapped
        allCaps -> mapped.uppercase()
        else -> mapped.replaceFirstChar { it.uppercaseChar() }
    }

    private fun allCaps(s: String) = s.any { it.isLetter() } && s.none { it.isLowerCase() }

    private fun cyrillic(latin: String, table: Map<String, String>): String {
        val caps = allCaps(latin)
        val sb = StringBuilder()
        var i = 0
        while (i < latin.length) {
            val two = if (i + 1 < latin.length) latin.substring(i, i + 2) else null
            val hit2 = two?.let { table[it.lowercase()] }
            val chunk = if (hit2 != null) two else latin.substring(i, i + 1)
            val mapped = hit2 ?: table[chunk.lowercase()]
            sb.append(if (mapped == null) chunk else cased(mapped, chunk[0], caps))
            i += chunk.length
        }
        return sb.toString()
    }

    private fun glagolitic(latin: String): String {
        val caps = allCaps(latin)
        val low = latin.lowercase()
        val sb = StringBuilder()
        var i = 0
        while (i < latin.length) {
            val c = low[i]
            if (c == 'j') {
                val next = low.getOrNull(i + 1)
                val prev = low.getOrNull(i - 1)
                val lig = next?.let { J_LIGATURE[it] }
                when {
                    lig != null -> { sb.append(cased(lig, latin[i], caps)); i += 2; continue }
                    next != null && next in VOWELS -> sb.append(cased("ⰹ", latin[i], caps))
                    prev == 'l' || prev == 'n' -> sb.append(cased("ⱐ", latin[i], caps))
                    else -> sb.append(cased("ⰹ", latin[i], caps))
                }
                i++
                continue
            }
            // Every d + z is dzelo ⰷ (owner 261124, variant 1 - in Interslavic
            // all of them are prefix seams: podzemny, nadzor, odzyv). ḍ keeps them apart.
            if (c == 'd' && low.getOrNull(i + 1) == 'z') {
                sb.append(cased("ⰷ", latin[i], caps)); i += 2; continue
            }
            val mapped = GLAG_LETTERS[c]
            sb.append(if (mapped == null) latin[i].toString() else cased(mapped, latin[i], caps))
            i++
        }
        return sb.toString()
    }

    // ---- back to Latin (for dictionary lookups) --------------------------------

    private fun reversed(table: Map<String, String>) =
        table.entries.map { it.value to it.key }.sortedByDescending { it.first.length }

    private val REVERSE_SR = reversed(CYRILLIC_SR)
    private val REVERSE_MK = reversed(CYRILLIC_MK)
    private val REVERSE_RU = reversed(CYRILLIC_RU)
    private val REVERSE_UK = reversed(CYRILLIC_UK)
    private val REVERSE_BG = reversed(CYRILLIC_BG)
    private val REVERSE_SLA = reversed(CYRILLIC_SLA)
    private val REVERSE_BE = reversed(CYRILLIC_BE)

    private val REVERSE: Map<Mode, List<Pair<String, String>>> = mapOf(
        Mode.CYRILLIC to reversed(CYRILLIC),
        Mode.GLAGOLITIC to (
            listOf("ⰷ" to "dz", "ⱏⰹ" to "y", "ⱐⰹ" to "y", "ⱇ" to "f", "ⱝ" to "ja", "ⱓ" to "ju", "ⱖ" to "jo",
                "ⱐ" to "j", "ⰹ" to "j", "ⰿ" to "m") +
                GLAG_LETTERS.filterKeys { it !in setOf('y', 'ȧ', 'ẑ', 'ḍ', 'ʹ', 'ʺ') }
                    .entries.map { it.value to it.key.toString() }
            ).sortedByDescending { it.first.length },
    )

    /** Ⱑ reads as ja at the start of a word or after a vowel (moja, jablo), as
     *  ě after a consonant (město). Consonant + ja (polja, morja: 256 word pairs
     *  in the wordlist, iOS 261124) therefore reads as ě - the price of the
     *  shared letter. Turned into ⱝ here, which the reverse table reads as ja. */
    private val GLAG_VOWELS = setOf('ⰰ', 'ⰵ', 'ⱑ', 'ⰻ', 'ⰹ', 'ⱁ', 'ⱆ', 'ⱝ', 'ⱓ', 'ⱖ')

    /** Proto-Slavic: after a yer Ⱑ is ja (ь + ja, 800 forms), after j it is ě (jěxati). */
    private val SLA_VOWELS = setOf('ⰰ', 'ⰵ', 'ⱑ', 'ⰻ', 'ⱁ', 'ⱆ', 'ⱔ', 'ⱘ', 'ⱏ', 'ⱐ', 'ⱝ')

    fun jaFromJat(s: String, vowels: Set<Char> = GLAG_VOWELS): String {
        val out = StringBuilder(s.length)
        var prev: Char? = null
        for (ch in s) {
            if (ch.lowercaseChar() == 'ⱑ' &&
                (prev == null || !prev.isLetter() || prev.lowercaseChar() in vowels)) {
                out.append(if (ch.isUpperCase()) 'Ⱝ' else 'ⱝ')
            } else out.append(ch)
            // A mark over a letter (titlo, acute) does not count as the letter before.
            if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) prev = ch
        }
        return out.toString()
    }

    /** Text in the current script -> Latin. Latin passes through. */
    fun toLatin(context: Context, s: String): String =
        back(s, mode(context), Lang.current(context))

    fun back(s: String, m: Mode, lang: String = Lang.ISV): String {
        if (m == Mode.LATIN || s.isEmpty()) return s
        if (m == Mode.MORSE) return back(Morse.decode(s, lang), offered(lang).first(), lang)
        runeRow(m)?.let { return back(Runes.decodeLossy(s, it), offered(lang).first(), lang) }
        if (m == Mode.GLAGOLITIC && lang == Lang.PL) return backPolish(s)
        if (m == Mode.GLAGOLITIC && lang == Lang.SLA) return backWith(jaFromJat(s, SLA_VOWELS), GLAG_SLA_BACK)
        if (m == Mode.GLAGOLITIC && lang == Lang.CS) return backWith(jaFromJat(s), CZECH_GLAG_BACK)
        if (m == Mode.GLAGOLITIC && lang in LATIN_GLAG) return backWith(s, LATIN_GLAG_BACK.getValue(lang))
        if (m == Mode.GLAGOLITIC && lang in GLAG_VIA_CYRILLIC)
            return back(backWith(s, GLAG_CYR_BACK.getValue(lang)), Mode.CYRILLIC, lang)
        if (m == Mode.GLAGOLITIC) return backWith(jaFromJat(s), REVERSE.getValue(m))
        val rev = when {
            m == Mode.CYRILLIC && lang == Lang.SR -> REVERSE_SR
            m == Mode.CYRILLIC && lang == Lang.MK -> REVERSE_MK
            m == Mode.CYRILLIC && lang == Lang.RU -> REVERSE_RU
            m == Mode.CYRILLIC && lang == Lang.UK -> REVERSE_UK
            m == Mode.CYRILLIC && lang == Lang.BG -> REVERSE_BG
            m == Mode.CYRILLIC && lang == Lang.SLA -> REVERSE_SLA
            m == Mode.CYRILLIC && lang == Lang.BE -> REVERSE_BE
            else -> REVERSE.getValue(m)
        }
        return backWith(s, rev)
    }

    private fun backWith(s: String, rev: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        var i = 0
        outer@ while (i < s.length) {
            for ((scr, lat) in rev) {
                if (s.regionMatches(i, scr, 0, scr.length, ignoreCase = true)) {
                    sb.append(if (s[i].isUpperCase()) lat.replaceFirstChar { it.uppercaseChar() } else lat)
                    i += scr.length
                    continue@outer
                }
            }
            sb.append(s[i]); i++
        }
        return sb.toString()
    }

    // ---- Polish written in Glagolitic (iOS 0.6.12-0.6.30) ----
    // Canon: the converter pl2glag.py of the Polish Glagolitic note; the same
    // table as iOS `Script.polishGlag`. Key layout v04.

    /** Polish in Glagolitic: several Latin letters can become one Glagolitic
     *  one (cz -> ⱍ, sia -> ⱄⱑ), so a letter typed at the end of a word can
     *  change what is already on the screen; the keyboard then re-writes the
     *  whole word under the cursor. */
    fun rewritesWord(context: Context): Boolean =
        Lang.current(context) == Lang.PL && mode(context) == Mode.GLAGOLITIC

    /** Glyphs typed as such (held o, held d): the word re-write starts after
     *  the last of them, so they are never turned back into ⰴⰸ or ⱁ́. */
    private val ATOMIC = setOf('ⰷ', 'Ⰷ', 'ⱉ', 'Ⱉ', 'ⱖ', 'Ⱖ')

    /** True when the glyph at [i] ends something typed as such: ⰷ, ⱉ, or the
     *  soft yer right after d (ⰴⱐ) - the converter never makes ⰴⱐ itself. */
    fun endsAtomic(w: String, i: Int): Boolean {
        if (w[i] in ATOMIC || Titlo.isMark(w[i])) return true
        return (w[i] == 'ⱐ' || w[i] == 'Ⱐ') && i > 0 && (w[i - 1] == 'ⰴ' || w[i - 1] == 'Ⰴ')
    }

    /** The v key writes the soft yer Ⱐ as a kreska, its hold the hard yer Ⱏ.
     *  Inside they are the modifier letters ʹ ʺ (letters to Kotlin too, so a
     *  word goes on through them); [softenPL] folds them into the letter before. */
    const val SOFT_YER_MARK = "ʹ"
    const val HARD_YER_MARK = "ʺ"

    private val SOFTENED = mapOf("s" to "ś", "z" to "ź", "c" to "ć", "n" to "ń", "r" to "rz", "d" to "ď")

    /** s + ʹ = ś, z ź, c ć, n ń (so dz + ʹ = dź), r rz, d ď (ⰴⱐ); l + ʺ = ł.
     *  Any other pair keeps the marker, which writes a bare Ⱐ or Ⱏ. */
    fun softenPL(latin: String): String {
        val out = StringBuilder()
        for (ch in latin) {
            val m = ch.toString()
            if ((m == SOFT_YER_MARK || m == HARD_YER_MARK) && out.isNotEmpty()) {
                val prev = out[out.length - 1]
                val table = if (m == SOFT_YER_MARK) SOFTENED else mapOf("l" to "ł")
                val to = table[prev.lowercaseChar().toString()]
                if (to != null) {
                    out.setLength(out.length - 1)
                    out.append(if (prev.isUpperCase()) to.replaceFirstChar { it.uppercaseChar() } else to)
                    continue
                }
            }
            out.append(ch)
        }
        return out.toString()
    }

    /** The word space written in Polish Glagolitic: the en space, wider than
     *  " " (words ran together in phone fonts). */
    const val WIDE_SPACE = ' '

    /** Longest first. Jotted vowels after a consonant mark its softness
     *  (siano -> ⱄⱑⱀⱁ), the soft yer ⱐ softens (ś ź ć ń dź rz), the hard yer ⱏ
     *  hardens (ł, y). Markers: ẑ = dzelo typed as such, ō = otu ⱉ, ď = ⰴⱐ,
     *  ḍ = a d that never joins a following z (pod-ziemie). */
    private val POLISH_GLAG: List<Pair<String, String>> = listOf(
        "ẑ" to "ⰷ", "ō" to "ⱉ", "ď" to "ⰴⱐ",
        // jo ⱖ (as in Interslavic), from hold q: marker ǒ (iOS 151c9e6)
        "ǒ" to "ⱖ",
        SOFT_YER_MARK to "ⱐ", HARD_YER_MARK to "ⱏ",
        "ja" to "ⱑ", "ia" to "ⱑ", "ju" to "ⱓ", "iu" to "ⱓ", "ję" to "ⱗ", "ię" to "ⱗ", "ją" to "ⱙ", "ią" to "ⱙ",
        "sz" to "ⱎ", "cz" to "ⱍ", "ż" to "ⰶ", "ą" to "ⱘ", "ę" to "ⱔ",
        "dż" to "ⰴⰶ", "dź" to "ⰷⱐ", "dz" to "ⰷ",
        "ḍ" to "ⰴ", "rz" to "ⱃⱐ",
        "ś" to "ⱄⱐ", "ź" to "ⰸⱐ", "ć" to "ⱌⱐ", "ń" to "ⱀⱐ",
        "ł" to "ⰾⱏ", "ó" to "ⱁ́",
        "ch" to "ⱈ", "h" to "ⱒ", "y" to "ⱏⰹ",
        "a" to "ⰰ", "b" to "ⰱ", "c" to "ⱌ", "d" to "ⰴ", "e" to "ⰵ", "f" to "ⱚ",
        "g" to "ⰳ", "i" to "ⰻ", "j" to "ⰹ", "k" to "ⰽ", "l" to "ⰾ", "m" to "ⱞ",   // m = ⱞ like isv (owner 261124; ⰿ still reads back)
        "n" to "ⱀ", "o" to "ⱁ", "p" to "ⱂ", "r" to "ⱃ", "s" to "ⱄ", "t" to "ⱅ",
        "u" to "ⱆ", "w" to "ⰲ", "v" to "ⰲ", "z" to "ⰸ",
    )

    private fun glagoliticPL(latin: String): String {
        val caps = allCaps(latin)
        val low = latin.lowercase()
        if (low.length != latin.length) return latin
        val sb = StringBuilder()
        var i = 0
        outer@ while (i < low.length) {
            for ((lat, gl) in POLISH_GLAG) {
                if (low.startsWith(lat, i)) {
                    sb.append(cased(gl, latin[i], caps))
                    i += lat.length
                    continue@outer
                }
            }
            sb.append(latin[i]); i++
        }
        return sb.toString()
    }

    /** Polish d + z across a prefix (od-zyskać, nad-zwyczajny, pod-ziemie,
     *  przed-zamcze) are two sounds, not the one sound dz. The word starts with
     *  od / nad / pod / przed, z ź ż follows, and what follows the prefix is a
     *  word of its own -> that d gets the marker ḍ, which never joins a z.
     *  podzielić, odzież, nadzieja: "zielić", "zież", "zieja" are no words. */
    fun splitPrefixD(latin: String, known: (String) -> Boolean): String {
        val low = latin.lowercase()
        for (prefix in listOf("przed", "pod", "nad", "od")) {
            if (!(low.startsWith(prefix + "z") || low.startsWith(prefix + "ź") || low.startsWith(prefix + "ż"))) continue
            val rest = latin.substring(prefix.length)
            if (rest.length < 3 || !known(rest)) return latin
            val i = prefix.length - 1
            val chars = latin.toCharArray()
            chars[i] = if (chars[i].isUpperCase()) 'Ḍ' else 'ḍ'
            return String(chars)
        }
        return latin
    }

    private val POLISH_VOWELS = setOf('a', 'ą', 'e', 'ę', 'i', 'o', 'ó', 'u', 'y')
    private val POLISH_JOTTED = mapOf('ⱑ' to "a", 'ⱓ' to "u", 'ⱗ' to "ę", 'ⱙ' to "ą")
    private val REVERSE_PL: List<Pair<String, String>> = (
        listOf("ⰾⱏⰹ" to "ly", "ⰴⰸⱐ" to "dź", "ⰴⰶ" to "dż", "ⰴⰸ" to "dz", "ⰷⱐ" to "dź",
            "ⰷ" to "dz", "ⱉ" to "ó", "ⰴⱐ" to "dź", "ⰿ" to "m", "ⱖ" to "jo") +
            POLISH_GLAG.filter {
                it.first !in setOf("ia", "iu", "ię", "ią", "ja", "ju", "ję", "ją", "dż", "dź", "dz", "v", "ẑ", "ō", "ǒ", "ď", "ḍ")
            }.map { it.second to it.first }
        ).sortedByDescending { it.first.length }

    /** Back to Polish Latin. A jotted vowel reads `ia` after a consonant and
     *  `ja` elsewhere; `ⰾⱏⰹ` is `ly` (Polish has no `łj`). */
    private fun backPolish(s: String): String {
        val out = StringBuilder()
        var i = 0
        outer@ while (i < s.length) {
            val v = POLISH_JOTTED[s[i].lowercaseChar()]
            if (v != null) {
                val last = out.lastOrNull()
                val afterConsonant = last != null && last.isLetter() && last.lowercaseChar() !in POLISH_VOWELS
                val lat = (if (afterConsonant) "i" else "j") + v
                out.append(if (s[i].isUpperCase()) lat.replaceFirstChar { it.uppercaseChar() } else lat)
                i++; continue
            }
            for ((scr, lat) in REVERSE_PL) {
                if (s.regionMatches(i, scr, 0, scr.length, ignoreCase = true)) {
                    out.append(if (s[i].isUpperCase()) lat.replaceFirstChar { it.uppercaseChar() } else lat)
                    i += scr.length
                    continue@outer
                }
            }
            out.append(s[i]); i++
        }
        return out.toString()
    }
}
