import SwiftUI
import UIKit

/// The typing course: a script learned on the keyboard, a few signs at a time
/// (owner 261204: "w stylu mistrz klawiatury ... od tych wybranych liter na
/// pierwszy rzut i żeby je naciskać najpierw"). The stages, their signs and
/// their words are the site's course (`kurs_th.json`), written into
/// `course_th.tsv` by `tools/build_th_course_sets.py`: the same material in
/// the same order on the site and in the app.
enum Course {
    struct Stage { let signs: [String], words: [String] }

    private static let lines: [[String]] = {
        guard let u = Bundle.main.url(forResource: "course_th", withExtension: "tsv"),
              let text = try? String(contentsOf: u, encoding: .utf8) else { return [] }
        return text.components(separatedBy: "\n").map {
            $0.trimmingCharacters(in: CharacterSet(charactersIn: "\r")).components(separatedBy: "\t")
        }
    }()

    static let thai: [Stage] = lines.compactMap { f in
        guard f.count == 3, !f[0].hasPrefix("#") else { return nil }
        // Cut at the scalar: a sign that sits on a letter joins the space
        // before it into one character, and `ไ ั` came out as one sign.
        let signs = f[1].unicodeScalars.split(separator: " ").map { String(String.UnicodeScalarView($0)) }
        return Stage(signs: signs, words: f[2].components(separatedBy: " "))
    }

    /// A syllable of a word as written, with its part of the reading.
    struct Syllable: Hashable { let text: String, ipa: String, lat: String }

    /// Every word cut into syllables (`~word`, pieces, IPA, Latin letters):
    /// the tiles over the word (owner 261205: whole syllables, a letter
    /// alone does not sound in the word as it does by itself).
    static let syllables: [String: [Syllable]] = {
        var out: [String: [Syllable]] = [:]
        for f in lines where f.count == 4 && f[0].hasPrefix("~") {
            let t = f[1].components(separatedBy: " "), i = f[2].components(separatedBy: " ")
            let l = f[3].components(separatedBy: " ")
            guard t.count == i.count else { continue }
            out[String(f[0].dropFirst())] = t.indices.map {
                Syllable(text: t[$0], ipa: i[$0], lat: l.count == t.count ? l[$0] : "")
            }
        }
        return out
    }()

    /// The keyboard's Thai keys, row by row: the layer typed plainly and the
    /// one under shift. The generator takes them from the keyboard's own
    /// table and refuses a course whose copy differs.
    private static func layer(_ name: String) -> [[Character]] {
        (lines.first { $0.first == "#" + name } ?? []).dropFirst().map { $0.unicodeScalars.map { Character($0) } }
    }
    static let base = layer("base"), upper = layer("upper")

    /// What was typed, in the shape the site keeps in the browser under the
    /// same name (`kurs_th`: `etap`, `zrobione` = stage index -> words), so an
    /// account can later merge the two by taking every list's union. The key
    /// drills are the app's own (`klawisze`), `zmiana` is the last change.
    struct State: Codable {
        var etap = 0
        var zrobione: [String: [String]] = [:]
        var klawisze: [String: [String]] = [:]
        var zmiana = ""
    }

    static let key = "kurs_th"

    static func load() -> State {
        guard let d = UserDefaults.standard.string(forKey: key)?.data(using: .utf8),
              var s = try? JSONDecoder().decode(State.self, from: d) else { return State() }
        if !(0..<max(thai.count, 1)).contains(s.etap) { s.etap = 0 }
        return s
    }

    static func save(_ s: State) {
        var s = s
        s.zmiana = ISO8601DateFormatter().string(from: Date())
        if let d = try? JSONEncoder().encode(s) { UserDefaults.standard.set(String(data: d, encoding: .utf8), forKey: key) }
    }

    /// The furthest stage opened or typed in.
    static func reached(_ s: State) -> Int {
        max(s.etap, (Array(s.zrobione.keys) + Array(s.klawisze.keys)).compactMap { Int($0) }.max() ?? 0)
    }

    /// The signs of the stages reached so far, as the alphabet cards name
    /// them: the Thai alphabet is learned in the course's portions (owner
    /// 261205), the cards of later stages wait. Nil = every sign (the last
    /// stage reached: the few signs no stage has come with it).
    static func openSigns() -> Set<String>? {
        let r = reached(load())
        guard !thai.isEmpty, r < thai.count - 1 else { return nil }
        return Set(thai[0...r].flatMap(\.signs))
    }

    /// Whether the alphabet card of [sign] (a vowel or a tone mark is
    /// written on อ there) is among [open].
    static func isOpen(_ sign: String, _ open: Set<String>?) -> Bool {
        guard let open else { return true }
        let bare = sign.unicodeScalars.count > 1 ? sign.replacingOccurrences(of: "อ", with: "") : sign
        return open.contains(bare)
    }

    private static let setsKey = "kurs_th_karty"

    /// A stage typed to the end puts its words among the cards (the set
    /// "Thai N", owner 261205), once: cards taken out later stay out.
    /// Returns the set's name when it has words to give.
    @discardableResult static func takeSet(_ stage: Int) -> String? {
        let set = String(format: "thk%02d", stage + 1), target = Sets.target("th")
        let pairs = Sets.words(set, "th", target)
        guard !pairs.isEmpty else { return nil }
        let name = Sets.title(set)
        var given = UserDefaults.standard.array(forKey: setsKey) as? [Int] ?? []
        guard !given.contains(stage) else { return name }
        let hints = Sets.readings(set, "th", target)
        for (w, tr) in pairs {
            var c = Learn.card("th", w)
            c.deck = true
            if c.tr.isEmpty { c.tr = tr }
            if c.ex.isEmpty, let h = hints[w] { c.ex = h }
            if c.cat.isEmpty { c.cat = name }
            Learn.update(c)
        }
        given.append(stage)
        UserDefaults.standard.set(given, forKey: setsKey)
        return name
    }

    static func isMark(_ s: String) -> Bool {
        s.unicodeScalars.first.map { $0.properties.generalCategory == .nonspacingMark } ?? false
    }

    /// One thing to type: a key drill (signs, shown apart) or a word.
    struct Target: Hashable { let text: String; let word: Bool }

    /// A stage: every new sign three times, the new signs in a row (the ones
    /// that sit on a letter last, so each has a letter before it), then the
    /// stage's words.
    static func targets(_ st: Stage) -> [Target] {
        let letters = st.signs.filter { !isMark($0) }, marks = st.signs.filter(isMark)
        var out = st.signs.map { Target(text: String(repeating: $0, count: 3), word: false) }
        if st.signs.count > 1 {
            out.append(Target(text: (letters + marks).joined(), word: false))
        }
        // Words with nothing to show under them (particles: อะ, ระ) go last
        // in their lesson, so it opens with words that mean something (owner 261205).
        let words = st.words.filter { !meaning($0).isEmpty } + st.words.filter { meaning($0).isEmpty }
        return out + words.map { Target(text: $0, word: true) }
    }

    /// While the course is open: the keyboard's language before it, and
    /// whether the course put Thai on the keyboard.
    static let openKey = "kurs_th_otwarty"

    /// The keyboard back to its language, Thai off again if the course put
    /// it there. Called when the course closes - and when the learning tab
    /// comes up, for a course the app was closed in (test review 261205).
    static func giveBack() {
        guard let o = UserDefaults.standard.stringArray(forKey: openKey), o.count == 2 else { return }
        UserDefaults.standard.removeObject(forKey: openKey)
        let on = Gloss.enabled
        let before = o[0].isEmpty || o[0] == "th" ? (on.first { $0 != "th" } ?? "isv") : o[0]
        if o[0] != "th" { Shared.store.set(before, forKey: "language") }
        if o[1] == "1", o[0] != "th", on.count > 1 { Shared.store.set(on.filter { $0 != "th" }, forKey: "languages") }
    }

    static func meaning(_ word: String) -> String {
        // In the screen's language first (owner 261205), then the one of the
        // right wheel, then English.
        let ui = Ui.current == "sr-Cyrl" ? "sr" : Ui.current
        for to in [ui, Sets.target("th"), "en"] {
            if let m = Sets.live("th", word, own: "", to: to) { return m }
        }
        return ""
    }

    static func done(_ s: State, _ t: Target, _ stage: Int) -> Bool {
        ((t.word ? s.zrobione : s.klawisze)[String(stage)] ?? []).contains(t.text)
    }

    static func stageDone(_ s: State, _ i: Int) -> Bool { targets(thai[i]).allSatisfy { done(s, $0, i) } }

    /// The words typed so far, every finished or begun stage: what a review goes through.
    static func typedWords(_ s: State) -> [String] {
        thai.indices.flatMap { i in thai[i].words.filter { (s.zrobione[String(i)] ?? []).contains($0) } }
    }

    /// The words typed in one stage: what a review of that lesson goes through.
    static func typedWords(_ s: State, _ i: Int) -> [String] {
        thai[i].words.filter { (s.zrobione[String(i)] ?? []).contains($0) }
    }

    /// A sign alone as it is shown: one that sits on a letter gets a no-break
    /// space to sit on.
    static func shown(_ sign: String) -> String { isMark(sign) ? "\u{00A0}" + sign : sign }

    /// What was typed, without spaces and carriers.
    static func clean(_ s: String) -> [Unicode.Scalar] {
        s.precomposedStringWithCanonicalMapping.unicodeScalars.filter {
            !$0.properties.isWhitespace && $0.value != 0x200B && $0.value != 0x25CC
        }
    }
}

/// One stage on the screen: its new signs, the thing to type, the box, and a
/// picture of the keyboard with the next key lit. Typed on the real keyboard,
/// which is switched to Thai while the course is open.
struct TypingCourseView: View {
    /// Review: the words typed before, in another order, nothing new.
    var review = false
    @Environment(\.dismiss) private var dismiss
    @State private var again: [Course.Target] = []
    @State private var typedNow = Set<String>()
    @State private var state = Course.load()
    @State private var at = 0
    @State private var text = ""
    @State private var lookAt: String?
    @State private var before: String?
    @FocusState private var typing: Bool
    /// The reading shown: Latin letters, IPA, or both - the site's two chips
    /// (`kurs_zapis`: `lat`, `ipa`).
    @AppStorage("kurs_zapis_lat") private var showLat = true
    @AppStorage("kurs_zapis_ipa") private var showIpa = true
    /// Every sign typed right is heard, a finished word is read whole (owner 261205).
    @AppStorage("kurs_dzwiek") private var sounds = true
    @State private var heard = 0
    @State private var addedThai = false

    private var stages: [Course.Stage] { Course.thai }
    private var stage: Course.Stage { stages[state.etap] }
    private var targets: [Course.Target] { review ? again : Course.targets(stage) }
    private var target: Course.Target {
        targets.isEmpty ? Course.Target(text: "", word: false) : targets[min(at, targets.count - 1)]
    }

    private func done(_ t: Course.Target) -> Bool {
        review ? typedNow.contains(t.text) : Course.done(state, t, state.etap)
    }

    private func stageDone(_ i: Int) -> Bool { Course.stageDone(state, i) }

    /// How much of the target is typed, and whether a wrong sign stands in the box.
    private var progress: (n: Int, wrong: Bool) {
        let want = Array(target.text.unicodeScalars), got = Course.clean(text)
        var n = 0
        while n < got.count, n < want.count, got[n] == want[n] { n += 1 }
        return (n, n < got.count)
    }

    private func open(_ i: Int) {
        state.etap = i
        Course.save(state)
        text = ""; lookAt = nil
        at = targets.firstIndex { !done($0) } ?? 0
    }

    /// A sign as the voice can read it: a mark or a vowel written beside
    /// its letter gets อ to stand on.
    private static func spoken(_ sign: String) -> String {
        if Thai.ipa[sign] != nil { return sign }
        if Thai.ipa[sign + "อ"] != nil { return sign + "อ" }
        return Course.isMark(sign) ? "อ" + sign : sign
    }

    /// One sign heard: a consonant by the voice (its name), a vowel sign by
    /// the recording of its sound alone - the voice read a vowel sign by its
    /// long name (owner 261205: "krótszy dźwięk").
    private static func play(_ sign: String) {
        if Thai.ipa[sign] == nil {
            let base = ipa(sign).replacingOccurrences(of: "ː", with: "")
            if Speak.hasSound(base) { Speak.sound(base); return }
        }
        Speak.say(spoken(sign), "th")
    }

    /// Every sign typed is heard, right or wrong - the wrong one too, so the
    /// key pressed is known by its sound; the whole word at its end (owner 261205).
    private func hear(_ p: (n: Int, wrong: Bool)) {
        let got = Course.clean(text)
        defer { heard = got.count }
        guard sounds, got.count > heard, let last = got.last else { return }
        if target.word, !p.wrong, p.n == target.text.unicodeScalars.count { Speak.say(target.text, "th") }
        else { Self.play(String(last)) }
    }

    /// On to the next thing to type. A word stays until this is asked for
    /// (owner 261205: to look at it and hear it as long as wanted).
    private func advance() {
        text = ""
        let ts = targets
        if let i = ts.indices.first(where: { $0 > at && !done(ts[$0]) }) ?? ts.indices.first(where: { !done(ts[$0]) }) { at = i }
        else if review { dismiss() }
        // A lesson typed to the end and opened again: the next thing in order.
        else if at + 1 < ts.count { at += 1 }
    }

    private func check() {
        lookAt = nil
        let p = progress
        hear(p)
        guard !target.text.isEmpty, !p.wrong, p.n == target.text.unicodeScalars.count, !done(target) else { return }
        let k = String(state.etap), t = target
        if review { typedNow.insert(t.text) } else {
            if t.word { state.zrobione[k, default: []].append(t.text) } else { state.klawisze[k, default: []].append(t.text) }
            Course.save(state)
            if stageDone(state.etap) { Course.takeSet(state.etap) }
        }
        UINotificationFeedbackGenerator().notificationOccurred(.success)
        // Nothing goes on by itself: a drill waits for → as a word does
        // (owner 261205, the same everywhere).
    }

    // MARK: the sounds

    private static func ipa(_ sign: String) -> String {
        Thai.ipa[sign] ?? Thai.ipa["อ" + sign] ?? Thai.ipa[sign + "อ"] ?? ""
    }

    /// Under a sign: the nearest letter and the IPA, each when chosen.
    private func sound(_ sign: String) -> String {
        let ipa = Self.ipa(sign)
        guard !ipa.isEmpty else { return "" }
        // The sound comes back as the IPA itself where no letter is near (ʔ).
        var letter = Alphabets.sound(ipa, .script(.latin), .thai, Ui.current).components(separatedBy: " · ")[0]
        if letter == ipa, !ipa.allSatisfy({ $0.isASCII && $0.isLetter }) { letter = "" }
        return [showLat ? letter : "", showIpa ? "[\(ipa)]" : ""].filter { !$0.isEmpty }.joined(separator: " ")
    }


    private func chip(_ label: String, _ on: Binding<Bool>, _ id: String) -> some View {
        Button { on.wrappedValue.toggle() } label: { Text(label).font(.caption) }
            .buttonStyle(LookStyle(kind: on.wrappedValue ? .chosen : .plain, wide: false))
            .accessibilityIdentifier(id)
    }

    // MARK: the keyboard's picture

    private struct Hit { let row: Int, col: Int, shift: Bool }

    private static func find(_ sign: String) -> Hit? {
        guard let ch = sign.unicodeScalars.first.map(Character.init) else { return nil }
        for (r, row) in Course.base.enumerated() { if let c = row.firstIndex(of: ch) { return Hit(row: r, col: c, shift: false) } }
        for (r, row) in Course.upper.enumerated() { if let c = row.firstIndex(of: ch) { return Hit(row: r, col: c, shift: true) } }
        return nil
    }

    private func cap(_ label: String, lit: Bool, step: Int? = nil, w: CGFloat) -> some View {
        let shape = RoundedRectangle(cornerRadius: 5, style: .continuous)
        return Text(label).font(.system(size: 17)).lineLimit(1).minimumScaleFactor(0.5)
            .frame(width: w, height: 32)
            // The key to press is yellow, as on the course's page (owner 261205).
            .background(lit ? Color.yellow.opacity(0.4) : Look.surface, in: shape)
            .overlay(shape.strokeBorder(lit ? Color.yellow : Look.edge, lineWidth: lit ? 2 : 1))
            .overlay(alignment: .topLeading) {
                if lit, let s = step { Text("\(s)").font(.system(size: 9, weight: .bold)).foregroundStyle(.primary).padding(2) }
            }
    }

    private func board(width: CGFloat) -> some View {
        let p = progress
        let want = Array(target.text.unicodeScalars)
        let next: String? = lookAt ?? (p.wrong || p.n >= want.count ? nil : String(want[p.n]))
        let hit = next.flatMap(Self.find)
        let back = lookAt == nil && p.wrong
        let gap: CGFloat = 3, w = (width - gap * 11) / 12
        let rows = hit?.shift == true ? Course.upper : Course.base
        return VStack(spacing: gap) {
            ForEach(rows.indices, id: \.self) { r in
                HStack(spacing: gap) {
                    if r == 3 { cap("⇧", lit: hit?.shift == true, step: 1, w: w) }
                    ForEach(rows[r].indices, id: \.self) { c in
                        cap(Course.shown(String(rows[r][c])), lit: hit?.row == r && hit?.col == c,
                            step: hit?.shift == true ? 2 : nil, w: w)
                    }
                    if r == 3 { cap("⌫", lit: back, w: w) }
                }
            }
        }
        .accessibilityIdentifier("typing_board")
    }

    // MARK: the screen

    private func tile(_ on: Bool, _ w: CGFloat, _ tap: @escaping () -> Void, @ViewBuilder _ label: () -> some View) -> some View {
        Button(action: tap) { label().frame(width: w).frame(minHeight: 50) }
            .buttonStyle(.plain)
            .background(on ? Look.chosenFill : Look.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    /// The syllable being typed: the one the next sign is in.
    private func current(_ syl: [Course.Syllable]) -> Int {
        var left = progress.n
        for (i, s) in syl.enumerated() {
            left -= s.text.unicodeScalars.count
            if left < 0 { return i }
        }
        return syl.count - 1
    }

    /// Over the target, in its order: the syllables of a word, each with
    /// its reading and its voice; the signs of a drill, each showing its key.
    /// More than fit can be scrolled.
    private func tiles(width: CGFloat) -> some View {
        let t = target
        let syl = t.word ? (Course.syllables[t.text] ?? []) : []
        var signs: [String] = []
        if !t.word { for u in t.text.unicodeScalars where !signs.contains(String(u)) { signs.append(String(u)) } }
        let n = max(t.word ? syl.count : signs.count, 1)
        let w = max(56, (width - 6 * CGFloat(n - 1)) / CGFloat(n))
        let now = t.word ? current(syl) : -1
        return ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(syl.indices, id: \.self) { i in
                        tile(i == now, w, { Speak.say(syl[i].text, "th") }) {
                            VStack(spacing: 0) {
                                Text(syl[i].text).font(.system(size: 24))
                                if showLat, !syl[i].lat.isEmpty { Text(syl[i].lat).font(.caption2).foregroundStyle(.secondary) }
                                if showIpa { Text("[\(syl[i].ipa)]").font(.caption2).foregroundStyle(.secondary) }
                            }
                            .lineLimit(1).minimumScaleFactor(0.6)
                        }
                        .id(i)
                    }
                    ForEach(signs, id: \.self) { s in
                        tile(lookAt == s, w, { lookAt = lookAt == s ? nil : s; Self.play(s) }) {
                            VStack(spacing: 0) {
                                Text(Course.shown(s)).font(.system(size: 26))
                                Text(sound(s)).font(.caption2).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.6)
                            }
                        }
                    }
                }
            }
            .onChange(of: now) { i in if i >= 0 { withAnimation { proxy.scrollTo(i, anchor: .center) } } }
        }
        .accessibilityIdentifier("typing_tiles")
    }

    /// The word itself stays clean (owner 261205): its syllables are read
    /// over it, under it only what it means.
    private var targetBlock: some View {
        let t = target
        return VStack(spacing: 2) {
            if t.word {
                HStack(spacing: 10) {
                    Text(t.text).font(.system(size: 38)).lineLimit(1).minimumScaleFactor(0.5)
                    if Speak.can("th") {
                        Button { Speak.say(t.text, "th") } label: {
                            Image(systemName: "speaker.wave.2.fill").foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                    }
                }
                // The whole word's reading, quiet, in the notations chosen above.
                let syl = Course.syllables[t.text] ?? []
                let lat = showLat ? syl.map(\.lat).filter { !$0.isEmpty }.joined(separator: "-") : ""
                let ipa = showIpa && !syl.isEmpty ? "[" + syl.map(\.ipa).joined(separator: ".") + "]" : ""
                // Only for a word of several syllables: for one syllable the tile
                // above says the same (owner 261205: "po co 2 razy to samo").
                if syl.count > 1, !(lat + ipa).isEmpty {
                    Text([lat, ipa].filter { !$0.isEmpty }.joined(separator: "  "))
                        .font(.footnote).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.6)
                }
                Text(Course.meaning(t.text)).font(.subheadline)
            } else {
                Text(t.text.unicodeScalars.map { Course.shown(String($0)) }.joined(separator: " ")).font(.system(size: 38))
            }
        }
        .frame(maxWidth: .infinity, minHeight: 70)
    }

    var body: some View {
        let p = progress
        let all = !review && stageDone(state.etap)
        let right = !p.wrong && !target.text.isEmpty && p.n == target.text.unicodeScalars.count
        return GeometryReader { geo in
            ScrollView {
                VStack(spacing: 10) {
                    HStack(spacing: 6) {
                        chip(ThaiRoman.label, $showLat, "typing_abc")
                        chip("IPA", $showIpa, "typing_ipa")
                        Button { sounds.toggle() } label: {
                            Image(systemName: sounds ? "speaker.wave.2.fill" : "speaker.slash.fill").font(.caption)
                        }
                        .buttonStyle(LookStyle(kind: sounds ? .chosen : .plain, wide: false))
                        .accessibilityIdentifier("typing_sound")
                        Spacer()
                        Button { dismiss() } label: { Image(systemName: "xmark") }
                            .buttonStyle(LookStyle(kind: .plain, wide: false)).accessibilityIdentifier("typing_close")
                    }
                    // How far the lesson is: the things typed of all there are.
                    ProgressView(value: Double(targets.filter(done).count), total: Double(max(targets.count, 1)))
                        .tint(Look.accent).accessibilityIdentifier("typing_progress")
                    tiles(width: geo.size.width - 24)
                    targetBlock
                    HStack(spacing: 8) {
                        TextField("", text: $text)
                            .font(.system(size: 26)).multilineTextAlignment(.center)
                            .autocorrectionDisabled().textInputAutocapitalization(.never)
                            .focused($typing)
                            .onSubmit { if done(target) { advance() }; typing = true }
                            .padding(.vertical, 8)
                            .background(Look.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(p.wrong ? Color.yellow : right ? Color.green : Look.edge, lineWidth: p.wrong || right ? 2 : 1))
                            // Typed right: a green frame and a tick (owner 261205).
                            .overlay(alignment: .trailing) {
                                if right { Image(systemName: "checkmark.circle.fill").foregroundStyle(.green).padding(.trailing, 10) }
                            }
                            .accessibilityIdentifier("typing_box")
                        // The word typed stays in the box: → takes the next one.
                        if done(target), Course.clean(text).count == target.text.unicodeScalars.count,
                           review || !all || at + 1 < targets.count {
                            Button { advance() } label: { Image(systemName: "arrow.right") }
                                .buttonStyle(LookStyle(kind: .accent, wide: false)).accessibilityIdentifier("typing_go")
                        }
                        if !review, all, state.etap + 1 < stages.count {
                            Button { open(state.etap + 1) } label: { Text("→ \(state.etap + 2)") }
                                .buttonStyle(LookStyle(kind: .accent, wide: false)).accessibilityIdentifier("typing_next")
                        }
                    }
                    if !review, all, let name = Course.takeSet(state.etap) {
                        Text("\(Ui.t("learn_added")): \(name)").font(.caption).foregroundStyle(.secondary)
                    }
                    board(width: geo.size.width - 24)
                }
                .padding(.horizontal, 12).padding(.top, 8)
            }
        }
        .onChange(of: text) { _ in check() }
        .onAppear {
            // The keyboard writes Thai while the course is open, and goes
            // back to its language after it.
            before = Shared.store.string(forKey: "language")
            if !Gloss.enabled.contains("th") {
                Shared.store.set(Gloss.enabled + ["th"], forKey: "languages")
                addedThai = true
            }
            UserDefaults.standard.set([before ?? "", addedThai ? "1" : ""], forKey: Course.openKey)
            Shared.store.set("th", forKey: "language")
            if review { again = Course.typedWords(state, state.etap).shuffled().map { Course.Target(text: $0, word: true) } }
            at = targets.firstIndex { !done($0) } ?? 0
            // Stages typed to the end before this build give their words too.
            for i in stages.indices where stageDone(i) { Course.takeSet(i) }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { typing = true }
        }
        .onDisappear {
            Course.giveBack()
        }
    }
}
