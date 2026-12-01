package com.radoslove.interslavic

import android.content.Context

/**
 * E-mail addresses typed into e-mail fields, offered on the bar the next time
 * (owner 261201: "żeby nie trzeba było za każdym razem wpisywać").
 *
 * Kept on the phone only, in a file of their own: never in the wordlist,
 * never in the collector, never in a gesture log or an export. Newest first,
 * at most [MAX].
 */
object Emails {
    private const val FILE = "isv_emails"
    private const val KEY = "list"
    private const val MAX = 30
    private val SHAPE = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")

    /** What the current e-mail field holds, saved when the field is left. */
    @Volatile var draft: String = ""

    fun list(context: Context): List<String> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    fun remember(context: Context, address: String) {
        val a = address.trim()
        if (!SHAPE.matches(a)) return
        val next = (listOf(a) + list(context).filter { !it.equals(a, ignoreCase = true) }).take(MAX)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit().putString(KEY, next.joinToString("\n")).apply()
    }

    /** The field is being left: keep what it held, if it is an address. */
    fun flush(context: Context) {
        val d = draft
        draft = ""
        if (d.isNotEmpty()) remember(context, d)
    }

    /** Addresses starting with [typed] (all of them for an empty field). */
    fun matching(context: Context, typed: String): List<String> =
        list(context).filter { it.startsWith(typed, ignoreCase = true) && !it.equals(typed, ignoreCase = true) }
}
