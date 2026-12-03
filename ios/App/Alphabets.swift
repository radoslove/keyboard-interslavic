import Foundation

/// The keyboard's own script and Morse conversion (`Keyboard/Script.swift`,
/// `Keyboard/Morse.swift`, compiled into the app too) reads the language from
/// `Layout.language`. The app has no keyboard layout, so it names the language
/// here before each conversion.
enum Layout {
    static var language = "isv"
}

/// The scripts a language offers, Morse last - Android `Script.choices`.
enum Scripts {
    enum Choice: Hashable {
        case script(Script.Mode), runes(Runes.Row), morse, thai, ipa, tones
        var name: String {
            switch self {
            case .script(let m): return Script.label(m)
            case .runes(let r): return Runes.label(r)
            case .morse: return Script.morseLabel
            case .thai: return Thai.label
            case .ipa: return Ipa.label
            case .tones: return ThaiRoman.label
            }
        }
    }

    static func choices(_ lang: String) -> [Choice] {
        Script.offered(lang).map { .script($0) }
            + Runes.rows(lang).map { .runes($0) }
            + (Morse.has(lang) ? [.morse] : [])
    }

    /// [latin] in script [m] of [lang]: a word card read in Cyrillic or Glagolitic.
    static func convert(_ latin: String, _ m: Script.Mode, _ lang: String) -> String {
        Layout.language = lang
        return Script.convert(latin, m)
    }
}

/// Alphabet sets - Android `Alphabets` (`Sets.kt`, 3.10.30): the letters of a
/// language shown in another of its scripts (Interslavic in Cyrillic and
/// Glagolitic, Polish in Glagolitic, Serbian in Cyrillic, Norwegian in both rune
/// rows, every language with a Morse table in Morse), the letter itself as the answer. Built from the
/// keyboard's own conversion, so nothing is stored.
enum Alphabets {
    private static let letters: [String: String] = [
        "isv": "a b c č ć d dž đ e ě f g h i j k l lj m n nj o p r s š t u v y z ž",
        "pl": "a ą b c ć d e ę f g h i j k l ł m n ń o ó p r s ś t u w y z ź ż",
        "cs": "a á b c č d ď e é ě f g h i í j k l m n ň o ó p r ř s š t ť u ú ů v y ý z ž",
        "sk": "a á ä b c č d ď e é f g h i í j k l ĺ ľ m n ň o ó ô p r ŕ s š t ť u ú v y ý z ž",
        "sl": "a b c č d e f g h i j k l m n o p r s š t u v z ž",
        "hr": "a b c č ć d dž đ e f g h i j k l lj m n nj o p r s š t u v z ž",
        "bs": "a b c č ć d dž đ e f g h i j k l lj m n nj o p r s š t u v z ž",
        "sr": "a b c č ć d dž đ e f g h i j k l lj m n nj o p r s š t u v z ž",
        "en": "a b c d e f g h i j k l m n o p q r s t u v w x y z",
        "nb": "a b c d e f g h i j k l m n o p q r s t u v w x y z æ ø å",
        "de": "a ä b c d e f g h i j k l m n o ö p q r s ß t u ü v w x y z",
        "es": "a b c d e f g h i j k l m n ñ o p q r s t u v w x y z",
        "it": "a b c d e f g h i l m n o p q r s t u v z",
        "fr": "a à b c ç d e é è f g h i j k l m n o p q r s t u v w x y z",
        "nl": "a b c d e f g h i j k l m n o p q r s t u v w x y z",
        "ro": "a ă â b c d e f g h i î j k l m n o p q r s ș t ț u v w x y z",
        "ru": "а б в г д е ё ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ы ь э ю я",
        "uk": "а б в г ґ д е є ж з и і ї й к л м н о п р с т у ф х ц ч ш щ ь ю я",
        "bg": "а б в г д е ж з и й к л м н о п р с т у ф х ц ч ш щ ъ ь ю я",
    ]

    /// A name that needs no translation: "ABC → ⰀⰁⰂ".
    static func title(_ lang: String, _ c: Scripts.Choice) -> String {
        Script.label(Script.offered(lang)[0]) + " → " + c.name
    }

    /// Every script [lang] can be written in, its own first.
    /// For learning, both rune rows are offered to every language written in
    /// Latin letters (owner 261118), not only Norwegian as on the keyboard:
    /// a letter with an accent takes its base letter's rune (č -> ᛍ).
    static func scripts(_ lang: String) -> [Scripts.Choice] {
        guard let ls = letters[lang] else { return [] }
        var out = Scripts.choices(lang)
        let latin = ls.unicodeScalars.contains { (97...122).contains($0.value) }
        // All four rune rows, oldest first, before Morse - also for English
        // and Norwegian, which type in only some of them (Android 3.12.94).
        if latin {
            out.removeAll { if case .runes = $0 { return true }; return false }
            let at = out.firstIndex(of: .morse) ?? out.count
            out.insert(contentsOf: Runes.Row.allCases.map { .runes($0) }, at: at)
        }
        // Thai: an alphabet to learn only, no keyboard yet, so last, after
        // Morse, whatever the language (owner 261202).
        out.append(.thai)
        // IPA: the pronunciation alphabet, learned once for every language.
        out.append(.ipa)
        return out
    }

    /// Letter [l] of [lang] in script [c]; nil when the script has no sign for it.
    private static func render(_ l: String, _ c: Scripts.Choice, _ lang: String) -> String? {
        let f: String?
        switch c {
        case .script(let m): f = m == Script.offered(lang)[0] ? l : Scripts.convert(l, m, lang)
        case .runes(let r): f = l.count == 1 ? String(Runes.rune(l.first!, r)) : nil
        case .morse: f = l.count == 1 ? Morse.code(l.first!, lang) : nil
        case .thai, .ipa, .tones: f = nil
        }
        guard let s = f, !s.trimmingCharacters(in: .whitespaces).isEmpty else { return nil }
        return s
    }

    /// "ABC → ⰀⰁⰂ", from any script to any other.
    static func title(_ from: Scripts.Choice, _ to: Scripts.Choice) -> String { from.name + " → " + to.name }

    /// Cards from script [from] to [to]: the letter in [to] on the front, in
    /// [from] as the answer. One answer per sign, never "o / å" (owner
    /// 261129): a rune shared by several letters answers with the letter the
    /// keyboard reads it back as (young ᚬ = o, ᛁ = i), any other shared sign
    /// with its first letter. Android `Sets.pair`.
    static func pair(_ lang: String, _ from: Scripts.Choice, _ to: Scripts.Choice) -> [(String, String)] {
        // Thai is no transliteration of the language's letters: its own table,
        // read one way only (five consonants sound `kh`), so from Latin alone.
        if to == .thai { return from == .script(.latin) ? Thai.cards : [] }
        // IPA too: signs with words they sound in, not letters of [lang].
        if to == .ipa { return from == .script(.latin) ? Ipa.cards : [] }
        guard from != to, let ls = letters[lang]?.split(separator: " ").map(String.init) else { return [] }
        var order: [String] = [], by: [String: String] = [:]
        var row: Runes.Row?
        if case .runes(let r) = to { row = r }
        // A letter with an accent that only borrows its base letter's sign
        // (runes: ą = ᛆ as a) is left out: "ᛆ a", not "ᛆ a / ą". One with a
        // sign of its own (Morse ą, the Glagolitic ć) stays. Android 3.11.33.
        func base(_ l: String) -> String {
            if l == "ł" { return "l" }
            if l == "đ" { return "d" }
            return String(String.UnicodeScalarView(l.decomposedStringWithCanonicalMapping.unicodeScalars.prefix(1)))
        }
        for l in ls {
            guard let f = render(l, to, lang) else { continue }
            let bl = base(l)
            if bl != l, ls.contains(bl), render(bl, to, lang) == f { continue }
            guard let b = render(l, from, lang), f != b else { continue }
            let back = row.map { Runes.decodeLossy(f, $0) }
            if by[f] == nil { order.append(f); by[f] = b }
            else if let back, back != f, back == l { by[f] = b }
        }
        return order.map { ($0, by[$0]!) }
    }

    /// For [lang]: (title, [(letter in the other script, letter)]) per script.
    static func sets(_ lang: String) -> [(String, [(String, String)])] {
        guard let ls = letters[lang]?.split(separator: " ").map(String.init) else { return [] }
        let native = Scripts.Choice.script(Script.offered(lang)[0])
        return Scripts.choices(lang).filter { $0 != native }.compactMap { c in
            // Runes: several letters can share one rune (younger futhark: e i j
            // are all ᛁ), so one card per rune, its letters together as the answer.
            if case .runes(let r) = c {
                var order: [String] = [], by: [String: [String]] = [:]
                for l in ls where l.count == 1 {
                    let f = String(Runes.rune(l.first!, r))
                    guard f != l else { continue }
                    if by[f] == nil { order.append(f) }
                    by[f, default: []].append(l)
                }
                let cards = order.map { ($0, by[$0]!.joined(separator: " / ")) }
                return cards.isEmpty ? nil : (title(lang, c), cards)
            }
            var seen = Set<String>()
            let cards: [(String, String)] = ls.compactMap { l in
                let front: String?
                switch c {
                case .morse: front = l.count == 1 ? Morse.code(l.first!, lang) : nil
                case .script(let m): front = Scripts.convert(l, m, lang)
                case .runes, .thai, .ipa, .tones: front = nil
                }
                // A letter whose code is its base letter's (Morse č = c) would
                // make the same card twice: the first one keeps it.
                guard let f = front, !f.trimmingCharacters(in: .whitespaces).isEmpty, f != l,
                      seen.insert(f).inserted else { return nil }
                return (f, l)
            }
            return cards.isEmpty ? nil : (title(lang, c), cards)
        }
    }
}

/// The Thai alphabet as cards to learn: sign -> sound and name. Not a script
/// of any keyboard language, so it has a table of its own instead of a
/// conversion. Names are the Unicode character names (block Thai), the sound
/// of a consonant is the start of its name, i.e. its value at the start of a
/// syllable. Generated from the Unicode database, not typed by hand; not yet
/// checked against a second source or by a reader of Thai.
enum Thai {
    static let label = "กขค"

    /// The 44 consonants, in alphabet order (two of them, ฃ ฅ, are out of use).
    static let consonants: [(String, String, String)] = [
        ("ก", "k", "ko kai"), ("ข", "kh", "kho khai"), ("ฃ", "kh", "kho khuat"),
        ("ค", "kh", "kho khwai"), ("ฅ", "kh", "kho khon"), ("ฆ", "kh", "kho rakhang"),
        ("ง", "ng", "ngo ngu"), ("จ", "ch", "cho chan"), ("ฉ", "ch", "cho ching"),
        ("ช", "ch", "cho chang"), ("ซ", "s", "so so"), ("ฌ", "ch", "cho choe"),
        ("ญ", "y", "yo ying"), ("ฎ", "d", "do chada"), ("ฏ", "t", "to patak"),
        ("ฐ", "th", "tho than"), ("ฑ", "th", "tho nangmontho"), ("ฒ", "th", "tho phuthao"),
        ("ณ", "n", "no nen"), ("ด", "d", "do dek"), ("ต", "t", "to tao"),
        ("ถ", "th", "tho thung"), ("ท", "th", "tho thahan"), ("ธ", "th", "tho thong"),
        ("น", "n", "no nu"), ("บ", "b", "bo baimai"), ("ป", "p", "po pla"),
        ("ผ", "ph", "pho phung"), ("ฝ", "f", "fo fa"), ("พ", "ph", "pho phan"),
        ("ฟ", "f", "fo fan"), ("ภ", "ph", "pho samphao"), ("ม", "m", "mo ma"),
        ("ย", "y", "yo yak"), ("ร", "r", "ro rua"), ("ล", "l", "lo ling"),
        ("ว", "w", "wo waen"), ("ศ", "s", "so sala"), ("ษ", "s", "so rusi"),
        ("ส", "s", "so sua"), ("ห", "h", "ho hip"), ("ฬ", "l", "lo chula"),
        ("อ", "", "o ang"), ("ฮ", "h", "ho nokhuk"),
    ]

    /// The vowel signs, each written with อ as its consonant, the way Thai
    /// primers show them: on the dotted circle ◌ the system font drew a second
    /// circle of its own under every sign above or below (simulator, 261202).
    static let vowels: [(String, String, String)] = [
        ("อะ", "a", "sara a"), ("อั", "a", "mai han-akat"), ("อา", "aa", "sara aa"),
        ("อำ", "am", "sara am"), ("อิ", "i", "sara i"), ("อี", "ii", "sara ii"),
        ("อึ", "ue", "sara ue"), ("อื", "uee", "sara uee"), ("อุ", "u", "sara u"),
        ("อู", "uu", "sara uu"), ("เอ", "e", "sara e"), ("แอ", "ae", "sara ae"),
        ("โอ", "o", "sara o"), ("ใอ", "ai", "sara ai maimuan"), ("ไอ", "ai", "sara ai maimalai"),
    ]

    /// The four tone marks, on อ too: a name only, the tone depends on the consonant.
    static let tones: [(String, String, String)] = [
        ("อ่", "", "mai ek"), ("อ้", "", "mai tho"), ("อ๊", "", "mai tri"),
        ("อ๋", "", "mai chattawa"),
    ]

    /// An everyday word for each sign, with its translations
    /// (`tools/build_th_signs.py`): sign -> (word, [lang: translation]).
    private static let examples: [Character: (String, [String: String])] = {
        guard let u = Bundle.main.url(forResource: "roman_th_signs", withExtension: "tsv"),
              let text = try? String(contentsOf: u, encoding: .utf8) else { return [:] }
        var m: [Character: (String, [String: String])] = [:]
        text.enumerateLines { line, _ in
            let f = line.components(separatedBy: "\t")
            guard f.count == 3, let sign = f[0].first else { return }
            var tr: [String: String] = [:]
            for p in f[2].components(separatedBy: "|") {
                if let eq = p.firstIndex(of: "=") { tr[String(p[..<eq])] = String(p[p.index(after: eq)...]) }
            }
            m[sign] = (f[1], tr)
        }
        return m
    }()

    /// "ไม่ mâi - nie" for the sign of a card (vowels and tones are written on อ).
    private static func example(_ shown: String) -> String? {
        let sign = shown.count > 1 ? shown.first { $0 != "อ" } : shown.first
        guard let sign, let (word, tr) = examples[sign] else { return nil }
        let ui = Ui.current == "sr-Cyrl" ? "sr" : Ui.current
        guard let meaning = tr[ui] ?? tr["en"] ?? tr["pl"] else { return nil }
        return [word, ThaiRoman.of(word), "– " + meaning].compactMap { $0 }.joined(separator: " ")
    }

    /// (sign, "kh · ไข่ kài – egg · kho khai"): the sound, a word the sign is
    /// in with what it means (owner 261203: not the name alone), then the
    /// sign's name. A sign with no sound of its own starts with the word.
    static var cards: [(String, String)] {
        (consonants + vowels + tones).map { s in
            (s.0, [s.1, example(s.0) ?? "", s.2].filter { !$0.isEmpty }.joined(separator: " · "))
        }
    }

    /// The answer of today for a Thai card taken earlier: its stored answer
    /// ends with the sign's name, whatever stood before it then.
    static func answer(_ sign: String, stored: String) -> String? {
        guard let s = (consonants + vowels + tones).first(where: { $0.0 == sign }), stored.hasSuffix(s.2) else { return nil }
        return [s.1, example(s.0) ?? "", s.2].filter { !$0.isEmpty }.joined(separator: " · ")
    }
}
