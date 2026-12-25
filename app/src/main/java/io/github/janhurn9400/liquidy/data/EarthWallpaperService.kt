package io.github.janhurn9400.liquidy.data

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import io.github.janhurn9400.liquidy.glass.EarthScene
import io.github.janhurn9400.liquidy.motion.Motion

/**
 * Draws [EarthScene]. Like the video wallpaper it moves only while it can be seen: not behind apps, with the display
 * off or dozing, or in battery saver.
 */
class EarthWallpaperService : WallpaperService() {
    private val moving = HashSet<Engine>()

    override fun onCreateEngine(): Engine = EarthEngine()

    private inner class EarthEngine : Engine() {
        // its own thread: the first picture generates the textures
        private val thread = HandlerThread("earth").apply { start() }
        private val handler = Handler(thread.looper)
        private val power by lazy { getSystemService(PowerManager::class.java) }
        private val paint = Paint()
        private var picture: EarthScene.Picture? = null
        @Volatile private var play = false
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = update()
        }
        private val frame = object : Runnable {
            override fun run() {
                draw()
                if (play) handler.postDelayed(this, (1000 / Motion.earthFps.value).toLong())
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            registerReceiver(receiver, IntentFilter().apply {
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
            })
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            handler.post { picture = null }
            update()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            stop()
            // wait until a frame in flight is done: the surface goes away when this returns
            val done = java.util.concurrent.CountDownLatch(1)
            handler.post { done.countDown() }
            done.await(1, java.util.concurrent.TimeUnit.SECONDS)
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) = update()

        override fun onDestroy() {
            stop()
            runCatching { unregisterReceiver(receiver) }
            thread.quitSafely()
            super.onDestroy()
        }

        /** Dark sky: white labels, blue tint. */
        override fun onComputeColors() = WallpaperColors(Color.valueOf(0xFF050A1C.toInt()), Color.valueOf(0xFF1D6FB0.toInt()), null)

        private fun update() {
            play = isVisible && power.isInteractive && !power.isPowerSaveMode
            if (play && !isPreview) moving.add(this) else moving.remove(this)
            EarthScene.setPlaying(moving.isNotEmpty())
            handler.removeCallbacks(frame)
            handler.post(frame) // paused too: one picture of where it stopped
        }

        private fun stop() {
            play = false
            moving.remove(this)
            EarthScene.setPlaying(moving.isNotEmpty())
            handler.removeCallbacks(frame)
        }

        private fun draw() {
            val holder = surfaceHolder
            if (!holder.surface.isValid) return
            runCatching {
                val canvas = holder.surface.lockHardwareCanvas() ?: return
                try {
                    val p = picture ?: EarthScene.picture(canvas.width, canvas.height).also { picture = it }
                    paint.shader = p.update()
                    canvas.drawPaint(paint)
                } finally { holder.surface.unlockCanvasAndPost(canvas) }
            }.onFailure { android.util.Log.w("EarthWallpaper", "not drawn", it) }
        }
    }
}
