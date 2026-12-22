package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnAndCastlingTest {
    private fun mv(b: CharArray, uci: String) = Chess.applyMove(b, Chess.parseMove(uci)!!, Chess.parsePromotion(uci))

    @Test fun turnFollowsWhoLanded() {
        val s = Chess.startBoard()
        val e4 = mv(s, "e2e4")
        assertFalse(Chess.nextTurn(s, e4, true))                       // white moved -> black to move
        assertTrue(Chess.nextTurn(e4, mv(e4, "e7e5"), false))          // black moved -> white to move
        assertTrue(Chess.nextTurn(s, mv(e4, "e7e5"), true))            // two plies between frames: still white
        assertFalse(Chess.nextTurn(s, s, true))                        // nothing landed: guess a flip
    }

    @Test fun castlingRightsAreLostForever() {
        var rights = "KQkq"
        val s = Chess.startBoard()
        rights = Chess.updateCastling(rights, s)
        assertEquals("KQkq", rights)
        val rookOut = mv(s, "h1h3") // not legal in chess but enough to move the rook away
        rights = Chess.updateCastling(rights, rookOut)
        assertEquals("Qkq", rights)
        rights = Chess.updateCastling(rights, mv(mv(rookOut, "h3h1"), "e2e4")) // rook comes back later: the right stays lost
        assertEquals("Qkq", rights)
        assertEquals("KQkq", Chess.updateCastling(rights, s))      // a new game restores everything
        assertTrue(Chess.toFen(s, true, "Qk").contains(" w Qk - "))
        assertTrue(Chess.toFen(s, true, "").contains(" w - - "))
    }
}
