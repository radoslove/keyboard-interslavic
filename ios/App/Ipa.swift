import Foundation

/// Pronunciation in the International Phonetic Alphabet - one notation for
/// every language, so it is learned once (owner 261203). The data are files of
/// their own beside the gloss tables (`tools/build_ipa.py`, Polish Wiktionary,
/// CC BY-SA 4.0): `ipa_<lang>.tsv` holds exact words only, a form never
/// borrows its lemma's pronunciation, and a word the source does not have
/// stays without one - nothing is guessed here.
///
/// App only, as the gloss tables (the keyboard extension's memory limit).
enum Ipa {
    static let label = "IPA"

    private static var tables: [String: [String: String]] = [:]
    private static let lock = NSLock()

    private static func table(_ lang: String) -> [String: String] {
        lock.lock(); defer { lock.unlock() }
        if let t = tables[lang] { return t }
        var m: [String: String] = [:]
        if let u = Bundle.main.url(forResource: "ipa_\(lang)", withExtension: "tsv"),
           let text = try? String(contentsOf: u, encoding: .utf8) {
            text.enumerateLines { line, _ in
                guard let tab = line.firstIndex(of: "\t") else { return }
                m[String(line[..<tab])] = String(line[line.index(after: tab)...])
            }
        }
        tables[lang] = m
        return m
    }

    /// The pronunciation of [word] in [lang], or nil.
    static func of(_ lang: String, _ word: String) -> String? {
        let t = table(lang)
        if lang == "de" { return t[word] ?? t[word.prefix(1).uppercased() + word.dropFirst()] ?? t[word.lowercased()] }
        return t[word.lowercased()]
    }

    /// [text] of [lang] word by word in IPA; a word without a pronunciation
    /// stays as written, so nothing pretends to be one.
    static func convert(_ text: String, _ lang: String) -> String {
        var out = "", word = ""
        func flush() {
            guard !word.isEmpty else { return }
            out += of(lang, word) ?? word
            word = ""
        }
        for ch in text {
            if ch.isLetter || ch.unicodeScalars.allSatisfy({ $0.properties.generalCategory == .nonspacingMark }) {
                word.append(ch)
            } else { flush(); out.append(ch) }
        }
        flush()
        return out
    }

    /// The signs to learn, each with example words: (sign, [(lang, word, ipa)]).
    private static let signs: [(String, [(String, String, String)])] = {
        guard let u = Bundle.main.url(forResource: "ipa_signs", withExtension: "tsv"),
              let text = try? String(contentsOf: u, encoding: .utf8) else { return [] }
        var out: [(String, [(String, String, String)])] = []
        text.enumerateLines { line, _ in
            let f = line.components(separatedBy: "\t")
            guard f.count == 2, !f[0].isEmpty else { return }
            let ex: [(String, String, String)] = f[1].components(separatedBy: "|").compactMap { p in
                guard let eq = p.firstIndex(of: "="), let colon = p.lastIndex(of: ":"), eq < colon else { return nil }
                return (String(p[..<eq]), String(p[p.index(after: eq)..<colon]), String(p[p.index(after: colon)...]))
            }
            if !ex.isEmpty { out.append((f[0], ex)) }
        }
        return out
    }()

    /// How a sign sounds, written in ordinary letters - the way pinyin stands
    /// under a Chinese character (owner 261203: example words under the signs
    /// read as random words). Approximate on purpose: (Polish spelling,
    /// English spelling). The exact sound is the one heard on a tap.
    private static let plain: [String: (String, String)] = [
        // No words under a sign (owner 261203): the stress marks and the length
        // mark are shown on a vowel instead - stressed, half-stressed, long.
        "ˈ": ("á", "á"), "ˌ": ("à", "à"), "ː": ("aa", "aa"),
        "ɛ": ("e", "e"), "ə": ("e/y", "uh"), "ɔ": ("o", "aw"), "ɪ": ("y", "i"), "ʊ": ("u", "u"),
        "ɨ": ("y", "ih"), "y": ("ü", "ü"), "ɐ": ("a", "a"), "æ": ("a/e", "a"), "ʌ": ("a", "u"),
        "ɑ": ("a", "ah"), "ɒ": ("o", "o"), "ø": ("ö", "ö"), "œ": ("ö", "ö"), "ʏ": ("ü", "ü"),
        "ɔ̃": ("ą", "on"), "ɛ̃": ("ę", "en"), "ɑ̃": ("an", "an"), "ã": ("an", "an"), "ĩ": ("in", "in"),
        "ɪ̯": ("j", "y"), "i̯": ("j", "y"), "ʊ̯": ("ł", "w"), "ɐ̯": ("a", "a"),
        "j": ("j", "y"), "ʲ": ("-i-", "-y-"), "ɡ": ("g", "g"), "ŋ": ("ng", "ng"), "ɲ": ("ń", "ny"),
        "n̩": ("n", "n"), "l̩": ("l", "l"), "ʔ": ("’", "’"),
        "ʃ": ("sz", "sh"), "ʒ": ("ż", "zh"), "ɕ": ("ś", "sh’"), "ç": ("ch’", "hy"), "x": ("ch", "kh"),
        "ɣ": ("gh", "gh"), "θ": ("th", "th"), "ð": ("dh", "dh"), "β": ("b/w", "b/v"), "ʋ": ("w", "v/w"),
        "t͡s": ("c", "ts"), "t͡ʃ": ("cz", "ch"), "t͡ɕ": ("ć", "ch’"), "d͡ʒ": ("dż", "j"), "c": ("ki", "ky"),
        "ʁ": ("r", "r"), "ʀ": ("r", "r"), "ɾ": ("r", "r"), "ɹ": ("r", "r"),
    ]

    /// Polish spelling for a Polish screen or a Polish phone, English otherwise.
    /// The screen's language decides, not the phone's (owner 261205: an
    /// English screen spelt sounds with Polish letters on a Polish phone).
    static var polish: Bool { Ui.current == "pl" }
    static func plain(_ sign: String) -> String? {
        guard let p = plain[sign] else { return nil }
        return polish ? p.0 : p.1
    }

    private static func answer(_ sign: String, _ ex: [(String, String, String)], sound: String) -> String {
        var prefer: [String] = []
        for l in [Ui.current, AppLangs.current, "pl", "en", "de", "fr", "es", "it"] where !prefer.contains(l) {
            prefer.append(l)
        }
        let sorted = ex.sorted { (prefer.firstIndex(of: $0.0) ?? 99) < (prefer.firstIndex(of: $1.0) ?? 99) }
        // A sign with a recording of its own is answered by the sound, heard
        // when the card turns; words stand only where there is no recording
        // (owner 261205: `ʀ` answered with "de: Anfrage").
        // No word at all (owner 261205, twice): a sign is its sound.
        return sound
        let words = sorted.prefix(3).map { "\($0.0): \($0.1) [\($0.2)]" }.joined(separator: " · ")
        return [sound, words].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    /// Cards: the sign on the front; on the back how it sounds in ordinary
    /// letters, then up to three words it sounds in - the screen's language
    /// first (`ʃ` -> "sz · pl: już [juʃ] · en: she [ʃɪ] · de: ...").
    /// [sound] writes the sound of a sign in the letters of the script learned from.
    static func cards(_ sound: (String) -> String) -> [(String, String)] {
        signs.map { s in (s.0, answer(s.0, s.1, sound: sound(s.0))) }
    }

    /// The answer of today for an IPA card taken earlier (its stored answer
    /// holds the bracketed word of an example).
    static func answer(_ sign: String, stored: String) -> String? {
        guard stored.contains("[") else { return nil }
        // A card of a sign the list no longer has still showed its old words.
        guard let s = signs.first(where: { $0.0 == sign }) else { return "" }
        // Ordinary letters taken in another script (runes -> IPA) stay in it.
        let first = stored.components(separatedBy: " · ").first ?? ""
        return answer(s.0, s.1, sound: Alphabets.written(first) ? first : "")
    }

    /// The first example of a sign, to be heard: (language, word).
    static func example(_ sign: String) -> (String, String)? {
        guard let s = signs.first(where: { $0.0 == sign }) else { return nil }
        var prefer: [String] = []
        for l in [Ui.current, AppLangs.current, "pl", "en", "de", "fr", "es", "it"] where !prefer.contains(l) { prefer.append(l) }
        // Only a word the phone has a voice for: one in a language without
        // a voice was a silent tap.
        let e = s.1.filter { Speak.can($0.0) }
            .min { (prefer.firstIndex(of: $0.0) ?? 99) < (prefer.firstIndex(of: $1.0) ?? 99) }
        return e.map { ($0.0, $0.1) }
    }
}

/// Thai words in Latin letters (`tools/build_roman_th.py`, English Wiktionary,
/// CC BY-SA 4.0): the line with tone marks and doubled long vowels
/// (`sà-wàt-dii`) and the Royal Institute's line without them (`sa-wat-di`).
/// Named by what it shows, not after any publisher's system.
enum ThaiRoman {
    static let label = "àâá"

    private static let table: [String: (String, String)] = {
        guard let u = Bundle.main.url(forResource: "roman_th", withExtension: "tsv"),
              let text = try? String(contentsOf: u, encoding: .utf8) else { return [:] }
        var m: [String: (String, String)] = [:]
        text.enumerateLines { line, _ in
            let f = line.components(separatedBy: "\t")
            if f.count == 3 { m[f[0]] = (f[1], f[2]) }
        }
        return m
    }()

    /// With tones and length, else the plain line, else nil.
    static func of(_ word: String) -> String? {
        guard let r = table[word] else { return nil }
        return r.0.isEmpty ? (r.1.isEmpty ? nil : r.1) : r.0
    }

    /// Thai [text] word by word in Latin letters; a word not found stays.
    static func convert(_ text: String) -> String {
        var out = "", word = ""
        func flush() {
            guard !word.isEmpty else { return }
            out += of(word) ?? word
            word = ""
        }
        for ch in text {
            if ch.unicodeScalars.contains(where: { (0x0E00...0x0E7F).contains($0.value) }) { word.append(ch) }
            else { flush(); out.append(ch) }
        }
        flush()
        return out
    }
}
