package com.radoslove.interslavic

import org.junit.Assert.assertEquals
import org.junit.Test

/** The space before a new word, edge by edge (owner 261209, a26 round). */
class SpacingTest {

    private val table = listOf(
        "" to false,                 // empty field
        "Hello" to true,             // after a word
        "Hello " to false,           // after a space
        "Line one\n" to false,       // start of a line
        "Hello." to true,            // after a full stop
        "Hello," to true,            // after a comma
        "typography (" to false,     // opening bracket
        "list [" to false,
        "a {" to false,
        "mówi „" to false,           // Polish / German opening low quote
        "say «" to false,       // guillemet
        "¿" to false, "¡" to false,  // Spanish
        "say '" to false,            // straight quote after a space opens
        "'" to false,                // straight quote at the field start
        "say \"" to false,
        "(\"" to false,              // quote after a bracket opens
        "say “" to false,       // English opening curly quote
        "'yes'" to true,             // straight quote after a letter closes
        "\"yes\"" to true,
        "„tak“" to true,        // German closing quote after a letter
        "(yes)" to true,             // closing bracket
    )

    @Test fun edges() {
        for ((before, want) in table)
            assertEquals("before = [$before]", want, Spacing.leadSpace(before))
    }

    /** Negative control: the old rule (space after any non-space) must fail
     *  on the cases the tester reported, or this test proves nothing. */
    @Test fun oldRuleFailsHere() {
        val old = { b: String -> b.isNotEmpty() && !b.last().isWhitespace() }
        val reported = listOf("typography (", "say '")
        for (b in reported)
            assertEquals("old rule on [$b]", true, old(b) && !Spacing.leadSpace(b))
    }
}
