package com.radoslove.interslavic

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.inputmethod.InputMethodSubtype
import android.view.View
import android.view.inputmethod.InputMethodManager

/**
 * The Interslavic (medžuslovjansky) IME. M1 serves the real keyboard from
 * [KeyboardView]; the input view is rebuilt each time so it picks up a fresh
 * [getCurrentInputConnection].
 */
class ImeService : InputMethodService() {

    companion object {
        /** The running keyboard, so the app's own screen can switch its
         *  language at once (same process); null while it is not running. */
        @Volatile var running: ImeService? = null
        /** The keyboard's own panel is changing the languages: the app's
         *  screen must not rebuild under it (that closed the keyboard and the
         *  panel with it, 261201), it follows when the panel closes. */
        @Volatile var panelChanging = false
        /** Set by the app's screen while it is open: the panel was closed. */
        @Volatile var panelClosed: (() -> Unit)? = null
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    override fun onCreate() {
        super.onCreate()
        running = this
        CrashReporter.install(this)   // test builds only; see the class doc
        GestureLog.install(this)      // likewise: real glides, for tuning
        // Kick off the background load of the prediction model once.
        Dictionary.ensureLoaded(this)
    }

    private var view: KeyboardView? = null

    /** The script the current view was built with (key labels are drawn once). */
    private var builtScript: Script.Mode? = null

    /** The languages the current view was built with (the space bar names them). */
    private var builtLangs: List<String>? = null

    /** The theme choice the current view was built with. */
    private var builtTheme: String? = null

    override fun onCreateInputView(): View {
        builtScript = Script.chosen(this)
        builtLangs = Lang.enabled(this) + Lang.current(this)
        builtTheme = Theme.choice(this)
        // A rebuilt keyboard is a new view: a glide in flight on the old one
        // was the suspect for "the first glide is lost" (261206), so each
        // build leaves a line.
        GestureLog.event("view_built", Lang.current(this), Script.chosen(this).name.lowercase())
        return KeyboardView(this, this).also { kv ->
            view = kv
            // From API 35 the keyboard window reaches under the navigation bar:
            // lift the keys above it, the keyboard's background fills the strip.
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                val base = kv.paddingBottom
                fun lift(v: View, insets: android.view.WindowInsets) {
                    val nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars())
                    if (v.paddingBottom != base + nav.bottom)
                        v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, base + nav.bottom)
                }
                kv.setOnApplyWindowInsetsListener { v, insets -> lift(v, insets); insets }
                // A view swapped in later (language or script switch) gets no
                // fresh insets from the system - the window's did not change -
                // so it reads the current ones when it is attached.
                kv.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.rootWindowInsets?.let { lift(v, it) }
                        v.requestApplyInsets()
                    }
                    override fun onViewDetachedFromWindow(v: View) {}
                })
            }
        }
    }

    /** A script or languages chosen in the settings take effect the next time the keyboard opens. */
    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        // The language is ours now (Lang.enabled), not the system's subtype.
        if (Lang.current(this) !in Lang.enabled(this)) Lang.setCurrent(this, Lang.enabled(this).first())
        Dictionary.ensureLoaded(this)
        val langs = Lang.enabled(this) + Lang.current(this)
        if (builtScript != null &&
            (Script.chosen(this) != builtScript || langs != builtLangs || Theme.choice(this) != builtTheme)) {
            setInputView(onCreateInputView())
        }
        Emails.flush(this)
        Field.read(info)
        // The editor (re)started input: some editors do it after each change.
        GestureLog.event("input_start", Lang.current(this), Script.chosen(this).name.lowercase(),
            if (restarting) "restart" else "start")
        super.onStartInputView(info, restarting)
        // Shift is decided by the text, every time the keyboard appears.
        view?.onInputStarted(info, restarting)
    }

    /** The field is left: an e-mail address typed into it is kept (Emails). */
    override fun onFinishInput() {
        Emails.flush(this)
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        panelClosed?.invoke()
    }

    /**
     * The editor tells us where the cursor and selection are. This is the only
     * RELIABLE way to know a selection exists: `getSelectedText` is optional and
     * plenty of editors answer null, which made the keyboard believe nothing was
     * selected and delete the wrong text.
     */
    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int,
        newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                                candidatesStart, candidatesEnd)
        view?.onSelectionChanged(newSelStart, newSelEnd)
    }

    /**
     * 🌐 tap: the next ticked language, round the list - the keyboard never
     * leaves for another one on a tap (that once dropped people into the OEM
     * keyboard with no way back); the system picker is one hold of 🌐 away.
     * Returns false when there is no other language to go to.
     */
    fun nextLanguage(): Boolean {
        if (Lang.enabled(this).size < 2) return false
        return switchToLanguage(Lang.step(this))
    }

    /**
     * Straight to ONE ticked language (space bar slide or list, 🌐, the
     * settings panel). Ours alone since the list moved into the keyboard
     * (one Interslove keyboard): no subtype, no round
     * trip through the system - the view is rebuilt here for the new language.
     */
    fun switchToLanguage(lang: String): Boolean {
        if (lang !in Lang.enabled(this)) return false
        Lang.setCurrent(this, lang)
        Dictionary.use(this, lang)
        if (view != null) setInputView(onCreateInputView())
        return true
    }

    /**
     * Globe key — show the system keyboard chooser. Earlier this cycled blindly
     * to the next IME (switchToNextInputMethod), which jumped straight into the
     * OEM keyboard with no way back; the picker lets the user pick and return.
     */
    fun switchIme() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showInputMethodPicker()
    }

    /**
     * This keyboard's own settings, from the globe's hold strip. Until now there
     * was NO way in from the keyboard at all: someone who wanted to turn the key
     * sound off, or who met the glue-two-words rule, had to leave what they were
     * typing and find the app icon - and a tester who does not know the keyboard
     * HAS an app simply does not find it. A service is not an activity, so the
     * intent needs its own task, and the keyboard gets out of the way first.
     */
    /** The keyboard's own settings panel wants to come back to itself after
     *  a rebuilt view (the colours are read once, when the view is built). */
    var reopenSettings = false

    /** Where the keyboard's settings panel was scrolled: a language ticked
     *  there rebuilds the whole view, and the new panel opened at the TOP, so
     *  ticking several languages meant scrolling back down after each one
     *  (owner 261129). Reset when the panel is opened anew. */
    var settingsScrollY = 0

    /** Rebuild the input view in place. A theme chosen inside the keyboard can
     *  take effect no other way: [KeyboardView] reads every colour at build
     *  time, on purpose, so that drawing a key costs nothing. */
    fun rebuildView(keepSettings: Boolean) {
        reopenSettings = keepSettings
        setInputView(onCreateInputView())
    }

    fun openApp() {
        requestHideSelf(0)
        startActivity(
            Intent(this, SetupActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }
}
