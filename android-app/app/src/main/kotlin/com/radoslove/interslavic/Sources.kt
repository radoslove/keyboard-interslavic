package com.radoslove.interslavic

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The row "© Wikimedia Commons · Wiktionary · CC BY-SA" in ⚙, folded: the
 * IPA recordings the app carries (authors, licence, the page of each original,
 * and how the files were changed) and Wiktionary for meanings and readings -
 * what CC BY-SA asks to be shown in the app itself (iOS `App.swift`,
 * `soundCredits`, 1a63276). One text in every screen language: names and a
 * legal note. A tap on a recording opens the page of its original.
 */
internal fun SetupActivity.addSources(root: LinearLayout) {
    val d = resources.displayMetrics.density
    // (sign, Commons file, licence, author, page) of every recording in the app.
    val credits = AppCtx.lines("sounds_ipa_credits.tsv").mapNotNull { line ->
        val f = line.split('\t')
        if (line.startsWith("#") || f.size < 6 || !Speak.hasSound(f[0])) null
        else listOf(f[0], f[2], f[3], f[4], f[5])
    }
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
    val head = TextView(this).apply {
        text = "▸ © Wikimedia Commons · Wiktionary · CC BY-SA"
        textSize = 16f
        setTextColor(cText)
        setPadding(0, (18 * d).toInt(), 0, (8 * d).toInt())
        setOnClickListener {
            val open = box.visibility != View.VISIBLE
            box.visibility = if (open) View.VISIBLE else View.GONE
            text = (if (open) "▾" else "▸") + " © Wikimedia Commons · Wiktionary · CC BY-SA"
        }
    }
    root.addView(head)
    root.addView(box)
    fun note(s: String) = TextView(this).apply {
        text = s; textSize = 13f; setTextColor(cGloss); setPadding(0, 0, 0, (8 * d).toInt())
    }
    box.addView(note("Sounds of single IPA signs: recordings from Wikimedia Commons by the authors listed below. Every file was changed: cut to the first saying of the sound, faded out, re-encoded to mono AAC. The changed files are offered under the licence of their originals (CC BY-SA 3.0 or 4.0; one is in the public domain) and are not covered by the licence of the app's code."))
    box.addView(note("Word meanings, pronunciations (IPA) and Thai readings: Wiktionary (Polish and English editions), CC BY-SA 4.0, selected and rearranged for this app."))
    // The licences themselves, and the sources of the dictionary data: both
    // CC BY-SA versions ask for the licence's address with every copy
    // (3.0 §4(a), 4.0 §3(a)(1)(C)), the Wikimedia terms for the source.
    fun link(label: String, url: String) = TextView(this).apply {
        text = label; textSize = 13f; setTextColor(cText); paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
        setOnClickListener {
            try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            catch (_: Throwable) {}
        }
    }
    box.addView(link("CC BY-SA 3.0 · creativecommons.org/licenses/by-sa/3.0/", "https://creativecommons.org/licenses/by-sa/3.0/"))
    box.addView(link("CC BY-SA 4.0 · creativecommons.org/licenses/by-sa/4.0/", "https://creativecommons.org/licenses/by-sa/4.0/"))
    box.addView(link("Wiktionary (pl) · pl.wiktionary.org", "https://pl.wiktionary.org/"))
    box.addView(link("Wiktionary (en) · en.wiktionary.org", "https://en.wiktionary.org/"))
    for (c in credits) box.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
        setPadding(0, (4 * d).toInt(), 0, (4 * d).toInt())
        addView(TextView(this@addSources).apply {
            text = c[0]; textSize = 17f; typeface = Typeface.SERIF; setTextColor(cText)
        }, LinearLayout.LayoutParams((40 * d).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(LinearLayout(this@addSources).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@addSources).apply { text = c[3]; textSize = 13f; setTextColor(cText) })
            addView(TextView(this@addSources).apply { text = c[1] + " · " + c[2]; textSize = 11f; setTextColor(cGloss) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener {
            try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(c[4]))) }
            catch (_: Throwable) {}
        }
    })
}
