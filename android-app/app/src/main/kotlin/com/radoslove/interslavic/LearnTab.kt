package com.radoslove.interslavic

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView

/*
 * The app's learning tab: flashcards with spaced repetition - the twin of iOS
 * `LearnView.swift` (1.0 (5), 261205). Three things to learn, chosen in one
 * row: words of a language (two wheels: the language learned -> the language
 * of the answers), alphabets (two wheels of scripts, IPA and Thai by sound),
 * and typing a script on the keyboard (the Thai course, `TypingCourse.kt`).
 * Storage and schedule: Learn.kt. Decisions with their reasons: docs/APP_DESIGN.md.
 */

/** Rebuilds the tab; set when the tab is built. */
internal var learnRefresh: () -> Unit = {}

/** Category filter: null = all, "" = cards without a category. */
private var learnFilter: String? = null

/** The running pass: cards left, whether the shown one is turned over. */
private var learnQueue: MutableList<Learn.Card>? = null
private var learnRevealed = false
private var learnJustDone = false
private var learnStudy = false
private var learnPassTotal = 0
/** The card whose hint is open (by key: the next card starts closed). */
private var learnHintFor: String? = null
/** Ends the running pass on the system Back key; true = it was ended. */
internal var learnBack: (() -> Boolean)? = null

/*
 * Pacing inside one pass (iOS `LearnView`): the cards not shown yet wait in
 * [learnQueue]; the ones met wait in [learnLine], each put back a few places
 * after its grade. "Know" ends a card's pass. Nothing blocks.
 */
private val learnLine = ArrayList<Learn.Card>()
private val learnFirstGrade = HashMap<String, Int>()
private val learnMisses = HashMap<String, Int>()
private val learnRecent = ArrayList<Int>()
private var learnSinceNew = 0
private var learnCurrent: Learn.Card? = null

/** The last grade, to take it back once (iOS `LearnView.Undo`). */
private class LearnUndo(
    val cards: List<Learn.Card>, val known: Set<String>, val current: Learn.Card,
    val queue: List<Learn.Card>, val line: List<Learn.Card>,
    val firstGrade: Map<String, Int>, val misses: Map<String, Int>, val recent: List<Int>,
    val sinceNew: Int, val study: Boolean, val total: Int, val filter: String?,
)
private var learnUndo: LearnUndo? = null
private const val PACE_LEARNING = 3
private const val PACE_EVERY = 8
private const val PACE_SLOWER = 4
private const val PACE_BACK_0 = 2
private const val PACE_BACK_1 = 5
private const val PACE_REST = 4
/** Morse taught by families: dots, dashes, a dash added, their mirrors, the rest. */
private const val MORSE_ORDER = "eishtmoauvndbwgkrjpzqcylfx"

private fun learnKey(c: Learn.Card) = c.lang + "\t" + c.word
private fun isAlphabet(c: Learn.Card) = c.cat.contains(" → ")
private fun isAlphaFilter(f: String?) = f != null && (f == ALL_ALPHA || f.contains(" → "))
/** One sign with one answer is one card to the learner, whatever language it
 *  was taken under (Morse `··` = i in isv, nb, es...). */
private fun learnOnce(cards: List<Learn.Card>) = cards.distinctBy {
    if (isAlphabet(it)) "a\t${it.word}\t${it.tr}" else "w\t${it.lang}\t${it.word}"
}

/** The script word cards are shown in (null = the language's own), to practise reading. */
private var learnScript: Script.Mode? = null
private var learnShowWords = false
private var learnShowMine = false
private var learnShowLetters = false
/** The two alphabet wheels, by the script's name. */
private var learnAlphaFrom: String? = null
private var learnAlphaTo: String? = null
private const val ALL_ALPHA = "\u0001alphabets"
/** The letters of the alphabets come from Interslavic, written in Latin,
 *  Cyrillic and Glagolitic alike. */
private const val ALPHA_SRC = Lang.ISV

/** Glosses already looked up ("" = none), "lang\tword" -> gloss. */
private val learnGlosses = HashMap<String, String>()
/** Cards whose stored answer is the dictionary's word in another language. */
private val learnStale = HashSet<String>()
private var learnLooking = false

internal fun SetupActivity.buildLearnTab(root: LinearLayout) {
    val d = resources.displayMetrics.density
    val ui = Ui.current(this)
    val prefs = getSharedPreferences("isv_collector", android.content.Context.MODE_PRIVATE)
    Speak.init(this) { runOnUiThread { learnRefresh() } }
    // Colour only where there is something to press or a state to read (owner 261127).
    val cAccent = Color.parseColor("#3A66D9")
    val cCount = col("#8A6D00", "#F5C400")
    val cMuted = col("#5F6B73", "#8A99A1")
    val cEdge = col("#7D8C96", "#5F6B73")
    val cSurface = col("#ECEFF1", "#262A2E")
    fun look(b: Button, fill: Int, edge: Int, width: Float, ink: Int) {
        b.background = InsetDrawable(GradientDrawable().apply {
            cornerRadius = 18 * d
            setColor(fill)
            if (width > 0) setStroke((width * d).toInt(), edge)
        }, (3 * d).toInt(), (4 * d).toInt(), (3 * d).toInt(), (4 * d).toInt())
        b.setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        b.setTextColor(ink)
        b.stateListAnimator = null
        b.alpha = if (b.isEnabled) 1f else 0.4f
    }
    fun plain(b: Button, edge: Int = cEdge, ink: Int = cText) = look(b, cSurface, edge, 1f, ink)
    fun accent(b: Button) = if (b.isEnabled) look(b, cAccent, cAccent, 0f, Color.WHITE) else plain(b)
    fun chosen(b: Button) = look(b, col("#DCE5FB", "#2A3550"), cAccent, 2f, col("#2F57C4", "#AFC4FF"))
    fun tile(v: View) {
        v.background = GradientDrawable().apply {
            cornerRadius = 14 * d
            setColor(cSurface)
            setStroke((1 * d).toInt(), cEdge)
        }
    }
    fun counts(all: List<Learn.Card>): CharSequence = SpannableStringBuilder().apply {
        val cards = learnOnce(all)
        val due = Learn.due(cards).size.toString()
        append(due)
        setSpan(ForegroundColorSpan(cCount), 0, due.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(StyleSpan(Typeface.BOLD), 0, due.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append(" / ${cards.size}")
    }
    fun small(s: String, size: Float = 13.5f) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(cMuted)
        setPadding(0, 4, 0, 8)
    }
    fun centered(s: CharSequence, size: Float, color: Int = cText, face: Typeface? = null, style: Int = Typeface.NORMAL) =
        TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color)
            gravity = Gravity.CENTER_HORIZONTAL
            if (face != null || style != Typeface.NORMAL) setTypeface(face ?: typeface, style)
        }
    lateinit var refresh: () -> Unit

    // ---- state read in reload() ----
    var allCards: List<Learn.Card> = emptyList()
    var cards: List<Learn.Card> = emptyList()
    var mine: List<String> = emptyList()
    var thaiOpen: Set<String>? = Course.openSigns(this)
    var course = Course.load(this)
    fun alphaMode() = prefs.getBoolean("learn_alpha_mode", false)
    fun typingMode() = prefs.getBoolean("learn_typing_mode", false)
    /** The language being learned; its own choice, not the keyboard's (iOS `learn_lang`). */
    fun lang(): String = prefs.getString("learn_lang", null)?.takeIf { it in Lang.ALL } ?: Lang.current(this)
    fun target(l: String = lang()) = Sets.target(this, l)
    /** The cache key of a looked-up answer: the language of the answers is part
     *  of it, or an answer looked up for another right wheel came back (owner
     *  261206: Czech `koupelna` for English under Thai). */
    fun gk(l: String, w: String) = "$l\t$w\t${target(l)}"
    fun uiNow() = Ui.current(this)
    fun topic(c: Learn.Card) = Sets.titleNow(this, c.cat, uiNow())
    fun ownTr(): Set<String> = prefs.getStringSet("learn_own_tr", emptySet()) ?: emptySet()

    /** A language's name for a wheel, in the screen's language, one word. */
    fun short(l: String): String {
        if (l == Lang.TH) {
            val loc = java.util.Locale.forLanguageTag(AppCtx.uiCode.let { if (it == Lang.ISV) "en" else it })
            return java.util.Locale("th").getDisplayLanguage(loc).replaceFirstChar { it.uppercase() }
        }
        val n = Ui.langName(ui, l)
        val s = if (n.endsWith(")") && "(" in n) n.substringAfterLast("(").removeSuffix(")") else n
        // "Norwegian", while there is one Norwegian here (owner 261205).
        val t = if (l == Lang.NB) s.replace(Regex("\\s*(bokmål|Bokmål)"), "") else s
        return t.replaceFirstChar { it.uppercase() }
    }

    /** The card's answer: a set's word in the language of the right wheel NOW,
     *  a Thai or IPA sign by sound, the learner's own translation, else the
     *  dictionary's (iOS `trOf`). */
    fun trOf(l: String, word: String, own: String = ""): String? {
        Sets.live(this, l, word, own, target(l))?.let { return it }
        Thai.answer(word, own)?.let { return it }
        if (l == ALPHA_SRC) Ipa.answer(word, own)?.let { return it.ifEmpty { null } }
        val k = gk(l, word)
        // A stored answer that is the dictionary's word in another language
        // (taken while another language stood on the right wheel) never stands
        // in for the one chosen now, even when the dictionary has none in it:
        // the card is then answerless (owner 261206: Czech `koupelna` under
        // English -> Thai). iOS still falls back to the old answer there.
        if (own.isNotEmpty() && !Sets.given(this, l, word, own) && k !in learnStale) return own
        return learnGlosses[k]?.takeIf { it.isNotEmpty() }
    }

    /** Look up every gloss not looked up yet, once, off the UI thread; a stored
     *  answer that is the dictionary's word in another language is stale. */
    fun lookUp() {
        val own = cards.filter { !isAlphabet(it) && it.tr.isNotEmpty() }.associate { gk(it.lang, it.word) to it.tr }
        val want = cards.filter { !isAlphabet(it) }.map { it.lang to it.word } + mine.map { lang() to it }
        val missing = want.filter { (l, w) -> gk(l, w) !in learnGlosses }.map { Triple(it.first, it.second, target(it.first)) }
        if (missing.isEmpty() || learnLooking) return
        learnLooking = true
        // Every language of the app: an old answer in a language not ticked on
        // the keyboard is just as foreign to the wheel of now.
        val others = (Lang.ALL + Lang.TH).distinct()
        val byHand = ownTr()
        Thread {
            val found = missing.map { (l, w, to) -> "$l\t$w\t$to" to (Learn.gloss(this, l, w, to) ?: "") }
            val old = HashSet<String>(); val fresh = HashSet<String>()
            for ((m, f) in missing.zip(found)) {
                val tr = own[f.first]
                // Checked also when the dictionary has no word in the language
                // of now: that is exactly when an old answer would stand in.
                if ("${m.first}\t${m.second}" in byHand || tr == null || tr == f.second) { fresh.add(f.first); continue }
                if (others.any { it != m.first && it != m.third && Learn.gloss(this, m.first, m.second, it) == tr }) old.add(f.first)
                else fresh.add(f.first)
            }
            runOnUiThread {
                learnStale.removeAll(fresh); learnStale.addAll(old)
                for ((k, v) in found) learnGlosses[k] = v
                learnLooking = false
                refresh()
            }
        }.start()
    }

    fun inPortion(c: Learn.Card) = !c.cat.endsWith(" → " + Thai.LABEL) || Course.isOpen(c.word, thaiOpen)

    /** A card with nothing to answer with is in no pass (iOS `answerless`). */
    fun answerless(c: Learn.Card): Boolean {
        if (c.cat.endsWith(" → " + Ipa.LABEL)) return !Speak.hasSound(c.word)
        return !isAlphabet(c) && (c.tr.isEmpty() || Sets.given(this, c.lang, c.word, c.tr) || gk(c.lang, c.word) in learnStale) &&
            learnGlosses[gk(c.lang, c.word)] == "" && trOf(c.lang, c.word) == null
    }

    /** Words and alphabets never mix: "all" is every word, the alphabets have their own. */
    fun shown(): List<Learn.Card> = when (val f = learnFilter) {
        null -> cards.filter { !isAlphabet(it) }
        ALL_ALPHA -> cards.filter { isAlphabet(it) && inPortion(it) }
        else -> cards.filter { topic(it) == f && inPortion(it) }
    }
    fun passable() = shown().filter { !answerless(it) }
    fun dueNow() = learnOnce(Learn.due(passable()).filter { !Learn.knownToday(this, it) })
    fun twins(c: Learn.Card) = if (!isAlphabet(c)) emptyList() else
        allCards.filter { learnKey(it) != learnKey(c) && isAlphabet(it) && it.word == c.word && it.tr == c.tr }

    fun topics(): List<String> {
        val l = lang()
        return cards.sortedWith(compareBy({ if (it.lang != l) 1 else 0 }, { topic(it).lowercase() }))
            .map { topic(it) }.filter { it.isNotEmpty() }.distinct()
    }

    fun reload() {
        allCards = Learn.cards(this)
        thaiOpen = Course.openSigns(this)
        course = Course.load(this)
        val l = lang()
        cards = allCards.filter { it.lang == l || isAlphabet(it) }
        mine = UserWords.all(this, l).sorted()
        val f = learnFilter
        if (f != null && f.isNotEmpty() && f != ALL_ALPHA && !f.contains(" → ") && f !in topics()) learnFilter = null
        lookUp()
    }

    fun deckName(): String = when (val f = learnFilter) {
        null, ALL_ALPHA -> t("learn_all")
        "" -> t("learn_nocat")
        else -> f
    }

    fun pick(f: String?) {
        learnFilter = f; learnQueue = null; learnCurrent = null; learnJustDone = false; learnUndo = null
        refresh()
    }

    // ---- what the tab shows, top to bottom ----
    val dueLine = TextView(this).apply {
        textSize = 18f
        setTextColor(cText)
        setPadding(0, (4 * d).toInt(), 0, 0)
    }
    root.addView(dueLine)
    val cardBox = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
    }
    root.addView(cardBox)

    // What to learn: words, alphabets, typing. One sign per script on the
    // alphabets' button, no "ABC"; the keyboard sign alone for typing.
    val modeRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
    }
    val modeButtons = listOf(0 to t("learn_words"), 1 to "А Ⰰ ᚠ ·− ก", 2 to "⌨").filter { it.first != 2 || Course.thai.isNotEmpty() }
        .map { (m, label) ->
            m to Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 15f
                maxLines = 1
                setOnClickListener {
                    val ed = prefs.edit()
                    if (m == 2) { if (typingMode()) return@setOnClickListener; ed.putBoolean("learn_typing_mode", true) }
                    else {
                        if (!typingMode() && alphaMode() == (m == 1)) return@setOnClickListener
                        ed.putBoolean("learn_typing_mode", false).putBoolean("learn_alpha_mode", m == 1)
                    }
                    ed.apply()
                    learnScript = null
                    learnQueue = null; learnCurrent = null; learnUndo = null; learnJustDone = false
                    learnFilter = null
                    refresh()
                }
            }.also { modeRow.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT,
                if (m == 2) 0.5f else 1f)) }
        }

    fun wheel() = NumberPicker(this).apply {
        wrapSelectorWheel = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // The page must not take the drag from a turning wheel: it scrolled
        // along with it (owner 261206: the screen ran off while the left wheel turned).
        setOnTouchListener { v, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN)
                v.parent?.requestDisallowInterceptTouchEvent(true)
            false
        }
    }
    val handler = android.os.Handler(mainLooper)
    /** Two wheels on a tile with an edge, ⇄ between them (they change places). */
    fun wheelRow(a: NumberPicker, b: NumberPicker, swap: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((6 * d).toInt(), 0, (6 * d).toInt(), 0)
        tile(this)
        addView(a, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(Button(this@buildLearnTab).apply {
            text = "⇄"
            textSize = 20f
            isAllCaps = false
            narrow(this)
            background = null
            setTextColor(cMuted)
            setOnClickListener { swap() }
        })
        addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    fun setWheel(p: NumberPicker, labels: Array<String>, v: Int) {
        if (!(p.displayedValues?.contentEquals(labels) ?: false)) {
            p.displayedValues = null
            p.minValue = 0
            p.maxValue = maxOf(0, labels.size - 1)
            p.displayedValues = labels
        }
        if (p.value != v) p.value = v
    }

    // ---- Words ----
    val wordsSec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val wordsBody = small(t("learn_body"))
    wordsSec.addView(wordsBody)
    val langWheel = wheel()
    val trWheel = wheel()
    var wheelLangs: List<String> = emptyList()
    var wheelTrs: List<String> = emptyList()
    var trNowRef = Lang.PL

    fun switchTo(l: String) {
        if (l == lang()) return
        val running = if (learnQueue != null) learnStudy else null
        prefs.edit().putString("learn_lang", l).apply()
        if (!isAlphaFilter(learnFilter)) learnFilter = null
        learnQueue = null; learnCurrent = null; learnJustDone = false; learnScript = null
        reload()
        if (running != null) beginRef(running)
        refresh()
    }
    /** The language learned through becomes the one learned, and back. */
    fun swapSides(other: String) {
        val was = lang()
        if (other == was) return
        prefs.edit().putString("learn_target", was).apply()
        learnGlosses.keys.removeAll { it.startsWith("$other\t") }
        switchTo(other)
    }
    val langStop = Runnable {
        val l = wheelLangs.getOrNull(langWheel.value) ?: return@Runnable
        if (l == lang()) return@Runnable
        if (l == trNowRef) swapSides(trNowRef) else switchTo(l)
    }
    langWheel.setOnValueChangedListener { _, _, _ -> handler.removeCallbacks(langStop); handler.postDelayed(langStop, 350) }
    val trStop = Runnable {
        val to = wheelTrs.getOrNull(trWheel.value) ?: return@Runnable
        // The language learned is not chosen on the right wheel (owner 261205).
        if (to == trNowRef || to == lang()) { refresh(); return@Runnable }
        val ed = prefs.edit().putString("learn_target", to)
        if (lang() == Lang.PL) ed.putString("gloss_target_pl", to)
        ed.apply()
        learnGlosses.keys.removeAll { it.startsWith(lang() + "\t") }
        reload()
        refresh()
    }
    trWheel.setOnValueChangedListener { _, _, _ -> handler.removeCallbacks(trStop); handler.postDelayed(trStop, 350) }
    val langWheels = wheelRow(langWheel, trWheel) { swapSides(trNowRef) }
    wordsSec.addView(langWheels)
    val topicsHead = header(t("learn_topics"))
    wordsSec.addView(topicsHead)
    val topicGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    wordsSec.addView(topicGrid)
    fun fold(toggle: () -> Unit) = TextView(this).apply {
        textSize = 16f
        setTextColor(cMuted)
        setPadding(0, (16 * d).toInt(), 0, (6 * d).toInt())
        setOnClickListener { toggle() }
    }
    val wordsHead = fold { learnShowWords = !learnShowWords; refresh() }
    wordsSec.addView(wordsHead)
    val wordsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    wordsSec.addView(wordsBox)
    val addRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val addBox = EditText(this).apply { hint = t("learn_add_hint"); isSingleLine = true; textSize = 18f }
    addRow.addView(addBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    addRow.addView(Button(this).apply {
        text = t("learn_add")
        isAllCaps = false
        narrow(this)
        setOnClickListener {
            val w = addBox.text.toString().trim()
            if (w.isEmpty()) return@setOnClickListener
            val l = lang()
            addBox.setText("")
            Learn.add(this@buildLearnTab, l, w, null)
            learnFilter?.takeIf { it.isNotEmpty() && !isAlphaFilter(it) }?.let { cat ->
                val c = Learn.card(this@buildLearnTab, l, w)
                if (c.cat.isEmpty()) { c.cat = cat; Learn.update(this@buildLearnTab, c) }
            }
            toast("${t("learn_added")}: $w")
            reload(); refresh()
        }
    })
    wordsBox.addView(addRow)
    val deckBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    wordsBox.addView(deckBox)
    val mineHead = fold { learnShowMine = !learnShowMine; refresh() }
    wordsSec.addView(mineHead)
    val mineSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    mineSection.addView(small(t("learn_my_body")))
    val myBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    mineSection.addView(myBox)
    wordsSec.addView(mineSection)

    // ---- Alphabets ----
    val alphaSec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val alphaBody = small(t("learn_alpha_body"))
    alphaSec.addView(alphaBody)
    val fromWheel = wheel()
    val toWheel = wheel()
    fun alphaAll() = Alphabets.scripts(ALPHA_SRC)
    /** The pair on the wheels. Untouched: ABC -> IPA while the app carries the
     *  recordings IPA is learned by; without them the first other script. */
    fun wheelPair(): Triple<List<Choice>, Choice, Choice> {
        val all = alphaAll()
        val from = all.firstOrNull { it.name == learnAlphaFrom } ?: all.first()
        val to = all.firstOrNull { it.name == learnAlphaTo }
            ?: (if (from != Choice.IPA && Choice.IPA in all && Speak.hasSound("ʃ")) Choice.IPA else null)
            ?: all.firstOrNull { it != from } ?: all.first()
        return Triple(all, from, to)
    }
    fun followWheels() { val (_, f, t2) = wheelPair(); pick(Alphabets.title(f, t2)) }
    val follow = Runnable { followWheels() }
    fromWheel.setOnValueChangedListener { _, _, n ->
        val (all, _, to) = wheelPair()
        if (learnAlphaTo == null) learnAlphaTo = to.name
        learnAlphaFrom = all.getOrNull(n)?.name ?: return@setOnValueChangedListener
        handler.removeCallbacks(follow); handler.postDelayed(follow, 300)
    }
    toWheel.setOnValueChangedListener { _, _, n ->
        val (all, from, _) = wheelPair()
        learnAlphaFrom = from.name
        learnAlphaTo = all.getOrNull(n)?.name ?: return@setOnValueChangedListener
        handler.removeCallbacks(follow); handler.postDelayed(follow, 300)
    }
    val alphaWheels = wheelRow(fromWheel, toWheel) {
        val (_, f, t2) = wheelPair()
        learnAlphaFrom = t2.name; learnAlphaTo = f.name
        followWheels()
    }
    alphaSec.addView(alphaWheels)
    val alphaNote = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    alphaSec.addView(alphaNote)
    val sheetBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    alphaSec.addView(sheetBox)
    val lettersHead = fold { learnShowLetters = !learnShowLetters; refresh() }
    alphaSec.addView(lettersHead)
    val lettersBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    alphaSec.addView(lettersBox)

    // ---- Typing ----
    val typingSec = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val stageGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    typingSec.addView(stageGrid)

    // Order: the count, the card, then what to learn (the mode row right above the wheels).
    root.addView(modeRow)
    root.addView(wordsSec)
    root.addView(alphaSec)
    root.addView(typingSec)

    /** The cheat sheet's signs: the script translated INTO (the right wheel),
     *  under each the letter of the LEFT wheel's script (Latin where the pair
     *  has no table); with ABC on the right, the left wheel's script. */
    fun sheetPairs(from: Choice, to: Choice): Pair<Choice, List<Pair<String, String>>>? {
        val target = if (to == Choice.LATIN) from else to
        if (target == Choice.LATIN) return null
        var under = if (to == Choice.LATIN) Choice.LATIN else from
        if (under != Choice.LATIN && Alphabets.pair(ALPHA_SRC, under, target).isEmpty()) under = Choice.LATIN
        var pairs = Alphabets.pair(ALPHA_SRC, under, target)
        if (target == Choice.of(Script.Mode.GLAGOLITIC)) {
            val known = pairs.flatMap { it.second.split(" / ") }.toSet()
            pairs = pairs + Alphabets.pair(Lang.PL, under, target).filter { p -> p.second.split(" / ").none { it in known } }
        }
        return target to pairs
    }
    /** Under a sign of a sheet: the first part of its answer; for Thai and IPA
     *  the sound in the letters of the script learned from. */
    fun underSign(p: Pair<String, String>, target: Choice, from: Choice): String {
        val first = p.second.split(" · ")[0]
        if (target != Choice.THAI && target != Choice.IPA) return first
        val under = if (from == Choice.THAI || from == Choice.TONES || from == target) Choice.LATIN else from
        val ipa = if (target == Choice.THAI) Thai.IPA[p.first] ?: "" else p.first
        return Alphabets.sound(ipa, under, target, ALPHA_SRC).split(" · ")[0]
    }
    fun drawSheet(from: Choice, to: Choice) {
        sheetBox.removeAllViews()
        val (target, pairs) = sheetPairs(from, to) ?: return
        val morse = target.mode == Script.Mode.MORSE
        val runes = target.mode?.let { Script.runeRow(it) } != null
        val cols = if (morse) 4 else 5
        val smallUnder = from == Choice.LATIN || to == Choice.LATIN || target == Choice.THAI || target == Choice.IPA
        // Learned from Latin, an IPA sign has a speaker under it, no letters (owner 261205).
        val ipaSpeaker = target == Choice.IPA && (from == Choice.LATIN || to == Choice.LATIN ||
            from == Choice.THAI || from == Choice.TONES || from == Choice.IPA)
        for (chunk in pairs.chunked(cols)) sheetBox.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (8 * d).toInt(), 0, 0)
            for (p in chunk) addView(LinearLayout(this@buildLearnTab).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(TextView(this@buildLearnTab).apply {
                    text = p.first
                    textSize = if (morse) 20f else if (runes) 36f else 30f
                    if (morse) setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                    setTextColor(cText)
                    gravity = Gravity.CENTER_HORIZONTAL
                    maxLines = 1
                })
                addView(TextView(this@buildLearnTab).apply {
                    if (ipaSpeaker) { text = "🔊"; textSize = 11f; alpha = if (Speak.hasSound(p.first)) 0.7f else 0f }
                    else {
                        text = underSign(p, target, if (to == Choice.LATIN) to else from)
                        textSize = if (smallUnder) 15f else 20f
                        if (smallUnder) typeface = Typeface.SERIF
                    }
                    setTextColor(cMuted)
                    gravity = Gravity.CENTER_HORIZONTAL
                    maxLines = 1
                })
                // A sign of the Thai or IPA sheet is heard on a tap.
                setOnClickListener {
                    if (target == Choice.THAI) Speak.say(p.first, Lang.TH)
                    else if (target == Choice.IPA) Speak.sound(p.first)
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            for (i in chunk.size until cols) addView(View(this@buildLearnTab), LinearLayout.LayoutParams(0, 0, 1f))
        })
    }

    /** A ready set or an alphabet into the cards, under [from]'s language. */
    fun take(name: String, pairs: List<Pair<String, String>>, from: String = lang(), hints: Map<String, String> = emptyMap()) {
        for ((w, tr) in pairs) {
            val c = Learn.card(this, from, w)
            c.deck = true
            if (c.tr.isEmpty()) c.tr = tr
            if (c.ex.isEmpty()) hints[w]?.let { c.ex = it }
            if (c.cat.isEmpty()) c.cat = name
            Learn.update(this, c)
        }
        toast("${t("learn_added")}: $name")
        reload()
        pick(name)
    }

    fun stopPass() {
        learnQueue = null; learnCurrent = null; learnUndo = null
        learnLine.clear(); learnRevealed = false
        refresh()
    }
    learnBack = { if (learnQueue != null && cardBox.isShown) { stopPass(); true } else false }

    fun learnNext(): Learn.Card? {
        val pool = learnQueue ?: return null
        val struggling = learnRecent.takeLast(5).count { it == 0 } >= 3
        val takeNew = pool.isNotEmpty() && (learnLine.isEmpty() || learnLine.size <= PACE_LEARNING ||
            (!struggling && learnSinceNew >= PACE_EVERY + PACE_SLOWER * (learnLine.size - PACE_LEARNING)))
        return if (takeNew) { learnSinceNew = 0; pool.removeAt(0) }
        else { learnSinceNew++; learnLine.removeFirstOrNull() }
    }

    fun start(list: List<Learn.Card>, study: Boolean) {
        fun rank(c: Learn.Card): Int {
            if (!c.cat.endsWith(Script.name(Script.Mode.MORSE))) return 0
            val i = MORSE_ORDER.indexOf(c.tr.lowercase().firstOrNull() ?: ' ')
            return if (c.tr.length == 1 && i >= 0) i else MORSE_ORDER.length
        }
        val (old, rest) = list.partition { it.reps > 0 }
        val (missed, new) = rest.partition { !it.isNew }
        learnQueue = (old + missed.sortedBy { rank(it) } + new.sortedBy { rank(it) }).toMutableList()
        learnPassTotal = list.size
        learnLine.clear(); learnFirstGrade.clear(); learnMisses.clear(); learnRecent.clear()
        learnSinceNew = 0
        learnStudy = study
        learnUndo = null
        learnRevealed = false
        learnJustDone = false
        learnCurrent = learnNext()
        if (learnCurrent == null) learnQueue = null
    }

    fun openCourse(review: Boolean) {
        openTypingCourse(review) { reload(); refresh() }
    }

    /** Review takes the cards due now; study goes through every card of the
     *  chosen deck in random order (iOS `begin(study:)`). */
    fun begin(study: Boolean) {
        if (typingMode()) {
            if (!study && Course.typedWords(course, course.etap).isEmpty()) return
            openCourse(!study)
            return
        }
        var pool = passable()
        if (alphaMode() && learnFilter != ALL_ALPHA && (pool.isEmpty() || study)) {
            val (_, f, to) = wheelPair()
            val name = Alphabets.title(f, to)
            val have = Learn.cards(this).filter { it.cat == name }.map { it.word }.toSet()
            val pairs = Alphabets.pair(ALPHA_SRC, f, to).filter { it.first !in have }
            if (pairs.isNotEmpty()) {
                take(name, pairs, ALPHA_SRC)
                pool = Learn.cards(this).filter { it.cat == name && inPortion(it) && !answerless(it) }
            }
        }
        val l = lang(); val tg = target(l)
        if (study && !alphaMode() && learnFilter == null) {
            val ready = Sets.names(this, l).filter { Sets.words(this, it, l, tg).isNotEmpty() }
            val titles = ready.map { Sets.title(this, it, uiNow()) }.toSet()
            val set = ready.firstOrNull()
            if (set != null && cards.none { it.lang == l && Sets.titleNow(this, it.cat, uiNow()) in titles }) {
                val name = Sets.title(this, set, uiNow())
                take(name, Sets.words(this, set, l, tg), l, Sets.readings(this, set, l, tg))
                pool = Learn.cards(this).filter { it.lang == l && Sets.titleNow(this, it.cat, uiNow()) == name }
            }
        } else if (pool.isEmpty() && !alphaMode() && cards.none { !isAlphabet(it) }) {
            val set = Sets.names(this, l).firstOrNull { Sets.words(this, it, l, tg).isNotEmpty() }
            if (set != null) {
                val name = Sets.title(this, set, uiNow())
                take(name, Sets.words(this, set, l, tg), l, Sets.readings(this, set, l, tg))
                pool = Learn.cards(this).filter { it.lang == l && Sets.titleNow(this, it.cat, uiNow()) == name }
            }
        }
        if (study) {
            val list = learnOnce(pool.filter { !Learn.knownToday(this, it) }).ifEmpty { learnOnce(pool) }
            if (list.isEmpty()) { toast(t("learn_empty")); return }
            start(list.shuffled(), true)
        } else {
            val list = learnOnce(Learn.due(pool).filter { !Learn.knownToday(this, it) })
            if (list.isEmpty()) { toast(if (pool.isEmpty()) t("learn_empty") else t("learn_done")); return }
            start(list, false)
        }
        refresh()
    }
    beginRef = { begin(it) }

    fun takeBack() {
        val u = learnUndo ?: return
        for (c in u.cards) Learn.update(this, c)
        Learn.restoreKnown(this, u.known)
        learnFilter = u.filter
        learnQueue = u.queue.toMutableList()
        learnLine.clear(); learnLine.addAll(u.line)
        learnFirstGrade.clear(); learnFirstGrade.putAll(u.firstGrade)
        learnMisses.clear(); learnMisses.putAll(u.misses)
        learnRecent.clear(); learnRecent.addAll(u.recent)
        learnSinceNew = u.sinceNew
        learnStudy = u.study
        learnPassTotal = u.total
        learnCurrent = u.current
        learnRevealed = true
        learnJustDone = false
        learnUndo = null
        reload(); refresh()
    }
    fun undoButton(): Button? = if (learnUndo == null) null else Button(this).apply {
        text = "↶"; isAllCaps = false; textSize = 16f; plain(this)
        setOnClickListener { takeBack() }
    }

    fun grade(card: Learn.Card, g: Int) {
        val key = learnKey(card)
        val tw = twins(card)
        learnUndo = LearnUndo((listOf(card) + tw).map { Learn.card(this, it.lang, it.word).copy() },
            Learn.knownSnapshot(this), card.copy(), learnQueue?.toList() ?: emptyList(), learnLine.toList(),
            HashMap(learnFirstGrade), HashMap(learnMisses), learnRecent.toList(), learnSinceNew, learnStudy,
            learnPassTotal, learnFilter)
        val first = learnFirstGrade[key]
        // Only the first answer of a pass sets the schedule; studying ahead
        // must not stretch the intervals, so there only "don't know" counts -
        // but a card already due is not studied ahead.
        if (first == null) {
            learnFirstGrade[key] = g
            if (!learnStudy || g == 0 || card.due <= System.currentTimeMillis())
                for (c in listOf(card) + tw) Learn.grade(this, c, g)
        } else if (g == 0) for (c in listOf(card) + tw) Learn.grade(this, c, 0)
        learnRecent.add(g)
        if (g == 2) {
            for (c in listOf(card) + tw) Learn.markKnown(this, c)
            // "Know": not back before tomorrow, in either mode; a card once
            // forgotten starts again from one day, not a minute.
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                add(java.util.Calendar.DAY_OF_MONTH, 1)
            }
            val tomorrow = cal.timeInMillis
            for (c in listOf(card) + tw) if (c.due < tomorrow) Learn.grade(this, c, 1)
        } else {
            val m = (learnMisses[key] ?: 0) + 1
            learnMisses[key] = m
            val back = (if (g == 0) PACE_BACK_0 else PACE_BACK_1) + m - 1
            learnLine.add(if (m >= PACE_REST) learnLine.size else minOf(back, learnLine.size), card)
        }
        learnRevealed = false
        learnCurrent = learnNext()
        if (learnCurrent == null) { learnQueue = null; learnJustDone = true }
        reload()
        refresh()
    }

    fun speaker(onTap: () -> Unit) = Button(this).apply {
        text = "🔊"; isAllCaps = false; textSize = 16f; narrow(this); plain(this)
        setOnClickListener { onTap() }
    }

    /** How [word] of [l] is read: Thai in Latin letters with tones, IPA in
     *  brackets where the dictionary has it, and the voice of the language. */
    fun pronLine(word: String, l: String): View? {
        val roman = if (l == Lang.TH) ThaiRoman.of(word) else null
        val ipa = Ipa.of(l, word)
        if (roman == null && ipa == null && !Speak.can(l)) return null
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            if (roman != null) addView(TextView(this@buildLearnTab).apply { text = roman; textSize = 19f; setTextColor(cText); setPadding(0, 0, (10 * d).toInt(), 0) })
            if (ipa != null) addView(TextView(this@buildLearnTab).apply { text = "[$ipa]"; textSize = 19f; setTextColor(cMuted); setPadding(0, 0, (10 * d).toInt(), 0) })
            if (Speak.can(l)) addView(speaker { Speak.say(word, l) })
        }
    }

    fun showCard() {
        cardBox.removeAllViews()
        val q = learnQueue
        val running = q != null
        learnPassing(running)
        modeRow.visibility = if (running) View.GONE else View.VISIBLE
        dueLine.visibility = if (running) View.GONE else View.VISIBLE
        val tm = typingMode(); val am = alphaMode()
        wordsSec.visibility = if (running || tm || am) View.GONE else View.VISIBLE
        alphaSec.visibility = if (!running && !tm && am) View.VISIBLE else View.GONE
        typingSec.visibility = if (!running && tm) View.VISIBLE else View.GONE
        if (q == null) {
            if (learnJustDone) cardBox.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(this@buildLearnTab).apply { text = t("learn_done"); textSize = 17f; setTextColor(cText) },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                undoButton()?.let { addView(it) }
            })
            // Review greyed while there is nothing to review (owner 261205).
            val noReview = if (tm) Course.typedWords(course, course.etap).isEmpty() else passable().isEmpty()
            val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for ((key, study) in listOf("learn_start" to false, "learn_study" to true)) buttons.addView(Button(this).apply {
                text = t(key)
                isAllCaps = false
                textSize = 17f
                maxLines = 1
                if (!study) { isEnabled = !noReview; accent(this); if (noReview) alpha = 0.35f } else plain(this)
                setOnClickListener { begin(study) }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            cardBox.addView(buttons)
            return
        }
        val card = learnCurrent
        if (card == null) { learnQueue = null; learnJustDone = true; refresh(); return }
        val alphabet = isAlphabet(card)
        val tg = target(card.lang)
        val own = Sets.liveHint(this, card.lang, card.word, card.ex, tg)
        val ex = if (Sets.isReading(this, card.lang, card.word, own)) "" else own
        val scripts = if (alphabet) emptyList() else Script.offered(card.lang)
        val mode = learnScript?.takeIf { it in scripts && it != scripts.firstOrNull() }
        val morse = card.cat.endsWith(Script.name(Script.Mode.MORSE))
        val left = q.size + learnLine.size + 1
        cardBox.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(this@buildLearnTab).apply {
                text = "${maxOf(1, learnPassTotal - left + 1)} / $learnPassTotal · ${deckName()}"
                textSize = 15f
                setTextColor(cMuted)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            undoButton()?.let { addView(it) }
            addView(Button(this@buildLearnTab).apply {
                text = "✕"; isAllCaps = false; textSize = 16f; plain(this)
                setOnClickListener { stopPass() }
            })
        })
        // The topic is not said twice: the line above names it when one is studied.
        if (!alphabet) cardBox.addView(small(short(card.lang) +
            if (card.cat.isEmpty() || topic(card) == deckName()) "" else " · ${topic(card)}"))
        else if (card.cat != deckName()) cardBox.addView(small(card.cat))
        if (scripts.size > 1) cardBox.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            for (m in scripts) addView(Button(this@buildLearnTab).apply {
                text = Script.name(m); isAllCaps = false; narrow(this)
                alpha = if ((mode ?: scripts.first()) == m) 1f else 0.45f
                setOnClickListener { learnScript = if (m == scripts.first()) null else m; showCard() }
            })
        })
        cardBox.addView(centered(if (mode == null) card.word else Script.convert(card.word, mode, card.lang),
            if (alphabet) 56f else 34f, cText, if (morse) Typeface.MONOSPACE else null, Typeface.BOLD).apply {
            if (alphabet && morse) letterSpacing = 0.15f
            setPadding(0, (if (alphabet) 12 else 0) * d.toInt(), 0, (if (alphabet) 12 else 4) * d.toInt())
        })
        // Under the word: Latin letters, IPA, a button to hear it (owner 261203).
        if (!alphabet) pronLine(card.word, card.lang)?.let { cardBox.addView(it) }
        else if (card.cat.endsWith(Thai.LABEL) && Speak.can(Lang.TH))
            cardBox.addView(LinearLayout(this).apply { gravity = Gravity.CENTER; addView(speaker { Speak.say(card.word, Lang.TH) }) })
        else if (card.cat.endsWith(Ipa.LABEL) && Speak.hasSound(card.word))
            cardBox.addView(LinearLayout(this).apply { gravity = Gravity.CENTER; addView(speaker { Speak.sound(card.word) }) })
        if (!learnRevealed) {
            // A hint before the answer: the card's own example.
            if (ex.isNotEmpty()) {
                if (learnHintFor == learnKey(card)) cardBox.addView(centered(ex, 16f, cMuted, null, Typeface.ITALIC))
                else cardBox.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER
                    addView(Button(this@buildLearnTab).apply {
                        text = "💡"; narrow(this); plain(this)
                        setOnClickListener { learnHintFor = learnKey(card); showCard() }
                    })
                })
            }
            cardBox.addView(Button(this).apply {
                text = t("learn_show")
                isAllCaps = false
                textSize = 17f
                accent(this)
                setOnClickListener {
                    learnRevealed = true
                    // The answer is heard as it is shown (owner 261205).
                    val tr = trOf(card.lang, card.word, card.tr)
                    when {
                        card.cat.endsWith(Ipa.LABEL) -> Speak.sound(card.word)
                        card.cat.endsWith(Thai.LABEL) -> Speak.say(card.word, Lang.TH)
                        !alphabet && tr != null -> Speak.say(tr, tg)
                        else -> (Alphabets.letterSound(tr ?: "") ?: Alphabets.letterSound(card.word))?.let { Speak.sound(it) }
                    }
                    showCard()
                }
            })
            return
        }
        // The back: the translation first, the word as normally written under
        // it when it was read in another script.
        val tr = trOf(card.lang, card.word, card.tr)
        if (tr != null) {
            // A letter as the answer in a serif face: `l` looked like `I` (owner 261205).
            cardBox.addView(centered(tr, 24f, cText, if (alphabet) Typeface.SERIF else null))
            if (!alphabet) pronLine(tr, tg)?.let { cardBox.addView(it) }
            else (Alphabets.letterSound(tr) ?: Alphabets.letterSound(card.word))?.let { ipa ->
                cardBox.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    addView(TextView(this@buildLearnTab).apply {
                        text = "[$ipa]"; textSize = 19f; typeface = Typeface.SERIF; setTextColor(cMuted)
                        setPadding(0, 0, (10 * d).toInt(), 0)
                    })
                    if (Speak.hasSound(ipa)) addView(speaker { Speak.sound(ipa) })
                })
            }
            if (card.tr.isEmpty()) cardBox.addView(centered("Wiktionary · CC BY-SA 4.0", 11f, cGloss))
        } else if (!card.cat.endsWith(Ipa.LABEL)) {
            cardBox.addView(centered(t("learn_notr"), 17f, cGloss).apply { setOnClickListener { learnEdit(card) { reload(); refresh() } } })
        }
        if (mode != null) cardBox.addView(centered(card.word, 18f, cGloss))
        if (card.note.isNotEmpty()) cardBox.addView(TextView(this).apply {
            text = card.note; textSize = 17f; setTextColor(cText); setPadding(0, (8 * d).toInt(), 0, 0)
        })
        if (ex.isNotEmpty()) cardBox.addView(TextView(this).apply {
            text = ex; textSize = 16f; setTypeface(typeface, Typeface.ITALIC); setTextColor(cText)
            setPadding(0, (4 * d).toInt(), 0, 0)
        })
        // Don't know / So-so / Know; "don't know" neutral (owner 261205: red
        // read as a reprimand). One under the other when a label does not fit.
        val grades = listOf(0 to "learn_g0", 1 to "learn_g1", 2 to "learn_g2")
        val gradePaint = android.text.TextPaint().apply {
            textSize = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
        }
        val third = (resources.displayMetrics.widthPixels - 32 * d) / 3 - 34 * d
        val stacked = grades.any { gradePaint.measureText(t(it.second)) > third * 1.33f }
        val row = LinearLayout(this).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setPadding(0, (10 * d).toInt(), 0, 0)
        }
        for ((g, key) in if (stacked) grades.reversed() else grades) row.addView(Button(this).apply {
            text = t(key)
            isAllCaps = false
            textSize = 15f
            if (!stacked) {
                maxLines = 1
                // Labels shrink to 0,75 instead of being cut (iOS minimumScaleFactor).
                setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            }
            if (g == 2) accent(this) else plain(this)
            setOnClickListener { grade(card, g) }
        }, if (stacked) LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
           else LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cardBox.addView(row)
    }

    fun line(word: String, tr: String?, cat: String, morse: Boolean, onTap: (() -> Unit)?, vararg buttons: Button) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(this@buildLearnTab).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@buildLearnTab).apply {
                    text = word; textSize = 17f; setTextColor(cText)
                    if (morse) setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                })
                addView(TextView(this@buildLearnTab).apply {
                    text = tr ?: "…"; textSize = 14.5f
                    setTextColor(if (tr != null) cText else cGloss)
                    alpha = if (tr != null) 0.8f else 1f
                })
                if (onTap != null) setOnClickListener { onTap() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (cat.isNotEmpty()) addView(TextView(this@buildLearnTab).apply {
                text = cat; textSize = 12f; setTextColor(cGloss); maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = (130 * d).toInt()
                setPadding((6 * d).toInt(), 0, (4 * d).toInt(), 0)
            })
            for (b in buttons) addView(b)
        }
    fun smallButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; narrow(this); setOnClickListener { onClick() }
    }
    fun unlearn(c: Learn.Card) {
        Learn.drop(this, c)
        learnUndo = null
        toast("${t("learn_unlearn")}: ${c.word}")
        learnQueue?.removeAll { learnKey(it) == learnKey(c) }
        learnLine.removeAll { learnKey(it) == learnKey(c) }
        if (learnCurrent?.let { learnKey(it) == learnKey(c) } == true) {
            learnRevealed = false
            learnCurrent = learnNext()
            if (learnCurrent == null) learnQueue = null
        }
        reload(); refresh()
    }

    class Tile(val label: CharSequence, val on: Boolean, val add: Boolean = false, val tap: () -> Unit)
    fun fill(grid: LinearLayout, tiles: List<Tile>) {
        grid.removeAllViews()
        for (row in tiles.chunked(2)) grid.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (tl in row) addView(Button(this@buildLearnTab).apply {
                text = tl.label; isAllCaps = false; textSize = 15f; maxLines = 3
                when { tl.on -> chosen(this); tl.add -> plain(this, ink = cMuted); else -> plain(this) }
                setTypeface(typeface, if (tl.on) Typeface.BOLD else Typeface.NORMAL)
                setOnClickListener { tl.tap() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (row.size == 1) addView(View(this@buildLearnTab), LinearLayout.LayoutParams(0, 0, 1f))
        })
    }

    refresh = draw@{
        val tm = typingMode(); val am = alphaMode()
        // The filter belongs to the mode shown; alphabets: the pair on the wheels.
        if (!tm && am && !isAlphaFilter(learnFilter)) { val (_, f, t2) = wheelPair(); learnFilter = Alphabets.title(f, t2) }
        if (!am && isAlphaFilter(learnFilter)) learnFilter = null
        for ((m, b) in modeButtons) {
            val on = if (m == 2) tm else !tm && am == (m == 1)
            if (on) chosen(b) else plain(b, ink = col("#37474F", "#B0BEC5"))
        }
        if (tm) {
            val st = Course.thai.getOrNull(course.etap)
            dueLine.text = SpannableStringBuilder("⌨ ${course.etap + 1} · " +
                (st?.signs?.joinToString(" ") { Course.shown(it) } ?: "")).apply {
                setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            // The stages as tiles: the one chosen is the one Study opens.
            val tiles = Course.thai.indices.map { i ->
                Tile("${i + 1}${if (Course.stageDone(this, course, i)) " ✓" else ""}  " +
                    Course.thai[i].signs.joinToString(" ") { Course.shown(it) }, i == course.etap) {
                    course.etap = i
                    Course.save(this, course)
                    thaiOpen = Course.openSigns(this)
                    refresh()
                }
            }
            fill(stageGrid, tiles)
        } else {
            val shownCards = shown()
            dueLine.text = SpannableStringBuilder().apply {
                append(deckName())
                setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(" · ")
                val due = t("learn_due").replace("{к}", "{k}").split("{k}")
                append(due[0])
                val n = dueNow().size.toString()
                val at = length
                append(n)
                setSpan(ForegroundColorSpan(cCount), at, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), at, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                if (due.size > 1) append(due[1])
            }
            val l = lang()
            if (!am) {
                // The language wheels hold every language of the app (owner 261205),
                // by the name shown, Interslavic first.
                val byName = compareBy<String> { short(it).lowercase() }
                val ls = listOf(Lang.ISV) + (Lang.ALL + l + Lang.TH).distinct().filter { it != Lang.ISV && it != Lang.ISC }.sortedWith(byName)
                val tgNow = target(l)
                val all = (ls + Lang.PL + tgNow + (if (l == Lang.PL) Gloss.targets(this, Lang.PL) else emptyList())).toSet()
                val trs = (if (Lang.ISV in all) listOf(Lang.ISV) else emptyList()) + all.filter { it != Lang.ISV }.sortedWith(byName)
                val trNow = trs.firstOrNull { it == tgNow } ?: trs.firstOrNull { it == Lang.PL && it != l } ?: trs.firstOrNull { it != l } ?: trs[0]
                trNowRef = trNow
                wheelLangs = ls; wheelTrs = trs
                setWheel(langWheel, ls.map { x ->
                    short(x) + allCards.count { it.lang == x && !isAlphabet(it) }.let { if (it > 0) " ($it)" else "" }
                }.toTypedArray(), ls.indexOf(l).coerceAtLeast(0))
                setWheel(trWheel, trs.map { short(it) }.toTypedArray(), trs.indexOf(trNow).coerceAtLeast(0))

                // Tiles: all words, every word topic, no topic, then the ready sets not taken.
                val tps = topics()
                val cats = tps.filter { !it.contains(" → ") }
                val words = cards.filter { !isAlphabet(it) }
                val tiles = ArrayList<Tile>()
                fun label(name: String, cs: List<Learn.Card>) = SpannableStringBuilder(name + "\n").append(counts(cs))
                if (words.isNotEmpty()) tiles.add(Tile(label(t("learn_all"), words), learnFilter == null) { pick(null) })
                for (c in cats) tiles.add(Tile(label(c, cards.filter { topic(it) == c }), learnFilter == c) { pick(c) })
                if (cats.isNotEmpty() && words.any { it.cat.isEmpty() })
                    tiles.add(Tile(label(t("learn_nocat"), words.filter { it.cat.isEmpty() }), learnFilter == "") { pick("") })
                for (set in Sets.names(this, l)) {
                    val name = Sets.title(this, set, uiNow())
                    if (name in cats) continue
                    val pairs = Sets.words(this, set, l, tgNow)
                    if (pairs.isEmpty()) continue
                    tiles.add(Tile("＋ $name", false, true) { take(name, pairs, l, Sets.readings(this, set, l, tgNow)) })
                }
                fill(topicGrid, tiles)
                topicsHead.visibility = if (tiles.isEmpty()) View.GONE else View.VISIBLE
                // The how-to only while there is no word card in ANY language: tied
                // to the language on the wheel it came and went above the wheels as
                // they turned, and the page jumped under the finger (owner 261206).
                wordsBody.visibility = if (allCards.none { !isAlphabet(it) }) View.VISIBLE else View.GONE

                val wordList = (if (isAlphaFilter(learnFilter)) cards else shownCards).filter { !isAlphabet(it) }
                wordsHead.text = (if (learnShowWords) "▾ " else "▸ ") + t("words_head") + " (${wordList.size})"
                wordsBox.visibility = if (learnShowWords) View.VISIBLE else View.GONE
                deckBox.removeAllViews()
                if (cards.isEmpty()) deckBox.addView(small(t("learn_empty")))
                if (learnShowWords) for (c in wordList) {
                    val tr = trOf(c.lang, c.word, c.tr) ?: if (gk(c.lang, c.word) in learnGlosses) t("learn_notr") else null
                    deckBox.addView(line(c.word, tr, if (learnFilter == topic(c)) "" else topic(c),
                        c.cat.endsWith(Script.name(Script.Mode.MORSE)), { learnEdit(c) { reload(); refresh() } },
                        smallButton("✎") { learnEdit(c) { reload(); refresh() } },
                        smallButton("✕") { unlearn(c) }))
                }
                myBox.removeAllViews()
                val inDeck = cards.map { learnKey(it) }.toSet()
                if (mine.isEmpty()) myBox.addView(small(t("words_none")))
                mineHead.text = (if (learnShowMine) "▾ " else "▸ ") + t("learn_kbd_words") + " (${mine.size})"
                mineSection.visibility = if (learnShowMine) View.VISIBLE else View.GONE
                if (learnShowMine) for (w in mine) {
                    val k = gk(l, w)
                    val tr = trOf(l, w) ?: if (k in learnGlosses) "—" else null
                    val buttons = ArrayList<Button>()
                    if (k !in inDeck) buttons.add(smallButton(t("learn_add")) {
                        Learn.add(this, l, w, null); toast("${t("learn_added")}: $w"); reload(); refresh()
                    })
                    buttons.add(smallButton(t("words_remove")) {
                        UserWords.remove(this, l, w); toast("${t("words_removed")}: $w"); reload(); refresh()
                    })
                    myBox.addView(line(w, tr, "", false, null, *buttons.toTypedArray()))
                }
            } else {
                val alpha = cards.filter { isAlphabet(it) }
                alphaBody.visibility = if (alpha.isEmpty()) View.VISIBLE else View.GONE
                val (all, from, to) = wheelPair()
                setWheel(fromWheel, all.map { it.name }.toTypedArray(), all.indexOf(from))
                setWheel(toWheel, all.map { it.name }.toTypedArray(), all.indexOf(to))
                val everyOn = learnFilter == ALL_ALPHA && alpha.isNotEmpty()
                alphaWheels.alpha = if (everyOn) 0.45f else 1f
                alphaNote.removeAllViews()
                if (from == to) alphaNote.addView(small("${from.name} = ${to.name}"))
                drawSheet(from, to)
                val letterList = (if (isAlphaFilter(learnFilter)) shownCards else cards).filter { isAlphabet(it) }
                    .sortedWith(compareBy({ topic(it) }, { it.tr }))
                lettersHead.text = (if (learnShowLetters) "▾ " else "▸ ") + t("learn_my_letters") + " (${letterList.size})"
                lettersBox.visibility = if (learnShowLetters) View.VISIBLE else View.GONE
                lettersBox.removeAllViews()
                if (learnShowLetters) {
                    if (letterList.isEmpty()) lettersBox.addView(small(t("learn_empty")))
                    for (c in letterList) lettersBox.addView(line(c.word, c.tr,
                        if (learnFilter == topic(c)) "" else topic(c), c.cat.endsWith(Script.name(Script.Mode.MORSE)), null,
                        smallButton("✕") { unlearn(c) }))
                }
            }
        }
        showCard()
    }
    learnRefresh = { reload(); refresh() }
    // A typing course the app was closed in left the keyboard on Thai.
    if (!typingOpen) Course.giveBack(this)
    reload()
    refresh()
}

/** Study after a language switch in the middle of a pass; set when the tab is built. */
private var beginRef: (Boolean) -> Unit = {}

/** Edit a card: translation, category (the ones in use as buttons), note, example. */
internal fun SetupActivity.learnEdit(card: Learn.Card, after: () -> Unit) {
    val d = resources.displayMetrics.density
    val pad = (20 * d).toInt()
    val prefs = getSharedPreferences("isv_collector", android.content.Context.MODE_PRIVATE)
    val cats = Learn.categories(Learn.cards(this).filter { it.lang == card.lang })
    val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
    val trBox = EditText(this).apply { hint = t("learn_tr"); setText(card.tr) }
    form.addView(trBox)
    // Offered from the dictionary; kept as the card's own only when changed.
    var offered: String? = null
    if (card.tr.isEmpty()) Thread {
        val g = Learn.gloss(this, card.lang, card.word)
        if (g != null) runOnUiThread { if (trBox.text.isEmpty()) { offered = g; trBox.setText(g) } }
    }.start()
    val catBox = EditText(this).apply { hint = t("learn_cat"); setText(card.cat); isSingleLine = true }
    form.addView(catBox)
    if (cats.isNotEmpty()) {
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (c in cats) chips.addView(Button(this).apply {
            text = c; isAllCaps = false; narrow(this); setOnClickListener { catBox.setText(c) }
        })
        form.addView(HorizontalScrollView(this).apply { addView(chips) })
    }
    val noteBox = EditText(this).apply { hint = t("learn_note"); setText(card.note) }
    val exBox = EditText(this).apply { hint = t("learn_ex"); setText(card.ex) }
    form.addView(noteBox)
    form.addView(exBox)
    AlertDialog.Builder(this)
        .setTitle(card.word)
        .setView(form)
        .setPositiveButton(t("learn_save")) { _, _ ->
            val tr = trBox.text.toString().trim()
            card.tr = if (tr == offered) "" else tr
            card.cat = catBox.text.toString().trim()
            card.note = noteBox.text.toString().trim()
            card.ex = exBox.text.toString().trim()
            Learn.update(this, card)
            // Saved by hand: never taken for a dictionary's answer in another
            // language (iOS test review 261205).
            val own = HashSet(prefs.getStringSet("learn_own_tr", emptySet()) ?: emptySet())
            val k = card.lang + "\t" + card.word
            if (card.tr.isEmpty()) own.remove(k) else own.add(k)
            prefs.edit().putStringSet("learn_own_tr", own).apply()
            after()
        }
        .setNegativeButton(t("learn_cancel"), null)
        .show()
}
