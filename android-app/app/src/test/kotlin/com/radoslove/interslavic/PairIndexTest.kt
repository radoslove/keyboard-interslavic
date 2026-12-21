package com.radoslove.interslavic

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.random.Random

/**
 * The (first key, last key) index (261206) must change WHICH entries PASS 1
 * visits, never which word wins. Same lists, same gates, same scoring
 * functions: the decode with the index and the old walk over every word of the
 * start keys have to return the same words in the same order, with the same
 * scores.
 *
 * The scoring functions are not geometry here, only a deterministic hash of
 * the folded word, so the test does not depend on a path: what it checks is
 * the candidate set and its order, which is all the index can change.
 */
class PairIndexTest {

    private fun load(lang: String): List<Pair<String, Int>> =
        File("src/main/assets/main_$lang.combined").readLines(Charsets.UTF_8).mapNotNull { line ->
            val s = line.trim()
            if (!s.startsWith("word=")) return@mapNotNull null
            val fi = s.indexOf(",f=")
            if (fi <= 5) null else s.substring(5, fi) to (s.substring(fi + 3).toIntOrNull() ?: 0)
        }

    private fun score(folded: String, salt: Int): Double {
        val h = (folded.hashCode() * 31 + salt).toLong() and 0xffffffL
        // About a third rejected, as geometry does with words that miss the path.
        return if (h % 3 == 0L) Double.NEGATIVE_INFINITY else -(h % 4000) / 10.0
    }

    private fun check(lang: String, digraphs: Boolean = false, rounds: Int = 300) {
        Dictionary.useForTest(lang, load(lang))
        Dictionary.digraphKeys = digraphs
        Dictionary.buildIndexForTest()
        val letters = "abcdefghijklmnopqrstuvwxyz" + when (lang) {
            "de" -> "äöü"; else -> ""
        }
        val rnd = Random(261206)
        var compared = 0
        // German `Menü` drawn as `menue`: the end gate takes `e` for a word
        // ending in an umlaut. Random end sets almost never hit that, so every
        // start key is also tried with the end `e` alone.
        val targeted = if (lang == "de") letters.length else 0
        repeat(rounds + targeted) { round ->
            fun pick(n: Int) = (1..n).map { letters[rnd.nextInt(letters.length)] }.toSet()
            val first = if (round >= rounds) setOf(letters[round - rounds]) else pick(1 + rnd.nextInt(3))
            val last = if (round >= rounds) setOf('e') else if (round % 10 == 0) emptySet() else pick(1 + rnd.nextInt(3))
            val soft = if (round >= rounds || round % 2 == 0) emptySet() else pick(1 + rnd.nextInt(4))
            val maxLen = if (round >= rounds) 20 else 4 + rnd.nextInt(14)
            fun run(pairs: Boolean, scan: Boolean = false): Pair<List<String>, List<Double>> {
                Dictionary.usePairIndex = pairs
                Dictionary.forceScan = scan
                val scores = ArrayList<Double>()
                val words = Dictionary.decodeSwipeGeo(first, last, maxLen, 6,
                    coarse = { if (round >= rounds && it.last() in "äöü") 0.0 else score(it, 1) },
                    fine = { if (round >= rounds && it.last() in "äöü") 0.0 else score(it, 2) },
                    softLastKeys = soft, softLastPen = 20.0, scoresOut = scores)
                return words to scores
            }
            val old = run(false)
            val new = run(true)
            assertEquals("$lang first=$first last=$last soft=$soft maxLen=$maxLen", old, new)
            // 261221: before the index is built (cold start) the list is walked
            // instead; it has to give the very same words and scores.
            val scanned = run(true, scan = true)
            Dictionary.forceScan = false
            assertEquals("scan $lang first=$first last=$last soft=$soft maxLen=$maxLen", new, scanned)
            if (old.first.isNotEmpty()) compared++
        }
        Dictionary.usePairIndex = true
        Dictionary.digraphKeys = false
        // A test where every decode came back empty would prove nothing.
        assert(compared > rounds / 3) { "$lang: only $compared of $rounds decodes found anything" }
        println("$lang: $compared of $rounds decodes non-empty, identical")
    }

    @Test fun polish() = check("pl")
    @Test fun czech() = check("cs")
    @Test fun german() = check("de")      // umlaut routes and the `ue` ending
    @Test fun spanish() = check("es")     // `ñ` over `n`
    @Test fun serbian() = check("sr", digraphs = true)   // lj nj dž on their own keys
}
