package com.radoslove.interslavic

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Swearing is checked when a word is about to be shown, not at load (261210):
 *  it must still be hidden while the switch is off and shown once it is on. */
class SwearingHiddenTest {

    private val words = listOf("przejebane" to 132, "przejechane" to 100, "przejazd" to 90)
    private val pattern = Regex("^(?:prze)?(?:jeb)")

    @After fun reset() { Dictionary.vulgarOn = false }

    @Test fun hiddenWhenOff() {
        Dictionary.vulgarOn = false
        Dictionary.useForTest("pl", words, pattern)
        val got = Dictionary.suggest("przeje", 6)
        assertFalse("swearing shown while off: $got", "przejebane" in got)
        assertTrue("clean word missing: $got", "przejechane" in got)
    }

    @Test fun shownWhenOn() {
        Dictionary.vulgarOn = true
        Dictionary.useForTest("pl", words, pattern)
        assertTrue(Dictionary.suggest("przeje", 6).contains("przejebane"))
    }

    /** Negative control: without the pattern the word is NOT hidden, so the
     *  first test passes because of the check, not because of the list. */
    @Test fun noPatternNothingHidden() {
        Dictionary.vulgarOn = false
        Dictionary.useForTest("pl", words, null)
        assertTrue(Dictionary.suggest("przeje", 6).contains("przejebane"))
    }
}
