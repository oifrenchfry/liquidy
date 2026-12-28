package io.github.janhurn9400.liquidy

import io.github.janhurn9400.liquidy.data.FoldableStyle
import io.github.janhurn9400.liquidy.data.TiltParallax
import io.github.janhurn9400.liquidy.design.UiScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeScreenTest {
    @Test fun innerScreensCountAsUnfoldedEvenWhenTallerThanWide() {
        assertTrue(FoldableStyle.isWide(2076f, 2152f)) // Pixel 9 Pro Fold inner
        assertTrue(FoldableStyle.isWide(1856f, 2160f)) // Galaxy Z Fold6 inner
        assertTrue(FoldableStyle.isWide(2208f, 1840f)) // Pixel Fold inner
        assertFalse(FoldableStyle.isWide(1080f, 2424f)) // Pixel 9 Pro Fold outer
        assertFalse(FoldableStyle.isWide(466f, 678f)) // iPhone Duo outer
    }

    @Test fun flatLargeScreenScalesDownWithDuoStyleOff() {
        assertEquals(701f / 874f, UiScale.compute(false, 2208, 1840, 2.625f), 0.01f)
        assertEquals(1f, UiScale.compute(false, 2560, 1600, 2f), 0f) // 800 dp tall tablet: unchanged
        assertEquals(1f, UiScale.compute(false, 1600, 2560, 2f), 0f)
    }

    @Test fun tiltAxesTurnWithTheDisplay() {
        assertEquals(1f to 2f, TiltParallax.toScreen(1f, 2f, 0))
        assertEquals(-2f to 1f, TiltParallax.toScreen(1f, 2f, 1))
        assertEquals(-1f to -2f, TiltParallax.toScreen(1f, 2f, 2))
        assertEquals(2f to -1f, TiltParallax.toScreen(1f, 2f, 3))
    }
}
