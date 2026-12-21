package com.radoslove.interslavic

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/*
 * The app's first tab: write, see the text in the language's other alphabets,
 * translate it word by word, copy, hear it. The twin of iOS `TryView.swift`
 * (1.0 (5), 261205); decisions with reasons in docs/APP_DESIGN.md.
 * The screen is rebuilt on every change of language; what has to live across
 * that (the last translation, the undo stacks, the pronunciation shown) is kept
 * in the variables below.
 */

/** The try box's text across a language switch (the screen is rebuilt);
 *  a translation keeps its greyed untranslated words. */
internal var tryKeptText: CharSequence? = null

/** The box gets the cursor and the keyboard back after a rebuild even when it
 *  is empty: the keyboard switched language with the space bar and must stay
 *  open under the finger (261221, a26: it closed and the next slide missed). */
internal var tryRefocus = false
/** Where the cursor stood when the keyboard switched language. */
internal var tryKeptSel = -1
/** The screen language the try tab was built in. */
internal var tryBuiltUi: String? = null

/** Reads the try box; set when the tab is built. */
internal var tryText: () -> String = { "" }

/** What the try tab was built for (languages, current one, its script). */
internal var tryBuiltSig: String? = null

internal fun SetupActivity.trySig(): String {
    val cur = Lang.current(this)
    return Lang.enabled(this).sorted().joinToString(",") + "|" + cur + "|" + Script.chosen(this, cur)
}

/** The last translation in the box, from [from] ([before], written in
 *  [script]) into [to] ([after]): turned back exactly, and the start of a
 *  chain of languages (pl -> th -> es -> cs is pl -> cs, owner 261203). */
internal data class TryTurn(val from: String, val before: CharSequence, val to: String, val after: String,
    val script: Script.Mode)
internal var tryTurn: TryTurn? = null

/** Words of the last translation (lowercase) -> the word they came from. */
internal var tryPairs: Map<String, String> = emptyMap()
internal var tryPairsLang: String? = null

/** Called when the keyboard switches language while this screen is open. */
internal var tryFollow: ((String) -> Unit)? = null
internal var trySwitching = false

/** Switches the write tab to a language as its row does (translating the box). */
internal var tryGo: ((String) -> Unit)? = null

/** The script the keyboard switched to (its key next to 🌐). */
internal var tryScriptFollow: ((Script.Mode) -> Unit)? = null

/** The word-by-word translation in the write box (Wiktionary). */
internal const val TRY_TRANSLATE = true

/** The box's text in its language's own alphabet, and what the box showed
 *  after the last change of alphabet: runes and Morse do not read back
 *  exactly (Norwegian `hav` came back as `hau`), so every next alphabet is
 *  written from the native text while the box is untouched (iOS `written`). */
private var tryWritten: Triple<String, String, String>? = null

/** The pronunciation the box shows (IPA or Thai with tones) and the text as written. */
private var tryPron: Choice? = null
private var tryIpaBefore: String? = null

/** Back and forward over what the chips, ✕ and a translation did to the box. */
private data class TrySnap(val text: String, val lang: String, val script: Script.Mode)
private val tryUndo = ArrayList<TrySnap>()
private val tryRedo = ArrayList<TrySnap>()
private var tryPrev: TrySnap? = null
private var tryRestoring = false

/** Builds the try tab into [root]. */
internal fun SetupActivity.buildTryTab(root: LinearLayout) {
    tryGo = null
    tryFollow = null
    tryScriptFollow = null
    Speak.init(this)
    val d = resources.displayMetrics.density
    val lang = Lang.current(this)
    val tryBox = android.widget.EditText(this)
    addLanguageRow(root, tryBox)
    val frame = FrameLayout(this)
    root.addView(frame)
    frame.addView(tryBox.apply {
        hint = t("try_hint")
        textSize = 20f
        GlagFont.get(context)?.let { typeface = it }
        minLines = 4
        maxLines = 10
        gravity = Gravity.TOP or Gravity.START
        setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 14 * d
            setColor(col("#F4F7F9", "#263238"))
            setStroke((2 * d).toInt(), col("#4F7FA8", "#7FA8CF"))
        }
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    // The speaker stands before the text, ✕ alone at the far end (owner 261205:
    // side by side ✕ was hit in place of the speaker). A finger's worth, 44 dp.
    fun corner(label: String, g: Int, onTap: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 20f
        setTextColor(cGloss)
        gravity = Gravity.CENTER
        setOnClickListener { onTap() }
    }.also { frame.addView(it, FrameLayout.LayoutParams((44 * d).toInt(), (44 * d).toInt(), g)) }
    val speak = corner("🔊", Gravity.TOP or Gravity.START) {
        // Heard as written, whatever pronunciation the box shows (owner 261205).
        val plain = boxNative(tryIpaBefore ?: tryBox.text.toString(), Script.chosen(this, lang), lang)
        Speak.say(plain, lang)
    }
    val clear = corner("⊗", Gravity.TOP or Gravity.END) {
        tryBox.setText("")
        tryTurn = null; tryPairs = emptyMap(); tryPairsLang = null
    }
    lateinit var undoRow: LinearLayout
    fun restore(s: TrySnap) {
        tryPron = null; tryIpaBefore = null
        tryTurn = null; tryWritten = null; tryPairs = emptyMap(); tryPairsLang = null
        Script.setMode(this, s.lang, s.script)
        tryPrev = s
        if (s.lang != lang) {
            trySwitching = true
            tryKeptText = s.text
            Course.switchKeyboard(this, s.lang)
            recreate()
            return
        }
        tryRestoring = s.text != tryBox.text.toString()
        tryBox.setText(s.text)
        tryBox.setSelection(tryBox.text?.length ?: 0)
    }
    fun undo() { val s = tryUndo.removeLastOrNull() ?: return; tryRedo.add(TrySnap(tryBox.text.toString(), lang, Script.chosen(this, lang))); restore(s) }
    fun redo() { val s = tryRedo.removeLastOrNull() ?: return; tryUndo.add(TrySnap(tryBox.text.toString(), lang, Script.chosen(this, lang))); restore(s) }
    // An emptied box offers its text back where ✕ stood: the row of arrows
    // below is under the keyboard (owner 261205).
    val back = corner("↶", Gravity.TOP or Gravity.END) { undo() }
    fun corners() {
        val empty = tryBox.text.isNullOrEmpty()
        val canSpeak = !empty && Speak.can(lang)
        speak.visibility = if (canSpeak) View.VISIBLE else View.GONE
        clear.visibility = if (empty) View.GONE else View.VISIBLE
        back.visibility = if (empty && tryUndo.isNotEmpty()) View.VISIBLE else View.GONE
        tryBox.setPadding(((if (canSpeak) 44 else 14) * d).toInt(), (12 * d).toInt(),
            ((if (empty) 14 else 44) * d).toInt(), (12 * d).toInt())
        undoRow.visibility = if (tryUndo.isNotEmpty() || tryRedo.isNotEmpty()) View.VISIBLE else View.GONE
    }
    // Back and forward (owner 261203); letter by letter is the keyboard's own ⌫.
    undoRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for ((label, f) in listOf("↶" to { undo() }, "↷" to { redo() })) addView(Button(this@buildTryTab).apply {
            text = label; textSize = 20f; isAllCaps = false; narrow(this); background = null; setTextColor(cGloss)
            setOnClickListener { f() }
        })
    }
    root.addView(undoRow)
    // Thai in Latin letters or IPA: what the five tone marks mean, without words.
    if (lang == Lang.TH && tryPron != null) root.addView(TextView(this).apply {
        text = "a –   à ↓   â ↘   á ↑   ǎ ↗"; textSize = 13f; setTextColor(cGloss)
    })
    // Attribution the licence asks for, under the box the translation lands in.
    if (TRY_TRANSLATE && glossReach(lang).isNotEmpty()) root.addView(TextView(this).apply {
        text = "Wiktionary · CC BY-SA 4.0"
        textSize = 11f
        setTextColor(cGloss)
        setPadding(0, (2 * d).toInt(), 0, 0)
    })
    addScriptRow(root, tryBox, root.indexOfChild(frame))

    val kept = tryKeptText?.takeIf { it.isNotEmpty() }
    if (kept != null || tryRefocus) {
        if (kept != null) tryBox.setText(kept)
        val n = tryBox.text?.length ?: 0
        tryBox.setSelection(if (tryKeptSel in 0..n) tryKeptSel else n)
        tryBox.requestFocus()
        val imm = getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        tryBox.post { imm.showSoftInput(tryBox, 0) }
        tryBox.postDelayed({ if (tryBox.hasFocus()) imm.showSoftInput(tryBox, 0) }, 250)
    }
    tryKeptText = null
    tryRefocus = false
    tryKeptSel = -1
    // A change larger than one letter (a chip, ✕, a translation) puts the
    // state before it on the stack.
    tryBox.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) {
            val now = TrySnap(s?.toString().orEmpty(), lang, Script.chosen(this@buildTryTab, lang))
            val p = tryPrev
            tryPrev = now
            if (tryRestoring) { tryRestoring = false; corners(); return }
            if (p != null && p != now && p.text.isNotEmpty() &&
                (p.lang != now.lang || p.script != now.script || kotlin.math.abs(now.text.length - p.text.length) > 1)) {
                tryUndo.add(p); tryRedo.clear()
                if (tryUndo.size > 50) tryUndo.removeAt(0)
            }
            corners()
        }
    })
    if (tryPrev == null || tryPrev?.lang != lang) tryPrev = TrySnap(tryBox.text.toString(), lang, Script.chosen(this, lang))
    corners()
    tryText = { tryBox.text?.toString().orEmpty() }
    tryBuiltSig = trySig()
    tryBuiltUi = Ui.current(this)
    trySwitching = false
    // The gloss tables load once, in the background, before the first tap.
    Thread { if (Gloss.has(this, lang)) Gloss.table(this, lang); Gloss.table(this, Lang.PL) }.start()
}

/** The languages [from]'s text can be translated into: Polish into the
 *  languages of its Wiktionary, the others into Polish and through it. */
internal fun SetupActivity.glossReach(from: String): List<String> = when {
    from == Lang.PL -> Gloss.targets(this, Lang.PL)
    !Gloss.has(this, from) -> emptyList()
    else -> (Gloss.targets(this, Lang.PL) + Lang.PL).filter { it != from }
}

/** The alphabet a language's gloss entries are written in. */
private fun glossForm(lang: String) =
    if (lang == Lang.SR) Script.Mode.CYRILLIC else Script.offered(lang).first()

/** Box text written in [m] of [lang] -> [lang]'s own alphabet (Latin for a
 *  Latin language: Glagolitic and Cyrillic read back). Decoded only when the
 *  text IS in that script (iOS `toNative`). */
internal fun boxNative(s: String, m: Script.Mode, lang: String): String {
    if (lang == Lang.TH) return s
    val own = Script.offered(lang).first()
    return when {
        m == Script.Mode.MORSE -> if (s.any { it.isLetter() }) s else Morse.decode(s, lang)
        Script.runeRow(m) != null -> if (s.any { it.code in 0x16A0..0x16FF }) Runes.decodeLossy(s, Script.runeRow(m)!!) else s
        own == Script.Mode.LATIN -> Script.back(Script.back(s, Script.Mode.GLAGOLITIC, lang), Script.Mode.CYRILLIC, lang)
        m == own -> s
        else -> Script.convert(Script.back(s, Script.Mode.GLAGOLITIC, lang), own, lang)
    }
}

/** [lang]'s own alphabet -> [m]. */
internal fun boxFrom(s: String, m: Script.Mode, lang: String): String {
    if (lang == Lang.TH) return s
    val own = Script.offered(lang).first()
    return when {
        m == Script.Mode.MORSE -> Morse.encode(s, lang)
        Script.runeRow(m) != null -> Runes.encode(s, Script.runeRow(m)!!)
        m == own -> s
        else -> Script.convert(if (own == Script.Mode.LATIN) s else Script.back(s, own, lang), m, lang)
    }
}

/** Thai is written without spaces: a run that is no entry is cut into the
 *  longest entries, left to right, a space between them (iOS `cutThai`). */
private fun cutThai(text: String, table: Map<String, String>): String {
    val out = StringBuilder()
    val run = StringBuilder()
    fun flush() {
        if (run.isEmpty()) return
        val r = run.toString()
        run.clear()
        if (table[r] != null) { out.append(r); return }
        val parts = ArrayList<String>()
        val rest = StringBuilder()
        var i = 0
        while (i < r.length) {
            var n = minOf(r.length - i, 12)
            var hit = false
            while (n >= 1) {
                val piece = r.substring(i, i + n)
                // One sign alone is a word only next to another word.
                if (table[piece] != null && (n > 1)) {
                    if (rest.isNotEmpty()) { parts.add(rest.toString()); rest.clear() }
                    parts.add(piece); i += n; hit = true
                    break
                }
                n--
            }
            if (!hit) { rest.append(r[i]); i++ }
        }
        if (rest.isNotEmpty()) parts.add(rest.toString())
        out.append(parts.joinToString(" "))
    }
    for (c in text) if (ThaiRoman.isThai(c)) run.append(c) else { flush(); out.append(c) }
    flush()
    return out.toString()
}

/** [text] (in script [script] of [from]) translated word by word into [to], in
 *  [to]'s script. Words with no gloss stay as typed, greyed while the script
 *  shows them as they are. Sets [tryPairs]; null when no word was found. */
internal fun SetupActivity.translateBox(text: String, from: String, to: String,
                                        script: Script.Mode = Script.chosen(this, from)): Pair<CharSequence, Int> {
    val native = boxNative(text, script, from)
    if (to !in glossReach(from)) {
        // No gloss (Interslavic): the words stay as typed. Only a code of
        // letters (Latin, Morse, runes) follows the new language (owner 261127).
        tryPairs = emptyMap(); tryPairsLang = null
        val latin = if (Script.offered(from).first() == Script.Mode.LATIN) native else Script.back(native, Script.offered(from).first(), from)
        val m = Script.chosen(this, to)
        return (if (m == Script.Mode.LATIN || m == Script.Mode.MORSE || Script.runeRow(m) != null)
            boxFrom(latin, m, to) else latin) to -1
    }
    var src = if (from == Lang.SR) Script.convert(native, Script.Mode.CYRILLIC, Lang.SR) else native
    val direct = from == Lang.PL || to == Lang.PL
    val tPl = Gloss.table(this, Lang.PL)
    val tFrom = if (from != Lang.PL) Gloss.table(this, from) else tPl
    if (from == Lang.TH) src = cutThai(src, tFrom)
    // Words as Gloss cuts them: `м’ясо` is one word, not `м` + `ясо` (261210).
    if (from == Lang.PL && to != Lang.PL && Gloss.has(this, to)) Gloss.back(this, to)
    val words = Gloss.words(src, from) { w ->
        (if (direct) Gloss.word(tFrom, w, from, to) else if (w.length > 1) Gloss.through(this, from, w, to) else null) != null }
    val pieces: List<Pair<String, Boolean>> = if (direct) Gloss.pieces(tFrom, src, from, to) else {
        // Word by word, so the TYPED word stays when the Polish entry has no
        // word in [to] (owner 261203: `a` came out as a Polish definition);
        // a single letter is not a word to translate.
        val out = ArrayList<Pair<String, Boolean>>()
        var last = 0
        for ((at, w) in words) {
            if (at > last) out.add(src.substring(last, at) to true)
            val g = if (w.length > 1) Gloss.through(this, from, w, to) else null
            out.add(if (g == null) w to false
                else (if (w[0].isUpperCase() && from != Lang.DE) g.replaceFirstChar { it.uppercaseChar() } else g) to true)
            last = at + w.length
        }
        if (last < src.length) out.add(src.substring(last) to true)
        out
    }
    val pairs = HashMap<String, String>()
    for ((_, w) in words) {
        val g = if (direct) Gloss.word(tFrom, w, from, to) else if (w.length > 1) Gloss.through(this, from, w, to) else null
        if (g == null) continue
        val typed0 = if (from == Lang.DE) w else w.lowercase()
        val typed = if (from == Lang.SR) Script.back(typed0, Script.Mode.CYRILLIC, Lang.SR) else typed0
        pairs.putIfAbsent(g.lowercase(), typed)
        if (to == Lang.SR) pairs.putIfAbsent(Script.back(g, Script.Mode.CYRILLIC, Lang.SR).lowercase(), typed)
    }
    tryPairs = pairs; tryPairsLang = to
    val joined = pieces.joinToString("") { it.first }
    val toNative = if (to == Lang.SR) Script.back(joined, Script.Mode.CYRILLIC, Lang.SR) else joined
    val m = Script.chosen(this, to)
    if (m != Script.offered(to).first() || to == Lang.SR) return boxFrom(toNative, m, to) to pairs.size
    val sb = android.text.SpannableStringBuilder()
    for ((piece, known) in pieces) {
        val a = sb.length
        sb.append(piece)
        if (!known) sb.setSpan(android.text.style.ForegroundColorSpan(cGloss), a, sb.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    return sb to pairs.size
}

internal fun SetupActivity.narrow(b: Button) {
    val d = resources.displayMetrics.density
    b.minWidth = 0
    b.minimumWidth = 0
    b.setPadding((14 * d).toInt(), b.paddingTop, (14 * d).toInt(), b.paddingBottom)
}

/** Every language of the app, alphabetical with Interslavic among the rest
 *  (owner 261121); a tap translates the text and switches the keyboard. */
internal fun SetupActivity.addLanguageRow(root: LinearLayout, box: android.widget.EditText) {
    val on = Lang.enabled(this)
    val cur = Lang.current(this)
    val all = (Lang.ALL + Lang.TH).filter { it != Lang.ISC || Lang.MAIN == Lang.ISC }.distinct().sorted()
    val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    /** [l] chosen here: the text is translated and the keyboard switches. */
    fun go(l: String) {
        val from = cur
        if (l == from) return
        tryFollow = null
        trySwitching = true
        // Back from the pronunciation to the text as written.
        val typed = tryIpaBefore ?: box.text?.toString().orEmpty()
        tryPron = null; tryIpaBefore = null
        val turn = tryTurn
        val fromScript = Script.chosen(this, from)
        // A chain is translated from where it STARTED while the text is still
        // the last translation untouched (owner 261203).
        val chain = turn?.takeIf { it.to == from && it.after == typed }
        val srcLang = chain?.from ?: from
        val srcText = chain?.before?.toString() ?: typed
        val srcScript = chain?.script ?: fromScript
        var found = 0
        val result: CharSequence = when {
            // Back to the language just translated from: the original comes
            // back, in the alphabet chosen for it now.
            turn != null && turn.to == from && turn.from == l && turn.after == typed -> {
                val now = Script.chosen(this, l)
                if (now == turn.script) turn.before
                else boxFrom(boxNative(turn.before.toString(), turn.script, l), now, l)
            }
            typed.isBlank() -> ""
            else -> translateBox(srcText, srcLang, l, srcScript).also { found = it.second }.first
        }
        tryWritten = null
        tryTurn = if (typed.isBlank()) null else TryTurn(srcLang, srcText, l, result.toString(), srcScript)
        // A language tapped here is a GUEST on the keyboard: it leaves when the
        // box goes on to another one; one ticked by hand is never taken off (owner 261205).
        val prefs = getSharedPreferences("isv_collector", android.content.Context.MODE_PRIVATE)
        val list = Lang.enabled(this).toMutableList()
        prefs.getString("try_guest_lang", null)?.let { guest ->
            if (guest != l) { list.remove(guest); prefs.edit().remove("try_guest_lang").apply() }
        }
        if (l !in list) { list.add(l); prefs.edit().putString("try_guest_lang", l).apply() }
        if (list.toSet() != Lang.enabled(this).toSet()) Lang.setEnabled(this, list)
        Course.switchKeyboard(this, l)
        // Not one word found: said, instead of a tap that seems to do nothing.
        if (found == 0 && typed.isNotBlank() && turn?.from != l) toast("∅ ${l.uppercase()}")
        tryKeptText = result
        recreate()
    }
    // The keyboard switched by itself (space bar, 🌐): the words are not
    // translated behind the user's back, but Glagolitic or Cyrillic left in the
    // box of a language written in Latin letters is read back (iOS `adopt`).
    tryFollow = { now ->
        trySwitching = true
        var text = box.text?.toString().orEmpty()
        val hasOther = text.any { it.code in 0x2C00..0x2C5F || it.code in 0x0400..0x04FF }
        if (text.isNotEmpty() && hasOther && Script.offered(now).first() == Script.Mode.LATIN &&
            Script.Mode.GLAGOLITIC !in Script.choices(now)) {
            val latin = Script.back(Script.back(text, Script.Mode.GLAGOLITIC, cur), Script.Mode.CYRILLIC, cur)
            text = boxFrom(latin, Script.chosen(this, now), now)
        }
        tryTurn = null; tryWritten = null; tryPron = null; tryIpaBefore = null
        tryKeptText = text
        tryRefocus = box.hasFocus()
        tryKeptSel = if (text == box.text?.toString()) box.selectionStart else -1
        // The screen keeps its language: only this tab is built again, and the
        // new box takes the focus at once, so the keyboard never closes. A new
        // screen language needs the whole screen rebuilt (texts of every tab).
        if (Ui.current(this) == tryBuiltUi) {
            root.removeAllViews()
            buildTryTab(root)
        } else recreate()
    }
    tryGo = { go(it) }
    /** Long press: off the keyboard; not the language written in, not the last one. */
    fun drop(l: String) {
        val list = Lang.enabled(this)
        if (l !in list || l == cur || list.size < 2) return
        Lang.setEnabled(this, list - l)
        toast("⌨ − ${l.uppercase()}")
        tryKeptText = box.text
        recreate()
    }
    for (l in all) chips.addView(Button(this).apply {
        text = l.uppercase()
        isAllCaps = false
        narrow(this)
        textSize = 16f
        alpha = if (l == cur) 1f else if (l in on) 0.75f else 0.4f
        if (l == cur) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setOnClickListener { go(l) }
        setOnLongClickListener { drop(l); true }
    })
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val scroll = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) }
    row.addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(Button(this).apply {
        text = "⧉"
        textSize = 18f
        narrow(this)
        setOnClickListener {
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Interslove", box.text?.toString().orEmpty()))
            toast("✓ ${cur.uppercase()}")
        }
    })
    root.addView(row)
    scroll.post {
        for (i in 0 until chips.childCount) {
            val v = chips.getChildAt(i)
            if (v is Button && v.text.toString() == cur.uppercase()) {
                scroll.scrollTo(maxOf(0, v.left - scroll.width / 3), 0)
                break
            }
        }
    }
}

/**
 * The scripts the language is written in, and IPA (owner 261205, in place of
 * 261129's every chip within reach); with Thai: Thai and its two readings.
 * A script chip turns the text in the box into it; IPA and àâá show how the
 * text is pronounced, tapped again (or any other chip) the text comes back.
 */
internal fun SetupActivity.addScriptRow(root: LinearLayout, box: android.widget.EditText, at: Int) {
    val lang = Lang.current(this)
    val own = Script.choices(lang)
    val six = listOf(Script.Mode.LATIN, Script.Mode.CYRILLIC, Script.Mode.GLAGOLITIC,
        Script.Mode.RUNES_E, Script.Mode.RUNES_B, Script.Mode.RUNES_A, Script.Mode.RUNES_F, Script.Mode.MORSE)
    val chips: List<Choice> = if (lang == Lang.TH) listOf(Choice.THAI, Choice.TONES, Choice.IPA)
        else (if (lang == Lang.SLA) six else six.filter { it in own }).map { Choice.of(it) } + Choice.IPA
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val buttons = ArrayList<Button>()
    /** Proto-Slavic is Latin, its first mode is the keyboard's "Cyrillic" table: shown as ABC. */
    fun face(m: Script.Mode): Choice = when {
        lang == Lang.TH -> Choice.THAI
        lang == Lang.SLA && m == Script.Mode.CYRILLIC -> Choice.LATIN
        else -> Choice.of(m)
    }
    var shown = Script.chosen(this, lang)
    fun mark() {
        val on = tryPron ?: face(shown)
        for ((i, b) in buttons.withIndex()) {
            val c = chips[i]
            b.alpha = if (c == on) 1f else 0.55f
            b.setTypeface(android.graphics.Typeface.DEFAULT, if (c == on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }
    /** The whole box from alphabet [old] into [to], from the native text kept. */
    fun rewrite(old: Script.Mode, to: Script.Mode) {
        val before = box.text?.toString().orEmpty()
        val native = tryWritten?.takeIf { it.first == lang && it.third == before }?.second ?: boxNative(before, old, lang)
        val out = boxFrom(native, to, lang)
        tryWritten = Triple(lang, native, out)
        shown = to
        box.setText(out)
        box.setSelection(box.text?.length ?: 0)
        val t = tryTurn
        tryTurn = if (t != null && t.to == lang && t.after == before) t.copy(after = out) else null
        mark()
    }
    fun leavePron() {
        tryIpaBefore?.let { box.setText(it); box.setSelection(box.text?.length ?: 0) }
        tryIpaBefore = null; tryPron = null
    }
    tryScriptFollow = { m ->
        if (m != shown) {
            val old = shown
            if (box.text.isNullOrEmpty()) { shown = m; mark() } else rewrite(old, m)
        }
    }
    for (c in chips) buttons.add(Button(this).apply {
        text = c.name
        isAllCaps = false
        textSize = 16f
        narrow(this)
        setOnClickListener {
            if (c == Choice.IPA || c == Choice.TONES) {
                val same = tryPron == c
                leavePron()
                val text = box.text?.toString().orEmpty()
                if (!same && text.isNotEmpty()) {
                    tryIpaBefore = text
                    tryPron = c
                    val plain = boxNative(text, Script.chosen(this@addScriptRow, lang), lang)
                    box.setText(if (c == Choice.IPA) Ipa.convert(plain, lang) else ThaiRoman.convert(plain))
                    box.setSelection(box.text?.length ?: 0)
                }
                mark()
                // The tone legend shows under the box with Thai.
                if (lang == Lang.TH) { tryKeptText = box.text; recreate() }
                return@setOnClickListener
            }
            leavePron()
            if (c == Choice.THAI) { mark(); return@setOnClickListener }
            var m = c.mode!!
            if (lang == Lang.SLA) {
                if (m == Script.Mode.CYRILLIC) { otherScript(m, lang); return@setOnClickListener }
                if (m == Script.Mode.LATIN) m = Script.Mode.CYRILLIC
            }
            if (m !in own) { otherScript(m, lang); return@setOnClickListener }
            val old = shown
            // The alphabet already on, tapped again: back to the language's own.
            val to = if (m == old) own.first() else m
            if (to == old) { mark(); return@setOnClickListener }
            rewrite(old, to)
            trySwitching = true
            try { Script.setMode(this@addScriptRow, lang, to) } finally { trySwitching = false }
            ImeService.running?.rebuildView(false)
        }
        row.addView(this)
    })
    mark()
    root.addView(android.widget.HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(row)
    }, at)
}

/** Alphabet [m], which [lang] is not written in: to a language that has it. */
private fun SetupActivity.otherScript(m: Script.Mode, lang: String) {
    val has = Lang.ALL.filter { it != lang && m in Script.choices(it) }
    if (has.isEmpty()) return
    val on = Lang.enabled(this).sortedWith(compareBy({ it != Lang.ISV }, { it }))
    val reach = glossReach(lang)
    fun added(l: String) = Script.offered(l).first() != m
    val to = on.firstOrNull { it in has && added(it) && it in reach }
        ?: (if (tryText().isBlank()) null else on.firstOrNull { it in has && it in reach }
            ?: Lang.BG.takeIf { m == Script.Mode.CYRILLIC && it in has && it in reach })
        ?: on.firstOrNull { it in has && added(it) }
        ?: on.firstOrNull { it in has }
        ?: (if (Lang.ISV in has) Lang.ISV else has.sorted().first())
    Script.setMode(this, to, m)
    val go = tryGo
    if (go != null) { go(to); return }
    if (to !in on) Lang.setEnabled(this, Lang.enabled(this) + to)
    Course.switchKeyboard(this, to)
    tryKeptText = tryText()
    recreate()
}
