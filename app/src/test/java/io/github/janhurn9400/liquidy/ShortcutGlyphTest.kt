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

    @Test fun colouredPicturesStay() {
        assertNull(whiteGlyph(picture { x, y -> if (disc(x, y)) 0xFF007AFF.toInt() else 0 }, w))
    }
}
