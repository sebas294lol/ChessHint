package dev.chavix.chesshint

/**
 * Board model. Index = rank * 8 + file, rank 0 = White's first rank, file 0 = file "a".
 * Cell values: 'P','N','B','R','Q','K' (white), lowercase (black), ' ' (empty).
 * Everything here is pure so it can be unit-tested without a phone.
 */
data class Move(val from: Int, val to: Int)

object Chess {
    private const val WHITE_BACK = "RNBQKBNR"

    fun startPieceAt(file: Int, rank: Int): Char = when (rank) {
        0 -> WHITE_BACK[file]
        1 -> 'P'
        6 -> 'p'
        7 -> WHITE_BACK[file].lowercaseChar()
        else -> ' '
    }

    /** Maps an on-screen grid cell (row 0 = top of the screen) to a board index. */
    fun cellToIndex(col: Int, row: Int, whiteAtBottom: Boolean): Int {
        val file = if (whiteAtBottom) col else 7 - col
        val rank = if (whiteAtBottom) 7 - row else row
        return rank * 8 + file
    }

    /** Inverse of [cellToIndex]: returns (col, row) of a board index on screen. */
    fun indexToCell(index: Int, whiteAtBottom: Boolean): Pair<Int, Int> {
        val file = index % 8
        val rank = index / 8
        val col = if (whiteAtBottom) file else 7 - file
        val row = if (whiteAtBottom) 7 - rank else rank
        return col to row
    }

    /** Returns null when the position is plausible, otherwise the reason it is not. */
    fun validate(board: CharArray): String? {
        if (board.size != 64) return "tablero con tamaño inválido"
        var wk = 0; var bk = 0; var wp = 0; var bp = 0; var white = 0; var black = 0
        for (i in 0 until 64) {
            val c = board[i]
            if (c == ' ') continue
            if (c.isUpperCase()) white++ else black++
            when (c) {
                'K' -> wk++
                'k' -> bk++
                'P' -> { wp++; if (i / 8 == 0 || i / 8 == 7) return "peón blanco en fila inválida" }
                'p' -> { bp++; if (i / 8 == 0 || i / 8 == 7) return "peón negro en fila inválida" }
            }
        }
        if (wk != 1 || bk != 1) return "reyes detectados: blanco=$wk negro=$bk"
        if (white > 16 || black > 16) return "demasiadas piezas: blancas=$white negras=$black"
        if (wp > 8 || bp > 8) return "demasiados peones"
        return null
    }

    /**
     * FEN from a bare board. Castling rights are an approximation (king and rook on their home squares),
     * en passant is always "-", move counters are fixed. A board image cannot tell more than that.
     */
    fun toFen(board: CharArray, whiteToMove: Boolean): String {
        val sb = StringBuilder()
        for (rank in 7 downTo 0) {
            var empty = 0
            for (file in 0 until 8) {
                val c = board[rank * 8 + file]
                if (c == ' ') {
                    empty++
                } else {
                    if (empty > 0) { sb.append(empty); empty = 0 }
                    sb.append(c)
                }
            }
            if (empty > 0) sb.append(empty)
            if (rank > 0) sb.append('/')
        }
        val castling = StringBuilder()
        if (board[4] == 'K' && board[7] == 'R') castling.append('K')
        if (board[4] == 'K' && board[0] == 'R') castling.append('Q')
        if (board[60] == 'k' && board[63] == 'r') castling.append('k')
        if (board[60] == 'k' && board[56] == 'r') castling.append('q')
        if (castling.isEmpty()) castling.append('-')
        return "$sb ${if (whiteToMove) 'w' else 'b'} $castling - 0 1"
    }

    /**
     * Which side just moved, judged from the pieces that appeared on changed squares (a mover always lands a piece
     * of its own color: plain move, capture, castling, promotion, en passant). Returns true for White, false for
     * Black, null when unclear (nothing arrived, or both colors arrived because two moves fit between frames).
     */
    fun inferMover(prev: CharArray, curr: CharArray): Boolean? {
        var white = false
        var black = false
        for (i in 0 until 64) {
            val c = curr[i]
            if (c != ' ' && c != prev[i]) {
                if (c.isUpperCase()) white = true else black = true
            }
        }
        return when {
            white && !black -> true
            black && !white -> false
            else -> null
        }
    }

    /** Parses "e2e4" / "e7e8q". Returns null for "(none)" or malformed input. */
    fun parseMove(uci: String): Move? {
        if (uci.length < 4) return null
        val f1 = uci[0] - 'a'; val r1 = uci[1] - '1'
        val f2 = uci[2] - 'a'; val r2 = uci[3] - '1'
        if (f1 !in 0..7 || r1 !in 0..7 || f2 !in 0..7 || r2 !in 0..7) return null
        return Move(r1 * 8 + f1, r2 * 8 + f2)
    }
}
