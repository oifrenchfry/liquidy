package io.github.janhurn9400.liquidy.ui.notifications

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The built-in "Dunes" wallpaper, by day and by night: sky, a mountain range and a sand dune in front. Our own drawing
 * after a picture the user sent; no artwork or photo is used. The mountains are a made-up landscape seen in perspective
 * and lit from the left, column by column from near to far; the dune is shaded below its crest line. All colours and
 * shapes are [ESTIMATED]. Drawn once per size and kept.
 */
object DuneWallpaper {
    const val ID = "dunes"
    val styles = listOf("Light", "Dark")

    private class Palette(val sky: IntArray, val rock: Int, val haze: Int, val lit: Int, val mid: Int, val shade: Int,
                          val sun: FloatArray, val ambient: FloatArray, val ripple: Float, val grain: Float)

    private val day = Palette(intArrayOf(0x688EB6, 0xA2BCD0, 0xEED8BE, 0xF8C48E), 0x5C4838, 0xE6C8AC, 0xF0D6B2, 0xB89674, 0x5C483A,
        floatArrayOf(1.12f, 0.98f, 0.82f), floatArrayOf(0.40f, 0.40f, 0.46f), 1f, 12f)
    private val night = Palette(intArrayOf(0x050714, 0x121630, 0x2C3054, 0x545276), 0x2C2C42, 0x4A4A6E, 0x8088B2, 0x40466A, 0x14172C,
        floatArrayOf(0.62f, 0.74f, 1.1f), floatArrayOf(0.16f, 0.19f, 0.34f), 0.55f, 7f)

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

    private fun step(a: Float, b: Float, x: Float) = smooth(((x - a) / (b - a)).coerceIn(0f, 1f))

    /** How high the land is at [x] across and [z] away: sharp ridges, finer and fainter six times over. */
    private fun height(x: Float, z: Float): Float {
        val env = step(8.5f, 29f, z) * (1f - 0.25f * step(52f, 72f, z))
        if (env <= 0f) return 0f
        var sum = 0f
        var amp = 1f
        var f = 0.085f
        var prev = 1f
        for (o in 0 until 6) {
            var n = 1f - abs(2f * noise(x * f + o * 17.3f, z * f + o * 5.1f) - 1f)
            n *= n
            sum += n * amp * prev
            prev = (n * 1.6f).coerceAtMost(1f)
            amp *= 0.5f
            f *= 2.15f
        }
        return sum * 5.6f * env * (0.45f + 0.75f * noise(x * 0.045f + 3.1f, z * 0.03f))
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val k = (t.coerceIn(0f, 1f) * 256).toInt()
        val r = (a shr 16 and 255) + (((b shr 16 and 255) - (a shr 16 and 255)) * k shr 8)
        val g = (a shr 8 and 255) + (((b shr 8 and 255) - (a shr 8 and 255)) * k shr 8)
        val bl = (a and 255) + (((b and 255) - (a and 255)) * k shr 8)
        return (r shl 16) or (g shl 8) or bl
    }

    private fun add(c: Int, by: Float): Int = ((((c shr 16 and 255) + by).toInt().coerceIn(0, 255)) shl 16) or
        ((((c shr 8 and 255) + by).toInt().coerceIn(0, 255)) shl 8) or ((c and 255) + by).toInt().coerceIn(0, 255)

    private fun lit(c: Int, p: Palette, diffuse: Float): Int {
        fun channel(shift: Int, k: Int) = ((c shr shift and 255) * (p.ambient[k] + p.sun[k] * diffuse * 0.95f)).toInt().coerceIn(0, 255)
        return (channel(16, 0) shl 16) or (channel(8, 1) shl 8) or channel(0, 2)
    }

    // the two dune crests (x, height), shares of the screen
    private val crest = floatArrayOf(-0.1f, 0.690f, 0.12f, 0.712f, 0.34f, 0.752f, 0.52f, 0.778f, 0.70f, 0.772f, 0.88f, 0.748f, 1.1f, 0.742f)
    private val behind = floatArrayOf(-0.1f, 0.80f, 0.3f, 0.79f, 0.6f, 0.752f, 0.8f, 0.728f, 1.1f, 0.722f)

    /** A smooth line through (x, y) pairs. */
    private fun curve(p: FloatArray, u: Float): Float {
        val n = p.size / 2
        var i = 0
        while (i < n - 2 && u > p[(i + 1) * 2]) i++
        fun x(k: Int) = p[k * 2]
        fun y(k: Int) = p[k * 2 + 1]
        fun slope(k: Int): Float { val a = maxOf(k - 1, 0); val b = minOf(k + 1, n - 1); return (y(b) - y(a)) / (x(b) - x(a)) }
        val d = x(i + 1) - x(i)
        val t = (u - x(i)) / d
        val t2 = t * t
        val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * y(i) + (t3 - 2 * t2 + t) * d * slope(i) + (-2 * t3 + 3 * t2) * y(i + 1) + (t3 - t2) * d * slope(i + 1)
    }

    /** One column of the picture: sky, then the range from near to far, then the dunes over it. */
    private fun column(p: Palette, out: IntArray, x: Int, w: Int, h: Int) {
        val u = (x + 0.5f) / w
        val tall = h * 2 // twice the rows, averaged at the end: smooth skylines
        val rows = IntArray(tall)
        for (y in 0 until tall) {
            val v = (y + 0.5f) / tall
            rows[y] = if (v < 0.3f) mix(p.sky[0], p.sky[1], v / 0.3f) else if (v < 0.5f) mix(p.sky[1], p.sky[2], (v - 0.3f) / 0.2f)
                else mix(p.sky[2], p.sky[3], (v - 0.5f) / 0.1f)
        }
        // the view: as wide as 1 : 0.62 of the height, the horizon at 0.6, seen from 2.5 up
        val across = ((x + 0.5f) - w / 2f) / (h * 0.62f)
        val sunX = -0.89f
        val sunY = 0.43f
        val sunZ = -0.13f
        var top = tall
        var z = 9f
        while (z < 72f) {
            val gx = across * z
            val ground = height(gx, z)
            val sy = (tall * (0.6f + (2.5f - ground) * 0.62f / z)).toInt().coerceIn(0, tall)
            if (sy < top) {
                val e = maxOf(0.03f, z * 0.004f)
                val nx = (height(gx - e, z) - height(gx + e, z)) / (2 * e)
                val nz = (height(gx, z - e) - height(gx, z + e)) / (2 * e)
                val diffuse = ((nx * sunX + sunY + nz * sunZ) / sqrt(nx * nx + 1f + nz * nz)).coerceIn(0f, 1f)
                var colour = lit(p.rock, p, diffuse)
                colour = add(colour, (noise(gx * 2.3f, z * 2.3f) - 0.5f) * 22f)
                // further ranges pale into the haze, a little mist at their feet
                val haze = (step(17f, 58f, z) * 0.80f + 0.10f * (1f - ground / 1.5f).coerceIn(0f, 1f) * step(24f, 34f, z)).coerceAtMost(0.9f)
                colour = mix(colour, p.haze, haze)
                rows.fill(colour, sy, top)
                top = sy
            }
            z += maxOf(0.02f, z * 0.0065f)
        }
        val farLine = curve(behind, u)
        val nearLine = curve(crest, u)
        for (y in 0 until h) {
            val v = (y + 0.5f) / h
            var c = mix2(rows[y * 2], rows[y * 2 + 1])
            val grain = hash(x, y) - 0.5f
            var d = v - farLine
            var cover = (d * h / 1.5f + 0.5f).coerceIn(0f, 1f)
            if (cover > 0f) c = mix(c, add(mix(mix(p.lit, p.mid, 0.04f), p.mid, step(0f, 0.035f, d)), grain * 7f), cover)
            d = v - nearLine
            cover = (d * h / 1.5f + 0.5f).coerceIn(0f, 1f)
            if (cover > 0f) {
                var sand = mix(p.lit, p.mid, step(0f, 0.06f, d))
                // the hollow under the crest on the right, and the flank turned from the sun lower down
                fun spot(cu: Float, wu: Float, cd: Float, wd: Float): Float {
                    val a = (u - cu) / wu
                    val b = (d - cd) / wd
                    return exp(-a * a - b * b)
                }
                sand = mix(sand, p.shade, spot(0.78f, 0.24f, 0.045f, 0.035f) * 0.55f + step(0.03f, 0.30f, d) * 0.75f +
                    step(0.5f, 0f, u) * step(0f, 0.16f, d) * 0.35f)
                sand = mix(sand, p.lit, spot(0.55f, 0.22f, 0.085f, 0.055f) * 0.55f)
                // wind ripples: fine lines following the flank
                val amp = step(0.012f, 0.08f, d) * (0.35f + 0.65f * step(0.75f, 0.15f, u)) * (0.6f + 0.8f * noise(u * 4f, v * 7f))
                if (amp > 0f) {
                    val warp = noise(u * 5f, v * 12f) * 1.6f + noise(u * 13f, v * 30f) * 0.5f
                    val phase = sqrt(maxOf(d, 0f)) * 270f - u * 76f + warp * 4f
                    sand = add(sand, (sin(phase) + 0.35f * sin(2 * phase + 1.2f)) * amp * 7f * p.ripple)
                }
                sand = add(sand, grain * p.grain)
                // light catching the crest
                val edge = (d - 0.0016f) / 0.0022f
                if (d > -0.001f && edge < 3f) sand = mix(sand, add(p.lit, 24f), exp(-edge * edge) * 0.8f)
                c = mix(c, sand, cover)
            } else c = add(c, grain * 2.2f) // grain keeps the sky from banding
            out[y * w + x] = (0xFF shl 24) or c
        }
    }

    private fun mix2(a: Int, b: Int) = ((a and 0xFEFEFE) shr 1) + ((b and 0xFEFEFE) shr 1)

    private fun render(p: Palette, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        (0 until threads).map { t ->
            kotlin.concurrent.thread { var x = t; while (x < w) { column(p, out, x, w, h); x += threads } }
        }.forEach { it.join() }
        return out
    }

    private val cache = object : android.util.LruCache<String, Bitmap>(3) {}
    private const val MAP_WIDTH = 600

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
