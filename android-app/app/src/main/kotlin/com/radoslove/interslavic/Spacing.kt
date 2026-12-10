package com.radoslove.interslavic

/**
 * Whether a new word gets a space in front of it, read from the text before
 * the caret only (owner 261209, first tester round on the a26):
 *
 *  - none at the start of the field or of a line (`before` empty or ending in
 *    whitespace) - a glide owed a space by the previous field no longer puts
 *    one before the first word of a sentence;
 *  - none right after an opening bracket or quote: `(new`, `„tak`, `¿qué`;
 *  - a straight or curly quote that can both open and close (`" ' “ ‘`)
 *    counts as opening only where an opening one stands - at the start, after
 *    whitespace or after another opener. After a letter it closes (`'yes'`),
 *    and the next word gets its space as before;
 *  - everywhere else, a space.
 *
 * Kept free of Android types so the table of edges is a plain unit test.
 */
object Spacing {

    /** Only ever opening: brackets, low and angle quotes, Spanish marks. */
    private const val OPENERS = "([{„‚«‹¿¡"

    /** Opening or closing depending on what stands before them. */
    private const val EITHER = "\"'“‘"

    fun leadSpace(before: CharSequence): Boolean {
        val last = before.lastOrNull() ?: return false
        if (last.isWhitespace() || last in OPENERS) return false
        if (last in EITHER) {
            val prior = before.getOrNull(before.length - 2) ?: return false
            return !(prior.isWhitespace() || prior in OPENERS || prior in EITHER)
        }
        return true
    }
}
