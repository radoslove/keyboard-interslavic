package com.radoslove.interslavic

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/** Whether the course screen is open (🎓 must not give the keyboard back then). */
internal var typingOpen = false

/**
 * One stage of the typing course on the screen (iOS `TypingCourseView`,
 * 261205): the reading chips, the sound switch, ✕, a bar of the lesson, the
 * syllables (or signs of a drill) as tiles, the word clean with its meaning,
 * the box, and a picture of the keyboard with the next key yellow. Typed on
 * the real keyboard, which writes Thai while the course is open.
 * [review]: the words typed before in this lesson, in another order, nothing recorded.
 */
internal fun SetupActivity.openTypingCourse(review: Boolean, after: () -> Unit) {
    val d = resources.displayMetrics.density
    val prefs = getSharedPreferences("isv_collector", android.content.Context.MODE_PRIVATE)
    val dark = col("#000000", "#FFFFFF") == Color.WHITE
    val dlg = Dialog(this, if (dark) android.R.style.Theme_DeviceDefault_NoActionBar
        else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
    typingOpen = true
    Speak.init(this)
    val cMuted = col("#5F6B73", "#8A99A1")
    val cEdge = col("#7D8C96", "#5F6B73")
    val cSurface = col("#ECEFF1", "#262A2E")
    val cChosen = col("#DCE5FB", "#2A3550")
    val cAccent = Color.parseColor("#3A66D9")
    val cYellow = Color.parseColor("#F5C400")
    val cGreen = Color.parseColor("#2E9D4E")

    val state = Course.load(this)
    var again: List<Course.Target> = emptyList()
    val typedNow = HashSet<String>()
    var at = 0
    var lookAt: String? = null
    var heard = 0
    var showLat = prefs.getBoolean("kurs_zapis_lat", true)
    var showIpa = prefs.getBoolean("kurs_zapis_ipa", true)
    var sounds = prefs.getBoolean("kurs_dzwiek", true)

    fun stage() = Course.thai[state.etap]
    fun targets(): List<Course.Target> = if (review) again else Course.targets(this, stage())
    fun target(): Course.Target = targets().let { if (it.isEmpty()) Course.Target("", false) else it[minOf(at, it.size - 1)] }
    fun done(t: Course.Target) = if (review) t.text in typedNow else Course.done(state, t, state.etap)
    fun stageDone(i: Int) = Course.stageDone(this, state, i)

    val box = EditText(this).apply {
        textSize = 26f
        gravity = Gravity.CENTER
        isSingleLine = true
        imeOptions = EditorInfo.IME_ACTION_GO
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setPadding((10 * d).toInt(), (8 * d).toInt(), (44 * d).toInt(), (8 * d).toInt())
    }
    fun progress(): Pair<Int, Boolean> {
        val want = target().text.codePoints().toArray()
        val got = Course.clean(box.text.toString())
        var n = 0
        while (n < got.size && n < want.size && got[n] == want[n]) n++
        return n to (n < got.size)
    }

    fun ipa(sign: String) = Thai.IPA[sign] ?: Thai.IPA["อ$sign"] ?: Thai.IPA[sign + "อ"] ?: ""
    fun spoken(sign: String) = when {
        Thai.IPA[sign] != null -> sign
        Thai.IPA[sign + "อ"] != null -> sign + "อ"
        Course.isMark(sign) -> "อ$sign"
        else -> sign
    }
    /** A consonant by the voice, a vowel sign by the recording of its sound. */
    fun play(sign: String) {
        if (Thai.IPA[sign] == null) {
            val base = ipa(sign).replace("ː", "")
            if (Speak.hasSound(base)) { Speak.sound(base); return }
        }
        Speak.say(spoken(sign), Lang.TH)
    }
    /** Under a sign: the nearest letter and the IPA, each when chosen. */
    fun sound(sign: String): String {
        val i = ipa(sign)
        if (i.isEmpty()) return ""
        var letter = Alphabets.sound(i, Choice.LATIN, Choice.THAI, AppCtx.ui).split(" · ")[0]
        if (letter == i && !i.all { it.code < 128 && it.isLetter() }) letter = ""
        return listOf(if (showLat) letter else "", if (showIpa) "[$i]" else "").filter { it.isNotEmpty() }.joinToString(" ")
    }

    // ---- the screen ----
    val page = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
        setBackgroundColor(col("#FAFAFA", "#1B1F22"))
    }
    fun chipLook(b: Button, on: Boolean) {
        b.background = GradientDrawable().apply {
            cornerRadius = 16 * d
            setColor(if (on) cChosen else cSurface)
            setStroke(((if (on) 2 else 1) * d).toInt(), if (on) cAccent else cEdge)
        }
        b.setTextColor(cText)
        b.stateListAnimator = null
    }
    lateinit var redraw: () -> Unit
    val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    fun chip(label: String, get: () -> Boolean, set: (Boolean) -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f; narrow(this)
        chipLook(this, get())
        setOnClickListener { set(!get()); chipLook(this, get()); redraw() }
    }.also { top.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * d).toInt() }) }
    chip(ThaiRoman.LABEL, { showLat }) { showLat = it; prefs.edit().putBoolean("kurs_zapis_lat", it).apply() }
    chip(Ipa.LABEL, { showIpa }) { showIpa = it; prefs.edit().putBoolean("kurs_zapis_ipa", it).apply() }
    val soundBtn = Button(this).apply {
        isAllCaps = false; textSize = 13f; narrow(this)
        fun look() { text = if (sounds) "🔊" else "🔇"; chipLook(this, sounds) }
        look()
        setOnClickListener { sounds = !sounds; prefs.edit().putBoolean("kurs_dzwiek", sounds).apply(); look() }
    }
    top.addView(soundBtn)
    top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    top.addView(Button(this).apply {
        text = "✕"; isAllCaps = false; textSize = 16f; narrow(this); chipLook(this, false)
        setOnClickListener { dlg.dismiss() }
    })
    page.addView(top)
    val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        progressTintList = android.content.res.ColorStateList.valueOf(cAccent)
    }
    page.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (10 * d).toInt()).apply { topMargin = (6 * d).toInt() })
    val tilesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val tilesScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tilesRow) }
    page.addView(tilesScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (8 * d).toInt() })
    val targetBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; minimumHeight = (70 * d).toInt() }
    page.addView(targetBlock)
    val boxRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val boxFrame = FrameLayout(this)
    boxFrame.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    val tick = TextView(this).apply { text = "✓"; textSize = 22f; setTextColor(cGreen); visibility = View.GONE; setPadding(0, 0, (12 * d).toInt(), 0) }
    boxFrame.addView(tick, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
    boxRow.addView(boxFrame, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    fun bigButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 17f; narrow(this)
        background = GradientDrawable().apply { cornerRadius = 18 * d; setColor(cAccent) }
        setTextColor(Color.WHITE)
        setOnClickListener { onClick() }
    }
    val goBtn = bigButton("→") {}
    val nextBtn = bigButton("") {}
    boxRow.addView(goBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = (8 * d).toInt() })
    boxRow.addView(nextBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = (8 * d).toInt() })
    page.addView(boxRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * d).toInt() })
    val addedLine = TextView(this).apply { textSize = 12f; setTextColor(cMuted) }
    page.addView(addedLine)
    val board = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    page.addView(board, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (10 * d).toInt() })

    fun open(i: Int) {
        state.etap = i
        Course.save(this, state)
        lookAt = null
        heard = 0
        box.setText("")
        at = targets().indexOfFirst { !done(it) }.coerceAtLeast(0)
        redraw()
    }
    /** On to the next thing to type; a word stays until asked (owner 261205). */
    fun advance() {
        val ts = targets()
        heard = 0
        box.setText("")
        val i = ts.indices.firstOrNull { it > at && !done(ts[it]) } ?: ts.indices.firstOrNull { !done(ts[it]) }
        when {
            i != null -> at = i
            review -> { dlg.dismiss(); return }
            at + 1 < ts.size -> at++
        }
        redraw()
    }
    goBtn.setOnClickListener { advance() }
    nextBtn.setOnClickListener { open(state.etap + 1) }

    fun keycap(label: String, lit: Boolean, step: Int?, w: Int) = FrameLayout(this).apply {
        background = GradientDrawable().apply {
            cornerRadius = 5 * d
            setColor(if (lit) Color.argb(102, 245, 196, 0) else cSurface)
            setStroke(((if (lit) 2 else 1) * d).toInt(), if (lit) cYellow else cEdge)
        }
        addView(TextView(this@openTypingCourse).apply {
            text = label; textSize = 16f; gravity = Gravity.CENTER; setTextColor(cText); maxLines = 1
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (lit && step != null) addView(TextView(this@openTypingCourse).apply {
            text = step.toString(); textSize = 8f; setTypeface(typeface, Typeface.BOLD); setTextColor(cText)
            setPadding((2 * d).toInt(), 0, 0, 0)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        layoutParams = LinearLayout.LayoutParams(w, (32 * d).toInt()).apply { marginEnd = (3 * d).toInt() }
    }
    fun find(sign: String): Triple<Int, Int, Boolean>? {
        val ch = sign.codePoints().toArray().firstOrNull()?.let { String(Character.toChars(it)) } ?: return null
        for ((r, row) in Course.base.withIndex()) { val c = row.indexOf(ch); if (c >= 0) return Triple(r, c, false) }
        for ((r, row) in Course.upper.withIndex()) { val c = row.indexOf(ch); if (c >= 0) return Triple(r, c, true) }
        return null
    }
    fun drawBoard() {
        board.removeAllViews()
        val (n, wrong) = progress()
        val want = target().text.codePoints().toArray()
        val next = lookAt ?: if (wrong || n >= want.size) null else String(Character.toChars(want[n]))
        val hit = next?.let { find(it) }
        val back = lookAt == null && wrong
        val width = resources.displayMetrics.widthPixels - (24 * d).toInt()
        val w = ((width - 3 * d * 11) / 12).toInt()
        val rows = if (hit?.third == true) Course.upper else Course.base
        for ((r, row) in rows.withIndex()) board.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, (3 * d).toInt())
            if (r == 3) addView(keycap("⇧", hit?.third == true, 1, w))
            for ((c, k) in row.withIndex())
                addView(keycap(Course.shown(k), hit?.first == r && hit.second == c, if (hit?.third == true) 2 else null, w))
            if (r == 3) addView(keycap("⌫", back, null, w))
        })
    }
    fun tileView(on: Boolean, w: Int, tap: () -> Unit, vararg lines: Pair<String, Float>) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        minimumHeight = (50 * d).toInt()
        background = GradientDrawable().apply { cornerRadius = 12 * d; setColor(if (on) cChosen else cSurface) }
        for ((s, size) in lines) addView(TextView(this@openTypingCourse).apply {
            text = s; textSize = size; gravity = Gravity.CENTER; maxLines = 1
            setTextColor(if (size > 15) cText else cMuted)
        })
        setOnClickListener { tap() }
        layoutParams = LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * d).toInt() }
    }
    fun drawTiles() {
        tilesRow.removeAllViews()
        val t = target()
        val syl = if (t.word) Course.syllables[t.text] ?: emptyList() else emptyList()
        val signs = if (t.word) emptyList() else t.text.codePoints().toArray().map { String(Character.toChars(it)) }.distinct()
        val n = maxOf(if (t.word) syl.size else signs.size, 1)
        val width = resources.displayMetrics.widthPixels - (24 * d).toInt()
        val w = maxOf((56 * d).toInt(), ((width - 6 * d * (n - 1)) / n).toInt())
        var now = -1
        if (t.word) {
            var left = progress().first
            now = syl.size - 1
            for ((i, s) in syl.withIndex()) { left -= s.text.codePointCount(0, s.text.length); if (left < 0) { now = i; break } }
        }
        for ((i, s) in syl.withIndex()) {
            val lines = mutableListOf(s.text to 24f)
            if (showLat && s.lat.isNotEmpty()) lines.add(s.lat to 11f)
            if (showIpa) lines.add("[${s.ipa}]" to 11f)
            tilesRow.addView(tileView(i == now, w, { Speak.say(s.text, Lang.TH) }, *lines.toTypedArray()))
        }
        for (s in signs) tilesRow.addView(tileView(lookAt == s, w, {
            lookAt = if (lookAt == s) null else s; play(s); drawBoard(); drawTiles()
        }, Course.shown(s) to 26f, sound(s) to 11f))
        if (now >= 0) tilesScroll.post { tilesRow.getChildAt(now)?.let { tilesScroll.smoothScrollTo(maxOf(0, it.left - tilesScroll.width / 3), 0) } }
    }
    fun drawTarget() {
        targetBlock.removeAllViews()
        val t = target()
        if (t.word) {
            targetBlock.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                addView(TextView(this@openTypingCourse).apply { text = t.text; textSize = 38f; setTextColor(cText) })
                if (Speak.can(Lang.TH)) addView(TextView(this@openTypingCourse).apply {
                    text = "🔊"; textSize = 20f; setPadding((10 * d).toInt(), 0, 0, 0)
                    setOnClickListener { Speak.say(t.text, Lang.TH) }
                })
            })
            val syl = Course.syllables[t.text] ?: emptyList()
            val lat = if (showLat) syl.map { it.lat }.filter { it.isNotEmpty() }.joinToString("-") else ""
            val ipaLine = if (showIpa && syl.isNotEmpty()) "[" + syl.joinToString(".") { it.ipa } + "]" else ""
            // Only for a word of several syllables: for one the tile says the same.
            if (syl.size > 1 && (lat + ipaLine).isNotEmpty()) targetBlock.addView(TextView(this).apply {
                text = listOf(lat, ipaLine).filter { it.isNotEmpty() }.joinToString("  "); textSize = 13f
                setTextColor(cMuted); gravity = Gravity.CENTER; maxLines = 1
            })
            targetBlock.addView(TextView(this).apply { text = Course.meaning(this@openTypingCourse, t.text); textSize = 15f; setTextColor(cText); gravity = Gravity.CENTER })
        } else {
            targetBlock.addView(TextView(this).apply {
                text = t.text.codePoints().toArray().joinToString(" ") { Course.shown(String(Character.toChars(it))) }
                textSize = 38f; setTextColor(cText); gravity = Gravity.CENTER
            })
        }
    }
    redraw = {
        val ts = targets()
        bar.max = maxOf(ts.size, 1)
        bar.progress = ts.count { done(it) }
        val (n, wrong) = progress()
        val t = target()
        val right = !wrong && t.text.isNotEmpty() && n == t.text.codePointCount(0, t.text.length)
        // A wrong sign: a yellow frame; typed right: a green one with a tick (owner 261205).
        box.background = GradientDrawable().apply {
            cornerRadius = 12 * d
            setColor(cSurface)
            setStroke(((if (wrong || right) 2 else 1) * d).toInt(), if (wrong) cYellow else if (right) cGreen else cEdge)
        }
        tick.visibility = if (right) View.VISIBLE else View.GONE
        val all = !review && stageDone(state.etap)
        goBtn.visibility = if (done(t) && Course.clean(box.text.toString()).size == t.text.codePointCount(0, t.text.length) &&
            (review || !all || at + 1 < ts.size)) View.VISIBLE else View.GONE
        val hasNext = !review && all && state.etap + 1 < Course.thai.size
        nextBtn.visibility = if (hasNext) View.VISIBLE else View.GONE
        nextBtn.text = "→ ${state.etap + 2}"
        addedLine.visibility = View.GONE
        if (!review && all) Course.takeSet(this, state.etap)?.let {
            addedLine.text = "${t("learn_added")}: $it"; addedLine.visibility = View.VISIBLE
        }
        drawTiles(); drawTarget(); drawBoard()
    }

    /** Every sign typed is heard, the wrong one too; the finished word whole. */
    fun hear(n: Int, wrong: Boolean) {
        val got = Course.clean(box.text.toString())
        val prev = heard
        heard = got.size
        if (!sounds || got.size <= prev || got.isEmpty()) return
        val t = target()
        if (t.word && !wrong && n == t.text.codePointCount(0, t.text.length)) Speak.say(t.text, Lang.TH)
        else play(String(Character.toChars(got.last())))
    }
    fun check() {
        lookAt = null
        val (n, wrong) = progress()
        hear(n, wrong)
        val t = target()
        if (t.text.isNotEmpty() && !wrong && n == t.text.codePointCount(0, t.text.length) && !done(t)) {
            val k = state.etap.toString()
            if (review) typedNow.add(t.text) else {
                (if (t.word) state.zrobione else state.klawisze).getOrPut(k) { ArrayList() }.add(t.text)
                Course.save(this, state)
                if (stageDone(state.etap)) Course.takeSet(this, state.etap)
            }
            box.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
            // Nothing goes on by itself: → or Return (owner 261205).
        }
        redraw()
    }
    box.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) = check()
    })
    box.setOnEditorActionListener { _, action, ev ->
        if (action == EditorInfo.IME_ACTION_GO || action == EditorInfo.IME_ACTION_DONE ||
            (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)) {
            if (done(target())) advance()
            true
        } else false
    }

    // The keyboard writes Thai while the course is open, and goes back after it.
    Course.takeKeyboard(this)
    if (review) again = Course.typedWords(state, state.etap).shuffled().map { Course.Target(it, true) }
    at = targets().indexOfFirst { !done(it) }.coerceAtLeast(0)
    // Stages typed to the end before this build give their words too.
    for (i in Course.thai.indices) if (stageDone(i)) Course.takeSet(this, i)
    redraw()

    // Edge to edge since targetSdk 35: the screen keeps clear of the status bar itself.
    val scroll = ScrollView(this).apply { addView(page) }
    scroll.setOnApplyWindowInsetsListener { v, insets ->
        val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
    dlg.setContentView(scroll)
    dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    dlg.setOnDismissListener {
        typingOpen = false
        Course.giveBack(this)
        after()
    }
    dlg.show()
    box.requestFocus()
    box.postDelayed({
        (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(box, 0)
    }, 400)
}
