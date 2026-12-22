package dev.chavix.chesshint

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.abs

/**
 * Template-matching board reader.
 *
 * It does not know what the Chess.com pieces look like. It learns them from a screenshot of the starting
 * position (the user's board theme and piece set), so nothing about the app's artwork is hard-coded.
 * Each square is reduced to a 16x16 grid of (gray - background gray), where the background is the median of
 * the square's outer ring. That makes the feature mostly independent of light/dark squares and highlights.
 */
class Recognizer {
    private class Sample(val label: Char, val v: FloatArray)

    private val samples = ArrayList<Sample>()
    private var emptyThreshold = Float.NaN

    val isReady: Boolean get() = samples.isNotEmpty() && !emptyThreshold.isNaN()

    private fun gray(c: Int): Int =
        (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 151 + (c and 255) * 28) shr 8

    private fun energy(v: FloatArray): Float {
        var s = 0f
        for (x in v) s += abs(x)
        return s / v.size
    }

    /** [px] holds side*side ARGB pixels of the board; (col,row) is the grid cell, row 0 at the top. */
    fun extract(px: IntArray, side: Int, col: Int, row: Int): FloatArray {
        val cell = side / 8f
        val x0 = col * cell
        val y0 = row * cell

        fun at(x: Float, y: Float): Int {
            val ix = (x0 + x).toInt().coerceIn(0, side - 1)
            val iy = (y0 + y).toInt().coerceIn(0, side - 1)
            return gray(px[iy * side + ix])
        }

        val ring = IntArray(32)
        var n = 0
        val lo = 0.03f * cell
        val hi = 0.97f * cell
        for (k in 0 until 8) {
            val p = (0.04f + 0.92f * k / 7f) * cell
            ring[n++] = at(p, lo); ring[n++] = at(p, hi)
            ring[n++] = at(lo, p); ring[n++] = at(hi, p)
        }
        ring.sort()
        val bg = (ring[15] + ring[16]) / 2f

        val out = FloatArray(G * G)
        val start = INSET * cell
        val block = (1f - 2f * INSET) * cell / G
        val steps = maxOf(1, (block / 2f).toInt())
        for (gy in 0 until G) {
            for (gx in 0 until G) {
                var sum = 0
                for (sy in 0 until steps) {
                    for (sx in 0 until steps) {
                        sum += at(
                            start + gx * block + (sx + 0.5f) * block / steps,
                            start + gy * block + (sy + 0.5f) * block / steps
                        )
                    }
                }
                out[gy * G + gx] = (sum.toFloat() / (steps * steps) - bg) / 255f
            }
        }
        return out
    }

    /** [whiteAtBottom] is the orientation actually used; [autoDetected] tells whether the picture decided it. */
    class LearnResult(val error: String?, val whiteAtBottom: Boolean, val autoDetected: Boolean)

    private fun meanOf(v: FloatArray): Float {
        var s = 0f
        for (x in v) s += x
        return s / v.size
    }

    /**
     * Learns templates from the starting position. The orientation is read from the picture (white pieces are
     * brighter than black ones, so the bright side of the board is White); [hint] is used only when that is unclear.
     */
    fun learn(px: IntArray, side: Int, hint: Boolean): LearnResult {
        val feats = Array(64) { extract(px, side, it % 8, it / 8) } // screen cell (col = i % 8, row = i / 8)
        var top = 0f
        var bottom = 0f
        for (col in 0 until 8) {
            top += meanOf(feats[col]) + meanOf(feats[8 + col])
            bottom += meanOf(feats[48 + col]) + meanOf(feats[56 + col])
        }
        val diff = bottom - top
        val auto: Boolean? = when {
            diff > ORIENTATION_MIN -> true
            diff < -ORIENTATION_MIN -> false
            else -> null
        }
        val white = auto ?: hint

        val fresh = ArrayList<Sample>()
        var emptyMax = 0f
        var pieceMin = Float.MAX_VALUE
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val idx = Chess.cellToIndex(col, row, white)
                val expected = Chess.startPieceAt(idx % 8, idx / 8)
                val v = feats[row * 8 + col]
                val e = energy(v)
                if (expected == ' ') {
                    if (e > emptyMax) emptyMax = e
                } else {
                    if (e < pieceMin) pieceMin = e
                    fresh.add(Sample(expected, v))
                }
            }
        }
        if (emptyMax >= pieceMin * 0.8f) {
            val msg = "no se separan casillas vacías de piezas (vacía max=%.3f, pieza min=%.3f): revisa el recuadro del tablero y que sea la posición inicial".format(emptyMax, pieceMin)
            return LearnResult(msg, white, auto != null)
        }
        samples.clear()
        samples.addAll(fresh)
        emptyThreshold = (emptyMax + pieceMin) / 2f
        return LearnResult(null, white, auto != null)
    }

    /**
     * Reads the whole board. Result uses [Chess] indexing. Besides the nearest-template label of each square it
     * keeps the distance to the best template of every label, which [repair] uses to fix impossible readings
     * (a missing or duplicated king, pawns on the back ranks) instead of rejecting the whole frame.
     *
     * [prev] is the last trusted position. A piece changes into a different piece only when the new label is clearly
     * closer than the old one, so glows and highlights cannot flip a king into a queen in a single frame.
     */
    fun readBoard(px: IntArray, side: Int, whiteAtBottom: Boolean, prev: CharArray? = null): CharArray {
        val board = CharArray(64) { ' ' }
        val scores = arrayOfNulls<FloatArray>(64)
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val idx = Chess.cellToIndex(col, row, whiteAtBottom)
                val v = extract(px, side, col, row)
                if (energy(v) < emptyThreshold) continue
                val d = FloatArray(LABELS.length) { Float.MAX_VALUE }
                for (s in samples) {
                    var dist = 0f
                    for (i in v.indices) {
                        val t = v[i] - s.v[i]
                        dist += t * t
                    }
                    val li = LABELS.indexOf(s.label)
                    if (li >= 0 && dist < d[li]) d[li] = dist
                }
                scores[idx] = d
                board[idx] = bestLabel(d, white = null, excludeKing = false, excludePawn = false)
                if (prev != null && prev.size == 64) {
                    val p = prev[idx]
                    if (p != ' ' && board[idx] != p) {
                        val pi = LABELS.indexOf(p)
                        val li = LABELS.indexOf(board[idx])
                        if (pi >= 0 && li >= 0 && d[li] >= HYSTERESIS * d[pi]) board[idx] = p
                    }
                }
            }
        }
        repair(board, scores)
        return board
    }

    fun save(file: File) {
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeFloat(emptyThreshold)
            out.writeInt(samples.size)
            for (s in samples) {
                out.writeChar(s.label.code)
                for (x in s.v) out.writeFloat(x)
            }
        }
    }

    /** Returns true when a valid template file was loaded. */
    fun load(file: File): Boolean {
        if (!file.exists()) return false
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC) return false
                val thr = input.readFloat()
                val count = input.readInt()
                if (count !in 1..64) return false
                val loaded = ArrayList<Sample>(count)
                repeat(count) {
                    val label = input.readChar()
                    val v = FloatArray(G * G) { input.readFloat() }
                    loaded.add(Sample(label, v))
                }
                samples.clear(); samples.addAll(loaded); emptyThreshold = thr
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        /** Index order of the per-label distance arrays: white KQRBNP, then black kqrbnp. */
        const val LABELS = "KQRBNPkqrbnp"

        /** Label with the smallest distance, optionally restricted to one color and/or without kings or pawns. */
        fun bestLabel(d: FloatArray, white: Boolean?, excludeKing: Boolean, excludePawn: Boolean): Char {
            var best = ' '
            var bestD = Float.MAX_VALUE
            for (i in LABELS.indices) {
                val c = LABELS[i]
                if (white != null && c.isUpperCase() != white) continue
                if (excludeKing && (c == 'K' || c == 'k')) continue
                if (excludePawn && (c == 'P' || c == 'p')) continue
                if (d[i] < bestD) { bestD = d[i]; best = c }
            }
            return best
        }

        /**
         * Fixes readings that cannot happen in a real game, using the template distances: pawns on the first or last
         * rank become the closest non-pawn of their color; a missing king becomes the same-color piece that looks
         * most like a king (a king in check has a red glow that easily confuses the match); a duplicated king keeps
         * only the most king-like square. [scores] holds, per non-empty square, the distance to each label.
         */
        fun repair(board: CharArray, scores: Array<FloatArray?>) {
            for (i in 0 until 64) {
                val c = board[i]
                val d = scores[i] ?: continue
                if ((c == 'P' || c == 'p') && (i / 8 == 0 || i / 8 == 7)) {
                    board[i] = bestLabel(d, c.isUpperCase(), excludeKing = false, excludePawn = true)
                }
            }
            for (king in charArrayOf('K', 'k')) {
                val white = king == 'K'
                val ki = LABELS.indexOf(king)
                val kings = (0 until 64).filter { board[it] == king }
                if (kings.size > 1) {
                    val keep = kings.minByOrNull { scores[it]?.get(ki) ?: Float.MAX_VALUE }
                    for (sq in kings) {
                        val d = scores[sq] ?: continue
                        if (sq != keep) board[sq] = bestLabel(d, white, excludeKing = true, excludePawn = false)
                    }
                } else if (kings.isEmpty()) {
                    val cand = (0 until 64)
                        .filter { board[it] != ' ' && board[it].isUpperCase() == white && scores[it] != null }
                        .minByOrNull { scores[it]!![ki] }
                    if (cand != null) board[cand] = king
                }
            }
        }

        /** A new label must have under 60% of the old label's squared distance to replace it. */
        const val HYSTERESIS = 0.6f

        /** Sum of the mean brightness difference (bottom two rows minus top two rows) needed to trust the orientation. */
        const val ORIENTATION_MIN = 0.4f

        const val G = 16
        const val INSET = 0.08f
        private const val MAGIC = 0x43483031 // "CH01"
    }
}
