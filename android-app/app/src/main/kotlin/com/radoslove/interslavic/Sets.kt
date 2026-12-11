package com.radoslove.interslavic

import android.content.Context

/**
 * Ready word sets for the learning tab ("Numbers", "Family", ...): one table,
 * `assets/learn_sets.tsv`, with a column per language, so the same set serves
 * every language as the word and every other one as its translation, then
 * `learn_sets_th.tsv`, the Thai typing course a set per stage. A row whose id
 * starts with `#` is the set's own name. iOS `Sets.swift` (261205).
 *
 * A set taken into learning becomes an ordinary category of cards: the user
 * adds words to it, edits it or makes their own next to it.
 */
object Sets {

    data class Row(val set: String, val id: String, val cells: Map<String, String>)

    private var rows: List<Row>? = null

    private fun table(context: Context, name: String): List<Row> = try {
        context.assets.open("$name.tsv").bufferedReader().useLines { lines ->
            val it = lines.iterator()
            if (!it.hasNext()) return@useLines emptyList()
            val head = it.next().trimEnd('\r').split('\t')
            val out = ArrayList<Row>()
            for (line in it) {
                val f = line.trimEnd('\r').split('\t')
                if (f.size < 2) continue
                val cells = HashMap<String, String>()
                for (i in 2 until minOf(f.size, head.size)) if (f[i].isNotBlank()) cells[head[i]] = f[i].trim()
                out.add(Row(f[0], f[1], cells))
            }
            out
        }
    } catch (_: Throwable) { emptyList() }

    @Synchronized
    private fun rows(context: Context): List<Row> =
        rows ?: (table(context, "learn_sets") + table(context, "learn_sets_th")).also { rows = it }

    /** The sets that have words in [lang], in file order. */
    fun names(context: Context, lang: String): List<String> =
        rows(context).filter { !it.id.startsWith("#") && lang in it.cells }.map { it.set }.distinct()

    /** A set's name in the screen language [ui] (`ms` = Interslavic), else English. */
    fun title(context: Context, set: String, ui: String): String {
        val r = rows(context).firstOrNull { it.set == set && it.id.startsWith("#") } ?: return set
        // Serbian Cyrillic has no column: the Latin name, converted.
        if (ui == "sr-Cyrl") r.cells[Lang.SR]?.let { return Script.convert(it, Script.Mode.CYRILLIC, Lang.SR) }
        val l = if (ui == Ui.MS) Lang.ISV else ui
        return r.cells[l] ?: r.cells["en"] ?: set
    }

    /** [name] in the screen's language of NOW, when it is a set's name in any
     *  language: a set taken under a Czech screen is the same topic under an
     *  English one (iOS `titleNow`: it stood twice). */
    fun titleNow(context: Context, name: String, ui: String): String {
        if (name.isEmpty()) return name
        val r = rows(context).firstOrNull { it.id.startsWith("#") && name in it.cells.values } ?: return name
        return title(context, r.set, ui)
    }

    /** The set's words in [lang], each with its translation in [target]. No
     *  other language stands in for a missing one (owner 261205: Polish words
     *  came with English answers when German was chosen): such a row is left out. */
    fun words(context: Context, set: String, lang: String, target: String): List<Pair<String, String>> {
        // The stages of the Thai course are sets for learning Thai only.
        if (set.startsWith("thk") && target != Lang.TH && lang != Lang.TH) return emptyList()
        return rows(context).filter { it.set == set && !it.id.startsWith("#") }.mapNotNull { r ->
            val w = r.cells[lang] ?: return@mapNotNull null
            r.cells[target]?.let { w to it }
        }
    }

    // ---- one key for every language (owner 261202) ----
    // A row's id is the key: a card taken from a set is that row seen from one
    // language, so its translation and hint follow the right wheel of NOW.

    /** A word can stand in two sets: the row with a word in [target] goes first. */
    private fun row(context: Context, lang: String, word: String, target: String? = null): Row? {
        val all = rows(context).filter { !it.id.startsWith("#") && it.cells[lang] == word }
        return all.firstOrNull { target == null || target in it.cells } ?: all.firstOrNull()
    }

    /** The translation of a set's word into [target], or null when the card is
     *  not a set's word, has the learner's own translation, or the row has none. */
    fun live(context: Context, lang: String, word: String, own: String, target: String): String? {
        val r = row(context, lang, word, target) ?: return null
        if (own.isNotEmpty() && own !in r.cells.values) return null
        return r.cells[target]
    }

    /** Whether [own] is a translation a set gave the card, not one the learner wrote. */
    fun given(context: Context, lang: String, word: String, own: String): Boolean =
        rows(context).any { !it.id.startsWith("#") && it.cells[lang] == word && own in it.cells.values }

    /** The hint of a card: a set's word keeps the reading of whichever side has
     *  one (Thai), the learner's own example stays as written. */
    fun liveHint(context: Context, lang: String, word: String, ex: String, target: String): String {
        val r = row(context, lang, word, target) ?: return ex
        val readings = r.cells.filterKeys { it.endsWith("_rtgs") }
        if (ex.isNotEmpty() && ex !in readings.values) return ex
        return r.cells[lang + "_rtgs"] ?: r.cells[target + "_rtgs"] ?: ""
    }

    /** Whether [text] is the reading a set gave the card, not the learner's own example. */
    fun isReading(context: Context, lang: String, word: String, text: String): Boolean =
        rows(context).any { r ->
            !r.id.startsWith("#") && r.cells[lang] == word && r.cells.any { it.key.endsWith("_rtgs") && it.value == text }
        }

    /** A word's reading in Latin letters, where the set has one (Thai `th_rtgs`). */
    fun readings(context: Context, set: String, lang: String, target: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (r in rows(context)) if (r.set == set && !r.id.startsWith("#")) {
            val w = r.cells[lang] ?: continue
            (r.cells[lang + "_rtgs"] ?: r.cells[target + "_rtgs"])?.let { out[w] = it }
        }
        return out
    }

    /**
     * The language a set's words and cards are translated into: ONE choice for
     * every language learned (`learn_target`, owner 261205), giving way only
     * where it is the language learned itself. Untouched, the screen's
     * language (owner 261205: Polish translations on an English screen);
     * Polish where the screen is in the language learned.
     */
    fun target(context: Context, lang: String): String {
        val p = context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE)
        p.getString("learn_target", null)?.takeIf { it.isNotEmpty() && it != lang }?.let { return it }
        val ui = Ui.current(context).let { if (it == Ui.MS) Lang.ISV else it.removeSuffix("-Cyrl") }
        if (lang != Lang.PL && ui != lang && ui != Lang.PL && Gloss.has(context, ui)) return ui
        val t = if (lang == Lang.PL) (Gloss.target(context, Lang.PL) ?: Lang.EN) else Lang.PL
        return if (t != lang) t else if (lang == Lang.EN) Lang.PL else Lang.EN
    }
}

/** A script to learn or show: one of the keyboard's, Thai, IPA, or Thai in
 *  Latin letters with tones (iOS `Scripts.Choice`). */
data class Choice(val mode: Script.Mode? = null, val kind: Int = 0) {
    val name: String get() = when (kind) {
        1 -> Thai.LABEL
        2 -> Ipa.LABEL
        3 -> ThaiRoman.LABEL
        else -> Script.name(mode!!)
    }
    companion object {
        val THAI = Choice(kind = 1)
        val IPA = Choice(kind = 2)
        val TONES = Choice(kind = 3)
        fun of(m: Script.Mode) = Choice(m)
        val LATIN = Choice(Script.Mode.LATIN)
    }
}

/**
 * Alphabet sets: the letters of a language shown in another of its scripts,
 * the letter itself as the answer, built from the keyboard's own conversion;
 * and the Thai alphabet and IPA, whose axis is the SOUND (owner 261204: the
 * phonetic alphabet is the reference, not Latin). iOS `Alphabets.swift`.
 */
object Alphabets {

    private val LETTERS = mapOf(
        Lang.ISV to "a b c č ć d dž đ e ě f g h i j k l lj m n nj o p r s š t u v y z ž",
        Lang.PL to "a ą b c ć d e ę f g h i j k l ł m n ń o ó p r s ś t u w y z ź ż",
        Lang.CS to "a á b c č d ď e é ě f g h i í j k l m n ň o ó p r ř s š t ť u ú ů v y ý z ž",
        Lang.SK to "a á ä b c č d ď e é f g h i í j k l ĺ ľ m n ň o ó ô p r ŕ s š t ť u ú v y ý z ž",
        Lang.SL to "a b c č d e f g h i j k l m n o p r s š t u v z ž",
        Lang.HR to "a b c č ć d dž đ e f g h i j k l lj m n nj o p r s š t u v z ž",
        Lang.BS to "a b c č ć d dž đ e f g h i j k l lj m n nj o p r s š t u v z ž",
        Lang.SR to "a b c č ć d dž đ e f g h i j k l lj m n nj o p r s š t u v z ž",
        Lang.EN to "a b c d e f g h i j k l m n o p q r s t u v w x y z",
        Lang.NB to "a b c d e f g h i j k l m n o p q r s t u v w x y z æ ø å",
        Lang.DA to "a b c d e f g h i j k l m n o p q r s t u v w x y z æ ø å",
        Lang.SV to "a b c d e f g h i j k l m n o p q r s t u v w x y z å ä ö",
        Lang.DE to "a ä b c d e f g h i j k l m n o ö p q r s ß t u ü v w x y z",
        Lang.ES to "a b c d e f g h i j k l m n ñ o p q r s t u v w x y z",
        Lang.IT to "a b c d e f g h i l m n o p q r s t u v z",
        Lang.FR to "a à b c ç d e é è f g h i j k l m n o p q r s t u v w x y z",
        Lang.NL to "a b c d e f g h i j k l m n o p q r s t u v w x y z",
        Lang.RO to "a ă â b c d e f g h i î j k l m n o p q r s ș t ț u v w x y z",
        Lang.RU to "а б в г д е ё ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ы ь э ю я",
        Lang.UK to "а б в г ґ д е є ж з и і ї й к л м н о п р с т у ф х ц ч ш щ ь ю я",
        Lang.BG to "а б в г д е ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ь ю я",
    )

    /** "ABC → ⰀⰁⰂ", from any script to any other. */
    fun title(from: Choice, to: Choice) = from.name + " → " + to.name

    fun has(lang: String) = lang in LETTERS

    /** Every script [lang] can be written in, its own first; all four rune rows
     *  for a language in Latin letters, Morse, then Thai and IPA last (iOS). */
    fun scripts(lang: String): List<Choice> {
        val letters = LETTERS[lang] ?: return emptyList()
        val out = Script.choices(lang).toMutableList()
        if (letters.any { it in 'a'..'z' }) {
            out.removeAll(Script.RUNE_MODES)
            val at = out.indexOf(Script.Mode.MORSE).let { if (it < 0) out.size else it }
            out.addAll(at, Script.RUNE_MODES)
        }
        return out.map { Choice.of(it) } + Choice.THAI + Choice.IPA
    }

    /** Letter [l] of [lang] in script [c]; null when the script has no sign for it. */
    private fun render(l: String, c: Choice, lang: String): String? {
        val m = c.mode ?: return null
        val row = Script.runeRow(m)
        val f = when {
            m == Script.Mode.MORSE -> if (l.length == 1) Morse.code(l[0], lang) else null
            row != null -> if (l.length == 1) Runes.rune(l[0], row) else null
            m == Script.offered(lang).first() -> l
            else -> Script.convert(l, m, lang)
        }
        return f?.takeIf { it.isNotBlank() }
    }

    private fun base1(l: String) =
        java.text.Normalizer.normalize(l, java.text.Normalizer.Form.NFD).let { s -> String(Character.toChars(s.codePointAt(0))) }

    /**
     * Cards from script [from] to [to]: the sign in [to] on the front, in
     * [from] as the answer. One answer per sign (owner 261129). Thai and IPA
     * answer by SOUND: the nearest letter of [from]. From IPA or Thai to a
     * script of letters: the letter on the front, its sound (or the Thai sign
     * with it) as the answer (owner 261205).
     */
    fun pair(lang: String, from: Choice, to: Choice): List<Pair<String, String>> {
        if (to == Choice.THAI || to == Choice.IPA) {
            if (from == to || from == Choice.TONES) return emptyList()
            if (from == Choice.THAI) return Ipa.cards { Thai.sign(it) ?: "" }
            return if (to == Choice.THAI) Thai.cards { sound(it, from, to, lang) }
                else Ipa.cards { sound(it, from, to, lang) }
        }
        if (from == to) return emptyList()
        val letters = LETTERS[lang]?.split(' ') ?: return emptyList()
        if (from == Choice.IPA || from == Choice.THAI) {
            if (to == Choice.TONES) return emptyList()
            return letters.mapNotNull { l ->
                val f = render(l, to, lang) ?: return@mapNotNull null
                val ipa = LETTER_IPA[l] ?: return@mapNotNull null
                val a = (if (from == Choice.IPA) ipa else Thai.sign(ipa)) ?: return@mapNotNull null
                f to a
            }
        }
        val by = LinkedHashMap<String, String>()
        val row = to.mode?.let { Script.runeRow(it) }
        // A letter with an accent that only borrows its base letter's sign is
        // left out (owner 261127: "ᛆ a", not "ᛆ a / ą").
        fun base(l: String) = when (l) { "ł" -> "l"; "đ" -> "d"; else -> base1(l) }
        for (l in letters) {
            val f = render(l, to, lang) ?: continue
            val bl = base(l)
            if (bl != l && bl in letters && render(bl, to, lang) == f) continue
            val b = render(l, from, lang) ?: continue
            if (f == b) continue
            val back = row?.let { Runes.decodeLossy(f, it) }
            if (f !in by || (back != f && back == l)) by[f] = b
        }
        return by.toList()
    }

    // ---- the sound as the axis (iOS 261204) ----

    /** IPA sound -> the Interslavic letters that carry it: (exact, near). */
    private val CARRIERS: Map<String, Pair<List<String>, List<String>>> = linkedMapOf(
        "a" to (listOf("a") to listOf()), "ɐ" to (listOf<String>() to listOf("a")), "ɑ" to (listOf<String>() to listOf("a")),
        "ʌ" to (listOf<String>() to listOf("a")), "ɐ̯" to (listOf<String>() to listOf("a")),
        "b" to (listOf("b") to listOf()), "β" to (listOf<String>() to listOf("v", "b")),
        "t͡s" to (listOf("c") to listOf()), "t͡ʃ" to (listOf("č") to listOf("c")), "t͡ɕ" to (listOf("ć") to listOf("č", "c")),
        "d" to (listOf("d") to listOf()), "ð" to (listOf<String>() to listOf("d")), "d͡ʒ" to (listOf("dž") to listOf()),
        "d͡ʑ" to (listOf("đ") to listOf("dž")),
        "ɛ" to (listOf("e") to listOf()), "e" to (listOf<String>() to listOf("e")), "æ" to (listOf<String>() to listOf("e")),
        "f" to (listOf("f") to listOf()), "ɡ" to (listOf("g") to listOf()), "g" to (listOf("g") to listOf()),
        "ɣ" to (listOf<String>() to listOf("h", "g")),
        "x" to (listOf("h") to listOf()), "h" to (listOf<String>() to listOf("h")), "ç" to (listOf<String>() to listOf("h")),
        "i" to (listOf("i") to listOf()), "ɪ" to (listOf<String>() to listOf("i")), "j" to (listOf("j") to listOf()),
        "i̯" to (listOf<String>() to listOf("j")), "ɪ̯" to (listOf<String>() to listOf("j")),
        "k" to (listOf("k") to listOf()), "l" to (listOf("l") to listOf()), "l̩" to (listOf<String>() to listOf("l")),
        "ʎ" to (listOf("lj") to listOf()),
        "m" to (listOf("m") to listOf()), "n" to (listOf("n") to listOf()), "n̩" to (listOf<String>() to listOf("n")),
        "ŋ" to (listOf<String>() to listOf("n")), "ɲ" to (listOf("nj") to listOf()),
        "ɔ" to (listOf("o") to listOf()), "o" to (listOf<String>() to listOf("o")), "ɒ" to (listOf<String>() to listOf("o")),
        "p" to (listOf("p") to listOf()), "r" to (listOf("r") to listOf()), "ʁ" to (listOf<String>() to listOf("r")),
        "ʀ" to (listOf<String>() to listOf("r")), "ɾ" to (listOf<String>() to listOf("r")), "ɹ" to (listOf<String>() to listOf("r")),
        "s" to (listOf("s") to listOf()), "ʃ" to (listOf("š") to listOf("s")), "ɕ" to (listOf<String>() to listOf("š", "s")),
        "t" to (listOf("t") to listOf()), "θ" to (listOf<String>() to listOf("t")),
        "u" to (listOf("u") to listOf()), "ʊ" to (listOf<String>() to listOf("u")), "ʊ̯" to (listOf<String>() to listOf("u")),
        "v" to (listOf("v") to listOf()), "ʋ" to (listOf<String>() to listOf("v")), "w" to (listOf<String>() to listOf("v", "u")),
        "ɨ" to (listOf("y") to listOf()), "ɯ" to (listOf<String>() to listOf("y")),
        "z" to (listOf("z") to listOf()), "ʒ" to (listOf("ž") to listOf("z")), "ʑ" to (listOf<String>() to listOf("ž", "z")),
        "ə" to (listOf<String>() to listOf("e")), "y" to (listOf<String>() to listOf("u")), "ʏ" to (listOf<String>() to listOf("u")),
        "ø" to (listOf<String>() to listOf("o")), "œ" to (listOf<String>() to listOf("o")),
        "ɔ̃" to (listOf<String>() to listOf("on")), "ɛ̃" to (listOf<String>() to listOf("en")), "ɑ̃" to (listOf<String>() to listOf("an")),
        "ã" to (listOf<String>() to listOf("an")), "ĩ" to (listOf<String>() to listOf("in")),
        "ʲ" to (listOf<String>() to listOf("j")), "c" to (listOf<String>() to listOf("k")),
    )

    /** Letter -> its sound: the table above read backwards (exact carriers). */
    private val LETTER_IPA: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        m["ě"] = "jɛ"
        for ((ipa, c) in CARRIERS) if (ipa != "g") for (l in c.first) m.putIfAbsent(l, ipa)
        m
    }

    /** The sound of a letter of the language, in IPA. */
    fun letterSound(letter: String): String? = LETTER_IPA[letter.lowercase()]

    private val KEYS_LONGEST by lazy { CARRIERS.keys.sortedByDescending { it.length } }

    /** [ipa] cut into the table's sounds, longest first; null when a part is none. */
    private fun units(ipa: String): List<String>? {
        val out = ArrayList<String>()
        var rest = ipa
        while (rest.isNotEmpty()) {
            val k = KEYS_LONGEST.firstOrNull { rest.startsWith(it) }
            if (k != null) { out.add(k); rest = rest.substring(k.length) }
            else if (rest[0] == 'ː' || rest[0] == 'ʰ') { out.add(rest.substring(0, 1)); rest = rest.substring(1) }
            else return null
        }
        return out
    }

    /** The letters of script [c] nearest to the sound [ipa], and whether exact. */
    fun nearest(ipa: String, c: Choice, lang: String): Pair<String, Boolean>? {
        val us = units(ipa) ?: return null
        val out = ArrayList<String>()
        var exact = true
        val sep = if (c.mode == Script.Mode.MORSE) " " else ""
        for (u in us) {
            if (u == "ː" || u == "ʰ") { exact = false; continue }
            val (same, near) = CARRIERS[u] ?: return null
            fun sign(l: String): String? = through(l, c, lang).takeIf { it != l }
            fun loose(l: String): String? {
                val parts = ArrayList<String>()
                for (ch in l) {
                    val s = ch.toString()
                    val b = base1(s)
                    parts.add(sign(s) ?: (if (b != s) sign(b) else null) ?: return null)
                }
                return parts.takeIf { it.isNotEmpty() }?.joinToString(sep)
            }
            val e = same.firstNotNullOfOrNull { sign(it) }
            if (e != null) { out.add(e); continue }
            val n = near.firstNotNullOfOrNull { sign(it) }
            if (n != null) { out.add(n); exact = false; continue }
            val l = (same + near).firstNotNullOfOrNull { loose(it) } ?: return null
            out.add(l); exact = false
        }
        return if (out.isEmpty()) null else out.joinToString(sep) to exact
    }

    /** The same in ordinary Latin letters, spelt the way of the screen's language. */
    private fun latin(ipa: String): Pair<String, Boolean>? {
        val out = StringBuilder()
        var rest = ipa
        while (rest.isNotEmpty()) {
            val ch = rest[0]
            if (ch == 'ː' || ch == 'ʰ') { rest = rest.substring(1); continue }
            var took = false
            for (n in listOf(3, 2, 1)) {
                if (rest.length < n) continue
                val part = rest.substring(0, n)
                if (n != 1 && Ipa.plain(part) == null) continue
                val p = Ipa.plain(part)
                if (p != null) { if (p.none { it.isLetter() }) return null; out.append(p) }
                else if (ch.code < 128 && ch.isLetter()) out.append(part)
                else return null
                rest = rest.substring(n); took = true
                break
            }
            if (!took) return null
        }
        return if (out.isEmpty()) null else out.toString() to (out.toString() == ipa)
    }

    /** How the sign with the sound [ipa] is answered from [from]: the nearest
     *  letters, "letters · IPA" when only near, the IPA alone when nothing is;
     *  on an IPA card a near letter is marked `≈` instead. */
    fun sound(ipa: String, from: Choice, to: Choice, lang: String): String {
        if (ipa.isEmpty()) return ""
        if (from == Choice.IPA) return if (to == Choice.IPA) "" else ipa
        val isLatin = from == Choice.LATIN
        // An IPA card learned from Latin letters: no letters for the sound (owner 261205).
        if (isLatin && to == Choice.IPA) return ""
        val (letters, exact) = (if (isLatin) latin(ipa) else nearest(ipa, from, lang))
            ?: return if (to == Choice.IPA) "" else ipa
        if (exact) return letters
        return if (to == Choice.IPA) "≈$letters" else "$letters · $ipa"
    }

    /** Latin [sound] in script [c], whole or not at all; signs that are no
     *  letters (`/`, `-`, `’`) stay as they are. */
    fun through(sound: String, c: Choice, lang: String): String {
        val out = ArrayList<String>()
        for (ch in sound) {
            if (!ch.isLetter()) { out.add(ch.toString()); continue }
            val low = ch.lowercase()
            val f = render(low, c, lang)
            if (f == null || f == low || f.any { it.code < 0x250 && it.isLetter() }) return sound
            val b = base1(low)
            if (b != low && render(b, c, lang) == f) return sound
            out.add(f)
        }
        return out.joinToString(if (c.mode == Script.Mode.MORSE) " " else "")
    }

    /** Whether [s] is written in a script other than Latin (a stored sound). */
    fun written(s: String): Boolean {
        if (s.isEmpty() || '[' in s) return false
        if (s.any { it.code in 0x16A0..0x16FF || it.code in 0x2C00..0x2C5F || it.code in 0x0400..0x04FF }) return true
        return s.all { it in ".-·−–—•/ " } && s.any { it in ".-·−–—•" }
    }

    /** For [lang]: (title, [(letter in the other script, letter)]) per script. */
    fun sets(lang: String): List<Pair<String, List<Pair<String, String>>>> {
        val letters = LETTERS[lang]?.split(' ') ?: return emptyList()
        val native = Choice.of(Script.offered(lang).first())
        return Script.choices(lang).map { Choice.of(it) }.filter { it != native }.mapNotNull { c ->
            val seen = HashSet<String>()
            val cards = letters.mapNotNull { l ->
                val front = if (c.mode == Script.Mode.MORSE) { if (l.length != 1) null else Morse.code(l[0], lang) }
                    else Script.convert(l, c.mode!!, lang)
                front?.takeIf { it.isNotBlank() && it != l && seen.add(it) }?.let { it to l }
            }
            if (cards.isEmpty()) null else title(native, c) to cards
        }
    }
}

/**
 * The Thai alphabet as cards to learn (iOS `enum Thai`): sign -> sound and
 * name. Names are the Unicode character names, the sound of a consonant its
 * value at the start of a syllable. Not yet checked by a reader of Thai.
 */
object Thai {
    const val LABEL = "กขค"

    val CONSONANTS: List<Triple<String, String, String>> = listOf(
        Triple("ก", "k", "ko kai"), Triple("ข", "kh", "kho khai"), Triple("ฃ", "kh", "kho khuat"),
        Triple("ค", "kh", "kho khwai"), Triple("ฅ", "kh", "kho khon"), Triple("ฆ", "kh", "kho rakhang"),
        Triple("ง", "ng", "ngo ngu"), Triple("จ", "ch", "cho chan"), Triple("ฉ", "ch", "cho ching"),
        Triple("ช", "ch", "cho chang"), Triple("ซ", "s", "so so"), Triple("ฌ", "ch", "cho choe"),
        Triple("ญ", "y", "yo ying"), Triple("ฎ", "d", "do chada"), Triple("ฏ", "t", "to patak"),
        Triple("ฐ", "th", "tho than"), Triple("ฑ", "th", "tho nangmontho"), Triple("ฒ", "th", "tho phuthao"),
        Triple("ณ", "n", "no nen"), Triple("ด", "d", "do dek"), Triple("ต", "t", "to tao"),
        Triple("ถ", "th", "tho thung"), Triple("ท", "th", "tho thahan"), Triple("ธ", "th", "tho thong"),
        Triple("น", "n", "no nu"), Triple("บ", "b", "bo baimai"), Triple("ป", "p", "po pla"),
        Triple("ผ", "ph", "pho phung"), Triple("ฝ", "f", "fo fa"), Triple("พ", "ph", "pho phan"),
        Triple("ฟ", "f", "fo fan"), Triple("ภ", "ph", "pho samphao"), Triple("ม", "m", "mo ma"),
        Triple("ย", "y", "yo yak"), Triple("ร", "r", "ro rua"), Triple("ล", "l", "lo ling"),
        Triple("ว", "w", "wo waen"), Triple("ศ", "s", "so sala"), Triple("ษ", "s", "so rusi"),
        Triple("ส", "s", "so sua"), Triple("ห", "h", "ho hip"), Triple("ฬ", "l", "lo chula"),
        Triple("อ", "", "o ang"), Triple("ฮ", "h", "ho nokhuk"),
    )

    /** The vowel signs written on อ (on ◌ the font drew a second circle). */
    val VOWELS: List<Triple<String, String, String>> = listOf(
        Triple("อะ", "a", "sara a"), Triple("อั", "a", "mai han-akat"), Triple("อา", "aa", "sara aa"),
        Triple("อำ", "am", "sara am"), Triple("อิ", "i", "sara i"), Triple("อี", "ii", "sara ii"),
        Triple("อึ", "ue", "sara ue"), Triple("อื", "uee", "sara uee"), Triple("อุ", "u", "sara u"),
        Triple("อู", "uu", "sara uu"), Triple("เอ", "e", "sara e"), Triple("แอ", "ae", "sara ae"),
        Triple("โอ", "o", "sara o"), Triple("ใอ", "ai", "sara ai maimuan"), Triple("ไอ", "ai", "sara ai maimalai"),
    )

    /** The four tone marks on อ: a name only. */
    val TONES: List<Triple<String, String, String>> = listOf(
        Triple("อ่", "", "mai ek"), Triple("อ้", "", "mai tho"), Triple("อ๊", "", "mai tri"),
        Triple("อ๋", "", "mai chattawa"),
    )

    /** The sound of each sign in IPA (the notation of `ipa_th.tsv`). */
    val IPA: Map<String, String> = mapOf(
        "ก" to "k", "ข" to "kʰ", "ฃ" to "kʰ", "ค" to "kʰ", "ฅ" to "kʰ", "ฆ" to "kʰ", "ง" to "ŋ", "จ" to "t͡ɕ", "ฉ" to "t͡ɕʰ",
        "ช" to "t͡ɕʰ", "ซ" to "s", "ฌ" to "t͡ɕʰ", "ญ" to "j", "ฎ" to "d", "ฏ" to "t", "ฐ" to "tʰ", "ฑ" to "tʰ", "ฒ" to "tʰ",
        "ณ" to "n", "ด" to "d", "ต" to "t", "ถ" to "tʰ", "ท" to "tʰ", "ธ" to "tʰ", "น" to "n", "บ" to "b", "ป" to "p",
        "ผ" to "pʰ", "ฝ" to "f", "พ" to "pʰ", "ฟ" to "f", "ภ" to "pʰ", "ม" to "m", "ย" to "j", "ร" to "r", "ล" to "l",
        "ว" to "w", "ศ" to "s", "ษ" to "s", "ส" to "s", "ห" to "h", "ฬ" to "l", "อ" to "ʔ", "ฮ" to "h",
        "อะ" to "a", "อั" to "a", "อา" to "aː", "อำ" to "am", "อิ" to "i", "อี" to "iː", "อึ" to "ɯ", "อื" to "ɯː", "อุ" to "u",
        "อู" to "uː", "เอ" to "eː", "แอ" to "ɛː", "โอ" to "oː", "ใอ" to "aj", "ไอ" to "aj",
    )

    private val ALL by lazy { CONSONANTS + VOWELS + TONES }

    /** The first sign with the sound [ipa], vowel length aside. */
    fun sign(ipa: String): String? {
        val all = (CONSONANTS + VOWELS).map { it.first }
        return all.firstOrNull { IPA[it] == ipa } ?: all.firstOrNull { IPA[it]?.replace("ː", "") == ipa }
    }

    /** An everyday word for each sign: sign -> (word, lang -> translation). */
    private val EXAMPLES: Map<Char, Pair<String, Map<String, String>>> by lazy {
        val m = HashMap<Char, Pair<String, Map<String, String>>>()
        for (line in AppCtx.lines("roman_th_signs.tsv")) {
            val f = line.split('\t')
            if (f.size != 3 || f[0].isEmpty()) continue
            val tr = HashMap<String, String>()
            for (p in f[2].split('|')) { val eq = p.indexOf('='); if (eq > 0) tr[p.substring(0, eq)] = p.substring(eq + 1) }
            m[f[0][0]] = f[1] to tr
        }
        m
    }

    /** "ไม่ (mâi) = nie" for the sign of a card. */
    private fun example(shown: String): String? {
        val sign = if (shown.length > 1) shown.firstOrNull { it != 'อ' } else shown.firstOrNull()
        val (word, tr) = EXAMPLES[sign ?: return null] ?: return null
        val meaning = tr[AppCtx.uiCode] ?: tr["en"] ?: tr["pl"] ?: return null
        return word + (ThaiRoman.of(word)?.let { " ($it)" } ?: "") + " = " + meaning
    }

    /** (sign, "sound · word = meaning · name"). */
    fun cards(sound: (String) -> String): List<Pair<String, String>> = ALL.map { s ->
        s.first to listOf(sound(IPA[s.first] ?: ""), example(s.first) ?: "", s.third).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    /** Today's answer of a Thai card: the sound, under it a word with the sign
     *  (without the sign's name, owner 261205). */
    fun answer(sign: String, stored: String): String? {
        val s = ALL.firstOrNull { it.first == sign } ?: return null
        if (!stored.endsWith(s.third)) return null
        val own = IPA[s.first] ?: ""
        val parts = stored.split(" · ")
        var sound = Alphabets.sound(own, Choice.LATIN, Choice.THAI, Lang.ISV)
        if (own.isNotEmpty() && Alphabets.written(parts.first()))
            sound = if (parts.size > 1 && parts[1] == own) parts.first() + " · " + own else parts.first()
        return listOf(sound, example(s.first) ?: "").filter { it.isNotEmpty() }.joinToString("\n")
    }
}
