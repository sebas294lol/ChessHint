package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessLogicTest {
    private fun sq(name: String) = (name[1] - '1') * 8 + (name[0] - 'a')
    private fun mv(b: CharArray, uci: String) = Chess.applyMove(b, Chess.parseMove(uci)!!, Chess.parsePromotion(uci))
    private fun empty() = CharArray(64) { ' ' }

    @Test fun applyMovePlain() {
        val b = mv(Chess.startBoard(), "e2e4")
        assertEquals(' ', b[sq("e2")])
        assertEquals('P', b[sq("e4")])
    }

    @Test fun applyMoveCastlesBothWays() {
        val b = empty(); b[sq("e1")] = 'K'; b[sq("h1")] = 'R'; b[sq("a1")] = 'R'; b[sq("e8")] = 'k'
        val short = mv(b, "e1g1")
        assertEquals('K', short[sq("g1")]); assertEquals('R', short[sq("f1")]); assertEquals(' ', short[sq("h1")])
        val long = mv(b, "e1c1")
        assertEquals('K', long[sq("c1")]); assertEquals('R', long[sq("d1")]); assertEquals(' ', long[sq("a1")])
    }

    @Test fun applyMoveEnPassantRemovesThePawn() {
        val b = empty(); b[sq("e5")] = 'P'; b[sq("d5")] = 'p'; b[sq("e1")] = 'K'; b[sq("e8")] = 'k'
        val after = mv(b, "e5d6")
        assertEquals('P', after[sq("d6")]); assertEquals(' ', after[sq("d5")]); assertEquals(' ', after[sq("e5")])
    }

    @Test fun applyMovePromotion() {
        val b = empty(); b[sq("a7")] = 'P'; b[sq("h1")] = 'K'; b[sq("h8")] = 'k'
        assertEquals('Q', mv(b, "a7a8")[sq("a8")])
        assertEquals('N', mv(b, "a7a8n")[sq("a8")])
        val black = empty(); black[sq("b2")] = 'p'; black[sq("h1")] = 'K'; black[sq("h8")] = 'k'
        assertEquals('r', mv(black, "b2b1r")[sq("b1")])
    }

    @Test fun attacksFromTheStartPosition() {
        val b = Chess.startBoard()
        assertTrue(Chess.isAttacked(b, sq("e3"), true))   // pawns d2 and f2
        assertTrue(Chess.isAttacked(b, sq("f3"), true))   // knight g1, pawns e2 and g2
        assertTrue(Chess.isAttacked(b, sq("e6"), false))  // pawns d7 and f7
        assertFalse(Chess.isAttacked(b, sq("e4"), true))
        assertFalse(Chess.isAttacked(b, sq("e5"), false))
        assertTrue(Chess.isAttacked(b, sq("a2"), true))   // rook a1 (protects its pawn)
        assertFalse(Chess.isAttacked(b, sq("a3"), false))
    }

    @Test fun slidersStopAtTheFirstPiece() {
        val b = empty(); b[sq("a1")] = 'R'; b[sq("a4")] = 'p'; b[sq("a6")] = 'r'
        assertTrue(Chess.isAttacked(b, sq("a4"), true))   // the rook on a1 sees the pawn
        assertFalse(Chess.isAttacked(b, sq("a5"), true))  // a5 is hidden behind that pawn
        assertTrue(Chess.isAttacked(b, sq("a5"), false))  // the black rook on a6 is next to a5
    }

    @Test fun foolsMateIsCheck() {
        var b = Chess.startBoard()
        for (m in listOf("f2f3", "e7e5", "g2g4", "d8h4")) b = mv(b, m)
        assertTrue(Chess.inCheck(b, true))
        assertFalse(Chess.inCheck(b, false))
        assertEquals(sq("e1"), Chess.kingSquare(b, true))
    }

    @Test fun phaseAndPromotionParsing() {
        assertEquals(62, Chess.materialNonPawn(Chess.startBoard()))
        assertEquals('q', Chess.parsePromotion("e7e8q"))
        assertEquals('n', Chess.parsePromotion("e7e8N"))
        assertNull(Chess.parsePromotion("e2e4"))
    }

    @Test fun symbolsAndNames() {
        assertEquals("a1", Chess.squareName(0))
        assertEquals("h8", Chess.squareName(63))
        assertEquals("\u2658", Chess.symbol('N'))
        assertEquals("", Chess.symbol(' '))
    }
}
