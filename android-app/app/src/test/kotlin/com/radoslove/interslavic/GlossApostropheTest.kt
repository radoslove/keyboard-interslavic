package com.radoslove.interslavic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Owner 261210 (variant C): `'`, `’` and `ʼ` are one sign when a word is
 *  matched in the gloss of ✎ and in the cards of 🎓; nothing is rewritten. */
class GlossApostropheTest {
    // As Gloss.table stores it: keys with the plain apostrophe.
    private val uk = mapOf("з'ява" to "zjawa", "м'ясо" to "mięso")

    @Test fun threeApostrophesFindTheSameGloss() {
        for (w in listOf("з'ява", "з’ява", "зʼява"))
            assertEquals(w, "zjawa", Gloss.word(uk, w, Lang.UK, Lang.PL))
    }

    @Test fun noApostropheDoesNotMatch() {
        // Negative control: the fold must not drop the sign altogether.
        assertNull(Gloss.word(uk, "зява", Lang.UK, Lang.PL))
    }

    @Test fun typedSpellingIsKeptInTheText() {
        val ps = Gloss.pieces(uk, "м’ясо і хліб", Lang.UK, Lang.PL)
        assertEquals("mięso", ps[0].first)
        assertEquals(true, ps[0].second)
        assertEquals("хліб", ps.last().first)   // unknown: stays as typed
        assertEquals(false, ps.last().second)
    }

    @Test fun unknownWordWithApostropheFallsBackToItsParts() {
        val en = mapOf("don" to "don")
        val ws = Gloss.words("I don't", Lang.EN) { Gloss.word(en, it, Lang.EN, Lang.PL) != null }
        assertEquals(listOf(0 to "I", 2 to "don", 6 to "t"), ws)
    }

    @Test fun ukrainianWordIsNeverCut() {
        // 261210: `з'ява` must not come back as `з` + `ява` (= `Realitet` in nb).
        assertEquals(listOf(0 to "з'ява"), Gloss.words("з'ява", Lang.UK) { false })
    }

    @Test fun keyOnlyTouchesApostrophes() {
        assertEquals("м'ясо", Gloss.key("м’ясо"))
        assertEquals("м'ясо", Gloss.key("мʼясо"))
        assertEquals("dom", Gloss.key("dom"))
    }
}
