import UIKit
import os

/// Device-side diagnostics. A keyboard extension cannot be attached to a
/// debugger the way an app can, so when it misbehaves on real hardware the
/// system log is the only witness.
///
/// Read it in Console.app with the device selected in the sidebar. NOT with
/// `idevicesyslog`: that relays the old syslog, which does not carry unified
/// logging below error level, so these notices are invisible there and their
/// absence proves nothing about whether the code ran.
let swipeLog = Logger(subsystem: "com.radoslove.interslavic", category: "isv-swipe")

/// What the keyboard has to provide for swiping to work.
protocol SwipeHost: AnyObject {
    /// The view the gesture and the trail live in.
    var swipeSurface: UIView { get }
    /// Centres of 'a'..'z' in that view's coordinates, and one key's width.
    /// `.zero` marks a letter the current layer does not show.
    var swipeKeyCentres: ([CGPoint], CGFloat) { get }
    /// False while something else owns the finger - the longpress popup, or a
    /// layer without letters.
    var swipeCanBegin: Bool { get }
    func swipeCanStart(at point: CGPoint) -> Bool
    /// A touch begun on the bar's lower edge that the bar has scrolled under.
    func barKeepsTouch(from start: CGPoint) -> Bool
    /// The finger lifted and decoding started; keys pressed from now until
    /// `swipeDidFinish` must wait, or they land BEFORE the word.
    func swipeWillDecode()
    /// Best first, already ranked. Empty means the path decoded to nothing.
    func swipeDidFinish(candidates: [String])
}

/// Recognises a swipe and refuses to be a tap.
///
/// `UIPanGestureRecognizer` begins after about 10 points, which on a key grid
/// is inside the key you are pressing: sloppy taps would be swallowed and the
/// letter would not appear. This one waits for a distance expressed in key
/// widths, so the boundary between "pressed a key" and "started a word" is the
/// same gesture on every screen size.
final class SwipeGestureRecognizer: UIGestureRecognizer {

    /// Set by the host from the live key width.
    var threshold: CGFloat = 22

    private(set) var points: [CGPoint] = []
    /// When each of `points` was sampled, in milliseconds. The decoder reads
    /// the slowest sample near each end as its anchor (Android 3.6.0).
    private(set) var times: [Double] = []
    private var origin: CGPoint = .zero
    /// A touch that travelled but typed no word (Android 3.10.39, 2026-11-18:
    /// a first `tutaj` was not caught and left no line). Called with the exit
    /// (`tap_short`, `cancelled`) so the gesture log shows it.
    var onDrop: ((String, [CGPoint], [Double]) -> Void)?
    /// The finger the swipe follows. Another one touching down mid-swipe
    /// must not teleport the trail (Android 3.5.30, swipePointerId).
    private weak var finger: UITouch?

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesBegan(touches, with: event)
        if finger != nil {
            // A second finger before any swipe began = two-thumb typing, never
            // a swipe: the keys get this whole touch sequence. Once a swipe
            // runs, the other finger is simply not followed.
            if state == .possible { state = .failed }
            return
        }
        guard touches.count == 1, let touch = touches.first else {
            state = .failed
            return
        }
        finger = touch
        origin = touch.location(in: view)
        points = [origin]
        times = [touch.timestamp * 1000]
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesMoved(touches, with: event)
        guard let touch = finger, touches.contains(touch), let view else { return }
        let p = touch.location(in: view)
        points.append(p)
        times.append(touch.timestamp * 1000)

        if state == .possible {
            let dx = p.x - origin.x, dy = p.y - origin.y
            if (dx * dx + dy * dy).squareRoot() >= threshold {
                state = .began
            }
        } else if state == .began || state == .changed {
            state = .changed
        }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesEnded(touches, with: event)
        guard let touch = finger, touches.contains(touch) else { return }
        let gliding = state == .began || state == .changed
        // A touch that moved, typed as one letter. From two samples after the
        // touch-down it leaves a line (`tap_moved`, Android 3.13.149): a failed
        // short glide that typed only its first letter could otherwise be
        // neither confirmed nor ruled out. The letter is the key under the
        // first point of the path.
        if !gliding && points.count >= 9 { onDrop?("tap_short", points, times) }
        else if !gliding && points.count >= 3 { onDrop?("tap_moved", points, times) }
        state = gliding ? .ended : .failed
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesCancelled(touches, with: event)
        // The system took the touch away mid-glide: nothing is typed.
        if (state == .began || state == .changed) && points.count >= 9 {
            onDrop?("cancelled", points, times)
        }
        state = .cancelled
    }

    override func reset() {
        super.reset()
        points = []
        times = []
        finger = nil
    }
}

/// Knows whether a finger is on the keyboard, and recognises nothing: the
/// view is not rebuilt under a finger (Android 3.11.20 - a rebuild mid-touch
/// took the keys away from under a glide and cut it without a trace in the
/// log). It prevents no other recognizer and none prevents it.
final class TouchWatcher: UIGestureRecognizer, UIGestureRecognizerDelegate {

    private var down = 0
    private var since = Date.distantPast
    /// Every finger is up again.
    var onAllUp: (() -> Void)?

    /// A touch whose end never arrived must not hold the keyboard for good:
    /// after 8 s it no longer counts.
    var fingerDown: Bool { down > 0 && Date().timeIntervalSince(since) < 8 }

    init() {
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
        delegate = self
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        if down == 0 { since = Date() }
        down += touches.count
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { lifted(touches.count) }
    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { lifted(touches.count) }

    private func lifted(_ n: Int) {
        down = max(0, down - n)
        if down == 0 { state = .failed; onAllUp?() }
    }

    override func reset() {
        super.reset()
        if down > 0 { down = 0; onAllUp?() }
    }

    override func canPrevent(_ other: UIGestureRecognizer) -> Bool { false }
    override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }

    func gestureRecognizer(_ g: UIGestureRecognizer,
                           shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
}

/// The glide's trail (Android 261201, owner: "delikatniejsza smuga, a nie
/// niebieska kreska"): the theme's text colour, thin, and fading out behind
/// the finger - the newest segments thickest and most opaque, the oldest
/// gone after `fadeMs` - a short tapering wake, not a drawn line.
final class TrailLayer: CALayer {
    var points: [CGPoint] = []
    /// When each point was sampled, in milliseconds.
    var times: [Double] = []
    var ink: CGColor = UIColor.label.cgColor

    private static let fadeMs = 450.0
    private static let alpha = CGFloat(0x70) / 255
    private static let widest: CGFloat = 4, thinnest: CGFloat = 1

    override init() {
        super.init()
        isOpaque = false
        contentsScale = UIScreen.main.scale
    }
    override init(layer: Any) { super.init(layer: layer) }
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    /// No implicit animation: the trail follows the finger at once.
    override func action(forKey event: String) -> CAAction? { event == "opacity" ? super.action(forKey: event) : NSNull() }

    override func draw(in ctx: CGContext) {
        guard points.count > 1, points.count == times.count, let now = times.last else { return }
        ctx.setLineCap(.round)
        for i in 1..<points.count {
            let f = CGFloat(1 - (now - times[i]) / Self.fadeMs)
            guard f > 0, let colour = ink.copy(alpha: Self.alpha * f) else { continue }
            ctx.setStrokeColor(colour)
            ctx.setLineWidth(Self.thinnest + (Self.widest - Self.thinnest) * f)
            ctx.move(to: points[i - 1])
            ctx.addLine(to: points[i])
            ctx.strokePath()
        }
    }
}

/// Owns the gesture, the trail and the decoding.
final class SwipeInput: NSObject, UIGestureRecognizerDelegate {

    private weak var host: SwipeHost?
    private let recognizer = SwipeGestureRecognizer()
    private let trail = TrailLayer()
    private(set) var dictionary: SwipeDictionary?

    /// Where this user's touches sit above the key they mean, in key widths.
    /// Learned from words they KEPT, so a thumb that lands high (or a phone
    /// whose glass makes it look so) stops costing them the first guess.
    private(set) var touchLift: Double = {
        let d = Shared.store
        return d.object(forKey: "touchLift") == nil
            ? SwipeDecoder.defaultTouchLift : d.double(forKey: "touchLift")
    }()
    /// Words the user added with `＋`, lowercase. On this phone only.
    /// Per language; with Full Access shared with the app, which lists them
    /// and can remove one.
    private(set) var userWords: [String] = Shared.userWords(Layout.language)

    /// The language changed (🌐 or the settings): its own words and its list.
    /// The learned thumb offset stays - it belongs to the thumb, not the language.
    func languageChanged() {
        userWords = Shared.userWords(Layout.language)
        picked = Self.loadPicked()
        sample = nil
        dictionary = nil
        loadDictionary()
    }

    /// Saves a word the wordlist lacks (`napiše`, `koležanka`). From then on
    /// it completes and can be swiped. Never leaves the phone.
    func addUserWord(_ word: String) {
        let w = word.lowercased()
        guard !Field.isPrivate, SwipeDictionary.keys(of: w) != nil, !userWords.contains(w) else { return }
        userWords.append(w)
        Shared.setUserWords(userWords, Layout.language)
    }

    /// Takes a `＋` word back (the settings panel's ✕); from then on the
    /// keyboard stops offering it unless the wordlist has it anyway.
    func removeUserWord(_ word: String) {
        userWords.removeAll { $0 == word }
        Shared.setUserWords(userWords, Layout.language)
    }

    private var userWordKeys: [(word: String, keys: [UInt8], freq: Double)] {
        let own = userWords.map { ($0, SwipeDecoder.userWordFreq) }
        return (own + pickedFreqs().sorted { $0.key < $1.key }).compactMap { w, f in
            SwipeDictionary.keys(of: w).map { (w, $0.map(UInt8.init), f) }
        }
    }

    // MARK: - Words picked on the bar

    /// A word of the wordlist that stands low in it and was tapped on the bar
    /// is ranked like one of the user's own words from then on, in the glide
    /// and in the completions. Each tap renews it; left alone, it sinks back to
    /// its place in the list over `pickedDays` and is forgotten. So a word
    /// tapped by mistake goes away by itself. Kept apart from the `＋` words:
    /// those are the user's list (and the app's cards), these are habit.
    /// Word -> time of the last tap. Per language, on this phone only.
    private(set) var picked: [String: Double] = SwipeInput.loadPicked()
    static let pickedDays: Double = 30

    private static var pickedKey: String { "pickedWords." + Layout.language }

    private static func loadPicked() -> [String: Double] {
        let all = Shared.store.dictionary(forKey: pickedKey) as? [String: Double] ?? [:]
        let oldest = Date().timeIntervalSince1970 - pickedDays * 86_400
        return all.filter { $0.value > oldest }
    }

    /// A word was tapped on the bar.
    func notePick(_ word: String) {
        let w = word.lowercased()
        guard !Field.isPrivate, !userWords.contains(w),
              let f = dictionary?.frequency(of: w), Double(f) < SwipeDecoder.userWordFreq
        else { return }
        picked[w] = Date().timeIntervalSince1970
        Shared.store.set(picked, forKey: Self.pickedKey)
    }

    /// The settings panel's ✕ on a picked word.
    func removePicked(_ word: String) {
        picked[word] = nil
        Shared.store.set(picked, forKey: Self.pickedKey)
    }

    /// What each picked word is ranked by now: `userWordFreq` on the day of
    /// the tap, falling evenly to the word's own frequency in `pickedDays`.
    func pickedFreqs() -> [String: Double] {
        guard let dictionary, !picked.isEmpty else { return [:] }
        let now = Date().timeIntervalSince1970
        var out: [String: Double] = [:]
        for (w, at) in picked where !userWords.contains(w) {
            let left = 1 - (now - at) / (Self.pickedDays * 86_400)
            guard left > 0, let f = dictionary.frequency(of: w) else { continue }
            let base = Double(f)
            out[w] = base + max(0, SwipeDecoder.userWordFreq - base) * left
        }
        return out
    }

    /// The last gesture's ends, waiting to learn from until its word is kept.
    private var sample: (start: CGPoint, end: CGPoint, centres: [CGPoint], keyWidth: CGFloat)?

    /// Decoding runs off the main thread. On a 248 840-form lexicon a gesture
    /// touches a few thousand entries, which is fast - but "fast" on the main
    /// thread still means the trail stops moving, and a keyboard that stutters
    /// under the finger feels broken however good its guesses are.
    private let queue = DispatchQueue(label: "isv.swipe.decode", qos: .userInitiated)

    init(host: SwipeHost) {
        self.host = host
        super.init()


        recognizer.addTarget(self, action: #selector(handle(_:)))
        recognizer.delegate = self
        recognizer.onDrop = { [weak self] exit, path, times in self?.logDrop(exit, path, times) }
        // The keys must not also act on a touch that turned into a word.
        recognizer.cancelsTouchesInView = true
        // A tap must reach its key the moment the finger lifts. With the default
        // (true) every key press waited for this recognizer to give up first,
        // which read as "backspace often doesn't catch".
        recognizer.delaysTouchesEnded = false
    }

    func attach() {
        guard let host else { return }
        swipeLog.notice("isv-swipe: attach")
        host.swipeSurface.addGestureRecognizer(recognizer)
        host.swipeSurface.layer.addSublayer(trail)
        loadDictionary()
    }

    private func loadDictionary() {
        // Mapped, so this is cheap - but it is still file I/O and it still
        // happens while the user is looking at the keyboard. Each language's
        // file is mapped once and kept: switching back costs nothing, and a
        // mapped file costs only the pages a glide has touched.
        // ЙЦУКЕН has a file of its own: other keys, other key indices.
        let lang = Self.dictionaryName
        if let kept = loaded[lang] { dictionary = kept; return }
        queue.async { [weak self] in
            guard let url = Bundle.main.url(forResource: lang + "_swipe",
                                            withExtension: "bin") else {
                swipeLog.error("isv-swipe: \(lang, privacy: .public)_swipe.bin NOT in bundle")
                return
            }
            let dict = SwipeDictionary(url: url)
            swipeLog.notice("isv-swipe: \(lang, privacy: .public) dictionary \(dict?.count ?? -1, privacy: .public) forms")
            DispatchQueue.main.async {
                guard let self else { return }
                if let dict { self.loaded[lang] = dict }
                // A switch made while this one loaded wins.
                if Self.dictionaryName == lang { self.dictionary = dict }
            }
        }
    }
    private var loaded: [String: SwipeDictionary] = [:]
    /// The wordlist file of the language and grid in use, without `_swipe.bin`.
    private static var dictionaryName: String {
        Layout.language + (Layout.jcuken ? "_jcuken" : "")
    }

    // MARK: - Gesture

    func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        let ok = host?.swipeCanBegin ?? false
        if !ok, let r = g as? SwipeGestureRecognizer { logDrop("refused_begin", r.points, r.times) }
        return ok
    }

    /// A gesture that ended without a decode, in the gesture log with no words
    /// and its exit, like Android's `GestureLog.resolve(exit)`.
    private func logDrop(_ exit: String, _ path: [CGPoint], _ times: [Double]) {
        guard Shared.gestureLogOn, !Field.isPrivate, let host else { return }
        let (centres, keyWidth) = host.swipeKeyCentres
        Shared.appendGesture([
            "t": Date().timeIntervalSince1970,
            "lang": Layout.language, "script": Script.choice,
            "kw": Double(keyWidth),
            "keys": centres.map { [Double($0.x), Double($0.y)] },
            "path": path.map { [Double($0.x), Double($0.y)] },
            "ms": times.map { $0 - (times.first ?? 0) },
            "words": [String](),
            "exit": exit,
        ])
        swipeLog.notice("isv-swipe: dropped \(exit, privacy: .public), \(path.count, privacy: .public) points")
    }

    func gestureRecognizer(_ g: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        guard let host else { return false }
        return host.swipeCanStart(at: touch.location(in: host.swipeSurface))
    }

    func gestureRecognizer(_ g: UIGestureRecognizer,
                           shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer)
    -> Bool {
        // The longpress lives on the keys and picks accented letters; it and a
        // swipe are different intentions and must not both fire.
        false
    }

    @objc private func handle(_ g: SwipeGestureRecognizer) {
        guard let host else { return }
        let (_, keyWidth) = host.swipeKeyCentres
        if keyWidth > 0 { recognizer.threshold = keyWidth * 0.55 }

        switch g.state {
        case .began:
            // Begun on the bar's lower edge and the bar scrolled under the
            // finger: the bar keeps the touch (Android `bandStrip`).
            if let start = g.points.first, host.barKeepsTouch(from: start) {
                g.isEnabled = false
                g.isEnabled = true
                return
            }
            swipeLog.notice("isv-swipe: gesture began")
            // Rebuilding the key rows puts their layers above ours, so the
            // trail is re-raised at the start of every gesture rather than
            // once at setup.
            host.swipeSurface.layer.addSublayer(trail)
            trail.frame = host.swipeSurface.bounds
            trail.ink = UIColor.label.resolvedColor(with: host.swipeSurface.traitCollection).cgColor
            draw(g.points, g.times)
        case .changed:
            draw(g.points, g.times)
        case .ended:
            let path = g.points
            let times = g.times
            clearTrail()
            decode(path, times: times)
        case .cancelled, .failed:
            clearTrail()
        default:
            break
        }
    }

    /// A glide that began as a hold on a letter and left its strip sideways
    /// (Android 3.13.143, variant 1): decoded like any other.
    func decodeHeld(_ path: [CGPoint], times: [Double]) {
        guard let host, host.swipeCanBegin else { return }
        decode(path, times: times)
    }

    private func decode(_ path: [CGPoint], times: [Double]) {
        guard let host else { return }
        guard let dictionary else {
            swipeLog.error("isv-swipe: gesture ended but dictionary is nil")
            return
        }
        let (centres, keyWidth) = host.swipeKeyCentres
        guard keyWidth > 0 else {
            swipeLog.error("isv-swipe: keyWidth 0 - no letter keys measured")
            return
        }

        host.swipeWillDecode()   // may still learn from the previous gesture
        sample = nil
        let lift = touchLift
        let mine = userWordKeys
        // `q` `w` are `lj` `nj` outside Latin; in Serbian Cyrillic `x` is `dž`.
        // Macedonian has single letters on those keys, so no digraph routes.
        let digraph = Script.mode != .latin && !Layout.singleLetterKeys
        let dzh = digraph && Layout.language == "sr"
        let lang = Layout.language, script = Script.choice
        let polishGlag = Script.rewritesWord
        let hidden = Vulgar.filter(mine: userWords)
        queue.async { [weak self] in
            var decoder = SwipeDecoder(dictionary: dictionary,
                                       keyCentres: centres,
                                       keyWidth: keyWidth,
                                       touchLift: lift,
                                       userWords: mine)
            decoder.digraphKeys = digraph
            decoder.dzhKey = dzh
            decoder.jaKey = digraph && Layout.isvGlagShift
            decoder.polishGlag = polishGlag
            // German `ü ö ä` and Spanish `ñ`: keys of their own, also reached
            // over the plain letter (Android `BASE_ROUTE`).
            decoder.umlautKeys = lang == "de" || lang == "es" || lang == "sv"
            decoder.umlautPairs = lang == "es" ? SwipeDecoder.spanishPairs
                : lang == "sv" ? SwipeDecoder.swedishPairs : SwipeDecoder.germanPairs
            decoder.ueRoute = lang == "de"
            let started = CFAbsoluteTimeGetCurrent()
            let found = decoder.decode(path: path, times: times)
            let decodeMs = (CFAbsoluteTimeGetCurrent() - started) * 1000
            let words = Self.strip(found, dictionary, size: 6, hidden: hidden)
            swipeLog.notice("isv-swipe: \(path.count, privacy: .public) points -> \(words.joined(separator: " "), privacy: .public)")
            let row: [String: Any] = [
                "t": Date().timeIntervalSince1970,
                "lang": lang, "script": script,
                "kw": Double(keyWidth),
                "keys": centres.map { [Double($0.x), Double($0.y)] },
                "path": path.map { [Double($0.x), Double($0.y)] },
                "ms": times.map { $0 - (times.first ?? 0) },
                "words": words,
                "lift": lift,
                "decode_ms": (decodeMs * 10).rounded() / 10,
            ]
            // Nothing is logged in a password, e-mail or address field (Field).
            if !Field.isPrivate {
                Shared.appendGesture(row)
                #if DEBUG
                GestureFile.write(row)
                #endif
            }
            DispatchQueue.main.async {
                self?.sample = (path.first!, path.last!, centres, keyWidth)
                self?.host?.swipeDidFinish(candidates: words)
            }
        }
    }

    // MARK: - Learning the thumb

    /// The last swiped word was kept (the next word or a space followed it):
    /// compare where the path began and ended with that word's first and last
    /// keys, and move the learned lift a little toward what was measured.
    func learn(from word: String) {
        guard let s = sample else { return }
        sample = nil
        if Field.isPrivate { return }   // password, e-mail, address (Field)
        guard var keys = SwipeDictionary.keys(of: word), keys.count >= 2 else { return }
        // In Cyrillic and Glagolitic a word with `lj`/`nj` may have been drawn
        // over the digraph key: measure against the route whose ends lie nearer
        // to where the glide began and ended, or `ljudi` drawn from `љ` reads
        // as a thumb half a row off and drags the learned lift with it.
        let dzh = Layout.language == "sr" && word.lowercased().contains("dž")
        if Script.mode != .latin, !Layout.singleLetterKeys,
           let route = keys.map(UInt8.init).withUnsafeBufferPointer({
               SwipeDecoder.digraphRoute($0, dzh: dzh, ja: Layout.isvGlagShift)
           }) {
            func gap(_ k: [Int]) -> CGFloat {
                guard let a = k.first, let b = k.last,
                      a < s.centres.count, b < s.centres.count else { return .greatestFiniteMagnitude }
                return hypot(s.centres[a].x - s.start.x, s.centres[a].y - s.start.y)
                    + hypot(s.centres[b].x - s.end.x, s.centres[b].y - s.end.y)
            }
            let alt = route.map(Int.init)
            if gap(alt) < gap(keys) { keys = alt }
        }
        guard let a = keys.first, let b = keys.last,
              a < s.centres.count, b < s.centres.count, s.keyWidth > 0
        else { return }
        let first = s.centres[a], last = s.centres[b]
        guard first != .zero, last != .zero else { return }
        let measured = Double((first.y + last.y) - (s.start.y + s.end.y)) / 2 / Double(s.keyWidth)
        // One sloppy word must not drag the keyboard around: wild readings are
        // dropped, the rest only nudge, and the result stays in a sane band.
        guard (-0.3...0.9).contains(measured) else { return }
        // A thumb that lands BELOW the key it aims at is as real as one above
        // (Android 3.6.0, Lift.MIN): a floor at 0 switched compensation off on
        // exactly the phone that needed it. The floor stays at -0.5 rather than
        // opening further - compensating with the WRONG sign measured 45 %
        // top-1 against 78 %, worse than not compensating at all.
        touchLift = min(0.6, max(-0.5, touchLift + 0.1 * (measured - touchLift)))
        Shared.store.set(touchLift, forKey: "touchLift")
    }

    /// Alternatives scoring more than this behind the winner (key widths) are
    /// shapes the finger did not draw (`ide` -> `otče`, `osě`). Measured on noisy synthetic glides, 300 most frequent
    /// forms: at 0.25 the right word, when it came 2nd/3rd, is still shown
    /// 95 % (isv) / 99 % (pl) / 98 % (en), and 63-67 % of the noise goes.
    static let alternativeMargin = 0.25
    /// A far shape may still fill a slot if it is a COMMON word (better
    /// further off, but with sense). Byte = frequency quantile.
    static let farAlternativeFreq: UInt8 = 150

    /// Endings of the aorist and imperfect, the two past tenses nobody writes
    /// in everyday Interslavic (Android `Dictionary.PAST_ENDS`, the same list).
    static let pastEnds: Set<String> = [
        "hmo", "hu", "ste", "sta", "hte", "še", "šę", "h",
        "ahmo", "ahu", "aste", "aše", "ah",
        "ěhmo", "ěhu", "ěste", "ěše", "ěh",
        "jahmo", "jahu", "jaste", "jaše", "jah",
    ]

    /// `longer` is `base` plus an aorist or imperfect ending (`ide` + `h`,
    /// `hu`, `hmo`, `še`, `ste`): not offered as a longer form of the winner.
    static func addsPastEnding(_ base: String, _ longer: String) -> Bool {
        guard longer.count > base.count, longer.hasPrefix(base) else { return false }
        return pastEnds.contains(String(longer.dropFirst(base.count)))
    }

    /// What the strip shows after a glide: the winner, the decoder's runner-up
    /// always (the forms of the winner used to fill the two chips that fit on
    /// a phone), close alternatives, then longer forms of the winner, most
    /// frequent first (`ide` -> `idemo`, `idete`), then far alternatives only
    /// if common.
    static func strip(_ all: [SwipeDecoder.Candidate], _ dictionary: SwipeDictionary,
                      size: Int = 4, hidden: (String) -> Bool = { _ in false }) -> [String] {
        // Swear words are not guessed from a glide while the switch is off.
        let found = all.filter { !hidden($0.word) }
        guard let best = found.first else { return [] }
        var out = [best.word]
        // German writes `essen` and `Essen` as two words with one glide, so a
        // case-only twin is not a duplicate there (Android 3.9.25).
        let german = Layout.language == "de"
        func add(_ w: String) {
            if out.count < size, !hidden(w),
               !out.contains(where: { german ? $0 == w : $0.lowercased() == w.lowercased() }) {
                out.append(w)
            }
        }
        if german, let twin = caseTwin(best.word, dictionary) { add(twin) }
        if found.count > 1 { add(found[1].word) }
        for c in found.dropFirst() where c.score - best.score <= alternativeMargin { add(c.word) }
        let lower = best.word.lowercased()
        if let keys = SwipeDictionary.keys(of: lower) {
            for hit in dictionary.completions(prefix: keys, limit: size * 2) {
                let w = hit.word
                if w.count > best.word.count, w.lowercased().hasPrefix(lower),
                   !(Layout.language == "isv" && addsPastEnding(lower, w.lowercased())) { add(w) }
            }
        }
        for c in found.dropFirst() where c.score - best.score > alternativeMargin {
            if (dictionary.frequency(of: c.word) ?? 0) >= farAlternativeFreq { add(c.word) }
        }
        return out
    }

    /// German: the same word with the other first-letter case, when the list
    /// has it (`essen` <-> `Essen`), else nil (Android `caseTwin`).
    static func caseTwin(_ word: String, _ dictionary: SwipeDictionary) -> String? {
        guard let c = word.first else { return nil }
        let t = (c.isUppercase ? c.lowercased() : c.uppercased()) + word.dropFirst()
        return t != word && dictionary.containsExactCase(t) ? t : nil
    }

    /// The word did not come from this gesture (a completion was tapped, or it
    /// was trimmed by hand), so the gesture says nothing about the thumb.
    func forgetSample() { sample = nil }

    /// Can `text` still grow into a word (wordlist or the user's own)? Asked
    /// when a letter is tapped right after a glide: only then does it EXTEND
    /// the glided word (Android 3.5.39, Dictionary.hasPrefix).
    func canExtend(_ text: String) -> Bool {
        let lower = text.lowercased()
        if userWords.contains(where: { $0.lowercased().hasPrefix(lower) }) { return true }
        guard let dictionary, let keys = SwipeDictionary.keys(of: lower) else { return false }
        return dictionary.hasPrefix(keys)
    }

    /// Does tapping a letter after a glide complete a word MORE frequent than
    /// the glided one (`her` + `e` = `here`)? Asked past the wipe window, up to
    /// `lateExtendWindow` (Android 3.9.13, `LATE_EXTEND_MS`): `her` + `s`
    /// (`hers`) and `the` + `y` (`they`) are rarer, so they keep the space.
    /// The user's own words count as `SwipeDecoder.userWordFreq`.
    func completesCommonerWord(glided: String, joined: String) -> Bool {
        func freq(_ w: String) -> Double {
            let lower = w.lowercased()
            if userWords.contains(where: { $0.lowercased() == lower }) { return SwipeDecoder.userWordFreq }
            return dictionary?.frequency(of: lower).map(Double.init) ?? -1
        }
        return freq(joined) > max(freq(glided), 0)
    }

    /// In the wordlist or the user's own words (exact form, ignoring case).
    /// Like `isKnown`, but false while no wordlist is loaded (Polish
    /// Glagolitic must not split od-/pod-/nad-/przed- + z on a guess).
    func knowsWord(_ word: String) -> Bool {
        let lower = word.lowercased()
        if userWords.contains(where: { $0.lowercased() == lower }) { return true }
        return dictionary?.contains(lower) ?? false
    }

    func isKnown(_ word: String) -> Bool {
        let lower = word.lowercased()
        if userWords.contains(where: { $0.lowercased() == lower }) { return true }
        return dictionary?.contains(lower) ?? true
    }

    /// Words starting with what is being typed by taps. Diacritics fold to
    /// their base key (`č` -> `c`); if the typed part has diacritics, only
    /// words that really start with it are offered.
    /// `known` says whether `typed` itself is a word (wordlist or user's own),
    /// which decides whether the bar offers `＋` to save it.
    func complete(_ typed: String, limit: Int = 3,
                  _ done: @escaping (_ words: [String], _ known: Bool, _ rare: Bool) -> Void) {
        guard let dictionary else { done([], true, false); return }
        let lower = typed.lowercased()
        let folded = lower.replacingOccurrences(of: "ł", with: "l")
            .folding(options: .diacriticInsensitive, locale: nil)
        guard let keys = SwipeDictionary.keys(of: lower) else { done([], true, false); return }
        let exact = lower != folded
        let mine = userWords
        let hidden = Vulgar.filter(mine: mine)
        queue.async {
            var out: [String] = []
            // `rare`: in the list but ranked below the user's own words
            // (`pisanja`). The bar may offer `＋` for it to make it swipeable.
            let freq = dictionary.frequency(of: lower)
            let known = mine.contains(lower) || freq != nil
            let rare = !mine.contains(lower)
                && (freq.map { Double($0) < SwipeDecoder.userWordFreq } ?? false)
            // The user's own words first: they were added because they are used.
            for w in mine where w.hasPrefix(lower) && w != lower && out.count < limit {
                out.append(w)
            }
            // German: `fuer` is also read as `für` (the typewriter spelling),
            // ranked like an umlaut-blind match (Android `ueToUmlaut`).
            let german = Layout.language == "de"
            // `manana` also offers `mañana` (Spanish `ñ` like a German umlaut).
            var hits = dictionary.completions(prefix: keys, limit: limit,
                                              umlautBlind: german || ["es", "sv"].contains(Layout.language))
            if german, lower.contains("ue") || lower.contains("oe") || lower.contains("ae"),
               let ue = SwipeDictionary.keys(of: lower.replacingOccurrences(of: "ue", with: "ü")
                    .replacingOccurrences(of: "oe", with: "ö").replacingOccurrences(of: "ae", with: "ä")) {
                hits += dictionary.completions(prefix: ue, limit: limit, umlautBlind: true,
                                               penalty: SwipeDictionary.umlautSuggestPenalty)
                hits.sort { $0.freq != $1.freq ? $0.freq > $1.freq : $0.word.count < $1.word.count }
            }
            // While typing, a word picked on the bar before gets no lift
            // (owner 261221, variant B, Android 3.13.150): the list's
            // frequency, then the shorter word. The lift still ranks a glide.
            for hit in hits {
                let w = hit.word
                if exact && !w.lowercased().hasPrefix(lower) { continue }
                if w.lowercased() == lower || out.contains(w) || hidden(w) { continue }
                out.append(w)
                if out.count == limit { break }
            }
            DispatchQueue.main.async { done(out, known, rare) }
        }
    }

    // MARK: - Trail

    private func draw(_ points: [CGPoint], _ times: [Double]) {
        guard points.count > 1 else { return }
        trail.points = points
        trail.times = times
        trail.opacity = 1
        trail.setNeedsDisplay()
    }

    private func clearTrail() {
        // Fading out rather than vanishing: the trail is the only feedback that
        // the gesture was seen at all, and cutting it dead reads as a dropped
        // input even when the word lands correctly.
        let fade = CABasicAnimation(keyPath: "opacity")
        fade.fromValue = 1
        fade.toValue = 0
        fade.duration = 0.18
        trail.opacity = 0
        trail.add(fade, forKey: "fade")
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { [weak self] in
            guard let trail = self?.trail, trail.opacity == 0 else { return }
            trail.points = []
            trail.times = []
            trail.setNeedsDisplay()
        }
    }
}

#if DEBUG
/// Test builds only: every gesture as one JSON line in the extension's own
/// container, so the ranking can be tuned on real thumbs instead of synthetic
/// paths. Never compiled into a Release build. Pull it from the Mac with
/// `xcrun devicectl device copy from --domain-type appDataContainer
///  --domain-identifier com.radoslove.interslavic.keyboard ...`.
enum GestureFile {
    static func append(path: [CGPoint], times: [Double], centres: [CGPoint], keyWidth: CGFloat, words: [String], lift: Double) {
        guard let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
        else { return }
        let row: [String: Any] = [
            "t": Date().timeIntervalSince1970,
            "kw": Double(keyWidth),
            "keys": centres.map { [Double($0.x), Double($0.y)] },
            "path": path.map { [Double($0.x), Double($0.y)] },
            "ms": times.map { $0 - (times.first ?? 0) },
            "words": words,
            "lift": lift,
        ]
        write(row)
    }

    /// Any other debug event, same file, marked by `kind`.
    static func note(_ kind: String, _ fields: [String: Any]) {
        var row = fields
        row["kind"] = kind
        row["t"] = Date().timeIntervalSince1970
        write(row)
    }

    static func write(_ row: [String: Any]) {
        guard let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first
        else { return }
        guard var line = try? JSONSerialization.data(withJSONObject: row) else { return }
        line.append(0x0A)
        let url = dir.appendingPathComponent("gestures.jsonl")
        if let h = try? FileHandle(forWritingTo: url) {
            h.seekToEndOfFile(); h.write(line); try? h.close()
        } else {
            try? line.write(to: url)
        }
    }
}
#endif
