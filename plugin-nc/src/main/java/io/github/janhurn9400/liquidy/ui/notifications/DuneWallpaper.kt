package io.github.janhurn9400.liquidy.ui.notifications

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * The built-in "Dunes" wallpaper, by day and by night: sky, three hazy mountain ridges and two sand dunes with a lit and a
 * shaded side. Our own drawing after a picture the user sent; no artwork or photo is used. All colours and shapes are
 * [ESTIMATED]. Drawn pixel by pixel once per size and kept.
 */
object DuneWallpaper {
    const val ID = "dunes"
    val styles = listOf("Light", "Dark")

    private class Palette(val sky: IntArray, val rock: IntArray, val rockLit: IntArray, val haze: Int, val sandLit: Int, val sand: Int, val shade: Int)

    private val day = Palette(intArrayOf(0x6C90B6, 0xA8BFD2, 0xF0D9BC, 0xF8C38C),
        intArrayOf(0x8F7E78, 0x6B5A4E, 0x453628), intArrayOf(0xC4A592, 0xB08A68, 0x8E6A48), 0xEBCDB0, 0xF2DCBA, 0xD2B089, 0x93714F)
    private val night = Palette(intArrayOf(0x070919, 0x151A36, 0x2E3359, 0x525078),
        intArrayOf(0x2E3254, 0x1D213C, 0x111427), intArrayOf(0x4A5078, 0x343A5E, 0x262B46), 0x4A4C74, 0x6D78A2, 0x333A5C, 0x10132A)

    private fun hash(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 0xFFFF) / 65535f
    }

    private fun smooth(t: Float) = t * t * (3 - 2 * t)

    private fun noise(x: Float, y: Float): Float {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val tx = smooth(x - xi)
        val ty = smooth(y - yi)
        val a = hash(xi, yi) + (hash(xi + 1, yi) - hash(xi, yi)) * tx
        val b = hash(xi, yi + 1) + (hash(xi + 1, yi + 1) - hash(xi, yi + 1)) * tx
        return a + (b - a) * ty
    }

    /** Sharp crests: straight runs between random heights, finer and fainter four times over. */
    private fun skyline(x: Float, seed: Int): Float {
        var f = 3.2f
        var amp = 0.62f
        var sum = 0f
        repeat(5) { o ->
            val at = x * f
            val i = floor(at).toInt()
            val t = at - i
            val a = hash(i, seed + o)
            sum += (a + (hash(i + 1, seed + o) - a) * (t * 0.6f + smooth(t) * 0.4f)) * amp
            f *= 2.3f; amp *= 0.46f
        }
        return sum - 0.25f
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val k = (t.coerceIn(0f, 1f) * 256).toInt()
        val r = (a shr 16 and 255) + (((b shr 16 and 255) - (a shr 16 and 255)) * k shr 8)
        val g = (a shr 8 and 255) + (((b shr 8 and 255) - (a shr 8 and 255)) * k shr 8)
        val bl = (a and 255) + (((b and 255) - (a and 255)) * k shr 8)
        return (r shl 16) or (g shl 8) or bl
    }

    private fun bezier(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
        val m = 1 - t
        return m * m * m * a + 3 * m * m * t * b + 3 * m * t * t * c + t * t * t * d
    }

    private val ridgeBase = floatArrayOf(0.605f, 0.648f, 0.690f)
    private val ridgeRise = floatArrayOf(0.125f, 0.105f, 0.075f)

    private fun render(p: Palette, w: Int, h: Int): IntArray {
        val ridge = Array(3) { i -> FloatArray(w) { x -> h * (ridgeBase[i] - ridgeRise[i] * skyline((x + 0.5f) / w, 11 + i * 31)) } }
        // the far dune climbs to the right, the near one falls from the left across it
        val far = FloatArray(w) { x -> h * bezier(0.775f, 0.800f, 0.640f, 0.690f, (x + 0.5f) / w) }
        val near = FloatArray(w) { x -> h * bezier(0.690f, 0.665f, 0.930f, 0.795f, (x + 0.5f) / w) }
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val v = (y + 0.5f) / h
            val sky = if (v < 0.3f) mix(p.sky[0], p.sky[1], v / 0.3f) else if (v < 0.47f) mix(p.sky[1], p.sky[2], (v - 0.3f) / 0.17f)
                else mix(p.sky[2], p.sky[3], (v - 0.47f) / 0.13f)
            for (x in 0 until w) {
                val u = (x + 0.5f) / w
                var c = sky
                for (i in 0 until 3) {
                    val d = y + 0.5f - ridge[i][x]
                    if (d <= -0.5f) continue
                    val below = d / h
                    // gullies running down and to one side, lit on their left
                    val at = u * (13f + i * 3) + below * 34f + noise(u * 9f, v * 30f + i * 7) * 3.4f + noise(u * 31f, v * 70f) * 1.2f
                    val fold = abs(noise(at, i * 13.7f + below * 9f) - 0.5f) * 2f
                    val side = noise(at + 0.35f, i * 13.7f + below * 9f) - noise(at - 0.35f, i * 13.7f + below * 9f)
                    var rock = mix(p.rock[i], p.rockLit[i], side * 0.95f + 0.2f * (1f - fold) + 0.25f * (noise(u * 90f, v * 170f) - 0.5f))
                    // mist in the valley at the foot of each range
                    rock = mix(rock, p.haze, smooth((below / 0.085f).coerceIn(0f, 1f)) * (0.75f - i * 0.17f))
                    c = mix(c, rock, d + 0.5f)
                }
                for (k in 0 until 2) {
                    val line = if (k == 0) far else near
                    val d = y + 0.5f - line[x]
                    if (d <= -0.5f) continue
                    val below = d / h
                    // the spine runs down from the crest and parts the lit face from the shaded one
                    val spine = if (k == 0) 0.70f - below * 1.9f + 0.09f * sin(below * 17f) else 0.20f + below * 2.3f + 0.10f * sin(below * 13f + 1f)
                    val across = if (k == 0) u - spine else spine - u
                    val shaded = (if (k == 0) 0.3f else 1f) * smooth((across * w / (if (k == 0) 40f else 3f) + 0.5f).coerceIn(0f, 1f)) * (1f - smooth((across / 0.45f).coerceIn(0f, 1f)) * 0.65f)
                    var sand = mix(p.sandLit, p.sand, below / 0.11f)
                    sand = mix(sand, p.shade, shaded * 0.78f + smooth((below / 0.4f).coerceIn(0f, 1f)) * 0.35f)
                    // wind ripples, finer towards the far side of the dune
                    val wave = sin((below * (if (k == 0) 620f else 430f) / (0.35f + below * 3f).coerceAtMost(1f) + u * 24f + noise(u * 6f, v * 18f) * 14f))
                    sand = mix(sand, if (wave > 0) p.sandLit else p.shade, abs(wave) * 0.065f * smooth((below / 0.05f).coerceIn(0f, 1f)))
                    if (k == 0) sand = mix(sand, p.haze, 0.22f)
                    sand = mix(sand, p.sandLit, (1f - d / (h * 0.004f)).coerceIn(0f, 1f) * 0.7f)
                    c = mix(c, sand, d + 0.5f)
                }
                // grain, which also keeps the sky from banding
                val g = ((hash(x, y) - 0.5f) * (if (v > 0.66f) 9f else 2.2f)).toInt()
                out[y * w + x] = (0xFF shl 24) or (((c shr 16 and 255) + g).coerceIn(0, 255) shl 16) or
                    (((c shr 8 and 255) + g).coerceIn(0, 255) shl 8) or ((c and 255) + g).coerceIn(0, 255)
            }
        }
        return out
    }

    private val cache = object : android.util.LruCache<String, Bitmap>(3) {}
    private const val MAP_WIDTH = 720

    @Synchronized
    private fun bitmap(variant: Int, w: Int, h: Int): Bitmap {
        val mw = minOf(w, MAP_WIDTH)
        val mh = (h.toLong() * mw / w).toInt().coerceAtLeast(1)
        val key = "$variant $mw $mh"
        return cache.get(key) ?: Bitmap.createBitmap(render(if (variant == 1) night else day, mw, mh), mw, mh, Bitmap.Config.ARGB_8888)
            .also { cache.put(key, it) }
    }

    fun DrawScope.drawDunes(variant: Int) {
        val w = size.width.toInt().coerceAtLeast(1)
        val h = size.height.toInt().coerceAtLeast(1)
        drawImage(bitmap(variant, w, h).asImageBitmap(), dstSize = IntSize(w, h))
    }
}
