package io.github.janhurn9400.liquidy.glass

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform

/**
 * The original's "Perspective Zoom" on the Home Screen: a still wallpaper, slightly enlarged, shifts against the icons as
 * the phone is tilted. Everything that draws or samples the home wallpaper reads this, so the glass stays in line with it.
 * Window pixels; [zoom] 1 = off.
 */
object WallpaperParallax {
    var zoom by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    fun set(zoom: Float, offset: Offset) {
        this.zoom = zoom
        // sensor noise on a resting phone must not redraw the screen
        if (offset == Offset.Zero || (offset - this.offset).getDistance() >= MIN_STEP_PX) this.offset = offset
    }

    /** Draws a wallpaper of [width] × [height] px (at the window's origin) where it stands now. */
    inline fun DrawScope.shifted(width: Int, height: Int, block: DrawScope.() -> Unit) {
        val z = zoom
        val o = offset
        if (z == 1f && o == Offset.Zero) block()
        else withTransform({ translate(o.x, o.y); scale(z, z, Offset(width / 2f, height / 2f)) }) { block() }
    }

    private const val MIN_STEP_PX = 0.5f
}
