import SwiftUI
import MessageUI
import SafariServices

/// Container app. On iOS a keyboard cannot ship on its own - it needs a host
/// app - so this exists mostly to carry the extension and tell the user how to
/// turn it on. That is also why it stays deliberately small.
@main
struct InterslavicKeyboardApp: App {
    var body: some Scene {
        WindowGroup { RootView().onAppear { Diag.start() } }
    }
}

/// ⚙ keyboard settings | ✎ write | 🎓 learn, as a bar at the TOP like Android
/// `SetupActivity.tabBar`, with big icons (the system tab bar
/// at the bottom was barely visible, and the settings come FIRST - they are
/// what the app is for, the rest is a bonus). The last tab stays chosen; a new
/// install opens on ⚙. All three views stay alive, so the text typed in ✎
/// survives a look at ⚙.
struct RootView: View {
    @State private var tab = UserDefaults.standard.string(forKey: "app_tab") ?? "set"
    /// The screen's language chosen in ⚙: every tab is rebuilt in it.
    @AppStorage("ui_lang") private var uiLang = ""
    @AppStorage(AppTheme.key) private var appTheme = AppTheme.auto.rawValue
    private let tabs = [("set", "⚙"), ("try", "✎"), ("learn", "🎓")]

    private func page(_ key: String, _ v: some View) -> some View {
        v.opacity(tab == key ? 1 : 0)
            .allowsHitTesting(tab == key)
            .accessibilityHidden(tab != key)
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                ForEach(tabs, id: \.0) { key, icon in
                    // The icons at full strength: dimmed to 45 % they were
                    // barely visible on the dark background (owner 261121);
                    // the tab on is marked by its tinted, outlined button.
                    Button { tab = key } label: {
                        Text(icon).font(.system(size: 30))
                            .frame(maxWidth: .infinity, minHeight: 50)
                            .background(tab == key ? Color.accentColor.opacity(0.28) : Color(.systemGray3).opacity(0.55),
                                        in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .stroke(tab == key ? Color.accentColor : .clear, lineWidth: 2))
                    }
                    .buttonStyle(.plain)
                    // An icon alone reads as nothing to VoiceOver and to UI tests
                    // (Maestro found no tab by name, 261123): the tab's name as the
                    // label, a fixed identifier for tests, "selected" on the open one.
                    .accessibilityLabel(Ui.t(["set": "settings_head", "try": "tab_write", "learn": "learn_head"][key]!))
                    .accessibilityIdentifier("tab_\(key)")
                    .accessibilityAddTraits(tab == key ? .isSelected : [])
                }
            }
            .padding(.horizontal, 12).padding(.top, 4).padding(.bottom, 6)
            ZStack {
                page("set", SetupView(active: tab == "set"))
                page("try", TryView(active: tab == "try"))
                page("learn", LearnView(active: tab == "learn"))
            }
            .id(uiLang)
        }
        .preferredColorScheme((AppTheme(rawValue: appTheme) ?? .auto).scheme)
        .onChange(of: tab) {
            UserDefaults.standard.set($0, forKey: "app_tab")
            Diag.log("tab", ["tab": $0])
            // The keyboard must not stay up over another tab, typing into a
            // field that is no longer shown (tester review 261118).
            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        }
    }
}

struct SetupView: View {
    var active = true
    @State private var theme = Shared.theme
    @State private var uiLang = Ui.chosen
    /// Bumped when the script is chosen here: the store is not watched.
    @State private var scriptTick = 0

    @State private var showSources = false

    /// (sign, Commons file, licence, author, page) of every recording in the
    /// app, from `sounds_ipa_credits.tsv` beside the recordings (a copy of
    /// `dictionary/ipa_sounds_credits.tsv`; not `ipa_*.tsv`, which are word tables).
    private static let soundCredits: [(String, String, String, String, String)] = {
        guard let u = Bundle.main.url(forResource: "sounds_ipa_credits", withExtension: "tsv"),
              let text = try? String(contentsOf: u, encoding: .utf8) else { return [] }
        var out: [(String, String, String, String, String)] = []
        text.enumerateLines { line, _ in
            let f = line.components(separatedBy: "\t")
            guard !line.hasPrefix("#"), f.count >= 6 else { return }
            let code = f[0].unicodeScalars.map { String(format: "%04x", $0.value) }.joined(separator: "-")
            guard Bundle.main.url(forResource: "ipa_sound_" + code, withExtension: "m4a") != nil else { return }
            out.append((f[0], f[2], f[3], f[4], f[5]))
        }
        return out
    }()

    private var typingScripts: [Script.Mode] { Script.offered(typing) }
    private var typingChoices: [Scripts.Choice] { Scripts.choices(typing) }

    /// The stored value of an alphabet, as the keyboard and the writing tab keep it.
    private static func raw(_ c: Scripts.Choice) -> String {
        switch c {
        case .script(let m): return m.rawValue
        case .runes(let r): return r.rawValue
        case .morse: return "morse"
        default: return ""
        }
    }

    /// A script by its word in the screen's language; runes and Morse by their signs.
    private func choiceName(_ c: Scripts.Choice) -> String {
        // Proto-Slavic's first mode is Latin on the keys (`Script.offered`).
        if case .script(let m) = c { return Ui.t("script_" + (typing == "sla" && m == .cyrillic ? "latin" : m.rawValue)) }
        return c.name
    }

    /// The language typed, named in the screen's language.
    private var typingName: String {
        let ui = Ui.current
        var n: String?
        if ui != "isv", typing != "isv", typing != "sla" {
            n = Locale(identifier: ui == "sr" ? "sr-Latn" : ui).localizedString(forLanguageCode: typing == "nb" ? "no" : typing)
        }
        let s = n ?? AppLangs.name(typing)
        return s.prefix(1).uppercased() + s.dropFirst()
    }

    /// The keyboard's script of the language typed now (its own store key).
    private var typingScript: Binding<String> {
        let key = typing == "isv" ? "script" : "script_" + typing
        let all = typingScripts
        return Binding(
            get: {
                _ = scriptTick
                let r = Shared.store.string(forKey: key) ?? ""
                return typingChoices.contains { Self.raw($0) == r } ? r : (all.first?.rawValue ?? "latin")
            },
            set: { Shared.store.set($0, forKey: key); scriptTick += 1 })
    }
    @Environment(\.scenePhase) private var phase
    @State private var collectNew = Shared.collectNewOn
    @State private var collectUsage = Shared.collectUsageOn
    @State private var newCount = 0
    @State private var usageCount = 0
    @State private var logOn = Shared.gestureLogOn
    @State private var showLog = false
    /// The language being typed (the keyboard's and ✎'s), for the held letters shown.
    @State private var typing = Shared.store.string(forKey: "language") ?? "isv"
    @State private var versionTaps = 0
    @State private var logCount = 0
    @State private var diagOn = Diag.on
    @State private var diagCount = 0
    /// The file being sent. A sheet bound to an ITEM opens only once the file
    /// exists; `isPresented` + a separate optional opened before the optional
    /// reached the sheet and showed an empty page (iPhone 13, 2026-11-13).
    @State private var mailFile: Outgoing?
    @State private var shareFile: Outgoing?
    /// The privacy policy, shown inside the app (owner 261118: a window
    /// with the page, not a jump out to Safari).
    @State private var webPage: Outgoing?

    // The keyboard's languages and the `＋` words moved to 🎓 (`LearnView`,
    // `AppLangs`), as on Android 3.9.44.

    private func reload() {
        let now = Shared.store.string(forKey: "language") ?? "isv"
        if now != typing { Diag.log("typing_language", ["typing": now]) }
        typing = now
        diagCount = Diag.lines().count
        logCount = Shared.gestureLines().count
        newCount = Shared.counts(Shared.newWordsKey).count
        usageCount = Shared.counts(Shared.usageKey).count
    }

    /// Android's status line: `New words: on · queued: 3 · ranking: on (12) · id: kbd-…`.
    private var status: String {
        let on = Ui.t("st_on"), off = Ui.t("st_off")
        return "\(Ui.t("st_new")): \(collectNew ? on : off) · \(Ui.t("st_queue")): \(newCount) · "
            + "\(Ui.t("st_rank")): \(collectUsage ? "\(on) (\(usageCount))" : off) · id: \(Shared.contributorId)"
    }

    private func write(_ data: Data, _ name: String) -> URL? {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(name)
        return (try? data.write(to: url)) != nil ? url : nil
    }

    /// The word batch under the name the server reads
    /// (`interslove_<contributor>_<RRMMDD_HHMM>.json`, as Android).
    private func sendBatch() {
        guard let data = Shared.batchJSON(),
              let file = write(data, "interslove_\(Shared.contributorId)_\(Self.stamp()).json") else { return }
        send(file, subject: "\(Ui.t("sub_batch")) · \(Shared.contributorId) · \(Self.stamp())")
    }

    /// The log as ONE JSON file for the mail: `interslove-gesty_<RRMMDD_HHMM>.json`
    /// (a hyphen after `interslove`, so the word-batch reader on the server
    /// does not take it for a batch of words).
    private func sendLog() {
        let rows = Shared.gestureLines().compactMap { try? JSONSerialization.jsonObject(with: $0) }
        guard !rows.isEmpty else { return }
        var sys = utsname(); uname(&sys)
        let model = withUnsafeBytes(of: &sys.machine) { String(decoding: $0.prefix(while: { $0 != 0 }), as: UTF8.self) }
        let batch: [String: Any] = [
            "kind": "gestures", "platform": "ios", "version": appVersion,
            "device": model, "system": UIDevice.current.systemVersion,
            "contributor": Shared.contributorId, "rows": rows,
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: batch),
              let file = write(data, "interslove-gesty_\(Self.stamp()).json") else { return }
        send(file, subject: "Interslove iOS · \(Ui.t("log_subject")) · \(Self.stamp())")
    }

    /// The diagnostic log as one JSON file, `interslove-diag_<RRMMDD_HHMM>.json`
    /// (the hyphen keeps it away from the word-batch reader, as the gesture log).
    private func sendDiag() {
        var head = Diag.header
        head["kind"] = "diagnostics"; head["platform"] = "ios"
        head["rows"] = Diag.lines()
        guard let data = try? JSONSerialization.data(withJSONObject: head, options: [.sortedKeys]),
              let file = write(data, "interslove-diag_\(Self.stamp()).json") else { return }
        send(file, subject: "Interslove iOS · \(Ui.t("diag_head")) · \(Self.stamp())")
    }

    private func send(_ file: URL, subject: String) {
        let out = Outgoing(url: file, subject: subject)
        if MFMailComposeViewController.canSendMail() { mailFile = out } else { shareFile = out }
    }

    private var appVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
    }

    /// Version with the build number, "1.0 (5)": what the foot of the settings
    /// shows, so a tester can say which TestFlight build is on the device.
    private var appVersionBuild: String {
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String
        return build.map { "\(appVersion) (\($0))" } ?? appVersion
    }

    private static func stamp() -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyMMdd_HHmm"
        return f.string(from: Date())
    }

    /// A footnote paragraph (with its English gloss in Interslavic mode).
    /// A few held letters of the language being TYPED, as the keyboard shows
    /// them (`Layout.accents(for:)`; for Russian, Ukrainian and Belarusian only
    /// the hold both grids share). The sentence above them stays in the app's
    /// language (owner 261202). Interslavic keeps its whole list - the
    /// digraphs are not guessable. English has no letters of its own to hold.
    private static let holdExamples: [String: [(String, String)]] = [
        "isv": [("c", "č"), ("s", "š"), ("z", "ž"), ("e", "ě"),
                ("d", "dž"), ("l", "lj"), ("n", "nj")],
        "pl": [("a", "ą"), ("e", "ę"), ("l", "ł"), ("z", "ż ź")],
        "cs": [("c", "č"), ("e", "ě é"), ("r", "ř"), ("u", "ů ú")],
        "sk": [("a", "á ä"), ("c", "č"), ("l", "ľ ĺ"), ("o", "ô ó")],
        "sl": [("c", "č"), ("s", "š"), ("z", "ž")],
        "hr": [("c", "č ć"), ("d", "đ"), ("s", "š"), ("z", "ž")],
        "sr": [("c", "č ć"), ("d", "đ"), ("s", "š"), ("z", "ž")],
        "bs": [("c", "č ć"), ("d", "đ"), ("s", "š"), ("z", "ž")],
        "sr-Cyrl": [("ц", "ч ћ"), ("д", "ђ"), ("с", "ш"), ("з", "ж")],
        "mk": [("г", "ѓ"), ("к", "ќ"), ("з", "ж ѕ"), ("с", "ш")],
        "ru": [("е", "ё")],
        "uk": [("і", "ї")],
        "be": [("е", "ё")],
        "bg": [("с", "ш щ"), ("ц", "ч"), ("у", "ю"), ("и", "ѝ")],
        "nb": [("e", "é è ê"), ("o", "ó ò ô"), ("a", "à")],
        // As the keyboard's own table (`Keyboard/Layout.swift`, `accents`).
        "da": [("e", "é è ê"), ("o", "ó ò ô"), ("a", "à")],
        "sv": [("e", "é è ê"), ("o", "ó ò ô"), ("a", "à"), ("u", "ü")],
        "de": [("s", "ß")],
        "it": [("a", "à"), ("e", "è é"), ("i", "ì"), ("o", "ò")],
        "es": [("a", "á"), ("e", "é"), ("i", "í"), ("u", "ú ü")],
        "fr": [("e", "é è ê ë"), ("a", "à â æ"), ("c", "ç"), ("u", "ù û ü")],
        "nl": [("e", "ë é è ê"), ("i", "ï í î"), ("o", "ö ó ô"), ("u", "ü ú û")],
        "ro": [("a", "ă â"), ("i", "î"), ("s", "ș"), ("t", "ț")],
        "sla": [("e", "ě ę"), ("o", "ǫ"), ("c", "č"), ("s", "š ś")],
    ]

    /// Serbian typed in Cyrillic shows the Cyrillic keys.
    private var holdRows: [(String, String)] {
        if typing == "sr", (Shared.store.string(forKey: "script_sr") ?? "") == "cyrillic" {
            return Self.holdExamples["sr-Cyrl"] ?? []
        }
        return Self.holdExamples[typing] ?? []
    }

    private func note(_ key: String) -> some View {
        Text(Ui.body(key)).font(.footnote).foregroundStyle(.secondary)
    }

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
            List {
                // The test box moved to ✎ (`TryView`).
                // The tab's name is the big title (`brandTitle`); sections keep their own heads.
                // The app's language is the first row of the settings (owner
                // 261205: it stood under the steps and the letters, out of sight).
                Section {
                    Picker(Ui.t("ui_lang_pick"), selection: $uiLang) {
                        Text(Ui.t("theme_auto")).tag("")
                        // In the order of the language chips of the writing tab (by code:
                        // BE BG BS CS EN ...), Interslavic in its place and not first
                        // (owner 261205; by name the Latin and Cyrillic names fell apart).
                        ForEach(Ui.names.sorted { $0.0.lowercased() < $1.0.lowercased() }, id: \.0) {
                            Text($0.1).tag($0.0)
                        }
                    }
                    .onChange(of: uiLang) { Ui.choose($0); Diag.log("ui_language", ["ui": Ui.current]) }
                }
                Section(Ui.head("on_head")) {
                    ForEach(1...4, id: \.self) { n in
                        VStack(alignment: .leading, spacing: 2) {
                            Text("\(n). \(Ui.t("step\(n)"))")
                            if let g = Ui.gloss("step\(n)") {
                                Text(g).font(.footnote).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
                // No "Letters" section (owner 261205, asked for more than once): the
                // held letters of the language typed stood here whatever the screen's
                // language was - Polish ą ę under an English screen. `holdRows` stays
                // for the day the list has a place of its own.
                // Polish in Glagolitic (layout v04): Polish only,
                // shown when the app screen is Polish.
                // (The section "Polish in Glagolitic" stood here; the alphabets
                // are described on the website, not in the app: owner 261210,
                // Android 3.13.132.)
                // The app's own language first: the screen everything else is read in.
                Section {
                    // The alphabets of the language typed NOW, not always
                    // Interslavic's three: beside English the row offered
                    // Cyrillic and Glagolitic (owner 261203). A language with
                    // one alphabet has no row.
                    // Every alphabet the keyboard writes this language in - runes and
                    // Morse too, so Norwegian has its row as Polish has (owner 261205).
                    if typing != "th", typingChoices.count > 1 {
                        Picker(typingName + ": " + typingChoices.map(choiceName).joined(separator: " / "),
                               selection: typingScript) {
                            ForEach(typingChoices, id: \.self) { c in Text(choiceName(c)).tag(Self.raw(c)) }
                        }
                    }
                    Picker(Ui.t("theme_pick"), selection: $theme) {
                        Text(Ui.t("theme_auto")).tag(Shared.Theme.auto)
                        Text(Ui.t("theme_light")).tag(Shared.Theme.light)
                        Text(Ui.t("theme_dark")).tag(Shared.Theme.dark)
                    }
                    .onChange(of: theme) { Shared.theme = $0 }
                } footer: {
                    if typingScripts.count > 1, let a = Ui.gloss("script_pick"), let b = Ui.gloss("theme_pick") {
                        Text("\(a) · \(b)")
                    } else if let b = Ui.gloss("theme_pick") { Text(b) }
                }
                // Collecting words: the same two opt-in signals, texts and batch
                // as Android (`Collector`, `Popularity`, "Send to the database").
                Section {
                    Toggle(Ui.t("collect_sw"), isOn: $collectNew)
                        .onChange(of: collectNew) { Shared.collectNewOn = $0 }
                    note("collect_body")
                    Toggle(Ui.t("pop_sw"), isOn: $collectUsage)
                        .onChange(of: collectUsage) { Shared.collectUsageOn = $0 }
                    note("pop_body")
                    Text(status).font(.footnote).foregroundStyle(.secondary)
                    Button(Ui.t("btn_batch"), action: sendBatch)
                        .disabled(newCount == 0 && usageCount == 0)
                    Button(Ui.t("btn_clear"), role: .destructive) {
                        Shared.clearCounts(Shared.newWordsKey); reload()
                    }.disabled(newCount == 0)
                } header: {
                    Text(Ui.head("collect_head"))
                }
                // Privacy LAST, right above the version line, where one looks for
                // it (owner 261118: between the sections it could not be found).
                // Sources and licences: what the licences of the recordings and of
                // the dictionary data ask to be shown in the app itself - authors,
                // licence, the page of the original, and that the files were changed.
                // Proper names and a legal note, the same in every screen language.
                Section {
                    DisclosureGroup("© Wikimedia Commons · Wiktionary · CC BY-SA", isExpanded: $showSources) {
                        Text("Sounds of single IPA signs: recordings from Wikimedia Commons by the authors listed below. Every file was changed: cut to the first saying of the sound, faded out, re-encoded to mono AAC. The changed files are offered under the licence of their originals (CC BY-SA 3.0 or 4.0; one is in the public domain) and are not covered by the licence of the app's code.")
                            .font(.footnote).foregroundStyle(.secondary)
                        Text("Word meanings, pronunciations (IPA) and Thai readings: Wiktionary (Polish and English editions), CC BY-SA 4.0, selected and rearranged for this app.")
                            .font(.footnote).foregroundStyle(.secondary)
                        // The text of each licence and the two dictionaries, as
                        // both versions of the licence ask (3.0 §4(a), 4.0
                        // §3(a)(1)(C)); Android `Sources.kt`.
                        ForEach([("CC BY-SA 3.0 · creativecommons.org/licenses/by-sa/3.0/", "https://creativecommons.org/licenses/by-sa/3.0/"),
                                 ("CC BY-SA 4.0 · creativecommons.org/licenses/by-sa/4.0/", "https://creativecommons.org/licenses/by-sa/4.0/"),
                                 ("Wiktionary (pl) · pl.wiktionary.org", "https://pl.wiktionary.org/"),
                                 ("Wiktionary (en) · en.wiktionary.org", "https://en.wiktionary.org/")], id: \.1) { l in
                            Button(l.0) { webPage = Outgoing(url: URL(string: l.1)!) }.font(.footnote)
                        }
                        ForEach(Self.soundCredits, id: \.0) { c in
                            Button {
                                if let u = URL(string: c.4) { webPage = Outgoing(url: u) }
                            } label: {
                                HStack(alignment: .firstTextBaseline) {
                                    Text(c.0).font(.system(.body, design: .serif)).frame(width: 34, alignment: .leading)
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text(c.3).font(.footnote)
                                        Text(c.1 + " · " + c.2).font(.caption2).foregroundStyle(.secondary)
                                    }
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                Section(Ui.head("privacy_head")) {
                    note("privacy_body")
                    // The full policy, linked from inside the app as the stores
                    // ask (Android 3.10.1, `PRIVACY_URL`).
                    Button(Ui.t("privacy_link")) {
                        // The project's own domain, in the screen's language
                        // (Android 3.12.114): the site reads `?lang=` first. Its
                        // Serbian codes are the other way round: `sr` is
                        // Cyrillic there, `sr-Latn` Latin. The old address keeps
                        // working for the versions already out.
                        let ui = Ui.current
                        let code = ui == "sr" ? "sr-Latn" : ui == "sr-Cyrl" ? "sr" : ui
                        webPage = Outgoing(url: URL(string: "https://www.interslove.org/?lang=\(code)#privacy")!)
                    }
                }
                Section {
                    // A button, not a tap gesture: in the list row the gesture
                    // never fired (iPhone and simulator, 261202), so five taps
                    // opened nothing.
                    Button {
                        versionTaps += 1
                        if versionTaps >= 5 { showLog = true }
                    } label: {
                        Text("Interslove \(appVersionBuild)")
                            .font(.footnote).foregroundStyle(.secondary)
                            .frame(maxWidth: .infinity)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("version_line")
                }
                // "My words" moved to 🎓 (`LearnView`), as on Android 3.9.44.
                // The gesture log is for error reports, not for everyday use:
                // hidden until the version line is tapped five times, and
                // shown for good once recording is on.
                // BELOW the version line (owner 261202): above it they opened out of
                // sight and five taps seemed to do nothing; here they unfold under
                // the finger and the list scrolls to them.
                if showLog || logOn || diagOn {
                    Section {
                        Toggle(Ui.t("log_toggle"), isOn: $logOn)
                            .onChange(of: logOn) { Shared.gestureLogOn = $0 }
                        Text(logCount == 0 ? Ui.t("log_empty") : "\(Ui.t("log_count")) \(logCount)")
                            .foregroundStyle(.secondary)
                        Button(Ui.t("log_send"), action: sendLog).disabled(logCount == 0)
                        Button(Ui.t("log_clear"), role: .destructive) {
                            Shared.clearGestures(); reload()
                        }.disabled(logCount == 0)
                    } header: {
                        Text(Ui.head("log_head")).id("log_sections")
                    } footer: {
                        Text(Ui.body("log_body") + "\n\n" + Ui.body("log_privacy"))
                    }
                    // The diagnostic log, on the same terms as the gesture log.
                    Section {
                        Toggle(Ui.t("diag_toggle"), isOn: $diagOn)
                            .onChange(of: diagOn) { Diag.on = $0; reload() }
                        Text(diagCount == 0 ? Ui.t("log_empty") : "\(Ui.t("diag_count")) \(diagCount)")
                            .foregroundStyle(.secondary)
                        Button(Ui.t("log_send"), action: sendDiag).disabled(diagCount == 0)
                        Button(Ui.t("log_clear"), role: .destructive) {
                            Diag.clear(); reload()
                        }.disabled(diagCount == 0)
                    } header: {
                        Text(Ui.head("diag_head"))
                    } footer: {
                        Text(Ui.body("diag_body"))
                    }
                }
            }
            .onChange(of: showLog) { on in
                guard on else { return }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) {
                    withAnimation { proxy.scrollTo("log_sections", anchor: .top) }
                }
            }
            }
            .brandTitle(Ui.t("settings_head"))
            .onAppear(perform: reload)
            .onChange(of: active) { if $0 { reload() } }
            .onChange(of: phase) { if $0 == .active { reload() } }
            .sheet(item: $mailFile) { f in
                MailView(file: f.url, subject: f.subject,
                         body: "Interslove \(appVersion) (iOS) · \(f.url.lastPathComponent)")
            }
            .sheet(item: $shareFile) { f in ShareSheet(items: [f.url]) }
            .sheet(item: $webPage) { p in WebSheet(url: p.url).ignoresSafeArea() }
        }
    }
}

/// The same mailbox as the Android "Send to the database" button.
private let logMailbox = "interslove.keyboard@gmail.com"

private struct MailView: UIViewControllerRepresentable {
    let file: URL, subject: String, body: String
    @Environment(\.dismiss) private var dismiss

    func makeCoordinator() -> Coordinator { Coordinator(dismiss: dismiss) }
    func makeUIViewController(context: Context) -> MFMailComposeViewController {
        let vc = MFMailComposeViewController()
        vc.mailComposeDelegate = context.coordinator
        vc.setToRecipients([logMailbox])
        vc.setSubject(subject)
        vc.setMessageBody(body, isHTML: false)
        if let data = try? Data(contentsOf: file) {
            vc.addAttachmentData(data, mimeType: "application/json", fileName: file.lastPathComponent)
        }
        return vc
    }
    func updateUIViewController(_ vc: MFMailComposeViewController, context: Context) {}

    final class Coordinator: NSObject, MFMailComposeViewControllerDelegate {
        let dismiss: DismissAction
        init(dismiss: DismissAction) { self.dismiss = dismiss }
        func mailComposeController(_ c: MFMailComposeViewController,
                                   didFinishWith result: MFMailComposeResult, error: Error?) { dismiss() }
    }
}

/// No mail account on the phone: the system share sheet with the same file.
private struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}

/// A web page in a window over the app, with Safari's own Done button.
private struct WebSheet: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> SFSafariViewController { SFSafariViewController(url: url) }
    func updateUIViewController(_ vc: SFSafariViewController, context: Context) {}
}

private struct Outgoing: Identifiable {
    let url: URL
    var subject = ""
    var id: URL { url }
}
