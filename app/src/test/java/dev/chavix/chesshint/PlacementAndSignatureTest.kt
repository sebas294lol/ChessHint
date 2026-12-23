package dev.chavix.chesshint

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacementAndSignatureTest {
    // The user's phone: 1080x2400, board at y=756..1835, status bar 100, nav bar 130.
    private val top = 756
    private val bottom = 756 + 1079
    private val minY = 108
    private val maxY = 2400 - 130
    private val gap = 12

    private fun overlapsBoard(y: Int, h: Int) = y < bottom && y + h > top

    @Test fun aPanelThatFitsAboveStaysAboveAndNeverTouchesTheBoard() {
        val y = PanelPlacement.place(500, 1200, top, bottom, minY, maxY, gap)
        assertNotNull(y)
        assertFalse(overlapsBoard(y!!, 500))
        assertTrue(y >= minY && y + 500 <= maxY)
    }

    @Test fun aValidCurrentPositionIsKept() {
        assertEquals(150, PanelPlacement.place(400, 150, top, bottom, minY, maxY, gap))
        assertEquals(1900, PanelPlacement.place(300, 1900, top, bottom, minY, maxY, gap))
    }

    @Test fun aTallPanelUsesTheSideWithRoom() {
        // 900 px fits neither above (648 free) nor below (about 437 free)
        assertNull(PanelPlacement.place(900, 300, top, bottom, minY, maxY, gap))
        // 600 px fits above only
        val y = PanelPlacement.place(600, 1700, top, bottom, minY, maxY, gap)!!
        assertFalse(overlapsBoard(y, 600))
        assertTrue(y + 600 <= top)
    }

    @Test fun theSideOfThePanelDecidesWhenBothFit() {
        val below = PanelPlacement.place(300, 1500, top, bottom, minY, maxY, gap)!! // overlapping, lower half
        assertEquals(bottom + gap, below)
        val above = PanelPlacement.place(300, 900, top, bottom, minY, maxY, gap)!! // overlapping, upper half
        assertEquals(top - gap - 300, above)
    }

    @Test fun aFoldedHeaderAlwaysFindsAPlace() {
        val y = PanelPlacement.place(70, 1000, top, bottom, minY, maxY, gap)
        assertNotNull(y)
        assertFalse(overlapsBoard(y!!, 70))
    }

    private fun picture(side: Int, block: (Int, Int) -> Int): IntArray =
        IntArray(side * side) { val g = block(it % side, it / side); (0xFF shl 24) or (g shl 16) or (g shl 8) or g }

    @Test fun signatureIgnoresNoiseButSeesAMovedPiece() {
        val side = 400
        val base = picture(side) { x, y -> if ((x / 50 + y / 50) % 2 == 0) 200 else 120 }
        val noisy = picture(side) { x, y -> (if ((x / 50 + y / 50) % 2 == 0) 200 else 120) + (x * 7 + y * 3) % 5 }
        val moved = picture(side) { x, y ->
            if (x in 60..110 && y in 60..110) 20 else if ((x / 50 + y / 50) % 2 == 0) 200 else 120
        }
        val a = BoardSignature.of(base, side)
        assertFalse(BoardSignature.changed(a, BoardSignature.of(noisy, side)))
        assertTrue(BoardSignature.changed(a, BoardSignature.of(moved, side)))
        assertFalse(BoardSignature.changed(a, a))
    }
}
