package com.radoslove.interslavic

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * The prediction model (android_PLAN.md M2). Loads `assets/main_<lang>.combined`
 * — the same wordlist that feeds HeliBoard's swipe dictionary, 248 840 forms in
 * the format `word=X,f=N` — into memory and answers prefix queries ranked by
 * frequency.
 *
 * Android has no keyboard memory cap the way an iOS extension does, so this
 * loads the whole list on purpose: M2 is where we learn how large a model is
 * actually *useful* before iOS forces a budget on us. Loading happens once, on
 * a background thread; until it finishes, [suggest] simply returns nothing.
 *
 * The list is standard orthography only (č š ž ě), matching every other surface.
 */
object Dictionary {

    /** [v]: whether the word is swearing, worked out the first time the word
     *  is about to be shown (0 not yet, 1 clean, 2 swearing). Checking all
     *  548 000 Polish forms against the swearing patterns at load took most of
     *  the 7-9 s before the first glide could be read (measured 261210 on the
     *  a26 and the Tab A9); only the words that reach the bar or the decoder's
     *  shortlist are ever checked now. Words the user added start as clean. */
    private class Entry(val word: String, val freq: Int, @JvmField var v: Byte = 0)

    /** Swearing patterns per language, kept for [hidden]. */
    private val vulgarRes = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private val NO_SWEARING = Regex("(?!)")

    /** True when [e] is swearing and swearing is switched off. */
    private fun hidden(e: Entry): Boolean {
        if (vulgarOn) return false
        if (e.v == 0.toByte()) {
            val re = vulgarRes[current] ?: NO_SWEARING
            e.v = if (re.containsMatchIn(e.word.lowercase())) 2 else 1
        }
        return e.v == 2.toByte()
    }

    /** Swearing offered and glided (see [Vulgar]); off by default. */
    @Volatile var vulgarOn = false

    /** Asset per language; see [Lang]. */
    private fun asset(lang: String) = "main_$lang.combined"

    /** Every language loaded so far. A language is read the first time it is
     *  used and then kept, so 🌐 switches back without a second load. */
    private val loaded = HashMap<String, Array<Entry>>()
    private val loading = HashSet<String>()

    @Volatile private var current = Lang.MAIN
    @Volatile private var ready = false
    private val readyLock = Object()

    /**
     * Wait (decoder thread only, never the UI) until the current language has
     * loaded, at most [ms]. A glide made right after the keyboard process
     * started, or right after switching to a language not used yet, used to
     * decode against an EMPTY list and come back `missed` in 2 ms (261206:
     * Polish after Thai, two `praca` glides lost, the third caught once the
     * list was in).
     */
    fun awaitReady(ms: Long): Boolean {
        val until = System.currentTimeMillis() + ms
        synchronized(readyLock) {
            while (!ready) {
                val left = until - System.currentTimeMillis()
                if (left <= 0) return false
                readyLock.wait(left)
            }
        }
        return true
    }
    @Volatile private var entries: Array<Entry> = emptyArray()
    /** Words tapped on the strip, at their raised frequency ([Picked]). */
    @Volatile var raised: Map<String, Int> = emptyMap()

    /** Idempotent; makes the keyboard's current language the active list and
     *  kicks off its background load the first time. */
    fun ensureLoaded(context: Context) {
        vulgarOn = Vulgar.on(context)
        use(context, Lang.current(context))
    }

    /** Switch the active list to [lang]; until it has loaded, [suggest] is empty. */
    @Synchronized
    fun use(context: Context, lang: String) {
        current = lang
        val have = loaded[lang]
        if (have != null) { entries = have; ready = true; raised = Picked.freqs(context, lang); return }
        ready = false
        raised = emptyMap()
        entries = emptyArray()
        if (!loading.add(lang)) return
        val app = context.applicationContext
        Thread({ load(app, lang) }, "dict-load-$lang").apply { isDaemon = true; start() }
    }

    private fun load(context: Context, lang: String) {
        var arr: Array<Entry>? = null
        // Phase timings in the log (tag `dict-load`), measured 261210 after the
        // owner's "first glide takes ages" on the a26 and the Tab A9.
        val t0 = android.os.SystemClock.elapsedRealtime()
        var tRead = 0L; var tSort = 0L; var tUser = 0L
        try {
            val vulgar = Vulgar.regex(context, lang)
            vulgarRes[lang] = vulgar ?: NO_SWEARING
            // The word list sorted by word, from the binary copy written after
            // the first read (one per install), else parsed from the asset.
            val cache = cacheFile(context, lang)
            var base = cache?.let { readCache(it) }
            val fromCache = base != null
            if (base == null) {
                val list = ArrayList<Entry>(if (lang == Lang.PL) 560_000 else 250_000)
                context.assets.open(asset(lang)).use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 1 shl 16).use { br ->
                        var line = br.readLine()
                        while (line != null) {
                            val s = line.trim()
                            if (s.startsWith("word=")) {
                                val fi = s.indexOf(",f=")
                                if (fi > 5) {
                                    val w = s.substring(5, fi)
                                    val f = s.substring(fi + 3).toIntOrNull() ?: 0
                                    if (w.isNotEmpty()) list.add(Entry(w, f))
                                }
                            }
                            line = br.readLine()
                        }
                    }
                }
                tRead = android.os.SystemClock.elapsedRealtime()
                list.sortBy { it.word }
                base = list.toTypedArray()
                if (cache != null) writeCache(cache, base)
            } else tRead = android.os.SystemClock.elapsedRealtime()
            tSort = android.os.SystemClock.elapsedRealtime()
            // The user's own words: a handful, merged in without sorting the
            // whole list again (it is already in order).
            val extra = UserWords.all(context, lang).filter { w ->
                w.isNotEmpty() && lowerBound(base, w).let { i -> i >= base.size || base[i].word != w }
            }.distinct().sorted()
            arr = if (extra.isEmpty()) base else mergeSorted(base, extra)
            tUser = android.os.SystemClock.elapsedRealtime()
            val tEnd = tUser
            android.util.Log.i("dict-load", "$lang ${arr.size} words (${if (fromCache) "cache" else "asset"}): " +
                "read ${tRead - t0} ms, sort ${tSort - tRead} ms, user words ${tUser - tSort} ms, " +
                "total ${tEnd - t0} ms to ready")
        } catch (_: Throwable) {
            // A missing/broken asset just means no predictions — never crash typing.
        }
        synchronized(this) {
            loading.remove(lang)
            if (arr != null) {
                loaded[lang] = arr
                if (current == lang) { entries = arr; ready = true }
            }
        }
        synchronized(readyLock) { readyLock.notifyAll() }
        if (arr != null && current == lang) raised = Picked.freqs(context, lang)
        // The index after the list is out: until it is built a glide walks
        // the list (scanCandidates, same words), instead of waiting for it.
        if (arr != null) {
            val t1 = android.os.SystemClock.elapsedRealtime()
            if (indexing.add(arr)) try { startIndexFor(arr) } finally { indexing.remove(arr) }
            android.util.Log.i("dict-load", "$lang start index ${android.os.SystemClock.elapsedRealtime() - t1} ms (after ready)")
        }
    }

    /**
     * Up to [n] words that start with [prefix] (lowercased by the caller),
     * highest frequency first. Empty while the model is still loading.
     *
     * DIACRITICS DO NOT HAVE TO BE TYPED (users are not always sure which
     * letter is right): `verojetno` finds `věrojetno`, because every
     * letter is compared through [foldBase] - the same fold the glide decoder
     * uses, so the two can never disagree about which letters share a key. It
     * matters more than it sounds: 45 % of the Interslavic forms and 61 % of the
     * Polish ones carry a mark, and `ě` sorts after every ASCII letter, so a
     * literal search for `ve` did not even reach `věrojetno` - it broke out at
     * the first word that was not `ve…` and showed nothing.
     *
     * A WORD IS OFFERED FROM THE FIRST LETTER. The old scan stopped after 6 000
     * entries, which on a one-letter prefix is a slice of the ALPHABET, not of
     * the likely words: `p` in the Polish list opens 90 663 forms, so everything
     * from about `pod…` on was invisible until enough letters had been typed to
     * narrow the range by hand. The budget is now larger than the largest range
     * any single letter opens (measured: isv `p` 39 260, pl `p` 90 663), so the
     * ranking really sees every candidate and the ordering - frequency, then the
     * user's own usage through [boost] - decides what shows.
     */
    /**
     * [habit] false (the strip while typing, owner 261221 variant B): the
     * list's own frequency first, then the shorter word, and [boost] only
     * settles a tie - the caller keeps it below 64. `doszło` (153) stays ahead
     * of `doszlifować` (76) at `dosz` even after the longer word was used, and
     * the longer one leads by itself at `doszlif`. With [habit] true the
     * words tapped on the strip ([Picked]) and [boost] lift words as before.
     */
    fun suggest(prefix: String, n: Int, habit: Boolean = true, boost: (String) -> Int = { 0 }): List<String> {
        if (!ready || prefix.isEmpty()) return emptyList()
        val arr = entries
        val topWords = arrayOfNulls<String>(n)
        val topScore = IntArray(n) { Int.MIN_VALUE }
        var budget = SCAN_BUDGET
        // German (2026-11-14): typed `fur` also offers `für`, typed `fuer` too -
        // the tap-typing twin of the glide routes over `a o u` and `ue oe ae`. A
        // word that matches only that way is ranked [UMLAUT_SUGGEST_PENALTY]
        // lower, so the words spelled exactly as typed come first.
        val german = current == Lang.DE
        val typedForms = if (german && hasUeSpelling(prefix)) listOf(prefix, ueToUmlaut(prefix)) else listOf(prefix)
        for ((form, typed) in typedForms.withIndex())
        for (start in searchPrefixes(typed)) {
            var i = lowerBound(arr, start)
            while (i < arr.size && budget > 0) {
                val e = arr[i]
                if (!e.word.startsWith(start)) break
                i++
                budget--
                if (hidden(e)) continue
                val exact = form == 0 && foldedStartsWith(e.word, typed)
                if (!exact && !(german && umlautBlindStartsWith(e.word, typed))) continue
                if (!exact && topWords.contains(e.word)) continue
                // Rank by a composite: frequency dominates, but a whole inflected
                // paradigm shares ONE frequency (the lemma's), so ties are common -
                // and breaking them alphabetically buried the everyday form (možemo)
                // under an aorist (možehmo). Prefer the SHORTER form on a tie; the
                // common present-tense forms are shorter than the aorist/imperfect
                // ones. (64 > any word length, so frequency still wins outright.)
                // + adaptive usage: words the user actually uses climb the ranking.
                val f = if (!habit || raised.isEmpty()) e.freq else raised[e.word] ?: e.freq
                // Without habit: frequency, then length, then the capped boost
                // (each step 64 times the next one, so none can jump a step).
                var score = if (habit) f * 64 - e.word.length + boost(e.word)
                    else (f * 64 - e.word.length) * 64 + boost(e.word).coerceIn(0, 63)
                val scale = if (habit) 1 else 64
                if (score > topScore[n - 1] && isArchaicPast(e.word)) score -= ARCHAIC_PENALTY * scale
                if (!exact) score -= UMLAUT_SUGGEST_PENALTY * scale
                if (score > topScore[n - 1]) {
                    var j = n - 1
                    while (j > 0 && topScore[j - 1] < score) {
                        topScore[j] = topScore[j - 1]
                        topWords[j] = topWords[j - 1]
                        j--
                    }
                    topScore[j] = score
                    topWords[j] = e.word
                }
            }
        }
        val out = ArrayList<String>(n)
        for (w in topWords) if (w != null) out.add(w)
        return out
    }

    /** An aorist/imperfect form is ranked as if it were 30 frequency points
     *  rarer than it is - enough to sink behind its own everyday siblings
     *  (which share the lemma's frequency), far from enough to hide it when
     *  nothing else matches the letters. */
    private const val ARCHAIC_PENALTY = 30 * 64

    /** Larger than the biggest range one letter opens in any of the six lists
     *  (pl `p` = 90 663), so a short prefix is never cut off alphabetically. */
    private const val SCAN_BUDGET = 250_000

    /** A German word matched only through an umlaut (`fur` -> `für`) ranks as if
     *  it were 30 frequency points rarer - behind the words typed exactly, like
     *  the a-o-u glide route (2026-11-14). */
    private const val UMLAUT_SUGGEST_PENALTY = 30 * 64

    /** [foldedStartsWith] with `ä ö ü` read as `a o u` (German). */
    private fun umlautBlindStartsWith(word: String, typed: String): Boolean {
        if (word.length < typed.length) return false
        for (k in typed.indices)
            if (plainUmlaut(foldBase(word[k])) != plainUmlaut(foldBase(typed[k]))) return false
        return true
    }

    private fun hasUeSpelling(t: String): Boolean =
        t.contains("ue") || t.contains("oe") || t.contains("ae")

    /** `fuer` -> `für`: the typewriter spelling read back as the letter. */
    private fun ueToUmlaut(t: String): String =
        t.replace("ue", "ü").replace("oe", "ö").replace("ae", "ä")

    /** Does [word] begin with [typed], reading both through [foldBase]? */
    private fun foldedStartsWith(word: String, typed: String): Boolean {
        if (word.length < typed.length) return false
        for (k in typed.indices) if (foldBase(word[k]) != foldBase(typed[k])) return false
        return true
    }

    /** Every letter that shares a key with [c], [c] itself first. Built FROM
     *  [foldBase], so adding a letter to the glide fold adds it to search too. */
    private val sameKey: Map<Char, String> by lazy {
        val byBase = HashMap<Char, StringBuilder>()
        for (c in "abcdefghijklmnopqrstuvwxyzæøčćšśžżźěęéèêąàáłńňóòôíýúůřťďäöëŵḃḅüïìŝǫĝľŭß") {
            byBase.getOrPut(foldBase(c)) { StringBuilder() }.append(c)
        }
        val out = HashMap<Char, String>()
        for ((_, b) in byBase) for (c in b) out[c] = b.toString()
        out
    }

    /** Literal prefixes to binary-search for, covering the spellings [prefix]
     *  could have. Only the first letters are expanded - enough to narrow the
     *  range; the rest of the word is filtered by [foldedStartsWith]. The cap
     *  keeps a word of nothing but vowels from exploding into hundreds of
     *  searches (`ee` alone would be 36). */
    private fun searchPrefixes(prefix: String): List<String> {
        var out = listOf("")
        for (k in 0 until minOf(prefix.length, 3)) {
            val cls0 = sameKey[prefix[k]] ?: prefix[k].toString()
            // German nouns start with a capital in the list, and the typed
            // prefix arrives lowercased: search both cases of the first letter.
            val cls1 = if (current in BASE_ROUTE) cls0 + umlautPartners(cls0) else cls0
            val cls = if (k == 0 && current in Lang.CASED)
                cls1 + String(CharArray(cls1.length) { cls1[it].uppercaseChar() }) else cls1
            if (out.size * cls.length > 24) break
            val next = ArrayList<String>(out.size * cls.length)
            for (p in out) for (c in cls) next.add(p + c)
            out = next
        }
        return if (out.size == 1 && out[0].isEmpty()) listOf(prefix.take(1)) else out
    }

    /**
     * The most frequent REAL word that is a proper beginning of [word], at
     * least [min] letters long, or null. Used after a glide: the path that
     * draws `myslimo` draws `myslim` on the way, so the shorter form must be
     * offerable even when the decoder preferred the longer one. Costs one
     * binary search per length, nothing measurable.
     */
    fun bestPrefix(word: String, min: Int = 3): String? {
        if (!ready || word.length <= min) return null
        val arr = entries
        var best: String? = null
        var bestFreq = -1
        for (k in min until word.length) {
            val p = word.substring(0, k)
            val i = lowerBound(arr, p)
            if (i < arr.size && arr[i].word == p && arr[i].freq > bestFreq) {
                bestFreq = arr[i].freq
                best = p
            }
        }
        return best
    }

    /**
     * Endings of the AORIST and IMPERFECT - the two past tenses nobody writes
     * in everyday Interslavic. Kept typeable, pushed down the queue.
     */
    private val PAST_ENDS = arrayOf(
        "hmo", "hu", "ste", "sta", "hte", "še", "šę", "h",
        "ahmo", "ahu", "aste", "aše", "ah",
        "ěhmo", "ěhu", "ěste", "ěše", "ěh",
        "jahmo", "jahu", "jaste", "jaše", "jah",
    )

    /**
     * Is [word] an aorist or imperfect form? Decided by the ending PLUS the
     * infinitive it would come from actually existing in this list, because
     * the ending alone lies: `vyše`, `uspěh`, `duh`, `naših`, `jeste` and
     * `bogah` all end like a past tense and are ordinary words (measured on
     * the list, 2026-11-08 - 2 150 of the 19 497 pattern matches are six
     * letters or shorter and that is where the collisions sit).
     *
     * This is why the forms are RANKED DOWN and not deleted: a homograph that
     * is also someone's aorist still has to be typeable, and the penalty only
     * reorders it against its own siblings - with nothing else competing for
     * the same letters it still comes first.
     *
     * Called only for a word that is about to enter the top of a ranking, so
     * the handful of binary searches costs nothing.
     */
    fun isArchaicPast(word: String): Boolean {
        // EIGHT letters, measured: every collision found on the list is seven
        // or shorter (`vyše` `uspěh` `duh` `naših` `jeste` `bogah` `směhu`
        // `strahu` `glavah`), because nouns are short and a past tense of a
        // real verb is long. The threshold keeps 14 569 of the 19 354 pattern
        // matches - including `myslihmo`, the one that started this - and
        // leaves the short aorists (`myslih`, `mysliše`) ranked as before,
        // which is the price of not touching a single everyday word.
        if (!ready || word.length < 8) return false
        for (e in PAST_ENDS) {
            if (!word.endsWith(e)) continue
            val stem = word.substring(0, word.length - e.length)
            if (stem.length < 2) continue
            if (hasWord(stem + "ti") || hasWord(stem + "ći")) return true
        }
        return false
    }

    /** [longer] is [base] plus an aorist/imperfect ending (`ide` + `h`, `hu`,
     *  `hmo`, `še`, `ste`). The 8-letter floor of [isArchaicPast] is not needed
     *  here: that the two are one verb is already given by the prefix. Used by
     *  the strip after a glide, which must not offer `ideh` `idehu` as the
     *  "longer forms" of `ide`. */
    fun addsPastEnding(base: String, longer: String): Boolean {
        if (longer.length <= base.length || !longer.startsWith(base)) return false
        val add = longer.substring(base.length)
        return PAST_ENDS.any { it == add }
    }

    /** Exact lookup, for [isArchaicPast]. */
    private fun hasWord(w: String): Boolean {
        val arr = entries
        val i = lowerBound(arr, w)
        return i < arr.size && arr[i].word == w
    }

    /** Whether the background load has finished. */
    fun isReady(): Boolean = ready

    // ---- Swipe decoding (M4) --------------------------------------------

    /** Fold a held letter to the key it lives on: č->c ž->z ě->e, and the
     *  Polish ą ć ę ł ń ó ś ź ż likewise - a glide over `żółw` crosses z o l w.
     *  Public because KeyboardView needs the same answer to measure the touch
     *  lift ([Lift]): which KEY the first and last letter of a glided word sat on. */
    fun foldBase(c0: Char): Char {
    // German keeps its nouns capitalised in the wordlist (`Haus`), and a key
    // has no case: read the letter case-blind, German only, so nothing
    // changes for the languages that were here before (2026-11-14).
    val c = if (current in Lang.CASED) c0.lowercaseChar() else c0
    // ЙЦУКЕН (261201): a letter with a key of its own there stays itself, and
    // a few held letters sit on another key than in the phonetic grid.
    foldOverride[c]?.let { return it }
    if (c in ownKeys) return c
    // Thai: a sign of the shift layer is drawn across the key it sits on.
    if (current == Lang.TH) return Layout.thaiFold[c] ?: c
    return when (c) {
        'č', 'ć' -> 'c'; 'š', 'ś' -> 's'; 'ž', 'ż', 'ź' -> 'z'; 'ě', 'ę', 'é', 'è', 'ê' -> 'e'
        'ą', 'à', 'á' -> 'a'; 'ł', 'ľ', 'ĺ' -> 'l'; 'ń', 'ň' -> 'n'; 'ó', 'ò', 'ô' -> 'o'
        // Czech: the length marks and háčeks sit on their base key, like every other
        // held letter. Missing even one of these kills the glide for every word
        // that contains it - the decoder would look for a key that is not there.
        'í' -> 'i'; 'ý' -> 'y'; 'ú', 'ů' -> 'u'; 'ř', 'ŕ' -> 'r'; 'ť' -> 't'; 'ď' -> 'd'
        // Croatian, Serbian: `đ` is not `d` plus a mark to Unicode, like `ł`.
        'đ' -> 'd'
        // Macedonian's internal Latin (tools/build_mk_wordlist.py): the letters
        // that have no Latin base fold onto the key they are drawn on - the
        // digraph keys `q w x` and the holds on `g k z`.
        'ǉ' -> 'q'; 'ǌ' -> 'w'; 'ǆ' -> 'x'; 'ǵ' -> 'g'; 'ḱ' -> 'k'; 'ẑ' -> 'z'
        // Russian's internal Latin (tools/build_cyrillic_wordlist.py): ё on e,
        // щ on w, ь ъ on b, ю on u (э `ê` and ж `ž` are folded above).
        'ë' -> 'e'; 'ŵ' -> 'w'; 'ḃ', 'ḅ' -> 'b'
        // German `ü` is a key of its own; Russian's internal `ü` (ю) is held on u.
        'ü' -> if (current == Lang.DE) 'ü' else 'u'
        // German `ß`, held on s.
        'ß' -> 's'
        // Ukrainian ї `ï` on i, Bulgarian щ `ŝ` on s and ѝ `ì` on i, Proto-Slavic
        // `ǫ` on o (tools/swipe_eval.py folds the same; without `ǫ` Proto-Slavic
        // measured 65.8 % instead of 71.5 %). `ĝ` for a Ukrainian ґ variant.
        'ï', 'ì' -> 'i'; 'ŝ' -> 's'; 'ǫ' -> 'o'; 'ĝ' -> 'g'
        // Belarusian ў `ŭ`, held on u.
        'ŭ' -> 'u'
        // Italian `ù` (and the rare `î` `û`), held on u and i.
        'ù', 'û' -> 'u'; 'î' -> 'i'
        // French: ç on c, â on a, ÿ on y, the ligatures œ on o and æ on a
        // (Norwegian `æ` is a key of its own and stays).
        'ç' -> 'c'; 'â' -> 'a'; 'ÿ' -> 'y'; 'œ' -> 'o'
        // Romanian: ă on a, ș ț on s t (and the old cedilla ş ţ with them).
        'ă' -> 'a'; 'ș', 'ş' -> 's'; 'ț', 'ţ' -> 't'
        // Danish keeps æ ø as keys like Norwegian; Swedish holds them on ä ö.
        'æ' -> if (current == Lang.NB || current == Lang.ISC || current == Lang.DA) 'æ'
            else if (current == Lang.SV) 'ä' else 'a'
        'ø' -> if (current == Lang.SV) 'ö' else c
        // Norwegian: ä and ö are held on æ and ø, which are keys of their own.
        // Everywhere else (Slovak `ä`) they sit on a and o - folding Slovak `ä`
        // onto a key the keyboard does not have took every such word out of the
        // glide.
        // German: `ä` and `ö` are keys of their own.
        // Swedish: `ä` and `ö` are keys of their own as well.
        'ä' -> if (current == Lang.NB || current == Lang.ISC || current == Lang.DA) 'æ'
            else if (current == Lang.DE || current == Lang.SV) 'ä' else 'a'
        'ö' -> if (current == Lang.NB || current == Lang.ISC || current == Lang.DA) 'ø'
            else if (current == Lang.DE || current == Lang.SV) 'ö' else 'o'
        else -> c
    }
    }

    /** In Cyrillic and Glagolitic the `q` and `w` keys carry the `lj` and `nj`
     *  digraphs (`Layout.keyText`: `љ`/`њ`, `ⰾⱐ`/`ⱀⱐ`), so a
     *  glide over one of them stands for the PAIR `lj` / `nj`, and a word that
     *  contains the pair is glided over ONE key, not two. Set from the current
     *  script before decoding; the wordlist itself stays Latin. */
    @Volatile
    var digraphKeys: Boolean = false

    /** Interslavic Glagolitic 261124 (iOS `SwipeDecoder.jaKey`): button q writes
     *  ja (Ⱑ), so `j a` may also be one touch on it - filed under the key `x`,
     *  which Interslavic does not use (KeyboardView puts button q's centre there). */
    @Volatile
    var jaKey: Boolean = false

    /** The key a digraph at [i] folds to, or null if there is no digraph there. */
    private fun pairKey(w: String, i: Int): Char? {
        if (!digraphKeys || i + 1 >= w.length) return null
        val first = w[i].lowercaseChar()
        val second = w[i + 1].lowercaseChar()
        return when {
            second == 'j' && foldBase(first) == 'l' -> 'q'
            second == 'j' && foldBase(first) == 'n' -> 'w'
            jaKey && first == 'j' && second == 'a' -> 'x'
            // Serbian Cyrillic only: `dž` is the single letter `џ` on the `x`
            // key. The second letter is matched UNFOLDED on purpose - folding
            // would also catch a plain `z`, and `d` + `z` meet across a prefix
            // (`odzvanjati`), where they are two letters and no `џ`.
            second == 'ž' && first == 'd' && current == Lang.SR -> 'x'
            else -> null
        }
    }

    /** The sequence of KEYS a word is glided over. */
    fun foldWord(w: String): String {
        val sb = StringBuilder(w.length)
        var i = 0
        while (i < w.length) {
            // The Ukrainian apostrophe (`п'ять`) is written, never drawn.
            // The French hyphen (`peut-être`) neither.
            if (w[i] == '\'' || w[i] == '-') { i++; continue }
            val pair = pairKey(w, i)
            if (pair != null) { sb.append(pair); i += 2 } else { sb.append(foldBase(w[i])); i++ }
        }
        return sb.toString()
    }

    /** Per-char fold only: the route over `l` and `j`, which are still keys of
     *  their own. A word with `lj` therefore has TWO routes in Cyrillic - over
     *  `љ`, or over the two letters - and both have to decode.
     *  The better route scores; this one costs nothing for a word without a pair,
     *  because then it equals [foldWord] and is never computed twice. */
    private fun foldPlain(w: String): String {
        val sb = StringBuilder(w.length)
        for (c in w) if (c != '\'' && c != '-') sb.append(foldBase(c))
        return sb.toString()
    }

    /** First and last key of a word, without building the whole folded string -
     *  these two run over EVERY entry on every decode, so they stay allocation free. */
    fun foldFirst(w: String): Char = pairKey(w, 0) ?: foldBase(w.first())

    /** German (2026-11-14):
     *  a word with `ä ö ü` has a SECOND route, over `a o u`, and the better one
     *  scores - the same two-route rule as the Cyrillic `lj`/`nj` keys. */
    /** px the `a o u` route pays, so on the same shape `wurde` beats `würde` and
     *  `würde` stays next in the strip (2026-11-14). Measured in swipe_eval (UMLAUT_PEN): 0 px dropped plain words
     *  with an umlaut twin from 72.0 to 49.1 % top-1; 10 px gives 70.4 %, and an
     *  umlaut word glided over a o u is in the top 3 in 87.7 % (74.0 % when it has
     *  a plain twin). Same px as END_SOFT. */
    private const val UMLAUT_ROUTE_PEN = 10.0

    /**
     * Languages whose letters with a mark sit on keys of their OWN (German
     * `ä ö ü`, Spanish `ñ`): a glide over the plain letter (`a o u`, `n`)
     * reaches those words too, paying [UMLAUT_ROUTE_PEN], so `mañana` drawn
     * over `n` still comes out. A held letter needs no such route - it folds
     * onto its base key anyway ([foldBase]).
     */
    private val BASE_ROUTE = setOf(Lang.DE, Lang.ES, Lang.SV)   // sv: å ä ö over a o (owner 261211)

    /** The letters [cls] lacks of the pairs a/ä, o/ö, u/ü (German), n/ñ (Spanish). */
    private fun umlautPartners(cls: String): String {
        val sb = StringBuilder()
        for (c in cls) {
            val ps = when (c) { 'a' -> if (current == Lang.SV) "äå" else "ä"; 'o' -> "ö"; 'u' -> "ü"
                'ä', 'å' -> "a"; 'ö' -> "o"; 'ü' -> "u"; 'n' -> "ñ"; 'ñ' -> "n"; else -> "" }
            for (p in ps) if (cls.indexOf(p) < 0 && sb.indexOf(p.toString()) < 0) sb.append(p)
        }
        return sb.toString()
    }

    private fun plainUmlaut(c: Char): Char = when (c) { 'ä', 'å' -> 'a'; 'ö' -> 'o'; 'ü' -> 'u'; 'ñ' -> 'n'; else -> c }
    private fun hasUmlaut(folded: String): Boolean =
        folded.indexOf('ä') >= 0 || folded.indexOf('ö') >= 0 || folded.indexOf('ü') >= 0 ||
            folded.indexOf('ñ') >= 0 || folded.indexOf('å') >= 0
    private fun plainUmlauts(folded: String): String =
        String(CharArray(folded.length) { plainUmlaut(folded[it]) })
    /** The third route: `ue` `oe` `ae`, the old typewriter spelling (2026-11-14). One key longer than the word. */
    private fun ueRoute(folded: String): String {
        val sb = StringBuilder(folded.length + 2)
        for (c in folded) { val p = plainUmlaut(c); sb.append(p); if (p != c) sb.append('e') }
        return sb.toString()
    }
    /** px the `ue` route pays (swipe_eval UE_PEN). Measured 2026-11-14, 3 seeds: off ->
     *  umlaut words glided over ue 26.8/50.3 % (top-1/top-3), plain ue-words (neue,
     *  Feuer) 73.9/93.1; 0 px -> 77.5/94.2 and 72.7/91.9 (-1.2, inside the ~2-point
     *  noise); 10 px -> 69.5/90.2 and 73.5/92.7. Unlike the a-o-u route it rarely
     *  meets a real twin, so it needs no penalty. */
    private const val UE_ROUTE_PEN = 0.0

    fun foldLast(w: String): Char =
        if (w.length >= 2) pairKey(w, w.length - 2) ?: foldBase(w.last()) else foldBase(w.last())

    /**
     * Geometry glide decoder. The caller (KeyboardView, which has the key
     * positions) passes a [score] function that, for a folded candidate word,
     * returns how well its letters lie along the finger's actual path — higher
     * is better, Double.NEGATIVE_INFINITY means "a letter never came near the
     * path, reject". This replaces the brittle ordered-key-crossing model:
     * on a long diagonal the finger crosses keys OUT of the word's letter order,
     * so order can't be trusted — distance-to-path can.
     *
     * We still anchor the FIRST letter to the start of the path to keep the
     * candidate set small, but to the few keys NEAREST that start rather than
     * to one. Anchoring to a single key silently excluded the right word:
     * `p` sits directly above `l`, so a glide for `pisati` begun a few pixels
     * low anchored on `l` and only `l...` words were ever scored - `pisati`
     * did not lose to `ležati`, it never entered the race. Geometry still
     * decides between the survivors. Frequency is only a tiebreak between words
     * that fit the path about equally well. Accents/digraphs match on their base
     * letters; the real accented word is returned.
     */
    /**
     * Entry indices grouped by the key a word starts on (both routes of a
     * digraph word), built once per list. PASS 1 used to walk EVERY entry on
     * every decode - 548 530 Polish forms - and the decode time grew with the
     * list: 21 ms median in English (32 k), 53 ms in Interslavic (248 k), 219 ms
     * in Polish with 552 ms at the 90th percentile (gesture log). Only the 2-3 start keys' buckets can pass the first
     * gate anyway, so walking them in index order gives the same candidates in
     * the same order.
     */
    private class StartIndex(val list: Array<Entry>, val digraphs: Boolean, val ja: Boolean,
                             val own: Set<Char>, val lang: String, val byKey: Map<Char, IntArray>,
                             val byPair: Map<Int, IntArray>)

    /*
     * byPair (261206, iOS `SwipeDictionary` buckets): the same entries grouped
     * by (first key, last key). Before it, PASS 1 walked every word of the
     * start keys and threw most of them out at the end gate - for a Polish
     * glide from `p` that is ~90 000 words visited to keep a few thousand.
     * Each word is filed under EVERY route either end can take (digraph key or
     * plain letter, umlaut or its base, the German `ue` ending), so the buckets
     * of (start keys x end keys) hold a superset of what the gates admit; the
     * gates still run per word, and the indices are merged in ascending order,
     * so the candidates and their order are exactly the old ones.
     */
    private fun pairOf(a: Char, b: Char): Int = (a.code shl 16) or b.code

    /** ЙЦУКЕН (261201, set by KeyboardView): the keys of the grid in force -
     *  only for a national Cyrillic grid, empty for every phonetic one - and
     *  the held letters that fold elsewhere there (Russian ъ on ь, Ukrainian ґ
     *  on г). [foldBase] reads both; the start index is rebuilt when they change. */
    @Volatile var ownKeys: Set<Char> = emptySet()
    @Volatile var foldOverride: Map<Char, Char> = emptyMap()
    /** One per loaded list (arrays hash by identity), so switching languages
     *  with the space bar never rebuilds; built on the load thread. */
    private val startIndexes = java.util.Collections.synchronizedMap(HashMap<Array<Entry>, StartIndex>())

    /** The keys [w] is filed under: every first key a glide may start it on
     *  into [firsts], every key the end gate (decodeSwipeGeo.endPen) may accept
     *  into [lasts]. Returns (number of firsts shl 8) or number of lasts. One
     *  function for the index and for [scanCandidates], so the two cannot
     *  disagree about which words a glide reaches. */
    private fun entryKeys(w: String, umlauts: Boolean, lang: String, firsts: CharArray, lasts: CharArray): Int {
        var nf = 0
        val a = foldFirst(w)
        firsts[nf++] = a
        val b = foldBase(w.first())
        if (b != a) firsts[nf++] = b
        if (umlauts) {
            val u = plainUmlaut(a)
            if (u != a && u != b) firsts[nf++] = u
        }
        var nl = 0
        val x = foldLast(w)
        lasts[nl++] = x
        val y = foldBase(w.last())
        if (y != x) lasts[nl++] = y
        if (umlauts) {
            val u = plainUmlaut(x)
            if (u != x && u != y) lasts[nl++] = u
            if (lang == Lang.DE && u != x && x != 'e' && y != 'e') lasts[nl++] = 'e'
        }
        return (nf shl 8) or nl
    }

    /** The index for [arr] if it is built and still valid for the keyboard in
     *  force, else null. */
    private fun readyIndex(arr: Array<Entry>): StartIndex? {
        val have = startIndexes[arr] ?: return null
        return if (have.digraphs == digraphKeys && have.ja == jaKey && have.own == ownKeys &&
            have.lang == current) have else null
    }

    /** Lists whose index is being built off the decode thread. */
    private val indexing = java.util.Collections.synchronizedSet(HashSet<Array<Entry>>())

    /** Off the decode thread: a glide must not wait for the index (261221 -
     *  the first glide after a cold start waited ~0.75 s for it on the a26). */
    private fun buildIndexInBackground(arr: Array<Entry>) {
        if (!indexing.add(arr)) return
        Thread({ try { startIndexFor(arr) } finally { indexing.remove(arr) } }, "dict-index")
            .apply { isDaemon = true; start() }
    }

    /** Unit tests: build the index of the active list now, on this thread. */
    internal fun buildIndexForTest() { startIndexFor(entries) }

    /** Unit test hook: decode without the index, as before it is built. */
    @Volatile internal var forceScan = false

    /** What [candidatesFor] returns from the index, computed by walking the
     *  list once with [entryKeys]: same entries, ascending, no repeats. */
    private fun scanCandidates(arr: Array<Entry>, keys: Set<Char>, ends: Set<Char>): IntArray {
        val firsts = CharArray(3)
        val lasts = CharArray(4)
        val umlauts = current in BASE_ROUTE
        val lang = current
        val byEnd = ends.isNotEmpty() && usePairIndex
        val out = IntArrayList()
        for (i in arr.indices) {
            val w = arr[i].word
            if (w.isEmpty()) continue
            val counts = entryKeys(w, umlauts, lang, firsts, lasts)
            val nf = counts shr 8
            val nl = counts and 0xff
            var hit = false
            for (fi in 0 until nf) {
                if (firsts[fi] !in keys) continue
                if (!byEnd) { hit = true; break }
                for (li in 0 until nl) if (lasts[li] in ends) { hit = true; break }
                if (hit) break
            }
            if (hit) out.add(i)
        }
        return out.toArray()
    }

    private fun startIndexFor(arr: Array<Entry>): StartIndex {
        val have = startIndexes[arr]
        val lang = current
        if (have != null && have.digraphs == digraphKeys && have.ja == jaKey && have.own == ownKeys &&
            have.lang == lang) return have
        val tmp = HashMap<Char, IntArrayList>()
        val pairs = HashMap<Int, IntArrayList>()
        val firsts = CharArray(3)
        val lasts = CharArray(4)
        val umlauts = lang in BASE_ROUTE
        for (i in arr.indices) {
            val w = arr[i].word
            if (w.isEmpty()) continue
            val counts = entryKeys(w, umlauts, lang, firsts, lasts)
            val nf = counts shr 8
            val nl = counts and 0xff
            for (fi in 0 until nf) tmp.getOrPut(firsts[fi]) { IntArrayList() }.add(i)
            for (fi in 0 until nf) for (li in 0 until nl) {
                var dup = false
                for (lj in 0 until li) if (lasts[lj] == lasts[li]) dup = true
                if (!dup) pairs.getOrPut(pairOf(firsts[fi], lasts[li])) { IntArrayList() }.add(i)
            }
        }
        val built = StartIndex(arr, digraphKeys, jaKey, ownKeys, lang, tmp.mapValues { it.value.toArray() },
            pairs.mapValues { it.value.toArray() })
        startIndexes[arr] = built
        return built
    }

    /** Off only in the equivalence test (PairIndexTest), to run the old walk. */
    @Volatile internal var usePairIndex = true

    /** Unit tests: a list without assets, Context, user words or the swearing
     *  filter, made the active one. */
    internal fun useForTest(lang: String, words: List<Pair<String, Int>>, swearing: Regex? = null) {
        vulgarRes[lang] = swearing ?: NO_SWEARING
        val arr = words.filter { it.first.isNotEmpty() }.sortedBy { it.first }
            .map { Entry(it.first, it.second) }.toTypedArray()
        synchronized(this) { current = lang; loaded[lang] = arr; entries = arr; ready = true }
    }

    /** A growable int list, so building the pair index does not box 400 000 Integers. */
    private class IntArrayList {
        var a = IntArray(4); var n = 0
        fun add(v: Int) { if (n == a.size) a = a.copyOf(n * 2); a[n++] = v }
        fun toArray(): IntArray = a.copyOf(n)
    }

    /** Indices of every entry starting on one of [keys] and (when [ends] is not
     *  empty) ending on one of [ends], ascending, without repeats. */
    private fun candidatesFor(arr: Array<Entry>, keys: Set<Char>, ends: Set<Char> = emptySet()): IntArray {
        val idx = if (forceScan) null else readyIndex(arr)
        if (idx == null) {
            if (!forceScan) buildIndexInBackground(arr)
            return scanCandidates(arr, keys, ends)
        }
        val parts = if (ends.isEmpty() || !usePairIndex) keys.mapNotNull { idx.byKey[it] }
            else keys.flatMap { f -> ends.mapNotNull { l -> idx.byPair[pairOf(f, l)] } }
        if (parts.isEmpty()) return IntArray(0)
        if (parts.size == 1) return parts[0]
        var total = 0
        for (q in parts) total += q.size
        val out = IntArray(total)
        var k = 0
        for (q in parts) { System.arraycopy(q, 0, out, k, q.size); k += q.size }
        out.sort()
        var u = 0
        for (i in out.indices) if (i == 0 || out[i] != out[i - 1]) out[u++] = out[i]
        return out.copyOf(u)
    }

    fun decodeSwipeGeo(
        firstKeys: Set<Char>,
        lastKeys: Set<Char>,
        maxLen: Int,
        n: Int,
        coarse: (String) -> Double,
        fine: (String) -> Double,
        boost: (String) -> Double = { 0.0 },
        softLastKeys: Set<Char> = emptySet(),
        softLastPen: Double = 0.0,
        wOverV: Boolean = false,
        scoresOut: MutableList<Double>? = null,
    ): List<String> {
        if (!ready) return emptyList()
        val umlauts = current in BASE_ROUTE
        // The `ue` `oe` `ae` route is German typewriter spelling only.
        val ue = current == Lang.DE
        // A word whose last letter is one key past where the finger stopped is
        // not thrown out but pays [softLastPen] px (2026-11-12: a glide for
        // `here` ended on `r` after a short retreat; its shape beat `her`, and
        // the hard gate never let it compete). Same test in both passes.
        fun endPen(w: String): Double {
            if (lastKeys.isEmpty() || foldLast(w) in lastKeys ||
                (digraphKeys && foldBase(w.last()) in lastKeys) ||
                (umlauts && plainUmlaut(foldLast(w)) in lastKeys) ||
                (ue && foldLast(w) != plainUmlaut(foldLast(w)) && 'e' in lastKeys)) return 0.0
            return if (foldLast(w) in softLastKeys ||
                (digraphKeys && foldBase(w.last()) in softLastKeys) ||
                (umlauts && plainUmlaut(foldLast(w)) in softLastKeys) ||
                (ue && foldLast(w) != plainUmlaut(foldLast(w)) && 'e' in softLastKeys)) softLastPen
            else Double.NEGATIVE_INFINITY
        }

        // PASS 1 - cheap. Every word that survives the letter gates gets a
        // low-resolution shape comparison. This is where the volume is: a glide
        // for `pisati` crosses fifteen keys, so the length gate admits words up
        // to seventeen letters and roughly sixteen THOUSAND candidates reach
        // scoring. Running the full comparison on all of them took ~0.5 s - and
        // it runs again every 80 ms while the finger is still moving, which is
        // exactly the lag felt on a slower phone.
        val kept = arrayOfNulls<String>(SHORTLIST)
        val keptScore = DoubleArray(SHORTLIST) { Double.NEGATIVE_INFINITY }
        val arr = entries
        for (ix in candidatesFor(arr, firstKeys,
            if (lastKeys.isEmpty()) emptySet() else lastKeys + softLastKeys)) {
            val e = arr[ix]
            val w = e.word
            if (w.length < 2 || w.length > maxLen) continue
            // Both gates admit EITHER route of a Cyrillic digraph word: the
            // glide may have started on `љ` or on `l`. Still allocation free -
            // these two lines run over every entry on every decode.
            if (foldFirst(w) !in firstKeys &&
                (!digraphKeys || foldBase(w.first()) !in firstKeys) &&
                (!umlauts || plainUmlaut(foldFirst(w)) !in firstKeys)) continue
            // Cheap gate before the costly geometry: a glide ends ON its last
            // letter, so a word ending elsewhere cannot be what was drawn.
            val ep = endPen(w)
            if (ep == Double.NEGATIVE_INFINITY) continue
            if (hidden(e)) continue   // after the cheap gates: few words get here
            val folded = foldWord(w)
            var geo = coarse(folded)
            if (digraphKeys) {
                val plain = foldPlain(w)
                if (plain != folded) {
                    val alt = coarse(plain)
                    if (alt > geo) geo = alt
                }
            }
            // Polish Glagolitic: a `w` may run over the v key as well (iOS
            // 0.6.28, `SwipeDecoder.polishGlag`); only when the finger came near v.
            if (wOverV && folded.indexOf('w') >= 0) {
                val alt = coarse(folded.replace('w', 'v'))
                if (alt > geo) geo = alt
            }
            if (umlauts && hasUmlaut(folded)) {
                val alt = coarse(plainUmlauts(folded)) - UMLAUT_ROUTE_PEN
                if (alt > geo) geo = alt
                if (ue) {
                    val altE = coarse(ueRoute(folded)) - UE_ROUTE_PEN
                    if (altE > geo) geo = altE
                }
            }
            if (geo == Double.NEGATIVE_INFINITY) continue
            val s = geo + freqTerm(if (raised.isEmpty()) e.freq else raised[w] ?: e.freq) - ep
            if (s > keptScore[SHORTLIST - 1]) {
                var j = SHORTLIST - 1
                while (j > 0 && keptScore[j - 1] < s) {
                    keptScore[j] = keptScore[j - 1]; kept[j] = kept[j - 1]; j--
                }
                keptScore[j] = s; kept[j] = w
            }
        }

        // PASS 2 - the real comparison, on the shortlist only. Measured on
        // synthetic glides: identical top-1 and top-3 against scoring everything,
        // and about eight times faster.
        val topWords = arrayOfNulls<String>(n)
        val topScore = DoubleArray(n) { Double.NEGATIVE_INFINITY }
        for (w in kept) {
            if (w == null) continue
            var folded = foldWord(w)
            var geo = fine(folded)
            if (digraphKeys) {
                val plain = foldPlain(w)
                if (plain != folded) {
                    val alt = fine(plain)
                    // The route that fits better is also the one whose doubled
                    // letters the penalty below should count.
                    if (alt > geo) { geo = alt; folded = plain }
                }
            }
            if (wOverV && folded.indexOf('w') >= 0) {
                val viaV = folded.replace('w', 'v')
                val alt = fine(viaV)
                if (alt > geo) { geo = alt; folded = viaV }
            }
            if (umlauts && hasUmlaut(folded)) {
                val plainU = plainUmlauts(folded)
                val alt = fine(plainU) - UMLAUT_ROUTE_PEN
                val viaE = ueRoute(folded)
                val altE = if (ue) fine(viaE) - UE_ROUTE_PEN else Double.NEGATIVE_INFINITY
                if (alt >= altE && alt > geo) { geo = alt; folded = plainU }
                else if (altE > alt && altE > geo) { geo = altE; folded = viaE }
            }
            if (geo == Double.NEGATIVE_INFINITY) continue
            // geo is negative px (0 = letters sit exactly on the path); a small
            // frequency nudge breaks ties, and adaptive usage nudges harder so a
            // word you keep swiping wins the near-ties geometry cannot resolve.
            val freq = freqOf(w)
            val s = geo + freqTerm(freq) + boost(w) -
                doubles(folded) * doubleW() - endPen(w)
            if (s > topScore[n - 1]) {
                var j = n - 1
                while (j > 0 && topScore[j - 1] < s) {
                    topScore[j] = topScore[j - 1]; topWords[j] = topWords[j - 1]; j--
                }
                topScore[j] = s; topWords[j] = w
            }
        }
        // Scores in the same order, for the strip after a glide (how far behind
        // the winner an alternative is - KeyboardView.swipeStrip).
        if (scoresOut != null) for (j in 0 until n) if (topWords[j] != null) scoresOut.add(topScore[j])
        return topWords.filterNotNull()
    }

    /**
     * Lists built by log-scaling corpus counts into `f` (FrequencyWords: isc, nb,
     * en) pull LINEARLY in `f`: taking log(f) again flattened them, and everyday
     * `her` (f=217) beat a rare three-letter word (f=60) by only ~4.5 px, so `her`
     * and `vi` lost glides to rarer neighbours (tester report, ISC test 0.1.3).
     * FREQ_LIN * f gives that pair ~18 px, with FREQ_W's log as the floor.
     * The Interslavic, Polish and Czech lists keep the log: their bytes are
     * taken from the isv distribution by quantile, not scaled from a count.
     */
    private const val FREQ_LIN = 0.15
    // Polish and Czech joined 2026-11-04. Their byte is a RANK (quantile-matched
    // onto the isv distribution), so taking the log again left the whole signal
    // worth ~5 px of path deviation - 5 % of a key - and `semtex` outranked the
    // median of the dictionary. Measured on the same synthetic glides: on the
    // words people actually type, Polish top-1 68 % -> 74 %; on a sample drawn
    // uniformly from 412 k forms it is a wash (61 % both ways) and on the rare
    // half it costs nothing, so the gain is real but narrow - it buys the
    // frequent words, which is what running text is made of.
    private val LINEAR_FREQ = setOf(Lang.ISC, Lang.NB, Lang.EN, Lang.PL, Lang.CS, Lang.DE, Lang.IT, Lang.ES, Lang.FR, Lang.NL, Lang.RO, Lang.DA, Lang.SV)

    private fun freqTerm(f: Int): Double {
        val log = Math.log((f + 1).toDouble()) * FREQ_W
        return if (current in LINEAR_FREQ) maxOf(log, f * FREQ_LIN) else log
    }

    /**
     * A doubled letter is invisible in a glide: `žže` and `že` draw the same
     * line, so geometry ties and the decision falls to frequency and usage.
     * One kept `žže` (usage +8) outweighed the whole frequency gap (že 204,
     * žže 74 = +3.5), and `žže` then came first every time.
     * Each double therefore costs a fixed penalty: the double form stays in the
     * strip, one tap away, but needs real repeated use to lead.
     */
    private const val DOUBLE_W = 10.0

    /** Italian doubles its consonants everywhere (`anno`, `città`, `dell'`), so
     *  with the full penalty `ano`, `cita`, `del` won every glide: the top 100
     *  doubled words scored 54.4 % top-1. With 3.0 (and linear frequency) they
     *  score 79.8 %, the whole sample 81.4 % instead of 76.6 % (five seeds,
     *  2026-11-15); 0 gave 84.8 % / 81.0 % but drops the guard above. */
    private fun doubleW(): Double = if (current == Lang.IT) 3.0 else DOUBLE_W

    private fun doubles(folded: String): Int {
        var n = 0
        for (i in 1 until folded.length) if (folded[i] == folded[i - 1]) n++
        return n
    }

    /** How many words survive pass 1. Measured: 100, 200 and 400 all score the
     *  same, so this sits in the middle rather than at the edge of what works. */
    private const val SHORTLIST = 200

    /** How hard a word's own frequency pulls. Measured on synthetic glides:
     *  3.5 is the peak - a sloppy gesture gains two points of top-1 over 2.5,
     *  a tidy one is unchanged, and past 3.5 it starts costing. This is the
     *  "round towards the word people actually use" knob. */
    private const val FREQ_W = 3.5

    private fun freqOf(word: String): Int {
        raised[word]?.let { return it }
        val arr = entries
        val i = lowerBound(arr, word)
        return if (i < arr.size && arr[i].word == word) arr[i].freq else 0
    }

    /**
     * A word the user added themselves ([UserWords]). Middling frequency: it has
     * to be offered and glidable, but must not outrank everyday words that share
     * its prefix. Measured shipped frequencies run to roughly 250.
     */
    private const val USER_FREQ = 120

    /** Drop [lang]'s loaded list, so the next use reads it again - after a
     *  user word was removed in the settings. */
    @Synchronized
    fun forget(lang: String) {
        loaded.remove(lang)?.let { startIndexes.remove(it) }
        if (current == lang) { ready = false; entries = emptyArray() }
    }

    /** Insert a user-added word into the live list; no-op if known or not loaded. */
    @Synchronized
    fun addUserWord(word: String) {
        if (!ready || contains(word)) return
        val arr = entries
        val i = lowerBound(arr, word)
        val out = arrayOfNulls<Entry>(arr.size + 1)
        System.arraycopy(arr, 0, out, 0, i)
        out[i] = Entry(word, USER_FREQ, 1)
        System.arraycopy(arr, i, out, i + 1, arr.size - i)
        @Suppress("UNCHECKED_CAST")
        entries = out as Array<Entry>
        loaded[current] = entries
        startIndexes.remove(arr)   // the old list is gone; the new one indexes on its first glide
    }

    /**
     * Is [prefix] the beginning of any word in the list?
     *
     * Asked when a letter is tapped right after a glide, to tell "the glided
     * word is being EXTENDED" from "the next word is starting". That used to be
     * decided by a clock alone, so whether two words came out glued depended on
     * how fast the user typed: a letter tapped within 1.2 s of a glide to begin
     * the next word landed as `wyjscs`. The list can answer
     * the real question - can the word still grow this way? - and it includes
     * the user's own words, so a word they added behaves like any other.
     */
    fun hasPrefix(prefix: String): Boolean {
        if (!ready || prefix.isEmpty()) return false
        val arr = entries
        val i = lowerBound(arr, prefix)
        return i < arr.size && arr[i].word.startsWith(prefix)
    }

    /** Exact membership test (binary search). Used to decide MISS for M3. */
    fun contains(word: String): Boolean {
        if (!ready) return false
        val arr = entries
        val i = lowerBound(arr, word)
        return i < arr.size && arr[i].word == word
    }

    /** Frequency of an exact word, or -1 when the list does not have it. */
    fun frequency(word: String): Int {
        if (!ready) return -1
        val arr = entries
        val i = lowerBound(arr, word)
        return if (i < arr.size && arr[i].word == word) arr[i].freq else -1
    }

    /** First index whose word is >= prefix (binary search). */
    /** [base] and [extra] are both sorted; user words get [USER_FREQ] and count as clean. */
    private fun mergeSorted(base: Array<Entry>, extra: List<String>): Array<Entry> {
        val out = arrayOfNulls<Entry>(base.size + extra.size)
        var i = 0; var j = 0; var k = 0
        while (i < base.size || j < extra.size) {
            out[k++] = if (j >= extra.size || (i < base.size && base[i].word < extra[j])) base[i++]
                else Entry(extra[j++], USER_FREQ, 1)
        }
        @Suppress("UNCHECKED_CAST")
        return out as Array<Entry>
    }

    /*
     * Binary copy of a sorted word list (261210). Parsing the text asset and
     * sorting it took 2.5-4 s for Polish on the a26 and the Tab A9 every time
     * the keyboard process started. The copy is written once per install (the
     * name carries the install time, so an update never reads an old list) and
     * holds: magic, count, the length of the word block, the words in UTF-8
     * joined by '\n', then one int frequency per word.
     */
    private const val CACHE_MAGIC = 0x49534431   // "ISD1"

    private fun cacheFile(context: Context, lang: String): java.io.File? = try {
        val pm = context.packageManager
        val stamp = pm.getPackageInfo(context.packageName, 0).lastUpdateTime
        val dir = java.io.File(context.cacheDir, "dict").apply { mkdirs() }
        // Older copies of this language (a previous install) go away.
        dir.listFiles()?.forEach { if (it.name.startsWith("$lang-") && it.name != "$lang-$stamp.bin") it.delete() }
        java.io.File(dir, "$lang-$stamp.bin")
    } catch (_: Throwable) { null }

    private fun readCache(f: java.io.File): Array<Entry>? = try {
        if (!f.isFile) null else java.io.DataInputStream(java.io.BufferedInputStream(f.inputStream(), 1 shl 16)).use { d ->
            if (d.readInt() != CACHE_MAGIC) return null
            val n = d.readInt()
            val bytes = ByteArray(d.readInt()); d.readFully(bytes)
            val freqBytes = ByteArray(n * 4); d.readFully(freqBytes)
            val freqs = java.nio.ByteBuffer.wrap(freqBytes).asIntBuffer()
            val text = String(bytes, Charsets.UTF_8)
            val out = arrayOfNulls<Entry>(n)
            var from = 0
            for (i in 0 until n) {
                val to = text.indexOf('\n', from).let { if (it < 0) text.length else it }
                out[i] = Entry(text.substring(from, to), freqs.get(i))
                from = to + 1
            }
            @Suppress("UNCHECKED_CAST")
            out as Array<Entry>
        }
    } catch (_: Throwable) { null }

    private fun writeCache(f: java.io.File, arr: Array<Entry>) {
        try {
            val sb = StringBuilder(arr.size * 10)
            for ((i, e) in arr.withIndex()) { if (i > 0) sb.append('\n'); sb.append(e.word) }
            val bytes = sb.toString().toByteArray(Charsets.UTF_8)
            val freqs = java.nio.ByteBuffer.allocate(arr.size * 4)
            for (e in arr) freqs.putInt(e.freq)
            val tmp = java.io.File(f.path + ".tmp")
            java.io.DataOutputStream(java.io.BufferedOutputStream(tmp.outputStream(), 1 shl 16)).use { d ->
                d.writeInt(CACHE_MAGIC); d.writeInt(arr.size); d.writeInt(bytes.size)
                d.write(bytes); d.write(freqs.array())
            }
            tmp.renameTo(f)
        } catch (_: Throwable) { }
    }

    private fun lowerBound(arr: Array<Entry>, prefix: String): Int {
        var lo = 0
        var hi = arr.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (arr[mid].word < prefix) lo = mid + 1 else hi = mid
        }
        return lo
    }
}
