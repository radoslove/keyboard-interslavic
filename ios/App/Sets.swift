import Foundation

/// Ready word sets for the learning tab - Android `Sets.kt` (3.10.18), reading
/// the SAME table (`android-app/.../assets/learn_sets.tsv`): a column per
/// language, so one set serves every language as the word and every other one
/// as its translation. A row whose id starts with `#` is the set's own name.
/// A set taken into learning becomes an ordinary category of cards.
enum Sets {
    struct Row { let set: String, id: String, cells: [String: String] }

    /// `learn_sets.tsv`, then `learn_sets_th.tsv`: the Thai writing course,
    /// a set per stage (tools/build_th_course_sets.py), each table with its
    /// own header row.
    private static let rows: [Row] = table("learn_sets") + table("learn_sets_th")

    private static func table(_ name: String) -> [Row] {
        guard let u = Bundle.main.url(forResource: name, withExtension: "tsv"),
              let text = try? String(contentsOf: u, encoding: .utf8) else { return [] }
        var lines = text.components(separatedBy: "\n")
        guard !lines.isEmpty else { return [] }
        let head = lines.removeFirst().trimmingCharacters(in: .newlines).components(separatedBy: "\t")
        return lines.compactMap { line in
            let f = line.trimmingCharacters(in: CharacterSet(charactersIn: "\r")).components(separatedBy: "\t")
            guard f.count >= 2 else { return nil }
            var cells: [String: String] = [:]
            for i in 2..<min(f.count, head.count) {
                let v = f[i].trimmingCharacters(in: .whitespaces)
                if !v.isEmpty { cells[head[i]] = v }
            }
            return Row(set: f[0], id: f[1], cells: cells)
        }
    }

    /// The sets that have words in [lang], in file order.
    static func names(_ lang: String) -> [String] {
        var seen = Set<String>()
        return rows.filter { !$0.id.hasPrefix("#") && $0.cells[lang] != nil }.map(\.set)
            .filter { seen.insert($0).inserted }
    }

    /// A set's name in the screen language, else English.
    static func title(_ set: String) -> String {
        guard let r = rows.first(where: { $0.set == set && $0.id.hasPrefix("#") }) else { return set }
        // Serbian Cyrillic has no column: the Latin name, converted (the topics
        // stood in Latin on an otherwise Cyrillic screen, simulator 261118).
        if Ui.current == "sr-Cyrl", let sr = r.cells["sr"] { return Scripts.convert(sr, .cyrillic, "sr") }
        return r.cells[Ui.current] ?? r.cells["en"] ?? set
    }

    /// [name] in the screen's language, when it is a set's name in any language.
    static func titleNow(_ name: String) -> String {
        guard !name.isEmpty, let r = rows.first(where: { $0.id.hasPrefix("#") && $0.cells.values.contains(name) }) else { return name }
        return title(r.set)
    }

    /// The set's words in [lang], each with its translation in [target].
    static func words(_ set: String, _ lang: String, _ target: String) -> [(String, String)] {
        // The stages of the Thai course are sets for learning Thai only: with
        // another pair they would be Polish words with English answers.
        if set.hasPrefix("thk"), target != "th", lang != "th" { return [] }
        return rows.filter { $0.set == set && !$0.id.hasPrefix("#") }.compactMap { r in
            guard let w = r.cells[lang] else { return nil }
            // Thai has a few words only: no English standing in for it.
            if target == "th" { return r.cells[target].map { (w, $0) } }
            return (w, r.cells[target] ?? r.cells["en"] ?? "")
        }
    }

    // MARK: one key for every language (owner 261202)
    //
    // A row's id (`hello`) is the key: a card taken from a set is that row
    // seen from one language, so its translation and its hint follow the
    // language chosen on the right wheel NOW, not the one it was taken with.

    /// A word can stand in two sets ("four" in Numbers and in a Thai stage):
    /// the row that has a word in [target] goes first.
    private static func row(_ lang: String, _ word: String, _ target: String? = nil) -> Row? {
        let all = rows.filter { !$0.id.hasPrefix("#") && $0.cells[lang] == word }
        return all.first { target.map($0.cells.keys.contains) ?? true } ?? all.first
    }

    /// The translation of a set's word into [target], or nil when the card is
    /// not a set's word, has the learner's own translation, or the row has no
    /// word in [target].
    static func live(_ lang: String, _ word: String, own: String, to target: String) -> String? {
        guard let r = row(lang, word, target), own.isEmpty || r.cells.values.contains(own) else { return nil }
        return r.cells[target]
    }

    /// The hint of a card: a set's word keeps the reading of whichever side has
    /// one (Thai), the learner's own example stays as written.
    static func liveHint(_ lang: String, _ word: String, ex: String, to target: String) -> String {
        guard let r = row(lang, word, target) else { return ex }
        let readings = r.cells.filter { $0.key.hasSuffix("_rtgs") }
        guard ex.isEmpty || readings.values.contains(ex) else { return ex }
        return r.cells[lang + "_rtgs"] ?? r.cells[target + "_rtgs"] ?? ""
    }

    /// Whether [text] is the reading a set gave the card, not the learner's own example.
    static func isReading(_ lang: String, _ word: String, _ text: String) -> Bool {
        rows.contains { r in
            !r.id.hasPrefix("#") && r.cells[lang] == word
                && r.cells.contains { $0.key.hasSuffix("_rtgs") && $0.value == text }
        }
    }

    /// A word's reading in Latin letters, where the set has one (Thai: the
    /// `th_rtgs` column): the card's hint, shown before the answer.
    static func readings(_ set: String, _ lang: String, _ target: String) -> [String: String] {
        var out: [String: String] = [:]
        for r in rows where r.set == set && !r.id.hasPrefix("#") {
            guard let w = r.cells[lang] else { continue }
            if let h = r.cells[lang + "_rtgs"] ?? r.cells[target + "_rtgs"] { out[w] = h }
        }
        return out
    }

    /// The language a set's words are translated into - Android `Learn.target`:
    /// Polish for every other language, for Polish the target chosen in ✎.
    static func target(_ lang: String) -> String {
        // Thai is a language of the sets only (no gloss table): chosen on the
        // learning wheel, it is kept under the same key as the other targets.
        // The right learning wheel holds every language for every language
        // (owner 261202): the one chosen there wins.
        if let c = UserDefaults.standard.string(forKey: "learn_target_" + lang), c != lang, !c.isEmpty { return c }
        let t = lang == "pl" ? (Gloss.target("pl") ?? "en") : "pl"
        return t != lang ? t : (lang == "en" ? "pl" : "en")
    }
}
