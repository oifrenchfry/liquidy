package io.github.janhurn9400.liquidy.ui.notifications

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * The built-in "Dunes" wallpaper, by day and by night, made from a public domain National Park Service photo of Great
 * Sand Dunes (assets/licenses/notices.txt): calm sky painted in, both versions regraded. Colours are [ESTIMATED].
 * One picture serves every screen shape: it is scaled to cover, and the crop keeps the mountains below the clock.
 */
object DuneWallpaper {
    const val ID = "dunes"
    val styles = listOf("Light", "Dark")

    // places in the picture, in its own pixels
    private const val WIDTH = 1920
    private const val HEIGHT = 1966
    private const val FOCUS_X = 954f   // where the dune crest and the highest peak sit side by side
    private const val PEAK_Y = 751f    // the highest peak
    private const val PEAK_AT = 0.42f  // how far down the screen the peak goes, where the picture allows it

    private var app: Context? = null
    fun load(c: Context) { app = c.applicationContext }

    private val cache = object : android.util.LruCache<String, Bitmap>(3) {}

    /** The picture at full size, or at half or a quarter for thumbnails. */
    @Synchronized
    private fun picture(variant: Int, sample: Int): Bitmap? {
        val key = "$variant $sample"
        cache.get(key)?.let { return it }
        val name = if (variant == 1) "wallpapers/dunes_dark.jpg" else "wallpapers/dunes_light.jpg"
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return app?.assets?.open(name)?.use { BitmapFactory.decodeStream(it, null, options) }?.also { cache.put(key, it) }
    }

    fun DrawScope.drawDunes(variant: Int) {
        val scale = maxOf(size.width / WIDTH, size.height / HEIGHT)
        val sample = when { scale <= 0.25f -> 4; scale <= 0.5f -> 2; else -> 1 }
        val bitmap = picture(variant, sample) ?: return
        val seenW = size.width / scale
        val seenH = size.height / scale
        val left = (FOCUS_X - seenW / 2).coerceIn(0f, maxOf(0f, WIDTH - seenW))
        val top = (PEAK_Y - PEAK_AT * seenH).coerceIn(0f, maxOf(0f, HEIGHT - seenH))
        val k = bitmap.width / WIDTH.toFloat()
        val x = (left * k).roundToInt()
        val y = (top * k).roundToInt()
        drawImage(
            bitmap.asImageBitmap(), IntOffset(x, y),
            IntSize((seenW * k).roundToInt().coerceAtMost(bitmap.width - x), (seenH * k).roundToInt().coerceAtMost(bitmap.height - y)),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        )
    }
}
