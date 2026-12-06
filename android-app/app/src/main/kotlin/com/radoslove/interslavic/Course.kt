package com.radoslove.interslavic

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The typing course: a script learned on the keyboard, a few signs at a time
 * (owner 261204). The stages, their signs and their words are the site's
 * course (`kurs_th.json`), written into `course_th.tsv` by
 * `tools/build_th_course_sets.py`: the same material in the same order on the
 * site and in the app. iOS `TypingCourse.swift`, enum `Course` (261205).
 */
object Course {
    class Stage(val signs: List<String>, val words: List<String>)
    class Syllable(val text: String, val ipa: String, val lat: String)

    private val lines: List<List<String>> by lazy {
        AppCtx.lines("course_th.tsv").map { it.trimEnd('\r').split('\t') }
    }

    /** The stages; a stage's signs are cut at the space by CODE POINT, so a
     *  sign that sits on a letter never joins the space before it (iOS trap). */
    val thai: List<Stage> by lazy {
        lines.filter { it.size == 3 && !it[0].startsWith("#") }.map { f ->
            Stage(f[1].split(' ').filter { it.isNotEmpty() }, f[2].split(' ').filter { it.isNotEmpty() })
        }
    }

    /** Every word cut into syllables (`~word`, pieces, IPA, Latin letters). */
    val syllables: Map<String, List<Syllable>> by lazy {
        val out = HashMap<String, List<Syllable>>()
        for (f in lines) if (f.size == 4 && f[0].startsWith("~")) {
            val t = f[1].split(' '); val i = f[2].split(' '); val l = f[3].split(' ')
            if (t.size != i.size) continue
            out[f[0].substring(1)] = t.indices.map { Syllable(t[it], i[it], if (l.size == t.size) l[it] else "") }
        }
        out
    }

    /** The keyboard's Thai keys row by row (the layer typed plainly, and under shift). */
    private fun layer(name: String): List<List<String>> =
        (lines.firstOrNull { it.firstOrNull() == "#$name" } ?: emptyList()).drop(1).map { row ->
            row.codePoints().toArray().map { String(Character.toChars(it)) }
        }
    val base by lazy { layer("base") }
    val upper by lazy { layer("upper") }

    /** What was typed, in the site's shape (`kurs_th`: `etap`, `zrobione`),
     *  `klawisze` the app's key drills, `zmiana` the last change. No version
     *  field until the owner names one and iOS has it. */
    class State(
        var etap: Int = 0,
        val zrobione: MutableMap<String, MutableList<String>> = HashMap(),
        val klawisze: MutableMap<String, MutableList<String>> = HashMap(),
        var zmiana: String = "",
    )

    const val KEY = "kurs_th"
    private fun prefs(c: Context) = c.getSharedPreferences("isv_collector", Context.MODE_PRIVATE)

    private fun lists(o: JSONObject?): MutableMap<String, MutableList<String>> {
        val m = HashMap<String, MutableList<String>>()
        if (o == null) return m
        for (k in o.keys()) {
            val a = o.optJSONArray(k) ?: continue
            m[k] = (0 until a.length()).map { a.optString(it) }.toMutableList()
        }
        return m
    }

    fun load(c: Context): State = try {
        val o = JSONObject(prefs(c).getString(KEY, null) ?: "{}")
        State(o.optInt("etap", 0), lists(o.optJSONObject("zrobione")), lists(o.optJSONObject("klawisze")),
            o.optString("zmiana", "")).also { if (it.etap !in 0 until maxOf(thai.size, 1)) it.etap = 0 }
    } catch (_: Throwable) { State() }

    fun save(c: Context, s: State) {
        s.zmiana = java.time.Instant.now().toString().substringBefore('.') + "Z"
        fun obj(m: Map<String, List<String>>) = JSONObject().apply { for ((k, v) in m) put(k, JSONArray(v)) }
        val o = JSONObject().put("etap", s.etap).put("zrobione", obj(s.zrobione)).put("klawisze", obj(s.klawisze))
            .put("zmiana", s.zmiana)
        prefs(c).edit().putString(KEY, o.toString()).apply()
    }

    /** The furthest stage opened or typed in. */
    fun reached(s: State): Int =
        maxOf(s.etap, (s.zrobione.keys + s.klawisze.keys).mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0)

    /** The signs of the stages reached: the Thai alphabet comes in the course's
     *  portions (owner 261205). Null = every sign (the last stage reached). */
    fun openSigns(c: Context): Set<String>? {
        val r = reached(load(c))
        if (thai.isEmpty() || r >= thai.size - 1) return null
        return thai.take(r + 1).flatMap { it.signs }.toSet()
    }

    /** Whether the alphabet card of [sign] (vowels and tones on อ) is open. */
    fun isOpen(sign: String, open: Set<String>?): Boolean {
        if (open == null) return true
        val bare = if (sign.codePointCount(0, sign.length) > 1) sign.replace("อ", "") else sign
        return bare in open
    }

    private const val SETS_KEY = "kurs_th_karty"

    /** A stage typed to the end puts its words among the cards ("Thai N"),
     *  once: cards taken out later stay out. Returns the set's name. */
    fun takeSet(c: Context, stage: Int): String? {
        val set = "thk%02d".format(stage + 1)
        val target = Sets.target(c, Lang.TH)
        val pairs = Sets.words(c, set, Lang.TH, target)
        if (pairs.isEmpty()) return null
        val name = Sets.title(c, set, Ui.current(c))
        val given = (prefs(c).getString(SETS_KEY, "") ?: "").split(',').filter { it.isNotEmpty() }.toMutableList()
        if (stage.toString() in given) return name
        val hints = Sets.readings(c, set, Lang.TH, target)
        for ((w, tr) in pairs) {
            val card = Learn.card(c, Lang.TH, w)
            card.deck = true
            if (card.tr.isEmpty()) card.tr = tr
            if (card.ex.isEmpty()) hints[w]?.let { card.ex = it }
            if (card.cat.isEmpty()) card.cat = name
            Learn.update(c, card)
        }
        given.add(stage.toString())
        prefs(c).edit().putString(SETS_KEY, given.joinToString(",")).apply()
        return name
    }

    fun isMark(s: String) = s.isNotEmpty() && Character.getType(s.codePointAt(0)) == Character.NON_SPACING_MARK.toInt()

    /** One thing to type: a key drill (signs, shown apart) or a word. */
    data class Target(val text: String, val word: Boolean)

    /** Every new sign three times, the new signs in a row (the marks last),
     *  then the words, the ones with no meaning to show last (owner 261205). */
    fun targets(c: Context, st: Stage): List<Target> {
        val letters = st.signs.filter { !isMark(it) }
        val marks = st.signs.filter { isMark(it) }
        val out = st.signs.map { Target(it.repeat(3), false) }.toMutableList()
        if (st.signs.size > 1) out.add(Target((letters + marks).joinToString(""), false))
        val words = st.words.filter { meaning(c, it).isNotEmpty() } + st.words.filter { meaning(c, it).isEmpty() }
        return out + words.map { Target(it, true) }
    }

    /** While the course is open: "<keyboard language before>|<1 = the course put Thai on>". */
    const val OPEN_KEY = "kurs_th_otwarty"

    /** Switches the keyboard to [lang] through the running keyboard when there is one. */
    fun switchKeyboard(c: Context, lang: String) {
        val ime = ImeService.running
        if (ime == null || !ime.switchToLanguage(lang)) Lang.setCurrent(c, lang)
    }

    /** The keyboard back to its language, Thai off again if the course put it
     *  there. On closing the course, and when 🎓 comes up for a course the app
     *  was closed in (iOS test review 261205). */
    fun giveBack(c: Context) {
        val o = prefs(c).getString(OPEN_KEY, null)?.split('|') ?: return
        prefs(c).edit().remove(OPEN_KEY).apply()
        if (o.size != 2) return
        val on = Lang.enabled(c)
        val before = if (o[0].isEmpty() || o[0] == Lang.TH) (on.firstOrNull { it != Lang.TH } ?: Lang.ISV) else o[0]
        if (o[0] != Lang.TH) switchKeyboard(c, before)
        if (o[1] == "1" && o[0] != Lang.TH && on.size > 1) Lang.setEnabled(c, on.filter { it != Lang.TH })
    }

    /** The keyboard writes Thai while the course is open. */
    fun takeKeyboard(c: Context) {
        val before = Lang.current(c)
        var added = false
        if (Lang.TH !in Lang.enabled(c)) { Lang.setEnabled(c, Lang.enabled(c) + Lang.TH); added = true }
        if (prefs(c).getString(OPEN_KEY, null) == null)
            prefs(c).edit().putString(OPEN_KEY, before + "|" + (if (added) "1" else "")).apply()
        switchKeyboard(c, Lang.TH)
    }

    /** In the screen's language first, then the right wheel's, then English. */
    fun meaning(c: Context, word: String): String {
        for (to in listOf(AppCtx.uiCode, Sets.target(c, Lang.TH), "en"))
            Sets.live(c, Lang.TH, word, "", to)?.let { return it }
        return ""
    }

    fun done(s: State, t: Target, stage: Int) =
        ((if (t.word) s.zrobione else s.klawisze)[stage.toString()] ?: emptyList<String>()).contains(t.text)

    fun stageDone(c: Context, s: State, i: Int) = targets(c, thai[i]).all { done(s, it, i) }

    /** The words typed in one stage: what a review of that lesson goes through. */
    fun typedWords(s: State, i: Int): List<String> =
        thai.getOrNull(i)?.words?.filter { (s.zrobione[i.toString()] ?: emptyList<String>()).contains(it) } ?: emptyList()

    /** A sign alone as shown: one that sits on a letter gets a no-break space. */
    fun shown(sign: String) = if (isMark(sign)) " " + sign else sign

    /** What was typed, without spaces and carriers, as code points. */
    fun clean(s: String): IntArray =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC).codePoints()
            .filter { !Character.isWhitespace(it) && it != 0x200B && it != 0x25CC }.toArray()
}
