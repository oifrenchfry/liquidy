package io.github.janhurn9400.liquidy.ui.notifications

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntSize
import io.github.janhurn9400.liquidy.glass.SpaceScene
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * The live lock-screen wallpapers. Weather shows the sky as it is where you are, drawn here; Astronomy shows the Moon,
 * the Solar System or the Earth with the same NASA maps and picture as the live wallpapers ([SpaceScene]), in the view
 * the original has while locked. All looks [ESTIMATED].
 */
internal object SkyWallpapers {
    private const val CLOUD_HEIGHT = 480
    private const val WISP_WIDTH = 540
    private const val WISP_HEIGHT = 320
    private const val WISP_CELLS = 5

    enum class Sky { Clear, Cloudy, Rain, Snow, Thunder, Fog }

    /** WMO weather code (Open-Meteo) → what to draw. */
    fun skyOf(code: Int): Sky = when (code) {
        0, 1 -> Sky.Clear
        2, 3 -> Sky.Cloudy
        45, 48 -> Sky.Fog
        in 71..77, 85, 86 -> Sky.Snow
        in 95..99 -> Sky.Thunder
        in 51..67, in 80..82 -> Sky.Rain
        else -> Sky.Cloudy
    }

    /** [moving]: leave out what [weatherMotion] draws in motion over this picture. */
    fun DrawScope.weather(code: Int, day: Boolean, moving: Boolean = false) {
        val sky = skyOf(code)
        val dull = sky != Sky.Clear
        drawRect(Brush.verticalGradient(when {
            day && !dull -> listOf(Color(0xFF2E6FC4), Color(0xFF8FC3EE))
            day -> listOf(Color(0xFF52667E), Color(0xFF97A8B8))
            !dull -> listOf(Color(0xFF070B1F), Color(0xFF26345C))
            else -> listOf(Color(0xFF11151F), Color(0xFF343B4A))
        }))
        val w = size.width; val h = size.height
        if (sky == Sky.Clear) {
            if (day) {
                // the sun as glare, without a drawn disc
                val c = Offset(w * 0.8f, h * 0.12f)
                drawCircle(Brush.radialGradient(listOf(Color(0x99FFF3CF), Color(0x00FFF3CF)), c, w * 0.75f), w * 0.75f, c)
                drawCircle(Brush.radialGradient(0f to Color.White, 0.25f to Color(0xF0FFF6D8), 1f to Color(0x00FFF3C4), center = c, radius = w * 0.2f), w * 0.2f, c)
            } else stars(120, h * 0.75f)
            return
        }
        clouds(sky, day)
        if (!moving) {
            if (sky == Sky.Thunder) lightning(1f)
            precipitation(sky, 0f, 0f)
        }
    }

    /** Lightning lights the cloud from inside; no bolt shape. */
    private fun DrawScope.lightning(strength: Float) {
        val c = Offset(size.width * 0.68f, size.height * 0.27f)
        val r = size.width * 0.55f
        drawCircle(Brush.radialGradient(listOf(Color(0x80D6DCFF), Color(0x00D6DCFF)), c, r), r, c, alpha = strength)
    }

    // every drop and flake: where it starts (x, y) and how near it is
    private val drops = java.util.Random(7).let { r -> FloatArray(420 * 3) { r.nextFloat() } }

    private val flake: ImageBitmap by lazy {
        val n = 48
        val pixels = IntArray(n * n) {
            val dx = (it % n + 0.5f) / n * 2 - 1; val dy = (it / n + 0.5f) / n * 2 - 1
            val a = smooth((1f - kotlin.math.sqrt(dx * dx + dy * dy)) / 0.6f)
            ((a * 255).toInt() shl 24) or 0xFFFFFF
        }
        android.graphics.Bitmap.createBitmap(pixels, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    /** Rain or snow [fallen] screen heights after the still picture; [time] in seconds sways the flakes. */
    private fun DrawScope.precipitation(sky: Sky, fallen: Float, time: Float) {
        val w = size.width; val h = size.height
        val rain = sky == Sky.Rain || sky == Sky.Thunder
        if (!rain && sky != Sky.Snow) return
        for (i in 0 until drops.size / 3) {
            val x0 = drops[i * 3]; val y0 = drops[i * 3 + 1]
            val near = drops[i * 3 + 2].let { if (rain) it else it * it * it }
            // nearer ones fall faster
            val y = (y0 + fallen * (0.6f + 0.4f * near)) % 1f
            if (rain) {
                val top = Offset(x0 * w * 1.1f, y * h * 1.1f - h * 0.06f)
                val length = h * (0.012f + 0.03f * near)
                drawLine(Color.White.copy(alpha = 0.08f + 0.24f * near), top, Offset(top.x - length * 0.22f, top.y + length),
                    w * (0.0012f + 0.0022f * near), StrokeCap.Round)
            } else {
                val sway = kotlin.math.sin(time * (0.5f + near) + i) * w * 0.012f
                val r = w * (0.002f + 0.012f * near) * 1.4f
                drawImage(flake, dstOffset = androidx.compose.ui.unit.IntOffset((x0 * w + sway - r).toInt(), (y * h * 1.04f - h * 0.02f - r).toInt()),
                    dstSize = IntSize((2 * r).toInt().coerceAtLeast(2), (2 * r).toInt().coerceAtLeast(2)), alpha = 0.9f - 0.45f * near)
            }
        }
    }

    /** How bright the lightning is, [time] seconds in: a double flash every [every] seconds. */
    fun flash(time: Float, every: Float): Float {
        val t = time % every - every * 0.4f
        fun pulse(at: Float, length: Float) = if (t < at || t > at + length) 0f else 1f - (t - at) / length
        return maxOf(pulse(0f, 0.12f), pulse(0.2f, 0.45f) * 0.8f)
    }

    private var wisps: Pair<Boolean, ImageBitmap>? = null

    /**
     * What moves over the still picture: thin cloud drifting across ([drift] widths so far), rain or snow falling
     * ([fallen] screen heights), lightning.
     */
    fun DrawScope.weatherMotion(code: Int, day: Boolean, time: Float, drift: Float, fallen: Float, flashEvery: Float) {
        val sky = skyOf(code)
        if (sky == Sky.Clear) return
        val layer = wisps?.takeIf { it.first == day }?.second
            ?: cloudPicture(Sky.Fog, day, WISP_WIDTH, WISP_HEIGHT, period = true).also { wisps = day to it }
        val width = size.width * 2
        val at = -(drift % 1f) * width
        for (x in listOf(at, at + width)) {
            drawImage(layer, dstOffset = androidx.compose.ui.unit.IntOffset(x.toInt(), 0),
                dstSize = IntSize(kotlin.math.ceil(width).toInt(), (size.height * 0.6f).toInt()), alpha = if (sky == Sky.Fog) 0.6f else 0.3f)
        }
        if (sky == Sky.Thunder) lightning(flash(time, flashEvery))
        precipitation(sky, fallen, time)
    }

    private val cloudCache = object : android.util.LruCache<String, ImageBitmap>(4) {}

    /** Cloud or fog from layered noise: soft, ragged edges, lighter where the light from above reaches. */
    private fun DrawScope.clouds(sky: Sky, day: Boolean) {
        val wide = (size.width / size.height).coerceIn(0.3f, 2.5f)
        val cw = (CLOUD_HEIGHT * wide).toInt().coerceAtLeast(1)
        val key = "$sky $day $cw"
        val picture = cloudCache.get(key) ?: cloudPicture(sky, day, cw, CLOUD_HEIGHT).also { cloudCache.put(key, it) }
        drawImage(picture, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium)
    }

    /** [period]: the left edge continues the right one, for the drifting layer. */
    private fun cloudPicture(sky: Sky, day: Boolean, w: Int, h: Int, period: Boolean = false): ImageBitmap {
        val fog = sky == Sky.Fog
        val light = if (!day) 0x6F7890 else if (sky == Sky.Thunder) 0x7D8494 else 0xE6EBF1
        val shade = if (!day) 0x2A3042 else if (sky == Sky.Thunder) 0x2E3340 else 0x8695A8
        val strength = if (fog) 0.75f else if (!day) 0.7f else 0.92f
        val pixels = IntArray(w * h)
        // rows don't depend on each other: all cores, this is made while the first frame waits
        java.util.stream.IntStream.range(0, h).parallel().forEach { y ->
            val v = y / h.toFloat()
            for (x in 0 until w) {
                val u = x / h.toFloat()
                // fog lies in long flat drifts, cloud in heaps that thin out towards the bottom
                val sx = if (fog) 2.2f else 4.5f
                val sy = if (fog) 9f else 7f
                val wrap = if (period) WISP_CELLS else 0
                val px = if (period) x / w.toFloat() * WISP_CELLS else u * sx
                val n = fbm(px, v * sy, wrap)
                // the drifting layer fades out above and below
                val cover = if (period) smooth((n - 0.45f) / 0.4f) * smooth(v / 0.3f) * smooth((1f - v) / 0.3f)
                    else if (fog) smooth((n - 0.3f) / 0.5f) * smooth((v - 0.1f) / 0.4f)
                    else smooth((n - 0.42f) / 0.3f) * (1f - 0.65f * smooth((v - 0.3f) / 0.6f))
                val lit = smooth(0.5f + (n - fbm(px, (v - 0.035f) * sy, wrap)) * 3.5f)
                fun mix(shift: Int): Int {
                    val from = (shade shr shift) and 255
                    return (from + (((light shr shift) and 255) - from) * lit).toInt().coerceIn(0, 255)
                }
                val alpha = (cover * strength * 255).toInt().coerceIn(0, 255)
                pixels[y * w + x] = (alpha shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
            }
        }
        return android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

    private fun grid(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 0xFFFF) / 65535f
    }

    /** [wrap] > 0: the pattern repeats every [wrap] cells across. */
    private fun noise(x: Float, y: Float, wrap: Int): Float {
        val xi = kotlin.math.floor(x).toInt(); val yi = kotlin.math.floor(y).toInt()
        val tx = smooth(x - xi); val ty = smooth(y - yi)
        val x0 = if (wrap > 0) Math.floorMod(xi, wrap) else xi
        val x1 = if (wrap > 0) Math.floorMod(xi + 1, wrap) else xi + 1
        val top = grid(x0, yi) + (grid(x1, yi) - grid(x0, yi)) * tx
        val bottom = grid(x0, yi + 1) + (grid(x1, yi + 1) - grid(x0, yi + 1)) * tx
        return top + (bottom - top) * ty
    }

    private fun fbm(x: Float, y: Float, wrap: Int = 0): Float {
        var sum = 0f; var part = 0.5f; var f = 1
        for (o in 0 until 5) { sum += part * noise(x * f + o * 17f, y * f + o * 5.1f, wrap * f); part *= 0.5f; f *= 2 }
        return sum / 0.96875f
    }

    private fun DrawScope.stars(count: Int, below: Float) {
        val random = java.util.Random(11)
        repeat(count) {
            val at = Offset(random.nextFloat() * size.width, random.nextFloat() * below)
            drawCircle(Color.White.copy(alpha = 0.25f + random.nextFloat() * 0.65f), size.width * (0.0015f + random.nextFloat() * 0.0035f), at)
        }
    }

    private var app: Context? = null
    fun load(c: Context) { app = c.applicationContext }

    private val spheres = listOf(SpaceScene.Sky.Moon, SpaceScene.Sky.Solar, SpaceScene.Sky.Earth)
    private val pictures = object : android.util.LruCache<String, SpaceScene.Picture>(3) {}

    /** [variant]: 0 Moon, 1 Solar System, 2 Earth. */
    fun DrawScope.astronomy(variant: Int, millis: Long) {
        drawRect(Color(0xFF02030A))
        val context = app ?: return
        val sky = spheres[variant.coerceIn(0, spheres.lastIndex)]
        val w = size.width.toInt().coerceAtLeast(1); val h = size.height.toInt().coerceAtLeast(1)
        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            val key = "$sky $w $h ${millis / 3_600_000}"
            val picture = pictures.get(key) ?: SpaceScene.picture(context, sky, w, h).also { pictures.put(key, it) }
            drawRect(ShaderBrush(picture.update(0f)))
        } else {
            // the picture is a GPU shader: a plain bitmap takes it through an offscreen render
            SpaceScene.still(context, sky, w, h, zoomed = 0f)?.let { drawImage(it.asImageBitmap()) }
        }
    }
}
