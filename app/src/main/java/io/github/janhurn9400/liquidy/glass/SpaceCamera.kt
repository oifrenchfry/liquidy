package io.github.janhurn9400.liquidy.glass

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import io.github.janhurn9400.liquidy.motion.Motion
import kotlin.math.ln
import kotlin.math.exp

/**
 * Zoom on unlock for the space wallpapers, as the Astronomy wallpaper does it: the Lock Screen shows the whole scene, and
 * unlocking flies the camera to a closer view, which the Home Screen keeps. Which view is the user's choice. The wallpaper
 * service, the glass and the stills all read this one camera, so they stay in line.
 */
object SpaceCamera {
    enum class View { RightEdge, LeftEdge, Horizon, Overhead, CloseUp }

    const val OFF = 0
    const val CHANGING = 6 // 1…5 = one [View]

    private const val PREFS = "space_camera"

    var mode by mutableIntStateOf(1)
        private set
    private var turn by mutableIntStateOf(0)
    private var locked = false
    private var since = 0L // start of the flight, 0 = none

    fun load(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        mode = p.getInt("mode", 1).coerceIn(OFF, CHANGING)
        turn = p.getInt("turn", 0)
    }

    fun choose(context: Context, value: Int) {
        mode = value
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("mode", value).apply()
    }

    /** The view unlocking flies to, null = no zoom. */
    val view: View? get() = when (mode) {
        OFF -> null
        CHANGING -> View.entries[turn.mod(View.entries.size)]
        else -> View.entries[mode - 1]
    }

    /** The screen is off or locked: the whole scene again. */
    @Synchronized
    fun lock(context: Context) {
        if (locked) return
        locked = true
        since = 0L
        if (mode == CHANGING) {
            turn++
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("turn", turn).apply()
        }
    }

    /** Unlocked: fly in. Without animations (or in battery saver) the close view is simply there. */
    @Synchronized
    fun unlock(context: Context) {
        if (!locked) return
        locked = false
        val still = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f ||
            context.getSystemService(PowerManager::class.java).isPowerSaveMode
        since = if (still) 0L else SystemClock.uptimeMillis()
    }

    /** For a wallpaper that becomes visible: follow the lock state, whatever broadcasts were missed. */
    fun sync(context: Context) {
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked) lock(context) else unlock(context)
    }

    /** 0 = the Lock Screen's picture … 1 = the close view. */
    @Synchronized
    fun progress(): Float {
        if (locked || mode == OFF) return 0f
        if (since == 0L) return 1f
        val t = ((SystemClock.uptimeMillis() - since) / (Motion.astronomyZoom.value * 1000f)).coerceIn(0f, 1f)
        if (t >= 1f) { since = 0L; return 1f }
        return if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f
    }

    /**
     * Whether the flight is going on, i.e. frames are wanted at full rate. Goes by the clock: with the zoom switched off
     * nothing reads [progress] to its end, and the wallpaper stayed at 60 frames a second from the first unlock on.
     */
    @get:Synchronized
    val flying: Boolean get() = mode != OFF && since != 0L && SystemClock.uptimeMillis() - since < Motion.astronomyZoom.value * 1000f

    /**
     * The camera that shows the scene point ([x0], [y0]) at ([x1], [y1]) on screen, [zoom] times as large, [progress] of
     * the way there: scene = screen × result[0] + (result[1], result[2]).
     */
    fun transform(x0: Float, y0: Float, x1: Float, y1: Float, zoom: Float, progress: Float): FloatArray {
        val k = exp(ln(zoom) * progress) // even zooming speed
        val x = x0 + (x1 - x0) * progress
        val y = y0 + (y1 - y0) * progress
        return floatArrayOf(1f / k, x0 - x / k, y0 - y / k)
    }
}
