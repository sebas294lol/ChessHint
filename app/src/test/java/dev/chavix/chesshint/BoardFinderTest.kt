package dev.chavix.chesshint

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BoardFinderTest {
    private val w = 400
    private val h = 800

    private fun frame(left: Int, top: Int, side: Int): IntArray {
        val px = IntArray(w * h) { 0xFF262421.toInt() }
        val cell = side / 8f
        for (r in 0 until 8) for (c in 0 until 8) {
            val color = if ((r + c) % 2 == 0) 0xFFEEEED2.toInt() else 0xFF769656.toInt()
            val x0 = (left + c * cell).toInt(); val x1 = (left + (c + 1) * cell).toInt()
            val y0 = (top + r * cell).toInt(); val y1 = (top + (r + 1) * cell).toInt()
            for (y in y0 until y1) for (x in x0 until x1) px[y * w + x] = color
            // a "piece" in the middle of some squares
            if ((r * 8 + c) % 3 == 0) {
                for (y in (y0 + (y1 - y0) / 5) until (y1 - (y1 - y0) / 8))
                    for (x in (x0 + (x1 - x0) / 5) until (x1 - (x1 - x0) / 5)) px[y * w + x] = 0xFF141414.toInt()
            }
        }
        return px
    }

    @Test fun findsBoardWithinFewPixels() {
        val r = BoardFinder.find(frame(8, 190, 384), w, w, h)
        assertNotNull(r)
        assertTrue(abs(r!!.left - 8) <= 3 && abs(r.top - 190) <= 3 && abs(r.side - 384) <= 4)
    }

    @Test fun noBoardReturnsNull() {
        val blank = IntArray(w * h) { 0xFF262421.toInt() }
        assertNull(BoardFinder.find(blank, w, w, h))
    }
}
