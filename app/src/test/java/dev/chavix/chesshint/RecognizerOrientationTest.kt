package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognizerOrientationTest {
    private val side = 400

    /** Paints [board] (Chess indexing) as a synthetic screen crop: checkerboard, white pieces bright, black dark. */
    private fun render(board: CharArray, whiteAtBottom: Boolean, tint: (Int, Int) -> Int = { _, _ -> 0 }): IntArray {
        val px = IntArray(side * side)
        val cell = side / 8
        for (row in 0 until 8) for (col in 0 until 8) {
            val light = (row + col) % 2 == 0
            val bg = (if (light) 205 else 125) + tint(col, row)
            for (y in 0 until cell) for (x in 0 until cell) px[(row * cell + y) * side + col * cell + x] = gray(bg)
            val piece = board[Chess.cellToIndex(col, row, whiteAtBottom)]
            if (piece == ' ') continue
            val (w, h) = when (piece.lowercaseChar()) {
                'k' -> 26 to 36; 'q' -> 20 to 28; 'r' -> 14 to 22; 'b' -> 10 to 34; 'n' -> 32 to 14; else -> 12 to 12
            }
            val c = if (piece.isUpperCase()) gray(245) else gray(15)
            val x0 = col * cell + (cell - w) / 2
            val y0 = row * cell + (cell - h) / 2
            // like the real sprites: a dark outline around the fill, so the silhouette has strong edges on any square
            val o = gray(60)
            for (y in -2 until h + 2) for (x in -2 until w + 2) px[(y0 + y) * side + x0 + x] = o
            for (y in 0 until h) for (x in 0 until w) px[(y0 + y) * side + x0 + x] = c
        }
        return px
    }

    private fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    @Test fun orientationIsReadFromThePicture() {
        for (white in listOf(true, false)) {
            val r = Recognizer()
            // The hint is deliberately the wrong one: the picture must win.
            val res = r.learn(render(Chess.startBoard(), white), side, !white)
            assertNull(res.error)
            assertEquals(white, res.whiteAtBottom)
            assertTrue(res.autoDetected)
            val read = r.readBoard(render(Chess.startBoard(), white), side, res.whiteAtBottom)
            assertEquals(String(Chess.startBoard()), String(read))
        }
    }

    @Test fun readsAPositionAfterAMove() {
        val r = Recognizer()
        r.learn(render(Chess.startBoard(), true), side, true)
        val moved = Chess.applyMove(Chess.startBoard(), Chess.parseMove("e2e4")!!)
        val read = r.readBoard(render(moved, true), side, true, Chess.startBoard())
        assertEquals(String(moved), String(read))
        assertNull(Chess.validate(read))
    }

    @Test fun piecesAreReadOnAnySquareColorOrHighlight() {
        val r = Recognizer()
        r.learn(render(Chess.startBoard(), true), side, true)
        // a middlegame-like position where the pieces stand on squares of the other color and some squares glow
        var b = Chess.startBoard()
        for (m in listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "g8f6", "e1g1", "f6e4")) b = Chess.applyMove(b, Chess.parseMove(m)!!)
        val glow = { col: Int, row: Int -> if ((col + row) % 3 == 0) 45 else if (col == row) -30 else 0 }
        val read = r.readBoard(render(b, true, glow), side, true)
        assertEquals(String(b), String(read))
    }

    @Test fun gambitIdOfTheOtherColorBecomesAutomatic() {
        assertEquals("evans", Config(gambitId = "evans").normalized(true).gambitId)
        assertNull(Config(gambitId = "evans").normalized(false).gambitId)
        assertNull(Config(gambitId = null).normalized(true).gambitId)
    }
}
