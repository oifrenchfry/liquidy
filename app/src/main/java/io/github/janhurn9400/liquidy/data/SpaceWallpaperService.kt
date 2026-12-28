package io.github.janhurn9400.liquidy.data

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import io.github.janhurn9400.liquidy.glass.MovingWallpaper
import io.github.janhurn9400.liquidy.glass.SpaceCamera
import io.github.janhurn9400.liquidy.glass.SpaceScene
import io.github.janhurn9400.liquidy.motion.Motion
import java.time.Duration

/**
 * Draws one [SpaceScene]; Android wants one service class per wallpaper, listed below. Like the video wallpaper it moves only while it can be seen: not behind apps, with the display
 * off or dozing, or in battery saver.
 */
abstract class SpaceWallpaperService(private val sky: SpaceScene.Sky, private val colours: Pair<Int, Int>) : WallpaperService() {
    override fun onCreateEngine(): Engine = SpaceEngine()

    private inner class SpaceEngine : Engine() {
        // its own thread: the first picture generates the textures
        private val thread = HandlerThread("sky").apply { start() }
        private val handler = Handler(thread.looper)
        private val power by lazy { getSystemService(PowerManager::class.java) }
        private val paint = Paint()
        private var picture: SpaceScene.Picture? = null
        private var copy: GpuCopy? = null // sky thread
        @Volatile private var copyFailed = false
        private var copyMisses = 0 // sky thread
        @Volatile private var restMs = 50L // between frames while the camera rests
        @Volatile private var play = false
        /** Left alone for a while: the picture holds still until a touch or the next wake (main thread). */
        private var resting = false
        private val main = Handler(Looper.getMainLooper())
        private val settle = Runnable { resting = true; update() }
        private var width = 0
        private var height = 0
        /** What the glass copies (glass/MovingWallpaper): this engine's surface while it is on screen. Main thread. */
        private val source = source@{
            if (isPreview || width == 0 || !isVisible || !surfaceHolder.surface.isValid) return@source null
            VideoWallpaper.FrameSource(surfaceHolder.surface, width, height, play, if (copyFailed) null else grab)
        }
        /** The frame on screen once more, for the glass: same uniforms, so the same moment. */
        private val grab = { w: Int, h: Int, done: (Bitmap?) -> Unit ->
            handler.post {
                val fullW = width
                val fullH = height
                if (paint.shader == null || fullW == 0) return@post done(null)
                runCatching {
                    val c = copy?.takeIf { it.width == w && it.height == h }
                        ?: run { copy?.close(); GpuCopy(w, h, handler).also { copy = it } }
                    c.draw(paint, fullW, fullH) { bitmap ->
                        // a frame that doesn't arrive now and then is just skipped (the glass keeps the one before)
                        if (bitmap != null) copyMisses = 0 else if (++copyMisses >= MAX_MISSES) {
                            android.util.Log.w("SpaceWallpaper", "no copy for the glass: nothing arrived $MAX_MISSES times")
                            copyFailed = true
                        }
                        done(bitmap)
                    }
                }.onFailure {
                    android.util.Log.w("SpaceWallpaper", "no copy for the glass", it)
                    copyFailed = true // from then on the frame is read off the surface instead
                    done(null)
                }
            }
        }
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> SpaceCamera.lock(context)
                    Intent.ACTION_USER_PRESENT -> SpaceCamera.unlock(context)
                    Intent.ACTION_SCREEN_ON -> if (!isPreview) SpaceCamera.sync(context)
                }
                if (intent.action == Intent.ACTION_SCREEN_ON || intent.action == Intent.ACTION_USER_PRESENT) wake() else update()
            }
        }
        private val frame = object : Runnable {
            override fun run() {
                draw()
                // smooth while the camera flies (a second or so), then back to the slow pace
                if (play) handler.postDelayed(this, if (SpaceCamera.flying) FLIGHT_FRAME_MS else restMs)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            SpaceCamera.load(this@SpaceWallpaperService)
            frameSources[source] = sky
            setTouchEventsEnabled(!isPreview) // touches on the Home Screen keep it moving
            registerReceiver(receiver, IntentFilter().apply {
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
            })
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            this.width = width; this.height = height
            handler.post { picture = null }
            wake()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            width = 0
            stop()
            // wait until a frame in flight is done: the surface goes away when this returns
            val done = java.util.concurrent.CountDownLatch(1)
            handler.post { done.countDown() }
            done.await(1, java.util.concurrent.TimeUnit.SECONDS)
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            if (visible && !isPreview) SpaceCamera.sync(this@SpaceWallpaperService)
            wake()
        }

        override fun onTouchEvent(event: MotionEvent) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> wake()
            }
        }

        /** Moves again, and starts the wait anew. The preview in Android's picker never settles. */
        private fun wake() {
            main.removeCallbacks(settle)
            if (isVisible && !isPreview) main.postDelayed(settle, (Motion.spaceSettle.value * 1000).toLong())
            val was = resting
            resting = false
            if (was || !play) update() // already moving: leave the frame clock alone
        }

        override fun onDestroy() {
            frameSources.remove(source)
            stop()
            runCatching { unregisterReceiver(receiver) }
            handler.post { copy?.close(); copy = null }
            thread.quitSafely()
            super.onDestroy()
        }

        /** Dark sky: white labels, the tint of what is shown. */
        override fun onComputeColors() = WallpaperColors(Color.valueOf(colours.first), Color.valueOf(colours.second), null)

        private fun update() {
            play = isVisible && !resting && power.isInteractive && !power.isPowerSaveMode
            if (play) restMs = MovingWallpaper.spaceRestMs()
            if (play) moving.add(this) else moving.remove(this)
            SpaceScene.setPlaying(moving.isNotEmpty())
            handler.removeCallbacks(frame)
            handler.post(frame) // paused too: one picture of where it stopped
        }

        private fun stop() {
            main.removeCallbacks(settle)
            play = false
            moving.remove(this)
            SpaceScene.setPlaying(moving.isNotEmpty())
            handler.removeCallbacks(frame)
        }

        private fun draw() {
            val holder = surfaceHolder
            if (!holder.surface.isValid) return
            runCatching {
                val canvas = holder.surface.lockHardwareCanvas() ?: return
                try {
                    val p = picture ?: SpaceScene.picture(this@SpaceWallpaperService, sky, canvas.width, canvas.height).also { picture = it }
                    paint.shader = p.update()
                    canvas.drawPaint(paint)
                } finally { holder.surface.unlockCanvasAndPost(canvas) }
            }.onFailure { android.util.Log.w("SpaceWallpaper", "not drawn", it) }
        }
    }

    /**
     * Renders into buffers that the glass draws directly: nothing comes back to the processor. Drawn like the wallpaper
     * itself, into the surface of an [ImageReader] (a HardwareRenderer of our own gave no frame on the Pixel).
     * Used on [handler]'s thread only.
     */
    private class GpuCopy(val width: Int, val height: Int, private val handler: Handler) {
        private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, COPIES + 1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        private val held = ArrayDeque<Image>() // still drawn from: not to be rendered into again
        private var waiting: ((Bitmap?) -> Unit)? = null
        private val late = Runnable { deliver(null) }

        init {
            reader.setOnImageAvailableListener({ deliver(runCatching { take() }.getOrNull()) }, handler)
        }

        /** [done] gets the picture once it is drawn, or null if none arrives. One at a time. */
        fun draw(paint: Paint, fullWidth: Int, fullHeight: Int, done: (Bitmap?) -> Unit) {
            while (held.size >= COPIES) held.removeFirst().close()
            val canvas = reader.surface.lockHardwareCanvas()
            waiting = done
            try {
                // the same picture with fewer pixels: the shader keeps working in the screen's coordinates
                canvas.scale(width.toFloat() / fullWidth, height.toFloat() / fullHeight)
                canvas.drawRect(0f, 0f, fullWidth.toFloat(), fullHeight.toFloat(), paint)
            } finally { reader.surface.unlockCanvasAndPost(canvas) }
            handler.postDelayed(late, LATE_MS)
        }

        private fun take(): Bitmap? {
            val image = reader.acquireLatestImage() ?: return null
            held.addLast(image)
            image.fence.use { it.await(Duration.ofMillis(LATE_MS)) } // the graphics chip may still be at it
            return image.hardwareBuffer!!.use { Bitmap.wrapHardwareBuffer(it, null) }
        }

        private fun deliver(bitmap: Bitmap?) {
            val done = waiting ?: return
            waiting = null
            handler.removeCallbacks(late)
            done(bitmap)
        }

        fun close() {
            deliver(null)
            reader.setOnImageAvailableListener(null, null)
            held.forEach { it.close() }
            held.clear()
            reader.close()
        }
    }

    companion object {
        /** Frames the glass may still be drawing: the one it shows and the ones before. */
        private const val COPIES = 3
        private const val MAX_MISSES = 20
        private const val LATE_MS = 200L // after that a copy counts as missed

        /** Which of ours a service class name is, or null. */
        fun skyOf(serviceName: String?): SpaceScene.Sky? = when (serviceName) {
            EarthWallpaperService::class.java.name -> SpaceScene.Sky.Earth
            MoonWallpaperService::class.java.name -> SpaceScene.Sky.Moon
            SolarWallpaperService::class.java.name -> SpaceScene.Sky.Solar
            MercuryWallpaperService::class.java.name -> SpaceScene.Sky.Mercury
            VenusWallpaperService::class.java.name -> SpaceScene.Sky.Venus
            MarsWallpaperService::class.java.name -> SpaceScene.Sky.Mars
            JupiterWallpaperService::class.java.name -> SpaceScene.Sky.Jupiter
            SaturnWallpaperService::class.java.name -> SpaceScene.Sky.Saturn
            UranusWallpaperService::class.java.name -> SpaceScene.Sky.Uranus
            NeptuneWallpaperService::class.java.name -> SpaceScene.Sky.Neptune
            PlanetsWallpaperService::class.java.name -> SpaceScene.Sky.Planets
            else -> null
        }

        private const val FLIGHT_FRAME_MS = 16L

        /** Engines on screen, of all of them: the clock runs while there is one. Main thread only. */
        private val moving = HashSet<Engine>()

        private val frameSources = LinkedHashMap<() -> VideoWallpaper.FrameSource?, SpaceScene.Sky>()

        /** The surface a visible wallpaper of [sky] is drawing on. Main thread only. */
        internal fun frameSource(sky: SpaceScene.Sky) = frameSources.entries.firstNotNullOfOrNull { if (it.value == sky) it.key() else null }
    }
}

/** The name predates the others: an already chosen "Earth" keeps working. */
class EarthWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Earth, 0xFF050A1C.toInt() to 0xFF1D6FB0.toInt())
class MoonWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Moon, 0xFF07080F.toInt() to 0xFF8C93A6.toInt())
class SolarWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Solar, 0xFF05060F.toInt() to 0xFFE89A3C.toInt())
class MercuryWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Mercury, 0xFF0A0A0D.toInt() to 0xFF9A948C.toInt())
class VenusWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Venus, 0xFF0C0806.toInt() to 0xFFD08A3C.toInt())
class MarsWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Mars, 0xFF0C0706.toInt() to 0xFFC0663C.toInt())
class JupiterWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Jupiter, 0xFF0B0907.toInt() to 0xFFC9A27C.toInt())
class SaturnWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Saturn, 0xFF090807.toInt() to 0xFFD8C08A.toInt())
class UranusWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Uranus, 0xFF050A0D.toInt() to 0xFF9ED6DA.toInt())
class NeptuneWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Neptune, 0xFF05071A.toInt() to 0xFF4B74D8.toInt())
class PlanetsWallpaperService : SpaceWallpaperService(SpaceScene.Sky.Planets, 0xFF06070D.toInt() to 0xFFC9A27C.toInt())
