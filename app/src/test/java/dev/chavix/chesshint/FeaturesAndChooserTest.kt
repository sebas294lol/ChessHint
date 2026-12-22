package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeaturesAndChooserTest {
    private fun mv(b: CharArray, uci: String) = Chess.applyMove(b, Chess.parseMove(uci)!!, Chess.parsePromotion(uci))
    private fun play(vararg moves: String): CharArray {
        var b = Chess.startBoard()
        for (m in moves) b = mv(b, m)
        return b
    }
    private fun sq(name: String) = (name[1] - '1') * 8 + (name[0] - 'a')

    @Test fun quietPawnPush() {
        val f = MoveFeatures.of(Chess.startBoard(), true, "e2e4")!!
        assertEquals(1f, f.pawnPush, 0f); assertEquals(1f, f.quiet, 0f)
        assertEquals(0f, f.capture, 0f); assertEquals(0f, f.check, 0f); assertEquals(0f, f.castle, 0f)
    }

    @Test fun wrongSideOrEmptySquareGivesNull() {
        assertNull(MoveFeatures.of(Chess.startBoard(), true, "e7e5"))
        assertNull(MoveFeatures.of(Chess.startBoard(), true, "e4e5"))
        assertNull(MoveFeatures.of(Chess.startBoard(), true, "zz"))
    }

    @Test fun captureTradeAndSacrificeFlags() {
        val f = MoveFeatures.of(play("e2e4", "d7d5"), true, "e4d5")!!
        assertEquals(1f / 9f, f.capture, 1e-6f)
        assertEquals(1f, f.trade, 0f)       // the queen on d8 can recapture the pawn
        assertEquals(1f, f.sacrifice, 0f)   // and nothing defends d5
    }

    @Test fun checkDevelopmentAndCentralizing() {
        val check = MoveFeatures.of(play("e2e4", "f7f6"), true, "d1h5")!!
        assertEquals(1f, check.check, 0f)
        val dev = MoveFeatures.of(Chess.startBoard(), true, "g1f3")!!
        assertEquals(1f, dev.development, 0f)
        assertTrue(dev.centralize > 0f)
    }

    @Test fun castlingAndKingWalk() {
        val b = CharArray(64) { ' ' }
        b[sq("e1")] = 'K'; b[sq("h1")] = 'R'; b[sq("e8")] = 'k'
        assertEquals(1f, MoveFeatures.of(b, true, "e1g1")!!.castle, 0f)
        assertEquals(0f, MoveFeatures.of(b, true, "e1g1")!!.kingWalk, 0f)
        assertEquals(1f, MoveFeatures.of(b, true, "e1e2")!!.kingWalk, 0f)
    }

    @Test fun styleFollowsItsWeightsInsideTheTolerance() {
        val b = play("e2e4", "d7d5")
        val cands = listOf(Candidate("e4d5", 20), Candidate("g1f3", 25), Candidate("b1c3", 22))
        val capturer = Style(20, Weights(capture = 5f))
        assertEquals("e4d5", MoveChooser.choose(b, true, cands, capturer)!!.uci)
        val strict = Style(3, Weights(capture = 5f))
        assertEquals("g1f3", MoveChooser.choose(b, true, cands, strict)!!.uci) // exd5 is 5 cp worse than the best
    }

    @Test fun mateIsTakenAndMatedLinesAreAvoided() {
        val b = Chess.startBoard()
        val mate = listOf(Candidate("e2e4", 50), Candidate("g1f3", Uci.MATE - 3))
        assertEquals("g1f3", MoveChooser.choose(b, true, mate, Style(500, Weights(quiet = 9f)))!!.uci)
        val losing = listOf(Candidate("e2e4", -Uci.MATE + 2), Candidate("g1f3", -300))
        assertEquals("g1f3", MoveChooser.choose(b, true, losing, Style(1000, Weights(pawnPush = 9f)))!!.uci)
    }

    @Test fun clearAdvantageCapsTheStyleTolerance() {
        val b = Chess.startBoard()
        val cands = listOf(Candidate("g1f3", 500), Candidate("e2e4", 420))
        val wild = Style(130, Weights(pawnPush = 9f))
        assertEquals("g1f3", MoveChooser.choose(b, true, cands, wild)!!.uci)
    }

    @Test fun everyPersonaAndStrategyReturnsAMove() {
        val b = Chess.startBoard()
        val cands = listOf(Candidate("e2e4", 30), Candidate("d2d4", 28), Candidate("g1f3", 25), Candidate("c2c4", 20))
        for (p in Personas.all) assertNotNull(p.name, MoveChooser.choose(b, true, cands, p.style))
        for (s in Strategies.all) assertNotNull(s.name, MoveChooser.choose(b, true, cands, s.style))
        assertEquals(0, MoveChooser.rank(b, true, emptyList(), Personas.all[0].style).size)
    }

    @Test fun differentPersonasCanDisagree() {
        // After 1.e4 e5 2.Nf3 Nc6 3.Bc4 Bc5 a sacrificial style and a quiet style should not rank everything alike.
        val b = play("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5")
        val cands = listOf(
            Candidate("b2b4", -10),   // Evans-like pawn sacrifice
            Candidate("c2c3", 25),
            Candidate("e1g1", 20),
            Candidate("d2d3", 22)
        )
        val tal = MoveChooser.choose(b, true, cands, Personas.all.first { it.id == "tal" }.style)!!.uci
        val karpov = MoveChooser.choose(b, true, cands, Personas.all.first { it.id == "karpov" }.style)!!.uci
        assertEquals("b2b4", tal)
        assertTrue(karpov != "b2b4")
    }
}
