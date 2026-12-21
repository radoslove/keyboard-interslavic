package com.radoslove.interslavic

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.media.AudioManager
import android.os.Handler
import android.view.HapticFeedbackConstants
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * "It types" milestone (android_PLAN.md M1). Two layers:
 *  - letters: three rows + shift + backspace + space + return + globe, with
 *    `.` and `,` on the bottom row and `?123` to reach the symbol layer;
 *  - symbols: digits + common symbols, with the canonical MS punctuation
 *    „ ” – — as direct keys (docs/ms-latin-table.md).
 *
 * A base letter reaches its accent (c/s/z/e) or digraph (d/l/n) two ways, per
 * android_PLAN.md M1: LONGPRESS (hold) *and* FLICK (a quick upward swipe on the
 * key). Both commit the same thing; the flick is the fast habit that also has
 * to work on iOS, where it is the only accent gesture the OS allows. Shift
 * controls the case of the letter and of the accent/digraph.
 *
 * Deliberately a plain View: the headless build gets no Compose / resource
 * surprises, and behaviour is verified on a real device, never assumed —
 * flick thresholds especially have behaved differently on hardware.
 */
@SuppressLint("ViewConstructor", "SetTextI18n", "ClickableViewAccessibility")
/** Languages whose glide strip does NOT add the winner's other endings: they
 *  inflect little, and `Haus` -> `Haut`, `Haupt` would only be noise. */
private val NO_ENDING_ROW = setOf(Lang.DE, Lang.EN, Lang.NB, Lang.ISC, Lang.DA, Lang.SV)

/** German words after which a glide's case twin is the NOUN (`das Leben`). */
private val DE_BEFORE_NOUN = setOf(
    "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem", "einer", "eines",
    "kein", "keine", "keinen", "keinem", "keiner", "mein", "meine", "meinen", "meinem", "meiner",
    "dein", "deine", "deinen", "deinem", "sein", "seine", "seinen", "seinem", "unser", "unsere",
    "dieser", "diese", "dieses", "diesen", "diesem", "jeder", "jede", "jedes", "guten", "gute",
    "zum", "zur", "im", "am", "vom", "beim", "ins", "ans", "fürs", "beim",
)

/** ... and after which it is the lowercase word (`wir leben`, `bis morgen`). */
private val DE_BEFORE_LOWER = setOf(
    "ich", "du", "er", "es", "wir", "man", "will", "willst", "wollen", "kann", "kannst",
    "können", "muss", "musst", "müssen", "soll", "sollst", "sollen", "darf", "dürfen",
    "möchte", "möchten", "mag", "zu", "nicht", "gern", "gerne", "bis",
)

class KeyboardView(
    context: Context,
    private val service: ImeService,
) : LinearLayout(context) {

    private var shift = false          // uppercase active now (one-shot OR locked)
    private var capsLocked = false     // caps-lock: stays until turned off
    private var lastShiftTapMs = 0L    // double-tap-to-lock window
    /** Shift set by the KEY rather than by the text. While it is on, the
     *  automatic re-arm ([rearmShift]) keeps its hands off. */
    private var shiftByHand = false
    /** The text the shift key last re-cased ([cycleCase]), so the next press can
     *  go on from `Word` to `WORD`. Any other key ends the run. */
    private var recased: String? = null

    /** The caret was last moved by hand (not by our own typing): the word
     *  before it is finished, so shift re-cases it ([cycleCase]). */
    private var caretByHand = false
    /** Backspace took the space or mark after a word and stopped at its last
     *  letter: that word is finished, so shift re-cases it too (owner 261201). */
    private var backToWord = false
    private val doubleTapMs = 300L
    private var symbols = false
    /** The `123` page was opened by a number field, not by the key. */
    private var symbolsByField = false
    /** The `#+=` page of the symbol layer (iOS 559a71f). */
    private var symbolsPage2 = false
    /** The emoji panel, in place of the letter rows (iOS 0.4.2). */
    private var emoji = false

    /** The keyboard's own settings, in place of the letter rows (iOS 0.5.3).
     *  Opened by the same gesture on both phones: hold `123`, slide to the gear. */
    private var settingsOpen = false
    private val EMOJI_PER_ROW = 8

    private val flickHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressMs = 300L

    // Background thread for the swipe decode so the glide never janks.
    private val decodeThread = HandlerThread("swipe-decode").apply { start() }
    private val decodeHandler = Handler(decodeThread.looper)
    /** The main thread's own handler: a glide's result goes back through it,
     *  not through `View.post`, which silently queues forever on a view that
     *  was detached meanwhile (a rebuilt keyboard) - 261206. */
    private val mainHandler = Handler(android.os.Looper.getMainLooper())
    /** Decode watchdog (261206): the id of the glide whose result has not
     *  reached [commitSwipeResult] yet, 0 when none is outstanding. */
    @Volatile private var decodeOutstanding = 0
    private var decodeIds = 0

    // Prediction bar (M2). The strip is a single persistent view whose three
    // slots are updated on every keystroke; render() only re-parents it.
    private val suggestionViews = ArrayList<TextView>(3)
    // Declared ABOVE `init`: render() runs there and builds the strip, and a
    // property declared below it would still be null then (3.11.14 crashed on
    // open) or be reset to its initial value right after.
    private val journal = ArrayList<MutableList<Step>>()
    private val redoStack = ArrayList<List<Step>>()
    private var lastStepAt = 0L
    /** When the keyboard last changed the field (edit, undo, redo), iOS `lastOwnChangeAt`. */
    private var lastOwnChangeAt = 0L
    private var recording = true
    private var undoBtn: android.view.View? = null
    private var redoBtn: android.view.View? = null
    private var titloBtn: android.view.View? = null
    /** Interslavic Glagolitic, layout 261124 (iOS `Layout.isvGlagShift`). */
    @Volatile private var isvGlag = false
    /** The last letter typed in Interslavic Glagolitic was ḍ (no dzelo after it). */
    private var isvSplitD = false
    /** A finger is on the keyboard (DOWN seen, UP/CANCEL not yet). */
    private var touchActive = false
    /** A render() asked for while [touchActive], done when the finger lifts. */
    private var renderPending = false
    /** The typeface keys, popups and chips draw with ([GlagFont]); set in render(). */
    @Volatile private var face: android.graphics.Typeface = android.graphics.Typeface.DEFAULT
    private val suggestionStrip: android.view.View by lazy { buildSuggestionStrip() }
    private var currentWord = ""
    // Per-slot state: the word to act on, and whether the slot is a "save this
    // MISS" chip (true) rather than an ordinary prediction (false).
    /** Chips in the suggestion strip. ONE number governs the views and every
     *  array that describes them - when these drifted apart (6 views, 3-slot
     *  arrays) the keyboard threw out of bounds on every refresh, which the
     *  system shows as the keyboard switching itself off after each word. */
    // Twelve chips, not six (owner 261221): while a word is being typed the
    // strip offers as many completions as it can hold, best first, and
    // scrolls. Six left room for two words after `＋`, so a longer word
    // (`doszlifować` at `dosz`) only surfaced after several more letters.
    private val SLOTS = 12
    private val slotWord = arrayOfNulls<String>(SLOTS)
    private val slotIsSave = BooleanArray(SLOTS)
    private val slotIsSwipeAlt = BooleanArray(SLOTS)
    private val slotIsUndo = BooleanArray(SLOTS)
    /** The slot holds a remembered e-mail address ([Emails]). */
    private val slotIsEmail = BooleanArray(SLOTS)

    // Swipe / glide decoding (M4). letterKeyViews lets us hit-test which key the
    // finger is over as it crosses the board.
    private val letterKeyViews = ArrayList<Pair<Char, TextView>>()
    private var swiping = false
    private var swipeStartKey: Char? = null
    /** Shift as it stood when the GESTURE BEGAN.
     *
     *  A one-shot capital belongs to the moment the finger went down, not to the
     *  moment the word is finally decoded. Reading `shift` at commit time is the
     *  same mistake the typed-prediction path already documents ("shift is
     *  one-shot and long spent by then") - and a glide cannot use that path's
     *  remedy, because there is no typed prefix whose case could be read back.
     *  So the answer is captured up front and carried through the gesture. */
    private var swipeShift = false
    /** Caps-lock as it stood when the gesture began - same reasoning as
     *  [swipeShift]. Without it a locked keyboard still produced `Velmi`
     *  instead of `VELMI`, because the glide only ever touched the first
     *  character. */
    private var swipeCaps = false
    private var swipeDownX = 0f
    private var swipeDownY = 0f
    /** The finger a glide follows. Two-thumb typing overlaps touches: when the
     *  first thumb lifted, "pointer 0" became the second one, the position jumped
     *  `m`->`a`, and a run of hand-typed letters was decoded as ONE glide -
     *  `master` typed by hand landed as `mastet`. */
    private var swipePointerId = -1
    /** When a letter was last TYPED (tapped); a touch right after is a tap too. */
    private var lastLetterTapMs = 0L
    private val swipePath = StringBuilder()
    private var lastSwipeWord = ""
    private var lastSwipeCandidates: List<String> = emptyList()
    /**
     * Words this user has just deleted after a glide, and how many times.
     *
     * Swiping the same shape ten times and getting the same wrong word ten times
     * is the keyboard refusing to take a hint. A backspace straight after a
     * glide is an explicit "not that one", so the word steps DOWN for the next
     * few attempts - repeatedly, if it keeps coming back.
     *
     * It is demoted, never banned: the guess may have been right and the
     * backspace a reflex, so it must stay reachable in the strip. That is why
     * this is a score penalty and not a filter.
     */
    private val rejectedStrikes = LinkedHashMap<String, Int>()
    private val REJECT_W = 12.0        // px-equivalent, per strike
    private val REJECT_MEMORY = 16     // words remembered, oldest dropped
    private var lastPreviewMs = 0L            // throttle the live in-glide preview
    /** The words the live preview shows now, and the chip the glide has slid
     *  onto (-1: none). Owner 261129: the strip showed `tylko` during the
     *  glide while the decoder kept committing `to` - sliding the thumb up onto
     *  a chip and lifting there types that chip. */
    private var previewWords: List<String> = emptyList()
    private var stripPick = -1
    private var backspaceInterval = 200L      // backspace-hold repeat, accelerates
    private var swipeJustCommitted = false   // true right after a glide, until any other key
    /**
     * When the glide that armed [swipeJustCommitted] landed.
     *
     * Used only to tell a letter that EXTENDS the glided word (`pisem` + `s`)
     * from one that starts the next word. Backspace no longer looks at it: the
     * first press after a glide takes the word whatever the delay, and an
     * ending is fixed by holding backspace.
     */
    private var swipeCommitAtMs = 0L
    /** Norwegian compounds are long (`søtningsstoff`) and take longer to read,
     *  so a letter typed after a Norwegian glide extends it for longer (isc 0.1.3). */
    private val SWIPE_WIPE_WINDOW_MS: Long
        get() = if (Lang.current(context) in setOf(Lang.NB, Lang.ISC, Lang.DA, Lang.SV)) 2500L else 1200L
    /** How long after a glide a letter may still complete a MORE frequent word. */
    private val LATE_EXTEND_MS = 8000L
    /** What the last whole-word wipe took out; read by a held backspace. */
    private var lastWipeRemoved = ""
    /** Set when a backspace press began with a wipe: holding trims instead. */
    private var trimAfterWipe = ""
    private var trimming = false

    /**
     * One-shot undo for a whole-word delete (glide-reject or held backspace).
     *
     * Deleting a whole word in one press is only safe if it is one press back.
     * [undoText] is the EXACT run of characters removed - word plus whatever
     * whitespace went with it - so putting it back is a verbatim restore
     * rather than a re-guess at the spacing. No stack: one action, offered as
     * the first chip, gone at the next key.
     */
    private var undoText = ""
    private var undoWord = ""
    private var undoArmed = false         // a WHOLE-WORD delete happened in this run
    private var undoMore = false          // the run holds more than one word
    private var undoRestoreRank = false   // the delete also un-counted the word
    // Smart space: a committed word carries NO trailing space; the space is
    // inserted BEFORE the next word instead, and punctuation attaches with no
    // space before it (Gboard-style).
    /** Whether the glide just committed was capitalised. Shift is one-shot and
     *  is spent the moment the word lands, so by the time an alternative is
     *  picked from the strip it is long gone - and the replacement came out
     *  lowercase even though the user had deliberately pressed shift. */
    private var lastSwipeCapitalized = false
    private var lastSwipeLocked = false
    private var pendingSpace = false
    // Glued to the word, no space before it. Apostrophes and CLOSING quotes
    // belong here too: without them smart space read `'` as the start of a new
    // word and pushed a space in front of it.
    private val ATTACH_PUNCT = ".,!?:;\u2026'\u2019\u201D\")]".toSet()

    /** Italian elision: right after `dell'` (a letter, then an apostrophe) the
     *  next word is written with no space before it - `dell'anno`. */
    private fun elidedBefore(ic: InputConnection): Boolean {
        if (Lang.current(context) !in Lang.ELISION) return false
        val b = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        return b.length == 2 && (b[1] == '\'' || b[1] == '\u2019') && b[0].isLetter()
    }

    /** Whether the next word is owed a space, from the text before the caret
     *  ([Spacing], owner 261209): none at the field or line start, none after
     *  an opening bracket or quote. A field that will not say what stands
     *  before the caret falls back to the owed space of the last word. */
    private fun owesSpace(ic: InputConnection): Boolean {
        val before = ic.getTextBeforeCursor(2, 0) ?: return pendingSpace
        return Spacing.leadSpace(before)
    }

    /** A character of a word: a letter, and in Ukrainian also the apostrophe
     *  inside one (`\u043F'\u044F\u0442\u044C`, `\u0441\u0456\u043C'\u044F`), or completions, `\uFF0B` and backspace by
     *  word would break the word in two at it (iOS 0.6.6). */
    private fun wordChar(c: Char, lang: String = Lang.current(context)): Boolean =
        c.isLetter() || Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
            (c == '\'' && lang in Lang.APOSTROPHE_IN_WORD)

    /** The editor, seen through Polish Glagolitic's wide word space: there a
     *  word space goes out as the en space U+2002 (phone fonts draw Glagolitic
     *  wide and the plain space narrow, so words ran together) and reads back as " ", one char for one, so every count of
     *  characters to delete stays right (iOS 0.6.14 `put` / `contextBefore`). */
    private val conn: InputConnection?
        get() {
            // The journal sits right on the field, under Morse, runes and the
            // wide space, so ↶ takes back the field's own characters (iOS `Doc`).
            val ic = Journal(service.currentInputConnection ?: return null)
            if (Script.morse(context)) return Morse.Conn(ic, Lang.current(context))
            Script.runes(context)?.let { return Runes.Conn(ic, it) }
            return if (Script.rewritesWord(context)) WideSpace(ic) else ic
        }

    private class WideSpace(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean =
            super.commitText(text?.toString()?.replace(' ', Script.WIDE_SPACE), newCursorPosition)
        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? =
            super.getTextBeforeCursor(n, flags)?.toString()?.replace(Script.WIDE_SPACE, ' ')
        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? =
            super.getTextAfterCursor(n, flags)?.toString()?.replace(Script.WIDE_SPACE, ' ')
    }

    /** Polish Glagolitic: the word being typed, in the keyboard's Latin (with
     *  the markers) and as it stands on screen. Kept from our own writes rather
     *  than read back from the text every time (iOS 0.6.23: some apps report
     *  the text before the cursor late, and a fast second letter joined wrong -
     *  "jak", "dzień"); any other key, a glide, a suggestion or a cursor move
     *  clears it. */
    private var glagWord: Pair<String, String>? = null

    /** In the wordlist or the user's own words; false while no list is loaded,
     *  so od-/pod-/nad-/przed- + z is never split on a guess (iOS `knowsWord`). */
    private fun knowsWord(word: String): Boolean {
        val lower = word.lowercase()
        if (Dictionary.contains(lower)) return true
        return UserWords.all(context).any { it.lowercase() == lower }
    }

    /** A whole word in the current script; in Polish Glagolitic with the
     *  od-/pod-/nad-/przed- + z split applied first (iOS `outWord`). */
    private fun outWord(latin: String): String =
        if (!Script.rewritesWord(context)) Script.out(context, latin)
        else Script.out(context, Script.splitPrefixD(latin) { knowsWord(it) })

    /** Polish Glagolitic: a typed letter may join the ones before it (c + z =
     *  ⱍ), so the word under the cursor is written again. The word so far is
     *  our own record if the text still ends with it, otherwise it is read
     *  back - only the part after the last glyph typed as such (ⰷ ⱉ ⰴⱐ), so
     *  those stay as the user chose them. Returns inserted minus deleted. */
    private fun glagType(ic: InputConnection, latin: String): Int {
        val before = ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()
        val w = glagWord
        val prev: Pair<String, String> = if (w != null && before.endsWith(w.second)) w else {
            val word = trailingWord(before)
            var cut = 0
            for (i in word.indices) if (Script.endsAtomic(word, i)) cut = i + 1
            val shown = word.substring(cut)
            Script.toLatin(context, shown) to shown
        }
        if (prev.second.isNotEmpty()) ic.deleteSurroundingText(prev.second.length, 0)
        val joined = Script.softenPL(prev.first + latin)
        val now = Script.out(context, joined)
        ic.commitText(now, 1)
        glagWord = joined to now
        return now.length - prev.second.length
    }

    /** Polish Glagolitic: the word is finished - split d + z after a prefix
     *  where it is two sounds (od-zyskać), then whatever ends it is written.
     *  Returns inserted minus deleted. */
    private fun finishGlagWord(ic: InputConnection): Int {
        val w = glagWord ?: return 0
        glagWord = null
        val fixed = Script.splitPrefixD(w.first) { knowsWord(it) }
        if (fixed == w.first) return 0
        if (ic.getTextBeforeCursor(w.second.length, 0)?.toString() != w.second) return 0
        ic.deleteSurroundingText(w.second.length, 0)
        val now = Script.out(context, fixed)
        ic.commitText(now, 1)
        return now.length - w.second.length
    }

    /** The word right before the cursor, as shown; a leading apostrophe is a
     *  quote mark, not part of it (iOS `trailingWord`). */
    private fun trailingWord(text: String): String {
        val lang = Lang.current(context)
        return text.takeLastWhile { wordChar(it, lang) }.trimStart('\'')
    }

    /** Smart space (default) owes the space to the NEXT thing typed, so
     *  punctuation lands tight against the word. Classic mode instead puts the
     *  space in immediately after a committed word, which is what people who
     *  learned to type on a desktop expect - and what someone editing in the
     *  middle of a sentence finds less surprising.
     *
     *  Read per use rather than cached: SharedPreferences keeps its values in
     *  memory after the first load, and a stale cache would leave the keyboard
     *  behaving one way while the setting screen says the other. */
    private val smartSpace: Boolean
        get() = context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE)
            .getBoolean("smart_space", true)
    private val SWIPE_RESAMPLE = 32
    // Resolution of the cheap first pass. Eight points is enough to throw out
    // the thousands of words whose route goes nowhere near the finger.
    private val COARSE_RESAMPLE = 8
    // Six, as before SLOTS grew: the decoder's own budget, not the strip's.
    private val SWIPE_CANDIDATES = 6
    // A touch that moved with at least this many samples is logged even when
    // it is typed as a letter (`tap_moved`, owner 261221). trailPts is flat
    // x, y, t, so `tap_short` (pts.size >= 9) already covers three samples.
    private val TAP_MOVED_SAMPLES = 2
    /** Soft end gate (mirrors swipe_eval END_SOFT / END_SOFT_REACH, 2026-11-12). */
    private val END_SOFT = 20.0
    private val END_SOFT_REACH = 1.8f
    /** Strip after a glide: alternatives at most this many key widths behind
     *  the winner (measured, see [swipeStrip]); farther ones only when their
     *  frequency byte is at least [STRIP_FAR_FREQ] (iOS `farAlternativeFreq`). */
    private val STRIP_MARGIN = 0.25f
    private val STRIP_FAR_FREQ = 150
    private val ANCHOR_KEYS = 3       // start-key candidates; 1 hid `pisati` behind `ležati`
    private val ANCHOR_MS = 120f      // how far back from each end anchorPoint looks
    // Velocity minima (see velocityPivots). Tuned in tools/swipe_eval.py against
    // synthetic glides at three dwell profiles, so no single style of swiper
    // sets them.
    private val V_SMOOTH = 5          // moving-average width over the speed curve
    private val V_RADIUS = 3          // a minimum must be the slowest sample within +/- this
    private val V_REL = 0.80f         // ...and slower than this share of the local mean
    private val V_MIN_SEP = 4         // samples; closer minima collapse into the slower one
    private val PIVOT_CAP = 1.6f      // in key widths - one bad pivot must not swamp the score
    private val W_LETTER = 0.55       // weight: every letter wants a pivot near it
    private val W_PIVOT = 0.30        // weight: every pivot wants a letter near it
    // Adaptive-ranking weights: how hard one prior use lifts a word.
    // px-equivalent of the shape score, times ln(1 + uses). Fitted 261129 on
    // the owner's 214 labelled Polish glides of the day: 20 -> 90.2 % picked
    // the wanted word (linear 8/use: 87.9 %, 8 * ln: 84.6 %, none: 63.1 %),
    // and 17/17 on the hand-labelled `tylko`/`świetnie` glides (linear: 4/17).
    private val USAGE_W_SWIPE = 20.0

    /** Shortest real glide, in key widths. A tap that rolls over a key edge
     *  travels a fraction of a key; the shortest real word glide, between two
     *  neighbouring keys, travels about one. */
    private val MIN_GLIDE_KEYS = 0.8f
    /** A touch this soon after a typed letter belongs to the typing run, not a glide. */
    private val TAP_RUN_MS = 250L

    /** How far above the intended key this thumb's touches land, in key widths
     *  ([Lift]). Read once per view and kept here, because the decode runs off
     *  the UI thread and must not touch preferences per gesture. */
    private var touchLift = Lift.get(context)
    /** The gesture that produced the word now sitting in the text: its raw (NOT
     *  lift-corrected) first and last point, and the key width they were
     *  measured at. Kept so that a word the user KEEPS can teach [Lift] where
     *  this thumb really sits; dropped the moment the word is rejected or
     *  replaced, because then the gesture says nothing about the thumb. */
    private var liftSample: FloatArray? = null
    private var liftSampleWord = ""

    /**
     * Light or dark ([Theme]: automatic with the phone, or chosen in the
     * settings). Every colour the keyboard draws comes from here. The view is
     * rebuilt when the system mode or the choice changes, so this is read once.
     */
    private val dark = Theme.isDark(context)
    private fun c(light: String, night: String) = Color.parseColor(if (dark) night else light)
    private val cBoard = c("#ECEFF1", "#1B1F22")
    private val cKey = c("#FFFFFF", "#3A3F44")
    private val cKeyPressed = c("#B0BEC5", "#68737C")
    private val cText = c("#1C2529", "#E8EAED")
    private val cStrip = c("#E0E4E7", "#24292D")
    private val cChipOn = c("#DCE3E7", "#3A444B")
    private val cBorder = c("#90A4AE", "#5F6B73")
    private val cShiftOne = c("#B0BEC5", "#56626B")
    private val cShiftLock = c("#78909C", "#8A9AA5")
    private val cUndoText = c("#4E342E", "#FFE0B2")
    private val cUndoBg = c("#FFE0B2", "#5D4037")
    private val cSaveText = c("#1B5E20", "#C8E6C9")
    private val cSaveBg = c("#C8E6C9", "#2E5E33")

    // Visible trail so the user can SEE the glide as it happens. Flat triples
    // (x, y, t) - the timestamp is what makes velocityPivots possible, and the
    // trail is the only place the raw gesture exists.
    private val trailPts = ArrayList<Float>(192)
    private var swipeT0 = 0L
    private val trailPath = Path()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        // 261201 (owner: "delikatniejsza smuga, a nie niebieska kreska"): the
        // theme's text colour, thin, and fading out behind the finger
        // (TRAIL_FADE_MS) instead of a fixed 9 dp light-blue line.
        color = cText
    }
    private val TRAIL_FADE_MS = 450f
    private val TRAIL_ALPHA = 0x70

    init {
        orientation = VERTICAL
        // A keyboard is a physical layout, not text: with the phone in Arabic
        // or Hebrew the rows came out mirrored (`p o i u y t r e w q`, shift
        // and backspace swapped; F-Droid tester, 3.3). Left to right always.
        layoutDirection = LAYOUT_DIRECTION_LTR
        setBackgroundColor(cBoard)
        setPadding(dp(3), dp(6), dp(3), dp(6))
        setWillNotDraw(false)        // a ViewGroup must be told to draw
        trailPaint.strokeWidth = dp(4).toFloat()
        // A theme chosen in the panel rebuilds the whole view; come back to the
        // panel, not to the letters, or the choice looks like it closed itself.
        if (service.reopenSettings) { service.reopenSettings = false; settingsOpen = true }
        render()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        previewTxt.typeface = face
        if (swiping && trailPts.size >= 6) {
            // Segment by segment: the newest are thickest and most opaque, the
            // oldest fade to nothing over TRAIL_FADE_MS, so the trail is a short
            // tapering wake behind the finger, not a drawn line.
            val now = trailPts[trailPts.size - 1]
            val wMax = dp(4).toFloat()
            val wMin = dp(1).toFloat()
            var i = 3
            while (i + 2 < trailPts.size) {
                val f = 1f - (now - trailPts[i + 2]) / TRAIL_FADE_MS
                if (f > 0f) {
                    trailPaint.alpha = (TRAIL_ALPHA * f).toInt()
                    trailPaint.strokeWidth = wMin + (wMax - wMin) * f
                    canvas.drawLine(trailPts[i - 3], trailPts[i - 2], trailPts[i], trailPts[i + 1], trailPaint)
                }
                i += 3
            }
        }
        previewText?.let { t ->
            val w = maxOf(previewKeyW * 1.3f, dp(46).toFloat())
            val h = dp(54).toFloat()
            val left = previewCx - w / 2f
            val right = previewCx + w / 2f
            var bottom = previewKeyTop - dp(4)
            var top = bottom - h
            if (top < 0f) { top = 0f; bottom = h }          // keep it on-screen for the top row
            val r = dp(8).toFloat()
            canvas.drawRoundRect(left, top, right, bottom, r, r, previewBg)
            canvas.drawRoundRect(left, top, right, bottom, r, r, previewBorder)
            previewTxt.textSize = dp(28).toFloat()
            val tw = previewTxt.measureText(t)
            if (tw > w - dp(8)) previewTxt.textSize = previewTxt.textSize * (w - dp(8)) / tw
            val fm = previewTxt.fontMetrics
            canvas.drawText(t, previewCx, (top + bottom) / 2f - (fm.ascent + fm.descent) / 2f, previewTxt)
        }
        popupItems?.let { items ->
            val r = dp(8).toFloat()
            val right = popupLeft + popupCell * items.size
            canvas.drawRoundRect(popupLeft, popupTop, right, popupBottom, r, r, previewBg)
            canvas.drawRoundRect(popupLeft, popupTop, right, popupBottom, r, r, previewBorder)
            // Scaled with the cell: a shrunk cell with full-size glyphs
            // would overlap its neighbours.
            previewTxt.textSize = minOf(dp(24).toFloat(), popupCell * 0.62f)
            val fm = previewTxt.fontMetrics
            val baseline = (popupTop + popupBottom) / 2f - (fm.ascent + fm.descent) / 2f
            val fullSize = previewTxt.textSize
            for (slot in popupOrder.indices) {
                val i = popupOrder[slot]
                val l = popupLeft + popupCell * slot
                // A thin line between cells, so several letters in one cell
                // do not read as part of the next (iOS 0.6.19).
                if (slot > 0) canvas.drawLine(l, popupTop + dp(6), l, popupBottom - dp(6), previewBorder)
                if (i == popupSel) {
                    canvas.drawRoundRect(l + 2f, popupTop + 2f, l + popupCell - 2f, popupBottom - 2f, r, r, popupSelBg)
                    previewTxt.color = Color.WHITE
                } else previewTxt.color = cText
                if (items[i] == APP_ITEM) {
                    val icon = appIcon
                    if (icon != null) {
                        val s = minOf(popupCell, popupBottom - popupTop) * 0.72f
                        val cx = l + popupCell / 2f
                        val cy = (popupTop + popupBottom) / 2f
                        icon.setBounds((cx - s / 2f).toInt(), (cy - s / 2f).toInt(),
                            (cx + s / 2f).toInt(), (cy + s / 2f).toInt())
                        icon.draw(canvas)
                        continue
                    }
                }
                val label = (if (items[i] == APP_ITEM) "⚙" else if (popupRaw) items[i]
                    else Script.label(context, items[i])).replace('\n', ' ')
                // Shrink a label that does not fit its cell instead of letting it
                // spill over (down to 0.4, as on iOS).
                previewTxt.textSize = fullSize
                val wTxt = previewTxt.measureText(label)
                val fit = popupCell * 0.88f
                if (wTxt > fit) previewTxt.textSize = maxOf(fullSize * 0.4f, fullSize * fit / wTxt)
                canvas.drawText(label, l + popupCell / 2f, baseline, previewTxt)
            }
            previewTxt.textSize = fullSize
            previewTxt.color = cText
        }
        langItems?.let { items ->
            val r = dp(10).toFloat()
            val cols = (items.size + langRows - 1) / langRows
            val right = langLeft + langColW * cols
            val bottom = langTop + langRowH * langRows
            canvas.drawRoundRect(langLeft, langTop, right, bottom, r, r, previewBg)
            canvas.drawRoundRect(langLeft, langTop, right, bottom, r, r, previewBorder)
            val base = minOf(dp(19).toFloat(), langRowH * 0.48f)
            for (i in items.indices) {
                val l = langLeft + langColW * (i / langRows)
                val t = langTop + langRowH * (i % langRows)
                if (i == langSel) {
                    canvas.drawRoundRect(l + 2f, t + 2f, l + langColW - 2f, t + langRowH - 2f, r, r, popupSelBg)
                    previewTxt.color = Color.WHITE
                } else previewTxt.color = cText
                // Full names, shrunk to the cell if one is too long for it.
                val label = if (items[i] == LANG_GEAR) "⚙" else langLabel(items[i])
                previewTxt.textSize = base
                val room = langColW - dp(12)
                val wide = previewTxt.measureText(label)
                if (wide > room) previewTxt.textSize = base * room / wide
                val fm = previewTxt.fontMetrics
                canvas.drawText(label, l + langColW / 2f, t + langRowH / 2f - (fm.ascent + fm.descent) / 2f, previewTxt)
            }
            previewTxt.color = cText
        }
    }

    // Hold on SPACE (iOS 0.6.3): the ticked languages as a
    // VERTICAL list of full names over the space bar - a horizontal strip of
    // codes was hard to notice. The keyboard cannot draw above its own top, so
    // when the rows do not fit above the space bar the list breaks into columns.
    private var langItems: List<String>? = null
    /** How a row of that list is named: a language, or an alphabet (script key). */
    private var langLabel: (String) -> String = { Lang.label(it) }
    /** Last row of the space-bar list (iOS 0.6.10: easier to find than
     *  under 123): lifting on it opens the panel. */
    // A getter, not a stored value: keys built in `init` read it before a
    // stored property declared below `init` is set (3.11.15 crashed on the
    // globe key with a null gear).
    private val LANG_GEAR: String get() = "\u0000gear"
    private var langLeft = 0f
    private var langTop = 0f
    private var langRowH = 0f
    private var langColW = 0f
    private var langRows = 1
    private var langSel = 0

    private fun showLangList(tv: TextView, langs: List<String>, selected: String? = null,
                             fixedRows: Int? = null) {
        langLabel = { Lang.label(it) }
        val row = tv.parent as? android.view.View ?: return
        hideKeyPreview()
        val keyTop = (row.top + tv.top).toFloat()
        val centre = row.left + tv.left + tv.width / 2f
        val n = langs.size
        langRowH = dp(40).toFloat()
        val maxRows = fixedRows ?: maxOf(1, ((keyTop - dp(6)) / langRowH).toInt())
        val cols = (n + maxRows - 1) / maxRows
        langRows = (n + cols - 1) / cols
        langColW = minOf(dp(170).toFloat(), (width - dp(4)).toFloat() / cols)
        val w = langColW * cols
        langLeft = (centre - w / 2f).coerceAtMost(width - w - dp(2)).coerceAtLeast(dp(2).toFloat())
        langTop = (keyTop - dp(4) - langRowH * langRows).coerceAtLeast(0f)
        langItems = langs
        // A grid of rows (the emoji key) opens with nothing chosen: only the
        // grid itself selects, like the other function-key strips.
        langSel = if (fixedRows != null) -1
            else langs.indexOf(selected ?: Lang.current(context)).coerceAtLeast(0)
        invalidate()
    }

    /** The cell under the finger, or none when the finger is not on the list:
     *  lifting on the key or beside the list does nothing (owner 261129 - it
     *  used to take the nearest cell, so a hold released at the bottom
     *  switched the language or the alphabet). [x] [y] in the key's coordinates. */
    private fun moveLangList(tv: TextView, x: Float, y: Float) {
        val items = langItems ?: return
        val row = tv.parent as? android.view.View ?: return
        val cols = (items.size + langRows - 1) / langRows
        val fx = row.left + tv.left + x
        val fy = row.top + tv.top + y
        val inside = fx >= langLeft && fx <= langLeft + langColW * cols &&
            fy >= langTop - dp(12) && fy <= langTop + langRowH * langRows + dp(2)
        val col = ((fx - langLeft) / langColW).toInt().coerceIn(0, cols - 1)
        val r = ((fy - langTop) / langRowH).toInt().coerceIn(0, langRows - 1)
        val i = if (!inside) -1 else minOf(col * langRows + r, items.size - 1)
        if (i != langSel) { langSel = i; invalidate() }
    }

    private fun closeLangList(): String? {
        val items = langItems ?: return null
        langItems = null
        invalidate()
        return items.getOrNull(langSel)
    }

    // Hold popup, as on iOS (7801f4b): every letter or mark the key holds, the
    // keyboard's own first. The finger slides along it to choose and the choice
    // lands on lift. It replaced a hold that committed its one letter at once -
    // which showed nothing but the key's own letter (`з`, not `ж`) above the
    // finger. Items are kept Latin and drawn through Script, like key labels.
    private var popupItems: List<String>? = null

    /** The strip item that opens the WHOLE app (settings, ✎, 🎓), drawn as the
     *  app's own launcher icon instead of a glyph (owner 2026-11-18: a gear
     *  said "settings" only). One private-use character, so the width rules
     *  that measure items as text treat it as a single letter. */
    private val APP_ITEM: String get() = "\uE000"   // a getter: see LANG_GEAR
    private val appIcon: android.graphics.drawable.Drawable? by lazy {
        try { context.packageManager.getApplicationIcon(context.packageName) } catch (_: Throwable) { null }
    }
    private var popupLeft = 0f
    /** The finger ran past the end of a letter strip ([movePopup]). */
    private var popupOut = false
    private var popupTop = 0f
    private var popupBottom = 0f
    private var popupCell = 0f
    private var popupSel = 0
    /** The strip shows its items as they are (emoticons), not through the script. */
    private var popupRaw = false
    /** The strip shows the items mirrored: first one on the right, over a key
     *  on the right half (iOS 0.5.1). */
    private var popupMirrored = false
    /** Which ITEM each slot of the strip holds, left to right. Mirroring and
     *  the overhanging cell are both just a different order, so drawing and
     *  hit-testing read the same array and cannot drift apart. */
    private var popupOrder = IntArray(0)
    private val popupSelBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E88E5"); style = Paint.Style.FILL
    }

    /** Open the popup over [tv]; [fingerX] (in the key's coordinates) picks the
     *  first selection. [mayOverhang] lets ONE cell hang past the key - only the
     *  mark keys ask for it, so holding a LETTER still lays every variant out on
     *  one side, the way the thumb learned it. */
    private fun showPopup(tv: TextView, items: List<String>, fingerX: Float,
                          mayOverhang: Boolean = false, raw: Boolean = false,
                          stripOnly: Boolean = false) {
        popupRaw = raw
        popupOut = false
        val row = tv.parent as? android.view.View ?: return
        hideKeyPreview()
        val keyLeft = (row.left + tv.left).toFloat()
        val keyTop = (row.top + tv.top).toFloat()
        // The first item sits over the key and the rest run AWAY from the nearer
        // edge, so a key on the right half opens leftward (iOS 0.5.1): the `.` strip used to be pushed against the edge and its
        // first item, the comma, landed far from the thumb.
        val centre = keyLeft + tv.width / 2f
        popupMirrored = centre > width / 2f
        // THE FIRST ITEM MUST BE OVER THE KEY ON EVERY PHONE (the comma must
        // show above the key on other models too).
        // It is not enough to pick the roomier side: if the strip is wider than
        // that side, the old code shoved it back and the first cells fell off
        // the screen - on a 1080 px phone at density 510 (339 dp) eleven
        // 38 dp marks asked for 418 dp, so `,` and `:` were not on screen at
        // all. So the cells SHRINK to the room the chosen side really has.
        // The first cell is half over the key, hence n - 0.5 cells to fit.
        val room = (if (popupMirrored) centre else width - centre) - dp(2)
        popupCell = maxOf(tv.width.toFloat(), dp(38).toFloat())
        // Polish Glagolitic: one variant can be two or three letters (ⰴⰸⱐ, ⱎⱍ),
        // which ran into the next cell - a cell is as wide as
        // the longest variant (iOS 0.6.19: 14 + 18 per letter).
        if (Script.rewritesWord(context) || Titlo.offered(context)) {
            val longest = items.maxOf { Titlo.clusters(Titlo.strip(Script.out(context, it))).size }
            if (longest > 1) popupCell = maxOf(popupCell, dp(14 + 18 * longest).toFloat())
        }
        popupCell = minOf(popupCell, room / (items.size - 0.5f))
        // A floor, so a long list cannot shrink into unreadable slivers; below
        // it the strip is clamped again and the first item may slide off the
        // key - with 8 marks that needs a screen under ~230 dp, which no phone
        // has.
        popupCell = maxOf(popupCell, dp(24).toFloat())
        val n = items.size
        val w = popupCell * n
        // ONE cell may hang PAST the key, over whatever is on the other side -
        // on the `.` key that is the backspace of the row above, and while a
        // popup is up no other key takes a touch anyway, so the space is free
        // (the backspace there is inactive meanwhile). The SECOND item goes there, which is why `?` sits
        // to the right of the comma instead of queueing on its left.
        val roomPast = (if (popupMirrored) width - (centre + popupCell / 2f) else centre - popupCell / 2f) - dp(2)
        val overhang = mayOverhang && n >= 2 && roomPast >= popupCell
        var left = if (popupMirrored) centre + popupCell / 2f - w + (if (overhang) popupCell else 0f)
                   else centre - popupCell / 2f - (if (overhang) popupCell else 0f)
        left = left.coerceAtMost(width - w - dp(2)).coerceAtLeast(dp(2).toFloat())
        popupLeft = left
        // Slots left to right. Mirrored and no overhang: items n-1 .. 0, so
        // item 0 lands over the key. With the overhang item 1 takes the cell
        // past it; unmirrored is the same picture flipped.
        popupOrder = IntArray(n) { slot ->
            val fromKey = if (popupMirrored) n - 1 - slot else slot
            if (!overhang) fromKey
            else when (fromKey) { 0 -> 1; 1 -> 0; else -> fromKey }
        }
        popupBottom = keyTop - dp(2)
        popupTop = popupBottom - dp(52)
        if (popupTop < 0f) { popupTop = 0f; popupBottom = dp(52).toFloat() }   // top row: overlap, stay visible
        popupItems = items
        // A strip that selects only on itself opens with nothing chosen.
        popupSel = if (stripOnly) -1 else popupIndex(keyLeft + fingerX)
        (tv.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(true)
        invalidate()
    }

    private fun popupIndex(x: Float): Int {
        val n = popupOrder.size
        if (n == 0) return 0
        val slot = ((x - popupLeft) / popupCell).toInt().coerceIn(0, n - 1)
        return popupOrder[slot]
    }

    /** Finger moved while the popup is up; [x] in the key's coordinates.
     *  With [y] (the globe, `123`, the emoji key) ONLY the strip selects: the
     *  finger has to go up onto an icon, and lifting anywhere else - on the
     *  key, along the row, off to the side - does nothing (owner 261129:
     *  "it stays at the bottom, I let go, and something from the top jumps
     *  in anyway"). Letter strips keep picking the nearest item. */
    private fun movePopup(tv: TextView, x: Float, y: Float? = null, letter: Boolean = false) {
        val row = tv.parent as? android.view.View ?: return
        val kx = row.left + tv.left + x
        var i = popupIndex(kx)
        // A letter strip: a finger that runs past either end by half a cell
        // picks nothing - it is a glide that started with a rest on the key
        // (owner 261211, variant 1: `skal` after a hold on `s`).
        if (letter) {
            popupOut = kx < popupLeft - popupCell / 2f ||
                kx > popupLeft + popupCell * popupOrder.size + popupCell / 2f
            if (popupOut) i = -1
        }
        if (y != null) {
            val ky = row.top + tv.top + y
            val w = popupCell * popupOrder.size
            val inStrip = kx >= popupLeft && kx <= popupLeft + w &&
                ky >= popupTop - dp(12) && ky <= popupBottom + dp(2)
            if (!inStrip) i = -1
        }
        if (i != popupSel) { popupSel = i; invalidate() }
    }

    /** Close the popup and return the chosen item (Latin), or null if none was up. */
    private fun closePopup(): String? {
        val items = popupItems ?: return null
        popupItems = null
        invalidate()
        return items.getOrNull(popupSel)
    }

    private fun addTrailPoint(x: Float, y: Float, tMs: Float) {
        trailPts.add(x); trailPts.add(y); trailPts.add(tMs)
    }

    // Key-press preview bubble (shows the pressed letter enlarged above the key).
    private var previewText: String? = null
    private var previewCx = 0f
    private var previewKeyTop = 0f
    private var previewKeyW = 0f
    private val previewBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cKey; style = Paint.Style.FILL
    }
    private val previewBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cBorder; style = Paint.Style.STROKE; strokeWidth = 2f
    }
    private val previewTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cText; textAlign = Paint.Align.CENTER
    }

    private fun showKeyPreview(tv: TextView) {
        val row = tv.parent as? android.view.View ?: return
        previewSeq++
        // Morse keys carry the letter over the code: the bubble shows the code.
        previewText = tv.text?.toString()?.substringAfter('\n')
        previewCx = row.left + tv.left + tv.width / 2f
        previewKeyTop = (row.top + tv.top).toFloat()
        previewKeyW = tv.width.toFloat()
        invalidate()
    }

    /** Hide the bubble after [PREVIEW_LINGER_MS], unless a newer key took it. */
    private fun hideKeyPreviewSoon() {
        val mine = previewSeq
        postDelayed({ if (previewSeq == mine) hideKeyPreview() }, PREVIEW_LINGER_MS)
    }
    private var previewSeq = 0
    private val PREVIEW_LINGER_MS = 90L

    private fun hideKeyPreview() {
        if (previewText != null) { previewText = null; invalidate() }
    }

    /** Opt-in click sound + haptic (no permission needed — system feedback). */
    private fun feedback() {
        val on = context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE)
            .getBoolean("feedback", true)
        if (!on) return
        performHapticFeedback(
            HapticFeedbackConstants.KEYBOARD_TAP,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING,
        )
        (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
            ?.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD)
    }

    /**
     * A finger on the glass keeps its keys (261124). render() throws every key
     * away and builds new ones; done in the middle of a touch it cancels the key
     * that holds it, the rest of the touch reaches nobody and the glide is lost
     * WITHOUT a trace in the gesture log ("the first glide does not get
     * through", mostly right after the keyboard appears - that is when the
     * editor's first selection report re-arms shift and rebuilds the view).
     * So a rebuild asked for mid-touch waits until the finger lifts.
     */
    // The lost-touch net (261129): a touch that STARTS on a letter key and
    // travels like a glide must leave something - a letter, a word, a line in
    // the gesture log. `ściągania` and `można` each needed a second go with
    // no trace of the first, although every known exit logs; so instead of
    // guessing the next exit, every touch is checked at its end.
    private val netPts = ArrayList<Float>()
    private var netOn = false
    private var netT0 = 0L
    private var netLog = 0
    private var netInput = 0
    /** Bumped by [commit]: something reached the text. */
    private var inputSeq = 0

    private fun netAdd(e: MotionEvent) {
        netPts.add(e.x); netPts.add(e.y); netPts.add((e.eventTime - netT0).toFloat())
    }

    /**
     * A glide that STARTS on the suggestion strip (261206): a glide begun
     * near the letters is decoded rather than dropped. The keyboard used to refuse every touch
     * landing above the letters (`refused_above`), because dragging the strip
     * once typed words; the strip then took the finger and nothing happened.
     * Measured 261206 with the raw touchscreen events next to the gesture log:
     * 13 glides started on the letters and all reached the decoder, the two
     * that were lost started ~40 px above the top row, in the strip.
     *
     * Now a touch landing on the strip ([STRIP_BAND_DP] above the letters):
     *  - stays the strip's (chip tap, strip scroll) while it stays there;
     *  - becomes a glide the moment the finger enters the letters: the strip
     *    gets ACTION_CANCEL (no chip fires) and the trail so far is kept;
     *  - but once the strip has scrolled, the touch is a scroll for good, even
     *    when the finger then drifts down onto the letters (261206: scrolling the
     *    strip turned into a glide and typed odd words);
     *  - a touch that never reaches the letters is never decoded.
     * The strip part of the trail is pressed down onto the top edge of the
     * letters, so the decoder's start anchor lands on the top-row key under it.
     */
    private var stripScroller: HorizontalScrollView? = null
    private val STRIP_BAND_DP = 24
    private var bandOn = false
    private var bandTaken = false
    private var bandT0 = 0L
    private var bandScroll = 0
    private var bandShift = false
    private var bandCaps = false
    /** This touch ended as the strip's own (tap or scroll): not a lost glide. */
    private var bandStrip = false
    private val bandPts = ArrayList<Float>()

    private fun bandAdd(e: MotionEvent, top: Float) {
        bandPts.add(e.x); bandPts.add(maxOf(e.y, top + 1f)); bandPts.add((e.eventTime - bandT0).toFloat())
    }

    /** True when the event was handled here and must not reach the children. */
    private fun bandDispatch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                bandOn = false; bandTaken = false; bandStrip = false
                if (Field.secret || symbols || emoji || settingsOpen || popupItems != null) return false
                val top = lettersTop()
                if (top <= 0f || e.y >= top - dp(2) || e.y < top - dp(STRIP_BAND_DP)) return false
                bandOn = true
                bandT0 = e.eventTime
                bandScroll = stripScroller?.scrollX ?: 0
                bandShift = shift; bandCaps = capsLocked
                bandPts.clear(); bandAdd(e, top)
                return false                      // the strip sees the DOWN as before
            }
            MotionEvent.ACTION_MOVE -> {
                if (!bandOn) return false
                val top = lettersTop()
                bandAdd(e, top)
                if (!bandTaken && (stripScroller?.scrollX ?: 0) != bandScroll) {
                    bandOn = false; bandStrip = true      // a strip scroll: the strip keeps it
                    return false
                }
                if (!bandTaken && e.y >= top) {
                    bandTaken = true
                    cancelChildren(e)
                    hideKeyPreview()
                    swiping = true
                    trailPts.clear(); trailPts.addAll(bandPts)
                    lastPreviewMs = 0L
                }
                if (!bandTaken) return false
                trailPts.clear(); trailPts.addAll(bandPts)
                invalidate()
                val now = SystemClock.uptimeMillis()
                if (now - lastPreviewMs > 80 && trailPts.size >= 12) {
                    lastPreviewMs = now
                    previewSwipe(ArrayList(trailPts))
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!bandOn) return false
                bandOn = false
                bandAdd(e, lettersTop())
                val pts = ArrayList(bandPts)
                val travelled = pts.size >= 9 &&
                    trailLength(pts) > keyWidth(computeCenters()) * MIN_GLIDE_KEYS
                if (!bandTaken) { bandStrip = true; return false }   // a chip tap or a strip scroll
                bandTaken = false
                swiping = false
                trailPts.clear()
                invalidate()
                if (!travelled) return true
                swipeShift = bandShift; swipeCaps = bandCaps
                logEvent("strip_start")
                decodeSwipe(pts)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (bandTaken) { swiping = false; trailPts.clear(); invalidate() }
                bandOn = false; bandTaken = false
            }
        }
        return false
    }

    /** The children (strip, chips) lose this touch: no click, no scroll fling. */
    private fun cancelChildren(e: MotionEvent) {
        val c = MotionEvent.obtain(e)
        c.action = MotionEvent.ACTION_CANCEL
        super.dispatchTouchEvent(c)
        c.recycle()
    }

    /** Bumped by [decodeSwipe]: this touch went to the decoder, which always
     *  leaves a line (a word, or `missed`) once it is done. */
    private var decodeSeq = 0
    private var netNoKey = false
    private var netDecode = 0

    /**
     * Judged right AFTER the touch's own lift was handled (261206). Until then
     * the net waited 1.2 s and asked whether ANY line had been written since the
     * touch began - and an immediate second try wrote one, so exactly
     * the pattern "the first glide is lost, the second goes in" was hidden from
     * it (`to`, `taka`, `końca`, 261206: nothing on screen, nothing in the log).
     * Now only what THIS touch did counts: a letter or word committed, a line
     * written, or a decode started, all synchronous with the lift. [state] is the
     * keyboard's state at the DOWN-to-UP span, so the line says which exit it was.
     */
    private fun netEnd(e: MotionEvent, state: String) {
        if (!netOn) return
        netOn = false
        netAdd(e)
        val pts = ArrayList(netPts)
        val centers = computeCenters()
        if (pts.size < 9 || trailLength(pts) <= keyWidth(centers) * MIN_GLIDE_KEYS) return
        if (GestureLog.gestureSeq != netLog || inputSeq != netInput || decodeSeq != netDecode) return
        val why = (if (e.actionMasked == MotionEvent.ACTION_CANCEL) "lost_cancel" else "lost_up") + state
        GestureLog.committed(pts, centers, emptyList(), "", -1,
            Lang.current(context), Script.mode(context).name.lowercase())
        GestureLog.resolve(why, null)
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        val end = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            // Also a touch landing in a gap between keys or just above the top
            // row (a high thumb on `t`): no key under it, so the old net
            // ignored it, though a glide may still have been meant.
            netNoKey = keyAt(e.x, e.y) == null
            netOn = !symbols && !emoji && !settingsOpen &&
                (!netNoKey || (e.y >= lettersTop() - dp(24) && e.y <= lettersBottom()))
            netT0 = e.eventTime
            netPts.clear()
            netLog = GestureLog.gestureSeq
            netInput = inputSeq
            netDecode = decodeSeq
            if (netOn) netAdd(e)
        } else if (e.actionMasked == MotionEvent.ACTION_MOVE && netOn) {
            netAdd(e)
        }
        // How the keyboard saw this touch, read before the lift resets it.
        val state = if (!end) "" else buildString {
            refused?.let { append("_refused_").append(it) }
            if (swiping) append("_swiping")
            if (swipeStartKey == null) append("_nostart")
            if (popupItems != null) append("_popup")
            if (netNoKey) append("_nokey")
        }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) touchActive = true
        // On the lift the touch is over: what a key does on UP (shift, a capital
        // spent, the script key) re-builds at once, as before.
        if (end) touchActive = false
        val r = if (bandDispatch(e)) true else super.dispatchTouchEvent(e)
        if (end && bandStrip) netOn = false
        if (end) netEnd(e, state)
        if (end) {
            if (renderPending) {
                renderPending = false
                post { render() }
            }
        }
        return r
    }

    /** The shift key of the letters page now on screen, or null on any other page. */
    private var shiftKeyView: TextView? = null

    /**
     * Shift changed and nothing else did: re-label the keys in place instead of
     * [render]. Shift only ever changes LABELS (keyText) and the shift key's own
     * glyph and colour; rebuilding ~40 views for that ran after every one-shot
     * capital and on every re-arm, and a rebuild mid-touch is what loses a glide
     * (261129, szlif poprawka 1). The views, their sizes and the centres the
     * glide hit-tests stay exactly as they were. Off the letters page: [render].
     */
    private fun refreshShift() {
        val sk = shiftKeyView
        if (sk == null || renderPending) { render(); return }
        for ((ch, tv) in letterKeyViews) tv.text = keyLabel(ch)
        sk.text = if (capsLocked) "⇪" else "⇧"
        sk.setBackgroundColor(when {
            capsLocked -> cShiftLock
            shift -> cShiftOne
            else -> cKey
        })
    }

    private fun render() {
        if (touchActive) {
            renderPending = true
            android.util.Log.i("isv-touch", "render deferred: finger down")
            return
        }
        face = GlagFont.forScript(context)
        shiftKeyView = null
        removeAllViews()
        addView(suggestionStrip)
        when {
            settingsOpen -> renderSettings()
            emoji -> renderEmoji()
            symbols -> renderSymbols()
            else -> renderLetters()
        }
    }

    /**
     * Shift key state machine — three presses, no stopwatch:
     *  - OFF → press → ONE-SHOT (next word/letter gets a capital, then reverts)
     *  - ONE-SHOT → press → CAPS-LOCK (everything upper until turned off)
     *  - CAPS-LOCK → press → OFF
     *
     * The lock used to need a QUICK second tap (<300 ms). That made the third
     * state unreachable by anyone pressing at a normal pace: a calm second press
     * fell through to "shift -> off", so caps-lock looked broken rather than
     * strict. Timing is not a thing to guess at on a key with three meanings.
     * `shift` stays the single "is uppercase active now" flag every key reads;
     * `capsLocked` only decides whether it survives typing.
     */
    private fun onShiftTap() {
        val now = SystemClock.uptimeMillis()
        // With text selected (or right after this key re-cased something) the key
        // changes THAT text instead of arming the next letter - iOS 0.4.2.
        if (cycleCase()) return
        // A shift the TEXT armed (after `. `, at the start) goes off with one
        // tap, as on every system keyboard (owner 261221): it used to turn
        // into Caps Lock, and taking the capital away needed two taps. A shift
        // armed by hand keeps the old cycle: one-shot -> Caps Lock -> off.
        val armedByText = shift && !capsLocked && !shiftByHand
        when {
            capsLocked -> { capsLocked = false; shift = false }
            armedByText -> shift = false
            shift -> capsLocked = true      // stays true; shift is already on
            else -> shift = true
        }
        // Whatever the text says, a shift set by hand wins until it is spent:
        // [rearmShift] keeps out of the way while this is true. Taking the
        // text's capital away is a hand's decision too, or the next caret
        // report would arm it again at once.
        shiftByHand = shift || armedByText
        lastShiftTapMs = now
        refreshShift()
    }

    /**
     * Shift on selected text: small -> Capital -> CAPS -> small, as on the
     * system keyboard (iOS 0.4.2). This is how an ACRONYM gets
     * typed - write `sša`, select it, press shift twice - and how a word is
     * fixed after the fact without retyping it.
     *
     * With nothing selected it still works on the text this key itself last
     * re-cased: inserting drops the selection (an input connection cannot
     * select), so the run is remembered and found again right before the caret.
     * Any other key ends the run. Returns true when it handled the press.
     */
    private fun cycleCase(): Boolean {
        val ic = conn ?: return false
        val selected = if (selStart != selEnd) ic.getSelectedText(0)?.toString() else null
        val last = recased
        val text: String
        when {
            selected != null && selected.any { it.isLetter() } -> text = selected
            last != null && selStart == selEnd &&
                ic.getTextBeforeCursor(last.length, 0)?.toString() == last -> {
                ic.deleteSurroundingText(last.length, 0)
                afterSelfEdit(-last.length)
                text = last
            }
            // A FINISHED word right before the caret - glided, taken from the
            // strip, or reached by moving the caret - is re-cased too, without
            // selecting it: Haus -> HAUS -> haus -> Haus.
            // While a word is being typed letter by letter shift keeps its
            // usual job, the capital for the next letter.
            selStart == selEnd && (pendingSpace || swipeJustCommitted || caretByHand || backToWord) &&
                trailingWord(ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()).let { w ->
                    w.isNotEmpty() && w.all { it.isLetter() } &&
                        ic.getTextAfterCursor(1, 0)?.toString().orEmpty().let { a -> a.isEmpty() || !a[0].isLetter() }
                } -> {
                text = trailingWord(ic.getTextBeforeCursor(48, 0)?.toString().orEmpty())
                ic.deleteSurroundingText(text.length, 0)
                afterSelfEdit(-text.length)
            }
            else -> { recased = null; return false }
        }
        val next = when {
            text == text.lowercase() -> text.split(" ")
                .joinToString(" ") { it.replaceFirstChar { c -> c.uppercaseChar() } }
            text == text.uppercase() -> text.lowercase()
            else -> text.uppercase()
        }
        val wasGlide = swipeJustCommitted && selected == null &&
            lastSwipeWord.equals(next, ignoreCase = true)
        ic.commitText(next, 1)
        afterSelfEdit(next.length - if (selected != null) selected.length else 0)
        recased = next
        swipeJustCommitted = wasGlide
        lastSwipeWord = if (wasGlide) next else ""
        liftSample = null
        clearUndo()
        feedback()
        refreshSuggestions()
        return true
    }

    /** A one-shot capital is consumed by the character it capitalised; caps-lock
     *  and plain lowercase are left untouched. Called after every committed glyph. */
    private fun consumeOneShotShift() {
        // The capital is spent, so the hand that asked for it has had its way
        // and the text may arm shift again (iOS: `shift` didSet).
        shiftByHand = false
        if (shift && !capsLocked) { shift = false; refreshShift() }
    }

    /** Polish Glagolitic is on; read by the glide decoder off the UI thread. */
    @Volatile private var polishGlag = false

    private fun renderLetters() {
        letterKeyViews.clear()
        val lang = Lang.current(context)
        val script = Script.mode(context)
        // The Latin rows are what the GRID is calibrated to. Cyrillic and
        // Glagolitic have no `q w x`, and the keys that stay keep their Latin
        // WIDTH: the freed space becomes padding at the ends of the row, and in
        // row 3 shift and backspace grow instead. So everything the decoder
        // expresses in key widths - the learned touch offset (`Lift`), the pivot
        // cap, the glide minimum - stays calibrated across a script change, and
        // no key changes size under the thumb. Measured 2026-11-08: letting the
        // eight keys of row 1 fill the width instead (the plain Android way)
        // costs four points of top-1, because the columns of the alphabet stop
        // lining up with the rows below (`docs/script-tables.md`).
        val qwertz = KeyRows.isQwertz(context, lang)
        val full = Layout.letterRows(lang, qwertz = qwertz)
        // Both non-Latin scripts glide `lj` and `nj` over one key each: `љ`/`њ` in
        // Cyrillic, `ⰾⱐ`/`ⱀⱐ` in Glagolitic. The route over `l`+`j` stays too.
        // Not where every key writes ONE letter (mk ru uk bg sla, iOS `singleLetterKeys`).
        // Not in Polish Glagolitic either: its keys write Polish letters (iOS
        // `singleLetterKeys` + "pl").
        Dictionary.digraphKeys = script != Script.Mode.LATIN && lang !in Lang.SINGLE_LETTER_KEYS &&
            lang != Lang.PL
        polishGlag = lang == Lang.PL && script == Script.Mode.GLAGOLITIC
        // Interslavic Glagolitic 261124: ja over button q (key x inside), lj/nj
        // over l/n, v over button w ([computeCenters]).
        isvGlag = Layout.isvGlag(script, lang)
        Dictionary.jaKey = isvGlag
        // ЙЦУКЕН (261201): the decoder folds onto the national grid's keys.
        val national = qwertz && Layout.jcukenOffered(lang)
        Dictionary.ownKeys = if (national) Layout.jcukenKeys(lang) else emptySet()
        Dictionary.foldOverride = if (national) Layout.jcukenFold(lang) else emptyMap()
        val rows = Layout.letterRows(lang, script, qwertz)
        // Shift and backspace sit on the LAST letter row: the third in every
        // grid so far, the fourth in Thai (iOS `isLastLetterRow`, 261203).
        val last = rows.lastIndex
        rows.forEachIndexed { index, row ->
            val rv = makeRow()
            // Thai: no empty cells. The 11-key row fills the width like the
            // 12-key rows (iOS: `latinLetterRows` is the Thai grid itself, so its
            // pad is 0); the last row is 1 + 10 + 1 = 12 through [Layout.row3Side].
            // Owner 261210: the half-key indent "from nowhere" looked broken.
            val pad = if (lang == Lang.TH) 0f
                else (full[index].length - row.length) / 2f
            // The comma has a key of its own again, between shift and the first
            // letter (iOS, owner 261202). Shift 1, comma 0.8, backspace 1.2 where
            // the sides are 1.5 keys (the letters stand 0.3 of a key to the
            // right); where they are two keys, shift and comma one each and the
            // letters do not move. A row with no room (ЙЦУКЕН, Thai: one key
            // each side) keeps the comma held on `.` only.
            val side = Layout.row3Side(lang, qwertz) + pad
            val comma = index == last && side >= 1.5f
            if (index == last) {
                val glyph = if (capsLocked) "⇪" else "⇧"
                val sk = functionKey(glyph, if (comma) 1f else side) { onShiftTap() }
                shiftKeyView = sk
                when {
                    capsLocked -> sk.setBackgroundColor(cShiftLock)  // locked: stronger
                    shift -> sk.setBackgroundColor(cShiftOne)         // one-shot: light
                }
                rv.addView(sk)
                if (comma) rv.addView(symbolKey(',', if (side >= 2f) side - 1f else 0.8f, Layout.commaHold))
            } else if (pad > 0f) {
                rv.addView(spacer(pad))
            }
            row.forEach { ch -> rv.addView(letterKey(ch)) }
            if (index == last) {
                rv.addView(backspaceKey(if (comma && side < 2f) 1.2f else side))
            } else if (pad > 0f) {
                rv.addView(spacer(pad))
            }
            addView(rv)
        }
        // Bottom row: `123`, 🌐, 😀, space, `.`, ⏎ - one mark key, on the right
        // of space, holding the rest (`,` first). `?` and `!` live on the `123`
        // page next to backspace.
        val isv = Lang.current(context) == Lang.ISV
        // The script key belongs to every language written in more than one
        // alphabet - Interslavic (three) and Serbian (two) so far.
        val scripts = Script.choices(Lang.current(context)).size > 1
        val b = makeRow()
        b.addView(numericKey(1.2f))
        b.addView(globeKey(0.95f))
        // Script key: like 🌐 switches the keyboard, this switches the alphabet,
        // Latin -> Cyrillic -> Glagolitic. It names the current alphabet; the
        // key labels and everything written from now on follow it. Label: ABC / АБВ / ⰀⰁⰂ.
        // Interslavic only - Polish is written in Latin.
        if (scripts) b.addView(scriptKey(1.2f))
        // Only `.` beside space, on its right; 😀 is the one key on the left
        // (as in the iOS row: the comma comes back as the FIRST item held on
        // `.`, the other marks beside it as before).
        // This undoes the earlier comma key (92b3ad4) and buys its 0.8 plus
        // 0.1 off 😀 for the space bar: the weights are now the iOS ones to the
        // decimal, so the same thumb travel works on both phones. Nothing moved
        // out of reach - `: ; ( ) -` sit on the `123` page and `–` is held on
        // its `-`.
        b.addView(functionKey("", 0.9f) { emoji = true; symbols = false; render() }.also {
            // A drawn face instead of the colour 😀 (iOS d8538ba).
            it.foreground = SmileyIcon(context, dark, cText)
            it.contentDescription = "Emoji"
            holdGrid(it, EMOTICON_ROWS) { e ->
                // Picture emoji join the recents of the emoji panel, text ones do not.
                tapEmoji(e, remember = e.any { c -> Character.isSurrogate(c) }, raw = true)
            }
        })
        b.addView(spaceKey(if (scripts) 3.45f else 4.65f))
        b.addView(symbolKey('.', 0.9f, Layout.periodHold(Lang.current(context))))
        b.addView(functionKey("⏎", 1.4f) { enter() })
        addView(b)
    }

    /** Gives a function key a hold strip of plain-text items (drawn as they
     *  are, never through the script): tap keeps the key's own action, a hold
     *  opens the strip, lifting on an item types it, lifting off the strip
     *  cancels. Used by the emoji key (owner 261129: text emoticons and signs). */
    private fun holdStrip(tv: TextView, items: List<String>, type: (String) -> Unit) {
        val tap = { tv.performClick() }
        tv.isLongClickable = false
        var downX = 0f
        var downY = 0f
        var held = false
        val longPress = Runnable { held = true; showPopup(tv, items, downX, raw = true, stripOnly = true); tv.isPressed = false }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; held = false
                    tv.isPressed = true
                    flickHandler.postDelayed(longPress, longPressMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (popupItems != null) movePopup(tv, e.x, e.y)
                    else if (abs(e.x - downX) > touchSlop * 2 || abs(e.y - downY) > touchSlop * 2) {
                        flickHandler.removeCallbacks(longPress)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    val picked = closePopup()
                    if (picked != null) type(picked) else if (!held) tap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    closePopup()
                    true
                }
                else -> false
            }
        }
    }

    /** Like [holdStrip], but the hold opens a GRID, one group per row
     *  ([rows], top row first): tap keeps the key's action, lifting on a cell
     *  types it, lifting anywhere else does nothing. */
    private fun holdGrid(tv: TextView, rows: List<List<String>>, type: (String) -> Unit) {
        val nRows = rows.size
        val nCols = rows.maxOf { it.size }
        // The list is filled column by column: item (col, row) sits at col * rows + row.
        val items = ArrayList<String>(nRows * nCols)
        for (c in 0 until nCols) for (r in 0 until nRows) items.add(rows[r].getOrElse(c) { "" })
        val tap = { tv.performClick() }
        tv.isLongClickable = false
        var held = false
        val hold = Runnable {
            held = true
            showLangList(tv, items, fixedRows = nRows)
            langLabel = { it }
            tv.isPressed = false
        }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    held = false
                    tv.isPressed = true
                    (tv.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(true)
                    flickHandler.postDelayed(hold, longPressMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (langItems != null) moveLangList(tv, e.x, e.y)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(hold)
                    tv.isPressed = false
                    (tv.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(false)
                    val pick = closeLangList()
                    if (pick != null && pick.isNotEmpty()) type(pick) else if (!held) tap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(hold)
                    tv.isPressed = false
                    closeLangList()
                    true
                }
                else -> false
            }
        }
    }

    /** `123`: tap = the symbol page. HOLD opens a one-item strip with the gear,
     *  which draws this keyboard's own settings in place of the letters - the
     *  same gesture as on the iPhone, where the globe belongs to the system and
     *  a keyboard may not open the picker itself, so `123` had to carry it.
     *  Android keeps its own extra route as well: the gear
     *  held on the GLOBE still opens the app, which is where everything this
     *  panel does not carry lives - the collector, the mark counter, the test
     *  build number, the language list. */
    private fun numericKey(weight: Float): TextView {
        val gear = "⚙"
        val tv = baseKey("123", weight)
        tv.isLongClickable = false
        var downX = 0f
        var downY = 0f
        // Beside the gear, the app's own icon - the same shortcut the globe's
        // hold has (owner 261129).
        val longPress = Runnable { showPopup(tv, listOf(gear, APP_ITEM), downX, stripOnly = true); tv.isPressed = false }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y
                    tv.isPressed = true
                    flickHandler.postDelayed(longPress, longPressMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (popupItems != null) movePopup(tv, e.x, e.y)
                    else if (abs(e.x - downX) > touchSlop * 2 || abs(e.y - downY) > touchSlop * 2) {
                        flickHandler.removeCallbacks(longPress)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    val stripWasUp = popupItems != null
                    val picked = closePopup()
                    // Lifted off the icons: cancelled, the letters stay.
                    if (stripWasUp && picked == null) return@setOnTouchListener true
                    if (picked == APP_ITEM) {
                        logEvent("settings", "app"); service.openApp()
                        return@setOnTouchListener true
                    }
                    if (picked == gear) {
                        settingsOpen = true; symbols = false; emoji = false; service.settingsScrollY = 0
                    } else {
                        symbols = true; symbolsPage2 = false
                    }
                    render()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    closePopup()
                    true
                }
                else -> false
            }
        }
        return tv
    }

    /**
     * The keyboard's own settings, drawn in place of the letters - the panel
     * iOS has carried since 0.5.3, ported here 2026-11-10 so that the same
     * gesture answers with the same screen on both phones. Same four sections
     * in the same order: theme, key layout, script (Interslavic only) and the
     * words added with the `+` chip. Every choice here belongs to the KEYBOARD,
     * so the panel works although the app is never opened; the headings go
     * through [Script] like every other surface, so in Cyrillic they read in
     * Cyrillic.
     */
    private fun renderSettings() {
        letterKeyViews.clear()        // nothing here is a letter key: no glide can start
        val lang = Lang.current(context)
        val blue = Color.parseColor("#1E88E5")
        val scroll = android.widget.ScrollView(context)
        scroll.isFillViewport = true
        val column = LinearLayout(context)
        column.orientation = VERTICAL

        fun header(text: String) {
            val tv = TextView(context)
            tv.text = Script.out(context, text)
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            tv.setTextColor(cBorder)
            tv.setPadding(dp(8), dp(8), dp(8), dp(2))
            column.addView(tv)
        }

        fun choices(items: List<Triple<String, Boolean, () -> Unit>>) {
            val rv = makeRow()
            for ((label, on, act) in items) {
                val key = functionKey(label, 1f) { act() }
                if (on) { key.setBackgroundColor(blue); key.setTextColor(Color.WHITE) }
                rv.addView(key)
            }
            column.addView(rv)
        }

        // Languages (iOS 0.6.3): one keyboard in the system,
        // the languages ticked HERE, four codes to a row; at least one stays.
        // A language just ticked becomes the one typed, as on iOS.
        header(pt("langs_head"))
        val on = Lang.enabled(context)
        // Alphabetically by the code shown, Interslavic among the rest
        // (iOS, 261202), so a language is easy to find; only the panel is
        // sorted - and since 261211 the space bar and 🌐 go round in the same order.
        val langItems: List<Triple<String, Boolean, () -> Unit>> =
            Lang.ALL.sorted().map { code ->
                Triple<String, Boolean, () -> Unit>(code, code in on, {
                    val next = on.toMutableList()
                    val adding = code !in next
                    if (adding) next.add(code) else if (next.size > 1) next.remove(code)
                    ImeService.panelChanging = true
                    try {
                        Lang.setEnabled(context, next)
                        if (adding) Lang.setCurrent(context, code)
                    } finally { ImeService.panelChanging = false }
                    Dictionary.use(context, Lang.current(context))
                    service.rebuildView(true)
                })
            } + Triple<String, Boolean, () -> Unit>("✓✕", false, {
                // All at once, after the last code (iOS 261205): one tap ticks
                // every language, a tap when all are ticked leaves only the one
                // in use. The language typed does not change.
                val cur = Lang.current(context)
                ImeService.panelChanging = true
                try {
                    Lang.setEnabled(context, if (on.size == Lang.ALL.size) listOf(cur) else Lang.ALL)
                } finally { ImeService.panelChanging = false }
                service.rebuildView(true)
            })
        langItems.chunked(4).forEach { choices(it) }

        header(pt("theme_head"))
        choices(listOf(
            Triple("◐", Theme.choice(context) == Theme.AUTO,
                { Theme.set(context, Theme.AUTO); service.rebuildView(true) }),
            Triple("☀", Theme.choice(context) == Theme.LIGHT,
                { Theme.set(context, Theme.LIGHT); service.rebuildView(true) }),
            Triple("☾", Theme.choice(context) == Theme.DARK,
                { Theme.set(context, Theme.DARK); service.rebuildView(true) }),
        ))

        // Swearing (owner 261130): off by default for a 13+ rating; the
        // words stay in the dictionary and come back when this is on.
        header("🙊 (${pt("vulgar_head")})")
        val sw = Vulgar.on(context)
        choices(listOf(
            Triple("✕", !sw, { Vulgar.set(context, false); service.rebuildView(true) }),
            Triple("✓", sw, { Vulgar.set(context, true); service.rebuildView(true) }),
        ))

        // Keyboard height (owner 261129). Numbers, not words: nothing to
        // translate, and the arrow reads the same in every language.
        header("↕")
        val pct = sizePct()
        choices(SIZES.map { s ->
            Triple(SIZE_NAMES.getValue(s), s == pct, {
                context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE)
                    .edit().putInt(SIZE_KEY, s).apply()
                service.rebuildView(true)
            })
        })

        if (KeyRows.offered(lang)) {
            header(pt("layout_head"))
            val z = KeyRows.isQwertz(context, lang)
            choices(listOf(
                Triple(KeyRows.defaultName(lang), !z, { KeyRows.set(context, lang, false); render() }),
                Triple(KeyRows.nationalName(lang), z, { KeyRows.set(context, lang, true); render() }),
            ))
        }

        // Capitals: the switches of the app's screen, here too -
        // the panel under the space bar is where users look for them.
        val prefs = context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE)
        header(pt("caps_sw"))
        val autoCap = prefs.getBoolean("auto_cap", true)
        choices(listOf(
            Triple("Aa", autoCap, { prefs.edit().putBoolean("auto_cap", true).apply(); render() }),
            Triple("aa", !autoCap, { prefs.edit().putBoolean("auto_cap", false).apply(); render() }),
        ))
        // Sound and vibration, the space after a word: moved here from the
        // app's settings, which keep only what iOS shows there (owner 261206).
        header(pt("sound_sw"))
        val fb = prefs.getBoolean("feedback", true)
        choices(listOf(
            Triple("✕", !fb, { prefs.edit().putBoolean("feedback", false).apply(); render() }),
            Triple("✓", fb, { prefs.edit().putBoolean("feedback", true).apply(); render() }),
        ))
        header(pt("space_sw"))
        val sp = prefs.getBoolean("smart_space", true)
        choices(listOf(
            Triple("✕", !sp, { prefs.edit().putBoolean("smart_space", false).apply(); render() }),
            Triple("✓", sp, { prefs.edit().putBoolean("smart_space", true).apply(); render() }),
        ))
        if (lang == Lang.DE) {
            header(pt("de_nouns_sw"))
            val nouns = prefs.getBoolean("de_nouns", true)
            choices(listOf(
                Triple("Haus", nouns, { prefs.edit().putBoolean("de_nouns", true).apply(); render() }),
                Triple("haus", !nouns, { prefs.edit().putBoolean("de_nouns", false).apply(); render() }),
            ))
        }

        val canScripts = Script.choices(lang)
        if (canScripts.size > 1) {
            header(pt("script_head"))
            val m = Script.chosen(context)
            choices(canScripts.map { mode ->
                val label = Script.name(mode)
                Triple(label, m == mode,
                    { Script.setMode(context, mode); render(); refreshSuggestions() })
            })
        }

        header(pt("words_head"))
        val words = UserWords.all(context, lang).sorted()
        if (words.isEmpty() && Picked.all(context, lang).isEmpty()) {
            val tv = TextView(context)
            tv.text = "—"
            tv.setTextColor(cBorder)
            tv.setPadding(dp(8), dp(4), dp(8), dp(4))
            column.addView(tv)
        }
        for (w in words) {
            val rv = makeRow()
            val label = TextView(context)
            label.text = Script.out(context, w)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            label.setTextColor(cText)
            label.gravity = Gravity.CENTER_VERTICAL
            label.setPadding(dp(8), 0, dp(8), 0)
            label.layoutParams = LayoutParams(0, dp(44), 1f)
            rv.addView(label)
            rv.addView(functionKey("✕", 0.9f) {
                UserWords.remove(context, lang, w)
                Dictionary.use(context, lang)      // `remove` dropped the loaded list
                render()
            })
            column.addView(rv)
        }
        // Words raised by a tap on the strip ([Picked]), greyed: they go away
        // by themselves when not tapped again, ✕ takes one off at once (iOS).
        for (w in Picked.all(context, lang).keys.sorted()) {
            if (words.any { it.lowercase() == w }) continue
            val rv = makeRow()
            val label = TextView(context)
            label.text = Script.out(context, w)
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            label.setTextColor(cBorder)
            label.gravity = Gravity.CENTER_VERTICAL
            label.setPadding(dp(8), 0, dp(8), 0)
            label.layoutParams = LayoutParams(0, dp(44), 1f)
            rv.addView(label)
            rv.addView(functionKey("✕", 0.9f) {
                Picked.remove(context, lang, w)
                render()
            })
            column.addView(rv)
        }
        // E-mail addresses typed into e-mail fields: remembered only when
        // switched on here, listed below, each removable (iOS, owner 261202).
        header("@ (${pt("emails_head")})")
        val em = Emails.on(context)
        choices(listOf(
            Triple("✕", !em, { Emails.set(context, false); render() }),
            Triple("✓", em, { Emails.set(context, true); render() }),
        ))
        for (address in Emails.list(context)) {
            val rv = makeRow()
            val label = TextView(context)
            label.text = address
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            label.setTextColor(cText)
            label.isSingleLine = true
            label.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            label.gravity = Gravity.CENTER_VERTICAL
            label.setPadding(dp(8), 0, dp(8), 0)
            label.layoutParams = LayoutParams(0, dp(44), 1f)
            rv.addView(label)
            rv.addView(functionKey("✕", 0.9f) {
                Emails.forget(context, address)
                render()
            })
            column.addView(rv)
        }

        scroll.addView(column)
        // Exactly the three letter rows it replaces, as the emoji panel does:
        // the keyboard must not jump in height when the panel opens.
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, keyH * 3))
        // Same place after a rebuild (a language ticked, the theme): see ImeService.settingsScrollY.
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> service.settingsScrollY = y }
        val keepY = service.settingsScrollY
        scroll.post { scroll.scrollTo(0, keepY) }
        val b = makeRow()
        b.addView(functionKey("ABC", 1.6f) { settingsOpen = false; render(); ImeService.panelClosed?.invoke() })
        b.addView(globeKey(1.2f))
        b.addView(spaceKey(4.2f))
        b.addView(backspaceKey())
        addView(b)
    }

    /**
     * The emoji panel (iOS 0.4.2): lately used first, then the common set, in
     * rows of eight, scrolling. Its bottom row is the one from `123` - ABC to
     * come back, 🌐, space - plus a backspace, because the letter row that
     * carries one is not on screen.
     */
    private fun renderEmoji() {
        letterKeyViews.clear()        // nothing here is a letter key: no glide can start
        // Sections (owner 261201: "sensibly arranged and more"): used lately,
        // then the categories of [Emoji.categories]; each section starts on a
        // row of its own, and the category keys in the bottom row jump to it,
        // the one in sight lit. Rows are recycled (ListView, szlif 261129).
        val recent = Emoji.recent(context)
        val sections = (if (recent.isEmpty()) emptyList() else listOf("🕘" to recent)) + Emoji.categories
        val rows = ArrayList<List<String>>()
        val startRow = IntArray(sections.size)
        val sectionOfRow = ArrayList<Int>()
        for ((si, sec) in sections.withIndex()) {
            startRow[si] = rows.size
            for (chunk in sec.second.chunked(EMOJI_PER_ROW)) { rows.add(chunk); sectionOfRow.add(si) }
        }
        val scroll = android.widget.ListView(context)
        scroll.divider = null
        scroll.dividerHeight = 0
        scroll.selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        scroll.adapter = object : android.widget.BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int) = position
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: android.view.View?,
                                 parent: android.view.ViewGroup): android.view.View {
                val rv = (convertView as? LinearLayout) ?: makeRow().also { r ->
                    r.layoutParams = android.widget.AbsListView.LayoutParams(
                        android.widget.AbsListView.LayoutParams.MATCH_PARENT,
                        android.widget.AbsListView.LayoutParams.WRAP_CONTENT)
                    repeat(EMOJI_PER_ROW) { r.addView(functionKey("", 1f) {}) }
                }
                // Every key re-bound on EVERY use: a recycled row keeps the
                // emoji of the row it was before, and the classic recycling bug
                // is a tap that writes the old one.
                val row = rows[position]
                for (k in 0 until EMOJI_PER_ROW) {
                    val tv = rv.getChildAt(k) as TextView
                    val e = row.getOrNull(k)
                    tv.text = e ?: ""
                    tv.setOnClickListener { if (e != null) tapEmoji(e) }
                }
                return rv
            }
        }
        // Exactly the three letter rows it replaces: the keyboard must not jump
        // in height when the panel opens, and a weighted height would collapse
        // in an input view that sizes itself to its content.
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, keyH * 3))
        val b = makeRow()
        b.addView(functionKey("ABC", 1.4f) { emoji = false; render() })
        val catKeys = sections.mapIndexed { si, sec ->
            functionKey(sec.first, 1f) { scroll.setSelection(startRow[si]) }.also {
                it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                if (android.os.Build.VERSION.SDK_INT >= 26) it.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE)
                b.addView(it)
            }
        }
        fun light(si: Int) { for ((i, k) in catKeys.withIndex()) k.alpha = if (i == si) 1f else 0.45f }
        light(0)
        scroll.setOnScrollListener(object : android.widget.AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: android.widget.AbsListView, state: Int) {}
            override fun onScroll(view: android.widget.AbsListView, first: Int, visible: Int, total: Int) {
                sectionOfRow.getOrNull(first)?.let { light(it) }
            }
        })
        b.addView(backspaceKey(1.4f))
        addView(b)
    }

    /** After a glide the owed space comes first: `pisem 😀`, not `pisem😀`. */
    private fun tapEmoji(e: String, remember: Boolean = true, raw: Boolean = false) {
        glagWord = null
        feedback()
        // [raw]: straight into the field, past Morse and the runes - an
        // emoticon held on the emoji key is `:D`, not `−−−··· −··` (owner
        // 261129). The journal stays, so ↶ still takes it back.
        val ic = (if (raw) service.currentInputConnection?.let { Journal(it) } else conn) ?: return
        if (pendingSpace) {
            if (owesSpace(ic)) { ic.commitText(" ", 1); afterSelfEdit(1) }
            pendingSpace = false
        }
        swipeJustCommitted = false
        lastSwipeWord = ""
        liftSample = null
        clearUndo()
        ic.commitText(e, 1)
        afterSelfEdit(e.length)
        currentWord = ""
        if (remember) Emoji.used(context, e)
        clearSlots()
    }

    /** The script key: tap = the next alphabet (Latin -> Cyrillic -> Glagolitic ->
     *  ...), HOLD = every alphabet of the language in a list, like the
     *  languages held on space: slide onto one and lift (iOS 3c25a28). */
    private fun scriptKey(weight: Float): TextView {
        val tv = baseKey(Script.keyLabel(context), weight)
        tv.isLongClickable = false
        val all = Script.choices(Lang.current(context))
        val hold = Runnable {
            showLangList(tv, all.map { it.name }, Script.chosen(context).name)
            langLabel = { Script.name(Script.Mode.valueOf(it)) }
            tv.isPressed = false
        }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    tv.isPressed = true
                    (tv.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(true)
                    flickHandler.postDelayed(hold, 400L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (langItems != null) moveLangList(tv, e.x, e.y)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(hold)
                    tv.isPressed = false
                    (tv.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(false)
                    val listed = langItems != null
                    val pick = closeLangList()
                    feedback()
                    // Still on the key itself: nothing is chosen, the script
                    // stays (iOS, 261203). Only a slide onto the list picks.
                    val onKey = e.x >= 0f && e.x <= tv.width && e.y >= 0f && e.y <= tv.height
                    if (listed) {
                        if (!onKey && pick != null && pick != Script.chosen(context).name) {
                            Script.setMode(context, Script.Mode.valueOf(pick))
                            render()
                            refreshSuggestions()
                        }
                    } else {
                        Script.next(context)
                        render()
                        refreshSuggestions()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(hold)
                    tv.isPressed = false
                    closeLangList()
                    true
                }
                else -> false
            }
        }
        return tv
    }

    /** Names the language when there is more than one to tell apart. */
    private fun spaceKey(weight: Float): TextView {
        val many = Lang.enabled(context).size > 1
        val tv = functionKey(if (many) Lang.label(Lang.current(context)) else "space", weight) { commit(" ") }
        if (many) {
            // Smaller than a letter, still shrinking to fit (setTextSize would switch auto-size off).
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                tv.setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, TypedValue.COMPLEX_UNIT_SP)
            } else tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        // The hold list ends with ⚙, so it is offered with ONE language too
        // (iOS 0.6.10); sliding between languages still needs two.
        switchesLanguages(tv)
        return tv
    }

    /**
     * With more than one language ticked the space bar also switches them
     * (iOS 0.6.3): slide right = the next ticked language,
     * left = the previous, round the list (never out to the system - that stays
     * 🌐's job); HOLD = the vertical list, slide onto one and lift. So the space
     * is typed on LIFT, inside or outside the key - a thumb that slid a little
     * still gets its space - and a recognised gesture types nothing.
     */
    private fun switchesLanguages(tv: TextView) {
        tv.setOnClickListener(null)
        tv.isLongClickable = false
        var downX = 0f
        var downY = 0f
        var moved = false
        val hold = Runnable {
            // Alphabetically by code, Interslavic among the rest (iOS
            // `showLanguageList`, 261202), so a language is easy to find.
            showLangList(tv, Lang.enabled(context).sorted() + LANG_GEAR)
            tv.isPressed = false
        }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; moved = false
                    tv.isPressed = true
                    // This view watches the whole keyboard for glides; without
                    // this the slide would be taken from the space bar.
                    (tv.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(true)
                    flickHandler.postDelayed(hold, 400L)   // iOS minimumPressDuration 0.4 s
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (langItems != null) moveLangList(tv, e.x, e.y)
                    else if (!moved && (abs(e.x - downX) > touchSlop * 2 || abs(e.y - downY) > touchSlop * 2)) {
                        moved = true
                        flickHandler.removeCallbacks(hold)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(hold)
                    tv.isPressed = false
                    (tv.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(false)
                    val listed = langItems != null
                    val pick = closeLangList()
                    val on = Lang.enabled(context)
                    val now = Lang.current(context)
                    val dx = e.x - downX
                    when {
                        listed && pick == LANG_GEAR -> {
                            logEvent("settings", "panel")
                            // The keyboard's own panel, as from 123's hold (iOS openSettings).
                            settingsOpen = true; symbols = false; emoji = false; service.settingsScrollY = 0
                            render()
                        }
                        listed -> if (pick != null && pick != now) switchLanguage(pick)
                        abs(dx) >= dp(30) && on.size > 1 -> {
                            // Alphabetically by code, like the list on the
                            // hold and the panel (owner 261211). A slide to
                            // the LEFT goes forward, as a page is turned
                            // (owner 261221: the other way read as backwards).
                            val order = on.sorted()
                            val i = order.indexOf(now).coerceAtLeast(0)
                            switchLanguage(order[(i + if (dx < 0) 1 else order.size - 1) % order.size])
                        }
                        else -> commit(" ")
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(hold)
                    tv.isPressed = false
                    closeLangList()
                    true
                }
                else -> false
            }
        }
    }

    /** The glide state of the word before belongs to the old language and is
     *  closed (iOS `switchLanguage`); the system then rebuilds the view. */
    private fun switchLanguage(lang: String) {
        feedback()
        pendingSpace = false
        swipeJustCommitted = false
        lastSwipeWord = ""
        trimAfterWipe = ""
        clearUndo()
        service.switchToLanguage(lang)
    }

    /** 🌐: tap = the next ticked language (Gboard's habit), or the system
     *  keyboard picker when only one is ticked. HOLD opens a two-item strip:
     *  ⚙ this keyboard's own settings, 🌐 the system keyboard picker.
     *
     *  The settings were reachable only from the app icon, which meant leaving
     *  whatever you were typing - and a tester does not necessarily know the
     *  keyboard has an app at all. Icons and not words on
     *  purpose: the keyboard surface carries no translated strings, and a gear
     *  reads the same in all six languages. The strip is the same one the
     *  letter keys use, so a hold-and-slide works exactly as it does there;
     *  The PICKER sits first, over the key, so a plain hold-and-release does
     *  what holding the globe always did - and it is the only way back from
     *  a foreign keyboard, so it must not need aiming. The gear is one slide
     *  to the right. */
    private fun globeKey(weight: Float): TextView {
        val gear = APP_ITEM
        val picker = "🌐"
        val tv = baseKey("🌐", weight)
        // The view's own long-press machinery competes with ours for the hold.
        tv.isLongClickable = false
        var downX = 0f
        var downY = 0f
        val longPress = Runnable { showPopup(tv, listOf(picker, gear), downX, stripOnly = true); tv.isPressed = false }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y
                    tv.isPressed = true
                    flickHandler.postDelayed(longPress, longPressMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (popupItems != null) movePopup(tv, e.x, e.y)
                    else if (abs(e.x - downX) > touchSlop * 2 || abs(e.y - downY) > touchSlop * 2) {
                        flickHandler.removeCallbacks(longPress)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    // The system rotates the languages (subtypes) and tells the
                    // service, which rebuilds the keyboard for the new one.
                    val stripWasUp = popupItems != null
                    when (closePopup()) {
                        gear -> { logEvent("settings", "app"); service.openApp() }
                        picker -> { logEvent("globe", "picker"); service.switchIme() }
                        // Lifted off the icons: cancelled, nothing happens.
                        null -> if (stripWasUp) logEvent("globe", "cancel")
                                else { logEvent("globe", "next"); if (!service.nextLanguage()) service.switchIme() }
                        else -> {}
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    closePopup()
                    true
                }
                else -> false
            }
        }
        return tv
    }

    /** `123` and `#+=` pages, laid out as on iOS (ab921f2, 559a71f): the third
     *  row runs between the page key and backspace, and the bottom row is
     *  ABC, 🌐, space, return. */
    private fun renderSymbols() {
        val rows = if (symbolsPage2) Layout.symbolRows else Layout.numericRows
        rows.forEachIndexed { index, row ->
            val rv = makeRow()
            if (index == 2) {
                rv.addView(functionKey(if (symbolsPage2) "123" else "#+=", 1.5f) {
                    symbolsPage2 = !symbolsPage2; render()
                })
            }
            // `,` and `?` hold nothing on these pages; the rest follow iOS.
            row.forEach { ch -> rv.addView(symbolKey(ch, 1f, Layout.numericHold[ch])) }
            if (index == 2) {
                rv.addView(backspaceKey())
            }
            addView(rv)
        }
        val b = makeRow()
        b.addView(functionKey("ABC", 1.6f) { symbols = false; symbolsPage2 = false; render() })
        b.addView(globeKey(1.2f))
        b.addView(spaceKey(5.6f))
        b.addView(functionKey("⏎", 1.6f) { enter() })
        addView(b)
    }

    private fun makeRow(): LinearLayout {
        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        row.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        // A row lines its keys up by text BASELINE by default, so a label that
        // wrapped onto two lines (`ⰀⰁⰂ`, `Medžuslovjansky`, Glagolitic `y` = `ⱐⰹ`)
        // pushed its key down out of the row.
        row.isBaselineAligned = false
        return row
    }

    /** A key's label. A Thai vowel or tone sign alone has nothing to sit on:
     *  it gets a no-break space as its carrier (iOS, 261203). */
    private fun keyLabel(ch: Char): String {
        val t = keyText(ch)
        if (Lang.current(context) == Lang.TH && t.length == 1 &&
            Character.getType(t[0]) == Character.NON_SPACING_MARK.toInt()) return " " + t
        return Script.label(context, t)
    }

    /** The Latin text a letter key writes, with the shift applied: its own
     *  character, or in Cyrillic the digraph behind `љ` / `њ` (`Layout.keyText`).
     *  `Lj` titlecases the way `Script.cased` expects, so `Љ` comes out right. */
    private fun keyText(ch: Char): String {
        val lang = Lang.current(context)
        if (lang == Lang.TH) return Layout.thaiKey(ch, shift).toString()
        val base = Layout.keyText(ch, Script.mode(context), lang)
        return if (shift) base.replaceFirstChar { it.uppercaseChar() } else base
    }

    private fun letterKey(ch: Char): TextView {
        // Label in the chosen script; the key itself stays the Latin letter `ch`.
        val label = keyLabel(ch)
        val tv = baseKey(label, 1f)
        // Morse: the letter over its code, two lines (Morse.keyLabel).
        if (Script.morse(context)) {
            tv.maxLines = 2
            if (android.os.Build.VERSION.SDK_INT >= 26)
                tv.setAutoSizeTextTypeUniformWithConfiguration(7, 18, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        val lang = Lang.current(context)
        val latin = Script.mode(context) == Script.Mode.LATIN
        // Whether this key has a letter of the keyboard's OWN on it (flick target).
        val hasAccent = Layout.longPress(ch, false, lang) != null
        val titlo = Titlo.offered(context)
        // Old Cyrillic letters (261201) after the key's own holds, in every
        // language typed in Cyrillic (Proto-Slavic's one mode is Latin text).
        val oldCyr = (Script.mode(context) == Script.Mode.CYRILLIC && lang != Lang.SLA) ||
            (latin && Script.offered(lang).contains(Script.Mode.CYRILLIC) && Script.runes(context) == null &&
                !Script.morse(context))
        // Runes: the key's own Latin letter closes every hold, after the runes,
        // written as it is - most rune keys hold nothing else (iOS, owner 261202).
        fun runePlain(up: Boolean): String? =
            if (!ch.isLetter() || Script.runes(context) == null) null
            else if (up) ch.uppercaseChar().toString() else ch.lowercaseChar().toString()
        fun holdItems(up: Boolean): List<String> {
            val own = Layout.variants(ch, up, lang, latin, titlo, Script.runes(context),
                KeyRows.isQwertz(context, lang)) +
                (if (oldCyr) Layout.oldCyrillic(Script.out(context, ch.toString()), up) else emptyList())
            val plain = runePlain(up)
            return if (plain != null && plain !in own) own + plain else own
        }
        val holds = holdItems(false).isNotEmpty()
        val flickThreshold = dp(22)

        var downX = 0f
        var downY = 0f
        var handled = false
        // The finger's path in KeyboardView coordinates (x, y, ms triples), for
        // logHoldTravel: a glide swallowed by the hold strip (261129).
        val holdPts = ArrayList<Float>()
        val here = IntArray(2)
        var holdT0 = 0L
        fun holdPoint(e: MotionEvent) {
            holdPts.add(e.rawX - here[0]); holdPts.add(e.rawY - here[1])
            holdPts.add((e.eventTime - holdT0).toFloat())
        }
        val longPress = Runnable {
            val items = holdItems(shift)
            if (items.isNotEmpty()) {
                showPopup(tv, items, downX)
                handled = true
                tv.isPressed = false
            }
        }

        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; handled = false
                    getLocationOnScreen(here); holdT0 = e.eventTime
                    holdPts.clear(); holdPoint(e)
                    tv.isPressed = true
                    showKeyPreview(tv)
                    if (holds) flickHandler.postDelayed(longPress, longPressMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    holdPoint(e)
                    if (popupItems != null) { movePopup(tv, e.x, letter = true); return@setOnTouchListener true }
                    if (abs(e.x - downX) > touchSlop || abs(e.y - downY) > touchSlop) {
                        flickHandler.removeCallbacks(longPress)
                        hideKeyPreview()          // becoming a flick/glide, not a tap
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    // A plain tap keeps the bubble a moment after the lift
                    // (261201): a quick tap otherwise showed it for one frame.
                    if (popupItems == null && !handled) hideKeyPreviewSoon() else hideKeyPreview()
                    holdPoint(e)
                    val stripWasUp = popupItems != null
                    val out = stripWasUp && popupOut
                    popupOut = false
                    val chosen = closePopup()
                    if (out && chosen == null && holdPts.size >= 9 &&
                        trailLength(ArrayList(holdPts)) > keyWidth(computeCenters()) * 2f) {
                        // Variant 1 (owner 261211): past the strip's end and
                        // over two keys away - the whole path from the touch
                        // down goes to the decoder as a glide.
                        decodeSwipe(ArrayList(holdPts))
                        return@setOnTouchListener true
                    }
                    if (stripWasUp) logHoldTravel(ArrayList(holdPts), chosen)
                    chosen?.let { item ->
                        val t = Titlo.split(item)
                        if (item == runePlain(shift) && item !in Layout.variants(ch, shift, lang, latin, titlo,
                                Script.runes(context), KeyRows.isQwertz(context, lang))) {
                            // The Latin letter of a rune key: past the runes, and the
                            // record of rune letters ends here (iOS `insertLiteral`).
                            Runes.tail = ""
                            tapEmoji(item, remember = false, raw = true)
                        } else if (t != null) putTitlo(t.first, t.second) else commit(Script.out(context, item), item)
                    }
                    if (!handled) {
                        val dx = e.x - downX
                        val dy = e.y - downY
                        // Upward flick (mostly vertical) => the keyboard's own letter.
                        val flickUp = hasAccent && dy < -flickThreshold && abs(dy) >= abs(dx)
                        if (flickUp) {
                            Layout.longPress(ch, shift, lang)?.let { commit(Script.out(context, it), it) }
                        } else {
                            keyText(ch).let { commit(Script.out(context, it), it) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    hideKeyPreview()
                    closePopup()
                    true
                }
                else -> false
            }
        }
        letterKeyViews.add(ch to tv)
        return tv
    }

    /** A mark key. With [hold] it opens the popup like a letter (iOS 559a71f):
     *  tap = the mark, hold and slide = one of [hold]. */
    private fun symbolKey(ch: Char, weight: Float = 1f, hold: List<String>? = null): TextView {
        val tv = baseKey(ch.toString(), weight)
        if (hold == null) {
            tv.setOnClickListener {
                Symbols.record(context, ch.toString(), Symbols.TAP)
                commit(ch.toString())
            }
            return tv
        }
        tv.isLongClickable = false
        var downX = 0f
        var downY = 0f
        val longPress = Runnable { showPopup(tv, hold, downX, mayOverhang = true); tv.isPressed = false }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y
                    tv.isPressed = true
                    flickHandler.postDelayed(longPress, longPressMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (popupItems != null) movePopup(tv, e.x)
                    else if (abs(e.x - downX) > touchSlop * 2 || abs(e.y - downY) > touchSlop * 2) {
                        flickHandler.removeCallbacks(longPress)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    val chosen = closePopup()
                    Symbols.record(context, chosen ?: ch.toString(), if (chosen != null) Symbols.HOLD else Symbols.TAP)
                    commit(chosen ?: ch.toString())
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    flickHandler.removeCallbacks(longPress)
                    tv.isPressed = false
                    closePopup()
                    true
                }
                else -> false
            }
        }
        return tv
    }

    private fun functionKey(text: String, weight: Float, onTap: () -> Unit): TextView {
        val tv = baseKey(text, weight)
        tv.setOnClickListener { onTap() }
        return tv
    }

    /** Backspace with press-and-hold: one tap deletes normally; holding deletes
     *  word by word, a little faster the longer you hold (never whole lines).
     *  A hold that STARTED by wiping a glided word trims it instead: the word
     *  comes back one letter short and loses letters while held - the way to
     *  fix an ending without first tapping space. */
    private fun backspaceKey(weight: Float = 1.5f): TextView {
        val tv = baseKey("⌫", weight)
        // The view's own long-press machinery competes with ours for the same
        // hold and buys nothing here.
        tv.isLongClickable = false
        val repeat = object : Runnable {
            override fun run() {
                // Held right after a glide (iOS 0.5.14): the tap
                // already took the last letter, so the first held step takes the
                // rest of that word and offers the glide's other guesses; then
                // whole words, as for any held backspace.
                if (trimAfterWipe.isNotEmpty()) {
                    val stem = trimAfterWipe
                    trimAfterWipe = ""
                    val ic = conn
                    val before = ic?.getTextBeforeCursor(stem.length, 0)?.toString().orEmpty()
                    if (ic != null && before == stem) {
                        ic.deleteSurroundingText(stem.length, 0)
                        afterSelfEdit(-stem.length)
                    }
                    clearUndo()
                    if (lastSwipeCandidates.isNotEmpty()) {
                        showSwipeAlts(lastSwipeCandidates, highlight = -1)
                    } else refreshSuggestions()
                    feedback()
                    flickHandler.postDelayed(this, backspaceInterval)
                    return
                }
                // deleteWordBackward says whether anything is left to delete.
                val more = deleteWordBackward()
                feedback()
                if (!more) return
                // Deleting whole WORDS at the old floor of 130 ms was about eight
                // words a second - far past the point where a thumb can react to
                // what it sees. Slower ramp, higher floor.
                backspaceInterval = maxOf(200L, backspaceInterval - 15L)
                flickHandler.postDelayed(this, backspaceInterval)
            }
        }
        tv.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    tv.isPressed = true
                    // A finger resting on a key is never perfectly still, and
                    // this view watches the whole keyboard for glides - so the
                    // parent used to steal the gesture the moment the thumb
                    // twitched, cancelling the repeat before it ever fired.
                    // That is why holding backspace appeared to do nothing.
                    (tv.parent as? android.view.ViewGroup)
                        ?.requestDisallowInterceptTouchEvent(true)
                    lastWipeRemoved = ""
                    trimming = false
                    backspace()                       // a tap is still one character
                    trimAfterWipe = ""
                    // Right after a glide `backspace()` took the whole word; a TAP
                    // means "fix the ending" (parity with iOS 0.5.14), so it comes straight back one letter short. A hold
                    // then takes the stem as well (see `repeat`).
                    val stem = lastWipeRemoved.trimEnd().dropLast(1)
                    if (lastWipeRemoved.isNotEmpty() && stem.isNotEmpty()) {
                        val ic = conn
                        if (ic != null) {
                            ic.commitText(stem, 1)
                            afterSelfEdit(stem.length)
                            trimAfterWipe = stem
                        }
                        clearUndo()
                        refreshSuggestions()
                    }
                    backspaceInterval = 260L
                    flickHandler.postDelayed(repeat, 500L)   // then whole words; 350 ms fired on ordinary taps
                    true
                }
                // Consume movement too, so a twitch cannot hand the gesture
                // upward mid-hold.
                MotionEvent.ACTION_MOVE -> true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tv.isPressed = false
                    (tv.parent as? android.view.ViewGroup)
                        ?.requestDisallowInterceptTouchEvent(false)
                    flickHandler.removeCallbacks(repeat)
                    trimAfterWipe = ""
                    trimming = false
                    true
                }
                else -> false
            }
        }
        return tv
    }

    /** Dead space in a letter row, built exactly like a key so the columns of
     *  the keys beside it land where the Latin grid puts them. Used where a
     *  script has no letter for a key (Cyrillic, Glagolitic: no `q w x`). */
    private fun spacer(weight: Float): android.view.View {
        val v = android.view.View(context)
        val lp = LayoutParams(0, keyH, weight)
        lp.setMargins(dp(1), dp(1), dp(1), dp(1))
        v.layoutParams = lp
        return v
    }

    private fun baseKey(text: String, weight: Float): TextView {
        val tv = TextView(context)
        tv.text = text
        tv.typeface = face          // bundled Noto Glagolitic in Glagolitic (GlagFont)
        tv.gravity = Gravity.CENTER
        // Owner 261210: med and min looked as fat as max, because the label
        // grew with the SYSTEM font (1.5 on a26) whatever the key size. Only
        // max follows the system font now; med and min have their own, smaller
        // label in dp, which the system font does not touch.
        val pct = sizePct()
        val (labelUnit, labelMax) = when {
            pct >= 100 -> TypedValue.COMPLEX_UNIT_SP to 20
            pct >= SIZES[1] -> TypedValue.COMPLEX_UNIT_DIP to 20
            else -> TypedValue.COMPLEX_UNIT_DIP to 17
        }
        tv.setTextSize(labelUnit, labelMax.toFloat())
        // One line, shrinking to fit: a wide label never wraps onto a second line.
        tv.maxLines = 1
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            tv.setAutoSizeTextTypeUniformWithConfiguration(8, labelMax, 1, labelUnit)
        } else {
            tv.ellipsize = android.text.TextUtils.TruncateAt.END
        }
        tv.setTextColor(cText)
        // 261201 (owner): the pressed key itself changes colour, not only the
        // bubble above it - a password shown as ••• gives no other sign that
        // the key was hit. The key listeners already set isPressed.
        tv.background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), android.graphics.drawable.ColorDrawable(cKeyPressed))
            addState(intArrayOf(), android.graphics.drawable.ColorDrawable(cKey))
        }
        val lp = LayoutParams(0, keyH, weight)
        lp.setMargins(dp(1), dp(1), dp(1), dp(1))   // bigger touch area, fewer dead gaps
        tv.layoutParams = lp
        tv.isClickable = true
        tv.isLongClickable = true
        return tv
    }

    /** [s] as shown; [latin] = the same in the keyboard's Latin, given by the
     *  letter keys so Polish Glagolitic can re-write the word (iOS 0.6.12). */
    private fun commit(s: String, latin: String? = null) {
        inputSeq++
        // Interslavic Glagolitic: the v key writes the soft yer ⱐ. After l or n
        // that IS lj/nj (ⰾⱐ ⱀⱐ), and ⱐ already reads back as j, so the wordlist
        // and the glide see plain Interslavic. Deliberately NOT re-typed as "j"
        // as iOS 0593919 does: a lone j converts to ⰹ, and konj came out ⰽⱁⱀⰹ
        // (measured on a55, 3.11.17).
        // A letter typed inside the post-glide window EXTENDS the word that was
        // just glided - the very case the backspace path below already handles.
        // Smart space must not fire there, or `pisem` + `s` lands as `pisem s`
        // instead of `pisems`, which in an inflected language is the common case,
        // not the edge one. Read it BEFORE swipeJustCommitted is cleared.
        // The window is now only a CEILING. Inside it, the wordlist decides: a
        // letter extends the glided word only if the two together can still
        // grow into a word. Time alone glued the start of the next word onto
        // the last one whenever the user typed quickly (`wyjsc` + `s` ->
        // `wyjscs`), and that is the frequent case - extending a glide is the
        // rare one. Price: extending into a word the list does NOT know gets a
        // space instead; adding it once with the + chip fixes it for good,
        // because UserWords is part of the list this asks.
        // Past the window, one more case still extends: the letter COMPLETES a
        // word that is more frequent than the glided one (`her` + `e` = `here`,
        // where picking `her`, pausing and tapping `e` used to give `her e`).
        // A whole, MORE common word guards the frequent case the window exists
        // for - the next word starting right after a glide - because `her` + `s`
        // (`hers`) or `the` + `y` (`they`) is a rarer word and keeps its space.
        val sinceGlide = SystemClock.uptimeMillis() - swipeCommitAtMs
        val glidedLatin = Script.toLatin(context, lastSwipeWord).lowercase()
        val joinedLatin = (glidedLatin + Script.toLatin(context, s)).lowercase()
        val extendingGlide = swipeJustCommitted && s.isNotEmpty() && s[0].isLetter() && (
            (sinceGlide <= SWIPE_WIPE_WINDOW_MS && Dictionary.hasPrefix(joinedLatin)) ||
                (sinceGlide <= LATE_EXTEND_MS &&
                    Dictionary.frequency(joinedLatin) > Dictionary.frequency(glidedLatin).coerceAtLeast(0))
            )
        if (extendingGlide) pendingSpace = false

        // Ukrainian: an apostrophe right after a letter is INSIDE the word
        // (`п'ять`), also right after a glide - the owed space is dropped and
        // the word goes on (iOS 0.6.6). A leading one stays a quote mark.
        val lang = Lang.current(context)
        val apostropheInWord = s == "'" && lang in Lang.APOSTROPHE_IN_WORD &&
            conn?.getTextBeforeCursor(1, 0)
                ?.lastOrNull()?.isLetter() == true
        if (apostropheInWord) pendingSpace = false

        // A glide the user KEPT is a measurement of their own thumb: the word
        // stood in the text until a space or a mark closed it. A letter means
        // the word is being EXTENDED, so the text no longer holds the word that
        // was decoded and the gesture says nothing about where the thumb sits.
        if (swipeJustCommitted && !extendingGlide && !apostropheInWord &&
            s.isNotEmpty() && !s[0].isLetter()) {
            learnLift()
        }
        recased = null       // any other key ends a shift-key re-casing run
        backToWord = false
        swipeJustCommitted = false
        clearUndo()          // one-shot: the undo chip dies on the next key
        feedback()
        val ic = conn ?: return
        if (s.isEmpty()) return
        val c0 = s[0]
        if (c0.isLetter()) lastLetterTapMs = SystemClock.uptimeMillis()

        // Adaptive ranking: count a hand-typed known word when a terminator lands.
        if (!c0.isLetter()) {
            val before = ic.getTextBeforeCursor(48, 0)?.toString().orEmpty()
            // A Ukrainian apostrophe is not a terminator: `п'` is half a word.
            val w = if (apostropheInWord) ""
                else Script.toLatin(context, trailingWord(before)).lowercase()
            if (w.length >= 2 && Dictionary.contains(w)) {
                Usage.record(context, w)
                Popularity.record(context, w)
            }
        }

        // Polish Glagolitic: letters re-write the word under the cursor; any
        // other key first finishes it (the od-/pod- + z split).
        val glag = Script.rewritesWord(context)
        if (glag && latin != null && c0.isLetter()) {
            var lead = 0
            if (pendingSpace) {
                if (owesSpace(ic)) { ic.commitText(" ", 1); lead = 1 }
                pendingSpace = false
            }
            afterSelfEdit(lead + glagType(ic, latin))
            refreshSuggestions()
            consumeOneShotShift()
            return
        }
        var finished = 0
        if (glag) finished = finishGlagWord(ic) else glagWord = null

        // Smart space: a word carries no trailing space, so the space is owed to
        // the NEXT thing typed.
        var inserted = s.length + finished
        if (pendingSpace) {
            when {
                c0 == ' ' -> { ic.commitText(" ", 1); inserted = 1 + finished; pendingSpace = false }   // user's own space, no double
                c0 in ATTACH_PUNCT -> { ic.commitText(s, 1); pendingSpace = true }  // glue punct, stay armed
                else -> {
                    if (owesSpace(ic) && !elidedBefore(ic)) {
                        ic.commitText(" $s", 1); inserted = s.length + 1 + finished
                    } else {
                        ic.commitText(s, 1)    // guard: never a leading/double space
                    }
                    pendingSpace = false
                }
            }
        } else if (isvGlag && latin != null && latin.lowercase() == "z" && !isvSplitD &&
            ic.getTextBeforeCursor(1, 0)?.toString().let { it == "ⰴ" || it == "Ⰴ" }) {
            // Interslavic Glagolitic: z after a typed d makes dzelo ⰷ, unless
            // that d was ḍ (hold d), which stays apart (variant 1, iOS 0593919).
            val big = ic.getTextBeforeCursor(1, 0)?.toString() == "Ⰴ"
            ic.deleteSurroundingText(1, 0)
            ic.commitText(if (big) "Ⰷ" else "ⰷ", 1)
            inserted = finished
        } else {
            ic.commitText(s, 1)
        }
        if (latin != null) isvSplitD = latin == "ḍ" || latin == "Ḍ"
        afterSelfEdit(inserted)
        refreshSuggestions()
        consumeOneShotShift()          // a tapped capital lasts exactly one letter
    }

    // ---- ↶ / ↷: undo and redo the keyboard's OWN edits (iOS 0593919, 151c9e6) ----
    // A journal at the level of the field's characters (Morse, runes and
    // Glagolitic included): what this keyboard inserted or deleted, grouped by
    // 0.5 s (a glide's replacement, a word typed in one go), at most 50 groups,
    // inserts in a row merged. A caret move or an edit that is not ours drops
    // it. Android could ask the editor for more, but the model stays the iOS
    // one: we take back only what we did.

    private sealed class Step {
        data class Ins(val s: String) : Step()
        data class Del(val s: String) : Step()
    }

    private fun record(step: Step) {
        if (!recording) return
        redoStack.clear()
        val now = SystemClock.uptimeMillis()
        if (journal.isEmpty() || now - lastStepAt > 500) {
            journal.add(ArrayList())
            if (journal.size > 50) journal.removeAt(0)
        }
        val g = journal.last()
        val last = g.lastOrNull()
        // A titlo mark typed after its letter is one character with it.
        if (step is Step.Ins && last is Step.Ins) g[g.size - 1] = Step.Ins(last.s + step.s) else g.add(step)
        lastStepAt = now
        lastOwnChangeAt = now
        showUndoButtons()
    }

    private fun dropJournal() {
        if (journal.isEmpty() && redoStack.isEmpty()) return
        journal.clear(); redoStack.clear()
        showUndoButtons()
    }

    private fun showUndoButtons() {
        undoBtn?.let { it.isEnabled = journal.isNotEmpty(); it.alpha = if (it.isEnabled) 1f else 0.3f }
        redoBtn?.let { it.isEnabled = redoStack.isNotEmpty(); it.alpha = if (it.isEnabled) 1f else 0.3f }
    }

    /** ↶ ↷ step aside while the strip shows words (owner 261221, variant A):
     *  at `dosz` they and ⌄ left room for `＋ dosz` and ONE word. With the
     *  strip empty they come back. Only on a change, so a glide's live
     *  preview does not re-layout the row on every frame. */
    private fun fitUndoToStrip() {
        val words = suggestionViews.any { !it.text.isNullOrEmpty() }
        val want = if (words) GONE else VISIBLE
        undoBtn?.let { if (it.visibility != want) it.visibility = want }
        redoBtn?.let { if (it.visibility != want) it.visibility = want }
    }

    /** Records what goes through it; everything else passes untouched. */
    private inner class Journal(target: InputConnection) : InputConnectionWrapper(target, false) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            if (recording && text != null) {
                val sel = super.getSelectedText(0)?.toString()
                if (!sel.isNullOrEmpty()) record(Step.Del(sel))
                if (text.isNotEmpty()) record(Step.Ins(text.toString()))
            }
            return super.commitText(text, newCursorPosition)
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            if (recording && beforeLength > 0) {
                val t = super.getTextBeforeCursor(beforeLength, 0)?.toString().orEmpty()
                if (t.isNotEmpty()) record(Step.Del(t))
            }
            return super.deleteSurroundingText(beforeLength, afterLength)
        }
    }

    private fun applyGroup(group: List<Step>, back: Boolean) {
        val ic = service.currentInputConnection ?: return
        recording = false
        var delta = 0
        ic.beginBatchEdit()
        for (step in if (back) group.asReversed() else group) {
            val removes = (step is Step.Ins) == back
            val s = when (step) { is Step.Ins -> step.s; is Step.Del -> step.s }
            if (removes) { ic.deleteSurroundingText(s.length, 0); delta -= s.length }
            else { ic.commitText(s, 1); delta += s.length }
        }
        ic.endBatchEdit()
        recording = true
        lastStepAt = 0L
        lastOwnChangeAt = SystemClock.uptimeMillis()
        afterSelfEdit(delta)
        glagWord = null
        pendingSpace = false
        swipeJustCommitted = false
        lastSwipeWord = ""
        lastSwipeCandidates = emptyList()
        clearUndo()
        showUndoButtons()
        refreshSuggestions()
    }

    private fun undoStep() {
        logEvent("undo")
        feedback()
        val g = journal.removeLastOrNull() ?: return
        redoStack.add(g)
        applyGroup(g, back = true)
    }

    private fun redoStep() {
        logEvent("redo")
        feedback()
        val g = redoStack.removeLastOrNull() ?: return
        journal.add(g.toMutableList())
        applyGroup(g, back = false)
    }

    // ---- the titlo button on the bar (iOS 151c9e6) ----

    /** The digits right before the caret, or the selection when it is digits. */
    private fun numberAtCaret(ic: InputConnection): Pair<String, Boolean>? {
        val sel = ic.getSelectedText(0)?.toString()
        if (!sel.isNullOrEmpty() && sel.all { it in '0'..'9' }) return sel to true
        val before = ic.getTextBeforeCursor(12, 0)?.toString().orEmpty()
        val d = before.takeLastWhile { it in '0'..'9' }
        return if (d.isEmpty()) null else d to false
    }

    /** One tap does what fits (owner 261124): titlo over the selection (or off,
     *  if it has one); after digits the number in Glagolitic capitals between
     *  dots (·ⰓⰋⰂ·, or closing ·digits with ·); otherwise · to start a number.
     *  Without a selection the titlo never jumps over a word. */
    private fun titloOnWord() {
        feedback()
        val ic = conn ?: return
        val sel = ic.getSelectedText(0)?.toString()
        if (sel != null && sel.any { it.isLetter() }) {
            val now = if (Titlo.has(sel)) Titlo.strip(sel) else Titlo.over(sel)
            ic.commitText(now, 1)
            afterSelfEditTo(minOf(selStart, selEnd) + now.length)
            afterTitlo()
            return
        }
        val num = numberAtCaret(ic)
        val n = num?.first?.toIntOrNull()
        val g = n?.let { Titlo.numeral(it) }
        if (num != null && g != null) {
            val before = ic.getTextBeforeCursor(16, 0)?.toString().orEmpty()
            val opened = !num.second && before.dropLast(num.first.length).lastOrNull() == '·'
            // A number is marked with dots, never with a titlo (owner 261124:
            // "the titlo over a letter from the hold, the dot for numbers"):
            // digits -> ·ⰓⰋⰂ·, ·digits -> ⰓⰋⰂ· (iOS 151c9e6 still puts a titlo
            // over plain digits - port the change to iOS).
            val text = if (opened) g + "·" else "·" + g + "·"
            if (num.second) {
                ic.commitText(text, 1)
                afterSelfEditTo(minOf(selStart, selEnd) + text.length)
            } else {
                ic.deleteSurroundingText(num.first.length, 0)
                ic.commitText(text, 1)
                afterSelfEdit(text.length - num.first.length)
            }
            afterTitlo()
            return
        }
        commit("·")
        afterTitlo()
    }

    /** A titlo item from a letter's hold ([Titlo], iOS `putTitlo`). With text
     *  selected the whole selection is marked and the letter is not written;
     *  otherwise the letter goes in as any letter, then its mark. */
    private fun putTitlo(base: String, mark: String) {
        val ic = conn ?: return
        val sel = ic.getSelectedText(0)?.toString()
        if (sel != null && sel.any { it.isLetter() }) {
            val now = Titlo.over(sel)
            ic.commitText(now, 1)
            afterSelfEditTo(minOf(selStart, selEnd) + now.length)
            afterTitlo()
            return
        }
        // Closing half: the run from the opening half to the caret is written
        // again with the new letter, halves filled in (read BEFORE the letter
        // goes in).
        val before = ic.getTextBeforeCursor(160, 0)?.toString().orEmpty()
        val run = if (mark == Titlo.CLOSE) Titlo.openRun(before) else null
        if (run != null) {
            var lead = 0
            if (pendingSpace) { ic.commitText(" ", 1); lead = 1; pendingSpace = false }
            val bare = Titlo.strip(run)
            val letters = if (Script.rewritesWord(context))
                Script.out(context, Script.softenPL(Script.toLatin(context, bare) + base))
            else bare + Script.out(context, base)
            ic.deleteSurroundingText(run.length, 0)
            val now = Titlo.over(letters)
            ic.commitText(now, 1)
            afterSelfEdit(lead - run.length + now.length)
            afterTitlo()
            return
        }
        commit(Script.out(context, base), base)
        // Two glyphs from one key: written again with the mark over both.
        val glyphs = Script.out(context, base)
        val wrote = if (Script.rewritesWord(context)) glagWord?.second.orEmpty() else glyphs
        val tail = ic.getTextBeforeCursor(glyphs.length, 0)?.toString()
        if (Titlo.clusters(glyphs).size > 1 && wrote.endsWith(glyphs) && tail == glyphs) {
            ic.deleteSurroundingText(glyphs.length, 0)
            val now = Titlo.apply(glyphs, mark)
            ic.commitText(now, 1)
            afterSelfEdit(now.length - glyphs.length)
        } else {
            ic.commitText(mark, 1)
            afterSelfEdit(mark.length)
        }
        afterTitlo()
    }

    /** A word with a titlo is an abbreviation, never a word to learn or to
     *  complete; the Polish word re-write starts after it (`Script.endsAtomic`). */
    private fun afterTitlo() {
        glagWord = null
        swipeJustCommitted = false
        lastSwipeWord = ""
        pendingSpace = false
        refreshSuggestions()
    }

    /**
     * True when the editor currently holds a SELECTION.
     *
     * This has to be asked before every delete, because `deleteSurroundingText`
     * does not do what its name suggests when text is selected: it removes
     * characters AROUND the selection and leaves the selection itself in place.
     * So selecting a paragraph and pressing backspace ate the text next to it
     * while the selected block stayed - and holding backspace chewed backwards
     * through the rest of the document. Losing the user's writing is the worst
     * thing a keyboard can do, so every delete path checks this first.
     */
    private var selStart = 0
    private var selEnd = 0

    /**
     * Where the word being typed may begin, as a cursor position; -1 = no
     * limit. For a language written without spaces between words (Thai) the
     * text gives no boundary, so the keyboard keeps its own (261206): at the
     * start of a new field session (no word carried over from text left there
     * before) and after a word it wrote itself (a glide, a strip word). Only the
     * suggestion strip reads it; a cursor moved back before it lifts it.
     */
    private var wordFloor = -1

    private fun markWordEnd() {
        if (!Layout.spacedWords(Lang.current(context))) wordFloor = selEnd
    }

    /**
     * Cursor positions OUR OWN edits produced, newest last.
     *
     * The editor reports every caret change and nothing in that report says who
     * caused it. Predicting where our own edit leaves the cursor is what
     * separates "the keyboard just typed" from "the user tapped somewhere
     * else" - and only the second may cancel an owed space or a just-glided
     * word. A RING rather than one value because the reports are asynchronous:
     * swiping a second word before the first word's report arrives would
     * otherwise read that late report as a user jump and cancel smart space
     * mid-sentence.
     */
    private val expectedCursors = ArrayDeque<Int>()

    /** Record where our own edit left the cursor. [delta] = inserted - deleted. */
    private fun afterSelfEdit(delta: Int) = afterSelfEditTo(maxOf(0, selEnd + delta))

    private fun afterSelfEditTo(at: Int) {
        selStart = at
        selEnd = at
        expectedCursors.addLast(at)
        while (expectedCursors.size > 4) expectedCursors.removeFirst()
    }

    /**
     * The keyboard came up, or came back from another app. The text decides the
     * shift: a keyboard that opens with shift off in the middle of a sentence
     * used to type the rest of it lowercase forever, and one that opens armed
     * puts a capital in the middle of a word (iOS `viewWillAppear`, `byh Dobra`).
     */
    fun onInputStarted(info: android.view.inputmethod.EditorInfo? = null, restarting: Boolean = true) {
        dropJournal()
        // Where the caret is, from the field, also on a RESTART: an app that
        // empties its field (setText("") behind the ⊗ of the writing tab)
        // restarts input, and the old caret (20) with no text before it read
        // as "not sure the field is empty" - no capital at its start (261221).
        val at = info?.initialSelEnd ?: -1
        if (at >= 0) { selStart = info?.initialSelStart ?: at; selEnd = at }
        // A new field session: text already in the field is not the word typed now.
        if (!restarting) wordFloor = if (at >= 0) at else -1
        // Numbers, phone, date: open on the `123` page; back to letters for
        // the next ordinary field if it was this that opened it (Field).
        if (Field.digits) {
            if (!symbols || emoji) { symbols = true; symbolsPage2 = false; emoji = false; symbolsByField = true; render() }
        } else if (symbolsByField) {
            symbolsByField = false
            if (symbols) { symbols = false; symbolsPage2 = false; render() }
        }
        shiftByHand = false
        recased = null
        liftSample = null
        touchLift = Lift.get(context)
        rearmShift()
    }

    /** Called by the service whenever the editor reports cursor/selection. */
    fun onSelectionChanged(start: Int, end: Int) {
        // Anything but a position one of our own edits produced means the user
        // moved the caret - tapped into an older word, dragged a handle,
        // selected something. A space owed to the next word and a glide that
        // backspace may still wipe whole both belong to the place they were
        // created; carried anywhere else they fire in the wrong place, which is
        // exactly how a space appeared "out of nowhere" in the middle of a
        // sentence that had been edited.
        val ours = start == end && expectedCursors.contains(start)
        selStart = start
        selEnd = end
        if (ours) {
            // Retire the predictions this report overtook, so a position the
            // cursor merely PASSED THROUGH a moment ago cannot later be mistaken
            // for our own work when the user taps back into the same word. The
            // matched one stays: editors sometimes report the same edit twice.
            while (expectedCursors.size > 1 && expectedCursors.first() != start) {
                expectedCursors.removeFirst()
            }
        }
        caretByHand = !ours
        if (!ours) {
            // The field changed under us: ↶ would undo the wrong thing. Not
            // within 0.6 s of our own edit - a word re-written in Polish
            // Glagolitic (take back, write again) reports the caret in between,
            // and that dropped the journal after every letter (3.11.15, iOS
            // `fieldChanged` has the same window).
            if (SystemClock.uptimeMillis() - lastOwnChangeAt > 600) dropJournal()
            pendingSpace = false
            swipeJustCommitted = false
            lastSwipeWord = ""
            liftSample = null          // the caret moved: that word is no longer ours to measure
            glagWord = null
            clearUndo()
            expectedCursors.clear()
            expectedCursors.addLast(start)   // resync: judge the next edit from here
            // The undo chip offers to put text back WHERE IT WAS; once the
            // caret has moved it would put it somewhere else, so it goes. The
            // glide's alternatives go too: tapped after the caret had moved,
            // one was inserted at the new place - `E Essensssen` (2026-11-15).
            // The strip now offers words for where the caret is.
            lastSwipeCandidates = emptyList()
            refreshSuggestions()
            // A caret moved by hand lands wherever it lands - including the
            // middle of a word - so the shift the user had set by hand means
            // nothing here and the text decides again.
            shiftByHand = false
        }
        // The editor reports after OUR edits too, and that is the one moment the
        // text is settled enough to ask it about the sentence.
        rearmShift()
    }

    /**
     * Shift armed where a sentence begins (iOS ab921f2): at the start of the
     * field, after a new line, and after `. ! ?` once a space has followed.
     *
     * Android armed shift NOWHERE until 3.5.31 - it only ever came from the key,
     * so every sentence after the first had to be capitalised by hand. Which
     * state is wanted is read from the TEXT, never remembered, because the
     * keyboard is also rebuilt under us (language, script, theme) and any
     * remembered flag would survive that as a lie.
     *
     * Caps Lock is deliberate and never touched. A shift the user set BY HAND
     * is left alone too, until the caret moves or the capital is spent.
     */
    private fun rearmShift() {
        if (capsLocked || shiftByHand) return
        val ic = conn ?: return
        val before = ic.getTextBeforeCursor(32, 0)?.toString().orEmpty()
        // An empty answer is not proof of an empty field: editors report nothing
        // for a moment after an edit, and acting on that armed shift in the
        // middle of a word. Empty counts only with the caret at position 0.
        if (before.isEmpty() && selStart > 0) return
        // A bare new line is NOT a sentence start (iOS 0.5.1):
        // a word per line got a capital on every line, and deleting a mark at
        // the start of a line armed it again each time. A new line after
        // `.` `!` `?` still is, and so is the empty field.
        val lines = before.trimEnd(' ', '\n', '\t')
        val atStart = lines.isEmpty()
        // Smart space glues `.` to the word and owes the space to the next one,
        // so there is no gap yet - and the next glide came out lowercase
        // (`Bis Morgen. guten`, 2026-11-15). The owed space counts as the gap.
        val gap = before.lastOrNull().let { it == ' ' || it == '\n' } ||
            (pendingSpace && lines.length == before.length)
        // An abbreviation of the language (`np.`, `e.g.`) is not the end of a
        // sentence (owner 261221) - unless a new line followed it: a line
        // ended on `itd.` still starts the next one with a capital.
        val newLine = before.trimEnd(' ', '\t').endsWith('\n')
        val abbrev = !newLine && Abbrev.endsWithAbbrev(lines, Lang.current(context))
        val afterStop = (lines.lastOrNull() in listOf('.', '!', '?')) && gap && !abbrev
        // Settings: the capital at the start of a sentence can be turned off.
        val wanted = (atStart || afterStop) && prefOn("auto_cap") && !Field.noCaps &&
            Layout.hasCase(Lang.current(context))
        // Only act on a real transition, or every keystroke rebuilds the view.
        if (wanted != shift) {
            shift = wanted
            refreshShift()
        }
    }

    /**
     * Add what a delete just removed to the undo buffer.
     *
     * Deletes run backwards, so the newest characters go in FRONT of the ones
     * taken before them and the buffer is always the contiguous run this delete
     * gesture has eaten, in reading order. Every single-character delete feeds
     * it too, even though only a WHOLE-WORD delete ([arm]) offers the chip -
     * because holding backspace begins with one plain character and then eats
     * the rest of the word, so a buffer that started only at the word delete
     * would put `napisat` back where `napisati` had been.
     */
    private fun pushUndo(removed: String, arm: Boolean, restoreRank: Boolean = false) {
        if (removed.isEmpty()) return
        undoText = removed + undoText
        if (arm) undoArmed = true
        if (restoreRank) undoRestoreRank = true
        val trimmed = undoText.trim()
        undoWord = trailingWord(trimmed)
        undoMore = trimmed.any { it.isWhitespace() }
        if (undoWord.isEmpty()) undoArmed = false   // a stray mark is not a word
    }

    private fun clearUndo() {
        undoText = ""
        undoWord = ""
        undoArmed = false
        undoMore = false
        undoRestoreRank = false
    }

    /** Is there something to offer as the `↶` chip? */
    private fun canUndo(): Boolean = undoArmed && undoWord.isNotEmpty()

    /** Put back exactly what the last whole-word delete removed. */
    private fun undoLastDelete() {
        val ic = conn ?: return
        if (!canUndo()) return
        val text = undoText
        val word = undoWord
        val restoreRank = undoRestoreRank
        clearUndo()
        feedback()
        ic.commitText(text, 1)
        afterSelfEdit(text.length)
        if (restoreRank) {
            // The delete un-counted the word and demoted it. Taking the delete
            // back has to take that verdict back too, or an undo still teaches
            // the ranking that the word was wrong.
            val latin = Script.toLatin(context, word)
            Usage.record(context, latin)
            Popularity.record(context, latin)
            rejectedStrikes.remove(latin)
        }
        // It is a committed word again, exactly as it was before the delete.
        lastSwipeWord = word
        swipeJustCommitted = true
        swipeCommitAtMs = SystemClock.uptimeMillis()
        // Smart space owes the space forward only if the restored run does not
        // already end in one (classic mode, and held-backspace, take it along).
        pendingSpace = smartSpace && !text.last().isWhitespace() && Layout.spacedWords(Lang.current(context))
        currentWord = ""
        clearSlots()
    }

    private fun hasSelection(): Boolean {
        if (selEnd != selStart) return true
        // Belt and braces: some editors report the span, some answer this, and
        // the ones that do neither are why the first attempt at this failed.
        val ic = conn ?: return false
        return !ic.getSelectedText(0).isNullOrEmpty()
    }

    /** Replace the selection with nothing - the correct way to delete one. */
    private fun deleteSelection() {
        val ic = conn ?: return
        val at = selStart
        ic.commitText("", 1)
        afterSelfEditTo(at)
        swipeJustCommitted = false
        lastSwipeWord = ""
        currentWord = ""
        pendingSpace = false
        clearUndo()
        refreshSuggestions()
    }

    private fun backspace() {
        glagWord = null
        backToWord = false
        feedback()
        val ic = conn ?: return
        // A selection means "delete THIS", and nothing else - not the word
        // before it, and certainly not the glide committed earlier.
        if (hasSelection()) { deleteSelection(); return }
        // A backspace immediately after a glide means "that wasn't the word I
        // wanted" — wipe the WHOLE word in one press so the user can re-swipe,
        // instead of tapping backspace letter by letter.
        //
        // No time limit (nobody can be made to wait):
        // the first press after a glide always takes the word, however long
        // the eye took to read it. Fixing only the ENDING is a hold instead -
        // see backspaceKey: the word comes back one letter short and trims.
        // Any other key or a cursor jump still closes the glide state.
        if (swipeJustCommitted && lastSwipeWord.isNotEmpty()) {
            // Classic mode put a space after the word; wipe that with it.
            val n = lastSwipeWord.length + if (smartSpace) 0 else 1
            // Read it before it is gone: undo restores the exact characters.
            val removed = ic.getTextBeforeCursor(n, 0)?.toString().orEmpty()
            ic.deleteSurroundingText(n, 0)
            afterSelfEdit(-n)
            lastWipeRemoved = removed
            pushUndo(removed, arm = true, restoreRank = true)
            // Deleting it whole is a verdict on the guess, so take back the
            // count the commit just added - otherwise being wrong trains the
            // ranking exactly as hard as being right.
            Usage.unrecord(context, Script.toLatin(context, lastSwipeWord))
            Popularity.unrecord(context, Script.toLatin(context, lastSwipeWord))
            liftSample = null   // a rejected guess measures nothing about the thumb
            val rejected = Script.toLatin(context, lastSwipeWord)
            GestureLog.resolve("deleted", null)
            rejectedStrikes[rejected] = (rejectedStrikes[rejected] ?: 0) + 1
            while (rejectedStrikes.size > REJECT_MEMORY) {
                rejectedStrikes.remove(rejectedStrikes.keys.first())
            }
            swipeJustCommitted = false
            lastSwipeWord = ""
            pendingSpace = false
            // Deleting a wrong glide? Offer the OTHER candidates first - a
            // finger drifts, and the word actually wanted is often fourth or
            // fifth, so the front slots should hold words not yet seen.
            //
            // But the rejected one goes to the BACK rather than away: a
            // backspace is often reflex, pressed before the eye has read what
            // landed, and a guess that was right must stay one tap away.
            lastSwipeCandidates =
                lastSwipeCandidates.filter { it != rejected } + listOf(rejected)
            if (lastSwipeCandidates.isNotEmpty()) {
                showSwipeAlts(lastSwipeCandidates, highlight = -1)
            } else refreshSuggestions()
            return
        }
        // An ordinary one-character delete. It also closes the swipe state: an
        // owed space belongs to the word as it was committed, and once a letter
        // has been taken off the end it would be paid in the wrong place.
        swipeJustCommitted = false
        lastSwipeWord = ""
        pendingSpace = false
        // Feed the undo buffer without arming the chip: a single character is
        // not "I deleted too much", but it IS part of the run a held backspace
        // is about to finish eating.
        val gone = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
        pushUndo(gone, arm = false)
        ic.deleteSurroundingText(1, 0)
        afterSelfEdit(-1)
        backToWord = gone.isNotEmpty() && !gone[0].isLetter() &&
            ic.getTextBeforeCursor(1, 0)?.lastOrNull()?.isLetter() == true
        refreshSuggestions()
    }

    /** Delete the whitespace + the word before the cursor (for backspace-hold). */
    /**
     * Delete one unit backwards: a run of letters, or a run of punctuation -
     * never both at once.
     *
     * Stopping only at whitespace was wrong in exactly the case smart space
     * creates: punctuation glues to the word, so `napisati"` is one
     * whitespace-delimited token and removing the quote took the whole word
     * with it. Letters and marks are separate units, so a stray quote can be
     * taken back without losing the word in front of it.
     */
    private fun deleteWordBackward(): Boolean {
        glagWord = null
        val ic = conn ?: return false
        // Held backspace over a selection was the dangerous one: each repeat
        // deleted another word BEFORE the untouched selection, walking backwards
        // through the text the user meant to keep.
        if (hasSelection()) { deleteSelection(); return false }
        val before = ic.getTextBeforeCursor(400, 0)?.toString().orEmpty()
        if (before.isEmpty()) return false

        // A step stops at the start of a line; the next one takes the line break
        // and a hold that goes on carries on into the line above. This reverses the earlier rule that a
        // held backspace never crossed a line break; the pause at each break is
        // what is left of it - the word pace (200 ms floor) is the guard now.
        val floor = before.lastIndexOf('\n') + 1

        var i = before.length
        while (i > floor && before[i - 1].isWhitespace()) i--
        if (i > floor) {
            // `wordChar`: a Ukrainian `п'ять` goes as one word, not two and a mark.
            val lang = Lang.current(context)
            fun inWord(c: Char) = wordChar(c, lang) || c.isDigit()
            val lettersFirst = inWord(before[i - 1])
            while (i > floor && !before[i - 1].isWhitespace() &&
                   inWord(before[i - 1]) == lettersFirst) i--
        }
        val del = before.length - i
        if (del > 0) {
            ic.deleteSurroundingText(del, 0)
            afterSelfEdit(-del)
            // A whole word going in one press is only safe while it is one
            // press back — offer it as the first chip. pushUndo disarms runs
            // with no letters in them (a stray quote is not a word to restore).
            pushUndo(before.substring(i), arm = true)
            swipeJustCommitted = false
            lastSwipeWord = ""
            pendingSpace = false
            refreshSuggestions()
            return i > 0
        }
        // Cursor sits right after the line break: take the break, then go on above.
        if (floor > 0) {
            clearUndo()
            ic.deleteSurroundingText(1, 0)
            afterSelfEdit(-1)
            refreshSuggestions()
        }
        return floor > 1
    }

    // ---- Prediction bar (M2) --------------------------------------------

    /**
     * The strip scrolls. The decoder returns more candidates than fit on a
     * phone, and the one actually wanted is often not in the first three when
     * the finger drifted - so the extras have to be reachable rather than
     * merely computed.
     *
     * Wrapped in a HorizontalScrollView and, crucially, the scroll view claims
     * the gesture on touch: this view watches the WHOLE keyboard for glides, so
     * dragging across the strip was being read as the start of a swipe. That is
     * the same trap that made holding backspace appear dead.
     */
    private fun buildSuggestionStrip(): android.view.View {
        val strip = LinearLayout(context)
        strip.orientation = HORIZONTAL
        strip.setBackgroundColor(cStrip)
        repeat(SLOTS) { i ->
            val tv = TextView(context)
            tv.gravity = Gravity.CENTER
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            tv.setTextColor(cText)
            // Fixed width, not weight: weights collapse inside a scroll view,
            // and a stable width keeps the chips from jumping as words change.
            // Long words (`søtningsstoff`, `najpopularniejszych`) wrapped onto a
            // second line, cut mid-word (isc 0.1.3). One line, shrinking to fit.
            tv.maxLines = 1
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                tv.setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, TypedValue.COMPLEX_UNIT_SP)
            } else {
                tv.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            }
            val lp = LayoutParams(dp(112), LayoutParams.MATCH_PARENT)
            lp.setMargins(dp(1), dp(1), dp(1), dp(1))
            tv.layoutParams = lp
            tv.isClickable = true
            tv.setOnClickListener { onSlotTap(i) }
            suggestionViews.add(tv)
            strip.addView(tv)
        }
        val scroller = HorizontalScrollView(context)
        stripScroller = scroller
        scroller.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(42))
        scroller.isHorizontalScrollBarEnabled = false
        scroller.setBackgroundColor(cStrip)
        scroller.addView(strip)
        scroller.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                (v.parent as? android.view.ViewGroup)
                    ?.requestDisallowInterceptTouchEvent(true)
            }
            false        // let the scroll view and the chips do their own work
        }
        // Hide the keyboard: a down chevron at the right end of the strip, as
        // on iOS 0.6.34 and on most keyboards. Outside the scroll view, so it
        // never scrolls away.
        val hide = object : android.view.View(context) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cText; style = Paint.Style.STROKE
                strokeWidth = dp(2).toFloat(); strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            override fun onDraw(c: Canvas) {
                val cx = width / 2f; val cy = height / 2f; val r = dp(6).toFloat()
                c.drawLine(cx - r, cy - r / 2, cx, cy + r / 2, p)
                c.drawLine(cx, cy + r / 2, cx + r, cy - r / 2, p)
            }
        }
        hide.layoutParams = LayoutParams(dp(40), LayoutParams.MATCH_PARENT)
        hide.contentDescription = "Hide keyboard"
        hide.isClickable = true
        hide.setOnClickListener { service.requestHideSelf(0) }
        hide.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                (v.parent?.parent as? android.view.ViewGroup)
                    ?.requestDisallowInterceptTouchEvent(true)
            }
            false
        }
        scroller.layoutParams = LayoutParams(0, dp(42), 1f)
        // ↶ ↷ on the left, the titlo button left of the chevron (iOS 151c9e6):
        // `[↶][↷]  slowo | slowo | slowo  [titlo][⌄]`.
        fun barButton(desc: String, draw: (Canvas, Float, Float, Float, Paint) -> Unit, tap: () -> Unit) =
            object : android.view.View(context) {
                private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = cText; style = Paint.Style.STROKE
                    strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                }
                override fun onDraw(c: Canvas) = draw(c, width / 2f, height / 2f, dp(1).toFloat(), p)
            }.apply {
                layoutParams = LayoutParams(dp(40), LayoutParams.MATCH_PARENT)
                contentDescription = desc
                isClickable = true
                setOnClickListener { tap() }
                setOnTouchListener { v, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                        (v.parent?.parent as? android.view.ViewGroup)?.requestDisallowInterceptTouchEvent(true)
                    }
                    false
                }
            }
        val undo = barButton("Undo", { c, cx, cy, u, p -> drawUturn(c, cx, cy, u, p, false) }) { undoStep() }
        val redo = barButton("Redo", { c, cx, cy, u, p -> drawUturn(c, cx, cy, u, p, true) }) { redoStep() }
        val titlo = barButton("Titlo", { c, cx, cy, u, p -> drawTitloIcon(c, cx, cy, u, p) }) { logEvent("titlo"); titloOnWord() }
        undoBtn = undo; redoBtn = redo; titloBtn = titlo
        titlo.visibility = if (Titlo.offered(context)) VISIBLE else GONE
        showUndoButtons()
        val row = LinearLayout(context)
        row.orientation = HORIZONTAL
        row.setBackgroundColor(cStrip)
        row.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(42))
        row.addView(undo)
        row.addView(redo)
        row.addView(scroller)
        row.addView(titlo)
        row.addView(hide)
        return row
    }

    /** ↶ (or ↷ mirrored): a shaft from the arrow head round a half circle,
     *  like the iOS `arrow.uturn.backward`. [u] = 1 dp. */
    private fun drawUturn(c: Canvas, cx: Float, cy: Float, u: Float, p: Paint, mirror: Boolean) {
        p.strokeWidth = 2.2f * u
        c.save()
        if (mirror) c.scale(-1f, 1f, cx, cy)
        val r = 5f * u
        val left = cx - 8f * u
        val top = cy - r
        val path = Path()
        path.moveTo(left, top)
        path.lineTo(cx + 3f * u, top)
        path.arcTo(android.graphics.RectF(cx + 3f * u - r, top, cx + 3f * u + r, top + 2 * r), -90f, 180f)
        path.lineTo(cx - 4f * u, top + 2 * r)
        c.drawPath(path, p)
        val h = 4f * u
        c.drawLine(left, top, left + h, top - h, p)
        c.drawLine(left, top, left + h, top + h, p)
        c.restore()
    }

    /** The titlo button's icon (iOS `titloIcon`, 30 x 26 pt): a letter box,
     *  the titlo stroke over it, the number dots at its sides. */
    private fun drawTitloIcon(c: Canvas, cx: Float, cy: Float, u: Float, p: Paint) {
        val x0 = cx - 15f * u
        val y0 = cy - 13f * u
        fun x(v: Float) = x0 + v * u
        fun y(v: Float) = y0 + v * u
        p.style = Paint.Style.FILL
        for (dx in listOf(1.5f, 26f)) c.drawCircle(x(dx + 1.3f), y(17.3f), 1.3f * u, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.2f * u
        c.drawRoundRect(x(8f), y(11f), x(22f), y(24f), 2.5f * u, 2.5f * u, p)
        p.strokeWidth = 2.4f * u
        val t = Path()
        t.moveTo(x(6f), y(8f)); t.lineTo(x(8f), y(4f)); t.lineTo(x(22f), y(4f)); t.lineTo(x(24f), y(8f))
        c.drawPath(t, p)
    }

    /**
     * Recompute the strip: predictions in the left slots, and — when the typed
     * word is a MISS — an explicit "＋ save" chip on the right that adds it to
     * the user's dictionary (and to the collection queue when that is on).
     * Saving is a deliberate tap, never silent.
     */
    private fun refreshSuggestions() {
        // A password or PIN: the bar stays empty, the word typed is the secret.
        if (Field.secret) { currentWord = ""; clearSlots(); return }
        // An e-mail field: the bar offers the addresses typed before, and
        // what the field holds is kept when it is left (Emails).
        if (Field.kind == Field.Kind.EMAIL) {
            currentWord = ""
            clearSlots()
            val ic = conn
            val before = ic?.getTextBeforeCursor(200, 0)?.toString().orEmpty()
            val after = ic?.getTextAfterCursor(200, 0)?.toString().orEmpty()
            Emails.draft = (before + after).trim()
            val typed = before.takeLastWhile { !it.isWhitespace() && it != ',' && it != ';' }
            Emails.matching(context, typed).take(suggestionViews.size).forEachIndexed { k, a ->
                setSlot(k, a, a, save = false)
                slotIsEmail[k] = true
            }
            return
        }
        // A field that asked for no suggestions (a typing drill): no words and
        // no `＋ save` chip, only the undo of a word that has just vanished.
        if (Field.noSuggest) {
            currentWord = ""; clearSlots()
            if (canUndo()) setUndoSlot(0)
            return
        }
        // Glagolitic only; also after a language or script switch (iOS 3c25a28).
        titloBtn?.visibility = if (Titlo.offered(context)) VISIBLE else GONE
        val before = conn
            ?.getTextBeforeCursor(48, 0)?.toString().orEmpty()
        var word = trailingWord(before)
        if (wordFloor >= 0) {
            if (selEnd < wordFloor) wordFloor = -1
            else if (selEnd - word.length < wordFloor) word = word.takeLast(selEnd - wordFloor)
        }
        currentWord = word
        clearSlots()
        // The undo chip takes the front slot: a word that has just vanished is
        // more urgent than a prediction for a word not yet finished.
        val first = if (canUndo()) { setUndoSlot(0); 1 } else 0
        if (word.isEmpty()) {
            // Right after the space that finished an unknown word, offer it once
            // more - that is when the eye notices nothing was suggested (as on
            // iOS, refreshCompletions). Without this the chip vanished with the space.
            if (before.endsWith(" ")) {
                val finished = trailingWord(before.dropLast(1))
                val ahead = before.dropLast(1 + finished.length)
                saveForm(finished, ahead)?.let {
                    setSlot(first, "＋ ${Script.out(context, it)}", it, save = true)
                }
            }
            logStrip(word)
            return
        }

        // `word` is what is on screen (any script); the dictionary is Latin.
        val lower = Script.toLatin(context, word).lowercase()
        // Offered whenever the word is unknown, not only with collection on: the
        // chip now saves into the user's own dictionary first (UserWords), and
        // collection stays opt-in inside Collector.record.
        val saved = saveForm(word, before.dropLast(word.length))
        val canSave = saved != null

        // As many completions as the strip has chips left, best first: the
        // `＋` chip and the undo chip take theirs, the rest is filled
        // (owner 261221: "propozycji jak najwięcej").
        val room = SLOTS - first - (if (canSave) 1 else 0)
        // Variant B (owner 261221): popular and shorter first, so the strip
        // is easy to scroll; how often the user wrote a word only breaks a tie.
        val preds = Dictionary.suggest(lower, room, habit = false) { w ->
            Usage.count(context, w).coerceAtMost(63)
        }
        // Follow the case of what is ALREADY typed. The dictionary is lowercase,
        // so a word begun with a deliberate capital was offered back in lower
        // case and the capital was lost on the tap - shift is one-shot and long
        // spent by then, which is why reading it here would not help either.
        // What the user typed is the reliable signal, and it survives.
        val capital = word.first().isUpperCase()
        // The `＋ word` chip goes FIRST, where it is seen. It used to sit in the
        // last of six slots, off the right edge of the screen, so it could only be
        // reached by scrolling the strip - which looked like no adding at all.
        val off = if (saved != null) {
            setSlot(first, "＋ ${Script.out(context, saved)}", saved, save = true); first + 1
        } else first
        for (i in preds.indices) {
            val w = if (capital) preds[i].replaceFirstChar { it.uppercaseChar() } else preds[i]
            setSlot(off + i, Script.out(context, w), w, save = false)
        }
        logStrip(word)
    }

    /** Test-round log (GestureLog.event). Never in a password field: there
     *  the word being typed IS the secret. */
    private fun logEvent(kind: String, word: String = "", strip: List<String>? = null) {
        val v = service.currentInputEditorInfo?.inputType ?: 0
        val cls = v and android.text.InputType.TYPE_MASK_CLASS
        val variation = v and android.text.InputType.TYPE_MASK_VARIATION
        val secret = (cls == android.text.InputType.TYPE_CLASS_TEXT && (
            variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (cls == android.text.InputType.TYPE_CLASS_NUMBER &&
                variation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        if (secret) return
        GestureLog.event(kind, Lang.current(context), Script.chosen(context).name.lowercase(), word, strip)
    }

    /** What the bar shows right now for [word] - logged only when it changed,
     *  so a selection refresh does not repeat the same line. */
    private var lastStripLog = ""
    private fun logStrip(word: String) {
        val shown = suggestionViews.map { it.text.toString() }.filter { it.isNotEmpty() }
        val key = word + "\u0000" + shown.joinToString("\u0000")
        if (key == lastStripLog) return
        lastStripLog = key
        logEvent("strip", word, shown)
    }

    /**
     * What `＋` would save for [word], or null if it must not be offered.
     * [ahead] is the text in front of the word.
     *
     * Lowercase-initial words go in as they are. A capital is kept out, because
     * a capital mid-sentence is a NAME and names do not belong in a shared
     * wordlist - with one exception (iOS 0.4.0):
     * at the START of a sentence the capital was put there by shift, not by the
     * writer, so `Neznaneslovo` is the same word as `neznaneslovo` and used to
     * get no chip at all. There it is offered, and saved LOWERCASE.
     * A word with further capitals inside (`SŠA`, `PiS`) stays out either way.
     */
    private fun saveForm(word: String, ahead: String): String? {
        if (word.length < 3 || !Dictionary.isReady()) return null
        val latin = Script.toLatin(context, word)
        val lower = latin.lowercase()
        if (Dictionary.contains(lower)) return null
        if (Lang.current(context) == Lang.DE) {
            // German: a capital marks a NOUN, not a name, so `Madchen` typed in
            // the middle of a line got no chip at all (2026-11-15). Kept as typed.
            val cap = lower.replaceFirstChar { it.uppercaseChar() }
            if (Dictionary.contains(latin) || Dictionary.contains(cap)) return null
            if (latin.drop(1).any { it.isUpperCase() }) return null
            return latin
        }
        // A name the list already has with its capital (Spanish `María`).
        if (Lang.current(context) in Lang.CASED &&
            Dictionary.contains(lower.replaceFirstChar { it.uppercaseChar() })) return null
        val first = latin.first()
        if (!first.isUpperCase()) return lower
        if (latin.drop(1).any { it.isUpperCase() }) return null
        return if (sentenceStart(ahead)) lower else null
    }

    /** True when [before] (the text ahead of a word) ends a sentence: nothing at
     *  all, a new line, or `. ? ! …` and then spaces (iOS `sentenceStart`). */
    private fun sentenceStart(before: String): Boolean {
        val rest = before.trimEnd(' ')
        val last = rest.lastOrNull() ?: return true
        return last == '\n' || last in ".?!…"
    }

    /** The "put it back" chip: `↶ word`, amber, always the leftmost slot. */
    private fun setUndoSlot(i: Int) {
        slotWord[i] = undoWord
        slotIsSave[i] = false
        slotIsSwipeAlt[i] = false
        slotIsUndo[i] = true
        val tv = suggestionViews[i]
        // The ellipsis is not decoration: a held backspace can have eaten more
        // than the word named here, and the chip puts ALL of it back.
        tv.text = if (undoMore) "↶ $undoWord …" else "↶ $undoWord"
        tv.setTextColor(cUndoText)
        tv.setBackgroundColor(cUndoBg)
        fitUndoToStrip()
    }

    private fun setSlot(i: Int, display: String, word: String, save: Boolean) {
        suggestionViews.getOrNull(i)?.typeface = face
        slotWord[i] = word
        slotIsSave[i] = save
        slotIsSwipeAlt[i] = false
        slotIsUndo[i] = false
        slotIsEmail[i] = false
        val tv = suggestionViews[i]
        tv.text = display
        tv.setTextColor(if (save) cSaveText else cText)
        tv.setBackgroundColor(if (save) cSaveBg else Color.TRANSPARENT)
        fitUndoToStrip()
    }

    private fun clearSlots() {
        // New words start at the left edge. The strip kept the scroll of the
        // last pick, so after a word taken from the far end the next words
        // sat off-screen to the LEFT and the strip looked empty (owner 261211).
        stripScroller?.scrollTo(0, 0)
        for (i in suggestionViews.indices) {
            slotWord[i] = null
            slotIsSave[i] = false
            slotIsSwipeAlt[i] = false
            slotIsUndo[i] = false
            slotIsEmail[i] = false
            suggestionViews[i].text = ""
            suggestionViews[i].setBackgroundColor(Color.TRANSPARENT)
        }
        fitUndoToStrip()
    }

    private fun onSlotTap(i: Int) {
        val w = slotWord[i] ?: return
        logEvent("slot", w)
        // A tapped word that stands low in the wordlist ranks higher for a
        // while (iOS `SwipeInput.notePick`, 261203; [Picked]).
        if (!slotIsSave[i] && !slotIsUndo[i] && !slotIsEmail[i])
            Picked.note(context, Lang.current(context), Script.toLatin(context, w))
        // Taking another candidate from the strip is not a lost sample - it is a
        // LABELLED one: the gesture is the same and now the true word is known.
        // Dropping it was the deadlock behind "the swipe does not catch": while
        // the offset is wrong nothing is ever kept, so nothing could ever teach
        // [Lift]. Undo and completion still teach nothing, and `＋`
        // changes no text so it leaves the sample alone.
        if (slotIsSwipeAlt[i]) {
            liftSampleWord = Script.toLatin(context, w).lowercase()
            learnLift()
        } else if (!slotIsSave[i]) liftSample = null
        when {
            slotIsEmail[i] -> applyEmail(w)
            slotIsUndo[i] -> undoLastDelete()
            slotIsSave[i] -> {
                Collector.record(context, w)       // before UserWords: it only queues a MISS
                UserWords.add(context, w)
                suggestionViews[i].text = "✓"          // language-neutral: no PL/MS wording needed
                flickHandler.postDelayed({ refreshSuggestions() }, 700)
            }
            slotIsSwipeAlt[i] -> replaceLastSwipeWord(w)
            else -> applySuggestion(w)
        }
    }

    /** The address being typed (everything back to a space) becomes [address]. */
    private fun applyEmail(address: String) {
        val ic = conn ?: return
        val before = ic.getTextBeforeCursor(200, 0)?.toString().orEmpty()
        val typed = before.takeLastWhile { !it.isWhitespace() && it != ',' && it != ';' }
        ic.beginBatchEdit()
        if (typed.isNotEmpty()) { ic.deleteSurroundingText(typed.length, 0); afterSelfEdit(-typed.length) }
        ic.commitText(address, 1)
        afterSelfEdit(address.length)
        ic.endBatchEdit()
        Emails.draft = address
        clearSlots()
    }

    /** Replace the word under the cursor with the tapped suggestion. */
    private fun applySuggestion(word: String) {
        val ic = conn ?: return
        ic.beginBatchEdit()
        // Replacing a half-typed word leaves whatever preceded it, spacing and
        // all. Inserting a FRESH word does not - and this was the one commit
        // path that forgot it, so a tapped suggestion glued itself to the
        // previous word (`možemožemo`). Smart space owes the space backwards,
        // so it has to be paid here exactly as `commit()` and the glide do.
        val replacing = currentWord.isNotEmpty()
        // With the cursor put back inside a word (`E|ssen`), the letters after
        // it belong to the word being replaced; leaving them glued the choice
        // onto them - `essenssen` (2026-11-15).
        val tail = if (replacing)
            (ic.getTextAfterCursor(48, 0)?.toString().orEmpty()).takeWhile { it.isLetter() }.length
        else 0
        if (replacing) ic.deleteSurroundingText(currentWord.length, tail)
        val lead = if (!replacing && !elidedBefore(ic) && owesSpace(ic)) " " else ""
        glagWord = null
        val shownWord = outWord(word)
        val out = if (smartSpace) "$lead$shownWord" else "$lead$shownWord "
        ic.commitText(out, 1)
        ic.endBatchEdit()
        afterSelfEdit(out.length - if (replacing) currentWord.length else 0)
        markWordEnd()
        clearUndo()
        Usage.record(context, word)
        Popularity.record(context, word)
        currentWord = ""
        // Smart space owes it forward; classic already wrote it.
        pendingSpace = smartSpace && Layout.spacedWords(Lang.current(context))
        clearSlots()
    }

    private fun enter() {
        feedback()
        val ic = conn ?: return
        if (Script.rewritesWord(context)) finishGlagWord(ic) else glagWord = null
        swipeJustCommitted = false
        pendingSpace = false
        lastSwipeWord = ""
        clearUndo()
        // The field's own action (Search, Go, Next, Send, Done) when it asks
        // for one, as every system keyboard does; a field with several lines
        // says NO_ENTER_ACTION and gets its new line (standard, owner 261201).
        val opts = service.currentInputEditorInfo?.imeOptions ?: 0
        val action = opts and android.view.inputmethod.EditorInfo.IME_MASK_ACTION
        val noAction = (opts and android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noAction && action != android.view.inputmethod.EditorInfo.IME_ACTION_NONE &&
            action != android.view.inputmethod.EditorInfo.IME_ACTION_UNSPECIFIED &&
            ic.performEditorAction(action)) return
        // A field with several lines gets its new line as TEXT, through the
        // journal, so ↶ takes it back like any other thing typed (owner
        // 261221: on a new line ↶ was grey - the key event went past the
        // journal and its caret report, read as someone else's edit, dropped
        // the whole journal). AOSP LatinIME writes the new line the same way.
        val type = service.currentInputEditorInfo?.inputType ?: 0
        if (type and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) {
            ic.commitText("\n", 1)
            afterSelfEdit(1)
            refreshSuggestions()
            return
        }
        // A one-line field: what Enter does is the editor's business (sending,
        // submitting), so the key goes as a key and the next report resyncs.
        expectedCursors.clear()
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
    }

    // ---- Swipe / glide (M4) ---------------------------------------------

    /** Which letter key, if any, is under a point in KeyboardView coordinates. */
    private fun keyAt(x: Float, y: Float): Char? {
        for ((ch, v) in letterKeyViews) {
            val row = v.parent as? android.view.View ?: continue
            val left = row.left + v.left
            val top = row.top + v.top
            if (x >= left && x < left + v.width && y >= top && y < top + v.height) return ch
        }
        return null
    }

    /**
     * Trigger the glide on DISTANCE, not on "entered another key". The old
     * key-crossing test lost short/fast swipes whose sampled points landed in a
     * key margin or the same key; a plain move past the touch-slop is far more
     * reliable. We only yield to a short UPWARD move on an accent key, so the
     * flick (up = diacritic) still works — everything else beyond slop is a glide.
     */
    /** Why the current touch was refused as a glide at its start, or null. */
    private var refused: String? = null
    private val refusedPts = ArrayList<Float>()
    private var refusedT0 = 0L

    /** A touch refused as a glide that then travelled like one: logged with the
     *  reason, so "the first glide is not caught" can be read (2026-11-15:
     *  `denj` left no trace at all). */
    private fun logRefused() {
        val why = refused
        refused = null
        // From MIN_GLIDE_KEYS, the length at which a glide counts at all
        // (was 1.5 keys): 2026-11-18 a first `tutaj` was not caught and left
        // no line, so every exit that drops a travelling touch is logged.
        if (why != null && refusedPts.size >= 9 &&
            trailLength(ArrayList(refusedPts)) > keyWidth(computeCenters()) * MIN_GLIDE_KEYS) {
            GestureLog.committed(ArrayList(refusedPts), computeCenters(), emptyList(), "", -1,
                Lang.current(context), Script.mode(context).name.lowercase())
            GestureLog.resolve("refused_$why", null)
        }
        refusedPts.clear()
    }

    /** A glide that had started (start key set, trail drawn) and is given up
     *  mid-way: keep its trail as a refused touch, so the lift logs it as
     *  `refused_<why>` when it travelled like a glide. */
    private fun dropGlide(why: String) {
        if (swipeStartKey != null && refused == null) {
            refused = why
            refusedT0 = swipeT0
            refusedPts.clear(); refusedPts.addAll(trailPts)
        }
        swipeStartKey = null
    }

    /** A hold strip opened under a finger that then travelled like a glide
     *  (rested on `m` past the hold time, then went on to `o` `ż` `n` `a`):
     *  the strip cut the keyboard off the move with
     *  requestDisallowInterceptTouchEvent, so the glide never reached the
     *  decoder and left no line (261129). Logged as `dropped_hold` with the
     *  finger's whole path and whatever the strip committed. Sliding ALONG the
     *  strip to pick a letter stays unlogged: it is sideways and stays near
     *  the key's row. */
    private fun logHoldTravel(pts: ArrayList<Float>, chosen: String?) {
        if (pts.size < 9) return
        val centers = computeCenters()
        val kw = keyWidth(centers)
        var maxDy = 0f
        var i = 0
        while (i + 1 < pts.size) { maxDy = maxOf(maxDy, abs(pts[i + 1] - pts[1])); i += 3 }
        // Or sideways over more than two keys (261211): `skal` runs along one
        // row, so a hold on `s` followed by s-k-a-l never left the row and
        // fell under the vertical test - a gesture that typed nothing and left
        // no line. A pick along the strip may land here too; `chosen` tells.
        val len = trailLength(pts)
        if (len > kw * MIN_GLIDE_KEYS && (maxDy > kw * 0.6f || len > kw * 2f)) {
            GestureLog.committed(pts, centers, emptyList(), chosen ?: "", -1,
                Lang.current(context), Script.mode(context).name.lowercase())
            GestureLog.resolve("dropped_hold", chosen)
        }
    }

    private fun refuse(why: String, e: MotionEvent) {
        refused = why
        refusedT0 = e.eventTime
        refusedPts.clear()
        refusedPts.add(e.x); refusedPts.add(e.y); refusedPts.add(0f)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        // No glide in a password or PIN: it writes dictionary words (Field).
        if (Field.secret) return false
        // No glide on a page without letters - and the emoji panel SCROLLS, so
        // the parent must keep its hands off the drag entirely.
        if (symbols || emoji) return false
        if (popupItems != null) {
            // A hold strip is up: the touch belongs to it, never a glide. Logged,
            // because this path dropped gestures without a trace: a thumb that
            // rested on the first key past the hold time opened its strip, and
            // the glide that followed did nothing ("the first glide is not
            // caught, the second is", 2026-11-16 - no `missed` in the log).
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { swipeStartKey = null; refuse("popup", e) }
                MotionEvent.ACTION_MOVE -> if (refused == null && swipeStartKey != null) {
                    swipeStartKey = null; refuse("hold", e)
                    // Keep the trail drawn before the strip opened (same x, y, t triples).
                    refusedT0 = swipeT0
                    refusedPts.clear(); refusedPts.addAll(trailPts)
                } else if (refused != null) {
                    refusedPts.add(e.x); refusedPts.add(e.y); refusedPts.add((e.eventTime - refusedT0).toFloat())
                }
                MotionEvent.ACTION_UP -> logRefused()
            }
            return false
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // A glide may not START on the bottom row (iOS swipeCanStart): a
                // thumb sliding on space or on the held `.` was read as a word.
                refused = null
                refusedPts.clear()
                if (e.y > lettersBottom() + dp(2)) { swipeStartKey = null; refuse("bottom", e); return false }
                // Nor from ABOVE the letters: dragging the suggestion strip to reach
                // a chip was read as a glide - words flickered in the strip and `ore`
                // was committed while scrolling to `＋ farmacevt`.
                // The strip's own scroll listener cannot prevent this: the chips
                // consume the touch, so the listener never sees ACTION_DOWN.
                if (e.y < lettersTop() - dp(2)) { swipeStartKey = null; refuse("above", e); return false }
                // Mid-word hand typing: a touch landing right after a typed letter is
                // the next tap, even if the finger rolls. What is typed by hand stays
                // as typed - nothing gets decoded over it.
                if (SystemClock.uptimeMillis() - lastLetterTapMs < TAP_RUN_MS) {
                    swipeStartKey = null; refuse("tap_run", e); return false
                }
                swipePointerId = e.getPointerId(0)
                // Fall back to the NEAREST key when the press lands in a margin or
                // just off a key (common on edge keys like `a`); without this the
                // whole glide was dead because the start key was null.
                swipeShift = shift
                swipeCaps = capsLocked
                swipeStartKey = keyAt(e.x, e.y) ?: nearestCenterKey(e.x, e.y, computeCenters())
                swipeDownX = e.x
                swipeDownY = e.y
                swiping = false
                swipePath.setLength(0)
                trailPts.clear()
                swipeT0 = e.eventTime
                addTrailPoint(e.x, e.y, 0f)
            }
            // A second finger before any glide began = two-thumb typing, never a
            // glide: give this whole touch sequence to the keys.
            // 261129: these three exits dropped a travelling touch WITHOUT a line
            // (owner: `można` in only on the 4th try, three tries left nothing).
            MotionEvent.ACTION_POINTER_DOWN -> { dropGlide("finger2"); return false }
            MotionEvent.ACTION_UP -> logRefused()
            MotionEvent.ACTION_MOVE -> {
                if (refused != null) {
                    refusedPts.add(e.x); refusedPts.add(e.y); refusedPts.add((e.eventTime - refusedT0).toFloat())
                }
                val start = swipeStartKey ?: return false
                if (e.pointerCount > 1) { dropGlide("finger2"); return false }
                val pi = e.findPointerIndex(swipePointerId)
                if (pi < 0) { dropGlide("pointer_lost"); return false }
                val x = e.getX(pi)
                val y = e.getY(pi)
                addTrailPoint(x, y, (e.eventTime - swipeT0).toFloat())
                val dx = x - swipeDownX
                val dy = y - swipeDownY
                val dist = sqrt(dx * dx + dy * dy)
                val kNow = keyAt(x, y)
                val crossed = kNow != null && kNow != start
                // Eager: fire on enough movement OR the moment another key is
                // entered — whichever comes first.
                if (dist < touchSlop && !crossed) return false
                val hasAccent = Layout.longPress(start, false, Lang.current(context)) != null
                val isUpFlick = hasAccent && dy < 0 && abs(dy) >= abs(dx) && dist < dp(48)
                if (isUpFlick) return false                   // let the child's flick handler take it
                swiping = true
                hideKeyPreview()
                swipePath.setLength(0)
                swipePath.append(start)
                if (crossed) swipePath.append(kNow!!)
                invalidate()
                return true
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!swiping) return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                // Only the glide's own finger draws; another one touching down
                // mid-glide must not teleport the trail.
                val pi = e.findPointerIndex(swipePointerId)
                if (pi < 0) return true
                // Up on the suggestion strip: the chip under the thumb is
                // chosen, the trail and the preview stand still meanwhile.
                val chip = chipAt(e.getX(pi), e.getY(pi))
                if (chip != stripPick) { stripPick = chip; showPreview(previewWords) }
                if (chip >= 0) return true
                addTrailPoint(e.getX(pi), e.getY(pi), (e.eventTime - swipeT0).toFloat())
                val k = keyAt(e.getX(pi), e.getY(pi))
                if (k != null && (swipePath.isEmpty() || swipePath.last() != k)) {
                    swipePath.append(k)
                }
                invalidate()
                // Live preview: show the word forming so far, throttled so the
                // per-move decode never janks the glide.
                val now = SystemClock.uptimeMillis()
                if (now - lastPreviewMs > 80 && trailPts.size >= 12) {
                    lastPreviewMs = now
                    previewSwipe(ArrayList(trailPts))
                }
            }
            MotionEvent.ACTION_UP -> {
                val pts = ArrayList(trailPts)          // snapshot BEFORE clearing
                val start = swipeStartKey
                swiping = false
                swipeStartKey = null
                trailPts.clear()
                invalidate()
                val picked = stripPick.takeIf { it >= 0 }?.let { previewWords.getOrNull(it) }
                stripPick = -1
                if (picked != null && pts.size >= 9) {
                    // Lifted on a chip: that word, first, the rest of the
                    // preview after it - through the normal commit, so the
                    // log, the owed space and the strip behave as for a glide.
                    decodeHandler.removeCallbacksAndMessages(null)
                    val words = listOf(picked) + previewWords.filter { it != picked }
                    commitSwipeResult(words, pts, computeCenters(), 0, emptyList())
                    logEvent("strip_glide", picked)
                    return true
                }
                // The glide fires the moment the finger enters a neighbouring key,
                // so a tap that rolls a few pixels over a key edge became a "glide"
                // and the decoder committed a whole unrelated word (`opreděl`,
                // `prošlo`, ` ili `) in place of one letter. A real glide travels;
                // a tap does not. Below a fraction of a key width it was a tap:
                // type the key it started on, exactly as the child would have.
                if (start != null && trailLength(pts) < keyWidth(computeCenters()) * MIN_GLIDE_KEYS) {
                    val up = swipeShift || swipeCaps
                    // EXACTLY what the key itself writes, which is not the same
                    // as its Latin character: outside Latin the label and the
                    // committed text go through `Layout.keyText` (the digraph
                    // keys `q` `w` `x` carry `lj` `nj` `dž`) and `Script.out`.
                    // Committing `start` raw typed a LATIN letter whenever a tap
                    // drifted enough to reach this branch - on the Serbian
                    // Cyrillic keyboard the `џ` key put an `x` in the text,
                    // and the same hole swallowed every
                    // other letter of both non-Latin scripts.
                    val base = Layout.keyText(start, Script.mode(context), Lang.current(context))
                    val cased = if (up) base.replaceFirstChar { it.uppercaseChar() } else base
                    if (pts.size >= 9) {
                        // A touch that moved, typed as one letter: logged, so a
                        // glide cut short this way shows up as `tap_short`.
                        GestureLog.committed(pts, computeCenters(), emptyList(), cased, -1,
                            Lang.current(context), Script.mode(context).name.lowercase())
                        GestureLog.resolve("tap_short", null)
                    } else if (pts.size >= TAP_MOVED_SAMPLES * 3) {
                        // A shorter drift (two samples; `tap_short` starts at
                        // three - trailPts is flat x, y, t) was typed as a letter
                        // and left no trace, so a failed `za` glide that
                        // typed only `z` could be neither confirmed nor ruled
                        // out (owner 261221). Logged as `tap_moved`: its path,
                        // keys on the way, and the letter it typed.
                        GestureLog.committed(pts, computeCenters(), emptyList(), cased, -1,
                            Lang.current(context), Script.mode(context).name.lowercase())
                        GestureLog.resolve("tap_moved", null)
                    }
                    commit(Script.out(context, cased), cased)
                } else if (pts.size >= 9) {
                    decodeSwipe(pts)                         // >= 3 points = a real glide
                } else {
                    // It travelled far enough to be a glide but left too few samples
                    // to decode: still a gesture that produced nothing.
                    GestureLog.committed(pts, computeCenters(), emptyList(), "", -1,
                        Lang.current(context), Script.mode(context).name.lowercase())
                    GestureLog.resolve("missed_short", null)
                    glideMissed()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                // The system took the touch away mid-glide: nothing is typed,
                // and until 2026-11-18 nothing was logged either.
                val pts = ArrayList(trailPts)
                if (pts.size >= 9) {
                    GestureLog.committed(pts, computeCenters(), emptyList(), "", -1,
                        Lang.current(context), Script.mode(context).name.lowercase())
                    GestureLog.resolve("cancelled", null)
                }
                swiping = false
                swipeStartKey = null
                trailPts.clear()
                invalidate()
            }
        }
        return true
    }

    /** Upper edge of the letter rows, in KeyboardView coordinates. */
    private fun lettersTop(): Float {
        var t = Float.MAX_VALUE
        for ((_, v) in letterKeyViews) {
            val row = v.parent as? android.view.View ?: continue
            t = minOf(t, (row.top + v.top).toFloat())
        }
        return if (t == Float.MAX_VALUE) 0f else t
    }

    /** Lower edge of the letter rows, in KeyboardView coordinates. */
    private fun lettersBottom(): Float {
        var b = 0f
        for ((_, v) in letterKeyViews) {
            val row = v.parent as? android.view.View ?: continue
            b = maxOf(b, (row.top + v.top + v.height).toFloat())
        }
        return if (b == 0f) Float.MAX_VALUE else b
    }

    /** Key centres in KeyboardView coordinates. Built on the UI thread, then
     *  handed to the (possibly background) decode so no View is touched off-UI. */
    private fun computeCenters(): HashMap<Char, FloatArray> {
        val centers = HashMap<Char, FloatArray>(letterKeyViews.size)
        for ((ch, v) in letterKeyViews) {
            val row = v.parent as? android.view.View ?: continue
            // Interslavic Glagolitic 261124 (iOS `Layout.swipeIndex(button:)`):
            // the letter v lies on button w, the ja route (key x inside) on
            // button q, and buttons x (dzelo) and v (yer) are crossed as nothing.
            val key = if (!isvGlag) ch else when (ch) {
                'q' -> 'x'
                'w' -> 'v'
                'x', 'v' -> null
                else -> ch
            } ?: continue
            centers[key] = floatArrayOf(
                row.left + v.left + v.width / 2f,
                row.top + v.top + v.height / 2f,
            )
        }
        // lj and nj sit under holds l and n, so their glide routes cross those keys.
        if (isvGlag) {
            centers['l']?.let { centers['q'] = it }
            centers['n']?.let { centers['w'] = it }
        }
        return centers
    }

    /**
     * The route-shape decode, returning the top candidates WITHOUT committing —
     * shared by the live preview (during the glide) and the final commit (on
     * lift). Resample the finger trajectory and compare it, point-for-point, to
     * each candidate word's ideal route; first key + length cap come from the
     * whole trail so fast swipes are not truncated.
     */
    private fun decodeCandidates(rawPts: List<Float>, centers: Map<Char, FloatArray>): List<String> =
        decodeScored(rawPts, centers).map { it.first }

    /** The candidates with their scores (px of path deviation + frequency,
     *  higher is better), best first. */
    private fun decodeScored(rawPts: List<Float>, centers: Map<Char, FloatArray>): List<Pair<String, Double>> {
        // TOUCH LIFT: push the whole trail back DOWN before anything reads it, so
        // the anchor keys and the shape are judged where the thumb AIMED, not
        // where the glass reported it ([Lift]; iOS SwipeDecoder has done this
        // since 0.1.4). Without it a thumb landing a third of a key high takes
        // the word's real first and last letters out of `starts`/`ends`, the
        // word is never looked at, and the glide commits nothing at all.
        val lift = keyWidth(centers) * touchLift
        val pointList = ArrayList<FloatArray>(rawPts.size / 3)
        var i = 0
        while (i + 2 < rawPts.size) {
            pointList.add(floatArrayOf(rawPts[i], rawPts[i + 1] + lift, rawPts[i + 2])); i += 3
        }
        // Shape is compared on ARC LENGTH - even spacing in distance, so the
        // comparison says only "did the finger go this way".
        //
        // Dwell used to be smuggled into that comparison by resampling the trail
        // on INDEX (time) instead, so a letter the finger lingered on
        // contributed more points. It cost more than it bought: the trail's dwell
        // is wildly uneven while the ideal route's was uniform by construction,
        // so the two curves drifted out of step and the shape distance became
        // noise. Dwell is now read explicitly, once, as velocity minima.
        val rpTrail = resamplePath(pointList, SWIPE_RESAMPLE) ?: return emptyList()
        val rpCoarse = resamplePath(pointList, COARSE_RESAMPLE) ?: return emptyList()
        val pivots = velocityPivots(pointList)
        val cap = keyWidth(centers) * PIVOT_CAP

        // Cheap: shape only, eight points, no pivots. Decides who gets looked at.
        // CoarseShape (261206) = -shapeDist(trail, resamplePath(idealRoute(..)))
        // bit for bit, without allocating per candidate.
        val coarseShape = CoarseShape(centers, rpCoarse)
        val coarse: (String) -> Double = { folded -> coarseShape.score(folded) }
        // Full resolution plus the velocity-minima term, on the shortlist only.
        val fineShape = CoarseShape(centers, rpTrail)
        val fine: (String) -> Double = fold@{ folded ->
            val shape = fineShape.score(folded)
            if (shape == Double.NEGATIVE_INFINITY) return@fold shape
            shape - pivotPenalty(pivots, folded, centers, cap)
        }

        val ks = keyPathFromTrail(pointList, centers)
        val spd = speedCurve(pointList)
        val starts = nearestKeys(anchorPoint(pointList, false, spd), centers, ANCHOR_KEYS)
            .ifEmpty { listOfNotNull(ks.firstOrNull() ?: swipeStartKey) }
            .toSet()
        if (starts.isEmpty()) return emptyList()
        // More candidates than the strip can show: the extras are the pool a
        // rejected guess falls back on, so a second try offers NEW words rather
        // than the same three with the wrong one still on top.
        // Anchor the LAST letter as well. Three start keys tripled the number of
        // words reaching the expensive shape comparison, which is what made
        // recognition drag; requiring the final letter to sit near where the
        // finger stopped throws out the overwhelming majority for the price of
        // one character lookup.
        // The end anchor reads the SLOWEST sample near the end (3.6.1), which is
        // the right call when the thumb settles on the last letter - but when it
        // slowed on the TURN before it, the real lift point drops out of the set
        // and the word that ends there cannot even enter the race. That is how a
        // glide for `myslim` came back `myslimo` with `myslim` nowhere in the
        // strip. So the key under the actual last point is
        // always in the set as well; it costs one lookup and one more candidate
        // bucket.
        val ends = (nearestKeys(anchorPoint(pointList, true, spd), centers, ANCHOR_KEYS) +
            nearestKeys(pointList.last(), centers, 1)).toSet()
        // One key further out than [ends], for the soft end gate (see Dictionary.decodeSwipeGeo).
        val softEnds = nearestKeys(pointList.last(), centers, 6, END_SOFT_REACH).toSet() - ends
        // Polish Glagolitic (iOS 0.6.28/0.6.29): v carried Ⰲ in layouts
        // v02-v03, and v keeps catching w now that w is back on w - so a `w` of the word may run over the w key OR the v key.
        // The second route is built only when the finger came near v (0.6 of a
        // key width), and a glide starting or ending on v also looks at words
        // filed under w.
        val vc = centers['v']
        val vReach = keyWidth(centers) * 0.6f
        val wOverV = polishGlag && vc != null && pointList.any {
            val dx = it[0] - vc[0]; val dy = it[1] - vc[1]; dx * dx + dy * dy < vReach * vReach
        }
        val starts2 = if (wOverV && 'v' in starts) starts + 'w' else starts
        val ends2 = if (wOverV && 'v' in ends) ends + 'w' else ends
        val scores = ArrayList<Double>()
        val words = Dictionary.decodeSwipeGeo(
            starts2, ends2, ks.size + 2, SWIPE_CANDIDATES, coarse, fine,
            // Usage on a LOG scale (261129). Linear, 8 px per use with no cap,
            // `to` used 138 times carried +1104 px against `tylko`'s +256, and
            // the shape - ~100 px in favour of `tylko` on every one of eleven
            // real glides - could never win; `dziękuję` (16) beat `świetnie`
            // (4) the same way. ln(1 + n) * 20: 99 px against 70 for those two,
            // while a word used 9 times still leads an unused one by 46 px
            // (`sprawy` over `sprawę`; 8 * ln left it 18 and it lost).
            { w -> ln(1.0 + Usage.count(context, w)) * USAGE_W_SWIPE - (rejectedStrikes[w] ?: 0) * REJECT_W },
            softEnds - ends2, END_SOFT, wOverV, scores,
        )
        return words.mapIndexed { i, w -> w to (scores.getOrNull(i) ?: Double.NEGATIVE_INFINITY) }
    }

    /**
     * Live preview during the glide, OFF the UI thread. Decoding the whole
     * first-letter bucket every 80 ms was blocking the main thread and made long
     * words stutter; now the heavy decode runs on [decodeThread] and only the
     * strip update is posted back to the UI. Stale requests are dropped so only
     * the newest trail is ever decoded. View geometry is read here (UI thread)
     * and snapshotted, so the background decode touches no View.
     */
    private fun previewSwipe(rawPts: List<Float>) {
        val centers = computeCenters()
        decodeHandler.removeCallbacksAndMessages(null)   // drop stale previews
        decodeHandler.post {
            val words = decodeCandidates(rawPts, centers)
            post { if (swiping && stripPick < 0) showPreview(words) }   // ignore if ended or on a chip
        }
    }

    /** The suggestion chip at ([x], [y]) in this view's coordinates, if it
     *  shows a word; -1 otherwise. */
    private fun chipAt(x: Float, y: Float): Int {
        val r = android.graphics.Rect()
        for ((i, v) in suggestionViews.withIndex()) {
            if (v.text.isNullOrEmpty() || v.width == 0) continue
            v.getDrawingRect(r)
            try { offsetDescendantRectToMyCoords(v, r) } catch (_: IllegalArgumentException) { continue }
            if (x >= r.left && x <= r.right && y >= r.top - dp(6) && y <= r.bottom) return i
        }
        return -1
    }

    private fun showPreview(words: List<String>) {
        previewWords = words
        // A glide's live words from the left edge too (see [clearSlots]); not
        // while the finger is on a chip, which would slide it away.
        if (stripPick < 0) stripScroller?.let { if (it.scrollX != 0) it.scrollTo(0, 0) }
        for (i in suggestionViews.indices) {
            // Cased the way it will actually be inserted. Showing the decoder's
            // raw lowercase here is a lie about the outcome, and it is the half
            // of the bug the user sees first - the strip contradicts the shift
            // they just pressed, mid-gesture, before anything is committed.
            val w = words.getOrNull(i)?.let { caseSwipe(it, swipeShift, swipeCaps) }
            suggestionViews[i].text = w?.let { Script.out(context, it) }.orEmpty()
            suggestionViews[i].setTextColor(cText)
            val on = if (stripPick >= 0) i == stripPick else i == 0
            suggestionViews[i].setBackgroundColor(
                if (on && w != null) cChipOn else Color.TRANSPARENT
            )
        }
        fitUndoToStrip()
    }

    private fun decodeSwipe(rawPts: List<Float>) {
        decodeSeq++
        // Watchdog: a glide that went to the decoder and never came back to
        // the text was the one exit with no line at all (261206: two `opcji`
        // glides reached this process, per InputDispatcher, and left nothing).
        val id = ++decodeIds
        decodeOutstanding = id
        val pts0 = ArrayList(rawPts)
        val c0 = computeCenters()
        mainHandler.postDelayed({
            if (decodeOutstanding == id) {
                decodeOutstanding = 0
                GestureLog.committed(pts0, c0, emptyList(), "", -1,
                    Lang.current(context), Script.mode(context).name.lowercase())
                GestureLog.resolve("decode_lost" + (if (isAttachedToWindow) "" else "_detached"), null)
            }
        }, 12_000)   // past the longest wait for a list still loading (awaitReady 10 s)
        // Decode OFF the UI thread so lifting the finger never freezes the
        // keyboard (the dwell decode is heavier); the commit is posted back.
        val centers = computeCenters()
        decodeHandler.removeCallbacksAndMessages(null)   // drop any pending preview
        val liftedAt = SystemClock.uptimeMillis()
        val lang = Lang.current(context)
        decodeHandler.post {
            // Two numbers, as on iOS (`SwipeInput.swift`): `queueMs` is the wait
            // from the finger leaving the glass until the decoder thread is free
            // (a preview decode may still be running), `decodeMs` the decode
            // alone. Together they are what the user waits through; apart they
            // say which of the two to fix.
            // The list may still be loading (process just started, language
            // just switched): wait for it rather than decode against nothing.
            // The wait counts as queue time.
            if (!Dictionary.isReady()) Dictionary.awaitReady(10_000)
            val startedAt = SystemClock.uptimeMillis()
            val queueMs = (startedAt - liftedAt).toInt()
            val scored = decodeScored(rawPts, centers)
            val words = scored.map { it.first }
            val decodeMs = (SystemClock.uptimeMillis() - startedAt).toInt()
            // Bench builds only (release code, debug key, own id): the timing
            // goes to logcat, since a non-debuggable build cannot be read with
            // run-as. Never in a release.
            if (BuildConfig.BENCH) android.util.Log.i("isv-bench",
                "lang=$lang pts=${rawPts.size / 3} queue_ms=$queueMs decode_ms=$decodeMs top=${words.firstOrNull() ?: ""}")
            mainHandler.post {
                decodeOutstanding = 0
                commitSwipeResult(words, rawPts, centers, decodeMs, scored.map { it.second }, queueMs)
            }
        }
    }

    /** The one place that decides how a glided word is cased. Every surface the
     *  user sees - the strip during the gesture, the committed word, the list of
     *  alternatives, the replacement - has to answer this identically, or the
     *  keyboard contradicts itself in front of the user. */
    /** A text of the ⚙ panel in the KEYBOARD's language:
     *  German on the German keyboard, Interslavic on the
     *  Interslavic and Proto-Slavic ones, English where a language has none. */
    private fun pt(key: String): String {
        val row = PanelTexts.TEXT[key] ?: return key
        val code = when (val l = Lang.current(context)) {
            Lang.ISV, Lang.SLA -> "isv"
            Lang.ISC -> "nb"
            Lang.SR -> if (Script.mode(context) == Script.Mode.CYRILLIC) "sr-Cyrl" else "sr"
            else -> l
        }
        return row[code] ?: row["en"] ?: key
    }

    private fun prefOn(key: String): Boolean =
        context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE).getBoolean(key, true)

    /** German: the same word with the other first-letter case, when the list
     *  has it (`essen` <-> `Essen`), else null. */
    private fun caseTwin(word: String): String? {
        if (word.isEmpty()) return null
        val c = word[0]
        val t = (if (c.isUpperCase()) c.lowercaseChar() else c.uppercaseChar()) + word.substring(1)
        return if (t != word && Dictionary.contains(t)) t else null
    }

    /**
     * German: `wir leben` but `das Leben` - one glide, two words. The list
     * alone always picked the more frequent one (2026-11-15: `Wir Leben gut`,
     * `Ich will Essen`), so the word in front decides when it is telling:
     * an article or a preposition with one puts the noun first, a pronoun or
     * a modal verb the lowercase word. Anything else leaves the order alone.
     */
    private fun germanCaseByContext(words: List<String>, ic: InputConnection): List<String> {
        if (words.isEmpty() || Lang.current(context) != Lang.DE) return words
        if (!prefOn("de_nouns"))
            return words.map { it.replaceFirstChar { c -> c.lowercaseChar() } }.distinct()
        val twin = caseTwin(words[0]) ?: return words
        val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
        val prev = Regex("([\\p{L}]+)\\s*$").find(before)?.groupValues?.get(1)?.lowercase()
            ?: return words
        val wantCap = when (prev) {
            in DE_BEFORE_NOUN -> true
            in DE_BEFORE_LOWER -> false
            else -> return words
        }
        val pick = if (words[0][0].isUpperCase() == wantCap) words[0] else twin
        return listOf(pick) + words.filter { it != pick }
    }

    private fun caseSwipe(word: String, cap: Boolean, lock: Boolean): String = when {
        lock -> word.uppercase()
        cap -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    /**
     * A glide that produced NOTHING still ends the glide before it.
     *
     * The empty-decode branch used to return early, which left every piece of
     * glide state armed from the word committed EARLIER: the next backspace
     * wiped that word whole, the strip's `↶` chip and the old alternatives
     * still offered a word the user had already moved past, and a letter typed
     * inside the window could extend it. From the user's side the keyboard
     * pushed back a word from before the gesture after a glide that found
     * nothing. Nothing is deleted here - the previous word stays exactly as
     * it was typed; it simply stops being "the word just glided".
     *
     * The owed space is NOT cleared: it belongs to the word that is standing in
     * the text, and the next thing typed still has to be separated from it.
     */
    private fun glideMissed() {
        // That earlier glide survived into a whole new gesture, so the user
        // kept it: it is a real measurement of this thumb, and the log entry
        // waiting on it is a `kept` one.
        if (swipeJustCommitted) learnLift()
        GestureLog.resolve("kept", null)
        swipeJustCommitted = false
        lastSwipeWord = ""
        lastSwipeCandidates = emptyList()
        liftSample = null
        currentWord = ""
        clearUndo()
        // Deliberately NOT refreshSuggestions(): the cursor sits after the
        // previous word, so predictions here would be continuations of a word
        // the user is not typing - and tapping one would replace it. An empty
        // strip is the honest answer to "nothing was decoded".
        clearSlots()
    }

    /**
     * What the strip shows after a glide (iOS 0.6.11 `SwipeInput.strip`:
     * `ide` -> `otče`, `osě` were shapes the finger never drew):
     * the winner; the decoder's runner-up, always, then its other alternatives
     * within [STRIP_MARGIN] key widths of the winner (261206: only two chips fit
     * on a phone, and the forms of the winner filled them - after `klocki` the
     * strip offered five forms of `klocki` and not the decoder's own second
     * choice `opcji`); the shorter form that begins the winner (Android,
     * `myslim` behind `myslimo`) and the ending row; longer forms of the winner, most frequent first (`ide` ->
     * `idemo`, `idete`); then farther shapes only if they are COMMON words.
     *
     * The margin is measured, not copied: the Android score is px of path
     * deviation plus frequency, and the harness (`tools/swipe_eval.py` scoring,
     * Android 3.9.13 settings, 300 most frequent forms x 2 seeds, key 108 px)
     * gives at 0.25 key widths: the right word, when it came 2nd/3rd, still
     * shown isv 100 %, pl 98.2 %, en 96.4 %, and 53-67 % of the other
     * alternatives gone - the same as the iOS figure. At 0.5 the right word
     * stays 100 % everywhere but only 15-27 % of the noise goes.
     */
    private fun swipeStrip(words: List<String>, scoreOf: Map<String, Double>, keyW: Float): List<String> {
        if (words.isEmpty()) return emptyList()
        // Without scores (or key geometry) nothing is filtered: the old strip.
        if (scoreOf.isEmpty() || keyW <= 0f) {
            val alts = words.toMutableList()
            Dictionary.bestPrefix(words[0])?.let { short ->
                if (short !in alts) alts.add(minOf(2, alts.size), short)
            }
            return alts
        }
        val best = words[0]
        val top = scoreOf[best] ?: return words
        val margin = keyW * STRIP_MARGIN
        val out = mutableListOf(best)
        // German writes `essen` and `Essen` as two words with one glide, so a
        // case-only twin is not a duplicate there (2026-11-15: after a glide
        // for `essen` the strip showed `Essen | Eden | Essens`, no verb).
        val german = Lang.current(context) == Lang.DE
        fun add(w: String) {
            if (out.size < SWIPE_CANDIDATES && out.none {
                    if (german) it == w else it.equals(w, ignoreCase = true) }) out.add(w)
        }
        if (german) caseTwin(best)?.let { add(it) }
        words.getOrNull(1)?.let { add(it) }
        for (w in words.drop(2)) if (top - (scoreOf[w] ?: Double.NEGATIVE_INFINITY) <= margin) add(w)
        Dictionary.bestPrefix(best)?.let { add(it) }
        // An inflected language: the glide cannot tell the ENDING apart
        // (`dobru` / `dobry` / `dobro`, 2026-11-15 - `dobry` was 4th of the
        // decoder's words and the margin hid it). The forms that differ from
        // the winner only in the last letter come next, most frequent first.
        if (best.length >= 4 && Lang.current(context) !in NO_ENDING_ROW) {
            val stem = best.dropLast(1).lowercase()
            for (w in Dictionary.suggest(stem, SWIPE_CANDIDATES * 3)) {
                val lw = w.lowercase()
                if (lw != best.lowercase() && lw.startsWith(stem) &&
                    w.length in best.length - 1..best.length + 1) add(w)
            }
        }
        val rest = words.drop(1)
        for (w in rest) if (top - (scoreOf[w] ?: Double.NEGATIVE_INFINITY) <= margin) add(w)
        val lower = best.lowercase()
        for (w in Dictionary.suggest(lower, SWIPE_CANDIDATES * 2)) {
            if (w.length > best.length && w.lowercase().startsWith(lower) &&
                !(Lang.current(context) == Lang.ISV && Dictionary.addsPastEnding(lower, w.lowercase()))) add(w)
        }
        for (w in rest) {
            if (top - (scoreOf[w] ?: Double.NEGATIVE_INFINITY) > margin &&
                Dictionary.frequency(w.lowercase()) >= STRIP_FAR_FREQ) add(w)
        }
        return out
    }

    private fun commitSwipeResult(
        words: List<String>,
        rawPts: List<Float> = emptyList(),
        centers: Map<Char, FloatArray> = emptyMap(),
        decodeMs: Int = -1,
        scores: List<Double> = emptyList(),
        queueMs: Int = -1,
    ) {
        if (words.isEmpty()) {
            // Logged too (2026-11-15): a glide that decoded NOTHING left no
            // trace, so "the first glide is not caught" could not be measured.
            GestureLog.committed(rawPts, centers, emptyList(), "", decodeMs, Lang.current(context),
                Script.mode(context).name.lowercase(), queueMs)
            GestureLog.resolve("missed", null)
            glideMissed(); return
        }
        val ic = conn ?: run {
            GestureLog.committed(rawPts, centers, words, "", decodeMs, Lang.current(context),
                Script.mode(context).name.lowercase(), queueMs)
            GestureLog.resolve("no_conn", null)
            return
        }
        // The aorist and the imperfect go to the BACK of the queue, committed
        // only when nothing else was decoded (a glide for
        // `myslimo` kept coming back `myslihmo` - the extra `h` sits right on
        // the way from `i` to `m`, so it costs the shape score almost nothing).
        // Stable, so everything else keeps the decoder's own order.
        val scoreOf = HashMap<String, Double>()
        for (i in words.indices) scores.getOrNull(i)?.let { scoreOf[words[i]] = it }
        @Suppress("NAME_SHADOWING")
        val words = germanCaseByContext(
            words.sortedBy { if (Dictionary.isArchaicPast(it)) 1 else 0 }, ic)
        lastSwipeCapitalized = swipeShift
        lastSwipeLocked = swipeCaps
        val best = caseSwipe(words[0], swipeShift, swipeCaps)
        // Smart space: a glide is a fresh word, so put the space BEFORE it (unless
        // at field start or already after a space), and none after it.
        // Thai writes its words without a space between them (iOS `spacedWords`).
        val spaced = Layout.spacedWords(Lang.current(context))
        val lead = if (!spaced || elidedBefore(ic)) ""
            else if (owesSpace(ic)) " " else ""
        glagWord = null
        val shownBest = outWord(best)
        val written = if (smartSpace || !spaced) "$lead$shownBest" else "$lead$shownBest "
        ic.commitText(written, 1)
        afterSelfEdit(written.length)
        markWordEnd()
        clearUndo()
        Usage.record(context, best)
        Popularity.record(context, best)
        lastSwipeWord = shownBest          // on-screen form: its length is what gets deleted
        // A glide cannot tell "I stopped here" from "I carried on": the path for
        // `myslim` IS the path for `myslimo` up to its last letter. So whenever
        // the winner has a shorter real word as its beginning, that word gets a
        // slot right behind it - at least the short base form the gesture
        // actually drew is offered. It is an OFFER, never the committed word: the decoder
        // still decides what gets typed.
        val alts = swipeStrip(words, scoreOf, if (centers.isEmpty()) 0f else keyWidth(centers))
        // The strip shows the filtered list; a REJECTED glide (backspace) falls
        // back on the whole pool, the shapes the filter hid included.
        lastSwipeCandidates = alts + words.filter { it !in alts }
        rememberLiftSample(rawPts, centers, words[0])
        swipeJustCommitted = true
        swipeCommitAtMs = SystemClock.uptimeMillis()
        pendingSpace = smartSpace && Layout.spacedWords(Lang.current(context))
        currentWord = ""
        showSwipeAlts(alts, highlight = 0)    // a wrong guess is one tap from fixed
        // What the strip OFFERED after the glide (261206: after `nawy` no
        // other word was visible, the decoder had `nawet` second - what the
        // strip showed could not be read from the log).
        logEvent("glide_strip", best, alts)
        GestureLog.committed(rawPts, centers, words, best, decodeMs, Lang.current(context),
            Script.mode(context).name.lowercase(), queueMs)
        consumeOneShotShift()                 // one-shot capital ends with this word too
    }

    /**
     * Keep the RAW (not lift-corrected) ends of the gesture that produced
     * [word], so that if the word survives, [learnLift] can read this thumb's
     * offset off it. Stored as `x0, y0, x1, y1, keyWidth`.
     */
    private fun rememberLiftSample(
        rawPts: List<Float>,
        centers: Map<Char, FloatArray>,
        word: String,
    ) {
        val kw = keyWidth(centers)
        if (rawPts.size < 6 || kw <= 0f) { liftSample = null; return }
        liftSample = floatArrayOf(
            rawPts[0], rawPts[1],
            rawPts[rawPts.size - 3], rawPts[rawPts.size - 2],
            kw,
        )
        liftSampleWord = word
    }

    /**
     * One kept glide teaches [Lift] where this thumb really lands: compare the
     * path's first and last point with the CENTRES of the word's first and last
     * key. A positive reading means the touches sat above the keys.
     *
     * One word only nudges the value (and a wild reading is dropped), so a
     * single sloppy glide cannot drag the keyboard around - but a few dozen
     * words of real typing move it to this phone and this thumb.
     */
    private fun learnLift() {
        if (Field.private) return   // password / PIN / incognito field (Field)
        val s = liftSample ?: return
        liftSample = null
        val word = liftSampleWord
        if (word.length < 2 || s[4] <= 0f) return
        val centers = computeCenters()
        // Outside Latin a word with `lj`/`nj` has TWO routes - over the digraph
        // key (`q`, `w`) or over the two letters - and the decoder accepts
        // either. Measure against the one the thumb actually drew: take, for
        // each end, whichever of the two keys lies nearer the point the finger
        // really touched. `ljudi` drawn from `l` but measured against `q` a row
        // higher teaches half a row of offset that was never there, and that
        // error goes into a value the whole keyboard then uses.
        val first = centers[nearerKey(
            Dictionary.foldFirst(word), Dictionary.foldBase(word.first()),
            s[0], s[1], centers,
        )] ?: return
        val last = centers[nearerKey(
            Dictionary.foldLast(word), Dictionary.foldBase(word.last()),
            s[2], s[3], centers,
        )] ?: return
        val measured = ((first[1] + last[1]) - (s[1] + s[3])) / 2f / s[4]
        touchLift = Lift.learn(context, measured)
    }

    /**
     * Of two keys that could have carried this end of the glide, the one whose
     * centre lies nearer the point the finger really touched. Equal keys (every
     * word in Latin, and every word without a digraph at that end) short-circuit,
     * so this costs nothing in the common case.
     */
    private fun nearerKey(
        a: Char,
        b: Char,
        x: Float,
        y: Float,
        centers: Map<Char, FloatArray>,
    ): Char {
        if (a == b) return a
        val ca = centers[a] ?: return b
        val cb = centers[b] ?: return a
        fun d2(c: FloatArray) = (c[0] - x) * (c[0] - x) + (c[1] - y) * (c[1] - y)
        return if (d2(cb) < d2(ca)) b else a
    }

    /** Put the swipe candidates in the strip as tappable alternatives. */
    private fun showSwipeAlts(words: List<String>, highlight: Int) {
        clearSlots()
        // The decoder now returns more words than there are slots.
        // Show them cased the way they will actually be inserted - a strip of
        // lowercase words after a deliberate shift is a lie about the outcome.
        // After a rejected glide the strip carries both offers at once: put the
        // word back untouched (leftmost), or take one of the other candidates.
        val off = if (canUndo()) { setUndoSlot(0); 1 } else 0
        val shown = words.take(suggestionViews.size - off).map {
            caseSwipe(it, lastSwipeCapitalized, lastSwipeLocked)
        }
        for (i in shown.indices) {
            slotWord[i + off] = shown[i]
            slotIsSwipeAlt[i + off] = true
            suggestionViews[i + off].text = Script.out(context, shown[i])
            suggestionViews[i + off].setTextColor(cText)
            suggestionViews[i + off].setBackgroundColor(
                if (i == highlight) cChipOn else Color.TRANSPARENT
            )
        }
        fitUndoToStrip()
    }

    /** Replace the word the swipe just committed with a chosen alternative. If
     *  nothing is currently committed (e.g. after a whole-word backspace), just
     *  insert the chosen word fresh. */
    private fun replaceLastSwipeWord(word: String) {
        // Picking it deliberately overrides every earlier rejection of it.
        rejectedStrikes.remove(word)
        // This is the label the harness cannot invent: what was actually wanted.
        GestureLog.resolve("corrected", word)
        val ic = conn ?: return
        ic.beginBatchEdit()
        // With a selection live, deleting "the word we just committed" would cut
        // characters next to the selection instead. Let the insertion simply
        // replace the selection.
        var removed = 0
        if (lastSwipeWord.isNotEmpty() && !hasSelection()) {
            // Choosing another word means the committed one was wrong.
            Usage.unrecord(context, Script.toLatin(context, lastSwipeWord))
            Popularity.unrecord(context, Script.toLatin(context, lastSwipeWord))
            // Classic mode wrote a trailing space with the word, so take it too.
            removed = lastSwipeWord.length + if (smartSpace) 0 else 1
            ic.deleteSurroundingText(removed, 0)
        }
        // Honour the shift that produced the ORIGINAL word, not the (already
        // spent) shift state now.
        val out = caseSwipe(word, shift || lastSwipeCapitalized, capsLocked || lastSwipeLocked)
        val lead = if (lastSwipeWord.isEmpty() && owesSpace(ic)) " " else ""
        glagWord = null
        val shownOut = outWord(out)
        val written = if (smartSpace) "$lead$shownOut" else "$lead$shownOut "
        ic.commitText(written, 1)   // leading space before the old word stays
        ic.endBatchEdit()
        afterSelfEdit(written.length - removed)
        markWordEnd()
        clearUndo()
        Usage.record(context, out)
        Popularity.record(context, out)
        lastSwipeWord = shownOut
        swipeJustCommitted = true    // still a swipe result — backspace wipes it whole
        swipeCommitAtMs = SystemClock.uptimeMillis()
        pendingSpace = smartSpace && Layout.spacedWords(Lang.current(context))
        clearSlots()
    }

    /** Downsample the interleaved (x,y) trail to at most [cap] points, keeping the last. */
    private fun samplePoints(raw: List<Float>, cap: Int): List<FloatArray> {
        val total = raw.size / 2
        if (total == 0) return emptyList()
        val out = ArrayList<FloatArray>(minOf(total, cap) + 1)
        val step = maxOf(1, total / cap)
        var i = 0
        while (i < total) {
            out.add(floatArrayOf(raw[i * 2], raw[i * 2 + 1])); i += step
        }
        val lx = raw[(total - 1) * 2]; val ly = raw[(total - 1) * 2 + 1]
        if (out.isEmpty() || out.last()[0] != lx || out.last()[1] != ly) {
            out.add(floatArrayOf(lx, ly))
        }
        return out
    }

    /** Resample a polyline to [n] points evenly spaced by arc length. */
    private fun resamplePath(pts: List<FloatArray>, n: Int): List<FloatArray>? {
        if (pts.size < 2) return null
        val cum = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            val dx = pts[i][0] - pts[i - 1][0]; val dy = pts[i][1] - pts[i - 1][1]
            cum[i] = cum[i - 1] + sqrt(dx * dx + dy * dy)
        }
        val total = cum[pts.size - 1]
        val out = ArrayList<FloatArray>(n)
        if (total <= 0f) {
            for (k in 0 until n) out.add(floatArrayOf(pts[0][0], pts[0][1]))
            return out
        }
        val step = total / (n - 1)
        var j = 0
        for (k in 0 until n) {
            val t = k * step
            while (j < pts.size - 2 && cum[j + 1] < t) j++
            val seg = cum[j + 1] - cum[j]
            val f = if (seg <= 0f) 0f else (t - cum[j]) / seg
            out.add(floatArrayOf(
                pts[j][0] + (pts[j + 1][0] - pts[j][0]) * f,
                pts[j][1] + (pts[j + 1][1] - pts[j][1]) * f,
            ))
        }
        return out
    }

    /** Distance the finger actually travelled, over (x, y, t) triples. */
    private fun trailLength(pts: List<Float>): Float {
        var len = 0f
        var i = 3
        while (i + 1 < pts.size) {
            val dx = pts[i] - pts[i - 3]
            val dy = pts[i + 1] - pts[i - 2]
            len += sqrt(dx * dx + dy * dy)
            i += 3
        }
        return len
    }

    /** One key width, taken from the snapshotted centres so no View is read:
     *  the PITCH of the top letter row, as the median gap between neighbouring
     *  key centres (median, so a hole in the row cannot skew it).
     *
     *  It used to read `centers['q']` and `centers['w']` by name and fall back to
     *  `dp(36)` when either was missing. From 2026-11-08 Cyrillic and Glagolitic
     *  have no `q w x`, so that fallback would have fired on every glide in those
     *  scripts: the keyboard would look and feel identical while the lift
     *  compensation and the pivot cap were scaled by a width no key has. */
    private fun keyWidth(centers: Map<Char, FloatArray>): Float {
        if (centers.isEmpty()) return dp(36).toFloat()
        val topY = centers.values.minOf { it[1] }
        val xs = centers.values.filter { it[1] - topY < 1f }.map { it[0] }.sorted()
        if (xs.size < 2) return dp(36).toFloat()
        val gaps = (1 until xs.size).map { xs[it] - xs[it - 1] }.sorted()
        return gaps[gaps.size / 2]
    }

    /**
     * Where the finger slowed enough to mean something, and how far to trust it.
     * Returns (x, y, confidence) triples.
     *
     * A glide decelerates into the letters the writer means and cruises past the
     * ones it merely crosses, so a minimum of the speed curve is a vote for
     * "a letter is here". This is the same dwell signal the index-resample used
     * to smear across the whole comparison, read out properly instead: a few
     * points that say WHERE the finger hesitated, rather than a sampling density
     * that only says "somewhere around here was slow".
     *
     * [conf] is how DEEP the minimum is relative to the surrounding speed - 1 for
     * a dead stop, 0 for a dimple in an otherwise constant glide. It is the
     * safety valve. Someone who swipes fast and flat produces shallow minima,
     * their confidence collapses, and [pivotPenalty] fades out rather than
     * inventing structure that was never in the gesture. Measured: without the
     * confidence weight a no-dwell swiper LOST three points of top-1; with it,
     * the term is a wash there and still worth four to eight points for everyone
     * who does slow down.
     *
     * First and last sample always count at full confidence - a glide starts and
     * ends at rest, and those two are the anchors the decoder already trusts.
     */
    /**
     * Smoothed speed per sample, in px/ms. Raw touch deltas are far too noisy to
     * read directly - a single jittery sample looks like a pause - so the curve
     * is averaged over [V_SMOOTH] before anyone takes a minimum of it.
     *
     * Read by TWO callers now: [velocityPivots], which wants the minima in the
     * middle of a glide, and [anchorPoint], which wants the slowest sample at
     * each END. They must not drift apart, hence one function.
     */
    private fun speedCurve(pts: List<FloatArray>): FloatArray? {
        val n = pts.size
        if (n < 2) return null
        val raw = FloatArray(n)
        for (i in 1 until n) {
            var dt = pts[i][2] - pts[i - 1][2]
            if (dt <= 0f) dt = 8f              // a batched/duplicate timestamp
            val dx = pts[i][0] - pts[i - 1][0]; val dy = pts[i][1] - pts[i - 1][1]
            raw[i] = sqrt(dx * dx + dy * dy) / dt
        }
        raw[0] = raw[1]
        val out = FloatArray(n)
        val half = V_SMOOTH / 2
        for (i in 0 until n) {
            val lo = maxOf(0, i - half); val hi = minOf(n, i + half + 1)
            var acc = 0f
            for (j in lo until hi) acc += raw[j]
            out[i] = acc / (hi - lo)
        }
        return out
    }

    /**
     * Where to read the first and last letter from. NOT the first and last
     * sample: a thumb decelerates onto the letter it means and then carries
     * past it, so those two points are the approach and the overshoot. This
     * returns the SLOWEST sample within [ANCHOR_MS] of the chosen end.
     *
     * Both anchors are hard gates - the start picks the dictionary bucket, the
     * end throws away every word that does not finish there - so one noisy
     * sample used to decide whether the right word could compete at all.
     *
     * Measured in tools/swipe_eval.py across the whole touch-offset sweep:
     * +1 to +3 points of top-1 and never below baseline in eight cells. The
     * other obvious idea, widening the anchor set to every key that came within
     * reach during the same window, measured as nothing at all - so the gate
     * was never too narrow, only aimed at the wrong sample.
     */
    private fun anchorPoint(pts: List<FloatArray>, atEnd: Boolean, v: FloatArray?): FloatArray {
        val n = pts.size
        if (v == null || n < 3) return if (atEnd) pts[n - 1] else pts[0]
        val edge = (if (atEnd) pts[n - 1] else pts[0])[2]
        // Never look back more than a THIRD of the gesture: a quick flick can
        // last under 240 ms end to end, and with a flat window each side the
        // two would OVERLAP - the start anchor picking a sample from the end of
        // the path and the end anchor one from its start. Both are hard gates,
        // so that does not blur the result, it destroys it: measured at 90 ms,
        // `se` decoded as `resě` and `pisati` at 240 ms as `porasteš`.
        val span = pts[n - 1][2] - pts[0][2]
        val reach = if (span > 0f) minOf(ANCHOR_MS, span / 3f) else 0f
        var best = if (atEnd) n - 1 else 0
        var bestV = Float.MAX_VALUE
        val order = if (atEnd) (n - 1) downTo 0 else 0 until n
        for (i in order) {
            if (abs(pts[i][2] - edge) > reach) break
            if (v[i] < bestV) { bestV = v[i]; best = i }
        }
        return pts[best]
    }

    private fun velocityPivots(pts: List<FloatArray>): List<FloatArray> {
        val n = pts.size
        if (n < 2) return emptyList()
        val first = floatArrayOf(pts[0][0], pts[0][1], 1f)
        val last = floatArrayOf(pts[n - 1][0], pts[n - 1][1], 1f)
        if (n < 5) return listOf(first, last)

        val v = speedCurve(pts) ?: return listOf(first, last)

        val idx = ArrayList<Int>()
        val conf = ArrayList<Float>()
        for (i in 1 until n - 1) {
            val lo = maxOf(0, i - V_RADIUS); val hi = minOf(n, i + V_RADIUS + 1)
            var isMin = true
            for (j in lo until hi) if (v[j] < v[i]) { isMin = false; break }
            if (!isMin) continue
            val wlo = maxOf(0, i - V_SMOOTH * 2); val whi = minOf(n, i + V_SMOOTH * 2 + 1)
            var acc = 0f
            for (j in wlo until whi) acc += v[j]
            val local = acc / (whi - wlo)
            if (local <= 0f || v[i] > V_REL * local) continue
            val c = (1f - v[i] / local).coerceIn(0f, 1f)
            // A flat slow stretch fires a cluster of near-equal minima; they all
            // mean ONE letter, so keep the slowest of each run.
            if (idx.isNotEmpty() && i - idx.last() < V_MIN_SEP) {
                if (v[i] < v[idx.last()]) { idx[idx.size - 1] = i; conf[conf.size - 1] = c }
            } else {
                idx.add(i); conf.add(c)
            }
        }

        val out = ArrayList<FloatArray>(idx.size + 2)
        out.add(first)
        for (k in idx.indices) out.add(floatArrayOf(pts[idx[k]][0], pts[idx[k]][1], conf[k]))
        out.add(last)
        return out
    }

    /**
     * How badly a candidate word and the finger's pauses disagree, in px.
     *
     * Two directions, both capped so a single outlier cannot swamp the score:
     *
     *  - every LETTER wants a pivot near it. This is what separates `možemo`
     *    from `možehmo`: the detour through `h` lies close enough to the path
     *    that the shape distance barely notices it, but nothing in the finger's
     *    speed ever suggested a letter there.
     *  - every PIVOT wants a letter. A pause the word cannot explain is evidence
     *    against the word.
     *
     * Both are weighted by confidence, and the whole term is scaled by the mean
     * confidence, so a gesture with no real minima contributes nothing.
     */
    private fun pivotPenalty(
        pivots: List<FloatArray>,
        folded: String,
        centers: Map<Char, FloatArray>,
        cap: Float,
    ): Double {
        if (pivots.isEmpty()) return 0.0
        var confSum = 0f
        for (p in pivots) confSum += p[2]
        if (confSum <= 0f) return 0.0

        var letterPen = 0.0
        var letters = 0
        for (c in folded) {
            val cc = centers[c] ?: continue
            var best = Float.MAX_VALUE
            for (p in pivots) {
                val dx = cc[0] - p[0]; val dy = cc[1] - p[1]
                val d = sqrt(dx * dx + dy * dy)
                if (d < best) best = d
            }
            letterPen += minOf(best, cap).toDouble()
            letters++
        }
        if (letters == 0) return 0.0

        var pivotPen = 0.0
        for (p in pivots) {
            var best = Float.MAX_VALUE
            for (c in folded) {
                val cc = centers[c] ?: continue
                val dx = cc[0] - p[0]; val dy = cc[1] - p[1]
                val d = sqrt(dx * dx + dy * dy)
                if (d < best) best = d
            }
            if (best < Float.MAX_VALUE) pivotPen += p[2] * minOf(best, cap)
        }

        val trust = minOf(1.0, (confSum / pivots.size).toDouble())
        return trust * (W_LETTER * (letterPen / letters) + W_PIVOT * (pivotPen / confSum))
    }

    /** Mean point-for-point distance between two equal-length resampled curves. */
    private fun shapeDist(a: List<FloatArray>, b: List<FloatArray>): Double {
        var s = 0.0
        for (i in a.indices) {
            val dx = a[i][0] - b[i][0]; val dy = a[i][1] - b[i][1]
            s += sqrt(dx * dx + dy * dy)
        }
        return s / a.size
    }

    /** Nearest key whose centre is closest to a point. */
    private fun nearestCenterKey(x: Float, y: Float, centers: Map<Char, FloatArray>): Char? {
        var best = Float.MAX_VALUE
        var bk: Char? = null
        for ((ch, c) in centers) {
            val dx = x - c[0]; val dy = y - c[1]
            val d = dx * dx + dy * dy
            if (d < best) { best = d; bk = ch }
        }
        return bk
    }

    /** Deduped sequence of nearest keys along the trail — robust to fast swipes. */
    private fun keyPathFromTrail(pts: List<FloatArray>, centers: Map<Char, FloatArray>): List<Char> {
        if (pts.isEmpty()) return emptyList()
        val step = maxOf(1, pts.size / 24)
        val seq = ArrayList<Char>()
        var i = 0
        while (i < pts.size) {
            val k = nearestCenterKey(pts[i][0], pts[i][1], centers)
            if (k != null && (seq.isEmpty() || seq.last() != k)) seq.add(k)
            i += step
        }
        return seq
    }

    /**
     * The keys a glide could plausibly have STARTED on. A finger aiming at a
     * key lands within about a key of its centre, and the neighbour above or
     * below is often closer than the intended key itself - so the first letter
     * gets several candidates, not one.
     */
    private fun nearestKeys(
        p: FloatArray,
        centers: Map<Char, FloatArray>,
        limit: Int,
        reachKeys: Float = 1.3f,
    ): List<Char> {
        if (centers.isEmpty()) return emptyList()
        // A key's own width, taken from the live layout rather than assumed.
        val w = letterKeyViews.firstOrNull()?.second?.width?.toFloat() ?: return emptyList()
        val reach = w * reachKeys
        return centers.entries
            .map { it.key to dist2(p, it.value) }
            .filter { it.second <= reach }
            .sortedBy { it.second }
            .take(limit)
            .map { it.first }
    }

    /** Euclidean distance between a key centre and a trail point. */
    private fun dist2(a: FloatArray, b: FloatArray): Float {
        val dx = a[0] - b[0]; val dy = a[1] - b[1]
        return sqrt(dx * dx + dy * dy)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Key height: 52 dp at 100 %, smaller at the sizes chosen in the panel
     *  (owner 261129: the keyboard covered half of the learning tab; other
     *  keyboards are lower). Every row and the emoji/settings panels follow it. */
    private val keyH: Int get() = dp(52) * sizePct() / 100
    private val SIZE_KEY: String get() = "kb_size"   // getters: these are read while the view is built in init, before property initialisers below run (see APP_ITEM)
    // Owner 261210: min must be small for real - 70 % (about 0.8 of Samsung's
    // row on a26), med 85 % just under Samsung's, max as before.
    private val SIZES: List<Int> get() = listOf(100, 85, 70)
    /** Owner 261129: words, not per cent. */
    private val SIZE_NAMES: Map<Int, String> get() = mapOf(100 to "max", 85 to "med", 70 to "min")
    /** Held on the emoji key (owner 261129): a grid of four groups, one per
     *  row, the text ones nearest the thumb - glad to sad, then hearts and
     *  signs, then the picture faces and the hands and hearts people reach for
     *  on other phones. Top row first. */
    private val EMOTICON_ROWS: List<List<String>> get() = listOf(
        listOf("👍", "👌", "🙏", "👏", "💪", "❤️", "🔥", "🎉"),
        listOf("😂", "😊", "😍", "😘", "😉", "😎", "🤔", "😢"),
        listOf(":(", ":'(", "<3", "♡", "★", "✓", "^^", ":-)"),
        listOf(":)", ":D", "xD", ";)", ":P", ":*", ":O", ":/"),
    )

    /** A fresh install starts at med (owner 261210); a size picked earlier stays. */
    private fun sizePct(): Int =
        when (val s = context.getSharedPreferences("isv_collector", Context.MODE_PRIVATE).getInt(SIZE_KEY, SIZES[1])) {
            // Stored before 261210 as 90 / 80: the same rung, new height.
            90 -> SIZES[1]
            80 -> SIZES[2]
            in SIZES -> s
            else -> SIZES[1]
        }
}
