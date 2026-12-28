package io.github.janhurn9400.liquidy.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.provider.AlarmClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.design.DesignTokens
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sign

/**
 * The two app icons the original keeps live: Clock (moving hands) and Calendar (weekday and date). They are drawn by
 * the launcher for the device's clock and calendar apps, whatever icon pack is selected; an icon the user picked for
 * one of them by hand wins.
 */
object LiveIcons {
    enum class Kind { Clock, Calendar }

    /** Colours of one icon style. [plateTop]/[plateBottom] = 0: no plate (the caller draws glass behind). */
    data class Colors(
        val plateTop: Int, val plateBottom: Int,
        val ink: Int, val minorTick: Int, val second: Int, val weekday: Int, val hub: Int,
    )

    val DEFAULT = Colors(
        DesignTokens.LIVE_PLATE_TOP, DesignTokens.LIVE_PLATE_BOTTOM, DesignTokens.LIVE_INK, DesignTokens.LIVE_MINOR,
        DesignTokens.LIVE_SECOND, DesignTokens.LIVE_WEEKDAY, DesignTokens.LIVE_HUB,
    )

    private var font: Typeface? = null

    /** Moves on with every minute, time or date change; readers of [snapshot] and the calendar redraw with it. */
    var minute by mutableStateOf(0)
        private set

    private var receiver: BroadcastReceiver? = null

    fun start(context: Context) {
        val app = context.applicationContext
        font = runCatching { app.resources.getFont(R.font.inter_variable) }.getOrNull()
        if (receiver != null) return
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { minute++ }
        }.also {
            // the system sends the tick only while the screen is on
            app.registerReceiver(it, IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED); addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_SCREEN_ON)
            }, Context.RECEIVER_NOT_EXPORTED)
        }
    }

    fun stop(context: Context) {
        receiver?.let { runCatching { context.applicationContext.unregisterReceiver(it) } }
        receiver = null
    }

    /** Which packages are the device's clock and calendar: the default app for the job, else a well-known one. */
    fun packages(context: Context): Map<String, Kind> {
        val pm = context.packageManager
        fun find(intent: Intent, known: List<String>): String? {
            val chosen = runCatching { pm.resolveActivity(intent, 0)?.activityInfo?.packageName }.getOrNull()
            fun launchable(p: String) = runCatching { pm.getLaunchIntentForPackage(p) != null }.getOrDefault(false)
            return chosen?.takeIf { it != "android" && launchable(it) } ?: known.firstOrNull(::launchable)
        }
        return listOfNotNull(
            find(Intent(AlarmClock.ACTION_SHOW_ALARMS),
                listOf("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage"))
                ?.let { it to Kind.Clock },
            find(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
                listOf("com.google.android.calendar", "com.android.calendar", "org.lineageos.etar", "com.samsung.android.calendar"))
                ?.let { it to Kind.Calendar },
        ).toMap()
    }

    private class Shot(val second: Long, val minute: Int, val bitmap: ImageBitmap)
    private val shots = java.util.concurrent.ConcurrentHashMap<Pair<Kind, Int>, Shot>()

    /** The icon as a still picture of this moment, for places that need a bitmap (launch animation, settings rows). */
    fun snapshot(kind: Kind, sizePx: Int): ImageBitmap {
        val tick = minute
        val second = if (kind == Kind.Clock) System.currentTimeMillis() / 1000 else 0L
        shots[kind to sizePx]?.takeIf { it.second == second && it.minute == tick }?.let { return it.bitmap }
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), sizePx.toFloat(), kind, LocalDateTime.now(), DEFAULT)
        return bmp.frozen().asImageBitmap().also { shots[kind to sizePx] = Shot(second, tick, it) }
    }

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private val weights = java.util.concurrent.ConcurrentHashMap<Int, Typeface>()

    /** [font] at one weight, built once: setting the variation on every draw builds a new font each time. */
    private fun weighted(weight: Int): Typeface? {
        val base = font ?: return null
        return weights.getOrPut(weight) {
            Paint().apply { typeface = base; fontVariationSettings = "'wght' $weight" }.typeface ?: base
        }
    }

    private fun text(canvas: Canvas, s: String, x: Float, centreY: Float, size: Float, weight: Int, color: Int) {
        val p = paint(color).apply {
            typeface = weighted(weight)
            textSize = size
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(s, x, centreY + size * DesignTokens.LIVE_CAP_HEIGHT / 2, p)
    }

    /** Draws the icon into the square 0…[s] (the caller clips it to the squircle). */
    fun draw(canvas: Canvas, s: Float, kind: Kind, now: LocalDateTime, colors: Colors, withSecond: Boolean = true) {
        if (colors.plateTop != 0) canvas.drawRect(0f, 0f, s, s, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, s, colors.plateTop, colors.plateBottom, Shader.TileMode.CLAMP)
        })
        if (kind == Kind.Calendar) calendar(canvas, s, now, colors) else clock(canvas, s, now.toLocalTime(), colors, withSecond)
    }

    private fun calendar(canvas: Canvas, s: Float, now: LocalDateTime, colors: Colors) {
        val day = now.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()).removeSuffix(".")
        text(canvas, day, s / 2, s * DesignTokens.LIVE_CAL_WEEKDAY_Y, s * DesignTokens.LIVE_CAL_WEEKDAY_SIZE, 600, colors.weekday)
        text(canvas, now.format(DateTimeFormatter.ofPattern("d")), s / 2, s * DesignTokens.LIVE_CAL_DAY_Y,
            s * DesignTokens.LIVE_CAL_DAY_SIZE, 400, colors.ink)
    }

    private fun clock(canvas: Canvas, s: Float, t: LocalTime, colors: Colors, withSecond: Boolean) {
        val c = s / 2
        val stroke = paint(colors.ink).apply { strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
        // a line from radius [from] to [to], [deg] clockwise from 12
        fun ray(deg: Float, from: Float, to: Float, width: Float, color: Int) {
            val a = Math.toRadians(deg.toDouble())
            val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
            stroke.color = color; stroke.strokeWidth = width * s
            canvas.drawLine(c + dx * from * s, c + dy * from * s, c + dx * to * s, c + dy * to * s, stroke)
        }
        // the ticks end on a rounded square that follows the icon's outline
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0)
            val n = DesignTokens.LIVE_TICK_SQUARENESS
            val out = DesignTokens.LIVE_TICK_EDGE / (abs(sin(a)).toFloat().pow(n) + abs(cos(a)).toFloat().pow(n)).pow(1f / n)
            val major = i % 5 == 0
            val length = when {
                !major -> DesignTokens.LIVE_TICK_MINOR_LENGTH
                i % 15 == 0 -> DesignTokens.LIVE_TICK_CARDINAL_LENGTH
                else -> DesignTokens.LIVE_TICK_HOUR_LENGTH
            }
            ray(i * 6f, out - length, out, if (major) DesignTokens.LIVE_TICK_WIDTH else DesignTokens.LIVE_TICK_MINOR_WIDTH,
                if (major) colors.ink else colors.minorTick)
        }
        for ((label, deg) in listOf("12" to 0.0, "3" to 90.0, "6" to 180.0, "9" to 270.0)) {
            val a = Math.toRadians(deg)
            val r = s * DesignTokens.LIVE_NUMBER_RADIUS
            text(canvas, label, c + (sin(a) * r).toFloat(), c - (cos(a) * r).toFloat(), s * DesignTokens.LIVE_NUMBER_SIZE, 600, colors.ink)
        }
        fun hand(deg: Float, length: Float) {
            ray(deg, 0f, DesignTokens.LIVE_HAND_NECK, DesignTokens.LIVE_HAND_NECK_WIDTH, colors.ink)
            ray(deg, DesignTokens.LIVE_HAND_NECK, length, DesignTokens.LIVE_HAND_WIDTH, colors.ink)
        }
        val seconds = t.second + t.nano / 1e9f
        hand(((t.hour % 12) + t.minute / 60f) * 30f, DesignTokens.LIVE_HOUR_LENGTH)
        hand((t.minute + seconds / 60f) * 6f, DesignTokens.LIVE_MINUTE_LENGTH)
        canvas.drawCircle(c, c, s * DesignTokens.LIVE_HUB_OUTER, paint(colors.ink))
        if (withSecond) secondHand(canvas, s, seconds * 6f, colors)
    }

    /** The second hand with its hub, [deg] clockwise from 12: drawn alone where only it moves. */
    fun secondHand(canvas: Canvas, s: Float, deg: Float, colors: Colors) {
        val c = s / 2
        val a = Math.toRadians(deg.toDouble())
        val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
        val tail = -DesignTokens.LIVE_SECOND_TAIL * s; val tip = DesignTokens.LIVE_SECOND_LENGTH * s
        canvas.drawLine(c + dx * tail, c + dy * tail, c + dx * tip, c + dy * tip, paint(colors.second).apply {
            strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE; strokeWidth = DesignTokens.LIVE_SECOND_WIDTH * s
        })
        canvas.drawCircle(c, c, s * DesignTokens.LIVE_HUB_MIDDLE, paint(colors.second))
        canvas.drawCircle(c, c, s * DesignTokens.LIVE_HUB_INNER, paint(colors.hub))
    }
}
