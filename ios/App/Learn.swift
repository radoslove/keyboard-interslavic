import Foundation

/// Spaced repetition for the app's learning tab - the iOS twin of Android
/// `Learn.kt` (3.9.44), with the SAME file shape (`learn.json`, key
/// `lang\tword`, fields `tr deck cat note ex reps ivl ease due`), so one day an
/// export from either phone reads on the other.
///
/// The cards are the words the user chose to LEARN - typed into the tab or
/// tapped under the writing box - not the `＋` words: those are words the
/// keyboard was missing, which the user usually knows. A `＋` word becomes a
/// card only when the user puts it there.
///
/// Three grades, a small SM-2: 0 "don't know" starts over and comes back in a
/// minute, 1 "so-so" grows slowly, 2 "know" multiplies by the ease.
///
/// App only: the keyboard extension never compiles this file (it lives in
/// `App/`, not `Shared/`). On-device only; nothing here touches the network.
enum Learn {

    struct Card: Identifiable, Equatable {
        let lang: String
        let word: String
        var tr = ""
        var deck = false
        var cat = ""
        var note = ""
        var ex = ""
        var reps = 0
        var ivl = 0.0          // days
        var ease = 2.5
        var due: Int64 = 0     // epoch ms; 0 = new, due now

        var id: String { Learn.key(lang, word) }
        var isNew: Bool { reps == 0 && due == 0 }
    }

    private static let day: Int64 = 86_400_000
    private static let minute: Int64 = 60_000

    static func key(_ lang: String, _ word: String) -> String { "\(lang)\t\(word)" }

    static func now() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    /// Next to the `＋` words: the App Group container, else the app's own files.
    private static var folder: URL {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Shared.group)
            ?? FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    }
    private static var file: URL { folder.appendingPathComponent("learn.json") }
    private static var logFile: URL { folder.appendingPathComponent("learn_log.tsv") }

    private static func load() -> [String: Card] {
        guard let data = try? Data(contentsOf: file),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: [String: Any]]
        else { return [:] }   // a broken file must not take the app down
        var out: [String: Card] = [:]
        for (k, o) in root {
            guard let t = k.firstIndex(of: "\t"), t != k.startIndex else { continue }
            var c = Card(lang: String(k[..<t]), word: String(k[k.index(after: t)...]))
            c.tr = o["tr"] as? String ?? ""
            c.deck = o["deck"] as? Bool ?? false
            c.cat = o["cat"] as? String ?? ""
            c.note = o["note"] as? String ?? ""
            c.ex = o["ex"] as? String ?? ""
            c.reps = (o["reps"] as? NSNumber)?.intValue ?? 0
            c.ivl = (o["ivl"] as? NSNumber)?.doubleValue ?? 0
            c.ease = (o["ease"] as? NSNumber)?.doubleValue ?? 2.5
            c.due = (o["due"] as? NSNumber)?.int64Value ?? 0
            out[k] = c
        }
        return repaired(out)
    }

    /// A card of a Latin-written language kept in Glagolitic or Cyrillic (the
    /// text box once held another language's alphabet when the word was
    /// added: an English card came out in Glagolitic, owner 261203) is read
    /// back into Latin, history kept. A card already there in Latin wins.
    private static func repaired(_ cards: [String: Card]) -> [String: Card] {
        func foreign(_ w: String) -> Bool {
            w.unicodeScalars.contains { (0x2C00...0x2C5F).contains($0.value) || (0x0400...0x04FF).contains($0.value) }
        }
        // Not a card of an alphabet (`ABC → ⰀⰁⰂ`): its word IS a Glagolitic or
        // Cyrillic sign. Read back to Latin it lost its sign and, where a card
        // of that Latin letter stood already (`IPA → ABC`), it was dropped -
        // Glagolitic and Cyrillic could not be learned (owner 261205).
        let bad = cards.filter {
            !$0.value.cat.contains(" → ") && Script.offered($0.value.lang)[0] == .latin && foreign($0.value.word)
        }
        // What that left behind: a card of `… → ⰀⰁⰂ` or `… → АБВ` whose word
        // is a Latin letter. It asks a letter for itself; the pair gives its
        // real cards again on the next Study.
        let wrecked = cards.filter { c in
            [Script.label(.glagolitic), Script.label(.cyrillic)].contains { c.value.cat.hasSuffix(" → " + $0) }
                && !foreign(c.value.word)
        }
        guard !bad.isEmpty || !wrecked.isEmpty else { return cards }
        var out = cards
        let was = Layout.language
        for (k, c) in wrecked {
            out[k] = nil
            // Back under its sign with its history, where the letter still
            // gives one sign and no card stands there.
            let m: Script.Mode = c.cat.hasSuffix(Script.label(.glagolitic)) ? .glagolitic : .cyrillic
            Layout.language = c.lang
            let sign = Script.convert(c.word, m)
            let nk = key(c.lang, sign)
            guard foreign(sign), out[nk] == nil else { continue }
            var n = Card(lang: c.lang, word: sign)
            n.tr = c.tr.isEmpty ? c.word : c.tr; n.deck = c.deck; n.cat = c.cat; n.note = c.note; n.ex = c.ex
            n.reps = c.reps; n.ivl = c.ivl; n.ease = c.ease; n.due = c.due
            out[nk] = n
        }
        Layout.language = was
        for (k, c) in bad {
            Layout.language = c.lang
            let w = Script.back(Script.back(c.word, .glagolitic), .cyrillic)
            guard !foreign(w), !w.isEmpty else { continue }
            out[k] = nil
            let nk = key(c.lang, w)
            if out[nk] == nil {
                var n = Card(lang: c.lang, word: w)
                n.tr = c.tr; n.deck = c.deck; n.cat = c.cat; n.note = c.note; n.ex = c.ex
                n.reps = c.reps; n.ivl = c.ivl; n.ease = c.ease; n.due = c.due
                out[nk] = n
            } else if c.deck {
                out[nk]?.deck = true
            }
        }
        Layout.language = was
        save(out)
        return out
    }

    /// Written whole through a temporary file (`.atomic`), as Android.
    private static func save(_ cards: [String: Card]) {
        var root: [String: [String: Any]] = [:]
        for (k, c) in cards {
            var o: [String: Any] = ["reps": c.reps, "ivl": c.ivl, "ease": c.ease, "due": c.due]
            if !c.tr.isEmpty { o["tr"] = c.tr }
            if c.deck { o["deck"] = true }
            if !c.cat.isEmpty { o["cat"] = c.cat }
            if !c.note.isEmpty { o["note"] = c.note }
            if !c.ex.isEmpty { o["ex"] = c.ex }
            root[k] = o
        }
        if let data = try? JSONSerialization.data(withJSONObject: root) {
            try? data.write(to: file, options: .atomic)
        }
    }

    /// The cards being learned, in [order] of languages, then alphabetically.
    static func cards(order: [String]) -> [Card] {
        load().values.filter(\.deck).sorted {
            let a = order.firstIndex(of: $0.lang) ?? .max, b = order.firstIndex(of: $1.lang) ?? .max
            return a != b ? a < b : $0.word.lowercased() < $1.word.lowercased()
        }
    }

    static func card(_ lang: String, _ word: String) -> Card {
        let all = load()
        if let c = all[key(lang, word)] { return c }
        // `м’ясо` finds the card made as `м'ясо` (owner 261210): one card, kept
        // under the spelling it was made with.
        if word.contains(where: { "'\u{2019}\u{02BC}".contains($0) }) {
            let k = Gloss.key(word)
            if let c = all.values.first(where: { $0.lang == lang && Gloss.key($0.word) == k }) { return c }
        }
        return Card(lang: lang, word: word)
    }

    /// Put [word] among the cards; a card met before keeps its history.
    /// [tr], when given, becomes the card's translation unless it has one.
    static func add(_ lang: String, _ word: String, tr: String = "") {
        let w = word.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !w.isEmpty else { return }
        var c = card(lang, w)
        c.deck = true
        if c.tr.isEmpty { c.tr = tr }
        update(c)
    }

    /// Out of the deck; its data stays for a later return.
    static func drop(_ card: Card) {
        var c = card
        c.deck = false
        update(c)
    }

    static func update(_ card: Card) {
        var all = load()
        all[card.id] = card
        save(all)
    }

    /// Due now, the longest-overdue first, new words last.
    static func due(_ cards: [Card], now: Int64 = now()) -> [Card] {
        cards.filter { $0.due <= now }.sorted { a, b in
            a.isNew != b.isNew ? !a.isNew : a.due < b.due
        }
    }

    static func categories(_ cards: [Card]) -> [String] {
        Array(Set(cards.map(\.cat).filter { !$0.isEmpty })).sorted { $0.lowercased() < $1.lowercased() }
    }

    /// Apply a grade (0 don't know, 1 so-so, 2 know) and store the card.
    @discardableResult
    static func grade(_ card: Card, _ g: Int, now: Int64 = now()) -> Card {
        var c = card
        switch g {
        case 0:
            c.reps = 0
            c.ivl = 0
            c.ease = max(1.3, c.ease - 0.2)
            c.due = now + minute
        case 1:
            c.ivl = c.reps == 0 ? 1 : max(1, c.ivl * 1.2)
            c.ease = max(1.3, c.ease - 0.15)
            c.reps += 1
            c.due = now + Int64(c.ivl * Double(day))
        default:
            switch c.reps {
            case 0: c.ivl = 1
            case 1: c.ivl = 3
            default: c.ivl = max(c.ivl + 1, c.ivl * c.ease)
            }
            c.reps += 1
            c.due = now + Int64(c.ivl * Double(day))
        }
        update(c)
        // A plain history of grades, as Android; it never leaves the phone.
        let line = "\(now)\t\(c.lang)\t\(c.word)\t\(g)\n"
        if let h = try? FileHandle(forWritingTo: logFile) {
            h.seekToEndOfFile(); h.write(Data(line.utf8)); try? h.close()
        } else {
            try? Data(line.utf8).write(to: logFile)
        }
        return c
    }
}
