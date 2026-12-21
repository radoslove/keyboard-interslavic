package com.radoslove.interslavic

/**
 * Abbreviations that end in a dot and stand in the MIDDLE of a sentence
 * (owner 261221: "np. " armed a capital, so the next word came out as
 * `np. Tak`). After one of these the keyboard does not arm shift on its own.
 *
 * Only the last whitespace-separated token before the caret is compared, in
 * lower case, with any opening bracket or quote stripped: `(np.` -> `np.`.
 * A sentence that really ends on an abbreviation (`... itd.`) then gets no
 * automatic capital - the price owner accepted; a new line or the start of
 * the field still arms it, because there the text before the caret is empty.
 *
 * Kept free of Android types so the table is a plain unit test.
 */
object Abbrev {

    private val BY_LANG: Map<String, Set<String>> = mapOf(
        // owner 261221
        "pl" to setOf("np.", "itp.", "itd.", "tzn.", "tj.", "m.in.", "ok.", "godz.", "ul.",
            "wg.", "zob.", "ang.", "por."),
        "en" to setOf("e.g.", "i.e.", "etc.", "vs.", "approx."),
        // 261221, lists by the language agents (slawista, romanista, germanista,
        // interslavic-tutor; nb by germanista outside its scope, norsk-tutor to
        // confirm). Last token only, lowercase; no one-letter tokens (`g.`,
        // `r.`, `č.`), which would also catch initials. Models, not native
        // speakers: mk, be and bs first for a native reader.
        "be" to setOf("г.д.", "інш.", "пад.", "напр.", "гл.", "параўн.", "г.зн.", "т.зв.", "гг.", "ст.", "тыс.", "руб.", "вул."),
        "bg" to setOf("т.е.", "т.н.", "т.нар.", "т.к.", "напр.", "вж.", "др.", "вм.", "ул.", "бул.", "хил.", "млн.", "лв."),
        "bs" to setOf("npr.", "tj.", "itd.", "sl.", "dr.", "tzv.", "up.", "usp.", "br.", "str.", "god.", "st.", "ul.", "hilj."),
        "cs" to setOf("např.", "tj.", "tzn.", "atd.", "apod.", "aj.", "tzv.", "popř.", "resp.", "mj.", "srov.", "str.", "hod."),
        "da" to setOf("f.eks.", "bl.a.", "dvs.", "ca.", "osv.", "pga.", "mht.", "evt.", "inkl.", "jf.", "ift.", "hhv.", "vha.", "o.l.", "mv."),
        "de" to setOf("z.b.", "bzw.", "ca.", "usw.", "vgl.", "d.h.", "u.a.", "inkl.", "ggf.", "evtl.", "bspw.", "sog.", "zzgl.", "etc.", "u.ä."),
        "es" to setOf("p.ej.", "ej.", "aprox.", "etc.", "vs.", "cf.", "pág.", "págs.", "núm.", "art.", "cap.", "vol.", "máx.", "mín."),
        "fr" to setOf("p.ex.", "ex.", "env.", "etc.", "c.-à-d.", "cf.", "vs.", "resp.", "approx.", "chap.", "vol.", "art.", "éd.", "réf.", "hab."),
        "hr" to setOf("npr.", "tj.", "itd.", "sl.", "dr.", "tzv.", "usp.", "br.", "str.", "god.", "st.", "ul.", "tis.", "mil."),
        "isv" to setOf("npr.", "itd.", "itp.", "tj.", "str.", "ul.", "dr.", "нпр.", "итд.", "итп.", "тј.", "стр.", "ул.", "др."),
        "it" to setOf("p.es.", "es.", "ecc.", "ca.", "cfr.", "vs.", "pag.", "pagg.", "cap.", "art.", "vol.", "risp.", "max.", "min."),
        "mk" to setOf("т.е.", "итн.", "сл.", "пр.", "т.н.", "др.", "сп.", "ул.", "бул.", "илј.", "ден."),
        "nb" to setOf("f.eks.", "bl.a.", "dvs.", "ca.", "osv.", "pga.", "mht.", "evt.", "inkl.", "jf.", "iht.", "ifm.", "m.m.", "mv.", "o.l."),
        "nl" to setOf("bijv.", "bv.", "o.a.", "d.w.z.", "m.a.w.", "i.p.v.", "t.o.v.", "m.b.t.", "i.v.m.", "ca.", "incl.", "evt.", "resp.", "enz.", "vs."),
        "ro" to setOf("ex.", "aprox.", "cca.", "etc.", "ș.a.", "ş.a.", "resp.", "cf.", "vs.", "nr.", "art.", "alin.", "lit.", "cap.", "vol.", "pag."),
        "ru" to setOf("т.е.", "т.д.", "т.п.", "т.к.", "т.н.", "др.", "пр.", "напр.", "см.", "ок.", "гг.", "ул.", "тыс.", "руб."),
        "sk" to setOf("napr.", "t.j.", "tzn.", "atď.", "pod.", "tzv.", "resp.", "príp.", "porov.", "str.", "st.", "ul.", "hod."),
        "sl" to setOf("npr.", "tj.", "itd.", "ipd.", "idr.", "oz.", "t.i.", "prim.", "gl.", "pribl.", "str.", "št.", "st.", "ul."),
        "sr" to setOf("тј.", "нпр.", "итд.", "сл.", "др.", "тзв.", "уп.", "бр.", "стр.", "ул.", "бул.", "дин.", "хиљ.", "tj.", "npr.", "itd.", "sl.", "dr.", "tzv.", "up.", "br.", "str.", "ul.", "bul.", "din.", "hilj."),
        "sv" to setOf("t.ex.", "bl.a.", "dvs.", "ca.", "osv.", "m.m.", "m.fl.", "p.g.a.", "pga.", "s.k.", "ev.", "inkl.", "resp.", "t.o.m.", "etc."),
        "uk" to setOf("т.д.", "т.п.", "ін.", "под.", "напр.", "див.", "пор.", "зокр.", "т.зв.", "тис.", "грн.", "рр.", "ст.", "вул."),
    )

    private const val OPENERS = "([{„‚«‹¿¡\"'“‘"

    /** The token right before [lines] ends, as it is compared. */
    fun lastToken(lines: CharSequence): String =
        lines.toString().takeLastWhile { !it.isWhitespace() }.trimStart { it in OPENERS }.lowercase()

    /** True when [lines] (the text before the caret, trailing spaces and new
     *  lines already trimmed) ends on an abbreviation of [lang]. */
    fun endsWithAbbrev(lines: CharSequence, lang: String): Boolean {
        val set = BY_LANG[lang] ?: return false
        return lastToken(lines) in set
    }

    /** For the gate: every language that has a list. */
    fun languages(): Set<String> = BY_LANG.keys
}
