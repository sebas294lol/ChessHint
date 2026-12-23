package dev.chavix.chesshint

import kotlin.math.abs
import kotlin.math.max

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
    fun toFen(board: CharArray, whiteToMove: Boolean, castlingRights: String? = null): String {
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
        val castling = StringBuilder(castlingRights ?: homeCastling(board))
        if (castling.isEmpty()) castling.append('-')
        return "$sb ${if (whiteToMove) 'w' else 'b'} $castling - 0 1"
    }

    /** Castling rights that the piece placement allows (king and rook on their home squares), as "KQkq" letters. */
    fun homeCastling(board: CharArray): String {
        val sb = StringBuilder()
        if (board[4] == 'K' && board[7] == 'R') sb.append('K')
        if (board[4] == 'K' && board[0] == 'R') sb.append('Q')
        if (board[60] == 'k' && board[63] == 'r') sb.append('k')
        if (board[60] == 'k' && board[56] == 'r') sb.append('q')
        return sb.toString()
    }

    /**
     * Castling rights that survive on [board]: a right is lost for good once its king or rook is off its home
     * square, so only rights already in [rights] and still valid are kept. The start position restores all four.
     */
    fun updateCastling(rights: String, board: CharArray): String {
        if (board.contentEquals(startBoard())) return "KQkq"
        val home = homeCastling(board)
        return rights.filter { it in home }
    }

    /**
     * Side to move after the position changed from [prev] to [curr]. The mover is whoever landed a piece; when both
     * colors landed two plies passed, so the turn is unchanged; when nothing landed the best guess is a flip.
     */
    fun nextTurn(prev: CharArray, curr: CharArray, whiteToMove: Boolean): Boolean {
        var white = false
        var black = false
        for (i in 0 until 64) {
            val c = curr[i]
            if (c != ' ' && c != prev[i]) { if (c.isUpperCase()) white = true else black = true }
        }
        return when {
            white && !black -> false
            black && !white -> true
            white && black -> whiteToMove
            else -> !whiteToMove
        }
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

    // ------------------------------------------------------------------ board helpers (pure)

    fun startBoard(): CharArray = CharArray(64) { startPieceAt(it % 8, it / 8) }

    fun squareName(i: Int): String = "${'a' + i % 8}${'1' + i / 8}"

    fun pieceValue(c: Char): Int = when (c.lowercaseChar()) {
        'p' -> 1
        'n', 'b' -> 3
        'r' -> 5
        'q' -> 9
        else -> 0
    }

    /** Unicode chess symbol of a piece letter, used only for display. */
    fun symbol(c: Char): String = when (c) {
        'K' -> "\u2654"; 'Q' -> "\u2655"; 'R' -> "\u2656"; 'B' -> "\u2657"; 'N' -> "\u2658"; 'P' -> "\u2659"
        'k' -> "\u265A"; 'q' -> "\u265B"; 'r' -> "\u265C"; 'b' -> "\u265D"; 'n' -> "\u265E"; 'p' -> "\u265F"
        else -> ""
    }

    /** Value of all pieces except pawns and kings, both colors (62 at the start). Used as a rough game phase. */
    fun materialNonPawn(board: CharArray): Int {
        var total = 0
        for (c in board) if (c != ' ' && c.lowercaseChar() != 'p' && c.lowercaseChar() != 'k') total += pieceValue(c)
        return total
    }

    /** Promotion letter of "e7e8q" in lowercase, or null. */
    fun parsePromotion(uci: String): Char? =
        if (uci.length >= 5 && uci[4].lowercaseChar() in "qrbn") uci[4].lowercaseChar() else null

    /**
     * Board after a move. Handles en passant (pawn moving diagonally onto an empty square), castling (king moving
     * two files) and promotion (queen when [promotion] is null). Does not check legality.
     */
    fun applyMove(board: CharArray, move: Move, promotion: Char? = null): CharArray {
        val b = board.copyOf()
        val piece = b[move.from]
        if (piece == ' ') return b
        val white = piece.isUpperCase()
        val fromFile = move.from % 8
        val toFile = move.to % 8
        if ((piece == 'P' || piece == 'p') && fromFile != toFile && b[move.to] == ' ') {
            b[(move.from / 8) * 8 + toFile] = ' '
        }
        if ((piece == 'K' || piece == 'k') && abs(toFile - fromFile) == 2) {
            val rank = move.from / 8
            if (toFile > fromFile) {
                b[rank * 8 + 5] = b[rank * 8 + 7]; b[rank * 8 + 7] = ' '
            } else {
                b[rank * 8 + 3] = b[rank * 8]; b[rank * 8] = ' '
            }
        }
        b[move.to] = piece
        b[move.from] = ' '
        if ((piece == 'P' && move.to / 8 == 7) || (piece == 'p' && move.to / 8 == 0)) {
            val p = promotion ?: 'q'
            b[move.to] = if (white) p.uppercaseChar() else p
        }
        return b
    }

    private val KNIGHT_STEPS = arrayOf(
        intArrayOf(1, 2), intArrayOf(2, 1), intArrayOf(2, -1), intArrayOf(1, -2),
        intArrayOf(-1, -2), intArrayOf(-2, -1), intArrayOf(-2, 1), intArrayOf(-1, 2)
    )
    private val DIRS = arrayOf(
        intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1),
        intArrayOf(1, 1), intArrayOf(1, -1), intArrayOf(-1, 1), intArrayOf(-1, -1)
    )

    /** True when a piece of the given color attacks [sq] (whatever stands on it). */
    fun isAttacked(b: CharArray, sq: Int, byWhite: Boolean): Boolean {
        val f = sq % 8
        val r = sq / 8
        val pawn = if (byWhite) 'P' else 'p'
        val knight = if (byWhite) 'N' else 'n'
        val king = if (byWhite) 'K' else 'k'
        val rook = if (byWhite) 'R' else 'r'
        val bishop = if (byWhite) 'B' else 'b'
        val queen = if (byWhite) 'Q' else 'q'

        val pr = if (byWhite) r - 1 else r + 1
        if (pr in 0..7) {
            if (f > 0 && b[pr * 8 + f - 1] == pawn) return true
            if (f < 7 && b[pr * 8 + f + 1] == pawn) return true
        }
        for (s in KNIGHT_STEPS) {
            val nf = f + s[0]
            val nr = r + s[1]
            if (nf in 0..7 && nr in 0..7 && b[nr * 8 + nf] == knight) return true
        }
        for (df in -1..1) for (dr in -1..1) {
            if (df == 0 && dr == 0) continue
            val nf = f + df
            val nr = r + dr
            if (nf in 0..7 && nr in 0..7 && b[nr * 8 + nf] == king) return true
        }
        for (d in DIRS) {
            val diagonal = d[0] != 0 && d[1] != 0
            var nf = f + d[0]
            var nr = r + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val c = b[nr * 8 + nf]
                if (c != ' ') {
                    if (c == queen || (diagonal && c == bishop) || (!diagonal && c == rook)) return true
                    break
                }
                nf += d[0]
                nr += d[1]
            }
        }
        return false
    }

    fun kingSquare(b: CharArray, white: Boolean): Int = b.indexOf(if (white) 'K' else 'k')

    fun inCheck(b: CharArray, white: Boolean): Boolean {
        val k = kingSquare(b, white)
        return k >= 0 && isAttacked(b, k, !white)
    }

    /** Squares of every piece of the given color that attacks [sq] directly (sliders stop at the first piece). */
    fun attackers(b: CharArray, sq: Int, byWhite: Boolean): List<Int> {
        val out = ArrayList<Int>(4)
        val f = sq % 8
        val r = sq / 8
        val pawn = if (byWhite) 'P' else 'p'
        val knight = if (byWhite) 'N' else 'n'
        val king = if (byWhite) 'K' else 'k'
        val rook = if (byWhite) 'R' else 'r'
        val bishop = if (byWhite) 'B' else 'b'
        val queen = if (byWhite) 'Q' else 'q'
        val pr = if (byWhite) r - 1 else r + 1
        if (pr in 0..7) {
            if (f > 0 && b[pr * 8 + f - 1] == pawn) out.add(pr * 8 + f - 1)
            if (f < 7 && b[pr * 8 + f + 1] == pawn) out.add(pr * 8 + f + 1)
        }
        for (st in KNIGHT_STEPS) {
            val nf = f + st[0]
            val nr = r + st[1]
            if (nf in 0..7 && nr in 0..7 && b[nr * 8 + nf] == knight) out.add(nr * 8 + nf)
        }
        for (df in -1..1) for (dr in -1..1) {
            if (df == 0 && dr == 0) continue
            val nf = f + df
            val nr = r + dr
            if (nf in 0..7 && nr in 0..7 && b[nr * 8 + nf] == king) out.add(nr * 8 + nf)
        }
        for (d in DIRS) {
            val diagonal = d[0] != 0 && d[1] != 0
            var nf = f + d[0]
            var nr = r + d[1]
            while (nf in 0..7 && nr in 0..7) {
                val c = b[nr * 8 + nf]
                if (c != ' ') {
                    if (c == queen || (diagonal && c == bishop) || (!diagonal && c == rook)) out.add(nr * 8 + nf)
                    break
                }
                nf += d[0]
                nr += d[1]
            }
        }
        return out
    }

    /** Chebyshev distance between two squares. */
    fun distance(a: Int, b: Int): Int = max(abs(a % 8 - b % 8), abs(a / 8 - b / 8))
}
