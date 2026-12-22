package dev.chavix.chesshint

/** A gambit line as UCI moves from the start position, White's move first. */
class BookLine(val id: String, val name: String, val forWhite: Boolean, val moves: List<String>)

/**
 * Small book of well-known gambits. A line is followed only while the board on screen is exactly the position the
 * line reaches, so any deviation by the opponent simply leaves the book.
 */
object OpeningBook {
    val lines: List<BookLine> = listOf(
        // White
        BookLine("kings", "Gambito de Rey", true, listOf("e2e4", "e7e5", "f2f4", "e5f4", "g1f3")),
        BookLine("danish", "Gambito Danés", true, listOf("e2e4", "e7e5", "d2d4", "e5d4", "c2c3", "d4c3", "f1c4", "c3b2", "c1b2")),
        BookLine("evans", "Gambito Evans", true, listOf("e2e4", "e7e5", "g1f3", "b8c6", "f1c4", "f8c5", "b2b4", "c5b4", "c2c3", "b4a5", "d2d4")),
        BookLine("scotch", "Gambito Escocés", true, listOf("e2e4", "e7e5", "g1f3", "b8c6", "d2d4", "e5d4", "f1c4")),
        BookLine("morra", "Gambito Smith-Morra", true, listOf("e2e4", "c7c5", "d2d4", "c5d4", "c2c3", "d4c3", "b1c3")),
        BookLine("queens", "Gambito de Dama", true, listOf("d2d4", "d7d5", "c2c4", "d5c4", "g1f3")),
        BookLine("bdg", "Gambito Blackmar-Diemer", true, listOf("d2d4", "d7d5", "e2e4", "d5e4", "b1c3", "g8f6", "f2f3", "e4f3", "g1f3")),
        // Black
        BookLine("budapest", "Gambito Budapest", false, listOf("d2d4", "g8f6", "c2c4", "e7e5", "d4e5", "f6g4")),
        BookLine("albin", "Contragambito Albin", false, listOf("d2d4", "d7d5", "c2c4", "e7e5", "d4e5", "d5d4")),
        BookLine("englund", "Gambito Englund", false, listOf("d2d4", "e7e5", "d4e5", "b8c6", "g1f3", "d8e7")),
        BookLine("latvian", "Gambito Letón", false, listOf("e2e4", "e7e5", "g1f3", "f7f5"))
    )

    fun linesFor(white: Boolean): List<BookLine> = lines.filter { it.forWhite == white }

    /** The book move for the current position, or null when the position is not on a line of the player's color. */
    fun next(board: CharArray, whiteToMove: Boolean, playerWhite: Boolean, preferredId: String?): Pair<BookLine, String>? {
        if (whiteToMove != playerWhite) return null
        val candidates = linesFor(playerWhite).let { all ->
            if (preferredId == null) all else all.filter { it.id == preferredId }
        }
        for (line in candidates) {
            var b = Chess.startBoard()
            for (i in line.moves.indices) {
                val whiteMoves = i % 2 == 0
                if (whiteMoves == whiteToMove && b.contentEquals(board)) return line to line.moves[i]
                val mv = Chess.parseMove(line.moves[i]) ?: break
                b = Chess.applyMove(b, mv, Chess.parsePromotion(line.moves[i]))
            }
        }
        return null
    }
}
