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

    /** Learns templates from the starting position. Returns null on success, otherwise the error text. */
    fun learn(px: IntArray, side: Int, whiteAtBottom: Boolean): String? {
        val fresh = ArrayList<Sample>()
        var emptyMax = 0f
        var pieceMin = Float.MAX_VALUE
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val idx = Chess.cellToIndex(col, row, whiteAtBottom)
                val expected = Chess.startPieceAt(idx % 8, idx / 8)
                val v = extract(px, side, col, row)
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
            return "no se separan casillas vacías de piezas (vacía max=%.3f, pieza min=%.3f): revisa el recuadro del tablero y que sea la posición inicial".format(emptyMax, pieceMin)
        }
        samples.clear()
        samples.addAll(fresh)
        emptyThreshold = (emptyMax + pieceMin) / 2f
        return null
    }

    /** Reads the whole board. Result uses [Chess] indexing. */
    fun readBoard(px: IntArray, side: Int, whiteAtBottom: Boolean): CharArray {
        val board = CharArray(64) { ' ' }
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                board[Chess.cellToIndex(col, row, whiteAtBottom)] = classify(extract(px, side, col, row))
            }
        }
        return board
    }

    private fun classify(v: FloatArray): Char {
        if (energy(v) < emptyThreshold) return ' '
        var best = ' '
        var bestD = Float.MAX_VALUE
        for (s in samples) {
            var d = 0f
            for (i in v.indices) {
                val t = v[i] - s.v[i]
                d += t * t
            }
            if (d < bestD) { bestD = d; best = s.label }
        }
        return best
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
        const val G = 16
        const val INSET = 0.08f
        private const val MAGIC = 0x43483031 // "CH01"
    }
}
