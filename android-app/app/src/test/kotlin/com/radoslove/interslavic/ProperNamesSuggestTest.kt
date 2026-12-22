package com.radoslove.interslavic

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A proper name kept with its capital in the list (`Warszawa`, `Oslo`, the
 * internal Latin `Moskva` of a Cyrillic list) must come up for the lowercase
 * prefix the keys type - which only happens when the language is in
 * [Lang.CASED] (261222: 14 more lists got their names). Negative control: the
 * same test with the language left out of CASED finds nothing.
 */
class ProperNamesSuggestTest {

    private fun load(lang: String): List<Pair<String, Int>> =
        File("src/main/assets/main_$lang.combined").readLines(Charsets.UTF_8).mapNotNull { line ->
            val s = line.trim()
            if (!s.startsWith("word=")) return@mapNotNull null
            val fi = s.indexOf(",f=")
            if (fi <= 5) null else s.substring(5, fi) to (s.substring(fi + 3).toIntOrNull() ?: 0)
        }

    private fun check(lang: String, prefix: String, name: String) {
        Dictionary.useForTest(lang, load(lang))
        Dictionary.buildIndexForTest()
        val got = Dictionary.suggest(prefix, 10, habit = false)   // the strip: SLOTS 12 minus the typed word and 'save'
        assertTrue("$lang `$prefix` -> $got, `$name` missing", name in got)
    }

    @Test fun polish() = check("pl", "warsz", "Warszawa")
    @Test fun norwegian() = check("nb", "osl", "Oslo")
    @Test fun italian() = check("it", "mila", "Milano")
    @Test fun czech() = check("cs", "prah", "Praha")
    @Test fun slovak() = check("sk", "bratisl", "Bratislava")
    @Test fun croatian() = check("hr", "zagre", "Zagreb")
    @Test fun russian() = check("ru", "moskv", "Moskva")
    @Test fun bulgarian() = check("bg", "sofi", "Sofiq")
}
