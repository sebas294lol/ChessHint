package dev.chavix.chesshint

/**
 * Turns the position and the user's [Config] into one suggested move. Exactly one mode is active:
 * Normal (best move), ELO (engine strength limit), Strategy (book/style/stalemate logic) or Player (style).
 */
class Advisor(private val engine: Analyser) {
    class Advice(val uci: String, val note: String, val brilliant: Boolean = false)

    fun advise(board: CharArray, whiteToMove: Boolean, playerWhite: Boolean, config: Config, castling: String? = null): Advice? {
        val fen = Chess.toFen(board, whiteToMove, castling)
        return when (config.mode) {
            Mode.NORMAL -> plain(fen, config.analysisMs, null, "Mejor jugada")
            Mode.ELO -> plain(fen, config.analysisMs, config.elo, "ELO ${config.elo}")
            Mode.PLAYER -> {
                val p = config.persona
                styled(board, whiteToMove, fen, config.analysisMs, p.style, "Estilo ${p.name}", 6)
            }
            Mode.STRATEGY -> strategy(board, whiteToMove, playerWhite, fen, config)
            Mode.BRILLIANT -> hunter(board, whiteToMove, fen, config)
        }
    }

    /** Looks for a brilliant move (a sound sacrifice); without one it falls back to the engine's best move. */
    private fun hunter(board: CharArray, white: Boolean, fen: String, config: Config): Advice? {
        val res = engine.search(fen, config.analysisMs, Brilliant.MULTI_PV, null) ?: return null
        val cands = candidatesOf(res)
        if (cands.isEmpty()) return null
        val found = Brilliant.find(board, white, cands)
        if (found != null) return Advice(found.uci, found.describe(), brilliant = true)
        val best = res.best ?: cands.maxByOrNull { it.cp }!!.uci
        return Advice(best, "\uD83D\uDC8E Sin brillante en esta posici\u00F3n: mejor jugada")
    }

    private fun plain(fen: String, ms: Int, elo: Int?, label: String): Advice? {
        val best = engine.search(fen, ms, 1, elo)?.best ?: return null
        return Advice(best, label)
    }

    private fun strategy(board: CharArray, white: Boolean, playerWhite: Boolean, fen: String, config: Config): Advice? {
        val s = config.strategy
        return when (s.kind) {
            StrategyKind.GAMBIT -> {
                val book = OpeningBook.next(board, white, playerWhite, config.gambitId)
                if (book != null) return Advice(book.second, "Libro: ${book.first.name}")
                // Off book: sacrifices are welcome only while most pieces are still on the board.
                val style = if (Chess.materialNonPawn(board) >= 52) s.style else s.style.copy(tolerance = 50)
                styled(board, white, fen, config.analysisMs, style, "Gambito", 6)
            }
            StrategyKind.STALEMATE -> stalemate(board, white, fen, config, s)
            else -> styled(board, white, fen, config.analysisMs, s.style, s.name, 6)
        }
    }

    private fun candidatesOf(res: SearchResult): List<Candidate> =
        res.lines.ifEmpty { listOfNotNull(res.best?.let { Candidate(it, 0) }) }

    private fun styled(board: CharArray, white: Boolean, fen: String, ms: Int, style: Style, label: String, multiPv: Int): Advice? {
        val res = engine.search(fen, ms, multiPv, null) ?: return null
        val cands = candidatesOf(res)
        if (cands.isEmpty()) return null
        val ranked = MoveChooser.rank(board, white, cands, style)
        val bestCp = cands.maxOf { it.cp }
        return pickSafe(board, white, ranked, bestCp, label)
    }

    /**
     * First of [ranked] that does not stalemate the opponent by accident while we are clearly better. The engine is
     * asked only in thin endgames, where a stalemate is possible at all.
     */
    private fun pickSafe(board: CharArray, white: Boolean, ranked: List<Candidate>, bestCp: Int, label: String): Advice? {
        if (ranked.isEmpty()) return null
        val check = bestCp >= WINNING_CP && Chess.materialNonPawn(board) <= THIN_MATERIAL
        var tried = 0
        for (c in ranked) {
            if (check && tried < MAX_STALEMATE_CHECKS) {
                tried++
                if (givesStalemate(board, white, c.uci)) continue
            }
            return Advice(c.uci, describe(label, c, bestCp))
        }
        val first = ranked.first()
        return Advice(first.uci, describe(label, first, bestCp))
    }

    private fun describe(label: String, c: Candidate, bestCp: Int): String {
        val loss = bestCp - c.cp
        return if (loss >= 5 && bestCp < Uci.MATE - 1000) "$label (${-loss} cp frente a la mejor)" else label
    }

    private fun stalemate(board: CharArray, white: Boolean, fen: String, config: Config, s: Strategy): Advice? {
        val res = engine.search(fen, config.analysisMs, 12, null) ?: return null
        val cands = candidatesOf(res)
        if (cands.isEmpty()) return null
        val bestCp = cands.maxOf { it.cp }
        if (bestCp <= HUNT_BELOW_CP) {
            for (c in cands.sortedByDescending { it.cp }) {
                if (givesStalemate(board, white, c.uci)) return Advice(c.uci, "\u00A1Ahoga al rival! Tablas por rey ahogado")
            }
            val ranked = MoveChooser.rank(board, white, cands, s.style)
            val pick = ranked.first()
            return Advice(pick.uci, "Mejor defensa (no hay ahogado inmediato)")
        }
        val ranked = MoveChooser.rank(board, white, cands, s.style)
        return pickSafe(board, white, ranked, bestCp, "Ventaja: evito ahogar")
    }

    /** True when [uci] leaves the opponent without legal moves while not in check. */
    fun givesStalemate(board: CharArray, white: Boolean, uci: String): Boolean {
        val mv = Chess.parseMove(uci) ?: return false
        val after = Chess.applyMove(board, mv, Chess.parsePromotion(uci))
        if (Chess.inCheck(after, !white)) return false // checkmate or plain check, not stalemate
        val legal = engine.hasLegalMoves(Chess.toFen(after, !white)) ?: return false
        return !legal
    }

    companion object {
        private const val WINNING_CP = 150
        private const val HUNT_BELOW_CP = 100
        private const val THIN_MATERIAL = 20
        private const val MAX_STALEMATE_CHECKS = 4
    }
}
