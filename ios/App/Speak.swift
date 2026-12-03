import AVFoundation

/// Hearing a word: the system's own voice of the language, offline, nothing
/// sent anywhere. A language the phone has no voice for has no button.
enum Speak {
    private static let synth = AVSpeechSynthesizer()
    private static let locales: [String: String] = [
        "th": "th-TH", "pl": "pl-PL", "en": "en-GB", "de": "de-DE", "es": "es-ES", "fr": "fr-FR",
        "it": "it-IT", "nl": "nl-NL", "ro": "ro-RO", "cs": "cs-CZ", "sk": "sk-SK", "hr": "hr-HR",
        "ru": "ru-RU", "uk": "uk-UA", "bg": "bg-BG", "nb": "nb-NO", "sl": "sl-SI",
    ]
    private static var voices: [String: AVSpeechSynthesisVoice?] = [:]

    private static func voice(_ lang: String) -> AVSpeechSynthesisVoice? {
        if let v = voices[lang] { return v }
        let v = locales[lang].flatMap { AVSpeechSynthesisVoice(language: $0) }
        voices[lang] = v
        return v
    }

    static func can(_ lang: String) -> Bool { voice(lang) != nil }

    static func say(_ text: String, _ lang: String) {
        guard let v = voice(lang), !text.isEmpty else { return }
        // Heard with the silent switch on too: the tap asked for sound.
        try? AVAudioSession.sharedInstance().setCategory(.playback, options: [.duckOthers])
        try? AVAudioSession.sharedInstance().setActive(true)
        synth.stopSpeaking(at: .immediate)
        let u = AVSpeechUtterance(string: text)
        u.voice = v
        u.rate = AVSpeechUtteranceDefaultSpeechRate * 0.85
        synth.speak(u)
    }
}
