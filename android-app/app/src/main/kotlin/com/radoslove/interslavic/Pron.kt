package com.radoslove.interslavic

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/*
 * Pronunciation for the app (iOS `Ipa.swift`, `Speak.swift`, 261203-261205):
 * IPA from the Polish Wiktionary, Thai in Latin letters with tones, the
 * system's voice of a language, and recordings of single IPA signs.
 * App only: the keyboard never reads these files.
 */

/** The app's context for reading assets outside an activity (set in SetupActivity). */
internal object AppCtx {
    lateinit var app: Context
    val ready get() = ::app.isInitialized
    /** The screen's language as iOS names it (`isv`, not the app's `ms`). */
    val ui: String get() = if (!ready) "en" else Ui.current(app).let { if (it == Ui.MS) Lang.ISV else it }
    /** The screen's language for a table keyed by language code (`sr-Cyrl` = `sr`). */
    val uiCode: String get() = ui.removeSuffix("-Cyrl")

    fun lines(name: String): List<String> = try {
        app.assets.open(name).bufferedReader().readLines()
    } catch (_: Throwable) { emptyList() }
}

/**
 * Pronunciation in the International Phonetic Alphabet - one notation for
 * every language, so it is learned once (owner 261203). `ipa_<lang>.tsv`
 * holds exact words only, a form never borrows its lemma's pronunciation, and
 * a word the source does not have stays without one - nothing is guessed.
 */
internal object Ipa {
    const val LABEL = "IPA"

    private val tables = HashMap<String, Map<String, String>>()

    @Synchronized
    private fun table(lang: String): Map<String, String> = tables.getOrPut(lang) {
        val m = HashMap<String, String>()
        for (line in AppCtx.lines("ipa_$lang.tsv")) {
            val t = line.indexOf('\t')
            if (t > 0) m[line.substring(0, t)] = line.substring(t + 1)
        }
        m
    }

    /** The pronunciation of [word] in [lang], or null. */
    fun of(lang: String, word: String): String? {
        val t = table(lang)
        if (lang == Lang.DE) return t[word] ?: t[word.replaceFirstChar { it.uppercaseChar() }] ?: t[word.lowercase()]
        return t[word.lowercase()]
    }

    private fun wordChar(c: Char) = c.isLetter() || Character.getType(c) == Character.NON_SPACING_MARK.toInt()

    /** [text] of [lang] word by word in IPA; a word without one stays as written. */
    fun convert(text: String, lang: String): String {
        val out = StringBuilder()
        val word = StringBuilder()
        fun flush() {
            if (word.isEmpty()) return
            out.append(of(lang, word.toString()) ?: word)
            word.clear()
        }
        for (c in text) if (wordChar(c)) word.append(c) else { flush(); out.append(c) }
        flush()
        return out.toString()
    }

    /** The signs to learn with example words: (sign, [(lang, word, ipa)]). */
    private val signs: List<Pair<String, List<Triple<String, String, String>>>> by lazy {
        AppCtx.lines("ipa_signs.tsv").mapNotNull { line ->
            val f = line.split('\t')
            if (f.size != 2 || f[0].isEmpty()) return@mapNotNull null
            val ex = f[1].split('|').mapNotNull { p ->
                val eq = p.indexOf('='); val colon = p.lastIndexOf(':')
                if (eq < 0 || colon < 0 || eq >= colon) null
                else Triple(p.substring(0, eq), p.substring(eq + 1, colon), p.substring(colon + 1))
            }
            if (ex.isEmpty()) null else f[0] to ex
        }
    }

    /** How a sign sounds in ordinary letters (Polish spelling, English spelling),
     *  approximate on purpose (iOS `Ipa.plain`, copied 1:1). */
    private val PLAIN: Map<String, Pair<String, String>> = mapOf(
        "ˈ" to ("á" to "á"), "ˌ" to ("à" to "à"), "ː" to ("aa" to "aa"),
        "ɛ" to ("e" to "e"), "ə" to ("e/y" to "uh"), "ɔ" to ("o" to "aw"), "ɪ" to ("y" to "i"), "ʊ" to ("u" to "u"),
        "ɨ" to ("y" to "ih"), "y" to ("ü" to "ü"), "ɐ" to ("a" to "a"), "æ" to ("a/e" to "a"), "ʌ" to ("a" to "u"),
        "ɑ" to ("a" to "ah"), "ɒ" to ("o" to "o"), "ø" to ("ö" to "ö"), "œ" to ("ö" to "ö"), "ʏ" to ("ü" to "ü"),
        "ɔ̃" to ("ą" to "on"), "ɛ̃" to ("ę" to "en"), "ɑ̃" to ("an" to "an"), "ã" to ("an" to "an"), "ĩ" to ("in" to "in"),
        "ɪ̯" to ("j" to "y"), "i̯" to ("j" to "y"), "ʊ̯" to ("ł" to "w"), "ɐ̯" to ("a" to "a"),
        "j" to ("j" to "y"), "ʲ" to ("-i-" to "-y-"), "ɡ" to ("g" to "g"), "ŋ" to ("ng" to "ng"), "ɲ" to ("ń" to "ny"),
        "n̩" to ("n" to "n"), "l̩" to ("l" to "l"), "ʔ" to ("’" to "’"),
        "ʃ" to ("sz" to "sh"), "ʒ" to ("ż" to "zh"), "ɕ" to ("ś" to "sh’"), "ç" to ("ch’" to "hy"), "x" to ("ch" to "kh"),
        "ɣ" to ("gh" to "gh"), "θ" to ("th" to "th"), "ð" to ("dh" to "dh"), "β" to ("b/w" to "b/v"), "ʋ" to ("w" to "v/w"),
        "t͡s" to ("c" to "ts"), "t͡ʃ" to ("cz" to "ch"), "t͡ɕ" to ("ć" to "ch’"), "d͡ʒ" to ("dż" to "j"), "c" to ("ki" to "ky"),
        "ʁ" to ("r" to "r"), "ʀ" to ("r" to "r"), "ɾ" to ("r" to "r"), "ɹ" to ("r" to "r"),
    )

    /** Polish spelling for a Polish screen, English otherwise (owner 261205:
     *  the screen decides, not the phone). */
    val polish get() = AppCtx.ui == Lang.PL
    fun plain(sign: String): String? = PLAIN[sign]?.let { if (polish) it.first else it.second }

    /** A sign with a recording is answered by its sound alone (owner 261205,
     *  twice: no words for a sign). */
    @Suppress("UNUSED_PARAMETER")
    private fun answer(sign: String, ex: List<Triple<String, String, String>>, sound: String) = sound

    /** Cards: the sign on the front, its sound written by [sound] as the answer. */
    fun cards(sound: (String) -> String): List<Pair<String, String>> =
        signs.map { (s, ex) -> s to answer(s, ex, sound(s)) }

    /** Today's answer of an IPA card taken earlier (its stored answer held words). */
    fun answer(sign: String, stored: String): String? {
        if ('[' !in stored) return null
        val s = signs.firstOrNull { it.first == sign } ?: return ""
        val first = stored.split(" · ").first()
        return answer(s.first, s.second, if (Alphabets.written(first)) first else "")
    }

    /** The first example of a sign the phone has a voice for: (language, word). */
    fun example(sign: String): Pair<String, String>? {
        val s = signs.firstOrNull { it.first == sign } ?: return null
        val prefer = listOf(AppCtx.uiCode, Lang.PL, Lang.EN, Lang.DE, Lang.FR, Lang.ES, Lang.IT).distinct()
        return s.second.filter { Speak.can(it.first) }
            .minByOrNull { prefer.indexOf(it.first).let { i -> if (i < 0) 99 else i } }
            ?.let { it.first to it.second }
    }
}

/** Thai words in Latin letters (`roman_th.tsv`, English Wiktionary): with
 *  tones and doubled long vowels (`sà-wàt-dii`), else the plain line. */
internal object ThaiRoman {
    const val LABEL = "àâá"

    private val table: Map<String, Pair<String, String>> by lazy {
        val m = HashMap<String, Pair<String, String>>()
        for (line in AppCtx.lines("roman_th.tsv")) {
            val f = line.split('\t')
            if (f.size == 3) m[f[0]] = f[1] to f[2]
        }
        m
    }

    fun of(word: String): String? {
        val r = table[word] ?: return null
        return r.first.ifEmpty { r.second.ifEmpty { null } }
    }

    fun isThai(c: Char) = c.code in 0x0E00..0x0E7F

    /** Thai [text] word by word in Latin letters; a word not found stays. */
    fun convert(text: String): String {
        val out = StringBuilder()
        val word = StringBuilder()
        fun flush() {
            if (word.isEmpty()) return
            out.append(of(word.toString()) ?: word)
            word.clear()
        }
        for (c in text) if (isThai(c)) word.append(c) else { flush(); out.append(c) }
        flush()
        return out.toString()
    }
}

/**
 * Hearing a word: the system's own voice of the language (TextToSpeech), and
 * recordings of single IPA signs from the assets. A language with no voice
 * has no button. Audio focus is taken for the sound and given back after it,
 * so music lowered for it comes back (iOS test review 261205).
 */
internal object Speak {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val voices = HashMap<String, Boolean>()
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null

    private val LOCALES = mapOf(
        "th" to "th-TH", "pl" to "pl-PL", "en" to "en-GB", "de" to "de-DE", "es" to "es-ES", "fr" to "fr-FR",
        "it" to "it-IT", "nl" to "nl-NL", "ro" to "ro-RO", "cs" to "cs-CZ", "sk" to "sk-SK", "hr" to "hr-HR",
        "ru" to "ru-RU", "uk" to "uk-UA", "bg" to "bg-BG", "nb" to "nb-NO", "sl" to "sl-SI", "da" to "da-DK", "sv" to "sv-SE",
    )

    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()

    /** Starts the engine once; [then] runs when the voices are known. */
    fun init(context: Context, then: () -> Unit = {}) {
        if (tts != null) { if (ready) then(); return }
        val app = context.applicationContext
        tts = TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.setAudioAttributes(attrs)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { rest() }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { rest() }
                })
            }
            then()
        }
    }

    fun can(lang: String): Boolean {
        if (!ready) return false
        voices[lang]?.let { return it }
        val loc = LOCALES[lang]?.let { Locale.forLanguageTag(it) } ?: return false.also { voices[lang] = false }
        val ok = try { (tts?.isLanguageAvailable(loc) ?: -1) >= TextToSpeech.LANG_AVAILABLE } catch (_: Throwable) { false }
        voices[lang] = ok
        return ok
    }

    private fun am(): AudioManager? = if (AppCtx.ready) AppCtx.app.getSystemService(AudioManager::class.java) else null

    private fun take() {
        if (focus != null) return
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs).build()
        focus = r
        am()?.requestAudioFocus(r)
    }

    /** Our sound is over: the focus goes back. */
    private fun rest() {
        if (tts?.isSpeaking == true || player?.isPlaying == true) return
        focus?.let { am()?.abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun hush() {
        player?.let { try { it.stop() } catch (_: Throwable) {}; it.release() }
        player = null
        // QUEUE_FLUSH in [say] interrupts; a stop() on every typed sign is
        // what silenced the iOS synthesizer for good, so it is not called here.
    }

    fun say(text: String, lang: String) {
        if (text.isEmpty() || !can(lang)) return
        val t = tts ?: return
        hush()
        take()
        t.language = Locale.forLanguageTag(LOCALES[lang]!!)
        t.setSpeechRate(0.85f)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "say")
    }

    // ---- recordings of single IPA signs (`ipa_sound_<code points>.m4a`) ----

    private val sounds: Set<String> by lazy {
        try { AppCtx.app.assets.list("")?.filter { it.startsWith("ipa_sound_") }?.toSet() ?: emptySet() }
        catch (_: Throwable) { emptySet() }
    }

    private fun file(sign: String) =
        "ipa_sound_" + sign.codePoints().toArray().joinToString("-") { "%04x".format(it) } + ".m4a"

    fun hasSound(sign: String) = sign.isNotEmpty() && file(sign) in sounds

    /** The sound itself, not a word it is in (owner 261205). */
    fun sound(sign: String) {
        if (!hasSound(sign)) return
        hush()
        try { tts?.stop() } catch (_: Throwable) {}
        take()
        try {
            val fd = AppCtx.app.assets.openFd(file(sign))
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
                fd.close()
                setOnCompletionListener { rest() }
                prepare()
                start()
            }
        } catch (_: Throwable) { rest() }
    }
}
