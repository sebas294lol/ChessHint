package dev.chavix.chesshint

/**
 * Picks among the engine's best lines by style. The engine decides what is *sound* (the tolerance window keeps the
 * choice within a few centipawns of the best line); the style only breaks the tie between sound moves.
 */
object MoveChooser {
    private const val LOSS_WEIGHT = 1.2f
    private const val WINNING_CP = 300
    private const val WINNING_TOLERANCE_CAP = 50
    private const val MATED_CP = Uci.MATE - 1000

    /** Candidates in the order the style prefers them (best first); empty when [cands] is empty. */
    fun rank(board: CharArray, whiteToMove: Boolean, cands: List<Candidate>, style: Style): List<Candidate> {
        if (cands.isEmpty()) return emptyList()
        val best = cands.maxOf { it.cp }
        // A forced mate for us is always taken as is.
        if (best >= MATED_CP) return cands.filter { it.cp == best } + cands.filter { it.cp != best }.sortedByDescending { it.cp }

        // When already winning clearly, do not let the style throw the advantage away.
        val tolerance = if (best >= WINNING_CP) minOf(style.tolerance, WINNING_TOLERANCE_CAP) else style.tolerance
        val eligible = cands.filter { c ->
            best - c.cp <= tolerance && (c.cp > -MATED_CP || best <= -MATED_CP) // never walk into a mate if avoidable
        }
        val pool = if (eligible.isEmpty()) listOf(cands.maxByOrNull { it.cp }!!) else eligible

        val scored = pool.map { c ->
            val f = MoveFeatures.of(board, whiteToMove, c.uci) ?: MoveFeatures.NONE
            val loss = (best - c.cp).coerceAtLeast(0).toFloat() / maxOf(1, tolerance)
            c to (style.weights.score(f) - LOSS_WEIGHT * loss)
        }
        val ordered = scored.sortedWith(compareByDescending<Pair<Candidate, Float>> { it.second }.thenByDescending { it.first.cp })
            .map { it.first }
        return ordered + cands.filter { c -> ordered.none { it.uci == c.uci } }.sortedByDescending { it.cp }
    }

    fun choose(board: CharArray, whiteToMove: Boolean, cands: List<Candidate>, style: Style): Candidate? =
        rank(board, whiteToMove, cands, style).firstOrNull()
}
