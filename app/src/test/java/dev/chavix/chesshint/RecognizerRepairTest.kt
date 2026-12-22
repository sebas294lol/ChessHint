package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Test

class RecognizerRepairTest {
    private fun startBoard() = CharArray(64) { Chess.startPieceAt(it % 8, it / 8) }
    private fun idx(c: Char) = Recognizer.LABELS.indexOf(c)

    /** Every non-empty square gets distance 1 to its own label and 5 to everything else. */
    private fun scores(board: CharArray): Array<FloatArray?> = Array(64) { i ->
        if (board[i] == ' ') null else FloatArray(12) { 5f }.also { it[idx(board[i])] = 1f }
    }

    @Test fun missingBlackKingIsRecoveredFromTheMostKingLikeSquare() {
        val b = startBoard()
        b[60] = 'q' // black king (e8) misread as a queen, e.g. because of the red glow when in check
        val s = scores(b)
        s[60]!![idx('k')] = 1.5f
        s[59]!![idx('k')] = 4f
        Recognizer.repair(b, s)
        assertEquals('k', b[60])
        assertEquals('q', b[59])
        assertEquals(null, Chess.validate(b))
    }

    @Test fun duplicatedKingKeepsTheMostKingLike() {
        val b = startBoard()
        b[59] = 'k' // black queen misread as a king
        val s = scores(b)
        s[59]!![idx('k')] = 3f
        s[59]!![idx('q')] = 1f
        Recognizer.repair(b, s)
        assertEquals('k', b[60])
        assertEquals('q', b[59])
    }

    @Test fun pawnOnBackRankBecomesAPiece() {
        val b = startBoard()
        b[0] = 'P' // white rook a1 misread as a pawn
        val s = scores(b)
        s[0]!![idx('R')] = 1.2f
        Recognizer.repair(b, s)
        assertEquals('R', b[0])
    }
}
