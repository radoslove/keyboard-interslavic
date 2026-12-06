package com.radoslove.interslavic

import android.content.Context

/**
 * Offline word-by-word gloss for the app's try box (2026-11-15), from the Polish
 * Wiktionary (`tools/build_gloss.py`, assets `gloss_<lang>.tsv`, CC BY-SA 4.0).
 *
 * A keyboard language other than Polish glosses INTO Polish (`Haus` -> `dom`);
 * Polish glosses into any keyboard language its entry has a translation for
 * (`dom` -> `Haus`, `dům`, `дом`). It is a gloss, not a translation: one word for
 * one word, no grammar - enough to understand and to copy a first draft.
 */
object Gloss {
    private val tables = HashMap<String, Map<String, String>>()

    fun has(context: Context, lang: String): Boolean = try {
        context.assets.open("gloss_$lang.tsv").close(); true
    } catch (_: Throwable) { false }

    /** The further Polish glosses of a form of a language other than Polish
     *  (`evening`: `wieczór`, then `równy`), for the way into a third language. */
    private val more = HashMap<String, Map<String, List<String>>>()

    /** Every form of the file -> its line's gloss; the first line wins. Slow the
     *  first time (hundreds of thousands of forms): call it off the UI thread.
     *  Polish also reads the Polish -> Thai files (iOS 261203): Thai is a
     *  language to learn, its rows are files of their own. */
    @Synchronized
    fun table(context: Context, lang: String): Map<String, String> = tables.getOrPut(lang) {
        val m = HashMap<String, String>()
        val folded = HashMap<String, String>()
        val rest = HashMap<String, MutableList<String>>()
        val files = listOf("gloss_$lang.tsv") +
            if (lang == Lang.PL) listOf("gloss_pl_th.tsv", "gloss_pl_th_checked.tsv", "gloss_pl_th_en.tsv") else emptyList()
        for (file in files) try {
            context.assets.open(file).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val t = line.indexOf('\t')
                    if (t <= 0) continue
                    val v = line.substring(t + 1)
                    val forms = line.substring(0, t).split(' ')
                    for (k in forms) {
                        if (k.isEmpty()) continue
                        val old = m[k]
                        // Polish: a form under several entries (`jest` alone and in
                        // `być`) keeps the translations of all of them, first first.
                        if (old == null) m[k] = v
                        else if (lang == Lang.PL) m[k] = "$old|$v"
                        else if (old != v && (rest[k]?.size ?: 0) < 3) rest.getOrPut(k) { ArrayList() }.add(v)
                    }
                    // The same forms without diacritics, so `duzy` finds `duży`
                    // - a real spelling always wins over a fold.
                    for (k in forms) {
                        val f = fold(k)
                        if (f != k && f.isNotEmpty()) folded.putIfAbsent(f, v)
                    }
                }
            }
        } catch (_: Throwable) {
            // No asset, no gloss - never a crash.
        }
        for ((k, v) in folded) m.putIfAbsent(k, v)
        more[lang] = rest
        m
    }

    /** [w] of [from] in [to] through Polish: the first Polish gloss whose entry
     *  has a word in [to] (iOS `through`, 261204: `evening` -> `równy` had no Thai). */
    fun through(context: Context, from: String, w: String, to: String): String? {
        val tFrom = table(context, from)
        val tPl = table(context, Lang.PL)
        val first = word(tFrom, w, from, Lang.PL) ?: return null
        val rest = synchronized(this) { more[from]?.get(w.lowercase()) ?: emptyList() }
        for (pl in listOf(first) + rest) {
            val ps = pieces(tPl, pl, Lang.PL, to)
            if (ps.none { (q, k) -> !k && q.any { it.isLetter() } }) return ps.joinToString("") { it.first }
        }
        return null
    }

    /** The language a [from] word is glossed into: Polish for every other
     *  language, for Polish the target last chosen (iOS `Gloss.target`). */
    fun target(context: Context, from: String): String? {
        val ts = targets(context, from)
        val chosen = context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE)
            .getString("gloss_target_$from", null)
        return ts.firstOrNull { it == chosen } ?: ts.firstOrNull { it in Lang.enabled(context) && it != from } ?: ts.firstOrNull()
    }

    /** One word of [lang] into [to], whatever the pair: through the Polish
     *  entry, where every language meets (iOS `lookup(_:_:to:)`). */
    fun lookup(context: Context, lang: String, w: String, to: String): String? {
        if (to == lang || !has(context, Lang.PL)) return null
        if (lang == Lang.PL) return word(table(context, Lang.PL), w, Lang.PL, to)
        if (!has(context, lang)) return null
        val pl = word(table(context, lang), w, lang, Lang.PL) ?: return null
        if (to == Lang.PL) return pl
        word(table(context, Lang.PL), pl, Lang.PL, to)?.let { return it }
        through(context, lang, w, to)?.let { return it }
        // `dom, budynek`: the first word of the Polish gloss.
        val first = pl.split(Regex("[^\\p{L}]+")).firstOrNull { it.isNotEmpty() } ?: ""
        return if (first.isEmpty() || first == pl) null else word(table(context, Lang.PL), first, Lang.PL, to)
    }

    /** `duży` -> `duzy`, `Straße` -> `Strasse`, `ł` -> `l`: what is typed without diacritics. */
    fun fold(s: String): String {
        val n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        val sb = StringBuilder(n.length)
        for (c in n) when {
            Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> {}
            c == 'ł' -> sb.append('l'); c == 'Ł' -> sb.append('L')
            c == 'ß' -> sb.append("ss")
            c == 'đ' -> sb.append('d'); c == 'Đ' -> sb.append('D')
            else -> sb.append(c)
        }
        return sb.toString()
    }

    /** The languages [from] can be glossed into. */
    fun targets(context: Context, from: String): List<String> = when {
        !has(context, from) -> emptyList()
        // Every keyboard language the Polish Wiktionary translates into, in
        // alphabetical order (owner 261118), the keyboard's own ones no longer first.
        from == Lang.PL -> listOf(Lang.BE, Lang.BG, Lang.BS, Lang.CS, Lang.DE, Lang.EN, Lang.ES,
            Lang.FR, Lang.HR, Lang.IT, Lang.MK, Lang.NB, Lang.NL, Lang.RO, Lang.RU, Lang.SK,
            Lang.SL, Lang.SR, Lang.TH, Lang.UK).filter { has(context, it) }
        else -> listOf(Lang.PL)
    }

    /** German has no inflection tables in this source: a few endings are cut. */
    private val DE_ENDINGS = listOf("en", "er", "es", "em", "e", "n", "s", "st", "t")

    private fun find(table: Map<String, String>, word: String, from: String): String? {
        val low = word.lowercase()
        if (from == Lang.DE) {
            val cap = low.replaceFirstChar { it.uppercaseChar() }
            table[word]?.let { return it }
            table[cap]?.let { return it }
            table[low]?.let { return it }
            table[fold(word)]?.let { return it }
            for (e in DE_ENDINGS) if (low.length > e.length + 2 && low.endsWith(e)) {
                val stem = low.dropLast(e.length)
                (table[stem] ?: table[stem.replaceFirstChar { it.uppercaseChar() }])?.let { return it }
            }
            return null
        }
        (table[low] ?: table[fold(low)])?.let { return it }
        // These tables hold dictionary forms only: an inflected word finds its
        // entry by its ending (`raskt` -> `rask`, `houses` -> `house`), longest
        // ending first, the stem with its -e first (iOS 261205: `hoped` = `hope`).
        for (e in ENDINGS[from] ?: emptyList()) if (low.length > e.length + 2 && low.endsWith(e)) {
            val stem = low.dropLast(e.length)
            (table[stem + "e"] ?: table[stem])?.let { return it }
        }
        return null
    }

    private val ENDINGS = mapOf(
        Lang.NB to listOf("ene", "ane", "ere", "est", "er", "en", "et", "te", "e", "t", "a", "s"),
        Lang.EN to listOf("ing", "ies", "’s", "'s", "d", "ed", "s", "es"),
        Lang.NL to listOf("en", "er", "st", "e", "s", "t"),
        Lang.ES to listOf("es", "s"), Lang.FR to listOf("es", "s", "e"), Lang.IT to listOf("i", "e"),
        Lang.RO to listOf("ul", "le", "a"),
    )

    /** One gloss for [word] in [to], or null. */
    fun word(table: Map<String, String>, word: String, from: String, to: String): String? {
        val v = find(table, word, from) ?: return null
        if (from != Lang.PL) return v
        for (part in v.split('|')) if (part.startsWith("$to=")) return part.substring(to.length + 1)
        return null
    }

    private val TOKEN = Regex("\\p{L}+")

    /** [text] cut into pieces, each with whether it was glossed: words not
     *  found stay as typed and are shown greyed, so nothing pretends to be a
     *  translation that is not one. */
    fun pieces(table: Map<String, String>, text: String, from: String, to: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        var last = 0
        for (m in TOKEN.findAll(text)) {
            if (m.range.first > last) out.add(text.substring(last, m.range.first) to true)
            val g = glossOne(table, text, m, from, to)
            out.add((g ?: m.value) to (g != null))
            last = m.range.last + 1
        }
        if (last < text.length) out.add(text.substring(last) to true)
        return out
    }

    /** [text] with every word replaced by its gloss; unknown words stay as typed. */
    fun text(table: Map<String, String>, text: String, from: String, to: String): String =
        pieces(table, text, from, to).joinToString("") { it.first }

    private fun glossOne(table: Map<String, String>, text: String, m: MatchResult, from: String, to: String): String? =
        run {
            val w = m.value
            val g = word(table, w, from, to) ?: return null
            // A capital only where a sentence starts: German nouns are written
            // with one, their Polish gloss is not (`Das Haus` -> `To dom`).
            val before = text.substring(0, m.range.first).trimEnd()
            val starts = before.isEmpty() || before.last() in ".!?\n"
            if (starts && w[0].isUpperCase()) g.replaceFirstChar { it.uppercaseChar() }
            else if (from == Lang.DE) g.replaceFirstChar { it.lowercaseChar() } else g
        }
}
