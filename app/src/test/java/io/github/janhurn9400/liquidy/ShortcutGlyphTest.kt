package io.github.janhurn9400.liquidy

import io.github.janhurn9400.liquidy.ui.widgets.isDarkGlyph
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutGlyphTest {
    @Test fun `only grey dark symbols are turned round`() {
        val clear = 0
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val blue = 0xFF1A73E8.toInt()
        assertTrue(isDarkGlyph(intArrayOf(clear, black, black, clear)))
        assertFalse(isDarkGlyph(intArrayOf(white, white, black)))
        assertFalse(isDarkGlyph(intArrayOf(black, black, blue)))
        assertFalse(isDarkGlyph(intArrayOf(clear, clear)))
    }
}
