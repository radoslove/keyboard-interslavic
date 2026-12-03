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

    /// Cards: the sign on the front, on the back up to three words it sounds
    /// in - the screen's language first, then the one typed, then the big
    /// ones (`ʃ` -> "pl: już [juʃ] · en: she [ʃɪ] · de: ...").
    static var cards: [(String, String)] {
        var prefer: [String] = []
        for l in [Ui.current, AppLangs.current, "pl", "en", "de", "fr", "es", "it"] where !prefer.contains(l) {
            prefer.append(l)
        }
        return signs.map { sign, ex in
            let sorted = ex.sorted { (prefer.firstIndex(of: $0.0) ?? 99) < (prefer.firstIndex(of: $1.0) ?? 99) }
            return (sign, sorted.prefix(3).map { "\($0.0): \($0.1) [\($0.2)]" }.joined(separator: " · "))
        }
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
