import AVFoundation

/// Hearing a word: the system's own voice of the language, offline, nothing
/// sent anywhere. A language the phone has no voice for has no button.
enum Speak {
    /// Replaced after every interruption: a synthesizer stopped in the middle
    /// of a word, many times in a row (a sound per typed sign), can go silent
    /// for good.
    private static var synth = fresh()

    /// Tells the system when our sound is over, so music lowered for it
    /// comes back (test review 261205: it stayed low for good).
    private final class Done: NSObject, AVSpeechSynthesizerDelegate, AVAudioPlayerDelegate {
        func speechSynthesizer(_ s: AVSpeechSynthesizer, didFinish u: AVSpeechUtterance) { Speak.rest() }
        func audioPlayerDidFinishPlaying(_ p: AVAudioPlayer, successfully ok: Bool) { Speak.rest() }
    }
    private static let done = Done()

    private static func fresh() -> AVSpeechSynthesizer {
        let s = AVSpeechSynthesizer()
        s.delegate = done
        return s
    }

    fileprivate static func rest() {
        guard !synth.isSpeaking, player?.isPlaying != true else { return }
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private static func hush() {
        player?.stop()
        if synth.isSpeaking { synth.stopSpeaking(at: .immediate); synth = fresh() }
    }
    private static let locales: [String: String] = [
        "th": "th-TH", "pl": "pl-PL", "en": "en-GB", "de": "de-DE", "es": "es-ES", "fr": "fr-FR",
        "it": "it-IT", "nl": "nl-NL", "ro": "ro-RO", "cs": "cs-CZ", "sk": "sk-SK", "hr": "hr-HR",
        "ru": "ru-RU", "uk": "uk-UA", "bg": "bg-BG", "nb": "nb-NO", "sl": "sl-SI",
        "da": "da-DK", "sv": "sv-SE",
    ]
    private static var voices: [String: AVSpeechSynthesisVoice?] = [:]

    private static func voice(_ lang: String) -> AVSpeechSynthesisVoice? {
        if let v = voices[lang] { return v }
        let v = locales[lang].flatMap { AVSpeechSynthesisVoice(language: $0) }
        voices[lang] = v
        return v
    }

    private static var player: AVAudioPlayer?

    /// A recording of one IPA sign alone (`ipa_sound_<code points>.m4a`,
    /// Wikimedia Commons, credits in `dictionary/ipa_sounds_credits.tsv`).
    private static func soundUrl(_ sign: String) -> URL? {
        let code = sign.unicodeScalars.map { String(format: "%04x", $0.value) }.joined(separator: "-")
        return Bundle.main.url(forResource: "ipa_sound_" + code, withExtension: "m4a")
    }

    static func hasSound(_ sign: String) -> Bool { soundUrl(sign) != nil }

    /// The sound itself, not a word it is in (owner 261205).
    static func sound(_ sign: String) {
        guard let u = soundUrl(sign) else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        hush()
        player = try? AVAudioPlayer(contentsOf: u)
        player?.delegate = done
        player?.play()
    }

    static func can(_ lang: String) -> Bool { voice(lang) != nil }

    static func say(_ text: String, _ lang: String) {
        guard let v = voice(lang), !text.isEmpty else { return }
        // Heard with the silent switch on too: the tap asked for sound.
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        hush()
        let u = AVSpeechUtterance(string: text)
        u.voice = v
        u.rate = AVSpeechUtteranceDefaultSpeechRate * 0.85
        synth.speak(u)
    }
}
