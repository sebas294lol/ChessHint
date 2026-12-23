package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO

/**
 * Uses a real Chess.com screenshot (vs bot, white at the bottom, last move highlighted, king in check),
 * cropped to the board: 4k2r/p5pp/8/npb2P2/4q3/8/PPPP1K1P/R1B4R.
 */
class RealBoardTest {
    private val fen = "4k2r/p5pp/8/npb2P2/4q3/8/PPPP1K1P/R1B4R"

    private fun load(): Pair<IntArray, Int> {
        val img = ImageIO.read(javaClass.getResourceAsStream("/real_board.png"))
        val side = minOf(img.width, img.height)
        val px = IntArray(side * side)
        for (y in 0 until side) for (x in 0 until side) px[y * side + x] = img.getRGB(x, y)
        return px to side
    }

    private fun labels(): CharArray {
        val out = CharArray(64) { ' ' }
        var i = 0
        for (rank in fen.split('/')) for (ch in rank) { if (ch.isDigit()) i += ch.digitToInt() else out[i++] = ch }
        return out
    }

    private fun d2(a: FloatArray, b: FloatArray): Float {
        var s = 0f
        for (i in a.indices) { val d = a[i] - b[i]; s += d * d }
        return s
    }

    private fun energy(v: FloatArray): Float {
        var s = 0f
        for (i in 0 until Recognizer.G * Recognizer.G) s += v[i]
        return s / (Recognizer.G * Recognizer.G)
    }

    @Test fun everyPieceMatchesItsOwnKindOnAnySquareColor() {
        val (px, side) = load()
        val lab = labels()
        val feats = Array(64) { Recognizer().extract(px, side, it % 8, it / 8) }
        for (i in 0 until 64) {
            if (lab[i] == ' ') continue
            var best = -1
            var bestD = Float.MAX_VALUE
            for (j in 0 until 64) {
                if (j == i || lab[j] == ' ') continue
                val d = d2(feats[i], feats[j])
                if (d < bestD) { bestD = d; best = j }
            }
            // every kind that appears at least twice must find its own kind first (kings, queens appear once)
            val twice = lab.count { it == lab[i] } >= 2
            if (twice) assertEquals("square $i (${lab[i]}) nearest is ${lab[best]}", lab[i], lab[best])
        }
    }

    @Test fun emptySquaresStayBelowPieces() {
        val (px, side) = load()
        val lab = labels()
        var emptyMax = 0f
        var pieceMin = Float.MAX_VALUE
        for (i in 0 until 64) {
            val e = energy(Recognizer().extract(px, side, i % 8, i / 8))
            if (lab[i] == ' ') emptyMax = maxOf(emptyMax, e) else pieceMin = minOf(pieceMin, e)
        }
        assertTrue("empty max $emptyMax must be well under piece min $pieceMin", emptyMax * 3f < pieceMin)
    }
}
