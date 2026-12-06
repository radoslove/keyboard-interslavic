package com.radoslove.interslavic

import kotlin.math.sqrt

/**
 * The shape score of one candidate against the glide, without allocating
 * (261206, the Android half of iOS `SwipeDecoder.fit`).
 *
 * `KeyboardView.decodeScored` used to score each candidate as
 * `-shapeDist(trail, resamplePath(idealRoute(folded), n))`: a new list of key
 * centres, a new cumulative-length array and n new points for EVERY word that
 * passed the gates - thousands per Polish glide, and again every 80 ms of
 * preview. This does the same arithmetic, in the same order and in the same
 * Float/Double types, into buffers it keeps, so the numbers are bit-identical
 * (CoarseShapeTest) and only the garbage is gone.
 *
 * One instance per decode, used on the decoder thread only.
 */
internal class CoarseShape(centers: Map<Char, FloatArray>, private val trail: List<FloatArray>) {

    private val keys = CharArray(centers.size)
    private val kx = FloatArray(centers.size)
    private val ky = FloatArray(centers.size)
    private val n = trail.size
    private val tx = FloatArray(n) { trail[it][0] }
    private val ty = FloatArray(n) { trail[it][1] }
    private val rx = FloatArray(n)
    private val ry = FloatArray(n)
    private var px = FloatArray(32)
    private var py = FloatArray(32)
    private var cum = FloatArray(32)

    init {
        var i = 0
        for ((c, xy) in centers) { keys[i] = c; kx[i] = xy[0]; ky[i] = xy[1]; i++ }
    }

    /** Linear: a layout has ~30 keys, and a Char never gets boxed this way. */
    private fun key(c: Char): Int {
        for (i in keys.indices) if (keys[i] == c) return i
        return -1
    }

    /** `-shapeDist(trail, resamplePath(idealRoute(folded), trail.size))`,
     *  NEGATIVE_INFINITY where idealRoute or resamplePath gave null. */
    fun score(folded: String): Double {
        val len = folded.length
        if (len > px.size) { px = FloatArray(len * 2); py = FloatArray(len * 2); cum = FloatArray(len * 2) }
        for (i in 0 until len) {
            val k = key(folded[i])
            if (k < 0) return Double.NEGATIVE_INFINITY      // idealRoute: a letter with no key
            px[i] = kx[k]; py[i] = ky[k]
        }
        if (len < 2 || n < 2) return Double.NEGATIVE_INFINITY   // idealRoute / resamplePath: < 2 points
        // resamplePath, verbatim.
        cum[0] = 0f
        for (i in 1 until len) {
            val dx = px[i] - px[i - 1]; val dy = py[i] - py[i - 1]
            cum[i] = cum[i - 1] + sqrt(dx * dx + dy * dy)
        }
        val total = cum[len - 1]
        if (total <= 0f) {
            for (k in 0 until n) { rx[k] = px[0]; ry[k] = py[0] }
        } else {
            val step = total / (n - 1)
            var j = 0
            for (k in 0 until n) {
                val t = k * step
                while (j < len - 2 && cum[j + 1] < t) j++
                val seg = cum[j + 1] - cum[j]
                val f = if (seg <= 0f) 0f else (t - cum[j]) / seg
                rx[k] = px[j] + (px[j + 1] - px[j]) * f
                ry[k] = py[j] + (py[j + 1] - py[j]) * f
            }
        }
        // shapeDist(trail, ideal), verbatim.
        var s = 0.0
        for (i in 0 until n) {
            val dx = tx[i] - rx[i]; val dy = ty[i] - ry[i]
            s += sqrt(dx * dx + dy * dy)
        }
        return -(s / n)
    }
}
