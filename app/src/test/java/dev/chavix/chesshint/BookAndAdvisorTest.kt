package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookAndAdvisorTest {
    private fun mv(b: CharArray, uci: String) = Chess.applyMove(b, Chess.parseMove(uci)!!, Chess.parsePromotion(uci))
    private fun play(vararg moves: String): CharArray {
        var b = Chess.startBoard()
        for (m in moves) b = mv(b, m)
        return b
    }
    private fun empty() = CharArray(64) { ' ' }
    private fun sq(name: String) = (name[1] - '1') * 8 + (name[0] - 'a')

    // ------------------------------------------------------------------ opening book

    @Test fun everyBookLineIsConsistent() {
        for (line in OpeningBook.lines) {
            var b = Chess.startBoard()
            for ((i, uci) in line.moves.withIndex()) {
                val m = Chess.parseMove(uci)
                assertNotNull("${line.id}: $uci", m)
                val piece = b[m!!.from]
                assertTrue("${line.id} move $i ($uci): empty origin", piece != ' ')
                assertEquals("${line.id} move $i ($uci): wrong side", i % 2 == 0, piece.isUpperCase())
                val target = b[m.to]
                assertTrue("${line.id} move $i ($uci): captures own piece", target == ' ' || target.isUpperCase() != piece.isUpperCase())
                b = mv(b, uci)
            }
        }
    }

    @Test fun bookFollowsTheLineAndLeavesOnDeviation() {
        val first = OpeningBook.next(Chess.startBoard(), true, true, null)!!
        assertEquals("kings", first.first.id); assertEquals("e2e4", first.second)
        assertEquals("f2f4", OpeningBook.next(play("e2e4", "e7e5"), true, true, null)!!.second)
        assertEquals("g1f3", OpeningBook.next(play("e2e4", "e7e5"), true, true, "evans")!!.second)
        assertEquals("d2d4", OpeningBook.next(play("e2e4", "c7c5"), true, true, null)!!.second) // Smith-Morra
        assertNull(OpeningBook.next(play("e2e4", "e7e6"), true, true, null))
        assertNull(OpeningBook.next(Chess.startBoard(), false, true, null))                     // not our turn
        assertNull(OpeningBook.next(Chess.startBoard(), true, true, "budapest"))                // line of the other color
    }

    @Test fun bookForBlack() {
        assertEquals("g8f6", OpeningBook.next(play("d2d4"), false, false, null)!!.second)
        assertEquals("d7d5", OpeningBook.next(play("d2d4"), false, false, "albin")!!.second)
        assertEquals("f7f5", OpeningBook.next(play("e2e4", "e7e5", "g1f3"), false, false, null)!!.second)
    }

    // ------------------------------------------------------------------ advisor with a fake engine

    private class Fake(
        val lines: List<Candidate> = emptyList(),
        val best: String? = null,
        val legal: (String) -> Boolean? = { true }
    ) : Analyser {
        var searches = 0
        var lastElo: Int? = null
        var lastMultiPv = 0
        override fun search(fen: String, movetimeMs: Int, multiPv: Int, elo: Int?): SearchResult? {
            searches++; lastElo = elo; lastMultiPv = multiPv
            return SearchResult(best, lines)
        }
        override fun hasLegalMoves(fen: String): Boolean? = legal(fen)
    }

    @Test fun normalModeUsesTheEnginesBestMove() {
        val e = Fake(best = "g1f3")
        val a = Advisor(e).advise(Chess.startBoard(), true, true, Config(mode = Mode.NORMAL))!!
        assertEquals("g1f3", a.uci); assertNull(e.lastElo); assertEquals(1, e.lastMultiPv)
    }

    @Test fun eloModePassesTheStrengthLimit() {
        val e = Fake(best = "d2d4")
        val a = Advisor(e).advise(Chess.startBoard(), true, true, Config(mode = Mode.ELO, elo = 1600))!!
        assertEquals("d2d4", a.uci); assertEquals(1600, e.lastElo); assertEquals(1, e.lastMultiPv)
    }

    @Test fun engineFailureGivesNoAdvice() {
        for (mode in Mode.values()) {
            val e = object : Analyser {
                override fun search(fen: String, movetimeMs: Int, multiPv: Int, elo: Int?): SearchResult? = null
                override fun hasLegalMoves(fen: String): Boolean? = null
            }
            // Gambit would answer from the book without an engine, so use a position outside every line.
            val cfg = Config(mode = mode, strategyIndex = 0)
            assertNull(mode.name, Advisor(e).advise(play("a2a3", "a7a6"), true, true, cfg))
        }
    }

    @Test fun playerModeChoosesByStyle() {
        val b = play("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5")
        val lines = listOf(Candidate("b2b4", -10), Candidate("c2c3", 25), Candidate("e1g1", 20), Candidate("d2d3", 22))
        val tal = Personas.all.indexOfFirst { it.id == "tal" }
        val a = Advisor(Fake(lines = lines, best = "c2c3")).advise(b, true, true, Config(mode = Mode.PLAYER, personaIndex = tal))!!
        assertEquals("b2b4", a.uci)
        assertTrue(a.note.contains("Tal"))
    }

    @Test fun gambitUsesTheBookWithoutTheEngine() {
        val gambit = Strategies.all.indexOfFirst { it.kind == StrategyKind.GAMBIT }
        val e = Fake()
        val a = Advisor(e).advise(Chess.startBoard(), true, true, Config(mode = Mode.STRATEGY, strategyIndex = gambit))!!
        assertEquals("e2e4", a.uci); assertEquals(0, e.searches); assertTrue(a.note.contains("Gambito"))
    }

    @Test fun gambitFallsBackToTheEngineOffBook() {
        val gambit = Strategies.all.indexOfFirst { it.kind == StrategyKind.GAMBIT }
        val e = Fake(lines = listOf(Candidate("g1f3", 20), Candidate("d2d4", 15)), best = "g1f3")
        val a = Advisor(e).advise(play("a2a3", "a7a6"), true, true, Config(mode = Mode.STRATEGY, strategyIndex = gambit))
        assertNotNull(a); assertEquals(1, e.searches)
    }

    @Test fun stalemateHunterTakesAnImmediateStalemateWhenWorse() {
        val st = Strategies.all.indexOfFirst { it.kind == StrategyKind.STALEMATE }
        val b = Chess.startBoard()
        val stalemating = mv(b, "e2e4")
        val fenAfter = Chess.toFen(stalemating, false)
        val e = Fake(lines = listOf(Candidate("g1f3", 60), Candidate("e2e4", 30)), best = "g1f3",
            legal = { fen -> if (fen == fenAfter) false else true })
        val a = Advisor(e).advise(b, true, true, Config(mode = Mode.STRATEGY, strategyIndex = st))!!
        assertEquals("e2e4", a.uci); assertTrue(a.note.contains("Ahoga"))
    }

    @Test fun stalemateModeFallsBackToTheBestDefense() {
        val st = Strategies.all.indexOfFirst { it.kind == StrategyKind.STALEMATE }
        val e = Fake(lines = listOf(Candidate("g1f3", 60), Candidate("e2e4", 30)), best = "g1f3")
        val a = Advisor(e).advise(Chess.startBoard(), true, true, Config(mode = Mode.STRATEGY, strategyIndex = st))!!
        assertEquals("g1f3", a.uci); assertTrue(a.note.contains("defensa"))
    }

    @Test fun whenWinningTheAdvisorAvoidsStalematingByAccident() {
        val st = Strategies.all.indexOfFirst { it.kind == StrategyKind.STALEMATE }
        val b = empty(); b[sq("g1")] = 'K'; b[sq("c1")] = 'Q'; b[sq("h8")] = 'k'
        val first = mv(b, "c1d1")
        val fenFirst = Chess.toFen(first, false)
        val e = Fake(lines = listOf(Candidate("c1d1", 400), Candidate("c1b1", 395)), best = "c1d1",
            legal = { fen -> fen != fenFirst })
        val a = Advisor(e).advise(b, true, true, Config(mode = Mode.STRATEGY, strategyIndex = st))!!
        assertEquals("c1b1", a.uci)
        assertTrue(Advisor(e).givesStalemate(b, true, "c1d1"))
        assertFalse(Advisor(e).givesStalemate(b, true, "c1b1"))
    }

    @Test fun aCheckIsNeverAStalemate() {
        val b = empty(); b[sq("g1")] = 'K'; b[sq("c1")] = 'Q'; b[sq("h8")] = 'k'
        val e = Fake(legal = { false })              // even if the engine says "no moves"...
        assertFalse(Advisor(e).givesStalemate(b, true, "c1h6")) // ...Qh6 gives check along the h-file, so it is never a stalemate
    }

    // ------------------------------------------------------------------ UCI parsing

    @Test fun parsesInfoLines() {
        val a = Uci.parseInfo("info depth 20 seldepth 28 multipv 2 score cp -15 nodes 123 nps 1000 time 500 pv e7e5 g1f3")!!
        assertEquals(2, a.multipv); assertEquals(-15, a.cp); assertEquals("e7e5", a.move); assertEquals(20, a.depth); assertFalse(a.bound)
        val m = Uci.parseInfo("info depth 12 multipv 1 score mate 3 nodes 1 pv d1h5")!!
        assertEquals(Uci.MATE - 3, m.cp)
        val mated = Uci.parseInfo("info depth 12 multipv 1 score mate -2 nodes 1 pv d1h5")!!
        assertEquals(-Uci.MATE + 2, mated.cp)
        assertTrue(Uci.parseInfo("info depth 5 multipv 1 score cp 30 lowerbound pv e2e4")!!.bound)
        assertNull(Uci.parseInfo("info string NNUE evaluation using nn-abc.nnue"))
        assertNull(Uci.parseInfo("info depth 1 currmove e2e4 currmovenumber 1"))
        assertNull(Uci.parseInfo("bestmove e2e4 ponder e7e5"))
    }

    @Test fun configDescribesTheActiveSection() {
        assertEquals("Normal: mejor jugada", Config().describe())
        assertEquals("ELO 2200", Config(mode = Mode.ELO, elo = 2200).describe())
        assertTrue(Config(mode = Mode.PLAYER, personaIndex = 2).describe().contains("Hikaru"))
        assertTrue(Config(mode = Mode.STRATEGY, strategyIndex = 99).describe().isNotEmpty()) // index is clamped
    }
}
