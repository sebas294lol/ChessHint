package dev.chavix.chesshint

/**
 * "Brilliant move" detector. A move is reported as brilliant when it is
 *  1. a real sacrifice: the moved piece lands where the opponent wins at least [MIN_SACRIFICE] points of material
 *     by capturing it (static exchange on the landing square),
 *  2. still sound: the engine rates it within [MAX_LOSS_CP] of its best line and not worse than [MIN_CP],
 *  3. not pointless: we were not already clearly winning (material lead of a rook or more, or an evaluation above
 *     [ALREADY_WON_CP]).
 * This follows the public idea of a brilliant move (a good piece sacrifice), but it is NOT Chess.com's own
 * classification: their engine settings and thresholds are not public, so results can differ.
 */
object Brilliant {
    const val MULTI_PV = 10
    const val MIN_SACRIFICE = 2
    const val MAX_LOSS_CP = 40
    const val MIN_CP = -60
    const val ALREADY_WON_CP = 700
    const val ALREADY_WON_MATERIAL = 5
    private const val MATE_ZONE = Uci.MATE - 1000
    private const val KING_VALUE = 100

    class Find(val uci: String, val sacrificed: Int, val cp: Int, val lossCp: Int) {
        fun describe(): String {
            val what = "\uD83D\uDC8E \u00A1BRILLANTE! Sacrificas $sacrificed punto${if (sacrificed == 1) "" else "s"} de material"
            val eval = if (cp >= MATE_ZONE) "y el motor ve mate forzado" else "y el motor lo mantiene a ${lossCp} cp de la mejor"
            return "$what $eval"
        }
    }

    private fun value(c: Char): Int = if (c.lowercaseChar() == 'k') KING_VALUE else Chess.pieceValue(c)

    /** Material of [white] minus material of the other side (pawn 1, minor 3, rook 5, queen 9). */
    fun materialLead(board: CharArray, white: Boolean): Int {
        var s = 0
        for (c in board) if (c != ' ' && c.lowercaseChar() != 'k') s += if (c.isUpperCase() == white) Chess.pieceValue(c) else -Chess.pieceValue(c)
        return s
    }

    /**
     * Static exchange of moving the piece on [from] to [to]: material the mover ends up with (positive) or loses
     * (negative) if both sides keep capturing on [to] with their cheapest piece and stop when it stops paying.
     * Pins and promotions are ignored; en passant is treated as an empty landing square.
     */
    fun exchange(board: CharArray, from: Int, to: Int): Int {
        val b = board.copyOf()
        val mover = b[from]
        if (mover == ' ') return 0
        val side = mover.isUpperCase()
        val gain = IntArray(40)
        gain[0] = if (b[to] == ' ') 0 else value(b[to])
        b[to] = mover
        b[from] = ' '
        var standing = value(mover)
        var turn = !side
        var d = 0
        while (d < 38) {
            var from2 = -1
            var cheapest = Int.MAX_VALUE
            for (sq in Chess.attackers(b, to, turn)) {
                val v = value(b[sq])
                if (v < cheapest) { cheapest = v; from2 = sq }
            }
            if (from2 < 0) break
            d++
            gain[d] = standing - gain[d - 1]
            standing = cheapest
            b[to] = b[from2]
            b[from2] = ' '
            turn = !turn
        }
        while (d > 0) {
            gain[d - 1] = -maxOf(-gain[d - 1], gain[d])
            d--
        }
        return gain[0]
    }

    /** The best brilliant move among [cands] (engine lines, [Candidate.cp] from the mover's side), or null. */
    fun find(board: CharArray, white: Boolean, cands: List<Candidate>): Find? {
        if (cands.isEmpty()) return null
        val best = cands.maxOf { it.cp }
        if (materialLead(board, white) >= ALREADY_WON_MATERIAL) return null
        if (best in ALREADY_WON_CP until MATE_ZONE) return null
        var found: Find? = null
        for (c in cands) {
            val loss = best - c.cp
            if (loss > MAX_LOSS_CP || c.cp < MIN_CP) continue
            val mv = Chess.parseMove(c.uci) ?: continue
            val piece = board[mv.from]
            if (piece == ' ' || piece.isUpperCase() != white || piece.lowercaseChar() == 'k') continue
            val lost = -exchange(board, mv.from, mv.to)
            if (lost < MIN_SACRIFICE) continue
            val cur = found
            if (cur == null || c.cp > cur.cp || (c.cp == cur.cp && lost > cur.sacrificed)) found = Find(c.uci, lost, c.cp, loss)
        }
        return found
    }
}
