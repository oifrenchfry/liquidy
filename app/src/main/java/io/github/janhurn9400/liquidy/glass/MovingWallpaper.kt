package io.github.janhurn9400.liquidy.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import io.github.janhurn9400.liquidy.data.SpaceWallpaperService
import io.github.janhurn9400.liquidy.data.VideoWallpaper
import io.github.janhurn9400.liquidy.motion.Motion
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What the glass bends while one of our wallpapers moves: copies of its frames. The wallpaper services run in this
 * process. A video frame is copied off the surface (no second decoder). A space wallpaper draws its frame a second time,
 * small and into a buffer the glass reads directly: reading the surface back cost the processor far more. That is once
 * per frame, never the shader inside the glass (running it for every glass pixel stuttered). Other apps' live wallpapers can't be copied; glass over them stays clear.
 */
object MovingWallpaper {
    private const val VIDEO_FRAME_MS = 83L // 12 per second [ESTIMATED]
    private const val VIDEO_LONG_SIDE_PX = 480
    private const val FLIGHT_FRAME_MS = 16L // as the space wallpapers draw while their camera flies
    private const val KEPT = 3
    private const val SPACE_DOWNSCALE = 2 // if their frame has to be read off the surface after all [ESTIMATED]

    // For measuring what the moving wallpaper costs on a phone (`adb shell setprop debug.liquidy.…`, then leave Home and
    // come back): spacefps = frames a second at rest; glasscopy 1 = the glass keeps one still copy, 0 = gets none.
    private fun measuring(name: String): Int? = runCatching {
        (Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, "debug.liquidy.$name") as String).toInt()
    }.getOrNull()

    /** Time between two frames of a space wallpaper at rest, of the picture and of the glass's copy. */
    internal fun spaceRestMs(): Long = (1000 / (measuring("spacefps")?.coerceIn(1, 60)?.toFloat() ?: Motion.spaceFps.value)).toLong()

    /** The newest copy, stretched over the screen like Android shows the video. Read while drawing only. */
    internal var frame: Shader? by mutableStateOf(null, neverEqualPolicy())
        private set

    /** There is a copy to draw (changes rarely, unlike [frame]). */
    var available by mutableStateOf(false)
        private set

    /** Copies the video wallpaper's frames until cancelled; run it only while the home screen is visible. */
    suspend fun run(context: Context, screenW: Int, screenH: Int) =
        copy(context, screenW, screenH, VIDEO_LONG_SIDE_PX, { VideoWallpaper.frameSource() }) { VIDEO_FRAME_MS }

    /** The same for the space wallpapers, at their own pace. */
    suspend fun runSpace(context: Context, sky: SpaceScene.Sky, screenW: Int, screenH: Int) {
        val limit = measuring("glasscopy")
        if (limit == 0) return
        // the glass needs fewer frames than the picture: each one redraws the whole window over it
        val rest = max(spaceRestMs(), (1000 / Motion.spaceGlassFps.value).toLong())
        copy(context, screenW, screenH, max(screenW, screenH) / SPACE_DOWNSCALE,
            { SpaceWallpaperService.frameSource(sky)?.takeUnless { limit == 1 && available } }) {
            if (SpaceCamera.flying) FLIGHT_FRAME_MS else rest
        }
    }

    // Unlike the still-picture wallpaper, Android doesn't zoom a live wallpaper's surface: it only does for services that
    // ask for it (WallpaperService.Engine.shouldZoomOutWallpaper, hidden, false by default), so the copy is drawn 1:1.
    private suspend fun copy(context: Context, screenW: Int, screenH: Int, longSide: Int,
                             frameSource: () -> VideoWallpaper.FrameSource?, pause: () -> Long) {
        val handler = Handler(Looper.getMainLooper())
        // PixelCopy writes into [buffer]; the glass gets a HARDWARE copy of it, which goes to the GPU once. A mutable
        // bitmap in a shader is uploaded again by every draw that uses it, and every glass element draws this one.
        var buffer: Bitmap? = null
        val shown = ArrayDeque<Bitmap>() // the copies still alive, oldest first
        val thread = HandlerThread("glass-copy").apply { start() }
        val copier = Handler(thread.looper)
        val main = Handler(Looper.getMainLooper())
        var busy = false
        var wasPlaying = false
        var running = true
        fun publish(copy: Bitmap, w: Int, h: Int) {
            val shader = BitmapShader(copy, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                // cover, as Android places a live wallpaper; it doesn't zoom them
                val s = max(screenW.toFloat() / w, screenH.toFloat() / h)
                setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate((screenW - w * s) / 2, (screenH - h * s) / 2) })
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }
            frame = shader; available = true
            shown.addLast(copy)
            // what was drawn with an older one holds its own reference to the pixels
            while (shown.size > KEPT) shown.removeFirst().recycle()
        }
        try {
            while (true) {
                val source = frameSource()
                // a paused wallpaper needs one copy only, plus the one it stopped on
                if (!busy && source != null && (source.playing || wasPlaying || !available)) {
                    wasPlaying = source.playing
                    // a picture drawn again costs the processor the same at any size: full size, as sharp as the wallpaper
                    // around the glass. Only a copy read off the surface is made small.
                    val scale = if (source.grab != null) 1f else longSide.toFloat() / max(source.width, source.height)
                    val w = (source.width * scale).roundToInt().coerceAtLeast(1)
                    val h = (source.height * scale).roundToInt().coerceAtLeast(1)
                    busy = true
                    val done = { copy: Bitmap? ->
                        main.post {
                            busy = false
                            if (copy != null && running) publish(copy, w, h)
                        }
                        Unit
                    }
                    val grab = source.grab
                    if (grab != null) {
                        if (!grab(w, h, done)) busy = false
                    } else {
                        val target = buffer?.takeIf { it.width == w && it.height == h }
                            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { buffer = it }
                        runCatching {
                            PixelCopy.request(source.surface, target, { result ->
                                done(if (result == PixelCopy.SUCCESS) runCatching { target.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() else null)
                            }, copier)
                        }.onFailure { busy = false }
                    }
                }
                delay(pause())
            }
        } finally {
            running = false
            thread.quitSafely()
        }
    }

    /** None of our wallpapers any more. */
    fun clear() { frame = null; available = false }
}
