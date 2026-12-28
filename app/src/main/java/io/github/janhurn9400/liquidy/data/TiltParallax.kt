package io.github.janhurn9400.liquidy.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * How far the phone is tilted from the way it has been held lately, -1…1 each way. The resting position follows slowly, so
 * any angle becomes the middle again. Listens only between [start] and [stop].
 */
class TiltParallax(private val context: Context, private val onTilt: (Float, Float) -> Unit) : SensorEventListener {
    private var tilt = Tilt()
    private var lastRotation = -1

    fun start() {
        // "Remove animations" also stops this
        if (android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return
        val sensors = context.getSystemService(SensorManager::class.java) ?: return
        val gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        context.getSystemService(SensorManager::class.java)?.unregisterListener(this)
        onTilt(0f, 0f)
    }

    override fun onSensorChanged(e: SensorEvent) {
        // the sensor's axes are the device's, not the screen's: turn them with the display (tablet, unfolded foldable)
        val rotation = context.getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: android.view.Surface.ROTATION_0
        if (rotation != lastRotation) { tilt = Tilt(); lastRotation = rotation }
        val (gx, gy) = toScreen(e.values[0], e.values[1], rotation)
        val (x, y) = tilt.update(gx, gy)
        onTilt(x, y)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    class Tilt {
        private var restX = Float.NaN
        private var restY = 0f
        private var x = 0f
        private var y = 0f

        /** [gx], [gy]: gravity across and along the screen, m/s². */
        fun update(gx: Float, gy: Float): Pair<Float, Float> {
            if (restX.isNaN()) { restX = gx; restY = gy }
            restX += (gx - restX) * FOLLOW; restY += (gy - restY) * FOLLOW
            x += (((gx - restX) / FULL).coerceIn(-1f, 1f) - x) * SMOOTH
            y += (((gy - restY) / FULL).coerceIn(-1f, 1f) - y) * SMOOTH
            return x to y
        }
    }

    companion object {
        /** Device axes to screen axes for a display turned by [rotation] (Surface.ROTATION_*). */
        fun toScreen(gx: Float, gy: Float, rotation: Int): Pair<Float, Float> = when (rotation) {
            android.view.Surface.ROTATION_90 -> -gy to gx
            android.view.Surface.ROTATION_180 -> -gx to -gy
            android.view.Surface.ROTATION_270 -> gy to -gx
            else -> gx to gy
        }

        private const val FULL = 2.5f     // ≈ 15° off rest is the full shift [ESTIMATED]
        private const val FOLLOW = 0.01f  // the rest position catches up over ≈ 2 s [ESTIMATED]
        private const val SMOOTH = 0.2f
    }
}
