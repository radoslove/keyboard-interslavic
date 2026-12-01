package com.radoslove.interslavic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Glagolitic for the Cyrillic languages (261201): every letter and some
 *  real words go internal Latin -> Glagolitic -> back to the same Latin;
 *  no two letters of one language share a sign. */
class GlagCyrTest {

    private val alphabet = mapOf(
        Lang.RU to "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
        Lang.UK to "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя",
        Lang.BE to "абвгдеёжзійклмнопрстуўфхцчшыьэюя",
        Lang.BG to "абвгдежзийклмнопрстуфхцчшщъьюяѝ",
        Lang.MK to "абвгдѓежзѕијклљмнњопрстќуфхцчџш",
        Lang.SR to "абвгдђежзијклљмнњопрстћуфхцчџш",
    )
    private val words = mapOf(
        Lang.RU to listOf("объём", "Это", "ЩЁТКА", "мыло", "съезд"),
        Lang.UK to listOf("п'ять", "їжак", "Ґанок", "сім'я", "єдність"),
        Lang.BE to listOf("Беларусь", "воўк", "эра", "ім'я"),
        Lang.BG to listOf("щастие", "ъгъл", "ѝ", "Път"),
        Lang.MK to listOf("ѓавол", "ќерка", "ѕвезда", "илјада", "Љубов"),
        Lang.SR to listOf("Ђорђе", "ћерка", "Његош", "џеп", "Љубав"),
    )

    private fun roundTrip(lang: String, cyr: String) {
        val latin = Script.back(cyr, Script.Mode.CYRILLIC, lang)
        val glag = Script.convert(latin, Script.Mode.GLAGOLITIC, lang)
        assertTrue("$lang $cyr -> $glag has Cyrillic left",
            glag.none { it in 'Ѐ'..'ӿ' })
        assertEquals("$lang $cyr via $glag", latin, Script.back(glag, Script.Mode.GLAGOLITIC, lang))
        assertEquals("$lang $cyr back to Cyrillic", cyr,
            Script.convert(Script.back(glag, Script.Mode.GLAGOLITIC, lang), Script.Mode.CYRILLIC, lang))
    }

    @Test
    fun lettersRoundTrip() {
        for ((lang, abc) in alphabet) for (c in abc) {
            roundTrip(lang, c.toString())
            roundTrip(lang, c.uppercaseChar().toString())
        }
    }

    @Test
    fun wordsRoundTrip() {
        for ((lang, ws) in words) for (w in ws) roundTrip(lang, w)
    }

    @Test
    fun oneSignPerLetter() {
        for ((lang, abc) in alphabet) {
            val signs = abc.map { Script.convert(Script.back(it.toString(), Script.Mode.CYRILLIC, lang), Script.Mode.GLAGOLITIC, lang) }
            assertEquals("$lang signs unique", signs.size, signs.toSet().size)
        }
    }

    /** The whole shipped wordlist of [lang] through Glagolitic and back.
     *  Returns the forms that do not come back; no Latin may be left. */
    private fun wordlist(lang: String): Pair<Int, List<String>> {
        val f = java.io.File("src/main/assets/main_$lang.combined")
        val forms = f.readLines().mapNotNull { Regex("word=([^,]*),").find(it)?.groupValues?.get(1) }
        assertTrue("$lang wordlist read", forms.size > 1000)
        val bad = forms.filter {
            val g = Script.convert(it, Script.Mode.GLAGOLITIC, lang)
            assertTrue("$lang $it -> $g has Latin", g.none { c -> c in 'a'..'z' || c in 'A'..'Z' } || it.any { c -> c in "qwxQWX" })
            Script.back(g, Script.Mode.GLAGOLITIC, lang) != it
        }
        java.io.File(System.getProperty("java.io.tmpdir"), "glag_$lang.txt")
            .writeText("${forms.size} forms, ${bad.size} back wrong\n" + bad.take(60).joinToString("\n"))
        return forms.size to bad
    }

    /** Proto-Slavic: Ⱑ is ě and ja, told apart by the letter before it, as in
     *  Interslavic: ě at the start of a word (ěsti) reads back as ja. That and
     *  the one word with h are the only losses allowed. */
    @Test
    fun protoSlavicWordlistRoundTrip() {
        val (n, bad) = wordlist(Lang.SLA)
        val unexplained = bad.filter { 'h' !in it && !it.startsWith("ě") && !Regex("[^aeěiouyęǫqf]ja").containsMatchIn(it) }
        assertEquals("sla unexplained of $n: ${unexplained.take(10)}", emptyList<String>(), unexplained)
        assertTrue("sla losses ${bad.size}", bad.size < 400)
    }

    /** Czech: the same Ⱑ rule (ě after a consonant, ja elsewhere); w x q are
     *  foreign letters and read back as v ks k. */
    @Test
    fun czechWordlistRoundTrip() {
        val (n, bad) = wordlist(Lang.CS)
        val unexplained = bad.filter { w -> w.none { it in "wxqWXQ" } }
        assertTrue("cs unexplained ${unexplained.size} of $n: ${unexplained.take(10)}", unexplained.size * 1000 < n)
    }

    /** Slovak, Slovenian, Croatian, Bosnian: every form comes back, except
     *  the foreign w x q (read back as v ks k). */
    @Test
    fun latinSlavicWordlistsRoundTrip() {
        for (lang in listOf(Lang.SK, Lang.SL, Lang.HR, Lang.BS)) {
            val (n, bad) = wordlist(lang)
            val unexplained = bad.filter { w -> w.none { it in "wxqWXQ" } }
            assertEquals("$lang unexplained of $n: ${unexplained.take(10)}", emptyList<String>(), unexplained)
            assertTrue(lang, Script.Mode.GLAGOLITIC in Script.offered(lang))
        }
    }

    @Test
    fun offeredAsAddedAlphabet() {
        for (lang in alphabet.keys) {
            assertTrue(lang, Script.Mode.GLAGOLITIC in Script.offered(lang))
            assertTrue(lang, Script.offered(lang).first() != Script.Mode.GLAGOLITIC)
        }
    }
}
