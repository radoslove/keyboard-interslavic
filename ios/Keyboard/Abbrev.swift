import Foundation

/// Abbreviations that end in a dot and stand in the MIDDLE of a sentence
/// (owner 261221: `np. ` armed a capital, so the next word came out as
/// `np. Tak`). After one of these the keyboard does not arm shift on its own.
///
/// Only the last whitespace-separated token before the caret is compared, in
/// lower case, with any opening bracket or quote stripped: `(np.` -> `np.`.
/// A sentence that really ends on an abbreviation (`... itd.`) then gets no
/// automatic capital; a new line or the start of the field still arms it.
///
/// The table is Android's `Abbrev.kt`, copied letter for letter (lists by the
/// language reviewers 261221, no one-letter tokens). Change both together.
enum Abbrev {
    static let byLang: [String: Set<String>] = [
        "pl": ["np.", "itp.", "itd.", "tzn.", "tj.", "m.in.", "ok.", "godz.", "ul.", "wg.", "zob.", "ang.", "por."],
        "en": ["e.g.", "i.e.", "etc.", "vs.", "approx."],
        "be": ["г.д.", "інш.", "пад.", "напр.", "гл.", "параўн.", "г.зн.", "т.зв.", "гг.", "ст.", "тыс.", "руб.", "вул."],
        "bg": ["т.е.", "т.н.", "т.нар.", "т.к.", "напр.", "вж.", "др.", "вм.", "ул.", "бул.", "хил.", "млн.", "лв."],
        "bs": ["npr.", "tj.", "itd.", "sl.", "dr.", "tzv.", "up.", "usp.", "br.", "str.", "god.", "st.", "ul.", "hilj."],
        "cs": ["např.", "tj.", "tzn.", "atd.", "apod.", "aj.", "tzv.", "popř.", "resp.", "mj.", "srov.", "str.", "hod."],
        "da": ["f.eks.", "bl.a.", "dvs.", "ca.", "osv.", "pga.", "mht.", "evt.", "inkl.", "jf.", "ift.", "hhv.", "vha.", "o.l.", "mv."],
        "de": ["z.b.", "bzw.", "ca.", "usw.", "vgl.", "d.h.", "u.a.", "inkl.", "ggf.", "evtl.", "bspw.", "sog.", "zzgl.", "etc.", "u.ä."],
        "es": ["p.ej.", "ej.", "aprox.", "etc.", "vs.", "cf.", "pág.", "págs.", "núm.", "art.", "cap.", "vol.", "máx.", "mín."],
        "fr": ["p.ex.", "ex.", "env.", "etc.", "c.-à-d.", "cf.", "vs.", "resp.", "approx.", "chap.", "vol.", "art.", "éd.", "réf.", "hab."],
        "hr": ["npr.", "tj.", "itd.", "sl.", "dr.", "tzv.", "usp.", "br.", "str.", "god.", "st.", "ul.", "tis.", "mil."],
        "isv": ["npr.", "itd.", "itp.", "tj.", "str.", "ul.", "dr.", "нпр.", "итд.", "итп.", "тј.", "стр.", "ул.", "др."],
        "it": ["p.es.", "es.", "ecc.", "ca.", "cfr.", "vs.", "pag.", "pagg.", "cap.", "art.", "vol.", "risp.", "max.", "min."],
        "mk": ["т.е.", "итн.", "сл.", "пр.", "т.н.", "др.", "сп.", "ул.", "бул.", "илј.", "ден."],
        "nb": ["f.eks.", "bl.a.", "dvs.", "ca.", "osv.", "pga.", "mht.", "evt.", "inkl.", "jf.", "iht.", "ifm.", "m.m.", "mv.", "o.l."],
        "nl": ["bijv.", "bv.", "o.a.", "d.w.z.", "m.a.w.", "i.p.v.", "t.o.v.", "m.b.t.", "i.v.m.", "ca.", "incl.", "evt.", "resp.", "enz.", "vs."],
        "ro": ["ex.", "aprox.", "cca.", "etc.", "ș.a.", "ş.a.", "resp.", "cf.", "vs.", "nr.", "art.", "alin.", "lit.", "cap.", "vol.", "pag."],
        "ru": ["т.е.", "т.д.", "т.п.", "т.к.", "т.н.", "др.", "пр.", "напр.", "см.", "ок.", "гг.", "ул.", "тыс.", "руб."],
        "sk": ["napr.", "t.j.", "tzn.", "atď.", "pod.", "tzv.", "resp.", "príp.", "porov.", "str.", "st.", "ul.", "hod."],
        "sl": ["npr.", "tj.", "itd.", "ipd.", "idr.", "oz.", "t.i.", "prim.", "gl.", "pribl.", "str.", "št.", "st.", "ul."],
        "sr": ["тј.", "нпр.", "итд.", "сл.", "др.", "тзв.", "уп.", "бр.", "стр.", "ул.", "бул.", "дин.", "хиљ.", "tj.", "npr.", "itd.", "sl.", "dr.", "tzv.", "up.", "br.", "str.", "ul.", "bul.", "din.", "hilj."],
        "sv": ["t.ex.", "bl.a.", "dvs.", "ca.", "osv.", "m.m.", "m.fl.", "p.g.a.", "pga.", "s.k.", "ev.", "inkl.", "resp.", "t.o.m.", "etc."],
        "uk": ["т.д.", "т.п.", "ін.", "под.", "напр.", "див.", "пор.", "зокр.", "т.зв.", "тис.", "грн.", "рр.", "ст.", "вул."],
    ]

    private static let openers = Set("([{„‚«‹¿¡\"'“‘")

    /// The token right before `lines` ends, as it is compared.
    static func lastToken(_ lines: String) -> String {
        let tail = lines.reversed().prefix { !$0.isWhitespace }.reversed()
        return String(tail.drop { openers.contains($0) }).lowercased()
    }

    /// True when `lines` (the text before the caret, trailing spaces and new
    /// lines already trimmed) ends on an abbreviation of `lang`.
    static func endsWithAbbrev(_ lines: String, lang: String) -> Bool {
        guard let set = byLang[lang] else { return false }
        return set.contains(lastToken(lines))
    }
}
