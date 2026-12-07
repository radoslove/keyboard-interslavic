import UIKit

/// What kind of field the keyboard is typing into (Android `Field`, 3.12.85),
/// read from the text document proxy whenever the keyboard appears or the
/// text changes:
///
///  - a password: no suggestions, no glide, nothing learned or logged (iOS
///    usually shows its own keyboard there; this is for the fields where it
///    does not);
///  - numbers, phone: the keyboard opens on the `123` page;
///  - e-mail and web address: no capital at the start, nothing learned.
///
/// iOS has no "incognito" flag for a keyboard to read, so that case of the
/// Android table has no twin here.
enum Field {
    enum Kind { case text, password, number, phone, email, url }

    private(set) static var kind = Kind.text
    /// A password: what is typed IS the secret.
    private(set) static var secret = false
    /// The field asked for no capitals (`autocapitalizationType = .none`).
    private(set) static var plainCase = false
    /// The field asked for no suggestions (`autocorrectionType = .no`, a
    /// typing drill): the bar shows no words and no `＋` (Android
    /// `Field.noSuggest`). Text fields only, as on Android.
    private(set) static var noSuggest = false
    /// Which document the traits were read for; a new one is a new field.
    private(set) static var document: UUID?

    /// Nothing typed here may be learned, counted, collected or logged.
    /// Addresses too: an e-mail is remembered by `Emails` only.
    static var isPrivate: Bool { secret || kind == .email || kind == .url }
    /// The field wants digits first.
    static var digits: Bool { kind == .number || kind == .phone }
    /// No capital at the start of a sentence.
    static var noCaps: Bool { secret || plainCase || kind == .email || kind == .url }

    /// Reads the field's traits. True when the field is another one than at
    /// the last read (another document, or another kind of field).
    @discardableResult
    static func read(_ proxy: UITextDocumentProxy) -> Bool {
        let was = (kind, secret, document)
        secret = proxy.isSecureTextEntry == true
        plainCase = proxy.autocapitalizationType == UITextAutocapitalizationType.none
        switch proxy.keyboardType ?? .default {
        case .numberPad, .decimalPad, .numbersAndPunctuation, .asciiCapableNumberPad:
            kind = .number
        case .phonePad:
            kind = .phone
        case .emailAddress:
            kind = .email
        case .URL:
            kind = .url
        default:
            kind = secret ? .password : .text
        }
        noSuggest = kind == .text && proxy.autocorrectionType == UITextAutocorrectionType.no
        // Read through key-value coding: some hosts hand back no identifier,
        // and the non-optional Swift property traps on that nil.
        document = (proxy as? NSObject)?.value(forKey: "documentIdentifier") as? UUID
        return was.0 != kind || was.1 != secret || was.2 != document
    }
}

/// E-mail addresses typed into e-mail fields, offered on the bar the next
/// time (Android `Emails`, owner 261201).
///
/// Off until the user switches it on in the keyboard's ⚙ panel (`@`), where
/// the kept addresses are listed and can be removed one by one; switching it
/// off forgets them all.
///
/// Kept on the phone only, in a store of their own inside the extension:
/// never in the wordlist, the collector, the gesture log or an export, and
/// not in the group the app reads. Newest first, at most `max`.
enum Emails {
    private static let store = UserDefaults(suiteName: "isv_emails") ?? .standard
    private static let key = "list"
    private static let max = 30

    /// The switch: nothing is remembered or offered while it is off (the
    /// default). Switching it off forgets every address.
    static var on: Bool {
        get { store.bool(forKey: "on") }
        set {
            store.set(newValue, forKey: "on")
            if !newValue { store.removeObject(forKey: key); draft = "" }
        }
    }

    /// One address is taken off the list.
    static func forget(_ address: String) {
        store.set(list.filter { $0 != address }, forKey: key)
    }

    /// What the current e-mail field holds, saved when the field is left.
    static var draft = ""

    static var list: [String] { on ? store.stringArray(forKey: key) ?? [] : [] }

    /// `name@host.tld`, nothing else: no spaces, one `@`, a dot after it.
    static func isAddress(_ s: String) -> Bool {
        let parts = s.split(separator: "@", omittingEmptySubsequences: false)
        guard parts.count == 2, !parts[0].isEmpty, !s.contains(where: \.isWhitespace),
              let dot = parts[1].lastIndex(of: "."), dot != parts[1].startIndex else { return false }
        return parts[1][parts[1].index(after: dot)...].count >= 2
    }

    static func remember(_ address: String) {
        let a = address.trimmingCharacters(in: .whitespacesAndNewlines)
        guard on, isAddress(a) else { return }
        let rest = list.filter { $0.caseInsensitiveCompare(a) != .orderedSame }
        store.set(Array(([a] + rest).prefix(max)), forKey: key)
    }

    /// The field is being left: keep what it held, if it is an address.
    static func flush() {
        let d = draft
        draft = ""
        if !d.isEmpty { remember(d) }
    }

    /// Addresses starting with `typed` (all of them for an empty field).
    static func matching(_ typed: String) -> [String] {
        let t = typed.lowercased()
        return list.filter { $0.lowercased().hasPrefix(t) && $0.lowercased() != t }
    }

    /// The address being typed: everything back to a space, comma or semicolon.
    static func typed(in before: String) -> String {
        String(before.reversed().prefix { !$0.isWhitespace && $0 != "," && $0 != ";" }.reversed())
    }
}
