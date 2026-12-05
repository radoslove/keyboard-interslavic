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
        return Stage(signs: f[1].components(separatedBy: " "), words: f[2].components(separatedBy: " "))
    }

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
    /// that sit on a letter last, so each has a letter before it), the same
    /// from the other end, then the stage's words.
    static func targets(_ st: Stage) -> [Target] {
        let letters = st.signs.filter { !isMark($0) }, marks = st.signs.filter(isMark)
        var out = st.signs.map { Target(text: String(repeating: $0, count: 3), word: false) }
        if st.signs.count > 1 {
            out.append(Target(text: (letters + marks).joined(), word: false))
            out.append(Target(text: (letters.reversed() + marks.reversed()).joined(), word: false))
        }
        return out + st.words.map { Target(text: $0, word: true) }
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
    @Environment(\.dismiss) private var dismiss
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

    private var stages: [Course.Stage] { Course.thai }
    private var stage: Course.Stage { stages[state.etap] }
    private var targets: [Course.Target] { Course.targets(stage) }
    private var target: Course.Target { targets[min(at, targets.count - 1)] }

    private func done(_ t: Course.Target, _ stage: Int? = nil) -> Bool {
        let k = String(stage ?? state.etap)
        return ((t.word ? state.zrobione : state.klawisze)[k] ?? []).contains(t.text)
    }

    private func stageDone(_ i: Int) -> Bool { Course.targets(stages[i]).allSatisfy { done($0, i) } }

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

    private func check() {
        lookAt = nil
        let p = progress
        guard !p.wrong, p.n == target.text.unicodeScalars.count, !done(target) else { return }
        let k = String(state.etap), t = target
        if t.word { state.zrobione[k, default: []].append(t.text) } else { state.klawisze[k, default: []].append(t.text) }
        Course.save(state)
        if stageDone(state.etap) { Course.takeSet(state.etap) }
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) {
            guard target == t else { return }
            text = ""
            let ts = targets
            if let i = ts.indices.first(where: { $0 > at && !done(ts[$0]) }) ?? ts.indices.first(where: { !done(ts[$0]) }) { at = i }
        }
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

    private static func meaning(_ word: String) -> String {
        let to = Sets.target("th")
        return Sets.live("th", word, own: "", to: to) ?? Sets.live("th", word, own: "", to: "en") ?? ""
    }

    private func reading(_ word: String) -> String {
        let lat = ThaiRoman.convert(word), ipa = Ipa.convert(word, "th")
        return [showLat && lat != word ? lat : "", showIpa && ipa != word ? "[\(ipa)]" : ""]
            .filter { !$0.isEmpty }.joined(separator: "  ")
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
            .background(lit ? Look.chosenFill : Look.surface, in: shape)
            .overlay(shape.strokeBorder(lit ? Look.accent : Look.edge, lineWidth: lit ? 2 : 1))
            .overlay(alignment: .topLeading) {
                if lit, let s = step { Text("\(s)").font(.system(size: 9, weight: .bold)).foregroundStyle(Look.accent).padding(2) }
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

    private var stageRow: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(stages.indices, id: \.self) { i in
                        Button { open(i) } label: {
                            Text(stageDone(i) ? "\(i + 1) ✓" : "\(i + 1)").font(.subheadline).frame(minWidth: 22)
                        }
                        .buttonStyle(LookStyle(kind: i == state.etap ? .chosen : .plain, wide: false))
                        .id(i)
                    }
                }
            }
            .onAppear { proxy.scrollTo(state.etap, anchor: .center) }
        }
    }

    private var signRow: some View {
        HStack(spacing: 6) {
            ForEach(stage.signs, id: \.self) { s in
                Button { lookAt = lookAt == s ? nil : s } label: {
                    VStack(spacing: 0) {
                        Text(Course.shown(s)).font(.system(size: 26))
                        Text(sound(s)).font(.caption2).foregroundStyle(.secondary).lineLimit(1).minimumScaleFactor(0.6)
                    }
                    .frame(maxWidth: .infinity, minHeight: 50)
                }
                .buttonStyle(.plain)
                .background(lookAt == s ? Look.chosenFill : Look.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
        }
    }

    private var targetBlock: some View {
        let t = target
        return VStack(spacing: 2) {
            HStack(spacing: 6) {
                Spacer()
                chip("abc", $showLat, "typing_abc")
                chip("IPA", $showIpa, "typing_ipa")
            }
            if t.word {
                HStack(spacing: 10) {
                    Text(t.text).font(.system(size: 38))
                    if Speak.can("th") {
                        Button { Speak.say(t.text, "th") } label: {
                            Image(systemName: "speaker.wave.2.fill").foregroundStyle(.secondary)
                        }
                        .buttonStyle(.plain)
                    }
                }
                Text(reading(t.text)).font(.subheadline).foregroundStyle(.secondary)
                Text(Self.meaning(t.text)).font(.subheadline)
            } else {
                Text(t.text.unicodeScalars.map { Course.shown(String($0)) }.joined(separator: " ")).font(.system(size: 38))
            }
        }
        .frame(maxWidth: .infinity, minHeight: 92, alignment: .top)
    }

    var body: some View {
        let p = progress
        let all = stageDone(state.etap)
        return GeometryReader { geo in
            ScrollView {
                VStack(spacing: 10) {
                    HStack(spacing: 8) {
                        stageRow
                        Button { dismiss() } label: { Image(systemName: "xmark") }
                            .buttonStyle(LookStyle(kind: .plain, wide: false)).accessibilityIdentifier("typing_close")
                    }
                    signRow
                    targetBlock
                    HStack(spacing: 8) {
                        TextField("", text: $text)
                            .font(.system(size: 26)).multilineTextAlignment(.center)
                            .autocorrectionDisabled().textInputAutocapitalization(.never)
                            .focused($typing)
                            .padding(.vertical, 8)
                            .background(Look.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(p.wrong ? Look.miss : done(target) ? Look.accent : Look.edge, lineWidth: p.wrong ? 2 : 1))
                            .accessibilityIdentifier("typing_box")
                        if all, state.etap + 1 < stages.count {
                            Button { open(state.etap + 1) } label: { Text("→ \(state.etap + 2)") }
                                .buttonStyle(LookStyle(kind: .accent, wide: false)).accessibilityIdentifier("typing_next")
                        }
                    }
                    if all, let name = Course.takeSet(state.etap) {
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
            if !Gloss.enabled.contains("th") { Shared.store.set(Gloss.enabled + ["th"], forKey: "languages") }
            Shared.store.set("th", forKey: "language")
            at = targets.firstIndex { !done($0) } ?? 0
            // Stages typed to the end before this build give their words too.
            for i in stages.indices where stageDone(i) { Course.takeSet(i) }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { typing = true }
        }
        .onDisappear {
            if let b = before, b != "th" { Shared.store.set(b, forKey: "language") }
        }
    }
}
