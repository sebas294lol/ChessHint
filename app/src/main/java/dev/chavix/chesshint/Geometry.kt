package dev.chavix.chesshint

/** Square board region in real-screen pixels (same coordinate space as the captured frame). */
data class BoardRect(val left: Int, val top: Int, val side: Int)

/** Where the control panel may stand so that it never covers the board (pure, testable). */
object PanelPlacement {
    /**
     * Top edge for a panel of height [h] that stays fully outside the board (rows [boardTop], [boardBottom]) and
     * inside [minY]..[maxY], keeping [gap] pixels from the board. Returns [currentY] when it is already fine (the
     * user's own placement is respected); otherwise the nearest free spot on the side where the panel currently
     * is, or the other side; null when neither side has room.
     */
    fun place(h: Int, currentY: Int, boardTop: Int, boardBottom: Int, minY: Int, maxY: Int, gap: Int): Int? {
        val topLimit = boardTop - gap // the panel's bottom edge must be at or above this
        val bottomStart = boardBottom + gap // the panel's top edge must be at or below this
        val fitsTop = minY + h <= topLimit
        val fitsBottom = bottomStart + h <= maxY
        if (currentY >= minY && currentY + h <= maxY &&
            (currentY + h <= topLimit || currentY >= bottomStart)
        ) return currentY
        val topY = topLimit - h
        val bottomY = bottomStart
        val centerNow = currentY + h / 2
        val preferTop = centerNow < (boardTop + boardBottom) / 2
        return when {
            fitsTop && fitsBottom -> if (preferTop) topY else bottomY
            fitsTop -> topY
            fitsBottom -> bottomY
            else -> null
        }
    }
}

/** Cheap "did the picture of the board change?" test used while the arrow is on screen. */
object BoardSignature {
    const val GRID = 32

    /** Mean gray of a GRID x GRID block grid over a side x side picture. */
    fun of(px: IntArray, side: Int): IntArray {
        val out = IntArray(GRID * GRID)
        if (side < GRID) return out
        for (by in 0 until GRID) {
            val y0 = by * side / GRID
            val y1 = (by + 1) * side / GRID
            for (bx in 0 until GRID) {
                val x0 = bx * side / GRID
                val x1 = (bx + 1) * side / GRID
                var sum = 0
                var n = 0
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val c = px[y * side + x]
                        sum += (((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 151 + (c and 255) * 28) shr 8
                        n++
                        x += 2
                    }
                    y += 2
                }
                out[by * GRID + bx] = if (n > 0) sum / n else 0
            }
        }
        return out
    }

    /** True when at least [minBlocks] blocks differ by more than [delta] gray levels. */
    fun changed(a: IntArray, b: IntArray, delta: Int = 14, minBlocks: Int = 4): Boolean {
        if (a.size != b.size) return true
        var n = 0
        for (i in a.indices) if (kotlin.math.abs(a[i] - b[i]) > delta) n++
        return n >= minBlocks
    }
}
