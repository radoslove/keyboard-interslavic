package com.radoslove.interslavic

import android.content.Context

/**
 * Swearing, per language (owner 261130): the words stay in the dictionary,
 * but while the switch is OFF - the default, for a 13+ rating in Google Play -
 * the keyboard neither offers them on the strip nor guesses them from a glide.
 * Typed letter by letter they still go in, and a word the user added himself
 * is never treated as one. The patterns live in `assets/vulgar_<lang>.txt`;
 * a language without a file has nothing filtered.
 */
object Vulgar {
    private const val PREFS = "isv_collector"
    private const val KEY = "vulgar_on"

    fun on(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun set(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
        Dictionary.vulgarOn = value
    }

    /** One pattern for [lang], or null when the language has no list. */
    fun regex(context: Context, lang: String): Regex? = try {
        context.assets.open("vulgar_$lang.txt").bufferedReader(Charsets.UTF_8).use { r ->
            val parts = r.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            if (parts.isEmpty()) null else Regex(parts.joinToString("|") { "(?:$it)" })
        }
    } catch (_: java.io.IOException) {
        null
    }
}
