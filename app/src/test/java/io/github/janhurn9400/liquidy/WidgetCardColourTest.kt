package io.github.janhurn9400.liquidy

import io.github.janhurn9400.liquidy.ui.widgets.cardColour
import io.github.janhurn9400.liquidy.ui.widgets.cardZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A widget that draws its card smaller than its frame has the rest filled in the card's colour. */
class WidgetCardColourTest {
    private val card = 0xFFF3F3F0.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test fun cardWinsOverAButtonAShadeAway() = assertEquals(card, cardColour(intArrayOf(white, card, card, card, card, card)))

    @Test fun pictureHasNoCardColour() = assertNull(cardColour(intArrayOf(
        0xFF102030.toInt(), 0xFF808080.toInt(), 0xFFF0E0D0.toInt(), 0xFF30A050.toInt(), 0xFF000000.toInt(), white)))

    @Test fun seeThroughWidgetHasNoCardColour() = assertNull(cardColour(IntArray(6)))

    // the Claude widget on a Pixel 9 Pro: a 324 px card in a 396 px frame
    @Test fun fixedHeightCardIsZoomedToEvenGaps() {
        val zoom = cardZoom(1f, 844, 396, intArrayOf(13, 36, 831, 360), 12f)
        assertEquals(396f / 350f, zoom, 0.001f)
    }

    @Test fun cardThatFillsItsFrameIsLeftAlone() = assertEquals(1f, cardZoom(1f, 844, 396, intArrayOf(16, 16, 828, 380), 12f), 0f)

    @Test fun narrowContentIsLeftAlone() = assertEquals(1f, cardZoom(1f, 844, 396, intArrayOf(200, 100, 600, 300), 12f), 0f)

    @Test fun zoomStaysOnceTheGapsAreEven() = assertEquals(1.13f, cardZoom(1.13f, 747, 350, intArrayOf(13, 13, 734, 337), 12f), 0f)
}
