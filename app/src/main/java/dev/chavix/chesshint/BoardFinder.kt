package dev.chavix.chesshint

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Finds the chessboard in a full-screen frame by looking for an 8x8 alternating two-tone grid.
 *
 * For every square it samples near the four corners (where pieces rarely reach), takes the median, and scores how
 * far apart the two square parities are while each parity stays uniform. Coarse search with loose corner insets,
 * then a strict-inset refinement whose result is the centre of the best-scoring plateau (sub-4px alignment on
 * synthetic boards). Meant for phone portrait layouts where the board spans at least 80% of the screen width.
 * The algorithm was only checked on synthetic images, never on a real Chess.com screen.
 */
object BoardFinder {
    const val MIN_SCORE = 10f
    private const val COARSE_STEP = 8
    private const val MIN_SIDE_FRACTION = 0.8f
    private const val OVERSCAN = 12 // a board flush with the screen edge may legitimately poke out by a few px

    private fun gray(c: Int): Int =
        (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 151 + (c and 255) * 28) shr 8

    /** Higher is better. [px] holds ARGB pixels with row length [stride]; the frame is w x h. */
    fun score(px: IntArray, stride: Int, w: Int, h: Int, left: Int, top: Int, side: Int, inset: Float): Float {
        if (side < 64 || left < -OVERSCAN || top < -OVERSCAN ||
            left + side > w + OVERSCAN || top + side > h + OVERSCAN
        ) return 0f
        val cell = side / 8f
        val g = IntArray(4)
        val sum = FloatArray(2)
        val sq = FloatArray(2)
        val lo = inset
        val hi = 1f - inset
        for (r in 0 until 8) {
            for (c in 0 until 8) {
                val x0 = left + c * cell
                val y0 = top + r * cell
                val xa = (x0 + lo * cell).toInt().coerceIn(0, w - 1)
                val xb = (x0 + hi * cell).toInt().coerceIn(0, w - 1)
                val ya = (y0 + lo * cell).toInt().coerceIn(0, h - 1)
                val yb = (y0 + hi * cell).toInt().coerceIn(0, h - 1)
                g[0] = gray(px[ya * stride + xa])
                g[1] = gray(px[ya * stride + xb])
                g[2] = gray(px[yb * stride + xa])
                g[3] = gray(px[yb * stride + xb])
                g.sort()
                val v = (g[1] + g[2]) / 2f
                val p = (c + r) and 1
                sum[p] += v
                sq[p] += v * v
            }
        }
        val m0 = sum[0] / 32f
        val m1 = sum[1] / 32f
        val s0 = sqrt(max(0f, sq[0] / 32f - m0 * m0))
        val s1 = sqrt(max(0f, sq[1] / 32f - m1 * m1))
        return abs(m0 - m1) - 1.5f * (s0 + s1)
    }

    /** Returns the board rectangle in frame pixels, or null when no checkerboard-like region is found. */
    fun find(px: IntArray, stride: Int, w: Int, h: Int): BoardRect? {
        var best: BoardRect? = null
        var bestScore = MIN_SCORE
        val minSide = (w * MIN_SIDE_FRACTION).toInt()
        var side = min(w, h)
        while (side >= minSide) {
            var left = 0
            while (left + side <= w) {
                var top = 0
                while (top + side <= h) {
                    val s = score(px, stride, w, h, left, top, side, 0.12f)
                    if (s > bestScore) { bestScore = s; best = BoardRect(left, top, side) }
                    top += COARSE_STEP
                }
                left += COARSE_STEP
            }
            side -= COARSE_STEP
        }
        val coarse = best ?: return null

        // Refinement 1: strict inset, step 4 over +-24.
        var cur = coarse
        var curScore = score(px, stride, w, h, cur.left, cur.top, cur.side, 0.03f)
        for (ds in -24..24 step 4) for (dl in -24..24 step 4) for (dt in -24..24 step 4) {
            val s = score(px, stride, w, h, coarse.left + dl, coarse.top + dt, coarse.side + ds, 0.03f)
            if (s > curScore) { curScore = s; cur = BoardRect(coarse.left + dl, coarse.top + dt, coarse.side + ds) }
        }

        // Refinement 2: step 1 over +-10, then the centre of the plateau (candidates within 1.0 of the max).
        val cands = ArrayList<IntArray>()
        val scores = ArrayList<Float>()
        var maxScore = -Float.MAX_VALUE
        for (ds in -10..10) for (dl in -10..10) for (dt in -10..10) {
            val l = cur.left + dl; val t = cur.top + dt; val sd = cur.side + ds
            val s = score(px, stride, w, h, l, t, sd, 0.03f)
            cands.add(intArrayOf(l, t, sd)); scores.add(s)
            if (s > maxScore) maxScore = s
        }
        var n = 0; var sl = 0L; var st = 0L; var ss = 0L
        for (i in cands.indices) {
            if (scores[i] >= maxScore - 1f) {
                n++; sl += cands[i][0]; st += cands[i][1]; ss += cands[i][2]
            }
        }
        if (n == 0) return null
        val left = max(0, Math.round(sl.toDouble() / n).toInt())
        val top = max(0, Math.round(st.toDouble() / n).toInt())
        val sideOut = min(Math.round(ss.toDouble() / n).toInt(), min(w - left, h - top))
        return if (sideOut >= 64) BoardRect(left, top, sideOut) else null
    }
}
