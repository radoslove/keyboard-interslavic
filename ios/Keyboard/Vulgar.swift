import Foundation

/// Swearing, per language (Android `Vulgar`, owner 261130): the words stay in
/// the dictionary, but while the switch is OFF - the default, for the store
/// rating - the keyboard neither offers them on the bar nor guesses them from
/// a glide. Typed letter by letter they still go in, and a word the user
/// added himself is never treated as one. The patterns are the SAME files as
/// Android's, `vulgar_<lang>.txt` (read from its assets, not copied); a
/// language without a file has nothing filtered.
enum Vulgar {
    private static let key = "vulgar_on"

    static var on: Bool {
        get { Shared.store.bool(forKey: key) }
        set { Shared.store.set(newValue, forKey: key) }
    }

    /// One pattern per language, compiled once. Main thread only.
    private static var cache: [String: NSRegularExpression?] = [:]

    /// One pattern for `lang`, or nil when the language has no list. A line
    /// that does not compile is left out alone, so one bad pattern cannot
    /// switch the whole list off.
    static func regex(_ lang: String) -> NSRegularExpression? {
        if let kept = cache[lang] { return kept }
        var built: NSRegularExpression?
        if let url = Bundle.main.url(forResource: "vulgar_" + lang, withExtension: "txt"),
           let text = try? String(contentsOf: url, encoding: .utf8) {
            let parts = text.split(whereSeparator: \.isNewline)
                .map { $0.trimmingCharacters(in: .whitespaces) }
                .filter { !$0.isEmpty && !$0.hasPrefix("#") && (try? NSRegularExpression(pattern: $0)) != nil }
            if !parts.isEmpty {
                built = try? NSRegularExpression(pattern: parts.map { "(?:" + $0 + ")" }.joined(separator: "|"))
            }
        }
        cache[lang] = .some(built)
        return built
    }

    /// Whether a word is held back now: a snapshot for the language in use,
    /// safe to call from the decoding queue. `mine` are the user's own words.
    static func filter(mine: [String]) -> (String) -> Bool {
        guard !on, let re = regex(Layout.language) else { return { _ in false } }
        let own = Set(mine.map { $0.lowercased() })
        return { word in
            let w = word.lowercased()
            if own.contains(w) { return false }
            return re.firstMatch(in: w, range: NSRange(w.startIndex..., in: w)) != nil
        }
    }
}
