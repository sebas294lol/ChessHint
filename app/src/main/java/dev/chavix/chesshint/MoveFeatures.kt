package dev.chavix.chesshint

import kotlin.math.abs
import kotlin.math.max

/** Measurable properties of one candidate move. Everything is derived from the board alone (no engine). */
data class MoveFeatures(
    val capture: Float,       // value of the captured piece / 9
    val check: Float,         // 1 when the move gives check
    val sacrifice: Float,     // 1 when the moved piece lands attacked and undefended (it may be a deliberate sacrifice)
    val pawnPush: Float,      // 1 for a quiet pawn move, 0.5 for a pawn capture
    val castle: Float,        // 1 for castling
    val trade: Float,         // 1 for a capture the opponent can answer with an even or better recapture
    val quiet: Float,         // 1 when the move is neither a capture nor a check
    val centralize: Float,    // -1..1, progress of a piece toward the centre
    val nearEnemyKing: Float, // 1 when the piece lands within two squares of the enemy king
    val kingWalk: Float,      // 1 for a king move that is not castling
    val development: Float    // 1 when a knight or bishop leaves its back rank
) {
    companion object {
        val NONE = MoveFeatures(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)

        private fun centerDistance(sq: Int): Float {
            val f = abs(sq % 8 - 3.5f)
            val r = abs(sq / 8 - 3.5f)
            return max(f, r)
        }

        /** Features of [uci] for the side to move, or null when the move does not belong to that side. */
        fun of(board: CharArray, whiteToMove: Boolean, uci: String): MoveFeatures? {
            val mv = Chess.parseMove(uci) ?: return null
            val piece = board[mv.from]
            if (piece == ' ' || piece.isUpperCase() != whiteToMove) return null
            val lower = piece.lowercaseChar()
            val target = board[mv.to]
            val fromFile = mv.from % 8
            val toFile = mv.to % 8
            val enPassant = lower == 'p' && fromFile != toFile && target == ' '
            val isCapture = target != ' ' || enPassant
            val capturedValue = if (enPassant) 1 else Chess.pieceValue(target)
            val moverValue = Chess.pieceValue(piece)

            val after = Chess.applyMove(board, mv, Chess.parsePromotion(uci))
            val givesCheck = Chess.inCheck(after, !whiteToMove)
            val attacked = Chess.isAttacked(after, mv.to, !whiteToMove)
            val defended = Chess.isAttacked(after, mv.to, whiteToMove)
            val hanging = attacked && !defended && lower != 'k'
            val trade = isCapture && attacked && moverValue > 0 && capturedValue >= moverValue

            val enemyKing = Chess.kingSquare(board, !whiteToMove)
            val near = enemyKing >= 0 && lower != 'k' && Chess.distance(mv.to, enemyKing) <= 2

            val centralize = if (lower == 'p' || lower == 'k') 0f
            else ((centerDistance(mv.from) - centerDistance(mv.to)) / 3f).coerceIn(-1f, 1f)

            val homeRank = if (whiteToMove) 0 else 7
            val developed = (lower == 'n' || lower == 'b') && mv.from / 8 == homeRank && mv.to / 8 != homeRank

            return MoveFeatures(
                capture = capturedValue / 9f,
                check = if (givesCheck) 1f else 0f,
                sacrifice = if (hanging) 1f else 0f,
                pawnPush = if (lower == 'p') (if (isCapture) 0.5f else 1f) else 0f,
                castle = if (lower == 'k' && abs(toFile - fromFile) == 2) 1f else 0f,
                trade = if (trade) 1f else 0f,
                quiet = if (!isCapture && !givesCheck) 1f else 0f,
                centralize = centralize,
                nearEnemyKing = if (near) 1f else 0f,
                kingWalk = if (lower == 'k' && abs(toFile - fromFile) != 2) 1f else 0f,
                development = if (developed) 1f else 0f
            )
        }
    }
}
