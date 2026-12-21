import Foundation

/// The wordlist, read where it lies.
///
/// 248 840 forms, the full Android lexicon with nothing pruned. It is mapped,
/// not parsed: a keyboard extension is killed for holding memory, and building
/// 248 840 Swift `String`s at launch would both blow that budget and make the
/// keyboard appear a second after the field is tapped. Mapped, the file costs
/// almost no resident memory and the pages a gesture touches are the only ones
/// the system ever reads.
///
/// Written by `build_swipe_dictionary.py`, which documents the layout.
final class SwipeDictionary {

    struct Entry {
        let freq: UInt8
        /// Folded key indices, 0..25. Valid only inside the enumeration.
        let keys: UnsafeBufferPointer<UInt8>
        /// Where the display form sits in the file, so the decoder can defer
        /// building a String until a word is actually worth showing.
        let wordOffset: Int
        let wordLength: Int
    }

    private static let magic = Array("ISVSWIPE".utf8)
    /// Keys per side of the bucket grid: 26 (a-z, version 1) or what a
    /// version-2 file says (29 for Norwegian: a-z å ø æ).
    let keyCount: Int
    private var bucketCount: Int { keyCount * keyCount }

    private let data: Data
    private let blobStart: Int
    private let offsets: [Int]      // bucketCount + 1 byte offsets into the blob
    let count: Int

    init?(url: URL) {
        guard let data = try? Data(contentsOf: url, options: .mappedIfSafe),
              data.count > 8 + 2 + 4 + (26 * 26 + 1) * 4
        else { return nil }

        guard Array(data.prefix(8)) == Self.magic else { return nil }

        var cursor = 8
        let version = data.readUInt16(at: cursor); cursor += 2
        switch version {
        case 1: keyCount = 26
        case 2: keyCount = Int(data[cursor]); cursor += 1
        default: return nil
        }
        guard keyCount >= 26, data.count > cursor + 4 + (keyCount * keyCount + 1) * 4
        else { return nil }
        self.count = Int(data.readUInt32(at: cursor)); cursor += 4

        let buckets = keyCount * keyCount
        var offsets: [Int] = []
        offsets.reserveCapacity(buckets + 1)
        for _ in 0...buckets {
            offsets.append(Int(data.readUInt32(at: cursor)))
            cursor += 4
        }
        self.offsets = offsets
        self.blobStart = cursor
        self.data = data
    }

    /// Walks one bucket. The entries are already ordered by descending
    /// frequency, so a caller that wants to stop early may.
    func forEachEntry(first: Int, last: Int, _ body: (Entry) -> Void) {
        guard first >= 0, first < keyCount, last >= 0, last < keyCount else { return }
        let bucket = first * keyCount + last
        let start = blobStart + offsets[bucket]
        let end = blobStart + offsets[bucket + 1]
        guard end > start, end <= data.count else { return }

        data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            guard let base = raw.baseAddress else { return }
            let bytes = base.assumingMemoryBound(to: UInt8.self)
            var p = start
            while p + 3 <= end {
                let freq = bytes[p]
                let keyLen = Int(bytes[p + 1])
                let wordLen = Int(bytes[p + 2])
                let keysAt = p + 3
                let wordAt = keysAt + keyLen
                let next = wordAt + wordLen
                if next > end { break }
                body(Entry(freq: freq,
                           keys: UnsafeBufferPointer(start: bytes + keysAt, count: keyLen),
                           wordOffset: wordAt,
                           wordLength: wordLen))
                p = next
            }
        }
    }

    /// The most frequent words starting with `prefix` (folded key indices),
    /// for the bar while typing by taps. Scans the 26 buckets of the first
    /// letter - a few thousand entries, well under a frame.
    func completions(prefix: [Int], limit: Int, umlautBlind: Bool = false,
                     penalty: Int = 0) -> [(freq: Int, word: String)] {
        guard let first = prefix.first else { return [] }
        // German (Android `Dictionary.suggest`, 3.9.21): typed `fur` also
        // offers `für` - `ü ö ä` (keys 26-28) read as `u o a`. A word matched
        // only that way pays `umlautSuggestPenalty` frequency points.
        let pairs = Self.plainUmlaut     // read once: it follows the language
        func plain(_ k: Int) -> Int { umlautBlind ? (pairs[k] ?? k) : k }
        var firsts = [first]
        if umlautBlind { for (u, p) in pairs where p == first { firsts.append(u) } }
        // Ranked by the list's frequency, then the SHORTER word (Android
        // `Dictionary.suggest(habit = false)`, owner 261221 variant B): a
        // paradigm shares one frequency, and the everyday form is the short one.
        var best: [(freq: Int, letters: Int, offset: Int, length: Int)] = []
        func ahead(_ a: (freq: Int, letters: Int), _ b: (freq: Int, letters: Int)) -> Bool {
            a.freq != b.freq ? a.freq > b.freq : a.letters < b.letters
        }
        for f in firsts {
            for last in 0..<keyCount {
                forEachEntry(first: f, last: last) { e in
                    guard e.keys.count >= prefix.count else { return }
                    var blind = Int(e.keys[0]) != prefix[0]
                    for i in 1..<prefix.count where Int(e.keys[i]) != prefix[i] {
                        guard umlautBlind, plain(Int(e.keys[i])) == plain(prefix[i]) else { return }
                        blind = true
                    }
                    let score = Int(e.freq) - penalty - (blind ? Self.umlautSuggestPenalty : 0)
                    let n = e.keys.count
                    if best.count >= limit * 4, let worst = best.last,
                       !ahead((score, n), (worst.freq, worst.letters)) { return }
                    best.append((score, n, e.wordOffset, e.wordLength))
                    best.sort { ahead(($0.freq, $0.letters), ($1.freq, $1.letters)) }
                    if best.count > limit * 4 { best.removeLast() }
                }
            }
        }
        return best.map { ($0.freq, word(at: $0.offset, length: $0.length)) }
    }

    /// Own key indices -> their plain letter: German `ü ö ä` -> `u o a`,
    /// Spanish `ñ` -> `n` (Android `plainUmlaut`).
    static var plainUmlaut: [Int: Int] {
        // Swedish `å ö ä` -> `a o a` (Android 3.13.144).
        Layout.language == "es" ? [26: 13] : Layout.language == "sv" ? [26: 0, 27: 14, 28: 0]
            : [26: 20, 27: 14, 28: 0]
    }
    /// Android `UMLAUT_SUGGEST_PENALTY`: 30 frequency points.
    static let umlautSuggestPenalty = 30

    /// Whether any word starts with `prefix` (folded key indices) - the word
    /// itself counts. Stops at the first hit, so a live prefix costs almost
    /// nothing; a dead one scans the first letter's 26 buckets.
    func hasPrefix(_ prefix: [Int]) -> Bool {
        guard let first = prefix.first else { return false }
        var found = false
        for last in 0..<keyCount where !found {
            forEachEntry(first: first, last: last) { e in
                guard !found, e.keys.count >= prefix.count else { return }
                for i in 1..<prefix.count where Int(e.keys[i]) != prefix[i] { return }
                found = true
            }
        }
        return found
    }

    /// Folded key indices of a word, or nil if it has a letter no key types.
    static func keys(of word: String) -> [Int]? {
        var keys: [Int] = []
        // Thai: by code point - a vowel or tone sign is a key of its own, and
        // as a character it is fused with the consonant under it.
        if Layout.language == "th" {
            for u in word.unicodeScalars {
                guard let k = Layout.swipeIndex(Character(u)) else { return nil }
                keys.append(k)
            }
            return keys.isEmpty ? nil : keys
        }
        for ch in word.lowercased() {
            // The Ukrainian apostrophe (`п'ять`) is written, never drawn.
            if ch == "'" { continue }
            // French, Dutch, Romanian: `peut-être`, `s-a` - the hyphen is
            // written, never drawn (`build_swipe_dictionary.py`).
            if ch == "-", ["fr", "nl", "ro"].contains(Layout.language) { continue }
            // A letter that IS a key (Norwegian å ø æ) stays itself; held
            // accents fold to their base key. `ł` is not `l` plus a diacritic
            // to Unicode, so it is folded by hand; ä ö fold to æ ø where those
            // are keys, as in `build_swipe_dictionary.py`.
            if let k = Layout.swipeIndex(ch) { keys.append(k); continue }
            // Macedonian's internal Latin: ǉ ǌ ǆ are single letters on the
            // digraph keys, which Unicode does not decompose (Android foldBase).
            // French `œ` `æ` are ligatures, not letters with a mark, to Unicode.
            let byHand: [Character: String] = ["ł": "l", "đ": "d", "ǉ": "q", "ǌ": "w", "ǆ": "x", "ß": "s",
                                               "œ": "o", "æ": "a"]
            var base = byHand[ch]
                ?? String(ch).folding(options: .diacriticInsensitive, locale: nil)
            if Layout.swipeIndex("æ") != nil { base = ch == "ä" ? "æ" : ch == "ö" ? "ø" : base }
            // Swedish: the neighbours' æ ø are held on ä ö (Android foldBase).
            if Layout.language == "sv" { base = ch == "æ" ? "ä" : ch == "ø" ? "ö" : base }
            guard base.count == 1, let b = base.first, let k = Layout.swipeIndex(b) else { return nil }
            keys.append(k)
        }
        return keys.isEmpty ? nil : keys
    }

    /// Whether this form is in the wordlist WITH this case (German `essen`
    /// and `Essen` are two words).
    func containsExactCase(_ word: String) -> Bool {
        guard let k = Self.keys(of: word), let first = k.first, let last = k.last else { return false }
        var found = false
        forEachEntry(first: first, last: last) { e in
            guard !found, e.keys.count == k.count else { return }
            for i in 0..<k.count where Int(e.keys[i]) != k[i] { return }
            if self.word(at: e.wordOffset, length: e.wordLength) == word { found = true }
        }
        return found
    }

    /// Whether this exact form (ignoring case) is in the wordlist.
    func contains(_ word: String) -> Bool { frequency(of: word) != nil }

    /// The frequency byte of this exact form (ignoring case), nil if absent.
    func frequency(of word: String) -> UInt8? {
        guard let k = Self.keys(of: word), let first = k.first, let last = k.last else { return nil }
        let lower = word.lowercased()
        var found: UInt8?
        forEachEntry(first: first, last: last) { e in
            guard e.keys.count == k.count else { return }
            for i in 0..<k.count where Int(e.keys[i]) != k[i] { return }
            if self.word(at: e.wordOffset, length: e.wordLength).lowercased() == lower {
                found = max(found ?? 0, e.freq)
            }
        }
        return found
    }

    func word(at offset: Int, length: Int) -> String {
        guard offset >= 0, length > 0, offset + length <= data.count else { return "" }
        return String(decoding: data[offset..<(offset + length)], as: UTF8.self)
    }
}

private extension Data {
    func readUInt16(at index: Int) -> UInt16 {
        UInt16(self[index]) | UInt16(self[index + 1]) << 8
    }

    func readUInt32(at index: Int) -> UInt32 {
        UInt32(self[index]) | UInt32(self[index + 1]) << 8
            | UInt32(self[index + 2]) << 16 | UInt32(self[index + 3]) << 24
    }
}
