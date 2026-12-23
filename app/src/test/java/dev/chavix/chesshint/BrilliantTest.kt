package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrilliantTest {
    /** Piece placement part of a FEN (rank 8 first) to the app's board (index 0 = a1). */
    private fun fen(placement: String): CharArray {
        val b = CharArray(64) { ' ' }
        for ((i, rank) in placement.split('/').withIndex()) {
            var file = 0
            for (ch in rank) { if (ch.isDigit()) file += ch.digitToInt() else { b[(7 - i) * 8 + file] = ch; file++ } }
        }
        return b
    }

    private fun sq(name: String) = (name[1] - '1') * 8 + (name[0] - 'a')

    // White bishop on c4 can take the pawn on h7. With the black king on g8 it is defended.
    private val defended = "6k1/7p/8/8/2B5/8/8/4K3"
    private val loose = "8/7p/8/8/2B5/8/8/4K2k"

    @Test fun exchangeCountsTheRecapture() {
        assertEquals(-2, Brilliant.exchange(fen(defended), sq("c4"), sq("h7")))
        assertEquals(1, Brilliant.exchange(fen(loose), sq("c4"), sq("h7")))
    }

    @Test fun evenTradeIsNotASacrifice() {
        // knight takes a knight that a pawn defends: 3 - 3 = 0
        assertEquals(0, Brilliant.exchange(fen("4k3/8/2p5/3n4/8/4N3/8/4K3"), sq("e3"), sq("d5")))
    }

    @Test fun xrayBehindTheCapturerIsCounted() {
        // Rook takes a pawn defended by a rook, but a second white rook stands behind: the exchange pays off.
        val b = fen("3r2k1/3p4/8/8/8/8/3R4/3RK3")
        // Rd2xd7 Rxd7 Rxd7: white wins pawn + rook for a rook = +1
        assertEquals(1, Brilliant.exchange(b, sq("d2"), sq("d7")))
    }

    private fun lines(vararg p: Pair<String, Int>) = p.map { Candidate(it.first, it.second) }

    @Test fun aSoundSacrificeIsBrilliant() {
        val b = fen(defended)
        val f = Brilliant.find(b, true, lines("c4h7" to 30, "e1e2" to 35, "e1d1" to 20))
        // c4h7 is within 40 cp of the best (35) and costs 2 points
        assertNotNull(f)
        assertEquals("c4h7", f!!.uci)
        assertEquals(2, f.sacrificed)
        assertTrue(f.describe().contains("BRILLANTE"))
    }

    @Test fun aSacrificeThatThrowsAwayEvaluationIsNot() {
        assertNull(Brilliant.find(fen(defended), true, lines("c4h7" to -20, "e1e2" to 60)))
    }

    @Test fun aLosingSacrificeIsNot() {
        assertNull(Brilliant.find(fen(defended), true, lines("c4h7" to -100, "e1e2" to -90)))
    }

    @Test fun nothingIsBrilliantWhenAlreadyWinning() {
        // material: white is a queen up
        assertNull(Brilliant.find(fen("6k1/7p/8/8/2B5/8/8/3QK3"), true, lines("c4h7" to 30, "e1e2" to 30)))
        // evaluation already huge (no mate)
        assertNull(Brilliant.find(fen(defended), true, lines("c4h7" to 900, "e1e2" to 900)))
    }

    @Test fun aSacrificeLeadingToMateInAnEvenGameIsBrilliant() {
        val mate = Uci.MATE - 3
        assertNotNull(Brilliant.find(fen(defended), true, lines("c4h7" to mate, "e1e2" to 10)))
    }

    @Test fun kingMovesAndFreeCapturesAreNeverBrilliant() {
        assertNull(Brilliant.find(fen(loose), true, lines("c4h7" to 30, "e1e2" to 30)))
        assertNull(Brilliant.find(fen(defended), true, lines("e1e2" to 30)))
    }

    private class Fake(val l: List<Candidate>, val best: String) : Analyser {
        var multiPv = 0
        override fun search(fen: String, movetimeMs: Int, multiPv: Int, elo: Int?): SearchResult? {
            this.multiPv = multiPv
            return SearchResult(best, l)
        }
        override fun hasLegalMoves(fen: String): Boolean? = true
    }

    @Test fun hunterModeReportsTheBrilliantMoveOrFallsBack() {
        val cfg = Config(mode = Mode.BRILLIANT)
        val b = fen(defended)
        val hit = Advisor(Fake(lines("c4h7" to 30, "e1e2" to 35), "e1e2")).advise(b, true, true, cfg)!!
        assertEquals("c4h7", hit.uci)
        assertTrue(hit.brilliant)
        val miss = Advisor(Fake(lines("e1e2" to 35, "e1d1" to 20), "e1e2")).advise(b, true, true, cfg)!!
        assertEquals("e1e2", miss.uci)
        assertFalse(miss.brilliant)
        assertTrue(miss.note.contains("Sin brillante"))
        val e = Fake(lines("e1e2" to 35), "e1e2")
        Advisor(e).advise(b, true, true, cfg)
        assertEquals(Brilliant.MULTI_PV, e.multiPv)
    }

    @Test fun normalModesNeverMarkAMoveAsBrilliant() {
        val a = Advisor(Fake(emptyList(), "e1e2")).advise(fen(defended), true, true, Config(mode = Mode.NORMAL))!!
        assertFalse(a.brilliant)
        assertEquals("Cazador de brillantes", Config(mode = Mode.BRILLIANT).describe())
    }
}
