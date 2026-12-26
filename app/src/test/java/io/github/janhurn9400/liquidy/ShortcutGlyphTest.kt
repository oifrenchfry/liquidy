package io.github.janhurn9400.liquidy

import io.github.janhurn9400.liquidy.ui.widgets.whiteGlyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutGlyphTest {
    private val w = 20
    private fun picture(f: (Int, Int) -> Int) = IntArray(w * w) { f(it % w, it / w) }
    private fun disc(x: Int, y: Int) = (x - 9.5) * (x - 9.5) + (y - 9.5) * (y - 9.5) <= 100
    private fun mark(x: Int, y: Int) = x in 7..12 && y in 7..12

    @Test fun aSymbolAloneTurnsWhite() {
        for (grey in listOf(0xFF000000.toInt(), 0xFF5F6368.toInt())) {
            val (out, side) = whiteGlyph(picture { x, y -> if (mark(x, y)) grey else 0 }, w)!!
            assertTrue(side < w)
            assertEquals(0xFFFFFFFF.toInt(), out[side / 2 * side + side / 2])
            assertEquals(0, out[0] ushr 24)
        }
    }

    @Test fun aPlateIsTakenAway() {
        for ((plate, ink) in listOf(0xFF000000 to 0xFFFFFFFF, 0xFFF1F3F4 to 0xFF5F6368)) {
            val (out, side) = whiteGlyph(picture { x, y -> if (mark(x, y)) ink.toInt() else if (disc(x, y)) plate.toInt() else 0 }, w)!!
            assertTrue(side < w) // cut to the symbol
            assertEquals(0xFFFFFFFF.toInt(), out[side / 2 * side + side / 2])
            assertEquals(0, out[0] ushr 24)
        }
    }

    @Test fun aSmallDiscInsideTheSquareIsStillAPlate() {
        fun small(x: Int, y: Int) = (x - 9.5) * (x - 9.5) + (y - 9.5) * (y - 9.5) <= 49
        fun plus(x: Int, y: Int) = (x in 9..10 && y in 6..13) || (y in 9..10 && x in 6..13)
        for (symbol in listOf(true, false)) {
            val (out, side) = whiteGlyph(picture { x, y -> if (plus(x, y)) 0xFFDADCE0.toInt() else if (small(x, y)) -1 else 0 }, w, symbol)!!
            assertEquals(0xFFFFFFFF.toInt(), out[side / 2 * side + side / 2])
            assertTrue(out.count { it ushr 24 > 200 } < side * side / 2) // the plus, not the disc
        }
    }

    @Test fun aSeeThroughSymbolComesOutSolid() {
        val (out, side) = whiteGlyph(picture { x, y -> if (x in 5..14 && y in 9..10) 0x66808080 else 0 }, w)!!
        assertEquals(0xFFFFFFFF.toInt(), out[side / 2 * side + side / 2])
    }

    @Test fun colouredPicturesStay() {
        val colours = intArrayOf(0xFFEA4335.toInt(), 0xFF34A853.toInt(), 0xFF4285F4.toInt(), 0xFFFBBC05.toInt())
        assertNull(whiteGlyph(picture { x, y -> if (disc(x, y)) colours[(x / 10) + 2 * (y / 10)] else 0 }, w))
    }
}
