package io.github.janhurn9400.liquidy.ui.notifications

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * The built-in "Silk" wallpaper: translucent folds gathered beyond the right edge and fanning out to the left, with thin
 * lit edges. Our own drawing with the qualities of the stock wallpaper in a filmed video of iOS 27 (RESEARCH "Silk
 * wallpaper"): its styles (fixed, changing with the time of day, any colour with a brightness slider) and the clock
 * standing behind the middle fold. No Apple artwork.
 *
 * The folds are worked out once per size into a map of light, hue and cover; a colour is then only a table lookup, so
 * the slider and the styles redraw quickly.
 */
object SilkWallpaper {
    /** A fold's shadow, body and the light on it. */
    data class Ramp(val shadow: Color, val mid: Color, val high: Color)
    /** Two hues: [top] flows into [bottom] down the picture. */
    data class Look(val top: Ramp, val bottom: Ramp)

    const val ID = "silk"
    val styles = listOf("Dark", "Light", "Dynamic", "Colour")
    const val DYNAMIC = 2
    const val COLOUR = 3

    private fun ramp(shadow: Long, mid: Long, high: Long) = Ramp(Color(shadow), Color(mid), Color(high))
    // dark and light: [MEASURED visually] from the two colourways in a picture the user sent
    private val night = Look(ramp(0xFF090A14, 0xFF343457, 0xFF9C9CCB), ramp(0xFF070914, 0xFF27304F, 0xFF8EA6D2))
    private val daylight = Look(ramp(0xFF5A3E26, 0xFFC39A70, 0xFFFFF4E2), ramp(0xFF4C4658, 0xFFACA2B0, 0xFFF6F1EC))
    private val dawn = Look(ramp(0xFF4A2E40, 0xFFBE869A, 0xFFFFE6DC), ramp(0xFF3E3656, 0xFF9A88B8, 0xFFF6EAFF))
    private val day = Look(ramp(0xFF4E383E, 0xFFB292A0, 0xFFFFECE8), ramp(0xFF343652, 0xFF929AC0, 0xFFEAF2FF))
    private val evening = Look(ramp(0xFF3A1C2E, 0xFF9C5874, 0xFFFFCCB0), ramp(0xFF1E1A48, 0xFF5A4C98, 0xFFD6C4FF))
    private val neutral = Look(ramp(0xFF2E2B2D, 0xFF928D92, 0xFFFAF6F6), ramp(0xFF22262E, 0xFF848EA0, 0xFFECF4FF))

    private fun lerp(a: Ramp, b: Ramp, t: Float) = Ramp(lerp(a.shadow, b.shadow, t), lerp(a.mid, b.mid, t), lerp(a.high, b.high, t))

    /** The sky's colours at [minute] of the day; only the afternoon is seen in the video, the rest is [ESTIMATED]. */
    fun dynamic(minute: Int): Look {
        val keys = listOf(0 to night, 300 to night, 420 to dawn, 600 to day, 960 to day, 1140 to evening, 1290 to night, 1440 to night)
        val i = keys.indexOfLast { it.first <= minute }.coerceIn(0, keys.size - 2)
        val (a, from) = keys[i]
        val (b, to) = keys[i + 1]
        val t = ((minute - a).toFloat() / (b - a)).coerceIn(0f, 1f)
        return Look(lerp(from.top, to.top, t), lerp(from.bottom, to.bottom, t))
    }

    /** "Colour": [argb] 0 = the neutral grey it starts with; [level] the slider, 0 light … 1 dark. */
    fun tinted(argb: Int, level: Float): Look {
        val t = level.coerceIn(0f, 1f) * 2f - 1f
        fun shade(c: Color) = if (t < 0) lerp(c, Color.White, -t * 0.5f) else lerp(c, Color.Black, t * 0.65f)
        fun leveled(r: Ramp) = Ramp(shade(r.shadow), shade(r.mid), shade(r.high))
        if (argb == 0) return Look(leveled(neutral.top), leveled(neutral.bottom))
        val r = (argb shr 16 and 255) / 255f
        val g = (argb shr 8 and 255) / 255f
        val b = (argb and 255) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val light = (max + min) / 2
        val span = max - min
        val sat = if (span == 0f) 0f else span / (1f - abs(2 * light - 1f))
        val hue = when {
            span == 0f -> 0f
            max == r -> 60f * (((g - b) / span) % 6f)
            max == g -> 60f * ((b - r) / span + 2f)
            else -> 60f * ((r - g) / span + 4f)
        }
        // softer than the swatch, and two neighbouring hues
        val s = sat.coerceIn(0f, 0.5f)
        fun hsl(turn: Float, l: Float, k: Float) = Color.hsl((hue + turn + 720f) % 360f, s * k, l.coerceIn(0f, 1f))
        fun one(turn: Float, lift: Float) = leveled(Ramp(hsl(turn, light * 0.14f, 0.7f),
            hsl(turn, (light * 0.82f).coerceIn(0.3f, 0.72f) + lift, 0.75f + 0.25f * (sat - s)), hsl(turn, light.coerceAtMost(0.6f) * 0.6f + 0.57f, 1f)))
        return Look(one(16f, 0f), one(-20f, -0.03f))
    }

    fun look(style: Int, argb: Int, level: Float, minute: Int): Look = when (style) {
        0 -> night
        1 -> daylight
        DYNAMIC -> dynamic(minute)
        else -> tinted(argb, level)
    }

    /**
     * One fold: its edge as a curve from where they gather (beyond the right side) to the left side (four heights, shares
     * of the screen), the light on the edge and deep in the body, how far the light reaches down, how much it hides, where
     * along it the edge is brightest, and its place between the two hues.
     */
    private class Fold(val y0: Float, val y1: Float, val y2: Float, val y3: Float, val lit: Float, val deep: Float,
                       val reach: Float, val opacity: Float, val peak: Float, val hue: Float)

    private val folds = listOf(
        Fold(0.310f, 0.125f, 0.025f, -0.135f, 0.50f, 0.14f, 0.18f, 0.75f, 0.75f, 0.05f),
        Fold(0.405f, 0.310f, 0.020f, -0.120f, 0.66f, 0.09f, 0.16f, 1.00f, 0.55f, 0.10f),
        Fold(0.420f, 0.355f, 0.135f, 0.045f, 0.56f, 0.09f, 0.13f, 0.78f, 0.35f, 0.20f),
        Fold(0.445f, 0.360f, 0.190f, 0.200f, 0.66f, 0.07f, 0.11f, 0.85f, 0.70f, 0.30f),
        // the front fold: the clock stands behind this one
        Fold(0.425f, 0.270f, 0.378f, 0.285f, 0.76f, 0.13f, 0.22f, 1.00f, 0.50f, 0.55f),
        Fold(0.460f, 0.475f, 0.435f, 0.575f, 0.46f, 0.05f, 0.12f, 0.80f, 0.70f, 0.75f),
        Fold(0.500f, 0.545f, 0.685f, 0.715f, 0.52f, 0.04f, 0.14f, 0.92f, 0.42f, 0.90f),
        Fold(0.570f, 0.645f, 0.895f, 0.985f, 0.36f, 0.02f, 0.13f, 1.00f, 0.30f, 1.00f),
    )
    private const val FRONT = 4

    private const val LIGHTS = 512
    private const val HUES = 32
    private const val MAP_WIDTH = 720
    private const val STEPS = 512
    // The clock is a fixed size in points, the folds are shares of the screen: the folds are moved up or down so that
    // the front one crosses the digits at the same place on a phone, an open foldable and a tablet either way round.
    private const val FRONT_DRAWN = 0.3306f   // where the front fold lies in the middle, as drawn (share of the height)
    private const val FRONT_PT = 316f         // where it should lie: two thirds down the tall clock [ESTIMATED]

    /** Where the front fold belongs on this screen, as a share of its height. */
    fun frontAt(screenHeightPt: Float) = (FRONT_PT / screenHeightPt).coerceIn(0.22f, 0.45f)

    private fun screenFrontAt(): Float {
        val m = android.content.res.Resources.getSystem().displayMetrics
        return frontAt(m.heightPixels / m.density)
    }

    /** Curves of the light by distance, as tables: the body below an edge, its second glow, and the fade of a sheer fold. */
    private val body = FloatArray(STEPS) { val t = it / 128f; exp(-t * t * 1.6f - t * 0.5f) }
    private val second = FloatArray(STEPS) { val t = it / 128f; exp(-((t - 1.9f) / 0.8f).let { d -> d * d }) }
    private val sheer = FloatArray(STEPS) { exp(-it / 128f * 3f) }
    private val fall = FloatArray(STEPS) { exp(-it / 64f) } // exp(-x), x in 0…8

    private fun step(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** Light (9 bits), hue (5 bits) and how much of a pixel the front folds cover (8 bits), for every pixel. */
    private fun map(w: Int, h: Int, at: Float): IntArray {
        val n = folds.size
        val edge = Array(n) { FloatArray(w) }
        val norm = Array(n) { FloatArray(w) }
        val lit = Array(n) { FloatArray(w) }
        val glow = Array(n) { FloatArray(w) }
        val perReach = Array(n) { FloatArray(w) }
        val rim = Array(n) { FloatArray(w) }
        for (i in 0 until n) {
            val f = folds[i]
            for (x in 0 until w) {
                val s = (1.13f - (x + 0.5f) / w) / 1.13f
                val m = 1 - s
                val y = m * m * m * f.y0 + 3 * m * m * s * f.y1 + 3 * m * s * s * f.y2 + s * s * s * f.y3
                edge[i][x] = h * if (y < FRONT_DRAWN) y * at / FRONT_DRAWN else at + (y - FRONT_DRAWN) * (1 - at) / (1 - FRONT_DRAWN)
                // the light on an edge comes and goes along it
                val along = exp(-((s - f.peak) / 0.42f).let { it * it })
                val bright = along * sqrt(along)
                lit[i][x] = f.deep + (f.lit - f.deep) * (0.25f + 0.75f * along)
                glow[i][x] = 0.10f * along
                perReach[i][x] = 128f / (f.reach * h * (0.55f + 0.45f * step(0f, 0.6f, s)))
                rim[i][x] = (if (i == FRONT) 0.45f + 0.55f * bright else 0.10f + 0.90f * bright) * step(0.02f, 0.22f, s)
            }
            for (x in 0 until w) {
                val slope = edge[i][minOf(x + 1, w - 1)] - edge[i][maxOf(x - 1, 0)]
                val dx = (minOf(x + 1, w - 1) - maxOf(x - 1, 0)).coerceAtLeast(1)
                norm[i][x] = 1f / sqrt(1f + (slope / dx) * (slope / dx))
            }
        }
        // an edge is about a point wide at 440 points across
        val unit = w / 440f
        val out = IntArray(w * h)
        val perShadow = FloatArray(n) { 64f / ((if (it == FRONT) 0.034f else 0.022f) * h) }
        val perGlow = 64f / (0.006f * h)
        // rows don't depend on each other: all cores, this is waited for while the Lock Screen comes up
        java.util.stream.IntStream.range(0, h).parallel().forEach { y ->
            val v = (y + 0.5f) / h
            val calm = 1f - 0.55f * step(0.66f, 1f, v)
            for (x in 0 until w) {
                val u = (x + 0.5f) / w
                var light = 0.17f + 0.22f * step(1f, 0f, v * 1.4f + u * 0.8f) - 0.05f * step(0f, 1f, u) * step(0.5f, 0f, v)
                var hue = step(0f, 0.75f, v + 0.15f * u - 0.08f)
                var front = 0f
                for (i in 0 until n) {
                    val d = (y + 0.5f - edge[i][x]) * norm[i][x]
                    val cover = (d / unit + 0.5f).coerceIn(0f, 1f)
                    if (cover < 1f) {
                        // a soft shade on what lies behind, no hard shadow
                        val at = (maxOf(-d, 0f) * perShadow[i]).toInt()
                        if (at < STEPS) light *= 1f - (if (i == FRONT) 0.55f else 0.30f) * fall[at] * (1f - cover)
                    }
                    if (cover > 0f) {
                        val f = folds[i]
                        val t = (maxOf(d, 0f) * perReach[i][x]).toInt().coerceAtMost(STEPS - 1)
                        val own = f.deep + (lit[i][x] - f.deep) * body[t] + glow[i][x] * second[t]
                        val a = cover * (f.opacity + (1f - f.opacity) * sheer[t])
                        light = light * (1f - a) + own * a
                        hue += (f.hue - hue) * cover * 0.6f
                        val g = (maxOf(d, 0f) * perGlow).toInt()
                        if (g < STEPS) light += fall[g] * cover * glow[i][x] * 1.6f
                        if (i >= FRONT) front += (1f - front) * cover
                    }
                    val line = 1.15f - abs(d / unit - 0.5f) / 0.9f
                    if (line > 0f) light += (1f - light) * minOf(line, 1f) * rim[i][x] * 0.85f
                }
                out[y * w + x] = ((light * calm).coerceIn(0f, 1f) * (LIGHTS - 1) + 0.5f).toInt() or
                    ((hue.coerceIn(0f, 1f) * (HUES - 1) + 0.5f).toInt() shl 9) or ((front * 255 + 0.5f).toInt() shl 14)
            }
        }
        return out
    }

    /** Every light and hue as a colour, four times with a different rounding: neighbours mix them, so nothing bands. */
    private fun table(look: Look): IntArray {
        val out = IntArray(LIGHTS * HUES * 4)
        fun at(r: Ramp, v: Float) = if (v < 0.42f) lerp(r.shadow, r.mid, v / 0.42f) else lerp(r.mid, r.high, (v - 0.42f) / 0.58f)
        val offsets = floatArrayOf(-0.375f, 0.125f, 0.375f, -0.125f) // a 2 x 2 ordered dither
        for (l in 0 until LIGHTS) {
            val v = l / (LIGHTS - 1f)
            val a = at(look.top, v)
            val b = at(look.bottom, v)
            for (m in 0 until HUES) {
                val t = m / (HUES - 1f)
                val r = (a.red + (b.red - a.red) * t) * 255
                val g = (a.green + (b.green - a.green) * t) * 255
                val bl = (a.blue + (b.blue - a.blue) * t) * 255
                for (k in 0 until 4) {
                    val o = offsets[k] + 0.5f
                    out[((l or (m shl 9)) shl 2) or k] = (0xFF shl 24) or ((r + o).toInt().coerceIn(0, 255) shl 16) or
                        ((g + o).toInt().coerceIn(0, 255) shl 8) or (bl + o).toInt().coerceIn(0, 255)
                }
            }
        }
        return out
    }

    // Cards and tint samples have their own room: otherwise a row of them pushes the screen-sized work out, and it is redone.
    private const val SMALL_WIDTH = 400
    private val maps = object : android.util.LruCache<String, IntArray>(3) {}
    private val cache = object : android.util.LruCache<String, Bitmap>(3) {}
    private val smallMaps = object : android.util.LruCache<String, IntArray>(2) {}
    private val small = object : android.util.LruCache<String, Bitmap>(8) {}

    /** The whole wallpaper, or ([front]) only the folds the clock stands behind, on transparent. */
    @Synchronized
    fun bitmap(look: Look, w: Int, h: Int, front: Boolean = false, at: Float = screenFrontAt()): Bitmap {
        val key = "$look $w $h $front $at"
        val pictures = if (w < SMALL_WIDTH) small else cache
        pictures.get(key)?.let { return it }
        // large screens are filled from a smaller map: a third of the work, the soft folds lose nothing
        val mw = minOf(w, MAP_WIDTH)
        val mh = (h.toLong() * mw / w).toInt().coerceAtLeast(1)
        val id = "$mw $mh $at"
        val keep = if (w < SMALL_WIDTH) smallMaps else maps
        val map = keep.get(id) ?: map(mw, mh, at).also { keep.put(id, it) }
        val table = table(look)
        val pixels = IntArray(mw * mh)
        java.util.stream.IntStream.range(0, mh).parallel().forEach { y -> for (x in 0 until mw) {
            val p = map[y * mw + x]
            val c = table[((p and 0x3FFF) shl 2) or ((x and 1) or (y and 1 shl 1))]
            pixels[y * mw + x] = if (front) (c and 0xFFFFFF) or ((p ushr 14) shl 24) else c
        } }
        var out = Bitmap.createBitmap(pixels, mw, mh, Bitmap.Config.ARGB_8888)
        if (mw != w || mh != h) out = Bitmap.createScaledBitmap(out, w, h, true)
        pictures.put(key, out)
        return out
    }
}
