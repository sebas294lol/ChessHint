package dev.chavix.chesshint

/** One analysed move. [cp] is from the point of view of the side to move; mates are mapped near +-[Uci.MATE]. */
data class Candidate(val uci: String, val cp: Int)

/** [best] is the engine's own "bestmove" (already weakened when a strength limit is on); [lines] are the MultiPV lines. */
data class SearchResult(val best: String?, val lines: List<Candidate>)

/** What the advisor needs from a chess engine. Implemented by [UciEngine]; tests use a fake. */
interface Analyser {
    /** Runs a search. [elo] non-null turns the engine's strength limit on. Returns null when the engine failed. */
    fun search(fen: String, movetimeMs: Int, multiPv: Int, elo: Int?): SearchResult?

    /** True/false when the position has / has no legal move; null when the engine failed. */
    fun hasLegalMoves(fen: String): Boolean?
}

object Uci {
    const val MATE = 100000

    class Info(val multipv: Int, val cp: Int, val move: String, val depth: Int, val bound: Boolean)

    /** Parses an engine "info ... score ... pv ..." line; null for lines without a score and a move. */
    fun parseInfo(line: String): Info? {
        if (!line.startsWith("info ")) return null
        val t = line.split(' ').filter { it.isNotEmpty() }
        if (t.getOrNull(1) == "string") return null
        var multipv = 1
        var cp: Int? = null
        var move: String? = null
        var depth = 0
        var bound = false
        var i = 1
        while (i < t.size) {
            when (t[i]) {
                "depth" -> { depth = t.getOrNull(i + 1)?.toIntOrNull() ?: depth; i += 2 }
                "multipv" -> { multipv = t.getOrNull(i + 1)?.toIntOrNull() ?: multipv; i += 2 }
                "score" -> {
                    val kind = t.getOrNull(i + 1)
                    val v = t.getOrNull(i + 2)?.toIntOrNull()
                    if (kind != null && v != null) {
                        cp = when (kind) {
                            "cp" -> v
                            "mate" -> if (v > 0) MATE - v else -MATE - v
                            else -> null
                        }
                    }
                    i += 3
                    if (t.getOrNull(i) == "lowerbound" || t.getOrNull(i) == "upperbound") { bound = true; i++ }
                }
                "pv" -> { move = t.getOrNull(i + 1); i = t.size }
                else -> i++
            }
        }
        val c = cp ?: return null
        val m = move ?: return null
        return Info(multipv, c, m, depth, bound)
    }
}
