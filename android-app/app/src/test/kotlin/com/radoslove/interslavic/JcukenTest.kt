package com.radoslove.interslavic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ЙЦУКЕН (261201): the national grid, written in Cyrillic, turned into the
 *  internal Latin and back must give the same rows; every letter of the
 *  language is a key or a hold; no two keys share a letter. */
class JcukenTest {

    private val expected = mapOf(
        Lang.RU to listOf("йцукенгшщзх", "фывапролджэ", "ячсмитьбю"),
        Lang.UK to listOf("йцукенгшщзх", "фівапролджє", "ячсмитьбю"),
        Lang.BE to listOf("йцукенгшўзх", "фывапролджэ", "ячсмітьбю"),
    )
    private val alphabet = mapOf(
        Lang.RU to "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
        Lang.UK to "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя",
        Lang.BE to "абвгдеёжзійклмнопрстуўфхцчшыьэюя",
    )

    @Test
    fun rowsRoundTrip() {
        for ((lang, rows) in expected) {
            val internal = Layout.jcukenRows(lang)
            val back = internal.map { Script.convert(it, Script.Mode.CYRILLIC, lang) }
            assertEquals("$lang", rows, back)
            val keys = internal.joinToString("")
            assertEquals("$lang keys unique", keys.length, keys.toSet().size)
            assertEquals("$lang 11/11/9", listOf(11, 11, 9), internal.map { it.length })
        }
    }

    @Test
    fun everyLetterReachable() {
        for ((lang, abc) in alphabet) {
            val keys = Layout.jcukenKeys(lang)
            val held = Layout.jcukenHolds(lang).values.flatten().toSet()
            for (c in abc) {
                val i = Script.back(c.toString(), Script.Mode.CYRILLIC, lang)
                assertTrue("$lang $c ($i) is a key or a hold", i.single() in keys || i in held)
            }
        }
    }

    @Test
    fun heldFoldOntoTheirKey() {
        // Russian ъ folds onto ь, Ukrainian ґ onto г, ё onto е.
        val ru = Layout.jcukenFold(Lang.RU)
        assertEquals(Script.back("ь", Script.Mode.CYRILLIC, Lang.RU).single(), ru[Script.back("ъ", Script.Mode.CYRILLIC, Lang.RU).single()])
        val uk = Layout.jcukenFold(Lang.UK)
        assertEquals(Script.back("г", Script.Mode.CYRILLIC, Lang.UK).single(), uk[Script.back("ґ", Script.Mode.CYRILLIC, Lang.UK).single()])
    }
}
