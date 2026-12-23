import SwiftUI
import UIKit

/// The ✎ tab - Android `TryTab.kt` (3.11.13). A box to try the keyboard (it
/// tells "the keyboard is broken" from "it is not switched on"), and above it:
/// - (no word buttons above the box since Android 3.11.41: they repeated the
///   text in it; words to learn are added in 🎓);
/// - one row of languages, the keyboard's and the ones the text can be
///   translated into, all alphabetical (Interslavic too, owner 261121): a tap
///   translates the text IN the box word by word (Wiktionary, offline; through
///   Polish between two other languages) and switches the keyboard to it;
/// - every alphabet (ABC АБВ ⰀⰁⰂ ᛆᛒᛍ ᚠᚢᚦ ·−): one the language has turns the
///   text in the box into it, one it has not switches to a language that has it.
/// With text selected, an alphabet turns only the selection (owner 261121:
/// "like shift for capitals").
struct TryView: View {
    var active = true
    @State private var text = ""
    @State private var selection = NSRange(location: 0, length: 0)
    @State private var focused = false
    @State private var lang = AppLangs.current
    @State private var known: Set<String> = []
    @State private var toast: String?
    @State private var busy = false
    /// The box's text in its language's own alphabet, and what the box showed
    /// after the last change of alphabet (see `rewrite`).
    @State private var written: (lang: String, native: String, shown: String)?
    /// The text as written, while the box shows its pronunciation (IPA chip).
    @State private var ipaBefore: String?
    /// Which pronunciation the box shows: `.ipa` or `.tones`.
    @State private var pron: Scripts.Choice?
    /// A language of the box only (Thai), and the keyboard's language when it was chosen.
    @State private var appOnly: String?
    @State private var seenKeyboard = AppLangs.current
    /// Bumped when the keyboard's languages change here, so the row redraws
    /// (they live in the App Group, which SwiftUI does not watch).
    @State private var tick = 0
    @Environment(\.scenePhase) private var phase

    /// The last translation, to turn it back exactly instead of translating
    /// a translation (Android `TryTurn`).
    private struct Turn { let from: String; let before: String; let to: String; let after: String; let script: String }
    @State private var turn: Turn?
    /// Words of the last translation (lowercase) -> the word they came from,
    /// so a card made from the box gets its translation.
    @State private var pairs: [String: String] = [:]
    @State private var pairsLang: String?
    /// The script the box is written in now (its store name); the text is
    /// rewritten from it when the keyboard's script key changes the script
    /// (owner 261127, Android `tryScriptFollow`).
    @State private var shown = ""
    @State private var undoStack: [Snap] = []
    @State private var redoStack: [Snap] = []
    @State private var prevSnap: Snap?
    @State private var restoring = false

    // MARK: alphabets

    /// Every script of the row, the rune rows as the keyboard lists them
    /// (oldest first, three since the elder futhark - Android 3.11.25).
    private static let six: [Scripts.Choice] = [.script(.latin), .script(.cyrillic), .script(.glagolitic)]
        + Runes.Row.allCases.map { .runes($0) } + [.morse]

    private static func raw(_ c: Scripts.Choice) -> String {
        switch c {
        case .script(let m): return m.rawValue
        case .runes(let r): return r.rawValue
        case .morse: return "morse"
        case .thai: return "thai"
        case .ipa: return "ipa"
        case .tones: return "tones"
        }
    }

    /// The keyboard's store key of [l]'s script (`Keyboard/Script.swift`).
    private static func key(_ l: String) -> String { l == "isv" ? "script" : "script_" + l }

    private static func chosen(_ l: String) -> Scripts.Choice {
        let all = Scripts.choices(l)
        let r = Shared.store.string(forKey: key(l)) ?? ""
        return all.first { raw($0) == r } ?? all[0]
    }

    private static func setChosen(_ l: String, _ c: Scripts.Choice) {
        Shared.store.set(raw(c), forKey: key(l))
    }

    private static func native(_ l: String) -> Script.Mode { Script.offered(l)[0] }

    /// Text written in [c] -> [l]'s own alphabet. Alphabets are read back all
    /// at once, so a box with a word in each still comes out whole.
    private static func toNative(_ s: String, _ c: Scripts.Choice, _ l: String) -> String {
        Layout.language = l
        switch c {
        // Decoded only when the text IS in that script: a language switched
        // with the text kept leaves Latin in the box of a Morse or rune
        // language ("jak sie pisze" decoded as Morse came out as one word).
        case .morse: return s.contains(where: \.isLetter) ? s : Morse.decode(s, l)
        case .thai, .ipa, .tones: return s
        case .runes(let r):
            return s.unicodeScalars.contains { (0x16A0...0x16FF).contains($0.value) } ? Runes.decodeLossy(s, r) : s
        case .script(let m):
            if native(l) == .latin {
                return Script.back(Script.back(s, .glagolitic), .cyrillic)
            }
            if m == native(l) { return s }
            return Script.convert(Script.back(s, .glagolitic), native(l))
        }
    }

    /// [l]'s own alphabet -> [c].
    private static func fromNative(_ s: String, _ c: Scripts.Choice, _ l: String) -> String {
        Layout.language = l
        switch c {
        case .morse: return Morse.encode(s, l)
        case .thai, .ipa, .tones: return s
        case .runes(let r): return Runes.encode(s, r)
        case .script(let m):
            if m == native(l) { return s }
            let latin = native(l) == .latin ? s : Script.back(s, native(l))
            return Script.convert(latin, m)
        }
    }

    /// The alphabet a selection is written in, from its letters.
    private static func detect(_ s: String, _ l: String) -> Scripts.Choice {
        let sc = s.unicodeScalars
        if Morse.has(l), sc.contains(where: { $0 == "·" || $0 == "−" }),
           sc.allSatisfy({ $0 == "·" || $0 == "−" || $0 == "/" || CharacterSet.whitespacesAndNewlines.contains($0) }) {
            return .morse
        }
        if sc.contains(where: { (0x16A0...0x16FF).contains($0.value) }) {
            if case .runes(let r) = chosen(l) { return .runes(r) }
            return .runes(Runes.rows(l).last ?? .medieval)
        }
        if sc.contains(where: { (0x2C00...0x2C5F).contains($0.value) }) { return .script(.glagolitic) }
        if sc.contains(where: { (0x0400...0x04FF).contains($0.value) }) { return .script(.cyrillic) }
        return .script(.latin)
    }

    /// Proto-Slavic is written in Latin, but its first mode is the keyboard's
    /// "Cyrillic" table (`Script.offered`): the row shows it as ABC, so АБВ is
    /// not lit over Latin text (owner 261202).
    private static func face(_ c: Scripts.Choice, _ l: String) -> Scripts.Choice {
        if l == thai { return .thai }
        return l == "sla" && c == .script(.cyrillic) ? .script(.latin) : c
    }

    #if DEBUG
    /// Test hook, debug builds only: the launch argument `-uitest_chain
    /// "pl,text=komputer,th,es,cs,script=ipa"` plays those steps, so a UI test
    /// needs no chip that is scrolled out of sight (a test could not reach the
    /// language chips: a horizontal row shows a few of twenty-four). A step is
    /// a language code, `text=...`, `script=<chip id>`, `kbd=<language>` or
    /// `kbdscript=<alphabet>` (the last two: a change made on the keyboard).
    @State private var uiTestDone = false
    private func runUiTest() {
        guard !uiTestDone, let chain = UserDefaults.standard.string(forKey: "uitest_chain") else { return }
        uiTestDone = true
        var steps = chain.split(separator: ",").map(String.init)
        func next() {
            guard !steps.isEmpty else { return }
            if busy { DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { next() }; return }
            let s = steps.removeFirst()
            if s.hasPrefix("text=") {
                text = String(s.dropFirst(5))
            } else if s.hasPrefix("kbd=") {
                // The keyboard switching language by itself (space bar).
                Shared.store.set(String(s.dropFirst(4)), forKey: "language")
            } else if s.hasPrefix("kbdscript=") {
                // The keyboard's own script key (next to 🌐).
                Shared.store.set(String(s.dropFirst(10)), forKey: Self.key(lang))
            } else if s == "undo" {
                undo()
            } else if s.hasPrefix("script=") {
                let id = String(s.dropFirst(7))
                if let c = (Self.six + [.thai, .tones, .ipa]).first(where: { Self.testId($0) == id }) { tapScript(c) }
            } else {
                go(s)
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { next() }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { next() }
    }
    #endif

    /// Back from the pronunciation to the text as written.
    private func leaveIpa() {
        if let b = ipaBefore { text = b; ipaBefore = nil }
        pron = nil
    }

    private func tapScript(_ tapped: Scripts.Choice) {
        Diag.log("try_script", ["language": lang, "tapped": Self.raw(tapped), "was": Self.raw(Self.chosen(lang)),
                                "letters": text.filter(\.isLetter).count, "spaces": text.filter { $0 == " " }.count,
                                "keyboard": AppLangs.current])
        var c = tapped
        // IPA is no script of the keyboard: the chip shows how the text in the
        // box is pronounced, and tapped again (or any other chip) brings the
        // text back as it was written.
        // The same for Thai in Latin letters with tones (its own chip, beside
        // Thai only).
        if c == .ipa || c == .tones {
            let same = pron == c
            leaveIpa()
            if !same, !text.isEmpty {
                ipaBefore = text
                pron = c
                let plain = Self.toNative(text, Self.chosen(lang), lang)
                text = c == .ipa ? Ipa.convert(plain, lang) : ThaiRoman.convert(plain)
            }
            selection = NSRange(location: (text as NSString).length, length: 0)
            return
        }
        leaveIpa()
        // Thai is one script of one language: its chip goes to Thai, any other
        // chip leaves Thai for a language written in it.
        if c == .thai { if lang != Self.thai { go(Self.thai) }; return }
        if lang == Self.thai { otherScript(c); return }
        if lang == "sla" {
            if c == .script(.cyrillic) { otherScript(c); return }
            if c == .script(.latin) { c = .script(.cyrillic) }
        }
        let own = Scripts.choices(lang)
        guard own.contains(c) else { otherScript(c); return }
        let ns = text as NSString
        if selection.length > 0, selection.upperBound <= ns.length {
            // Only the selection, from whatever alphabet it is in.
            let part = ns.substring(with: selection)
            let out = Self.fromNative(Self.toNative(part, Self.detect(part, lang), lang), c, lang)
            text = ns.replacingCharacters(in: selection, with: out)
            selection = NSRange(location: selection.location, length: (out as NSString).length)
            Self.setChosen(lang, c)
            shown = Self.raw(c)
            turn = nil
            return
        }
        let old = Self.chosen(lang)
        // The alphabet already on, tapped again: back to the language's own.
        let to = c == old ? own[0] : c
        guard to != old else { return }
        rewrite(from: old, to: to)
        Self.setChosen(lang, to)
        shown = Self.raw(to)
    }

    /// The whole box from alphabet [old] into [to]. Runes and Morse do not
    /// read back exactly (one rune writes `u` and `v`: Norwegian `hav` came
    /// back from the runes as `hau`, owner 261203), so the text as it stood in
    /// the language's own alphabet is kept while the box is untouched, and
    /// every next alphabet is written from IT, not from the last one shown.
    private func rewrite(from old: Scripts.Choice, to: Scripts.Choice) {
        let before = text
        let native = written.flatMap { $0.lang == lang && $0.shown == before ? $0.native : nil }
            ?? Self.toNative(before, old, lang)
        let out = Self.fromNative(native, to, lang)
        text = out
        written = (lang, native, out)
        selection = NSRange(location: (out as NSString).length, length: 0)
        // A chain of languages goes on after a change of alphabet.
        if let t = turn, t.to == lang, t.after == before {
            turn = Turn(from: t.from, before: t.before, to: t.to, after: out, script: t.script)
        } else {
            turn = nil
        }
    }

    /// The keyboard's script key (next to 🌐) changed the script: the text in
    /// the box is rewritten into it and the row lights it.
    private func followScript() {
        let now = Self.chosen(lang)
        guard Self.raw(now) != shown else { return }
        let old = Scripts.choices(lang).first { Self.raw($0) == shown }
        shown = Self.raw(now)
        guard let old, !text.isEmpty else { return }
        rewrite(from: old, to: now)
    }

    /// Alphabet [m], which the language is not written in: to a language that
    /// has it - Interslavic first among the keyboard's, one where it is an
    /// added alphabet, one the text can be translated into (Android `otherScript`).
    private func otherScript(_ m: Scripts.Choice) {
        let has = AppLangs.codes.filter { $0 != lang && Scripts.choices($0).contains(m) }
        guard !has.isEmpty else { return }
        let on = Gloss.enabled.sorted(by: Self.isvFirst)
        let reach = Self.reach(lang)
        func added(_ l: String) -> Bool { Scripts.choices(l)[0] != m }
        // With text in the box, a language it can be translated into: the
        // keyboard's, else Bulgarian for Cyrillic (owner 261127: English + АБВ
        // should change the text, not land untranslated on Interslavic).
        let blank = text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        let withText: String? = blank ? nil
            : on.first { has.contains($0) && reach.contains($0) }
                ?? (m == .script(.cyrillic) && has.contains("bg") && reach.contains("bg") ? "bg" : nil)
        let to = on.first { has.contains($0) && added($0) && reach.contains($0) }
            ?? withText
            ?? on.first { has.contains($0) && added($0) }
            ?? on.first { has.contains($0) }
            ?? (has.contains("isv") ? "isv" : has.sorted()[0])
        Self.setChosen(to, m)
        go(to, carry: false)
    }

    // MARK: languages and translation

    /// The languages [from]'s text can be translated into: Polish into the 19
    /// of its Wiktionary, the others into Polish and through it into the rest.
    /// None for a language without a gloss (Interslavic).
    private static func reach(_ from: String) -> [String] {
        if from == "pl" { return Gloss.targets("pl", enabled: Gloss.enabled) }
        guard Gloss.has(from) else { return [] }
        return (Gloss.targets("pl", enabled: Gloss.enabled) + ["pl"]).filter { $0 != from }
    }

    /// Interslavic first, then alphabetical.
    private static func isvFirst(_ a: String, _ b: String) -> Bool {
        if a == "isv" || b == "isv" { return a == "isv" && b != "isv" }
        return a < b
    }

    /// Every language, alphabetical with Interslavic among the rest (owner
    /// 261121). Not only the ones [lang] translates into: from Interslavic
    /// (no gloss) that left the keyboard's two, and the others came into
    /// sight only after the space bar switched to a language with a gloss
    /// (owner 261122). A language with no way there keeps the text as it is.
    private var languages: [String] { (AppLangs.codes + [Self.thai]).sorted() }

    /// Thai: translated and learned in the app. It was a language of the box
    /// only while the keyboard had no Thai layout ([thaiOnly]); the keyboard
    /// writes Thai since 1737151, so its chip switches the keyboard as every
    /// other language's does (owner 261204: "po przełączeniu na tajski został
    /// czeski").
    private static let thai = "th"
    private static let thaiOnly = false

    /// Long press: off the keyboard (owner 261122: "dodawać inne albo
    /// usuwać"). Not the language being written in, not the last one.
    private func drop(_ l: String) {
        let on = Gloss.enabled
        guard on.contains(l), l != lang, on.count > 1 else { return }
        Shared.store.set(on.filter { $0 != l }, forKey: "languages")
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        show("⌨ − \(l.uppercased())")
        tick += 1
    }

    /// The gloss files write Serbian in Cyrillic, every other language in its own alphabet.
    private static func toGloss(_ s: String, _ l: String) -> String {
        let n = toNative(s, chosen(l), l)
        return l == "sr" ? Scripts.convert(n, .cyrillic, "sr") : n
    }

    private static func fromGloss(_ s: String, _ l: String) -> String {
        Layout.language = l
        let n = l == "sr" ? Script.back(s, .cyrillic) : s
        return fromNative(n, chosen(l), l)
    }

    /// Switch the box and the keyboard to [l], translating the text.
    ///
    /// [carry]: the alphabet in use stays when [l] has it too (Glagolitic ->
    /// Glagolitic, Morse -> Morse, the same rune row), as on the keyboard's
    /// own language switch and on the website (owner 261222); a language
    /// without it opens in the alphabet it remembers. Not when the alphabet
    /// chip itself chose the language (`otherScript`).
    private func go(_ l: String, carry: Bool = true) {
        let from = lang
        guard l != from, !busy else { return }
        leaveIpa()
        // Before the language is stored: the keyboard reads both at once.
        if carry {
            let c = Self.chosen(from)
            if Scripts.choices(l).contains(c), Self.chosen(l) != c { Self.setChosen(l, c) }
        }
        let typed = text
        // What was tapped, never what was typed: enough to follow a report of
        // "it got garbled" (owner 261203: the log had launches and tabs only).
        Diag.log("try_language", ["from": from, "to": l, "from_script": Self.raw(Self.chosen(from)),
                                  "letters": typed.filter(\.isLetter).count, "spaces": typed.filter { $0 == " " }.count,
                                  "keyboard": AppLangs.current])
        appOnly = l == Self.thai && Self.thaiOnly ? l : nil
        seenKeyboard = AppLangs.current
        if !(l == Self.thai && Self.thaiOnly) {
            // A language the box put on the keyboard is a guest there: it
            // leaves when the box goes on to another one. Walking a word
            // through every language left them all ticked in the settings
            // (owner 261205). One ticked by hand is never taken off here.
            var on = Gloss.enabled
            if let guest = UserDefaults.standard.string(forKey: "try_guest_lang"), guest != l {
                on.removeAll { $0 == guest }
                UserDefaults.standard.removeObject(forKey: "try_guest_lang")
            }
            if !on.contains(l) {
                on.append(l)
                UserDefaults.standard.set(l, forKey: "try_guest_lang")
            }
            if on != Gloss.enabled { Shared.store.set(on, forKey: "languages"); tick += 1 }
            Shared.store.set(l, forKey: "language")
            seenKeyboard = l
        }
        let fromScript = Self.raw(Self.chosen(from))
        // A chain of languages is translated from where it STARTED, while the
        // text is still the last translation untouched: Polish -> Thai ->
        // Spanish -> Czech is Polish -> Czech, not a translation of a
        // translation of a translation, which lost the word at the first
        // language whose table did not know it going back (owner 261203:
        // `komputer` stopped at Spanish -> Czech; the same way `jakoś` fell
        // apart through Bulgarian and English).
        let chain = turn.flatMap { $0.to == from && $0.after == typed ? $0 : nil }
        let srcLang = chain?.from ?? from
        let srcText = chain?.before ?? typed
        let srcScript = chain?.script ?? fromScript
        // [native]: the same text in [l]'s own alphabet, kept so that a
        // language arriving in runes or Morse still reads back exactly.
        func done(_ out: String, native: String? = nil) {
            written = native.map { (l, $0, out) }
            turn = typed.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil
                : Turn(from: srcLang, before: srcText, to: l, after: out, script: srcScript)
            lang = l
            shown = Self.raw(Self.chosen(l))
            text = out
            selection = NSRange(location: (out as NSString).length, length: 0)
            reloadKnown()
        }
        // Back to the language just translated from, text untouched since:
        // the original comes back, in the alphabet chosen for it now.
        if let t = turn, t.to == from, t.from == l, t.after == typed {
            let then = Scripts.choices(l).first { Self.raw($0) == t.script } ?? Self.chosen(l)
            let native = Self.toNative(t.before, then, l)
            done(Self.fromNative(native, Self.chosen(l), l), native: native)
            return
        }
        if typed.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { done(""); return }
        guard Self.reach(srcLang).contains(l) else {
            // No gloss (Interslavic, until its dictionary's licence is
            // settled): the words stay as typed. Only a code of letters (Latin,
            // Morse, runes) follows the new language; Cyrillic or Glagolitic
            // would spell another language's words in it (owner 261127:
            // English came out in Cyrillic under ISV). Android 3.11.41.
            pairs = [:]; pairsLang = nil
            Layout.language = from
            let n = Self.toNative(typed, Self.chosen(from), from)
            let latin = Self.native(from) == .latin ? n : Script.back(n, Self.native(from))
            Layout.language = l
            switch Self.chosen(l) {
            case .morse: done(Morse.encode(latin, l), native: latin)
            case .runes(let r): done(Runes.encode(latin, r), native: latin)
            default: done(latin)
            }
            return
        }
        // The start of the chain in the alphabet it was written in then.
        let src: String
        if let c = chain {
            let then = Scripts.choices(c.from).first { Self.raw($0) == c.script } ?? Self.chosen(c.from)
            let n = Self.toNative(c.before, then, c.from)
            src = c.from == "sr" ? Scripts.convert(n, .cyrillic, "sr") : n
        } else {
            src = Self.toGloss(typed, from)
        }
        busy = true
        DispatchQueue.global(qos: .userInitiated).async {
            let (joined, found) = Self.translate(src, from: srcLang, to: l)
            DispatchQueue.main.async {
                busy = false
                pairs = found; pairsLang = l
                Layout.language = l
                let native = l == "sr" ? Script.back(joined, .cyrillic) : joined
                done(Self.fromNative(native, Self.chosen(l), l), native: native)
                // Not one word found: say so, instead of a tap that seems to
                // do nothing (owner 261203: Polish `jakoś` into Thai).
                if found.isEmpty { show("∅ \(l.uppercased())") }
                Diag.log("try_result", ["to": l, "from": srcLang, "words_found": found.count])
            }
        }
    }

    /// [text] cut into words and what stands between them: (piece, is a word).
    private static func words(_ text: String) -> [(String, Bool)] {
        var out: [(String, Bool)] = [], word = "", gap = ""
        for ch in text {
            if ch.isLetter {
                if !gap.isEmpty { out.append((gap, false)); gap = "" }
                word.append(ch)
            } else {
                if !word.isEmpty { out.append((word, true)); word = "" }
                gap.append(ch)
            }
        }
        if !word.isEmpty { out.append((word, true)) }
        if !gap.isEmpty { out.append((gap, false)) }
        return out
    }

    /// Thai is written without spaces: a run of Thai that is no entry itself
    /// is cut into the longest entries, left to right, a space between them
    /// (`โต๊ะทำงาน` = `โต๊ะ` + `ทำงาน`; iPhone 13, 261205: the whole run found
    /// nothing). What no entry covers stays together as typed.
    private static func cutThai(_ text: String, _ table: [String: String]) -> String {
        func isThai(_ c: Character) -> Bool { c.unicodeScalars.allSatisfy { (0x0E00...0x0E7F).contains($0.value) } }
        var out = "", run: [Character] = []
        func flush() {
            guard !run.isEmpty else { return }
            defer { run = [] }
            if table[String(run)] != nil { out += String(run); return }
            var parts: [String] = [], rest = "", i = 0
            while i < run.count {
                var n = min(run.count - i, 12), hit = false
                while n >= 1 {
                    let piece = String(run[i..<(i + n)])
                    // One sign alone is a word only next to another word.
                    if table[piece] != nil, n > 1 || piece.unicodeScalars.count > 1 {
                        if !rest.isEmpty { parts.append(rest); rest = "" }
                        parts.append(piece); i += n; hit = true
                        break
                    }
                    n -= 1
                }
                if !hit { rest.append(run[i]); i += 1 }
            }
            if !rest.isEmpty { parts.append(rest) }
            out += parts.joined(separator: " ")
        }
        for ch in text {
            if isThai(ch) { run.append(ch) } else { flush(); out.append(ch) }
        }
        flush()
        return out
    }

    /// [src] (gloss form of [from]) word by word into [to]; words with no
    /// gloss stay as typed. Off the main thread: the tables are large.
    private static func translate(_ src: String, from: String, to: String) -> (String, [String: String]) {
        let direct = from == "pl" || to == "pl"
        let tFrom = Gloss.table(from)
        let src = from == thai ? cutThai(src, tFrom) : src
        let pieces: [(String, Bool)] = direct ? Gloss.pieces(tFrom, src, from: from, to: to)
            : Gloss.tokens(src, lang: from, known: { $0.count > 1 && Gloss.through(from, $0, to: to) != nil })
                .flatMap { w, isWord -> [(String, Bool)] in
                // Word by word, so the TYPED word is at hand: when the Polish
                // entry has no word in [to], the typed word stays - before, the
                // Polish gloss stayed in its place (`a` typed in English came
                // out as "pierwsza litera angielskiego alfabetu", owner 261203).
                // A single letter is not a word to translate.
                guard isWord, w.count > 1, var g = Gloss.through(from, w, to: to) else { return [(w, false)] }
                if w.first!.isUppercase, from != "de" { g = g.prefix(1).uppercased() + g.dropFirst() }
                return [(g, true)]
            }
        var found: [String: String] = [:]
        let knows: (String) -> Bool = { w in
            direct ? Gloss.word(tFrom, w, from: from, to: to) != nil : w.count > 1 && Gloss.through(from, w, to: to) != nil
        }
        for (w, isWord) in Gloss.tokens(src, lang: from, known: knows) where isWord {
            let g: String?
            if direct { g = Gloss.word(tFrom, w, from: from, to: to) }
            else { g = w.count > 1 ? Gloss.through(from, w, to: to) : nil }
            guard let g else { continue }
            let typed = from == "de" ? w : w.lowercased()
            if found[g.lowercased()] == nil { found[g.lowercased()] = typed }
        }
        return (pieces.map(\.0).joined(), found)
    }

    // MARK: words to learn

    /// The last 12 distinct words of the box, longer than one letter, in the
    /// language's own alphabet.
    private var words: [String] {
        var plain = Self.toNative(text, Self.chosen(lang), lang)
        // Text left in the box from another language's alphabet (the keyboard
        // switched language, the text stayed) must not become a card of THIS
        // language in that alphabet: an English card came out in Glagolitic
        // (owner 261203). A Latin language reads it back into Latin.
        if Self.native(lang) == .latin {
            Layout.language = lang
            plain = Script.back(Script.back(plain, .glagolitic), .cyrillic)
        }
        var seen = Set<String>(), out: [String] = []
        for (w, isWord) in Gloss.tokens(plain, lang: lang, known: { _ in false })
        where isWord && w.count > 1 && seen.insert(w.lowercased()).inserted { out.append(w) }
        return Array(out.suffix(12))
    }

    private func reloadKnown() {
        known = Set(Learn.cards(order: AppLangs.codes).map { "\($0.lang)\t\($0.word.lowercased())" })
    }

    private func inDeck(_ w: String) -> Bool { known.contains("\(lang)\t\(w.lowercased())") }

    private func show(_ s: String) {
        toast = s
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) { if toast == s { toast = nil } }
    }

    /// The keyboard may have switched language while the app was away.
    /// The language the box should be in: the keyboard's, or Thai chosen here,
    /// which stays until the keyboard itself changes language.
    private func boxLang() -> String {
        if AppLangs.current != seenKeyboard { appOnly = nil; seenKeyboard = AppLangs.current }
        return appOnly ?? AppLangs.current
    }

    /// The keyboard switched to [now] by itself (space bar, 🌐): the words are
    /// not translated behind the user's back, but Glagolitic or Cyrillic left
    /// in the box of a language written in Latin letters is read back into
    /// them (owner 261203: `telefon` stood in Glagolitic under Norwegian).
    private func adopt(_ now: String) {
        let old = lang
        let before = snap()
        defer { if text != before.text { undoStack.append(before); redoStack = [] } }
        if !text.isEmpty, Self.native(now) == .latin, !Scripts.choices(now).contains(Self.detect(text, old)),
           case .script(let m) = Self.detect(text, old), m != .latin {
            Layout.language = old
            let latin = Script.back(Script.back(text, .glagolitic), .cyrillic)
            text = Self.fromNative(latin, Self.chosen(now), now)
            selection = NSRange(location: (text as NSString).length, length: 0)
        }
        lang = now; turn = nil; written = nil; shown = Self.raw(Self.chosen(now))
        prevSnap = Snap(text: text, lang: now, script: shown)
    }

    // MARK: back and forward

    private struct Snap: Equatable { var text: String, lang: String, script: String }

    private func snap() -> Snap { Snap(text: text, lang: lang, script: Self.raw(Self.chosen(lang))) }

    /// Called on every change of the text: a change larger than one letter
    /// (a chip, ✕, a translation) puts the state before it on the stack.
    private func track() {
        let now = snap()
        defer { prevSnap = now }
        guard let p = prevSnap, p != now else { return }
        if restoring { restoring = false; return }
        if p.text.isEmpty { return }
        if p.lang != now.lang || p.script != now.script || abs(now.text.count - p.text.count) > 1 {
            undoStack.append(p); redoStack = []
            if undoStack.count > 50 { undoStack.removeFirst() }
        }
    }

    private func restore(_ s: Snap) {
        ipaBefore = nil; pron = nil
        if s.lang != lang {
            if s.lang == Self.thai, Self.thaiOnly { appOnly = s.lang }
            else { appOnly = nil; Shared.store.set(s.lang, forKey: "language"); seenKeyboard = s.lang }
            lang = s.lang
        }
        if let c = Scripts.choices(s.lang).first(where: { Self.raw($0) == s.script }) { Self.setChosen(s.lang, c) }
        shown = s.script
        restoring = s.text != text
        text = s.text
        prevSnap = s
        turn = nil; written = nil; pairs = [:]; pairsLang = nil
        selection = NSRange(location: (s.text as NSString).length, length: 0)
        reloadKnown()
    }

    private func undo() {
        guard let s = undoStack.popLast() else { return }
        redoStack.append(snap()); restore(s)
    }

    private func redo() {
        guard let s = redoStack.popLast() else { return }
        undoStack.append(snap()); restore(s)
    }

    private func follow() {
        let now = boxLang()
        if now != lang { adopt(now) }
        if shown.isEmpty { shown = Self.raw(Self.chosen(lang)) }
        followScript()
        reloadKnown()
        // The gloss tables load once, in the background, before the first tap.
        let l = lang
        DispatchQueue.global(qos: .utility).async { if Gloss.has(l) { _ = Gloss.table(l) }; _ = Gloss.table("pl") }
    }

    // MARK: view

    /// A stable name for UI tests (Maestro, XCUITest): the chips' labels change
    /// with the script and the screen language, the identifier does not.
    private static func testId(_ c: Scripts.Choice) -> String {
        switch c {
        case .script(let m): return "script_\(m)"
        case .runes(let r): return "runes_\(r)"
        case .morse: return "morse"
        case .thai: return "thai"
        case .ipa: return "ipa"
        case .tones: return "tones"
        }
    }

    private func chip(_ label: String, id: String, on: Bool, shade: Double, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(.body.weight(on ? .bold : .regular))
                .padding(.horizontal, 12).padding(.vertical, 7)
                .background(on ? Color.accentColor.opacity(0.25) : Color(.systemGray4).opacity(0.6),
                            in: Capsule())
                .opacity(shade)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(id)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    @ViewBuilder private var learnRow: some View {
        if !words.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text(Ui.t("try_learn")).font(.footnote).foregroundStyle(.secondary)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        ForEach(words, id: \.self) { w in
                            let has = inDeck(w)
                            Button(has ? "✓ \(w)" : w) {
                                // German nouns keep their capital, everything else is stored lowercase.
                                let word = lang == "de" ? w : w.lowercased()
                                // A word the box was translated into carries the word it came from.
                                let tr = pairsLang == lang ? pairs[word.lowercased()] ?? "" : ""
                                Learn.add(lang, word, tr: tr)
                                reloadKnown()
                                show("\(Ui.t("learn_added")): \(word)")
                            }
                            .buttonStyle(.bordered)
                            .disabled(has)
                            .opacity(has ? 0.5 : 1)
                        }
                    }
                }
            }
        }
    }

    private var languageRow: some View {
        let _ = tick   // redraw after `drop`
        return HStack {
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(languages, id: \.self) { l in
                            chip(l.uppercased(), id: "lang_\(l)", on: l == lang,
                                 shade: l == lang ? 1 : Gloss.enabled.contains(l) ? 0.75 : 0.4) { go(l) }
                                .simultaneousGesture(LongPressGesture(minimumDuration: 0.5).onEnded { _ in drop(l) })
                                .id(l)
                        }
                    }
                }
                .onAppear { proxy.scrollTo(lang, anchor: .center) }
                .onChange(of: lang) { l in withAnimation { proxy.scrollTo(l, anchor: .center) } }
            }
            Button("⧉") {
                UIPasteboard.general.string = text
                show("✓ \(lang.uppercased())")
            }
            .buttonStyle(.bordered)
            .disabled(text.isEmpty)
        }
    }

    private var scriptRow: some View {
        // Every chip looks equally within reach, also a script the language
        // is not written in (owner 261129: futhorc beside Polish looked locked).
        // `shown` is read so that the row is drawn again when the keyboard's
        // own script key changed the alphabet with the box empty (the choice
        // lives in the store, which SwiftUI does not watch; owner 261222).
        let _ = shown
        let on = pron ?? Self.face(Self.chosen(lang), lang)
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                // Thai: its own script and its two readings, nothing else - Latin
                // and Morse write no Thai, their chips only left for another
                // language (owner 261205).
                let row: [Scripts.Choice] = lang == Self.thai
                    ? [.thai, .tones, .ipa]
                    // Any other language: the scripts it is written in, and IPA -
                    // none it cannot be written in (owner 261205, in place of
                    // "every chip within reach" of 261129).
                    : (lang == "sla" ? Self.six : Self.six.filter(Scripts.choices(lang).contains)) + [.ipa]
                ForEach(row, id: \.self) { c in
                    chip(c.name, id: Self.testId(c), on: c == on, shade: c == on ? 1 : 0.55) { tapScript(c) }
                }
            }
        }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    // No word buttons above the box (Android 3.11.41): `learnRow` stays for later.
                    languageRow
                    scriptRow
                    // Only while ✎ is shown: a UIKit view keeps taking touches
                    // under `opacity(0)` / `allowsHitTesting(false)` (the 🎓 wheels
                    // blocked ✎ in 1.0 (2); tester review 261121). The text lives
                    // in this view's state, so nothing is lost.
                    Group {
                        if active {
                            BoxView(text: $text, selection: $selection, focused: $focused,
                                    placeholder: Ui.t("try_hint"))
                        } else {
                            Color.clear
                        }
                    }
                        .frame(minHeight: 120, alignment: .topLeading)
                        .padding(.trailing, text.isEmpty ? 0 : 34)
                        // The speaker stands before the text, away from ✕ (owner 261205:
                        // ✕ was hit in its place and the translation was gone).
                        .padding(.leading, text.isEmpty || !Speak.can(lang) ? 0 : 36)
                        .overlay(alignment: .topLeading) {
                            if !text.isEmpty, !busy, Speak.can(lang) {
                                Button {
                                    // The box keeps the pronunciation it shows (owner 261205:
                                    // heard while reading IPA, not thrown back to Thai).
                                    Speak.say(Self.toNative(ipaBefore ?? text, Self.chosen(lang), lang), lang)
                                } label: {
                                    Image(systemName: "speaker.wave.2.fill").font(.title3).foregroundStyle(.secondary)
                                        .frame(width: 36, height: 44, alignment: .topLeading).padding(.top, 2)
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain).accessibilityIdentifier("try_speak")
                            }
                        }
                        .overlay(alignment: .topTrailing) {
                            if busy { ProgressView() }
                            else if !text.isEmpty {
                                // One under the other: side by side in an overlay they lay
                                // on top of each other, and a tap on the speaker cleared
                                // the box (owner 261203).
                                VStack(spacing: 14) {
                                // Clear the box in one tap (owner 261121).
                                Button {
                                    text = ""; turn = nil; pairs = [:]; pairsLang = nil
                                    selection = NSRange(location: 0, length: 0)
                                } label: {
                                    Image(systemName: "xmark.circle.fill").font(.title2)
                                        .foregroundStyle(.secondary)
                                        // A finger's worth to hit (layout review 261205: 22 pt).
                                        .frame(width: 44, height: 44, alignment: .topTrailing).contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("✕")
                                }
                            } else if !undoStack.isEmpty {
                                // An emptied box offers its text back where ✕ stood: the row
                                // of arrows below is under the keyboard (owner 261205: ✕ hit
                                // instead of the speaker, the translation gone).
                                Button { undo() } label: {
                                    Image(systemName: "arrow.uturn.backward.circle.fill").font(.title2)
                                        .foregroundStyle(.secondary)
                                        .frame(width: 44, height: 44, alignment: .topTrailing).contentShape(Rectangle())
                                }
                                .buttonStyle(.plain).accessibilityIdentifier("try_undo_box")
                            }
                        }
                    // Back and forward over what the chips and ✕ did to the box (owner
                    // 261203); letter by letter is the keyboard's own ↶.
                    if !undoStack.isEmpty || !redoStack.isEmpty {
                        HStack(spacing: 22) {
                            Button { undo() } label: { Image(systemName: "arrow.uturn.backward") }
                                .disabled(undoStack.isEmpty).accessibilityIdentifier("try_undo")
                            Button { redo() } label: { Image(systemName: "arrow.uturn.forward") }
                                .disabled(redoStack.isEmpty).accessibilityIdentifier("try_redo")
                        }
                        .buttonStyle(.plain).font(.title3).foregroundStyle(.secondary)
                    }
                    // Attribution the licence asks for, under the box the translation lands in.
                    if !Self.reach(lang).isEmpty {
                        // Thai in Latin letters or IPA: what the five tone marks mean, without
                        // words (mid, low, falling, high, rising) - they read like pinyin otherwise.
                        if lang == Self.thai, pron != nil {
                            Text("a –   à ↓   â ↘   á ↑   ǎ ↗").font(.footnote).foregroundStyle(.secondary)
                                .accessibilityIdentifier("tone_legend")
                        }
                        Text("Wiktionary · CC BY-SA 4.0").font(.caption2).foregroundStyle(.secondary)
                    }
                } header: {
                    Text(Ui.head("try_head"))
                }
            }
            .brandTitle(Ui.t("tab_write"))
            .overlay(alignment: .bottom) {
                if let t = toast {
                    Text(t).padding(.horizontal, 14).padding(.vertical, 8)
                        .background(.thinMaterial, in: Capsule()).padding(.bottom, 12)
                }
            }
            .onAppear {
                follow()
                #if DEBUG
                runUiTest()
                #endif
            }
            .onChange(of: active) { if $0 { follow() } }
            .onChange(of: phase) { if $0 == .active { follow() } }
            // The language switched with the space bar: the row follows within
            // a moment, not only after the next letter (owner 261121).
            .onReceive(Timer.publish(every: 0.4, on: .main, in: .common).autoconnect()) { _ in
                guard active, !busy else { return }
                let now = boxLang()
                if now != lang { adopt(now) }
                else { followScript() }
            }
            .onChange(of: text) { _ in
                // A language switched on the keyboard while typing here: the
                // rows follow (the text is not translated behind the user's back).
                track()
                let now = boxLang()
                if now != lang, !busy { adopt(now) }
            }
        }
    }
}

/// A text box that reports its selection (SwiftUI's `TextField` does not on
/// iOS 16), so an alphabet can turn just the selected words.
private struct BoxView: UIViewRepresentable {
    @Binding var text: String
    @Binding var selection: NSRange
    @Binding var focused: Bool
    let placeholder: String

    func makeUIView(context: Context) -> UITextView {
        let v = UITextView()
        v.font = .preferredFont(forTextStyle: .title3)
        v.adjustsFontForContentSizeCategory = true
        v.backgroundColor = .clear
        v.isScrollEnabled = false
        // Autocorrection is left as the system has it, as on Android: the
        // keyboard reads `.no` as a field that asks for no suggestions (the
        // typing course), and this box wants its suggestions.
        v.autocapitalizationType = .sentences
        v.textContainerInset = .zero
        v.textContainer.lineFragmentPadding = 0
        v.delegate = context.coordinator
        // Found by UI tests whatever it holds: the placeholder is gone once
        // there is text, so tests cannot look for it (Maestro, 261123).
        v.accessibilityIdentifier = "write_box"
        v.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        let p = UILabel()
        p.text = placeholder
        p.font = v.font
        p.adjustsFontForContentSizeCategory = true
        p.textColor = .placeholderText
        p.numberOfLines = 0
        p.translatesAutoresizingMaskIntoConstraints = false
        v.addSubview(p)
        NSLayoutConstraint.activate([
            p.topAnchor.constraint(equalTo: v.topAnchor),
            p.leadingAnchor.constraint(equalTo: v.leadingAnchor),
            p.widthAnchor.constraint(equalTo: v.widthAnchor),
        ])
        context.coordinator.placeholder = p
        p.isHidden = !text.isEmpty
        return v
    }

    func updateUIView(_ v: UITextView, context: Context) {
        let c = context.coordinator
        c.parent = self
        c.applying = true
        if v.text != text { v.text = text }
        let len = (v.text as NSString).length
        if selection.upperBound <= len, v.selectedRange != selection { v.selectedRange = selection }
        c.placeholder?.isHidden = !text.isEmpty
        c.applying = false
    }

    @available(iOS 16.0, *)
    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UITextView, context: Context) -> CGSize? {
        let w = proposal.width ?? 320
        let fit = uiView.sizeThatFits(CGSize(width: w, height: .greatestFiniteMagnitude))
        return CGSize(width: w, height: max(fit.height, (uiView.font?.lineHeight ?? 24) * 4))
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, UITextViewDelegate {
        var parent: BoxView
        var applying = false
        weak var placeholder: UILabel?
        init(_ p: BoxView) { parent = p }

        func textViewDidChange(_ v: UITextView) {
            parent.text = v.text
            parent.selection = v.selectedRange
            placeholder?.isHidden = !v.text.isEmpty
        }
        func textViewDidChangeSelection(_ v: UITextView) {
            guard !applying else { return }
            let r = v.selectedRange
            DispatchQueue.main.async { if self.parent.selection != r { self.parent.selection = r } }
        }
        func textViewDidBeginEditing(_ v: UITextView) { parent.focused = true }
        func textViewDidEndEditing(_ v: UITextView) { parent.focused = false }
    }
}
