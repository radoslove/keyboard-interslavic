import Foundation

/// Offline word-by-word gloss for the app - the iOS twin of Android `Gloss.kt`
/// (3.9.39+), reading the SAME files (`gloss_<lang>.tsv` from the Polish
/// Wiktionary, `tools/build_gloss.py`, CC BY-SA 4.0).
///
/// A language other than Polish glosses INTO Polish (`Haus` -> `dom`); Polish
/// glosses into any language its entry has (`dom` -> `Haus`, `dům`, `дом`).
/// A gloss, not a translation: one word for one word, no grammar.
///
/// App only (11 MB, the extension's memory limit) and offline.
enum Gloss {
    private static var tables: [String: [String: String]] = [:]
    /// The further Polish glosses of a form of a language other than Polish
    /// (`evening`: `wieczór`, then `równy`), for the way into a third language.
    private static var more: [String: [String: [String]]] = [:]
    private static let lock = NSLock()

    static func url(_ lang: String) -> URL? { Bundle.main.url(forResource: "gloss_\(lang)", withExtension: "tsv") }

    static func has(_ lang: String) -> Bool { url(lang) != nil }

    /// The three apostrophes as ONE sign when matching (owner 261210, variant
    /// C; Android `Gloss.key`): `'`, the typographic `’` and the modifier
    /// letter `ʼ`. Only the KEY is folded: what was typed and what the data
    /// says are shown as they are.
    static func key(_ s: String) -> String {
        s.contains("\u{2019}") || s.contains("\u{02BC}")
            ? s.replacingOccurrences(of: "\u{2019}", with: "'").replacingOccurrences(of: "\u{02BC}", with: "'") : s
    }
    private static let apostrophes: Set<Character> = ["'", "\u{2019}", "\u{02BC}"]
    /// Languages whose apostrophe is a letter of the word (`з'ява`), never a cut.
    private static let inWord: Set<String> = ["uk", "be"]

    /// [text] cut into words and what stands between them: (piece, is a word).
    /// Letters joined by an apostrophe are one word (`м’ясо`, not `м` + `ясо`)
    /// in Ukrainian and Belarusian, and elsewhere when [known] knows the whole
    /// (`don't` stays `don` + `t` otherwise, as before). Android `Gloss.words`.
    static func tokens(_ text: String, lang: String, known: (String) -> Bool) -> [(String, Bool)] {
        var out: [(String, Bool)] = [], word = "", gap = ""
        func gapAdd(_ s: String) { gap += s }
        func flush() {
            guard !word.isEmpty else { return }
            if !gap.isEmpty { out.append((gap, false)); gap = "" }
            if !word.contains(where: { apostrophes.contains($0) }) || inWord.contains(lang) || known(word) {
                out.append((word, true))
            } else {
                var run = ""
                for ch in word {
                    if ch.isLetter { run.append(ch) }
                    else { if !run.isEmpty { out.append((run, true)); run = "" }; out.append((String(ch), false)) }
                }
                if !run.isEmpty { out.append((run, true)) }
            }
            word = ""
        }
        let chars = Array(text)
        for (i, ch) in chars.enumerated() {
            if ch.isLetter { word.append(ch) }
            else if apostrophes.contains(ch), !word.isEmpty, word.last!.isLetter,
                    i + 1 < chars.count, chars[i + 1].isLetter { word.append(ch) }
            else { flush(); gapAdd(String(ch)) }
        }
        flush()
        if !gap.isEmpty { out.append((gap, false)) }
        // Neighbouring gaps (a cut apostrophe beside a space) as one piece.
        var merged: [(String, Bool)] = []
        for p in out {
            if !p.1, let last = merged.last, !last.1 { merged[merged.count - 1].0 += p.0 } else { merged.append(p) }
        }
        return merged
    }

    /// Every form -> its line's gloss; the first line wins. Slow the first time
    /// (hundreds of thousands of forms): call it off the main thread.
    static func table(_ lang: String) -> [String: String] {
        lock.lock(); defer { lock.unlock() }
        if let t = tables[lang] { return t }
        var m: [String: String] = [:], folded: [String: String] = [:], rest: [String: [String]] = [:]
        // Thai is a language to learn, not a keyboard one: its Polish -> Thai
        // rows are a file of their own (`tools/build_gloss_th.py`), read into
        // the Polish table, where every language meets.
        // `pl_th_en`: more Thai through the English Wiktionary's translation
        // tables (`tools/build_gloss_th_en.py`), after the Polish Wiktionary's own.
        // `pl_th_checked`: the commonest words no dictionary has Thai for,
        // proposed by a model and kept only where the Thai word's own entry
        // confirms the meaning (`tools/build_gloss_th_checked.py`).
        for u in ([url(lang)] + (lang == "pl" ? [url("pl_th"), url("pl_th_checked"), url("pl_th_en")] : [])).compactMap({ $0 }) {
            guard let text = try? String(contentsOf: u, encoding: .utf8) else { continue }
            text.enumerateLines { line, _ in
                guard let tab = line.firstIndex(of: "\t"), tab != line.startIndex else { return }
                let v = String(line[line.index(after: tab)...])
                let forms = line[..<tab].split(separator: " ").map { key(String($0)) }
                for k in forms where !k.isEmpty {
                    // Polish: a form under several entries keeps all their translations.
                    if let old = m[k] {
                        if lang == "pl" { m[k] = old + "|" + v }
                        else if old != v, (rest[k]?.count ?? 0) < 3 { rest[k, default: []].append(v) }
                    } else { m[k] = v }
                }
                // Without diacritics too (`duzy` finds `duży`); a real spelling wins.
                for k in forms {
                    let f = fold(k)
                    if f != k, !f.isEmpty, folded[f] == nil { folded[f] = v }
                }
            }
        }
        for (k, v) in folded where m[k] == nil { m[k] = v }
        tables[lang] = m
        more[lang] = rest
        return m
    }

    /// [w] of [from] in [to] through Polish, where every language meets: the
    /// first Polish gloss whose entry has a word in [to]. One gloss only was
    /// tried before, so a word stayed untranslated wherever that gloss had no
    /// word (`evening` -> `równy` has no Thai; iPhone 13, 261204).
    static func through(_ from: String, _ w: String, to: String) -> String? {
        let tFrom = table(from), tPl = table("pl")
        guard let first = word(tFrom, w, from: from, to: "pl") else { return nil }
        lock.lock(); let rest = more[from]?[key(w.lowercased())] ?? []; lock.unlock()
        for pl in [first] + rest {
            let ps = pieces(tPl, pl, from: "pl", to: to)
            if !ps.contains(where: { !$0.1 && $0.0.contains { $0.isLetter } }) { return ps.map(\.0).joined() }
        }
        return nil
    }

    /// `duży` -> `duzy`, `Straße` -> `Strasse`, `ł` -> `l`.
    static func fold(_ s: String) -> String {
        var out = ""
        for ch in s.decomposedStringWithCanonicalMapping.unicodeScalars {
            if ch.properties.generalCategory == .nonspacingMark { continue }
            switch ch {
            case "ł": out += "l"
            case "Ł": out += "L"
            case "ß": out += "ss"
            case "đ": out += "d"
            case "Đ": out += "D"
            default: out.unicodeScalars.append(ch)
            }
        }
        return out
    }

    /// The languages [from] can be glossed into: Polish into every keyboard
    /// language its Wiktionary has, alphabetical (Android 3.11.10), the others into Polish.
    static func targets(_ from: String, enabled: [String]) -> [String] {
        guard has(from) else { return [] }
        guard from == "pl" else { return ["pl"] }
        return ["be", "bg", "bs", "cs", "da", "de", "en", "es", "fr", "hr", "it", "mk", "nb", "nl", "ro",
                "ru", "sk", "sl", "sr", "sv", "th", "uk"].filter(has)
    }

    /// The keyboard's ticked languages (the keyboard writes them to the group).
    static var enabled: [String] { Shared.store.stringArray(forKey: "languages") ?? ["isv"] }

    /// The language a [from] word is glossed into: Polish for every other
    /// language, and for Polish the target last chosen in ✎ (Android `Learn.target`).
    static func target(_ from: String) -> String? {
        let ts = targets(from, enabled: enabled)
        let chosen = UserDefaults.standard.string(forKey: "gloss_target_\(from)")
        return ts.first { $0 == chosen } ?? ts.first { enabled.contains($0) && $0 != from } ?? ts.first
    }

    /// The gloss of one word for the learning cards, or nil. Loads the table:
    /// off the main thread.
    static func lookup(_ lang: String, _ w: String) -> String? {
        guard let to = target(lang), has(lang) else { return nil }
        return word(table(lang), w, from: lang, to: to)
    }

    /// One word of [lang] into [to], whatever the pair: the Polish entry is the
    /// key every language meets at (`Haus` -> `dom` -> `дім`), as in ✎
    /// (owner 261202: the learning cards went into Polish only).
    static func lookup(_ lang: String, _ w: String, to: String) -> String? {
        guard to != lang, has("pl") else { return nil }
        if lang == "pl" { return word(table("pl"), w, from: "pl", to: to) }
        guard has(lang), let pl = word(table(lang), w, from: lang, to: "pl") else { return nil }
        if to == "pl" { return pl }
        if let g = word(table("pl"), pl, from: "pl", to: to) { return g }
        if let g = through(lang, w, to: to) { return g }
        // `dom, budynek`: the first word of the Polish gloss.
        let first = pl.components(separatedBy: CharacterSet.letters.inverted).first { !$0.isEmpty } ?? ""
        return first.isEmpty || first == pl ? nil : word(table("pl"), first, from: "pl", to: to)
    }

    /// German has no inflection tables in this source: a few endings are cut.
    private static let deEndings = ["en", "er", "es", "em", "e", "n", "s", "st", "t"]

    private static func cap(_ s: String) -> String { s.prefix(1).uppercased() + s.dropFirst() }

    private static func find(_ t: [String: String], _ word: String, _ from: String) -> String? {
        let word = key(word)
        let low = word.lowercased()
        if from == "de" {
            for k in [word, cap(low), low, fold(word)] { if let v = t[k] { return v } }
            for e in deEndings where low.count > e.count + 2 && low.hasSuffix(e) {
                let stem = String(low.dropLast(e.count))
                if let v = t[stem] ?? t[cap(stem)] { return v }
            }
            return nil
        }
        if let v = t[low] ?? t[fold(low)] { return v }
        // These tables hold dictionary forms only: an inflected word finds its
        // entry by its ending (`raskt` -> `rask`, `houses` -> `house`,
        // `making` -> `make`), longest ending first (owner 261205).
        for e in endings[from] ?? [] where low.count > e.count + 2 && low.hasSuffix(e) {
            let stem = String(low.dropLast(e.count))
            // The stem with its -e first: `hoped` is `hope`, not `hop` (test review 261205).
            if let v = t[stem + "e"] ?? t[stem] { return v }
        }
        return nil
    }

    private static let endings: [String: [String]] = [
        "nb": ["ene", "ane", "ere", "est", "er", "en", "et", "te", "e", "t", "a", "s"],
        "en": ["ing", "ies", "’s", "'s", "d", "ed", "s", "es"],
        "nl": ["en", "er", "st", "e", "s", "t"],
        "es": ["es", "s"], "fr": ["es", "s", "e"], "it": ["i", "e"], "ro": ["ul", "le", "a"],
    ]

    /// One gloss for [word] in [to], or nil.
    static func word(_ t: [String: String], _ word: String, from: String, to: String) -> String? {
        guard let v = find(t, word, from) else { return nil }
        if from != "pl" { return v }
        for part in v.split(separator: "|") where part.hasPrefix("\(to)=") {
            return String(part.dropFirst(to.count + 1))
        }
        return nil
    }

    /// [text] in pieces, each with whether it was glossed: words not found stay
    /// as typed and are shown greyed, so nothing pretends to be a translation.
    static func pieces(_ t: [String: String], _ text: String, from: String, to: String) -> [(String, Bool)] {
        var out: [(String, Bool)] = []
        func flushWord(_ word: String) {
            let before = out.map(\.0).joined().trimmingCharacters(in: .whitespaces)
            if var g = Self.word(t, word, from: from, to: to) {
                let starts = before.isEmpty || ".!?\n".contains(before.last!)
                // A capital only where a sentence starts (`Das Haus` -> `To dom`).
                if starts && word.first!.isUppercase { g = cap(g) }
                else if from == "de" { g = g.prefix(1).lowercased() + g.dropFirst() }
                out.append((g, true))
            } else {
                out.append((word, false))
            }
        }
        for (p, isWord) in tokens(text, lang: from, known: { Self.word(t, $0, from: from, to: to) != nil }) {
            if isWord { flushWord(p) } else { out.append((p, true)) }
        }
        return out
    }
}
