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
 *
 * Each square is described by the piece's SILHOUETTE, not by its pixel values: the outline of a piece has strong
 * edges on any background, while squares (light, dark, last-move yellow, red check glow, legal-move dots) are
 * smooth. So the region enclosed by strong edges is the piece, whatever square color it stands on. The feature
 * is that silhouette plus the absolute gray inside it (white pieces are bright, black ones dark).
 */
class Recognizer {
    private class Sample(val label: Char, val v: FloatArray)

    private val samples = ArrayList<Sample>()
    private var emptyThreshold = Float.NaN

    val isReady: Boolean get() = samples.isNotEmpty() && !emptyThreshold.isNaN()

    private fun gray(c: Int): Int =
        (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 151 + (c and 255) * 28) shr 8

    /** How much of the square is covered by a piece (mean of the silhouette half of the feature). */
    private fun energy(v: FloatArray): Float {
        var s = 0f
        for (i in 0 until G * G) s += v[i]
        return s / (G * G)
    }

    /** Mean signed brightness of the piece (second half of the feature): white pieces positive, black negative. */
    private fun brightness(v: FloatArray): Float {
        var s = 0f
        for (i in G * G until 2 * G * G) s += v[i]
        return s / (G * G)
    }

    /** [px] holds side*side ARGB pixels of the board; (col,row) is the grid cell, row 0 at the top. */
    fun extract(px: IntArray, side: Int, col: Int, row: Int): FloatArray {
        val cell = side / 8f
        val inset = INSET * cell // keeps a sliver of the neighbouring square out of the edge detector
        val x0 = col * cell + inset
        val y0 = row * cell + inset
        val span = cell - 2f * inset

        // 1. the square as a W x W gray image (box average)
        val g = FloatArray(W * W)
        for (j in 0 until W) {
            val iy0 = (y0 + span * j / W).toInt().coerceIn(0, side - 1)
            val iy1 = maxOf(iy0 + 1, (y0 + span * (j + 1) / W).toInt()).coerceAtMost(side)
            for (i in 0 until W) {
                val ix0 = (x0 + span * i / W).toInt().coerceIn(0, side - 1)
                val ix1 = maxOf(ix0 + 1, (x0 + span * (i + 1) / W).toInt()).coerceAtMost(side)
                var sum = 0
                var n = 0
                for (y in iy0 until iy1) for (x in ix0 until ix1) { sum += gray(px[y * side + x]); n++ }
                g[j * W + i] = if (n > 0) sum.toFloat() / n else 0f
            }
        }

        val mask = silhouette(g)

        // 2. G x G blocks: silhouette coverage and mean gray inside it
        val out = FloatArray(2 * G * G)
        val f = W / G
        for (by in 0 until G) {
            for (bx in 0 until G) {
                var cover = 0
                var gsum = 0f
                for (y in by * f until (by + 1) * f) for (x in bx * f until (bx + 1) * f) {
                    if (mask[y * W + x]) { cover++; gsum += g[y * W + x] }
                }
                val frac = cover.toFloat() / (f * f)
                out[by * G + bx] = frac
                out[G * G + by * G + bx] = if (cover > 0) frac * (gsum / cover / 255f - 0.5f) else 0f
            }
        }
        return out
    }

    /**
     * Pixels enclosed by strong edges (outline included), keeping only the biggest connected blob. Flat or softly
     * shaded areas connected to the border of the square count as background, so highlights, glows and dots do not
     * count, and neither do the small coordinate letters Chess.com prints in the corner squares.
     */
    private fun silhouette(g: FloatArray): BooleanArray {
        val n = W * W
        val edge = BooleanArray(n)
        for (y in 0 until W) {
            for (x in 0 until W) {
                val gx = if (x in 1..W - 2) (g[y * W + x + 1] - g[y * W + x - 1]) / 2f else 0f
                val gy = if (y in 1..W - 2) (g[(y + 1) * W + x] - g[(y - 1) * W + x]) / 2f else 0f
                edge[y * W + x] = gx * gx + gy * gy > EDGE_GRADIENT * EDGE_GRADIENT
            }
        }
        val wall = edge.copyOf() // edges thickened by one pixel so small gaps in an outline are closed
        for (y in 0 until W) for (x in 0 until W) if (edge[y * W + x]) {
            if (x > 0) wall[y * W + x - 1] = true
            if (x < W - 1) wall[y * W + x + 1] = true
            if (y > 0) wall[(y - 1) * W + x] = true
            if (y < W - 1) wall[(y + 1) * W + x] = true
        }

        val stack = IntArray(n)
        var sp = 0
        val outside = BooleanArray(n)
        fun seed(i: Int) { if (!wall[i] && !outside[i]) { outside[i] = true; stack[sp++] = i } }
        for (k in 0 until W) { seed(k); seed((W - 1) * W + k); seed(k * W); seed(k * W + W - 1) }
        while (sp > 0) {
            val i = stack[--sp]
            val x = i % W
            val y = i / W
            if (x > 0) seed(i - 1)
            if (x < W - 1) seed(i + 1)
            if (y > 0) seed(i - W)
            if (y < W - 1) seed(i + W)
        }

        // biggest 8-connected blob of "not outside"
        val label = IntArray(n)
        var best = 0
        var bestSize = 0
        var next = 0
        for (start in 0 until n) {
            if (outside[start] || label[start] != 0) continue
            next++
            var size = 0
            label[start] = next
            stack[sp++] = start
            while (sp > 0) {
                val i = stack[--sp]
                size++
                val x = i % W
                val y = i / W
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx < 0 || ny < 0 || nx >= W || ny >= W) continue
                    val j = ny * W + nx
                    if (!outside[j] && label[j] == 0) { label[j] = next; stack[sp++] = j }
                }
            }
            if (size > bestSize) { bestSize = size; best = next }
        }
        return BooleanArray(n) { best != 0 && label[it] == best }
    }

    /** [whiteAtBottom] is the orientation actually used; [autoDetected] tells whether the picture decided it. */
    class LearnResult(val error: String?, val whiteAtBottom: Boolean, val autoDetected: Boolean)

    /**
     * Learns templates from the starting position. The orientation is read from the picture (white pieces are
     * brighter than black ones, so the bright side of the board is White); [hint] is used only when that is unclear.
     */
    fun learn(px: IntArray, side: Int, hint: Boolean): LearnResult {
        val feats = Array(64) { extract(px, side, it % 8, it / 8) } // screen cell (col = i % 8, row = i / 8)
        var top = 0f
        var bottom = 0f
        for (col in 0 until 8) {
            top += brightness(feats[col]) + brightness(feats[8 + col])
            bottom += brightness(feats[48 + col]) + brightness(feats[56 + col])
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
                    val v = FloatArray(2 * G * G) { input.readFloat() }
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
        /** Working resolution of one square for the silhouette (a multiple of [G]). */
        const val W = 48
        /** Margin of the square that is ignored. */
        const val INSET = 0.04f
        /** Gray-level step per pixel (on the W x W image) that counts as an edge. */
        const val EDGE_GRADIENT = 20f
        private const val MAGIC = 0x43483032 // "CH02": features changed, old template files are refused
    }
}
