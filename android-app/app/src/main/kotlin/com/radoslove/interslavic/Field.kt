package com.radoslove.interslavic

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * What kind of field the keyboard is typing into (standard, owner 261201):
 * read once from [EditorInfo] when the keyboard opens on a field.
 *
 *  - a password or PIN: no suggestions, no glide, nothing learned or logged;
 *  - an incognito field (IME_FLAG_NO_PERSONALIZED_LEARNING): suggestions
 *    stay, nothing is learned or logged;
 *  - numbers, phone, date: the keyboard opens on the `123` page;
 *  - e-mail and web address: no capital at the start.
 */
object Field {
    enum class Kind { TEXT, PASSWORD, NUMBER, PHONE, EMAIL, URL }

    @Volatile var kind = Kind.TEXT
        private set
    /** A password, a PIN: what is typed IS the secret. */
    @Volatile var secret = false
        private set
    @Volatile var incognito = false
        private set
    /** The field asked for no suggestions (TYPE_TEXT_FLAG_NO_SUGGESTIONS, e.g.
     *  a typing drill): the strip offers no words and no `＋ save` chip. */
    @Volatile var noSuggest = false
        private set

    /** Nothing typed here may be learned, counted, collected or logged.
     *  Addresses too: an e-mail is remembered by [Emails] only. */
    val private: Boolean get() = secret || incognito || kind == Kind.EMAIL || kind == Kind.URL
    /** The field wants digits first. */
    val digits: Boolean get() = kind == Kind.NUMBER || kind == Kind.PHONE
    /** No capital at the start of a sentence. */
    val noCaps: Boolean get() = secret || kind == Kind.EMAIL || kind == Kind.URL

    fun read(info: EditorInfo?) {
        val t = info?.inputType ?: 0
        val cls = t and InputType.TYPE_MASK_CLASS
        val v = t and InputType.TYPE_MASK_VARIATION
        val pwText = cls == InputType.TYPE_CLASS_TEXT && (
            v == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
        val pin = cls == InputType.TYPE_CLASS_NUMBER && v == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        secret = pwText || pin
        kind = when {
            cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_DATETIME -> Kind.NUMBER
            cls == InputType.TYPE_CLASS_PHONE -> Kind.PHONE
            pwText -> Kind.PASSWORD
            cls == InputType.TYPE_CLASS_TEXT && (
                v == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                v == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) -> Kind.EMAIL
            cls == InputType.TYPE_CLASS_TEXT && v == InputType.TYPE_TEXT_VARIATION_URI -> Kind.URL
            else -> Kind.TEXT
        }
        noSuggest = cls == InputType.TYPE_CLASS_TEXT && (t and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        incognito = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
    }
}
