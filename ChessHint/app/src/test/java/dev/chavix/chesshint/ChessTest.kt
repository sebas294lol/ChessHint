package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChessTest {
    private fun startBoard() = CharArray(64) { Chess.startPieceAt(it % 8, it / 8) }

    @Test fun startFen() {
        assertEquals(
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
            Chess.toFen(startBoard(), true)
        )
    }

    @Test fun startPositionIsValid() = assertNull(Chess.validate(startBoard()))

    @Test fun missingKingIsInvalid() {
        val b = startBoard(); b[4] = ' '
        assertNotNull(Chess.validate(b))
    }

    @Test fun cellMappingRoundTrips() {
        for (bottom in listOf(true, false)) for (i in 0 until 64) {
            val (c, r) = Chess.indexToCell(i, bottom)
            assertEquals(i, Chess.cellToIndex(c, r, bottom))
        }
    }

    @Test fun whiteAtBottomPutsA1BottomLeft() {
        assertEquals(0, Chess.cellToIndex(0, 7, true))
        assertEquals(63, Chess.cellToIndex(0, 7, false))
    }

    @Test fun parseMove() {
        assertEquals(Move(12, 28), Chess.parseMove("e2e4"))
        assertNull(Chess.parseMove("(none)"))
    }
}
