package com.radoslove.interslavic

import android.content.Context

/**
 * Words tapped on the suggestion strip (iOS `SwipeInput.picked`, 261203).
 *
 * A word of the wordlist that stands low in it (frequency below [TOP]) and was
 * tapped on the strip is ranked at [TOP] on the day of the tap, falling evenly
 * back to its own frequency over [DAYS] days, and is then forgotten. Each tap
 * renews it, so a word tapped by mistake goes away by itself. Kept apart from
 * the `＋` words ([UserWords]): those are the user's list, these are habit.
 * Per language, on this phone only; nothing is kept from a private field.
 *
 * Stored as `word<TAB>epoch seconds` lines in one preference per language.
 */
object Picked {

    /** The weight on the day of the tap (iOS `SwipeDecoder.userWordFreq`). */
    const val TOP = 140
    const val DAYS = 30.0

    private const val PREFS = "isv_collector"
    private fun key(lang: String) = "picked_$lang"

    private fun now() = System.currentTimeMillis() / 1000.0

    /** Word -> time of the last tap, the expired ones left out. */
    fun all(context: Context, lang: String): Map<String, Double> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(lang), null)
            ?: return emptyMap()
        val oldest = now() - DAYS * 86_400
        val out = HashMap<String, Double>()
        for (line in raw.split('\n')) {
            val tab = line.indexOf('\t')
            if (tab <= 0) continue
            val at = line.substring(tab + 1).toDoubleOrNull() ?: continue
            if (at > oldest) out[line.substring(0, tab)] = at
        }
        return out
    }

    private fun save(context: Context, lang: String, map: Map<String, Double>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key(lang), map.entries.joinToString("\n") { "${it.key}\t${it.value}" }).apply()
    }

    /** A word was tapped on the strip. */
    fun note(context: Context, lang: String, word: String) {
        if (Field.private) return
        val w = word.lowercase()
        if (UserWords.all(context, lang).any { it.lowercase() == w }) return
        val f = Dictionary.frequency(w)
        if (f <= 0 || f >= TOP) return
        save(context, lang, all(context, lang) + (w to now()))
        refresh(context, lang)
    }

    /** The settings panel's ✕ on a picked word. */
    fun remove(context: Context, lang: String, word: String) {
        save(context, lang, all(context, lang) - word)
        refresh(context, lang)
    }

    /** What each picked word ranks by now: [TOP] on the day of the tap,
     *  falling evenly to its own frequency in [DAYS]. */
    fun freqs(context: Context, lang: String): Map<String, Int> {
        val picked = all(context, lang)
        if (picked.isEmpty()) return emptyMap()
        val t = now()
        val out = HashMap<String, Int>()
        for ((w, at) in picked) {
            val left = 1 - (t - at) / (DAYS * 86_400)
            val base = Dictionary.frequency(w)
            if (left <= 0 || base <= 0) continue
            out[w] = (base + maxOf(0, TOP - base) * left).toInt()
        }
        return out
    }

    /** Hand the raised frequencies to the decoder and the completions. */
    fun refresh(context: Context, lang: String) {
        Dictionary.raised = freqs(context, lang)
    }
}
