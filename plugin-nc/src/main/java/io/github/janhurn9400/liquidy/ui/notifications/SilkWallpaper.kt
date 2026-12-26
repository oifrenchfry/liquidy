package io.github.janhurn9400.liquidy.ui.notifications

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

/**
 * The built-in "Silk" wallpaper: soft folds with thin light edges, in one colour. Our own drawing, in the manner of the
 * stock wallpaper in a filmed video of iOS 27 (RESEARCH "Silk wallpaper"): its styles (fixed, changing with the time of
 * day, any colour with a brightness slider) and the clock standing behind the middle fold. No Apple artwork.
 */
object SilkWallpaper {
    /** A colour ramp from the fold's shadow over its body to the light on it; [wash] tints the top (dawn, afternoon). */
    data class Ramp(val shadow: Color, val mid: Color, val high: Color, val wash: Color = Color.Transparent)

    const val ID = "silk"
    val styles = listOf("Silk", "Dynamic", "Colour")

    private val night = Ramp(Color(0xFF060523), Color(0xFF342C92), Color(0xFF969CFA))
    private val dawn = Ramp(Color(0xFF4A2E3E), Color(0xFFB98A9C), Color(0xFFFFEDE8), Color(0xFFE59A7C))
    private val day = Ramp(Color(0xFF4A3E46), Color(0xFFB0A6BC), Color(0xFFF0F4FF), Color(0xFFC48C74))
    private val evening = Ramp(Color(0xFF2E1B3A), Color(0xFF87558C), Color(0xFFFFC9B4), Color(0xFFD9704F))
    private val neutral = Ramp(Color(0xFF32343A), Color(0xFF9EA1AC), Color(0xFFF2F6FF))

    /** The sky's colours at [minute] of the day; only the afternoon is seen in the video, the rest is [ESTIMATED]. */
    fun dynamic(minute: Int): Ramp {
        val keys = listOf(0 to night, 300 to night, 420 to dawn, 600 to day, 960 to day, 1140 to evening, 1290 to night, 1440 to night)
        val i = keys.indexOfLast { it.first <= minute }.coerceIn(0, keys.size - 2)
        val (a, from) = keys[i]
        val (b, to) = keys[i + 1]
        val t = ((minute - a).toFloat() / (b - a)).coerceIn(0f, 1f)
        return Ramp(lerp(from.shadow, to.shadow, t), lerp(from.mid, to.mid, t), lerp(from.high, to.high, t), lerp(from.wash, to.wash, t))
    }

    /** "Colour": [argb] 0 = the neutral grey it starts with; [level] the slider, 0 light … 1 dark. */
    fun tinted(argb: Int, level: Float): Ramp {
        val base = if (argb == 0) neutral.mid else Color(argb)
        val t = level.coerceIn(0f, 1f) * 2f - 1f
        val mid = if (t < 0) lerp(base, Color.White, -t * 0.6f) else lerp(base, Color.Black, t * 0.7f)
        return Ramp(lerp(mid, Color.Black, 0.7f), mid, lerp(mid, Color.White, 0.72f))
    }

    fun ramp(style: Int, argb: Int, level: Float, minute: Int): Ramp = when (style) {
        0 -> night
        1 -> dynamic(minute)
        else -> tinted(argb, level)
    }

    // The folds on a 880 x 1912 canvas, back to front: the lit edge, then the corners that close the shape below it,
    // then the gradient across it (from, to) and its brightness at three places.
    private class Fold(val edge: FloatArray, val close: FloatArray, val from: FloatArray, val to: FloatArray, val at: FloatArray, val light: FloatArray)

    private fun f(vararg v: Int) = FloatArray(v.size) { v[it].toFloat() }
    private fun l(vararg v: Float) = v

    private val folds = listOf(
        Fold(f(262, -10, 300, 120, 396, 236, 548, 330, 700, 420, 812, 540, 890, 690), f(920, 1960, -40, 1960, -40, -40),
            f(880, 80), f(360, 660), l(0f, 0.45f, 1f), l(0.58f, 0.22f, 0.05f)),
        Fold(f(-10, 250, 110, 320, 250, 430, 420, 500, 600, 540, 750, 645, 890, 850), f(920, 1960, -40, 1960),
            f(120, 280), f(600, 900), l(0f, 0.4f, 1f), l(0.62f, 0.30f, 0.04f)),
        // the front folds: the clock stands behind this one
        Fold(f(-10, 660, 120, 738, 290, 798, 470, 778, 630, 712, 770, 698, 890, 736), f(920, 1960, -40, 1960),
            f(640, 720), f(200, 1180), l(0f, 0.45f, 1f), l(0.12f, 0.40f, 0.04f)),
        Fold(f(-10, 1110, 170, 1056, 360, 1080, 530, 1184, 660, 1335, 760, 1480, 890, 1565), f(920, 1960, -40, 1960),
            f(240, 1080), f(600, 1600), l(0f, 0.5f, 1f), l(0.34f, 0.08f, 0.03f)),
        Fold(f(-10, 1330, 130, 1424, 270, 1560, 368, 1710, 414, 1840, 424, 1930), f(-40, 1960),
            f(0, 1340), f(300, 1840), l(0f, 0.45f, 1f), l(0.62f, 0.24f, 0.03f)),
    )
    private const val FRONT = 2
    private val SHADE = floatArrayOf(46f, 34f, 24f, 15f, 7f)
    private val GLOW = floatArrayOf(44f, 28f, 16f, 8f)

    private fun colour(r: Ramp, v: Float, alpha: Float = 1f): Int =
        (if (v < 0.4f) lerp(r.shadow, r.mid, v / 0.4f) else lerp(r.mid, r.high, ((v - 0.4f) / 0.6f).coerceAtMost(1f))).copy(alpha = alpha).toArgb()

    /** A smooth line through [p] (x, y pairs). */
    private fun line(p: FloatArray): Path = Path().apply {
        moveTo(p[0], p[1])
        val n = p.size / 2
        fun x(i: Int) = p[i.coerceIn(0, n - 1) * 2]
        fun y(i: Int) = p[i.coerceIn(0, n - 1) * 2 + 1]
        for (i in 0 until n - 1) cubicTo(x(i) + (x(i + 1) - x(i - 1)) / 6, y(i) + (y(i + 1) - y(i - 1)) / 6,
            x(i + 1) - (x(i + 2) - x(i)) / 6, y(i + 1) - (y(i + 2) - y(i)) / 6, x(i + 1), y(i + 1))
    }

    private fun draw(canvas: Canvas, r: Ramp, first: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun gradient(ax: Float, ay: Float, bx: Float, by: Float, at: FloatArray, light: FloatArray) {
            paint.shader = LinearGradient(ax, ay, bx, by, IntArray(light.size) { colour(r, light[it]) }, at, Shader.TileMode.CLAMP)
        }
        if (first == 0) {
            gradient(0f, 0f, 880f, 840f, l(0f, 0.45f, 1f), l(0.42f, 0.10f, 0.20f))
            canvas.drawPaint(paint)
        }
        // soft shadow and light along each edge as a few wide faint strokes: no blur, so the slider can redraw it live
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x16000000 }
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = colour(r, 1f, 0.07f) }
        val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.6f; color = colour(r, 1f, 0.75f) }
        for (i in first until folds.size) {
            val fold = folds[i]
            val edge = line(fold.edge)
            val shape = Path(edge).apply {
                var c = 0
                while (c < fold.close.size) { lineTo(fold.close[c], fold.close[c + 1]); c += 2 }
                close()
            }
            for (width in SHADE) { shade.strokeWidth = width; canvas.drawPath(edge, shade) }
            gradient(fold.from[0], fold.from[1], fold.to[0], fold.to[1], fold.at, fold.light)
            canvas.drawPath(shape, paint)
            canvas.save()
            canvas.clipPath(shape)
            for (width in GLOW) { glow.strokeWidth = width; canvas.drawPath(edge, glow) }
            canvas.restore()
            canvas.drawPath(edge, rim)
        }
        if (first == 0 && r.wash.alpha > 0f) {
            paint.shader = LinearGradient(0f, 0f, 0f, 1040f, r.wash.copy(alpha = 0.43f * r.wash.alpha).toArgb(), r.wash.copy(alpha = 0f).toArgb(), Shader.TileMode.CLAMP)
            canvas.drawPaint(paint)
        }
    }

    private val cache = object : android.util.LruCache<String, Bitmap>(4) {}

    /** The whole wallpaper, or ([front]) only the folds the clock stands behind, on transparent. */
    fun bitmap(r: Ramp, w: Int, h: Int, front: Boolean = false): Bitmap {
        val key = "$r $w $h $front"
        cache.get(key)?.let { return it }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.scale(w / 880f, h / 1912f)
        draw(canvas, r, if (front) FRONT else 0)
        cache.put(key, out)
        return out
    }
}
