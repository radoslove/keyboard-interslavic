import UIKit

/// Interslavic keyboard extension.
///
/// Deliberately plain UIKit: a keyboard extension runs under a hard memory cap,
/// and every framework pulled in here is memory the keys have to share.
///
/// Not implemented yet, in rough order of how much they are missed:
///   - numeric layer switching is wired but the layer is minimal
///   - no key-press sound (a keyboard without full access may not play one)
///
/// Swiping lives in `SwipeInput` / `SwipeDecoder`; this class only lends it the
/// key geometry and puts the chosen word into the document.
final class KeyboardViewController: UIInputViewController {

    private enum ShiftState { case off, on, locked }

    private var shift: ShiftState = .on {        // sentence start
        didSet { if shift == .off { shiftByHand = false } }
    }
    /// Shift was pressed, not armed by the text. The automatic re-arm must
    /// not take it back: a press mid-sentence was undone by the next
    /// `textDidChange`, so the second press (meant for Caps Lock) only turned
    /// it on again (after the next letter it went back to small).
    private var shiftByHand = false
    private var showingNumeric = false
    /// The `#+=` page of the numeric layer.
    private var showingSymbols = false
    /// The emoji panel behind 😀, in place of the letter rows.
    private var showingEmoji = false
    /// The settings panel in place of the letters (hold `123` -> ⚙).
    private var showingSettings = false
    /// The ⚙ panel's scroll view and where it stood; back to the top only when
    /// the panel is opened again.
    private weak var settingsScroll: UIScrollView?
    private var settingsOffset: CGFloat = 0
    private var rowsStack: UIStackView!
    private var letterButtons: [UIButton] = []
    private var popup: UIView?
    private var popupStrip: UIStackView?
    /// The strip shows the variants mirrored (first one on the right).
    private var popupOpensLeft = false
    private var variantLabels: [UILabel] = []
    private var selected = 0

    private var swipeInput: SwipeInput!
    private var suggestionBar: UIScrollView!
    /// ↶ ↷ and the two ways the bar is pinned on its left: after them, or at
    /// the keyboard's edge while they step aside for words.
    private var undoButton: UIButton?
    private var redoButton: UIButton?
    private var barAfterUndo: NSLayoutConstraint?
    private var barAtEdge: NSLayoutConstraint?
    /// The bar's scroll position when a touch came down, for `barKeepsTouch`.
    private var barScrollAtTouch: CGFloat = 0
    private var suggestionButtons: [UIButton] = []
    private weak var titloButton: UIButton?
    /// What the last swipe put in, so tapping another suggestion knows how much
    /// to take back out.
    private var lastSwipedWord: String?
    /// When that word went in. A backspace inside `wipeWindow` means "wrong
    /// word" and takes it whole; later it deletes one letter, because in
    /// Interslavic the stem is usually right and only the ending needs fixing.
    /// Mirrors the Android keyboard (SWIPE_WIPE_WINDOW_MS).
    private var swipeCommittedAt = Date.distantPast
    private static let wipeWindow: TimeInterval = 1.2
    /// How long after a glide a letter may still complete a MORE frequent
    /// word (Android `LATE_EXTEND_MS`).
    private static let lateExtendWindow: TimeInterval = 8
    /// Smart space: a swiped word gets its space BEFORE it, never after, and
    /// owes one to whatever comes next. A trailing space doubled up with the
    /// space bar habit (`Kako  se`) and sat between a word and its punctuation.
    private var pendingSpace = false
    /// `.` `!` `?` typed where a glide owed its space (Android smart space):
    /// the sentence has ended even though no space follows yet.
    private var stopAfterGlide = false
    /// The caret was last moved by hand: the word before it is finished, so
    /// Shift re-cases it (Android `caretByHand`, 3.9.28).
    private var caretByHand = false
    /// Backspace took the space or mark after a word and stopped at its last
    /// letter: that word is finished, so Shift re-cases it too (Android
    /// `backToWord`, owner 261201).
    private var backToWord = false
    private var ownCaretMoveAt = Date.distantPast
    /// Our own last edit: a text change reported this soon after is ours.
    private var ownEditAt = Date.distantPast
    /// The last letter typed in Interslavic Glagolitic was ḍ (no dzelo after it).
    private var isvSplitD = false
    /// The candidates of the last swipe, kept so a rejected word can be
    /// replaced by tapping the next one.
    private var lastCandidates: [String] = []
    /// The partly typed word the bar is completing; nil when the bar shows
    /// swipe candidates instead.
    private var completingPrefix: String?
    private var backspaceRepeat: Timer?
    /// " " when a swiped word went in right before more text and brought its
    /// own space after it (`byh dobra |možlivost`); empty otherwise.
    private var swipeSuffix = ""
    /// Between the finger lifting and the word landing. Keys pressed then are
    /// held back: a quick space used to land BEFORE the word and look missed.
    private var decoding = 0
    private var queuedKeys: [() -> Void] = []
    /// After ⌫ took the last letter of a glided word: the stem left standing
    /// and that glide's guesses; a hold that outlasts 0.45 s wipes the stem
    /// and offers the guesses.
    private var trimAfterWipe: (stem: String, guesses: [String])?
    private var wipedSuffix = ""
    /// Whether the next word is owed a space, from the text before the caret
    /// (`Spacing`, owner 261209, Android 3.13.125): none at the field or line
    /// start, none after an opening bracket or quote. A field that reports no
    /// text before the caret although it holds some falls back to the space
    /// owed by the last word.
    private var owesSpace: Bool {
        let before = contextBefore ?? ""
        if before.isEmpty { return doc.hasText && pendingSpace }
        return Spacing.leadSpace(before)
    }

    private var insideWipeWindow: Bool {
        Date().timeIntervalSince(swipeCommittedAt) <= Self.wipeWindow
    }

    // MARK: - Lifecycle

    override func viewDidLoad() {
        super.viewDidLoad()
        // Before anything is read: with Full Access the words and settings
        // live in the group the app shares; without it, in this extension.
        Shared.fullAccess = hasFullAccess
        Shared.adoptLocalWords(Layout.language)
        Shared.adoptLocalLift()
        applyTheme()
        view.backgroundColor = UIColor.secondarySystemBackground
        buildSuggestionBar()
        touchWatcher.onAllUp = { [weak self] in
            DispatchQueue.main.async {
                guard let self, self.buildPending, !self.touchWatcher.fingerDown else { return }
                self.buildKeyboard()
                self.refreshCompletions()
            }
        }
        view.addGestureRecognizer(touchWatcher)
        buildKeyboard()
        swipeInput = SwipeInput(host: self)
        swipeInput.attach()
        swipeLog.notice("isv-swipe: keyboard loaded, swipe build")
    }

    // Shift starts armed at load, and the extension is reloaded every time
    // the user comes back from another app - so returning from the dictionary
    // to the middle of a sentence typed the next word with a capital
    // (`byh Dobra`). Ask the text instead, on appearing and on every cursor move.
    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        applyTheme()
        followApp()
        readField()
        // A tap on a language in the ✎ tab with the box empty changes no
        // text, so `textDidChange` never comes (owner 261121, test 1: CS
        // arrived only after a trip to the learning tab). Ask the store a
        // few times a second while the keys are on screen - two strings.
        appWatch?.invalidate()
        appWatch = Timer.scheduledTimer(withTimeInterval: 0.4, repeats: true) { [weak self] _ in
            self?.followApp()
        }
        lastSwipedWord = nil
        pendingSpace = false
        rearmShiftIfSentenceStart()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        appWatch?.invalidate()
        appWatch = nil
        Emails.flush()
    }

    /// The `123` page is up because the field asked for digits, not the user.
    private var numericByField = false

    /// The field under the keyboard (Android `Field`, `onInputStarted`): a
    /// field for numbers opens on `123`, and the next ordinary field gets the
    /// letters back if it was the field that opened the digits. Leaving an
    /// e-mail field keeps its address (`Emails`).
    private func readField() {
        guard Field.read(textDocumentProxy) else { return }
        // A new field: what it already holds is not the word typed now.
        wordFloor = contextBefore ?? ""
        if shift == .off { shiftByHand = false }
        Emails.flush()
        if Field.digits {
            if !showingSettings, !showingNumeric || showingEmoji {
                showingNumeric = true
                showingSymbols = false
                showingEmoji = false
                numericByField = true
                buildKeyboard()
            }
        } else if numericByField {
            numericByField = false
            if showingNumeric {
                showingNumeric = false
                showingSymbols = false
                buildKeyboard()
            }
        }
        if swipeInput != nil { refreshCompletions() }
    }

    private var appWatch: Timer?

    /// The language and script the keys were last built for.
    private var builtLanguage = ""
    private var builtChoice = ""

    /// The ✎ tab of the app (261121, Android 3.11.13 `switchToLanguage`)
    /// sets the language and script in the shared store while this keyboard
    /// may stay on screen; `Layout.language` is kept in memory, so the store
    /// is asked again here. Cheap: two strings compared on every letter, the
    /// keys rebuilt only when one of them really changed. No haptic - the
    /// change did not come from a finger on the keyboard.
    private func followApp() {
        guard swipeInput != nil else { return }
        let saved = Shared.store.string(forKey: "language") ?? ""
        if saved != Layout.language || !Layout.enabled.contains(Layout.language) {
            Layout.forgetLanguage()
        }
        let lang = Layout.language
        if lang != builtLanguage {
            swipeLog.notice("isv-swipe: language from the app \(lang, privacy: .public)")
            switchLanguage(to: lang, haptic: false)
        } else if Script.choice != builtChoice {
            swipeLog.notice("isv-swipe: script from the app \(Script.choice, privacy: .public)")
            buildKeyboard()
            refreshCompletions()
        }
    }

    /// The theme picked in the app (Android 3.5.27): auto follows the phone.
    private func applyTheme() {
        switch Shared.theme {
        case .auto: view.overrideUserInterfaceStyle = .unspecified
        case .light: view.overrideUserInterfaceStyle = .light
        case .dark: view.overrideUserInterfaceStyle = .dark
        }
    }

    override func textDidChange(_ textInput: UITextInput?) {
        super.textDidChange(textInput)
        doc.fieldChanged()
        followApp()
        readField()
        rearmShiftIfSentenceStart()
        caretMaybeMoved()
    }

    /// A custom keyboard is told about a caret moved by hand through
    /// `textDidChange`, not `selectionDidChange` (after the caret was moved
    /// the bar stayed empty). The glided word no longer right
    /// before the caret means the caret moved: the glide's alternatives would
    /// land at the new place, so they go, and the bar offers words for the
    /// word the caret is in now. Looked at twice, 0.15 s apart, because some
    /// apps report the text before the cursor late.
    private func caretMaybeMoved(confirmed: Bool = false) {
        guard Date().timeIntervalSince(ownCaretMoveAt) > 0.4, decoding == 0,
              confirmed || Date().timeIntervalSince(ownEditAt) > 0.3 else { return }
        if let word = lastSwipedWord, (contextBefore ?? "").hasSuffix(word + swipeSuffix) { return }
        if lastSwipedWord == nil && !pendingSpace && completingPrefix == nil && tappedWord == nil {
            // Nothing of ours to drop; still, the bar follows the caret.
            if !confirmed { refreshCompletions() }
            return
        }
        guard confirmed else {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { [weak self] in
                self?.caretMaybeMoved(confirmed: true)
            }
            return
        }
        // Our own typing keeps `tappedWord` in step with the text; a caret
        // that moved leaves it behind.
        if lastSwipedWord == nil, let t = tappedWord,
           Script.toLatin(trailingWord(contextBefore ?? "")).hasSuffix(t) { return }
        caretByHand = true
        // A caret moved by hand lands wherever it lands, so a capital taken
        // away by hand means nothing here and the text decides again.
        if shift == .off { shiftByHand = false; rearmShiftIfSentenceStart() }
        lastCandidates = []
        lastSwipedWord = nil
        swipeSuffix = ""
        tappedWord = nil
        pendingSpace = false
        stopAfterGlide = false
        refreshCompletions()
    }

    /// The user moved the cursor: the Polish Glagolitic word we were building
    /// is no longer the one before it.
    override func selectionWillChange(_ textInput: UITextInput?) {
        super.selectionWillChange(textInput)
        glagWord = nil
    }

    /// The caret moved by hand: the glide's alternatives would land at the new
    /// place (Android 3.9.27, `E Essensssen`), so they go, and the bar offers
    /// words for where the caret is now.
    override func selectionDidChange(_ textInput: UITextInput?) {
        super.selectionDidChange(textInput)
        doc.fieldChanged()
        caretMaybeMoved()
    }

    /// A whole word in the current script; in Polish Glagolitic with the
    /// od-/pod-/nad-/przed- + z split applied first.
    private func outWord(_ latin: String) -> String {
        guard Script.rewritesWord else { return Script.out(latin) }
        return Script.out(Script.splitPrefixD(latin, known: swipeInput.knowsWord))
    }

    /// Polish Glagolitic: the word being typed, in the keyboard's Latin (with
    /// the ẑ ō ď markers) and as it stands on screen. Some apps report the text
    /// before the cursor late, so a fast second letter read the word from
    /// before the previous one and joined the letters wrong (`jak`, `dzień`).
    /// Kept from our own writes; any other key clears it.
    private var glagWord: (latin: String, shown: String)?

    // MARK: - Building

    /// A rebuild asked for while a finger is on the glass (script or language
    /// from the app, a page change) waits for the lift (owner 261127, Android
    /// 3.11.20). What a key does on its own lift rebuilds at once: by then
    /// the watcher has seen the touch end.
    private let touchWatcher = TouchWatcher()
    private var buildPending = false
    /// The last `strip` line of the test-round log (`logStrip`).
    private var lastStripLog = ""

    private func buildKeyboard() {
        if touchWatcher.fingerDown {
            buildPending = true
            swipeLog.notice("isv-touch: build deferred: finger down")
            return
        }
        buildPending = false
        builtLanguage = Layout.language
        builtChoice = Script.choice
        // ⚙ keeps its place while something in it is ticked: every tick
        // rebuilds the panel, which used to jump back to the top (owner 261118).
        if showingSettings, let s = settingsScroll { settingsOffset = s.contentOffset.y }
        rowsStack?.removeFromSuperview()
        letterButtons.removeAll()
        noGlideKeys.removeAll()

        let rows = showingNumeric
            ? (showingSymbols ? Layout.symbolRows : Layout.numericRows)
            : Layout.letterRows
        var rowViews: [UIView] = showingSettings
            ? [settingsPanel()]
            : showingEmoji
            ? [emojiPanel()]
            : rows.enumerated().map { characterRow($1, row: $0) }
        topLetterRowView = (showingNumeric || showingEmoji || showingSettings) ? nil : rowViews.first
        // No digit row above the letters (tried in 0.1.7): the host does not
        // let the keyboard grow, so five rows squeezed every key. Digits live
        // on `123` only.
        rowViews.append(bottomRow())

        let stack = UIStackView(arrangedSubviews: rowViews)
        stack.axis = .vertical
        stack.distribution = .fillEqually
        stack.spacing = 6
        if showingEmoji || showingSettings, let bottom = rowViews.last {
            // The panel takes the three letter rows, the bottom row stays one.
            stack.distribution = .fill
            bottom.heightAnchor.constraint(equalTo: stack.heightAnchor, multiplier: 0.25,
                                           constant: -4.5).isActive = true
        }
        stack.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(stack)
        rowsStack = stack

        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 3),
            stack.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -3),
            stack.topAnchor.constraint(equalTo: suggestionBar.bottomAnchor, constant: 4),
            stack.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor,
                                          constant: -4),
        ])
        applyHeight()
    }

    /// The keyboard's height (Android 3.12.58, ⚙ `↕`): max is the height it
    /// always had; med and min make the key rows 85 % and 70 % of it, and a
    /// fresh install starts at med (owner 261210, Android 3.13.135). One
    /// constraint for the floor and one that pins the smaller sizes, both
    /// kept and updated - not added again on every rebuild.
    static let sizes: [(pct: Int, name: String)] = [(100, "max"), (85, "med"), (70, "min")]
    static var size: Int {
        get {
            // Stored before 261210 as 90 / 80: the same rung, new height.
            switch Shared.store.integer(forKey: "kb_size") {
            case 100: return 100
            case 80, 70: return 70
            default: return 85
            }
        }
        set { Shared.store.set(newValue, forKey: "kb_size") }
    }
    private var floorHeight: NSLayoutConstraint?
    private var fixedHeight: NSLayoutConstraint?

    private func applyHeight() {
        let pct = Self.size
        // Four key rows are 216 pt; a language with four letter rows (Thai)
        // gets a fifth row of the same height instead of squeezed keys.
        let rows = CGFloat(Layout.latinLetterRows.count + 1)
        let h = (216 * CGFloat(pct) / 100 * rows / 4).rounded() + Self.suggestionBarHeight
        if floorHeight == nil {
            floorHeight = view.heightAnchor.constraint(greaterThanOrEqualToConstant: h)
            floorHeight?.isActive = true
            let fixed = view.heightAnchor.constraint(equalToConstant: h)
            fixed.priority = UILayoutPriority(999)
            fixedHeight = fixed
        }
        floorHeight?.constant = h
        fixedHeight?.constant = h
        fixedHeight?.isActive = pct < 100
    }

    private func characterRow(_ chars: [Character], row: Int) -> UIView {
        let stack = UIStackView()
        stack.axis = .horizontal
        stack.distribution = .fillEqually
        stack.spacing = 5

        // The third letter row carries shift and backspace on either side.
        let isLastLetterRow = !showingNumeric && chars == Layout.letterRows.last
        // The numeric layer had no backspace at all; its last row gets one too.
        let isLastRow = showingNumeric ? row == 2 : isLastLetterRow
        // Shift and backspace are 1.5 keys wide here, as on the system
        // keyboard: 7 letters + 2 x 1.5 = the 10 keys of the top row, so the
        // letters keep the same width (swipe geometry depends on it). The
        // period moved to the bottom row - next to backspace it stole presses.
        var first: UIButton?
        var wide: [UIButton] = []
        var comma: UIButton?
        if isLastLetterRow {
            stack.distribution = .fill
            let shiftKey = functionKey(shiftTitle, action: #selector(tapShift))
            if shift == .locked {
                // Caps Lock must look different from a one-shot shift, as on
                // the system keyboard: a light key with a blue arrow.
                shiftKey.backgroundColor = .systemBackground
                shiftKey.setTitleColor(.systemBlue, for: .normal)
            }
            stack.addArrangedSubview(shiftKey)
            wide.append(shiftKey)
            noGlideKeys.append(shiftKey)
            // The comma has a key of its own again, between shift and the
            // first letter (owner 261202). A row with no room beside its letters (ЙЦУКЕН: one key
            // each side) keeps the comma held on `.` only.
            if CGFloat(Layout.rowUnits - chars.count) / 2 >= 1.5 {
                let c = characterKey(",")
                c.tag = row
                stack.addArrangedSubview(c)
                noGlideKeys.append(c)
                comma = c
            }
        }
        // A script with fewer letters keeps the LATIN key width: Cyrillic and
        // Glagolitic have no `x` (`q` `w` are `lj` `nj` there), and instead of
        // six keys stretching over the row, it gets an empty cell at each end (row 3 grows
        // shift and backspace for the same reason, just above). The stack is
        // `fillEqually`, so an empty cell is exactly one key wide, and the
        // columns of the alphabet stay where the decoder expects them - the
        // learned touch offset and the pivot cap are in key widths, so a
        // changed width would silently miscalibrate both (Android
        // `KeyboardView.spacer`, measured in `docs/script-tables.md`).
        let pad = showingNumeric || isLastLetterRow || row >= Layout.latinLetterRows.count
            ? 0
            : (Layout.latinLetterRows[row].count - chars.count) / 2
        for _ in 0..<pad { stack.addArrangedSubview(UIView()) }
        for ch in chars {
            let b = characterKey(ch)
            b.tag = row                      // which row a key sits in decides
            letterButtons.append(b)          // where its popup can go
            stack.addArrangedSubview(b)
            if isLastRow {
                if let f = first { b.widthAnchor.constraint(equalTo: f.widthAnchor).isActive = true }
                else { first = b }
            }
        }
        for _ in 0..<pad { stack.addArrangedSubview(UIView()) }
        if isLastRow && showingNumeric {
            let page = functionKey(showingSymbols ? "123" : "#+=", action: #selector(tapSymbols))
            stack.insertArrangedSubview(page, at: 0)
            wide.append(page)
        }
        if isLastRow {
            stack.distribution = .fill
            let back = styledKey("⌫")
            back.backgroundColor = .tertiarySystemFill
            back.addTarget(self, action: #selector(backspaceDown), for: .touchDown)
            back.addTarget(self, action: #selector(backspaceUp),
                           for: [.touchUpInside, .touchUpOutside, .touchCancel])
            back.addTarget(self, action: #selector(keyDown(_:)), for: .touchDown)
            back.addTarget(self, action: #selector(keyUp(_:)),
                           for: [.touchUpInside, .touchUpOutside, .touchCancel])
            stack.addArrangedSubview(back)
            wide.append(back)
            noGlideKeys.append(back)
            if let f = first {
                // Shift + letters + backspace = the width of the top row, so
                // every letter keeps the same width (swipe geometry depends on
                // it): 1.5 keys each beside 7 letters under 10, 2 under the
                // Norwegian 11.
                let side = showingNumeric ? 1.5
                    : CGFloat(Layout.rowUnits - chars.count) / 2
                // With the comma beside it shift is one key wide, the comma
                // 0.8 and backspace 1.2 (owner 261202: shift was too narrow,
                // take it from backspace), so the letters stand 0.3 of a key
                // to the right. Where the sides are two keys wide, shift and
                // the comma are one each and the letters do not move.
                for w in wide {
                    var share = side, gap: CGFloat = 2.5
                    if comma != nil {
                        if w === wide.first { share = 1; gap = side >= 2 ? -1.25 : 0 }
                        else if side < 2 { share = 1.2; gap = 0 }
                    }
                    w.widthAnchor.constraint(equalTo: f.widthAnchor, multiplier: share,
                                             constant: gap).isActive = true
                }
                comma?.widthAnchor.constraint(equalTo: f.widthAnchor, multiplier: side >= 2 ? 1 : 0.8,
                                              constant: side >= 2 ? -1.25 : 0).isActive = true
            }
        }
        return stack
    }

    private func bottomRow() -> UIView {
        if showingEmoji { return emojiBottomRow() }
        let stack = UIStackView()
        stack.axis = .horizontal
        stack.distribution = .fill
        stack.spacing = 5

        // Widths as shares of the row, the weights of the Android row
        // (KeyboardView.kt), so both phones put each key in the same place.
        var weights: [(UIView, CGFloat)] = []
        // A language with more than one alphabet carries the script key, and
        // its space is narrower by the key's 1.2 (Interslavic, Serbian).
        let scripts = Script.choiceCount > 1

        // The emoji panel has the bottom row of `123`: ABC back, space, and a
        // backspace, since the letter row that holds one is gone.
        let panel = showingNumeric || showingEmoji || showingSettings
        let layerKey = functionKey(panel ? "ABC" : "123",
                                   action: showingSettings ? #selector(closeSettings)
                                       : showingEmoji ? #selector(tapEmojiKey) : #selector(tapLayer))
        if !panel {
            // Hold `123` for ⚙: the keyboard's own settings, drawn in place of
            // the letters. Android holds 🌐 for the same
            // strip; on iOS 🌐 belongs to the system, and a keyboard may not
            // open other apps (App Review 4.4.1), so nothing leaves the keyboard.
            layerKey.tag = 3        // bottom row: the strip goes above the key
            let hold = UILongPressGestureRecognizer(target: self, action: #selector(holdLayer(_:)))
            hold.minimumPressDuration = 0.3
            layerKey.addGestureRecognizer(hold)
        }
        stack.addArrangedSubview(layerKey)
        weights.append((layerKey, panel ? 1.6 : 1.2))

        // Apple requires a way off our keyboard when the system offers one.
        if needsInputModeSwitchKey {
            let globe = functionKey("🌐", action: #selector(tapNextKeyboard))
            stack.addArrangedSubview(globe)
            weights.append((globe, panel ? 1.2 : 0.95))
        }

        var spaceWeight: CGFloat = showingNumeric ? 5.6 : (showingEmoji || showingSettings) ? 4.2
            : (scripts ? 3.45 : 4.65)
        if !panel {
            // Script key: as 🌐 switches the keyboard, this switches the
            // alphabet, Latin -> Cyrillic -> Glagolitic, and names the current
            // one (ABC / АБВ / ⰀⰁⰂ). Interslavic and Serbian (Android `Script.offered`).
            if scripts {
                let script = functionKey(Script.keyLabel, action: #selector(tapScript))
                script.titleLabel?.adjustsFontSizeToFitWidth = true
                script.titleLabel?.minimumScaleFactor = 0.5
                // Hold: every alphabet of the language in a list, like the
                // languages held on space (owner 261124).
                let holdS = UILongPressGestureRecognizer(target: self, action: #selector(holdScript(_:)))
                holdS.minimumPressDuration = 0.4
                script.addGestureRecognizer(holdS)
                stack.addArrangedSubview(script)
                weights.append((script, 1.2))
            }
            // 😀 left of space where `,` was; the comma is
            // now the FIRST item held on `.`, so it is still one gesture away.
            // `?` and `!` live on `123` next to backspace.
            let emoji = functionKey("", action: #selector(tapEmojiKey))
            emoji.accessibilityLabel = "Emoji"
            let face = SmileyIcon()
            face.translatesAutoresizingMaskIntoConstraints = false
            emoji.addSubview(face)
            NSLayoutConstraint.activate([
                face.centerXAnchor.constraint(equalTo: emoji.centerXAnchor),
                face.centerYAnchor.constraint(equalTo: emoji.centerYAnchor),
                face.widthAnchor.constraint(equalToConstant: SmileyIcon.grid),
                face.heightAnchor.constraint(equalToConstant: SmileyIcon.grid),
            ])
            stack.addArrangedSubview(emoji)
            weights.append((emoji, 0.9))
        }
        if !needsInputModeSwitchKey { spaceWeight += panel ? 1.2 : 0.95 }

        // Space fires on touch DOWN, like backspace: on lift, a thumb that
        // slid a little lost the press ("space sometimes takes two taps").
        // The space bar names the keyboard that is on, the
        // way the system keyboard does: its display name from Settings ->
        // Keyboards, lowercase (`medžuslovjansky`, `polski`, `češsky`).
        let space = styledKey(Self.spaceLabel)
        space.titleLabel?.font = .systemFont(ofSize: 15)
        space.setTitleColor(.secondaryLabel, for: .normal)
        space.titleLabel?.lineBreakMode = .byTruncatingTail
        space.backgroundColor = .systemBackground
        // With more than one language ticked, the space bar also switches them:
        // slide right = next, left = previous, hold = a
        // strip of the ticked languages to slide onto. So the space is typed on
        // LIFT now - inside or outside the key, so a thumb that slid a little
        // still gets its space - and a recognised gesture cancels it.
        space.addTarget(self, action: #selector(tapSpace), for: [.touchUpInside, .touchUpOutside])
        if !panel {
            // Bottom row: the strip opens ABOVE the key. Without the tag
            // `showPopup` took it for the top row and laid the strip out below
            // the space bar, outside the keyboard's frame - invisible.
            space.tag = 3
            // The hold works with ONE language too: its list ends with ⚙,
            // the way to the settings that is easier to find than holding
            // `123`. Sliding needs two languages.
            let hold = UILongPressGestureRecognizer(target: self, action: #selector(holdSpace(_:)))
            hold.minimumPressDuration = 0.4
            space.addGestureRecognizer(hold)
            if Layout.enabled.count > 1 {
                let slide = UIPanGestureRecognizer(target: self, action: #selector(slideSpace(_:)))
                slide.require(toFail: hold)
                space.addGestureRecognizer(slide)
            }
        }
        space.addTarget(self, action: #selector(keyDown(_:)), for: .touchDown)
        space.addTarget(self, action: #selector(keyUp(_:)),
                        for: [.touchUpInside, .touchUpOutside, .touchCancel])
        stack.addArrangedSubview(space)
        bottomRowView = stack

        if showingEmoji || showingSettings {
            let back = styledKey("⌫")
            back.backgroundColor = .tertiarySystemFill
            back.addTarget(self, action: #selector(backspaceDown), for: .touchDown)
            back.addTarget(self, action: #selector(backspaceUp),
                           for: [.touchUpInside, .touchUpOutside, .touchCancel])
            stack.addArrangedSubview(back)
            weights.append((back, 1.4))
        } else if !showingNumeric {
            let period = characterKey(".")
            period.tag = 3
            stack.addArrangedSubview(period)
            weights.append((period, 0.9))
        }

        let ret = functionKey("⏎", action: #selector(tapReturn))
        stack.addArrangedSubview(ret)
        weights.append((ret, panel ? 1.6 : 1.4))

        // Space takes what is left; every other key gets its share.
        let total = weights.reduce(spaceWeight) { $0 + $1.1 }
        let gaps = CGFloat(weights.count) * stack.spacing
        for (key, w) in weights {
            key.widthAnchor.constraint(equalTo: stack.widthAnchor, multiplier: w / total,
                                       constant: -gaps * w / total).isActive = true
        }
        return stack
    }

    // MARK: - Keys

    private var bottomRowView: UIView?
    /// Shift and backspace sit in the third letter row, but a glide may not
    /// START on them: a thumb held on ⌫ drifts, the recogniser took the drift
    /// for a glide and cancelled the button - the hold stopped deleting
    /// (a tester's report, 2026-11-11).
    private var noGlideKeys: [UIView] = []
    private var topLetterRowView: UIView?

    /// The language being typed, lowercase, through the script like every
    /// label (`меджусловјанскы` in Cyrillic). One extension types every
    /// language now, so this - not the system's list - says which one is on.
    /// The language's own name (Android `Lang.label`). A name already in
    /// Cyrillic stays as it is; a Latin one follows the script (`Srpski` ->
    /// `Српски`, the Interslavic name in Cyrillic or Glagolitic).
    private static var spaceLabel: String {
        let name = Layout.label(Layout.language)
        return name.unicodeScalars.contains { $0.value >= 0x400 && $0.value < 0x530 }
            ? name : Script.out(name)
    }

    /// Polish Glagolitic draws its labels in our own font (bundled, UIAppFonts);
    /// everything else, and any letter the font lacks, stays the system font.
    /// Off for now (the letters still need work): the font is
    /// not bundled yet, so the keys use the system font.
    static let ownFontOnKeys = false

    static func glagFont(_ size: CGFloat) -> UIFont {
        guard ownFontOnKeys, Script.rewritesWord,
              let f = UIFont(name: "IntersloveGlagolitic-Regular", size: size) else {
            return .systemFont(ofSize: size)
        }
        return f
    }

    private func styledKey(_ title: String) -> UIButton {
        let b = UIButton(type: .system)
        b.setTitle(title, for: .normal)
        // The smallest keyboard has a smaller label too (Android: 17 against 20).
        b.titleLabel?.font = .systemFont(ofSize: Self.size <= 70 ? 19 : 22)
        // A key may carry two Glagolitic letters (Polish y = ⱏⰹ, ś = ⱄⱐ):
        // shrink to fit instead of cutting them to "…".
        b.titleLabel?.adjustsFontSizeToFitWidth = true
        b.titleLabel?.minimumScaleFactor = 0.5
        b.titleLabel?.lineBreakMode = .byClipping
        b.setTitleColor(.label, for: .normal)
        b.backgroundColor = .systemBackground
        b.layer.cornerRadius = 5
        b.layer.shadowColor = UIColor.black.cgColor
        b.layer.shadowOpacity = 0.28
        b.layer.shadowOffset = CGSize(width: 0, height: 1)
        b.layer.shadowRadius = 0
        return b
    }

    private func characterKey(_ ch: Character) -> UIButton {
        let b = styledKey(title(for: ch))
        if ch.isLetter && !showingNumeric { b.titleLabel?.font = Self.glagFont(22) }
        if ch.isLetter && !showingNumeric && Script.morse {
            b.titleLabel?.numberOfLines = 2
            b.titleLabel?.textAlignment = .center
            b.titleLabel?.font = .systemFont(ofSize: 15)
        }
        b.accessibilityIdentifier = String(ch)
        b.addTarget(self, action: #selector(tapCharacter(_:)), for: .touchUpInside)
        // Without this a key looks dead while you press it, and a keyboard that
        // does not visibly answer a touch reads as broken even when it works.
        b.addTarget(self, action: #selector(keyDown(_:)), for: .touchDown)
        b.addTarget(self, action: #selector(keyUp(_:)),
                    for: [.touchUpInside, .touchUpOutside, .touchCancel])
        if holdItems(ch, uppercase: false) != nil {
            let hold = UILongPressGestureRecognizer(target: self,
                                                    action: #selector(holdKey(_:)))
            hold.minimumPressDuration = 0.3
            b.addGestureRecognizer(hold)
        }
        return b
    }

    private func functionKey(_ title: String, action: Selector) -> UIButton {
        let b = styledKey(title)
        b.backgroundColor = .tertiarySystemFill
        b.tintColorDidChange()
        b.addTarget(self, action: action, for: .touchUpInside)
        b.addTarget(self, action: #selector(keyDown(_:)), for: .touchDown)
        b.addTarget(self, action: #selector(keyUp(_:)),
                    for: [.touchUpInside, .touchUpOutside, .touchCancel])
        return b
    }

    @objc private func keyDown(_ sender: UIButton) {
        sender.backgroundColor = .systemGray3
        // Keyboard extensions may not play key clicks without full access, but
        // haptics are allowed and carry the same "it registered" signal.
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }

    @objc private func keyUp(_ sender: UIButton) {
        let isFunction = sender.accessibilityIdentifier == nil
        UIView.animate(withDuration: 0.08) {
            sender.backgroundColor = isFunction ? .tertiarySystemFill : .systemBackground
        }
    }

    private var shiftTitle: String {
        switch shift {
        case .off: return "⇧"
        case .on: return "⬆"
        case .locked: return "⇪"
        }
    }

    /// The label in the chosen script; the key itself stays the Latin letter.
    private func title(for ch: Character) -> String {
        // A Thai vowel or tone sign alone has nothing to sit on: the label
        // gives it a no-break space as its carrier.
        let ch = showingNumeric ? ch : Layout.thaiKey(ch, shifted: shift != .off)
        if ch.unicodeScalars.first?.properties.generalCategory == .nonspacingMark {
            return "\u{00A0}" + String(ch)
        }
        guard !showingNumeric, ch.isLetter else { return String(ch) }
        let latin = Layout.keyText(shift == .off ? ch : Character(ch.uppercased()),
                                   latin: Script.mode == .latin)
        // Morse: the letter over its code, so the keys can be learned.
        if let r = Script.runes { return Runes.encode(Script.out(latin), r) }
        return Script.morse ? Morse.keyLabel(Script.out(latin), Layout.language) : Script.out(latin)
    }

    private var isUppercase: Bool { shift != .off }

    /// A character of a word: a letter, and in Ukrainian also the apostrophe
    /// inside one (`п'ять`, `сім'я`), or completions and own words would break
    /// the word in two at it.
    private func wordChar(_ c: Character) -> Bool {
        c.isLetter || (c == "'" && Layout.apostropheInWord)
    }

    /// The bar's titlo icon: a letter box with the titlo stroke over it and
    /// the number dots at its sides (owner 261124),
    /// drawn as a template so it takes the text colour (owner 261124: the
    /// ◌҃ character was too faint).
    static let titloIcon: UIImage = {
        let size = CGSize(width: 30, height: 26)
        return UIGraphicsImageRenderer(size: size).image { _ in
            UIColor.black.setStroke()
            UIColor.black.setFill()
            for x in [1.5, 26.0] { UIBezierPath(ovalIn: CGRect(x: x, y: 16, width: 2.6, height: 2.6)).fill() }
            let box = UIBezierPath(roundedRect: CGRect(x: 8, y: 11, width: 14, height: 13), cornerRadius: 2.5)
            box.lineWidth = 2.2
            box.stroke()
            let t = UIBezierPath()
            t.move(to: CGPoint(x: 6, y: 8))
            t.addLine(to: CGPoint(x: 8, y: 4))
            t.addLine(to: CGPoint(x: 22, y: 4))
            t.addLine(to: CGPoint(x: 24, y: 8))
            t.lineWidth = 2.4
            t.lineCapStyle = .round
            t.lineJoinStyle = .round
            t.stroke()
        }.withRenderingMode(.alwaysTemplate)
    }()

    // MARK: Titlo button (owner 261124): one tap does what fits - the
    // selection, else digits before the caret as a number, else the word.

    /// The digits right before the caret, or the selection when it is digits.
    private var numberAtCaret: (digits: String, selected: Bool)? {
        if let sel = doc.selectedText, !sel.isEmpty, sel.allSatisfy(\.isASCII), sel.allSatisfy(\.isNumber) {
            return (sel, true)
        }
        let d = String((contextBefore ?? "").reversed().prefix { $0.isASCII && $0.isNumber }.reversed())
        return d.isEmpty ? nil : (d, false)
    }

    private func writeNumber(dots: Bool) {
        guard let num = numberAtCaret, let n = Int(num.digits), let g = Titlo.numeral(n) else { return }
        ownEditAt = Date()
        let text = dots ? "·" + g + "·" : Titlo.over(g)
        if num.selected { doc.insertText(text) } else {
            for _ in num.digits { doc.deleteBackward() }
            put(text)
        }
        afterTitlo()
    }

    /// The bar's titlo button: the selection, else the word at the caret.
    private func titloOnWord() {
        if decoding > 0 { return }
        ownEditAt = Date()
        // Titlo over words only on a selection (owner 261124); a selection
        // that has titlos already loses them.
        if let sel = doc.selectedText, sel.contains(where: \.isLetter) {
            doc.insertText(sel.contains(where: Titlo.has) ? Titlo.strip(sel) : Titlo.over(sel))
            afterTitlo()
            return
        }
        if let num = numberAtCaret, let n = Int(num.digits), Titlo.numeral(n) != nil {
            // A number is marked with dots, never with a titlo (owner
            // 261124): digits -> ·ⰓⰋⰂ·, ·digits -> ⰓⰋⰂ· (Android 3.11.21).
            let before = contextBefore ?? ""
            let opened = !num.selected && before.dropLast(num.digits.count).last == "·"
            if opened {
                for _ in num.digits { doc.deleteBackward() }
                put(Titlo.numeral(n)! + "·")
                afterTitlo()
            } else {
                writeNumber(dots: true)
            }
            return
        }
        // No selection, no digits: start a number with · (261124).
        put("·")
        afterTitlo()
    }

    /// The word right before the cursor, as shown; a leading apostrophe is a
    /// quote mark, not part of it.
    private func trailingWord(_ text: String) -> String {
        var w = String(text.reversed().prefix { wordChar($0) }.reversed())
        while w.first == "'" { w.removeFirst() }
        return w
    }

    /// Where the word being typed may begin: the text before the cursor at
    /// that moment, nil = no limit (Android `wordFloor`). Set when a new field
    /// opens, so text left there before is not taken for the word typed now,
    /// and in a language written without spaces (Thai) after a word the
    /// keyboard wrote itself, where the text shows no boundary. Only the
    /// suggestion bar reads it. iOS gives no cursor position, so the floor is
    /// the text itself, and it is lifted once that text is no longer there.
    private var wordFloor: String?

    private func markWordEnd(_ before: String) {
        if !Layout.spacedWords { wordFloor = before }
    }

    /// `trailingWord`, cut at the floor.
    private func typedWord(_ before: String) -> String {
        let w = trailingWord(before)
        guard let floor = wordFloor else { return w }
        let room: Int
        if before.hasPrefix(floor) {
            room = before.count - floor.count
        } else if floor.count >= 8,
                  let r = before.range(of: String(floor.suffix(8)), options: .backwards) {
            // The host handed back a shorter stretch of the same text.
            room = before.distance(from: r.upperBound, to: before.endIndex)
        } else {
            wordFloor = nil
            return w
        }
        return w.count > room ? String(w.suffix(room)) : w
    }

    // MARK: - Wider word space in Polish Glagolitic

    /// Everything the keyboard writes goes through here. In Polish Glagolitic a
    /// word space is the en space U+2002: phone fonts draw Glagolitic letters
    /// wide and the plain space narrow, so words ran together.
    /// Inside, the keyboard keeps working with the plain space: `contextBefore`
    /// and `contextAfter` read U+2002 back as " ", one character for one, so
    /// counts for deleteBackward stay right.
    private func put(_ s: String) {
        capitalDeclinedSpent()
        doc.insertText(Script.rewritesWord
            ? s.replacingOccurrences(of: " ", with: Script.wideSpace) : s)
    }

    /// The text field; in Morse it holds dots and dashes and `Doc` reads and
    /// writes it in letters (Android `Morse.Conn`).
    private var doc: Doc {
        Doc(proxy: textDocumentProxy, morse: Script.morse ? Layout.language : nil, runes: Script.runes)
    }

    private var contextBefore: String? {
        doc.documentContextBeforeInput?.replacingOccurrences(of: Script.wideSpace, with: " ")
    }

    /// Italian and French elision (Android `Lang.ELISION`, `KeyboardView.elidedBefore`):
    /// a letter and an apostrophe right before the cursor (`dell'`, `l’`) take
    /// the next word WITHOUT a space - after a typed letter's owed space, a
    /// word from the bar and a glide alike.
    private var elidedBefore: Bool {
        guard Layout.elision else { return false }
        let tail = Array((contextBefore ?? "").suffix(2))
        return tail.count == 2 && tail[0].isLetter && (tail[1] == "'" || tail[1] == "’")
    }

    private var contextAfter: String? {
        doc.documentContextAfterInput?.replacingOccurrences(of: Script.wideSpace, with: " ")
    }

    // MARK: - Actions

    @objc private func tapCharacter(_ sender: UIButton) {
        guard let id = sender.accessibilityIdentifier, let ch = id.first else { return }
        let key = showingNumeric ? ch : Layout.thaiKey(ch, shifted: isUppercase)
        let typed: Character = isUppercase && key.isLetter ? Character(key.uppercased()) : key
        insert(showingNumeric ? String(typed) : Layout.keyText(typed, latin: Script.mode == .latin))
        if ch.isLetter { lastLetterTapAt = Date() }
        if shift == .on { shift = .off; refreshTitles() }
    }

    /// Everything a key offers when held: the letters of `Layout.variants`,
    /// then the old Cyrillic letter that belongs under it (ѣ ѫ ѳ ѵ; Android
    /// `holdItems`). The old letters are written as they are - no table
    /// knows them - so they come back separately, in `raw`.
    private func holdItems(_ ch: Character, uppercase: Bool) -> (items: [String], raw: Set<String>)? {
        let own = Layout.variants(for: ch, uppercase: uppercase, numericLayer: showingNumeric,
                                  latin: Script.mode == .latin) ?? []
        var old: [String] = []
        if !showingNumeric, ch.isLetter {
            old = Layout.oldCyrillic(Script.out(String(ch).lowercased()), uppercase: uppercase)
        }
        // Runes: the key's own Latin letter closes every hold, after the
        // runes, written as it is - most rune keys hold nothing else.
        var plain: [String] = []
        if !showingNumeric, ch.isLetter, Script.runes != nil {
            let l = uppercase ? String(ch).uppercased() : String(ch).lowercased()
            if !own.contains(l) { plain = [l] }
        }
        let all = own + old + plain
        return all.isEmpty ? nil : (all, Set(old + plain))
    }

    /// The finger's way while a letter's hold strip is up, in the keyboard's
    /// coordinates, and whether it has left the strip sideways.
    private var holdPath: [CGPoint] = []
    private var holdTimes: [Double] = []
    private var holdStarted: CFTimeInterval = 0
    private var holdOut = false

    @objc private func holdKey(_ g: UILongPressGestureRecognizer) {
        guard let key = g.view as? UIButton,
              let id = key.accessibilityIdentifier, let ch = id.first,
              let held = holdItems(ch, uppercase: isUppercase)
        else { return }
        let variants = held.items

        switch g.state {
        case .began:
            showPopup(over: key, variants: variants, rawItems: held.raw)
            selected = 0
            highlightSelection()
            holdPath = [g.location(in: view)]
            holdTimes = [0]
            holdStarted = CACurrentMediaTime()
            holdOut = false
        case .changed:
            // Slide the finger along the popup to choose. Anything above or
            // below the strip still tracks horizontally, so the gesture does
            // not need to be precise vertically.
            let x = g.location(in: popupStrip ?? view).x
            selected = indexOfVariant(atX: x, count: variants.count)
            // A letter's strip: a finger that runs past either end by half a
            // cell picks nothing - it is a glide that began with a rest on
            // the key (owner 261211, variant 1: `skal` after a hold on `s`
            // typed `ß`; Android 3.13.143 `popupOut`).
            if !showingNumeric, ch.isLetter, let strip = popupStrip, strip.bounds.width > 0 {
                let cell = strip.bounds.width / CGFloat(variants.count)
                holdOut = x < -cell / 2 || x > strip.bounds.width + cell / 2
                if holdOut { selected = -1 }
                holdPath.append(g.location(in: view))
                holdTimes.append((CACurrentMediaTime() - holdStarted) * 1000)
            }
            highlightSelection()
        case .ended:
            if holdOut, selected < 0 {
                // Past the strip's end and over two keys away: the whole way
                // from the key goes to the decoder as a glide.
                let path = holdPath, times = holdTimes
                holdOut = false
                dismissPopup()
                var length: CGFloat = 0
                for i in 1..<path.count { length += hypot(path[i].x - path[i - 1].x, path[i].y - path[i - 1].y) }
                if path.count >= 3, length > swipeKeyCentres.1 * 2 { swipeInput.decodeHeld(path, times: times) }
                return
            }
            if variants.indices.contains(selected) {
                let item = variants[selected]
                if held.raw.contains(item) { insert(item, shown: item, literal: Script.runes != nil) }
                else if let t = Titlo.split(item) { putTitlo(t.base, t.mark) }
                else { insert(item) }
            }
            dismissPopup()
            if shift == .on { shift = .off; refreshTitles() }
        case .cancelled, .failed:
            dismissPopup()
        default:
            break
        }
    }

    /// The capital the text offered was taken away by hand (shift off,
    /// `shiftByHand` still set): once something is written, the hand has had
    /// its way and the text may arm shift again (Android `consumeOneShotShift`).
    private func capitalDeclinedSpent() {
        if shift == .off { shiftByHand = false }
    }

    /// One press: the next letter capital. Two: Caps Lock. Three: off.
    /// With text selected it changes THAT text instead: small -> Capital ->
    /// CAPS -> small, as on the system keyboard.
    @objc private func tapShift() {
        if cycleCase() { return }
        // A shift the TEXT armed (after `. `, at the start) goes off with one
        // tap, as on every system keyboard (owner 261221, Android 3.13.149):
        // it used to turn into Caps Lock. A shift armed by hand keeps the
        // cycle: one-shot -> Caps Lock -> off.
        let armedByText = shift == .on && !shiftByHand
        switch shift {
        case .off: shift = .on
        case .on: shift = armedByText ? .off : .locked
        case .locked: shift = .off
        }
        // Taking the text's capital away is a hand's decision too, or the
        // next look at the text would arm it again at once.
        shiftByHand = shift != .off || armedByText
        #if DEBUG
        GestureFile.note("shiftKey", ["state": "\(shift)"])
        #endif
        buildKeyboard()
    }

    /// Fires on touch DOWN, like the system keyboard: waiting for the lift is
    /// what made backspace feel like it "doesn't catch". Holding repeats.
    ///
    /// Right after a glide (after a tester's report): a TAP
    /// takes ONE letter - the stem is usually right and only the ending needs
    /// fixing - and HOLDING takes the rest of the word at once and offers the
    /// other guesses. This replaces "tap wipes the word, hold trims it", and with
    /// it the space-then-backspace trick for fixing an ending.
    @objc private func backspaceDown() {
        recased = nil
        if decoding > 0 { queuedKeys.append { [weak self] in self?.pressBackspace() }; return }
        pressBackspace()
        backspaceRepeat?.invalidate()
        backspaceRepeat = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: false) { [weak self] _ in
            guard let self else { return }
            // Held: whole words, one after another, at the pace of Android
            // (`KeyboardView` ⌫ repeat: 500 ms, then 260 ms ramping by 15 ms to a
            // 200 ms floor). After a glide the first step is
            // the rest of that word, with its other guesses.
            var more = true
            if let hold = self.trimAfterWipe {
                self.trimAfterWipe = nil
                self.wipeStem(hold)
            } else {
                more = self.deleteWordBack()
            }
            if more { self.repeatWords(after: 0.26) }
        }
    }

    private func repeatWords(after interval: TimeInterval) {
        backspaceRepeat = Timer.scheduledTimer(withTimeInterval: interval, repeats: false) { [weak self] _ in
            guard let self, self.deleteWordBack() else { return }
            self.repeatWords(after: max(0.2, interval - 0.015))
        }
    }

    /// One press of ⌫: after a glide the word loses its last letter and stays
    /// as typed text (remembered in `trimAfterWipe` for a hold); otherwise one
    /// character goes, as always.
    private func pressBackspace() {
        caretByHand = false
        backToWord = false
        ownEditAt = Date()
        let before = lastSwipedWord
        let wiped = tapBackspace()
        trimAfterWipe = nil
        // Only when this press WIPED the glided word. A plain one-letter
        // delete also drops the glide state - after the caret was moved by
        // hand - and putting the stem back then wrote it into the middle of
        // another word (`E|ssen` + ⌫ -> `EEssesen`).
        guard wiped, let word = before else { return }
        let guesses = lastCandidates
        restoreTrimmed(word)
        let stem = Script.out(String(Script.toLatin(word).dropLast()))
        trimAfterWipe = (stem, guesses)
    }

    /// The rest of a word whose ending a tap took: delete the stem if it still
    /// stands before the cursor, and offer the other guesses of that glide.
    private func wipeStem(_ hold: (stem: String, guesses: [String])) {
        let stem = hold.stem
        if !stem.isEmpty, (contextBefore ?? "").hasSuffix(stem) {
            glagWord = nil
            for _ in 0..<Layout.strokes(stem) { doc.deleteBackward() }
        }
        tappedWord = nil
        completingPrefix = nil
        lastCandidates = hold.guesses
        showSuggestions(lastCandidates, current: nil)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        rearmShiftIfSentenceStart()
    }

    /// One step of a held ⌫ (Android `deleteWordBackward`): the run before the
    /// cursor - letters and digits, or a run of marks - with the spaces after
    /// it. A step stops at the start of a line; the next one takes the line
    /// break, and a hold that goes on carries on into the line above (this
    /// reverses the old stop at the line).
    /// Returns whether there is anything left to delete.
    @discardableResult
    private func deleteWordBack() -> Bool {
        let before = Array(contextBefore ?? "")
        if before.isEmpty { return false }
        let floor = (before.lastIndex(of: "\n") ?? -1) + 1
        var i = before.count
        while i > floor, before[i - 1].isWhitespace { i -= 1 }
        if i > floor {
            let lettersFirst = wordChar(before[i - 1]) || before[i - 1].isNumber
            while i > floor, !before[i - 1].isWhitespace,
                  (wordChar(before[i - 1]) || before[i - 1].isNumber) == lettersFirst { i -= 1 }
        }
        let count = Layout.strokes(String(before[i...]))
        lastSwipedWord = nil
        swipeSuffix = ""
        pendingSpace = false
        tappedWord = nil
        completingPrefix = nil
        lastCandidates = []
        defer { rearmShiftIfSentenceStart(); refreshCompletions() }
        if count > 0 {
            glagWord = nil
            for _ in 0..<count { doc.deleteBackward() }
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
            return i > 0
        }
        if floor > 0 { doc.deleteBackward() }   // the line break, then the line above
        return floor > 1
    }

    @objc private func backspaceUp() {
        backspaceRepeat?.invalidate()
        backspaceRepeat = nil
        trimAfterWipe = nil
    }

    /// Puts a wiped word back minus its last letter, as plain typed text, so
    /// further backspaces take letters and the bar completes the stem.
    private func restoreTrimmed(_ word: String) {
        // Trimmed in Latin, then written back: Glagolitic `y` is two marks.
        let stem = Script.out(String(Script.toLatin(word).dropLast()))
        if !stem.isEmpty { put(stem) }
        if !wipedSuffix.isEmpty {
            put(wipedSuffix)
            ownCaretMoveAt = Date()
            doc.adjustTextPosition(byCharacterOffset: -wipedSuffix.count)
        }
        wipedSuffix = ""
        swipeSuffix = ""
        lastSwipedWord = nil
        pendingSpace = false
        lastCandidates = []
        swipeInput.forgetSample()
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        refreshCompletions()
    }

    /// True when it wiped a glided word whole.
    @discardableResult
    private func tapBackspace() -> Bool {
        defer { rearmShiftIfSentenceStart() }
        glagWord = nil
        // Right after a swipe (no other key in between) backspace means "wrong
        // word" and takes it whole - at once, no matter how long the thumb took
        // to come back (nobody can be made to wait).
        // To fix only an ending: space first, then backspace deletes letters.
        // Only if the word is still right behind the cursor: after a tap
        // somewhere else in the text, wiping word.count letters there would
        // eat whatever sits at the new spot.
        if let word = lastSwipedWord,
           (contextBefore ?? "").hasSuffix(word + swipeSuffix) {
            for _ in 0..<(Layout.strokes(word) + swipeSuffix.count) { doc.deleteBackward() }
            wipedSuffix = swipeSuffix
            swipeSuffix = ""
            lastSwipedWord = nil
            pendingSpace = false
            swipeCommittedAt = .distantPast
            // Offer the other guesses first; the rejected one goes last, not
            // away - the press is often reflex, before the eye has read it.
            let latin = Script.toLatin(word)
            var rest = lastCandidates.filter { $0.lowercased() != latin.lowercased() }
            rest.append(latin)
            lastCandidates = rest
            showSuggestions(rest, current: nil)
            return true
        }
        lastSwipedWord = nil
        swipeSuffix = ""
        pendingSpace = false
        tappedWord = tappedWord.map { String($0.dropLast()) }
        // Read before the delete: some apps report the text late after it.
        let before = contextBefore ?? ""
        backToWord = before.last.map { !$0.isLetter } == true
            && before.dropLast().last?.isLetter == true
        doc.deleteBackward()
        refreshCompletions()
        return false
    }
    @objc private func tapSpace() { insert(" ") }
    @objc private func tapReturn() { insert("\n") }
    /// Slide on space: right = next ticked language, left = previous, round
    /// the list (never out to the system - that stays 🌐's job). A short slide
    /// is still a space.
    @objc private func slideSpace(_ g: UIPanGestureRecognizer) {
        guard g.state == .ended else { return }
        let dx = g.translation(in: view).x
        // By code, alphabetically, as the list under space and in ⚙ (owner
        // 261211); a slide to the LEFT is the next language, to the right the
        // one before (owner 261221, Android 3.14.153).
        let on = Layout.enabled.sorted()
        guard abs(dx) >= 30, on.count > 1, let i = on.firstIndex(of: Layout.language) else {
            insert(" ")
            return
        }
        switchLanguage(to: on[(i + (dx < 0 ? 1 : on.count - 1)) % on.count])
    }

    /// Hold space: the ticked languages in a list, slide onto one and lift;
    /// the last row, ⚙, opens the keyboard's settings.
    @objc private func holdSpace(_ g: UILongPressGestureRecognizer) {
        guard let key = g.view as? UIButton else { return }
        let on = Layout.enabled.sorted() + [Self.settingsRow]
        switch g.state {
        case .began:
            showLanguageList(over: key, langs: on)
            selected = on.firstIndex(of: Layout.language) ?? 0
            highlightSelection()
        case .changed:
            selected = languageIndex(at: g.location(in: view))
            highlightSelection()
        case .ended:
            let pick = on.indices.contains(selected) ? on[selected] : Layout.language
            dismissPopup()
            if pick == Self.settingsRow { openSettings() }
            else if pick != Layout.language { switchLanguage(to: pick) }
        case .cancelled, .failed:
            dismissPopup()
        default:
            break
        }
    }

    /// 🌐 steps through the ticked languages, as on Android; after the last
    /// one it hands over to the next keyboard of the system, as Apple requires
    /// of this key - and the first language is the one waiting on the way back.
    @objc private func tapNextKeyboard() {
        let on = Layout.enabled.sorted()
        if let i = on.firstIndex(of: Layout.language), i + 1 < on.count {
            logEvent("globe", "next")
            switchLanguage(to: on[i + 1])
        } else {
            logEvent("globe", "picker")
            if on.count > 1 { switchLanguage(to: on[0], rebuild: false) }
            advanceToNextInputMode()
        }
    }

    /// Everything that hangs on the language: its list, its own words, its
    /// letters and script; the glide state of the word before belongs to the
    /// old language and is closed.
    private func switchLanguage(to lang: String, rebuild: Bool = true, haptic: Bool = true) {
        Layout.language = lang
        lastSwipedWord = nil
        lastCandidates = []
        swipeSuffix = ""
        pendingSpace = false
        tappedWord = nil
        completingPrefix = nil
        trimAfterWipe = nil
        Shared.adoptLocalWords(lang)
        swipeInput.languageChanged()
        guard rebuild else { return }
        buildKeyboard()
        showSuggestions([])
        if haptic { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
    }

    /// Hold the script key: the alphabets in a list, slide onto one and lift.
    @objc private func holdScript(_ g: UILongPressGestureRecognizer) {
        guard let key = g.view as? UIButton else { return }
        let all = Script.choices
        switch g.state {
        case .began:
            showLanguageList(over: key, langs: all.map { Script.choiceLabel($0) }, named: false)
            selected = all.firstIndex(of: Script.choice) ?? 0
            highlightSelection()
        case .changed:
            // Still on the key itself: nothing is chosen, a lift keeps the
            // script. Only a slide onto the list picks.
            let at = g.location(in: view)
            selected = key.convert(key.bounds, to: view).contains(at)
                ? (all.firstIndex(of: Script.choice) ?? 0)
                : languageIndex(at: at)
            highlightSelection()
        case .ended:
            let pick = all.indices.contains(selected) ? all[selected] : Script.choice
            dismissPopup()
            if pick != Script.choice {
                Script.setChoice(pick)
                buildKeyboard()
                refreshCompletions()
            }
        case .cancelled, .failed:
            dismissPopup()
        default:
            break
        }
    }

    @objc private func tapScript() {
        Script.next()
        buildKeyboard()
        refreshCompletions()
    }

    @objc private func tapSymbols() {
        showingSymbols.toggle()
        buildKeyboard()
    }

    @objc private func tapEmojiKey() {
        showingEmoji.toggle()
        showingNumeric = false
        showingSymbols = false
        buildKeyboard()
    }

    @objc private func holdLayer(_ g: UILongPressGestureRecognizer) {
        guard let key = g.view as? UIButton else { return }
        switch g.state {
        case .began:
            showPopup(over: key, variants: ["⚙"])
            selected = 0
            highlightSelection()
        case .ended:
            dismissPopup()
            openSettings()
        case .cancelled, .failed:
            dismissPopup()
        default:
            break
        }
    }

    /// The last row of the space-bar list; `Layout.name` shows it as is.
    private static let settingsRow = "⚙"

    private func openSettings() {
        logEvent("settings", "panel")
        showingSettings = true
        settingsOffset = 0
        settingsScroll = nil
        showingEmoji = false
        showingNumeric = false
        showingSymbols = false
        showSuggestions([])
        buildKeyboard()
    }

    @objc private func closeSettings() {
        showingSettings = false
        buildKeyboard()
        refreshCompletions()
    }

    /// Theme, script and the words added with `＋`, inside the keyboard. Works
    /// without Full Access too: then it is the keyboard's own copy, which the
    /// app cannot see - the keyboard itself never needs the app.
    private func settingsPanel() -> UIView {
        let scroll = UIScrollView()
        scroll.showsVerticalScrollIndicator = true
        settingsScroll = scroll
        let keep = settingsOffset
        if keep > 0 {
            DispatchQueue.main.async { [weak scroll] in
                guard let scroll else { return }
                scroll.layoutIfNeeded()
                let top = max(0, scroll.contentSize.height - scroll.bounds.height)
                scroll.contentOffset.y = min(keep, top)
            }
        }
        let column = UIStackView()
        column.axis = .vertical
        column.spacing = 6
        column.translatesAutoresizingMaskIntoConstraints = false
        scroll.addSubview(column)
        NSLayoutConstraint.activate([
            column.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor, constant: 4),
            column.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor, constant: -4),
            column.leadingAnchor.constraint(equalTo: scroll.frameLayoutGuide.leadingAnchor, constant: 2),
            column.trailingAnchor.constraint(equalTo: scroll.frameLayoutGuide.trailingAnchor, constant: -2),
        ])

        func header(_ text: String) -> UILabel {
            let l = UILabel()
            l.text = text
            l.font = .systemFont(ofSize: 14, weight: .semibold)
            l.textColor = .secondaryLabel
            return l
        }
        func choiceRow(_ items: [(String, Bool, () -> Void)]) -> UIView {
            let row = UIStackView()
            row.axis = .horizontal
            row.distribution = .fillEqually
            row.spacing = 5
            for (title, on, act) in items {
                let b = styledKey(title)
                b.titleLabel?.font = .systemFont(ofSize: 20)
                if on {
                    b.backgroundColor = .systemBlue
                    b.setTitleColor(.white, for: .normal)
                }
                b.addAction(UIAction { _ in act() }, for: .touchUpInside)
                row.addArrangedSubview(b)
            }
            row.heightAnchor.constraint(equalToConstant: 40).isActive = true
            return row
        }

        // Languages: one keyboard in the system's list,
        // the languages ticked here, 🌐 steps through them. At least one stays.
        column.addArrangedSubview(header(Self.pt("langs_head")))
        let on = Layout.enabled
        // Alphabetically by the code shown, Interslavic among the rest
        // (owner 261202), so a language is easy to find.
        let langs = Layout.all.map(\.code).sorted()
        var langItems: [(String, Bool, () -> Void)] = langs.map { code in
            (code, on.contains(code), { [weak self] in
                guard let self else { return }
                var next = Layout.enabled
                if next.contains(code) {
                    guard next.count > 1 else { return }
                    next.removeAll { $0 == code }
                } else {
                    next.append(code)
                }
                Layout.enabled = next
                Layout.forgetLanguage()
                self.switchLanguage(to: next.contains(code) ? code : Layout.language)
            })
        }
        // All at once, after the last code (owner 261205): one tap ticks every
        // language, a tap when all are ticked leaves only the one in use.
        langItems.append(("✓✕", false, { [weak self] in
            guard let self else { return }
            let current = Layout.language
            let all = Layout.all.map(\.code)
            Layout.enabled = Layout.enabled.count == all.count ? [current] : all
            Layout.forgetLanguage()
            self.switchLanguage(to: current)
        }))
        for start in stride(from: 0, to: langItems.count, by: 4) {
            column.addArrangedSubview(choiceRow(Array(langItems[start..<min(start + 4, langItems.count)])))
        }

        column.addArrangedSubview(header(Self.pt("theme_head")))
        let themes: [(String, Shared.Theme)] = [("◐", .auto), ("☀", .light), ("☾", .dark)]
        column.addArrangedSubview(choiceRow(themes.map { icon, t in
            (icon, Shared.theme == t, { [weak self] in
                Shared.theme = t
                self?.applyTheme()
                self?.buildKeyboard()
            })
        }))

        // Swear words on the bar and from a glide: off by default.
        column.addArrangedSubview(header("🙊 (" + Self.pt("vulgar_head") + ")"))
        column.addArrangedSubview(choiceRow([false, true].map { on in
            (on ? "✓" : "✕", Vulgar.on == on, { [weak self] in
                Vulgar.on = on
                self?.buildKeyboard()
            })
        }))

        column.addArrangedSubview(header("↕"))
        column.addArrangedSubview(choiceRow(Self.sizes.map { s in
            (s.name, Self.size == s.pct, { [weak self] in
                Self.size = s.pct
                self?.buildKeyboard()
            })
        }))

        if Layout.qwertzOffered {
            column.addArrangedSubview(header(Self.pt("layout_head")))
            column.addArrangedSubview(choiceRow([false, true].map { z in
                (z ? Layout.nationalName : Layout.defaultName, Layout.qwertz == z, { [weak self] in
                    Layout.qwertz = z
                    // ЙЦУКЕН reads another wordlist file (other keys).
                    if Layout.jcukenOffered { self?.swipeInput.languageChanged() }
                    self?.buildKeyboard()
                })
            }))
        }

        // Capitals (Android 3.9.26): the switches of the app's screen, here too.
        column.addArrangedSubview(header(Self.pt("caps_sw")))
        column.addArrangedSubview(choiceRow([true, false].map { on in
            (on ? "Aa" : "aa", Shared.flag("auto_cap") == on, { [weak self] in
                Shared.setFlag("auto_cap", on)
                self?.rearmShiftIfSentenceStart()
                self?.buildKeyboard()
            })
        }))
        if Layout.language == "de" {
            column.addArrangedSubview(header(Self.pt("de_nouns_sw")))
            column.addArrangedSubview(choiceRow([true, false].map { on in
                (on ? "Haus" : "haus", Shared.flag("de_nouns") == on, { [weak self] in
                    Shared.setFlag("de_nouns", on)
                    self?.buildKeyboard()
                })
            }))
        }

        if Script.choiceCount > 1 {
            column.addArrangedSubview(header(Self.pt("script_head")))
            let now = Script.choice
            column.addArrangedSubview(choiceRow(Script.choices.map { c in
                (Script.choiceLabel(c), c == now, { [weak self] in
                    Script.setChoice(c)
                    self?.buildKeyboard()
                })
            }))
        }

        column.addArrangedSubview(header(Self.pt("words_head")))
        let words = swipeInput.userWords
        if words.isEmpty {
            let l = UILabel()
            l.text = "—"
            l.textColor = .secondaryLabel
            column.addArrangedSubview(l)
        }
        for w in words.sorted() {
            let row = UIStackView()
            row.axis = .horizontal
            row.spacing = 8
            let l = UILabel()
            l.text = Script.out(w)
            l.font = .systemFont(ofSize: 18)
            l.textColor = .label
            let x = styledKey("✕")
            x.titleLabel?.font = .systemFont(ofSize: 16)
            x.widthAnchor.constraint(equalToConstant: 44).isActive = true
            x.addAction(UIAction { [weak self] _ in
                self?.swipeInput.removeUserWord(w)
                self?.buildKeyboard()
            }, for: .touchUpInside)
            row.addArrangedSubview(l)
            row.addArrangedSubview(x)
            row.heightAnchor.constraint(equalToConstant: 36).isActive = true
            column.addArrangedSubview(row)
        }
        // Words raised by a tap on the bar (`SwipeInput.picked`), greyed: they
        // go away by themselves when not tapped again, ✕ takes one off at once.
        for w in swipeInput.picked.keys.sorted() where !words.contains(w) {
            let row = UIStackView()
            row.axis = .horizontal
            row.spacing = 8
            let l = UILabel()
            l.text = Script.out(w)
            l.font = .systemFont(ofSize: 18)
            l.textColor = .secondaryLabel
            let x = styledKey("✕")
            x.titleLabel?.font = .systemFont(ofSize: 16)
            x.widthAnchor.constraint(equalToConstant: 44).isActive = true
            x.addAction(UIAction { [weak self] _ in
                self?.swipeInput.removePicked(w)
                self?.buildKeyboard()
            }, for: .touchUpInside)
            row.addArrangedSubview(l)
            row.addArrangedSubview(x)
            row.heightAnchor.constraint(equalToConstant: 36).isActive = true
            column.addArrangedSubview(row)
        }

        // E-mail addresses typed into e-mail fields: remembered only when
        // switched on here, listed below, each removable.
        column.addArrangedSubview(header("@ (" + Self.pt("emails_head") + ")"))
        column.addArrangedSubview(choiceRow([false, true].map { on in
            (on ? "✓" : "✕", Emails.on == on, { [weak self] in
                Emails.on = on
                self?.buildKeyboard()
            })
        }))
        for a in Emails.list {
            let row = UIStackView()
            row.axis = .horizontal
            row.spacing = 8
            let l = UILabel()
            l.text = a
            l.font = .systemFont(ofSize: 16)
            l.textColor = .label
            l.lineBreakMode = .byTruncatingMiddle
            let x = styledKey("✕")
            x.titleLabel?.font = .systemFont(ofSize: 16)
            x.widthAnchor.constraint(equalToConstant: 44).isActive = true
            x.addAction(UIAction { [weak self] _ in
                Emails.forget(a)
                self?.buildKeyboard()
            }, for: .touchUpInside)
            row.addArrangedSubview(l)
            row.addArrangedSubview(x)
            row.heightAnchor.constraint(equalToConstant: 36).isActive = true
            column.addArrangedSubview(row)
        }
        return scroll
    }

    /// The emoji panel and the category keys under it (Android 3.12.92).
    private weak var emojiPanelView: EmojiPanel?
    private var emojiCategoryKeys: [UIButton] = []

    /// The panel: used lately first, then the sections, in rows of eight.
    private func emojiPanel() -> UIView {
        let panel = EmojiPanel(sections: Emoji.sections)
        panel.onPick = { [weak self] e in self?.pickEmoji(e) }
        panel.onSection = { [weak self] s in self?.lightCategory(s) }
        emojiPanelView = panel
        return panel
    }

    /// The key of the section in sight is lit, the others dimmed.
    private func lightCategory(_ section: Int) {
        for (i, k) in emojiCategoryKeys.enumerated() { k.alpha = i == section ? 1 : 0.45 }
    }

    /// Under the emoji panel: ABC to come back, one key per section that
    /// jumps to it, and a backspace - the letter row that carries one is not
    /// on screen (Android `renderEmoji`).
    private func emojiBottomRow() -> UIView {
        let stack = UIStackView()
        stack.axis = .horizontal
        stack.distribution = .fill
        stack.spacing = 3
        let abc = functionKey("ABC", action: #selector(tapEmojiKey))
        abc.titleLabel?.font = .systemFont(ofSize: 16)
        stack.addArrangedSubview(abc)
        emojiCategoryKeys = (emojiPanelView?.sections ?? []).enumerated().map { i, sec in
            let b = styledKey(sec.icon)
            b.backgroundColor = .tertiarySystemFill
            b.titleLabel?.font = .systemFont(ofSize: 17)
            b.accessibilityLabel = "Emoji " + sec.icon
            b.addAction(UIAction { [weak self] _ in
                self?.emojiPanelView?.jump(to: i)
                self?.lightCategory(i)
            }, for: .touchUpInside)
            stack.addArrangedSubview(b)
            return b
        }
        let back = styledKey("⌫")
        back.backgroundColor = .tertiarySystemFill
        back.addTarget(self, action: #selector(backspaceDown), for: .touchDown)
        back.addTarget(self, action: #selector(backspaceUp),
                       for: [.touchUpInside, .touchUpOutside, .touchCancel])
        stack.addArrangedSubview(back)
        if let first = emojiCategoryKeys.first {
            for k in emojiCategoryKeys.dropFirst() {
                k.widthAnchor.constraint(equalTo: first.widthAnchor).isActive = true
            }
            abc.widthAnchor.constraint(equalTo: first.widthAnchor, multiplier: 1.4).isActive = true
            back.widthAnchor.constraint(equalTo: first.widthAnchor, multiplier: 1.4).isActive = true
        } else {
            back.widthAnchor.constraint(equalTo: abc.widthAnchor).isActive = true
        }
        lightCategory(0)
        bottomRowView = stack
        return stack
    }

    private func pickEmoji(_ e: String) {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        // After a swipe the owed space comes first: `pisem 😀`, not `pisem😀`.
        if pendingSpace, owesSpace { insert(" ") }
        insert(e)
        Emoji.used(e)
    }

    @objc private func tapLayer() {
        showingEmoji = false
        showingNumeric.toggle()
        showingSymbols = false
        showSuggestions([])
        buildKeyboard()
    }

    /// Puts LATIN text in, written in the chosen script. One key's worth: a
    /// letter, a held letter or digraph (`dž`), a mark, space or return.
    /// `shown`: what goes into the field when it is not `Script.out(latin)`.
    private func insert(_ latin: String, shown: String? = nil, literal: Bool = false) {
        capitalDeclinedSpent()
        // Interslavic Glagolitic: the soft yer after l or n is the j of lj/nj,
        // so the wordlist and the glide see plain Interslavic - but the field
        // keeps ⱐ (konj = ⰽⱁⱀⱐ): a lone j would be written ⰹ. ⱐ reads back
        // as j (Android 3.11.18).
        if Layout.isvGlagShift, latin == Script.softYerMark,
           let prev = Script.toLatin(contextBefore ?? "").last, "lnLN".contains(prev) {
            insert("j", shown: Script.out(Script.softYerMark)); return
        }
        guard let ch = latin.first else { return }
        recased = nil
        caretByHand = false
        backToWord = false
        ownEditAt = Date()
        if decoding > 0 { queuedKeys.append { [weak self] in self?.insert(latin, shown: shown, literal: literal) }; return }
        // A letter right after a glide EXTENDS the glided word only if the two
        // together can still grow into a word. The window is now just a
        // ceiling: time alone glued the start of the next word onto the last
        // one whenever the user typed quickly (`wyjsc` + `s` -> `wyjscs`), and
        // that is the common case (Android 3.5.39). Price: extending into a
        // word the list does not know gets a space; `＋` once fixes it for good.
        // Past the window, one more case still extends, up to 8 s: the letter
        // completes a word MORE frequent than the glided one (`her` + `e` =
        // `here`; Android 3.9.13). `hers`, `they` are rarer and keep the space.
        let sinceGlide = Date().timeIntervalSince(swipeCommittedAt)
        let extendsSwipe = ch.isLetter && lastSwipedWord.map { word -> Bool in
            let glided = Script.toLatin(word)
            if sinceGlide <= Self.wipeWindow && swipeInput.canExtend(glided + latin) { return true }
            return sinceGlide <= Self.lateExtendWindow
                && swipeInput.completesCommonerWord(glided: glided, joined: glided + latin)
        } == true
        // Anything but a letter extending a swiped word means the word was
        // kept: that gesture now tells us where this thumb lands.
        if let kept = lastSwipedWord, !extendsSwipe {
            swipeInput.learn(from: Script.toLatin(kept))
            wordKept(Script.toLatin(kept))
        }
        stopAfterGlide = pendingSpace && ".!?".contains(ch)
        if pendingSpace {
            // A letter right after a swipe extends that word (`pisem` + `s`);
            // a letter later starts the next word and gets the owed space.
            // Space and punctuation simply cancel it.
            if ch.isLetter && !extendsSwipe && !elidedBefore && owesSpace { put(" ") }
            pendingSpace = false
        }
        // Track a word typed letter by letter: that is the sign a swipe did
        // not find it, and the only case where `＋` is offered for a word the
        // list already has. Kept in Latin, like everything inside.
        let before = contextBefore ?? ""
        let apostrophe = ch == "'" && Layout.apostropheInWord && before.last?.isLetter == true
        if apostrophe {
            // Inside a Ukrainian word: the word goes on, also after a glide.
            tappedWord = (tappedWord ?? Script.toLatin(trailingWord(before))) + latin
        } else if ch.isLetter && !extendsSwipe {
            let prev = before.last
            tappedWord = (prev.map { wordChar($0) } == true) ? tappedWord.map { $0 + latin } : latin
            // Polish Glagolitic: the v key's kreska joins the letter before (s + ʹ = ś).
            if Script.rewritesWord { tappedWord = tappedWord.map { Script.softenPL($0) } }
        } else if ch.isLetter {
            tappedWord = nil
        } else {
            lastTappedWord = tappedWord
            if let finished = tappedWord { wordTyped(finished) }
            tappedWord = nil
        }
        lastSwipedWord = nil
        swipeSuffix = ""
        if Script.rewritesWord && ch.isLetter {
            // Polish Glagolitic: the new letter may join the ones before it
            // (c + z = ⱍ), so the word under the cursor is written again.
            // The word so far: our own record if it is still ours, otherwise read
            // back from the text - then only the part after the last glyph typed
            // as such (ⰷ, ⱉ, ⰴⱐ), so those stay as the user chose them.
            let prev: (latin: String, shown: String)
            if let w = glagWord, !extendsSwipe || w.shown.isEmpty {
                prev = w
            } else {
                let word = Array(trailingWord(before))
                let cut = (0..<word.count).last(where: { Script.endsAtomic(word, $0) }).map { $0 + 1 } ?? 0
                let shown = String(word[cut...])
                prev = (Script.toLatin(shown), shown)
            }
            for _ in prev.shown { doc.deleteBackward() }
            let joined = Script.softenPL(prev.latin + latin)
            let now = Script.out(joined)
            put(now)
            glagWord = (joined, now)
        } else {
            // Polish Glagolitic: the word is finished - split d + z after a
            // prefix where it is two sounds (od-zyskać), then the space etc.
            if Script.rewritesWord, let w = glagWord {
                let fixed = Script.splitPrefixD(w.latin, known: swipeInput.knowsWord)
                if fixed != w.latin {
                    for _ in w.shown { doc.deleteBackward() }
                    put(Script.out(fixed))
                }
            }
            glagWord = nil
            // Interslavic Glagolitic: z after a typed d makes dzelo ⰷ, unless
            // that d was ḍ (hold d), which stays apart (variant 1, 261124).
            if Layout.isvGlagShift, latin.lowercased() == "z", !isvSplitD,
               let d = before.last, d == "ⰴ" || d == "Ⰴ" {
                doc.deleteBackward()
                put(d == "Ⰴ" ? "Ⰷ" : "ⰷ")
            } else if literal, let shown {
                // A Latin letter picked from a rune key's hold stays Latin.
                doc.insertLiteral(shown)
            } else {
                put(shown ?? Script.out(latin))
            }
            isvSplitD = latin == "ḍ" || latin == "Ḍ"
        }
        rearmShiftIfSentenceStart()
        refreshCompletions()
    }

    /// A titlo item from a letter's hold (`Titlo`). With text selected the
    /// whole selection is marked and the letter is not written; otherwise the
    /// letter goes in as any letter, then its mark.
    private func putTitlo(_ base: String, _ mark: String) {
        if decoding > 0 { queuedKeys.append { [weak self] in self?.putTitlo(base, mark) }; return }
        if let sel = doc.selectedText, sel.contains(where: \.isLetter) {
            doc.insertText(Titlo.over(sel))
            afterTitlo()
            return
        }
        // Closing half: the run from the opening half to the caret is written
        // again with the new letter, halves filled in (read BEFORE the letter
        // goes in - some apps report the text before the cursor late).
        if mark == Titlo.close, let run = Titlo.openRun(before: contextBefore ?? "") {
            if pendingSpace { if owesSpace { put(" ") }; pendingSpace = false }
            if let kept = lastSwipedWord { swipeInput.learn(from: Script.toLatin(kept)) }
            let bare = Titlo.strip(run)
            let letters = Script.rewritesWord
                ? Script.out(Script.softenPL(Script.toLatin(bare) + base))
                : bare + Script.out(base)
            for _ in run { doc.deleteBackward() }
            put(Titlo.over(letters))
            afterTitlo()
            return
        }
        insert(base)
        // Two glyphs from one key: written again with the mark over both.
        let glyphs = Script.out(base)
        let wrote = Script.rewritesWord ? (glagWord?.shown ?? "") : glyphs
        if glyphs.count > 1, wrote.hasSuffix(glyphs) {
            for _ in glyphs { doc.deleteBackward() }
            put(Titlo.apply(glyphs, mark))
        } else {
            doc.insertText(mark)
        }
        afterTitlo()
    }

    /// A word with a titlo is an abbreviation, never a word to learn or to
    /// complete; the Polish word re-write starts after it (`Script.endsAtomic`).
    private func afterTitlo() {
        glagWord = nil
        tappedWord = nil
        lastSwipedWord = nil
        pendingSpace = false
        ownEditAt = Date()
        refreshCompletions()
    }

    /// The text the last Shift press re-cased. Inserting it drops the
    /// selection (the proxy cannot select), so the next press finds it right
    /// before the cursor and goes on from there. Any other key ends it.
    private var recased: String?

    /// Re-cases the selection, or the word the previous press re-cased.
    /// False when there is nothing to re-case and Shift should act as Shift.
    private func cycleCase() -> Bool {
        let proxy = doc
        let text: String
        if let sel = proxy.selectedText, sel.contains(where: \.isLetter) {
            text = sel
        } else if let last = recased, proxy.selectedText?.isEmpty ?? true,
                  proxy.documentContextBeforeInput?.hasSuffix(last) == true {
            for _ in 0..<last.count { proxy.deleteBackward() }
            text = last
        } else if proxy.selectedText?.isEmpty ?? true,
                  pendingSpace || lastSwipedWord != nil || caretByHand || backToWord,
                  let word = Optional(trailingWord(contextBefore ?? "")),
                  !word.isEmpty, word.allSatisfy(\.isLetter),
                  (contextAfter?.first.map { !$0.isLetter } ?? true) {
            // A FINISHED word right before the caret - glided, taken from the
            // bar, or reached by moving the caret - is re-cased too, without
            // selecting it: Haus -> HAUS -> haus -> Haus (Android 3.9.28).
            for _ in 0..<word.count { proxy.deleteBackward() }
            text = word
        } else {
            recased = nil
            return false
        }
        let next: String
        if text == text.lowercased() {
            next = text.capitalized
        } else if text == text.capitalized {
            next = text.uppercased()
        } else {
            next = text.lowercased()
        }
        proxy.insertText(next)
        recased = next
        lastSwipedWord = nil
        tappedWord = nil
        refreshCompletions()
        return true
    }

    /// When a letter was last typed by a tap. A touch this soon after belongs
    /// to the typing run, never to a swipe (Android 3.5.30, TAP_RUN_MS):
    /// `master` typed fast was decoded as `mastet`.
    private var lastLetterTapAt = Date.distantPast
    private static let tapRun: TimeInterval = 0.25

    /// A glided or picked word stood in the text until something closed it:
    /// the user CONFIRMED it. Counts for the popularity ranking (opt-in,
    /// Interslavic only) and labels the gesture in the log with what was kept.
    private func wordKept(_ latin: String) {
        if Field.isPrivate { return }   // password, e-mail, address (Field)
        let w = latin.lowercased()
        Shared.appendGesture(["kind": "kept", "word": w, "lang": Layout.language,
                              "t": Date().timeIntervalSince1970])
        guard Layout.language == "isv", Shared.collectUsageOn,
              w.count >= 2, w.allSatisfy(\.isLetter) else { return }
        Shared.bump(Shared.usageKey, w)
    }

    /// A word typed letter by letter was finished by a space or a mark. A word
    /// the list does not know goes to the review queue (opt-in, Interslavic
    /// only; Android `Collector.record`): 3+ letters, lowercase start - a
    /// capital is usually a name - letters only.
    private func wordTyped(_ latin: String) {
        guard !Field.isPrivate, Layout.language == "isv", Shared.collectNewOn, latin.count >= 3,
              let first = latin.first, first.isLowercase,
              latin.allSatisfy(\.isLetter), !swipeInput.isKnown(latin) else { return }
        Shared.bump(Shared.newWordsKey, latin.lowercased())
    }

    /// The word being typed by taps, nil once a swipe or a suggestion touched it.
    private var tappedWord: String?
    /// The tapped word just finished by a space or punctuation.
    private var lastTappedWord: String?

    /// The bar while typing by taps: completions of the word under the cursor.
    /// Before this the bar kept the LAST SWIPE's candidates, which read as
    /// suggestions with no relation to what was being typed.
    ///
    /// A word the wordlist does not know gets `＋ word` in the FIRST slot,
    /// where it is seen (Android 3.5.29) - also right after its space, since
    /// that is when the eye notices nothing was offered. Lowercase-initial
    /// only: a capital is usually a name, and names do not belong in the list.
    ///
    /// The text is read in the chosen script and looked up in Latin.
    private func refreshCompletions() {
        // A password: the bar stays empty, the word typed is the secret.
        if Field.secret {
            completingPrefix = nil
            barToken += 1
            showSuggestions([])
            return
        }
        // An e-mail field: the bar offers the addresses typed before, and
        // what the field holds is kept when it is left (`Emails`).
        if Field.kind == .email {
            completingPrefix = nil
            barToken += 1
            let before = contextBefore ?? ""
            Emails.draft = (before + (contextAfter ?? "")).trimmingCharacters(in: .whitespacesAndNewlines)
            showSuggestions(Array(Emails.matching(Emails.typed(in: before)).prefix(3)),
                            current: nil, emails: true)
            return
        }
        // A field that asked for no suggestions (a typing drill): no words
        // and no `＋` chip (Android 3.12.115).
        if Field.noSuggest {
            completingPrefix = nil
            barToken += 1
            showSuggestions([])
            return
        }
        titloButton?.isHidden = !Titlo.offered
        let before = contextBefore ?? ""
        let typedShown = typedWord(before)
        let typed = Script.toLatin(typedShown)
        barToken += 1
        let token = barToken
        guard !typed.isEmpty else {
            completingPrefix = nil
            showSuggestions([])
            guard before.hasSuffix(" ") else { return }
            let shownWord = trailingWord(String(before.dropLast()))
            let finished = Script.toLatin(shownWord)
            guard let save = Self.saveForm(finished,
                                           after: String(before.dropLast(shownWord.count + 1)))
            else { return }
            let tapped = lastTappedWord
            swipeInput.complete(finished, limit: 0) { [weak self] _, known, rare in
                guard let self, self.barToken == token,
                      !known || (rare && tapped == finished) else { return }
                self.showSuggestions([Self.savePrefix + save], current: nil)
            }
            return
        }
        completingPrefix = typedShown
        let tapped = tappedWord
        // As many completions as the bar has slots (owner 261221: as many
        // proposals as possible); the `＋` chip takes the first one.
        swipeInput.complete(typed, limit: Self.slots) { [weak self] words, known, rare in
            guard let self, self.barToken == token, self.completingPrefix == typedShown else { return }
            let upper = typed.first?.isUppercase == true
            var shown = words.map { upper ? $0.prefix(1).uppercased() + $0.dropFirst() : $0 }
            if !known || (rare && tapped == typed),
               let save = Self.saveForm(typed, after: String(before.dropLast(typedShown.count))) {
                shown = [Self.savePrefix + save] + shown.prefix(Self.slots - 1)
            }
            self.showSuggestions(shown, current: nil)
        }
    }

    private var barToken = 0
    /// What each bar slot holds, in Latin (`＋ ` marks a save chip); the
    /// buttons show it in the chosen script.
    fileprivate var slotWords: [String?] = Array(repeating: nil, count: KeyboardViewController.slots)
    /// Android `SLOTS` (3.13.149): `＋` and up to 11 words while typing; the
    /// bar scrolls. A slot is as wide as on Android (112 dp).
    static let slots = 12
    static let slotWidth: CGFloat = 112
    /// The bar holds e-mail addresses, not words: shown and written as they are.
    fileprivate var barShowsEmails = false
    fileprivate static let savePrefix = "＋ "

    /// What `＋` would save for `word`, or nil. Lowercase-initial words as
    /// they are. A capital only where shift put it - the first word of a
    /// sentence (`Neznaneslovo` got no chip) - and then
    /// saved in lowercase; a capital mid-sentence is a name and stays out.
    private static func saveForm(_ word: String, after before: String) -> String? {
        // Nothing is learned in a password, e-mail or address field.
        guard !Field.isPrivate, word.count >= 3, SwipeDictionary.keys(of: word.lowercased()) != nil,
              let first = word.first else { return nil }
        // German: a capital marks a noun, not a name - kept as typed
        // (Android 3.9.29, `Madchen` mid-line got no chip).
        if Layout.language == "de" { return word.dropFirst().contains(where: \.isUppercase) ? nil : word }
        if first.isLowercase { return word }
        guard first.isUppercase, !word.dropFirst().contains(where: \.isUppercase),
              sentenceStart(before) else { return nil }
        return word.lowercased()
    }

    /// True when `before` (the text ahead of a word) ends a sentence: nothing
    /// yet, a new line, or `.` `?` `!` and spaces.
    private static func sentenceStart(_ before: String) -> Bool {
        let rest = before.reversed().drop { $0 == " " }
        guard let last = rest.first else { return true }
        return last.isNewline || ".?!…".contains(last)
    }

    /// Shift used to arm once at load and never again, so everything after the
    /// first word was lowercase forever. Re-arm at the start of a sentence -
    /// but never while Caps Lock is deliberately on.
    private func rearmShiftIfSentenceStart(confirmed: Bool = false) {
        guard shift != .locked, !shiftByHand else { return }
        let before = contextBefore ?? ""
        // `Probne versije SŠA`: shift came on mid-line after a cursor move.
        // Right after one, the proxy can report no context AND no text for a
        // moment. Never decide from that - look again once it has settled.
        if before.isEmpty && !confirmed {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) { [weak self] in
                self?.rearmShiftIfSentenceStart(confirmed: true)
            }
            return
        }
        // An EMPTY context is not proof of an empty field: right after our own
        // edits some hosts briefly report nothing, and that armed shift in the
        // middle of a word (`napiŠ`). Empty counts only when the field is.
        // A bare new line is NOT a sentence start: typing a
        // list or a word per line got a capital on every line, and deleting a
        // test mark at the start of a line armed it again each time (log
        // 17:38, `chciałbym \n\n` -> on). A new line after `.` `!` `?` still is.
        let lines = before.trimmingCharacters(in: .whitespacesAndNewlines)
        let atStart = before.isEmpty ? !doc.hasText : lines.isEmpty
        let afterStop = lines.last.map { ".!?".contains($0) } ?? false
        // `.` right after a glide: the space is owed to the next word, so there
        // is no gap yet - and the next glide came out lowercase (Android 3.9.26,
        // `Bis Morgen. guten`). The owed space counts as the gap.
        let gap = (before.last.map { $0 == " " || $0.isNewline } ?? false)
            || (stopAfterGlide && before.last.map { ".!?".contains($0) } == true)
        // Settings: the capital at the start of a sentence can be turned off.
        // An abbreviation of the language (`np.`, `e.g.`) is not the end of a
        // sentence (owner 261221) - unless a new line followed it.
        let newLine = before.reversed().drop { $0 == " " || $0 == "\t" }.first?.isNewline ?? false
        let abbrev = !newLine && Abbrev.endsWithAbbrev(lines, lang: Layout.language)
        let wanted: ShiftState = (atStart || (afterStop && gap && !abbrev)) && Shared.flag("auto_cap") && !Field.noCaps
            && Layout.hasCase ? .on : .off
        if wanted != shift {
            #if DEBUG
            // Why shift switched: the tail the proxy reported at that moment.
            GestureFile.note("shift", ["on": wanted == .on, "ctx": String(before.suffix(16)),
                                       "hasText": doc.hasText, "confirmed": confirmed])
            #endif
            shift = wanted
            refreshTitles()
            rowsStack?.arrangedSubviews.forEach { row in
                (row as? UIStackView)?.arrangedSubviews.forEach { v in
                    if let b = v as? UIButton, b.accessibilityIdentifier == nil,
                       b.title(for: .normal)?.contains("⇧") == true
                        || b.title(for: .normal)?.contains("⬆") == true {
                        b.setTitle(shiftTitle, for: .normal)
                    }
                }
            }
        }
    }

    private func refreshTitles() {
        for b in letterButtons {
            if let id = b.accessibilityIdentifier, let ch = id.first {
                b.setTitle(title(for: ch), for: .normal)
            }
        }
    }

    // MARK: - Longpress popup

    /// Popup cells: white in light mode, a lighter grey than the black keys in dark.
    private static let popupCell = UIColor { t in
        t.userInterfaceStyle == .dark ? UIColor(white: 0.30, alpha: 1) : .white
    }

    private func showPopup(over key: UIButton, variants: [String], raw: Bool = false,
                           rawItems: Set<String> = []) {
        dismissPopup()

        // One label per variant so a finger slide can pick between them.
        let strip = UIStackView()
        strip.axis = .horizontal
        strip.distribution = .fillEqually
        // Thin separator lines between the cells: several Glagolitic letters
        // in one cell (ⰴⰸⱐ) ran into the next one.
        strip.spacing = 1
        // Opaque, and one step lighter than the keys in dark mode, so the strip
        // stands out without the keys showing through it.
        strip.backgroundColor = .opaqueSeparator
        strip.layer.cornerRadius = 6
        strip.layer.borderWidth = 1
        strip.layer.borderColor = UIColor.separator.cgColor
        strip.layer.masksToBounds = true
        strip.translatesAutoresizingMaskIntoConstraints = false

        // The first variant sits over the key and the rest run AWAY from the
        // nearer edge, so a key on the right half opens leftward. Centring the
        // strip pushed a long one (11 marks on `.`) against the left margin,
        // and the comma - the first and most used - landed far from the thumb.
        // `variantLabels` stays in variant order; only the
        // strip shows them mirrored.
        let opensLeft = key.convert(key.bounds, to: view).midX > view.bounds.midX
        // A cell is wide enough for its longest variant (one letter: 40 pt).
        // In runes the strip shows runes, as the keys do.
        func shown(_ item: String) -> String {
            if raw || rawItems.contains(item) { return item }
            if let r = Script.runes { return Runes.encode(Script.out(item), r) }
            return Script.out(item)
        }
        let longest = variants.map { shown($0).count }.max() ?? 1
        let cellWidth: CGFloat = longest > 1 ? CGFloat(14 + 18 * longest) : 40
        popupOpensLeft = opensLeft
        variantLabels = variants.map { item in
            let l = UILabel()
            // Every surface the user sees goes through the script - the
            // Android popup once skipped it and Cyrillic `з` held showed `з`.
            l.text = shown(item)
            l.adjustsFontSizeToFitWidth = true
            l.minimumScaleFactor = 0.4
            l.font = raw ? .systemFont(ofSize: 24) : Self.glagFont(24)
            l.textAlignment = .center
            l.textColor = .label
            l.backgroundColor = Self.popupCell
            return l
        }
        for l in (opensLeft ? variantLabels.reversed() : variantLabels) {
            strip.addArrangedSubview(l)
        }

        view.addSubview(strip)

        // A keyboard extension is clipped to its own frame - it cannot draw
        // over the app above it the way the system keyboard does. Rows 1-3
        // always have a full row above them. Row 0 has only the suggestion
        // strip, so there the popup goes OVER that strip, lower than elsewhere
        // but above the finger (it used to show below `u` and `e`, hidden
        // under the thumb). It drops below the key only when even the
        // strip is missing (less than `minAbove` points above the key).
        let minAbove: CGFloat = 28
        let roomAbove = key.convert(key.bounds, to: view).minY - 3
        let fitsAbove = key.tag > 0 || roomAbove >= minAbove

        var constraints = [
            opensLeft
                ? strip.trailingAnchor.constraint(equalTo: key.trailingAnchor, constant: 4)
                : strip.leadingAnchor.constraint(equalTo: key.leadingAnchor, constant: -4),
            strip.heightAnchor.constraint(equalTo: key.heightAnchor, multiplier: 1.15),
            strip.heightAnchor.constraint(greaterThanOrEqualToConstant: minAbove),
            strip.widthAnchor.constraint(greaterThanOrEqualTo: key.widthAnchor),
            strip.widthAnchor.constraint(
                equalToConstant: max(CGFloat(variants.count) * cellWidth, 44)),
            strip.leadingAnchor.constraint(greaterThanOrEqualTo: view.leadingAnchor,
                                           constant: 2),
            strip.trailingAnchor.constraint(lessThanOrEqualTo: view.trailingAnchor,
                                            constant: -2),
        ]
        constraints.append(fitsAbove
            ? strip.bottomAnchor.constraint(equalTo: key.topAnchor, constant: -2)
            : strip.topAnchor.constraint(equalTo: key.bottomAnchor, constant: 2))
        if fitsAbove {
            constraints.append(
                strip.topAnchor.constraint(greaterThanOrEqualTo: view.topAnchor,
                                           constant: 1))
        }
        // The width constraint is the one to give up if the strip would run off
        // the edge; the anchor to the key and the edge margins matter more.
        constraints[4].priority = .defaultHigh
        constraints[0].priority = .defaultHigh
        // On row 0 the strip shrinks to the room left under the frame's top
        // (the `topAnchor >= view.topAnchor` below) instead of breaking it.
        constraints[1].priority = .defaultHigh
        NSLayoutConstraint.activate(constraints)

        view.bringSubviewToFront(strip)
        view.layoutIfNeeded()
        popupStrip = strip
        popup = strip
    }

    /// Hold on space: the ticked languages as a VERTICAL list of full names
    /// over the space bar (a horizontal strip of codes was hard to notice). The keyboard is clipped to its own frame, so when the
    /// rows would not fit above the space bar the list breaks into columns.
    private func showLanguageList(over key: UIButton, langs: [String], named: Bool = true) {
        dismissPopup()
        let rowH: CGFloat = 40, colW: CGFloat = 170
        let keyFrame = key.convert(key.bounds, to: view)
        let maxRows = max(1, Int((keyFrame.minY - 6) / rowH))
        let cols = (langs.count + maxRows - 1) / maxRows
        let rows = (langs.count + cols - 1) / cols

        let grid = UIStackView()
        grid.axis = .horizontal
        grid.distribution = .fillEqually
        grid.backgroundColor = .systemBackground
        grid.layer.cornerRadius = 10
        grid.layer.borderWidth = 1
        grid.layer.borderColor = UIColor.separator.cgColor
        grid.layer.masksToBounds = true
        grid.translatesAutoresizingMaskIntoConstraints = false

        variantLabels = langs.map { code in
            let l = UILabel()
            l.text = "  " + (named ? Layout.name(code) : code)
            l.font = .systemFont(ofSize: 19)
            l.adjustsFontSizeToFitWidth = true
            l.minimumScaleFactor = 0.6
            l.textColor = .label
            return l
        }
        for c in 0..<cols {
            let column = UIStackView()
            column.axis = .vertical
            column.distribution = .fillEqually
            for r in 0..<rows {
                let i = c * rows + r
                column.addArrangedSubview(i < variantLabels.count ? variantLabels[i] : UIView())
            }
            grid.addArrangedSubview(column)
        }
        view.addSubview(grid)
        let centre = grid.centerXAnchor.constraint(equalTo: key.centerXAnchor)
        centre.priority = .defaultHigh
        NSLayoutConstraint.activate([
            grid.bottomAnchor.constraint(equalTo: key.topAnchor, constant: -4),
            grid.heightAnchor.constraint(equalToConstant: CGFloat(rows) * rowH),
            grid.widthAnchor.constraint(equalToConstant: min(CGFloat(cols) * colW, view.bounds.width - 4)),
            centre,
            grid.leadingAnchor.constraint(greaterThanOrEqualTo: view.leadingAnchor, constant: 2),
            grid.trailingAnchor.constraint(lessThanOrEqualTo: view.trailingAnchor, constant: -2),
        ])
        view.bringSubviewToFront(grid)
        view.layoutIfNeeded()
        popupStrip = grid
        popup = grid
    }

    /// The row the finger is over - the nearest one when it strays outside
    /// the list, so the pick does not need to be precise.
    private func languageIndex(at point: CGPoint) -> Int {
        var best = selected, bestD = CGFloat.greatestFiniteMagnitude
        for (i, l) in variantLabels.enumerated() {
            let f = l.convert(l.bounds, to: view)
            let dx = max(0, max(f.minX - point.x, point.x - f.maxX))
            let dy = max(0, max(f.minY - point.y, point.y - f.maxY))
            let d = dx * dx + dy * dy
            if d < bestD { bestD = d; best = i }
        }
        return best
    }

    private func indexOfVariant(atX x: CGFloat, count: Int) -> Int {
        guard let strip = popupStrip, count > 0, strip.bounds.width > 0 else { return 0 }
        let slot = strip.bounds.width / CGFloat(count)
        let i = min(count - 1, max(0, Int(x / slot)))
        return popupOpensLeft ? count - 1 - i : i
    }

    private func highlightSelection() {
        for (i, l) in variantLabels.enumerated() {
            let on = (i == selected)
            l.backgroundColor = on ? .systemBlue : .clear
            l.textColor = on ? .white : .label
        }
    }

    private func dismissPopup() {
        popup?.removeFromSuperview()
        popup = nil
        popupStrip = nil
        variantLabels = []
        selected = 0
    }
}

// MARK: - Suggestions and swiping

extension KeyboardViewController: SwipeHost {

    static let suggestionBarHeight: CGFloat = 38
    /// How far above the top letter row a glide may still start.
    static let glideAboveLetters: CGFloat = 24

    /// The bar sits INSIDE our own frame, above the keys, and the extension is
    /// made taller to hold it. That is the difference between this and the
    /// longpress popup: a keyboard extension may grow downward into its own
    /// height, it may not draw upward over the host app.
    fileprivate func buildSuggestionBar() {
        // A row of fixed-width slots inside a scroll view (Android 3.13.149):
        // the words past the screen's edge are reached by dragging the bar.
        let row = UIStackView()
        row.axis = .horizontal
        row.spacing = 2
        row.translatesAutoresizingMaskIntoConstraints = false
        let stack = BarScroll()
        stack.showsHorizontalScrollIndicator = false
        stack.showsVerticalScrollIndicator = false
        stack.alwaysBounceHorizontal = false
        stack.delaysContentTouches = false
        // iOS 26 blurs and fades what a scroll view shows near its edges; the
        // whole bar is one such edge, and the words came out as a smudge.
        if #available(iOS 26.0, *) {
            stack.topEdgeEffect.isHidden = true
            stack.bottomEdgeEffect.isHidden = true
            stack.leftEdgeEffect.isHidden = true
            stack.rightEdgeEffect.isHidden = true
        }
        stack.contentInsetAdjustmentBehavior = .never
        stack.translatesAutoresizingMaskIntoConstraints = false
        stack.addSubview(row)
        NSLayoutConstraint.activate([
            row.leadingAnchor.constraint(equalTo: stack.contentLayoutGuide.leadingAnchor),
            row.trailingAnchor.constraint(equalTo: stack.contentLayoutGuide.trailingAnchor),
            row.topAnchor.constraint(equalTo: stack.contentLayoutGuide.topAnchor),
            row.bottomAnchor.constraint(equalTo: stack.contentLayoutGuide.bottomAnchor),
            row.heightAnchor.constraint(equalTo: stack.frameLayoutGuide.heightAnchor),
        ])

        suggestionButtons = (0..<Self.slots).map { _ in
            let b = UIButton(type: .system)
            b.isHidden = true
            b.widthAnchor.constraint(equalToConstant: Self.slotWidth).isActive = true
            b.titleLabel?.font = .systemFont(ofSize: 17)
            b.titleLabel?.adjustsFontSizeToFitWidth = true
            b.titleLabel?.minimumScaleFactor = 0.7
            b.setTitleColor(.label, for: .normal)
            b.addTarget(self, action: #selector(tapSuggestion(_:)), for: .touchUpInside)
            // Right after a glide or ⌫ a tap on the bar
            // sometimes does nothing. Every touch is logged to measure why.
            for (ev, name) in [(UIControl.Event.touchDown, "down"), (.touchUpOutside, "upOutside"),
                               (.touchCancel, "cancel"), (.touchUpInside, "up")] {
                b.addAction(UIAction { [weak self, weak b] _ in
                    guard let self, let b else { return }
                    let i = self.suggestionButtons.firstIndex(of: b) ?? -1
                    swipeLog.notice("isv-bar: \(name, privacy: .public) slot \(i, privacy: .public) word \(i >= 0 ? (self.slotWords[i] ?? "-") : "?", privacy: .public) enabled \(b.isEnabled, privacy: .public) decoding \(self.decoding, privacy: .public) swiped \(self.lastSwipedWord ?? "-", privacy: .public) prefix \(self.completingPrefix ?? "-", privacy: .public)")
                }, for: ev)
            }
            row.addArrangedSubview(b)
            return b
        }

        view.addSubview(stack)
        suggestionBar = stack
        // Undo the keyboard's last edit, at the left end of the bar (owner
        // 261124, variant B). Only what this keyboard wrote or deleted.
        let undo = UIButton(type: .system)
        undo.setImage(UIImage(systemName: "arrow.uturn.backward"), for: .normal)
        undo.tintColor = .label
        undo.setPreferredSymbolConfiguration(.init(pointSize: 19, weight: .semibold), forImageIn: .normal)
        undo.accessibilityLabel = "Undo"
        undo.translatesAutoresizingMaskIntoConstraints = false
        undo.isEnabled = !Doc.journal.isEmpty
        undo.addAction(UIAction { [weak self] _ in
            guard let self else { return }
            self.ownEditAt = Date()
            self.logEvent("undo")
            let done = self.doc.undo()
            swipeLog.notice("isv-undo: \(done, privacy: .public) left \(Doc.journal.count, privacy: .public)")
            self.glagWord = nil
            self.tappedWord = nil
            self.lastSwipedWord = nil
            self.completingPrefix = nil
            self.refreshCompletions()
        }, for: .touchUpInside)
        // ↷ right of ↶: does again what ↶ took back (owner 261124).
        let redo = UIButton(type: .system)
        redo.setImage(UIImage(systemName: "arrow.uturn.forward"), for: .normal)
        redo.tintColor = .label
        redo.setPreferredSymbolConfiguration(.init(pointSize: 19, weight: .semibold), forImageIn: .normal)
        redo.accessibilityLabel = "Redo"
        redo.translatesAutoresizingMaskIntoConstraints = false
        redo.isEnabled = !Doc.redoStack.isEmpty
        redo.addAction(UIAction { [weak self] _ in
            guard let self else { return }
            self.ownEditAt = Date()
            self.logEvent("redo")
            let done = self.doc.redo()
            swipeLog.notice("isv-redo: \(done, privacy: .public) left \(Doc.redoStack.count, privacy: .public)")
            self.glagWord = nil
            self.tappedWord = nil
            self.lastSwipedWord = nil
            self.completingPrefix = nil
            self.refreshCompletions()
        }, for: .touchUpInside)
        Doc.onJournal = { [weak self, weak undo, weak redo] in
            undo?.isEnabled = !Doc.journal.isEmpty
            redo?.isEnabled = !Doc.redoStack.isEmpty
            self?.fitUndoToBar()
        }
        view.addSubview(undo)
        view.addSubview(redo)
        undoButton = undo
        redoButton = redo
        // Titlo over the selection, or without one over the word at the
        // caret (owner 261124: selecting on a phone is awkward). A word that
        // has a titlo already loses it. Glagolitic only.
        let titlo = UIButton(type: .system)
        titlo.setImage(Self.titloIcon, for: .normal)
        titlo.tintColor = .label
        titlo.accessibilityLabel = "Titlo"
        titlo.translatesAutoresizingMaskIntoConstraints = false
        titlo.addAction(UIAction { [weak self] _ in self?.logEvent("titlo"); self?.titloOnWord() }, for: .touchUpInside)
        titloButton = titlo
        view.addSubview(titlo)
        // Hide the keyboard, at the right end of the bar as
        // on most keyboards.
        let hide = UIButton(type: .system)
        hide.setImage(UIImage(systemName: "keyboard.chevron.compact.down"), for: .normal)
        hide.tintColor = .secondaryLabel
        hide.accessibilityLabel = "Hide keyboard"
        hide.translatesAutoresizingMaskIntoConstraints = false
        hide.addAction(UIAction { [weak self] _ in self?.dismissKeyboard() }, for: .touchUpInside)
        view.addSubview(hide)
        NSLayoutConstraint.activate([
            hide.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -3),
            hide.centerYAnchor.constraint(equalTo: stack.centerYAnchor),
            hide.widthAnchor.constraint(equalToConstant: 40),
            hide.heightAnchor.constraint(equalToConstant: Self.suggestionBarHeight),
            undo.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 3),
            undo.centerYAnchor.constraint(equalTo: stack.centerYAnchor),
            undo.widthAnchor.constraint(equalToConstant: 40),
            undo.heightAnchor.constraint(equalToConstant: Self.suggestionBarHeight),
            redo.leadingAnchor.constraint(equalTo: undo.trailingAnchor),
            redo.centerYAnchor.constraint(equalTo: stack.centerYAnchor),
            redo.widthAnchor.constraint(equalToConstant: 40),
            redo.heightAnchor.constraint(equalToConstant: Self.suggestionBarHeight),
            titlo.trailingAnchor.constraint(equalTo: hide.leadingAnchor),
            titlo.centerYAnchor.constraint(equalTo: stack.centerYAnchor),
            titlo.widthAnchor.constraint(equalToConstant: 40),
            titlo.heightAnchor.constraint(equalToConstant: Self.suggestionBarHeight),
            stack.trailingAnchor.constraint(equalTo: titlo.leadingAnchor, constant: -2),
            stack.topAnchor.constraint(equalTo: view.topAnchor, constant: 2),
            stack.heightAnchor.constraint(equalToConstant: Self.suggestionBarHeight),
        ])
        barAfterUndo = stack.leadingAnchor.constraint(equalTo: redo.trailingAnchor, constant: 2)
        barAtEdge = stack.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 3)
        barAfterUndo?.isActive = true
    }

    /// ↶ ↷ step aside while the bar shows words (owner 261221, variant A,
    /// Android 3.14.155): with them the bar had room for `＋ dosz` and one
    /// word. On an empty bar they come back. Only on a change.
    private func fitUndoToBar() {
        // They stay while there is a step to take back or to redo, at the
        // cost of one word on the bar: after ↶ of an Enter the caret stands
        // behind a word, the bar fills, and the second ↶ was out of reach.
        let words = slotWords.contains { $0 != nil }
            && Doc.journal.isEmpty && Doc.redoStack.isEmpty
        guard let undo = undoButton, undo.isHidden != words else { return }
        undo.isHidden = words
        redoButton?.isHidden = words
        // Off before on: both at once would pin the bar's edge twice.
        if words { barAfterUndo?.isActive = false; barAtEdge?.isActive = true }
        else { barAtEdge?.isActive = false; barAfterUndo?.isActive = true }
    }

    /// A touch that began on the lower edge of the bar is the bar's own once
    /// the bar has scrolled under it; when it comes down into the letters
    /// first, it is a glide and the bar is put back (Android `bandDispatch`).
    func barKeepsTouch(from start: CGPoint) -> Bool {
        guard let bar = suggestionBar, let top = topLetterRowView else { return false }
        guard start.y < top.convert(top.bounds, to: view).minY else { return false }
        if abs(bar.contentOffset.x - barScrollAtTouch) > 1 { return true }
        // The glide takes the finger: the bar's own drag ends here.
        bar.panGestureRecognizer.isEnabled = false
        bar.panGestureRecognizer.isEnabled = true
        return false
    }

    /// `current` is the index of the word now in the text, marked bold; nil
    /// after a rejected swipe, when none of them is.
    fileprivate func showSuggestions(_ words: [String], current: Int? = 0, emails: Bool = false) {
        barShowsEmails = emails
        titloButton?.isHidden = !Titlo.offered      // also after a language or script switch
        swipeLog.notice("isv-bar: show \(words.joined(separator: "|"), privacy: .public)")
        slotWords = suggestionButtons.indices.map { i in
            i < words.count && !words[i].isEmpty ? words[i] : nil
        }
        // New words start at the left edge (Android 3.13.141): the bar kept
        // the scroll of the last pick and looked empty. Not while a finger
        // rests on a word, which would slide it away.
        if let bar = suggestionBar, bar.contentOffset.x != 0,
           !suggestionButtons.contains(where: \.isTracking) {
            bar.setContentOffset(.zero, animated: false)
        }
        fitUndoToBar()
        for (i, b) in suggestionButtons.enumerated() {
            let word = slotWords[i].map { w in
                emails ? w
                    : w.hasPrefix(Self.savePrefix)
                    ? Self.savePrefix + Script.out(String(w.dropFirst(Self.savePrefix.count)))
                    : Script.out(w)
            }
            b.setTitle(word, for: .normal)
            b.isEnabled = word != nil
            b.isHidden = word == nil
            b.setTitleColor(i == current ? .label : .secondaryLabel, for: .normal)
            b.titleLabel?.font = .systemFont(ofSize: 17, weight: i == current ? .semibold : .regular)
        }
        logStrip()
    }

    // MARK: Test-round log (Android `GestureLog.event`, 3.11.25): what is not
    // a glide - `strip` (the word being typed and what the bar shows for it,
    // the evidence for "the bar was empty"), `titlo`, `undo`, `redo`, `globe`,
    // `settings`, `slot`. File only, only while the gesture log is on, and
    // never in a password field: there the word being typed IS the secret.

    private func logEvent(_ kind: String, _ word: String = "", strip: [String]? = nil) {
        guard Shared.gestureLogOn, !Field.isPrivate,
              textDocumentProxy.isSecureTextEntry != true else { return }
        var row: [String: Any] = [
            "kind": kind, "t": Date().timeIntervalSince1970,
            "lang": Layout.language, "script": Script.choice, "word": word,
        ]
        if let strip { row["strip"] = strip }
        Shared.appendGesture(row)
    }

    /// What the bar shows right now for the word at the caret - logged only
    /// when it changed, so a refresh does not repeat the same line.
    private func logStrip() {
        guard Shared.gestureLogOn else { return }
        let word = Script.toLatin(trailingWord(contextBefore ?? ""))
        let shown = suggestionButtons.compactMap { $0.title(for: .normal) }.filter { !$0.isEmpty }
        let key = word + "\u{0}" + shown.joined(separator: "\u{0}")
        if key == lastStripLog { return }
        lastStripLog = key
        logEvent("strip", word, strip: shown)
    }

    @objc fileprivate func tapSuggestion(_ sender: UIButton) {
        glagWord = nil
        ownEditAt = Date()
        guard let i = suggestionButtons.firstIndex(of: sender),
              let word = slotWords[i], !word.isEmpty else { return }
        if barShowsEmails {
            // The address being typed (everything back to a space) becomes
            // the tapped one (Android `applyEmail`).
            for _ in Emails.typed(in: contextBefore ?? "") { doc.deleteBackward() }
            doc.insertText(word)
            Emails.draft = word
            tappedWord = nil
            lastSwipedWord = nil
            pendingSpace = false
            showSuggestions([])
            return
        }
        logEvent("slot", word)
        if word.hasPrefix(Self.savePrefix) {
            // Saves; the text stays exactly as typed.
            let saved = String(word.dropFirst(Self.savePrefix.count))
            swipeInput.addUserWord(saved)
            slotWords[i] = nil
            sender.setTitle("✓ " + Script.out(saved), for: .normal)
            sender.isEnabled = false
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            return
        }
        // A tapped word that stands low in the wordlist is ranked higher from
        // now on (`SwipeInput.notePick`).
        swipeInput.notePick(word)
        if let typed = completingPrefix {
            // Replace the partly typed word and treat the result like a swipe:
            // space owed before the next word, backspace takes it whole.
            completingPrefix = nil
            tappedWord = nil
            // Caret put back inside a word (`E|ssen`): the letters after it
            // belong to the word being replaced (Android 3.9.31, `essenssen`).
            let tail = (contextAfter ?? "").prefix { $0.isLetter }.count
            let kept = String((contextBefore ?? "").dropLast(typed.count))
            if tail > 0 { ownCaretMoveAt = Date(); doc.adjustTextPosition(byCharacterOffset: tail) }
            for _ in 0..<(Layout.strokes(typed) + tail) { doc.deleteBackward() }
            let shown = outWord(word)
            put(shown)
            markWordEnd(kept + shown)
            lastSwipedWord = shown
            swipeSuffix = ""
            swipeCommittedAt = Date()
            pendingSpace = true
            lastCandidates = []
            swipeInput.forgetSample()
            showSuggestions([word])
            return
        }
        if lastSwipedWord == nil {
            // After a rejected swipe nothing is in the text to replace.
            commitSwipe(word)
        } else {
            replaceLastSwipedWord(with: word)
        }
        // The tapped word becomes the committed one, so the bar re-marks it.
        var words = slotWords.compactMap { $0 }
        if let at = words.firstIndex(of: word) {
            words.remove(at: at)
            words.insert(word, at: 0)
        }
        showSuggestions(words)
    }

    /// Puts a decoded word in, spacing it from whatever came before.
    fileprivate func commitSwipe(_ word: String) {
        glagWord = nil
        caretByHand = false
        backToWord = false
        ownEditAt = Date()
        tappedWord = nil
        let cased = isUppercase ? word.prefix(1).uppercased() + word.dropFirst() : word
        let before = contextBefore ?? ""
        let after = contextAfter ?? ""
        // Thai writes its words without a space between them.
        let spaced = Layout.spacedWords
        let lead = spaced && !elidedBefore && owesSpace
        // Swiped into the middle of text, right before a word: bring the space
        // after it too, or it glues on (`Dobramožlivost`).
        let trail = spaced && (after.first.map { $0.isLetter || $0.isNumber } ?? false)
        swipeSuffix = trail ? " " : ""
        let shown = outWord(cased)
        put((lead ? " " : "") + shown + swipeSuffix)
        markWordEnd(before + (lead ? " " : "") + shown + swipeSuffix)
        lastSwipedWord = shown
        swipeCommittedAt = Date()
        pendingSpace = spaced && !trail
        if shift == .on { shift = .off; refreshTitles() }
    }

    fileprivate func replaceLastSwipedWord(with word: String) {
        glagWord = nil
        guard let previous = lastSwipedWord else { return }
        // The caret moved since the glide: deleting `previous.count` letters
        // here would eat the text at the new place (Android `E Essensssen`).
        guard (contextBefore ?? "").hasSuffix(previous + swipeSuffix) else {
            lastSwipedWord = nil
            swipeSuffix = ""
            pendingSpace = false
            commitSwipe(word)
            return
        }
        let kept = String((contextBefore ?? "").dropLast(previous.count + swipeSuffix.count))
        for _ in 0..<(Layout.strokes(previous) + swipeSuffix.count) { doc.deleteBackward() }
        // Exactly as tapped. Copying the old word's capital here is why
        // tapping `dobra` under a wrongly capitalised `Dobra` changed nothing;
        // the bar already shows the candidates in the case they went in.
        let shown = outWord(word)
        put(shown + swipeSuffix)
        markWordEnd(kept + shown + swipeSuffix)
        lastSwipedWord = shown
        pendingSpace = Layout.spacedWords && swipeSuffix.isEmpty
    }

    /// German: `wir leben` but `das Leben` - one glide, two words. The word
    /// in front decides when it is telling (Android `germanCaseByContext`,
    /// 3.9.25); with the nouns switch off every candidate goes in lowercase.
    private func germanCaseByContext(_ words: [String]) -> [String] {
        guard Layout.language == "de", !words.isEmpty else { return words }
        if !Shared.flag("de_nouns") {
            var out: [String] = []
            for w in words { let l = w.prefix(1).lowercased() + w.dropFirst(); if !out.contains(l) { out.append(l) } }
            return out
        }
        guard let dict = swipeInput.dictionary, let twin = SwipeInput.caseTwin(words[0], dict) else { return words }
        let before = contextBefore ?? ""
        let prev = String(before.reversed().drop { !$0.isLetter }.prefix { $0.isLetter }.reversed()).lowercased()
        let wantCap: Bool
        if Self.deBeforeNoun.contains(prev) { wantCap = true }
        else if Self.deBeforeLower.contains(prev) { wantCap = false }
        else { return words }
        let pick = (words[0].first?.isUppercase == wantCap) ? words[0] : twin
        return [pick] + words.filter { $0 != pick }
    }

    /// A text of the ⚙ panel in the KEYBOARD's language (Android `pt`,
    /// 3.9.29): German on the German keyboard, Interslavic on the Interslavic
    /// and Proto-Slavic ones, English where a language has none.
    private static func pt(_ key: String) -> String {
        guard let row = PanelTexts.text[key] else { return key }
        let code: String
        switch Layout.language {
        case "isv", "sla": code = "isv"
        case "sr": code = Script.mode == .cyrillic ? "sr-Cyrl" : "sr"
        default: code = Layout.language
        }
        let t = row[code] ?? row["en"] ?? key
        // Interslavic in Cyrillic or Glagolitic, as before.
        return code == "isv" ? Script.out(t) : t
    }

    /// Android `DE_BEFORE_NOUN`: after these a glide's case twin is the noun.
    private static let deBeforeNoun: Set<String> = [
        "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem", "einer", "eines",
        "kein", "keine", "keinen", "keinem", "keiner", "mein", "meine", "meinen", "meinem", "meiner",
        "dein", "deine", "deinen", "deinem", "sein", "seine", "seinen", "seinem", "unser", "unsere",
        "dieser", "diese", "dieses", "diesen", "diesem", "jeder", "jede", "jedes", "guten", "gute",
        "zum", "zur", "im", "am", "vom", "beim", "ins", "ans", "fürs",
    ]
    /// Android `DE_BEFORE_LOWER`: after these it is the lowercase word.
    private static let deBeforeLower: Set<String> = [
        "ich", "du", "er", "es", "wir", "man", "will", "willst", "wollen", "kann", "kannst",
        "können", "muss", "musst", "müssen", "soll", "sollst", "sollen", "darf", "dürfen",
        "möchte", "möchten", "mag", "zu", "nicht", "gern", "gerne", "bis",
    ]

    // MARK: SwipeHost

    var swipeSurface: UIView { view }

    /// A gesture may not START on the bottom row: a thumb sliding a little on
    /// space was taken for a swipe and the space was cancelled.
    func swipeCanStart(at point: CGPoint) -> Bool {
        // Mid-word hand typing: a touch landing right after a typed letter is
        // the next tap, even if the finger rolls. What is typed by hand stays
        // as typed - nothing gets decoded over it.
        if Date().timeIntervalSince(lastLetterTapAt) < Self.tapRun { return false }
        for k in noGlideKeys where k.convert(k.bounds, to: view).contains(point) { return false }
        guard let bottom = bottomRowView else { return true }
        // Nor on the suggestion bar, but a thumb aiming at the top row often
        // lands a little above it: up to 24 pt over the letters still starts
        // a glide (Android 3.12.99).
        if let top = topLetterRowView,
           point.y < top.convert(top.bounds, to: view).minY - Self.glideAboveLetters {
            return false
        }
        barScrollAtTouch = suggestionBar?.contentOffset.x ?? 0
        return point.y < bottom.convert(bottom.bounds, to: view).minY - 3
    }

    var swipeCanBegin: Bool {
        // No letters to cross on the numeric layer, and the longpress popup
        // owns the finger while it is up.
        // Nor in a password: a glide writes dictionary words (Field).
        !showingNumeric && !showingEmoji && !showingSettings && popup == nil && !Field.secret
    }

    var swipeKeyCentres: ([CGPoint], CGFloat) {
        var centres = [CGPoint](repeating: .zero, count: Layout.swipeKeys.count)
        var width: CGFloat = 0
        guard !showingNumeric else { return (centres, 0) }

        for b in letterButtons {
            guard let id = b.accessibilityIdentifier,
                  let ch = id.lowercased().first,
                  let index = Layout.swipeIndex(button: ch)
            else { continue }
            let centre = b.superview?.convert(b.center, to: view) ?? b.center
            centres[index] = centre
            width = max(width, b.bounds.width)
        }
        // Interslavic Glagolitic 261124: nj sits under hold n, so its glide
        // route crosses the n key.
        if Layout.isvGlagShift, let n = Layout.swipeIndex("n"), let l = Layout.swipeIndex("l") {
            centres[Layout.njKey] = centres[n]
            centres[Layout.ljKey] = centres[l]
        }
        return (centres, width)
    }

    func swipeWillDecode() {
        // Two swipes in a row: the first word was kept.
        if let kept = lastSwipedWord {
            swipeInput.learn(from: kept)
            wordKept(Script.toLatin(kept))
        }
        decoding += 1
        // Never strand the keys: if a decode somehow never reports back, let
        // them through after a second anyway.
        let mine = decoding
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { [weak self] in
            guard let self, self.decoding == mine else { return }
            self.decoding = 0
            self.flushQueuedKeys()
        }
    }

    private func flushQueuedKeys() {
        let keys = queuedKeys
        queuedKeys = []
        keys.forEach { $0() }
    }

    /// A glide that produced NOTHING still ends the glide before it (Android
    /// 3.7, `KeyboardView.glideMissed`). Returning early left the state of the
    /// word committed EARLIER armed: the next backspace wiped it whole, the
    /// bar still offered its old alternatives, and a letter typed inside the
    /// extend window glued onto it. Nothing is deleted - the previous word
    /// stays as typed, it just stops being "the word just glided".
    ///
    /// The owed space is kept: it belongs to the word standing in the text.
    /// The earlier word was already learned from in `swipeWillDecode`; the
    /// sample of THIS gesture is dropped, because no word came from it.
    private func glideMissed() {
        lastSwipedWord = nil
        lastCandidates = []
        swipeSuffix = ""
        swipeCommittedAt = .distantPast
        trimAfterWipe = nil
        completingPrefix = nil
        swipeInput.forgetSample()
        // Deliberately not refreshCompletions(): the cursor sits after the
        // previous word, so completions would continue a word nobody is typing.
        showSuggestions([])
    }

    func swipeDidFinish(candidates found: [String]) {
        glagWord = nil
        decoding = max(0, decoding - 1)
        defer { if decoding == 0 { flushQueuedKeys() } }
        let candidates = germanCaseByContext(found)
        guard let best = candidates.first else {
            glideMissed()
            return
        }
        completingPrefix = nil
        commitSwipe(best)
        // Show the candidates in the case the word went in, so the bar and the
        // text agree and a tap puts in exactly what it shows.
        let upper = lastSwipedWord.map { Script.toLatin($0) }?.first?.isUppercase == true
        var shown: [String] = []
        for c in candidates {
            let w = upper ? c.prefix(1).uppercased() + c.dropFirst() : c
            if !shown.contains(w) { shown.append(w) }
        }
        lastCandidates = shown
        showSuggestions(shown)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
}

/// The emoji key's face, drawn instead of the colour 😀 (owner 261123,
/// `Projects/INTERSLOVE/uklad/klawiatura_wyglad_261123_v02.md`): dark theme =
/// the outline alone, light theme = a grey disc with the outline and dark
/// features. Every measure is a fraction of `dc`, the diameter of the
/// circle's centre line, measured on the owner's drawing; Android draws the
/// same numbers. Colours are dynamic, so the theme comes down the view tree
/// from `overrideUserInterfaceStyle` and "always light/dark" is kept.
final class SmileyIcon: UIView {
    /// The icon's square, and the circle in it (open question: 20 or 22 pt).
    static let grid: CGFloat = 24
    static let dc: CGFloat = 20
    /// The smile's sweep, symmetric about the bottom: 160° (+10° … +170°),
    /// the medium one the owner picked 261123 over the 210° of his drawing.
    static let sweep: CGFloat = 160

    private static let disc = UIColor { t in
        t.userInterfaceStyle == .dark ? .clear
            : UIColor(red: 0xCF / 255, green: 0xD4 / 255, blue: 0xD8 / 255, alpha: 1)
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        isOpaque = false
        backgroundColor = .clear
        contentMode = .redraw
        isUserInteractionEnabled = false
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        setNeedsDisplay()
    }

    override func draw(_ rect: CGRect) {
        let d = Self.dc
        let c = CGPoint(x: bounds.midX, y: bounds.midY)
        let ink = UIColor.label.resolvedColor(with: traitCollection)
        let circle = UIBezierPath(ovalIn: CGRect(x: c.x - d / 2, y: c.y - d / 2, width: d, height: d))
        Self.disc.resolvedColor(with: traitCollection).setFill()
        circle.fill()
        ink.setStroke()
        circle.lineWidth = 0.0967 * d
        circle.stroke()
        ink.setFill()
        let r = 0.0643 * d
        for side: CGFloat in [-1, 1] {
            let e = CGPoint(x: c.x + side * 0.181 * d, y: c.y - 0.155 * d)
            UIBezierPath(ovalIn: CGRect(x: e.x - r, y: e.y - r, width: 2 * r, height: 2 * r)).fill()
        }
        // Stroked, never filled: a fill would close the chord into a crescent.
        let start = (90 - Self.sweep / 2) * .pi / 180
        let mouth = UIBezierPath(arcCenter: CGPoint(x: c.x, y: c.y + 0.076 * d),
                                 radius: 0.2488 * d, startAngle: start,
                                 endAngle: start + Self.sweep * .pi / 180, clockwise: true)
        mouth.lineWidth = 0.1043 * d
        mouth.lineCapStyle = .round
        mouth.stroke()
    }
}

/// The bar's scroll view. Its words are buttons, and a plain scroll view
/// never takes a touch back from a control: a drag that began on a word
/// did not scroll the bar.
final class BarScroll: UIScrollView {
    override func touchesShouldCancel(in view: UIView) -> Bool { true }
}
