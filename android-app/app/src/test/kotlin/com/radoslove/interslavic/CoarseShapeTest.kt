package com.radoslove.interslavic

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * CoarseShape must give the SAME Double as the code it replaced (261206), bit
 * for bit, or glides decode differently. The three functions below are
 * verbatim copies of KeyboardView's idealRoute / resamplePath / shapeDist as
 * they stood before the change - the reference.
 */
class CoarseShapeTest {

    private fun idealRoute(folded: String, centers: Map<Char, FloatArray>): List<FloatArray>? {
        val seq = ArrayList<FloatArray>(folded.length)
        for (c in folded) seq.add(centers[c] ?: return null)
        return if (seq.size < 2) null else seq
    }

    private fun resamplePath(pts: List<FloatArray>, n: Int): List<FloatArray>? {
        if (pts.size < 2) return null
        val cum = FloatArray(pts.size)
        for (i in 1 until pts.size) {
            val dx = pts[i][0] - pts[i - 1][0]; val dy = pts[i][1] - pts[i - 1][1]
            cum[i] = cum[i - 1] + sqrt(dx * dx + dy * dy)
        }
        val total = cum[pts.size - 1]
        val out = ArrayList<FloatArray>(n)
        if (total <= 0f) {
            for (k in 0 until n) out.add(floatArrayOf(pts[0][0], pts[0][1]))
            return out
        }
        val step = total / (n - 1)
        var j = 0
        for (k in 0 until n) {
            val t = k * step
            while (j < pts.size - 2 && cum[j + 1] < t) j++
            val seg = cum[j + 1] - cum[j]
            val f = if (seg <= 0f) 0f else (t - cum[j]) / seg
            out.add(floatArrayOf(
                pts[j][0] + (pts[j + 1][0] - pts[j][0]) * f,
                pts[j][1] + (pts[j + 1][1] - pts[j][1]) * f,
            ))
        }
        return out
    }

    private fun shapeDist(a: List<FloatArray>, b: List<FloatArray>): Double {
        var s = 0.0
        for (i in a.indices) {
            val dx = a[i][0] - b[i][0]; val dy = a[i][1] - b[i][1]
            s += sqrt(dx * dx + dy * dy)
        }
        return s / a.size
    }

    private fun reference(folded: String, centers: Map<Char, FloatArray>, trail: List<FloatArray>): Double {
        val ideal = idealRoute(folded, centers) ?: return Double.NEGATIVE_INFINITY
        val rp = resamplePath(ideal, trail.size) ?: return Double.NEGATIVE_INFINITY
        return -shapeDist(trail, rp)
    }

    @Test fun identicalToTheOldRoute() {
        val rnd = Random(261206)
        // A QWERTY-like grid plus letters outside a-z (own keys, internal Latin).
        val letters = "qwertyuiopasdfghjklzxcvbnmäöüñåøæŝĝ"
        var compared = 0
        repeat(200) {
            val centers = HashMap<Char, FloatArray>()
            for ((i, c) in letters.withIndex()) {
                centers[c] = floatArrayOf(50f + (i % 11) * 98.3f + rnd.nextFloat() * 3, 230f + (i / 11) * 154.7f)
            }
            if (rnd.nextInt(4) == 0) centers.remove(letters[rnd.nextInt(letters.length)])   // a missing key
            for (n in intArrayOf(8, 32)) {
                val trail = List(n) { floatArrayOf(rnd.nextFloat() * 1080f, 200f + rnd.nextFloat() * 700f) }
                val shape = CoarseShape(centers, trail)
                repeat(60) {
                    val len = 1 + rnd.nextInt(16)
                    // Doubled letters (zero-length segments) and one-letter words included.
                    val w = buildString { repeat(len) { append(letters[rnd.nextInt(if (rnd.nextInt(5) == 0) letters.length else 26)]) } }
                    val w2 = if (rnd.nextInt(6) == 0) w.substring(0, 1).repeat(len) else w
                    val want = reference(w2, centers, trail)
                    val got = shape.score(w2)
                    assertEquals("word=$w2 n=$n", java.lang.Double.doubleToRawLongBits(want), java.lang.Double.doubleToRawLongBits(got))
                    compared++
                }
            }
        }
        println("CoarseShape: $compared scores bit-identical")
    }
}
