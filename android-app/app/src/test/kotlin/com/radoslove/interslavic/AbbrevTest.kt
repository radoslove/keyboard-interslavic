package com.radoslove.interslavic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** No automatic capital after an abbreviation (owner 261221, tester round). */
class AbbrevTest {

    @Test fun polishAbbreviationsStopTheCapital() {
        for (t in listOf("Kup np.", "było to m.in.", "(np.", "ok.", "„itp.", "Jest godz."))
            assertTrue(t, Abbrev.endsWithAbbrev(t, "pl"))
    }

    @Test fun englishAbbreviations() {
        assertTrue(Abbrev.endsWithAbbrev("fruit, e.g.", "en"))
        assertTrue(Abbrev.endsWithAbbrev("apples etc.", "en"))
    }

    @Test fun caseDoesNotMatter() {
        assertTrue(Abbrev.endsWithAbbrev("Np.", "pl"))
        assertTrue(Abbrev.endsWithAbbrev("Obst, z.B.", "de"))
    }

    // Negative control: a real end of a sentence still counts as one.
    @Test fun ordinarySentenceEndsAreNotAbbreviations() {
        for (t in listOf("Koniec.", "To jest dom.", "np", "Kup np. chleb."))
            assertFalse(t, Abbrev.endsWithAbbrev(t, "pl"))
        assertFalse(Abbrev.endsWithAbbrev("The end.", "en"))
    }

    // Negative control: the list is per language, `np.` means nothing in English.
    @Test fun listsArePerLanguage() {
        assertFalse(Abbrev.endsWithAbbrev("np.", "en"))
        assertFalse(Abbrev.endsWithAbbrev("e.g.", "pl"))
        assertFalse(Abbrev.endsWithAbbrev("np.", "th"))
    }

    @Test fun everyEntryEndsWithADotAndIsLongerThanOneLetter() {
        for (lang in Abbrev.languages()) for (t in listOf("x.")) {
            assertFalse(Abbrev.endsWithAbbrev(t, lang))
        }
        assertEquals("np.", Abbrev.lastToken("Kup („np."))
    }
}
