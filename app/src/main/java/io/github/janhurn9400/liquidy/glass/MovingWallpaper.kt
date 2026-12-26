package io.github.janhurn9400.liquidy.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import io.github.janhurn9400.liquidy.data.LauncherBusy
import io.github.janhurn9400.liquidy.data.SpaceWallpaperService
import io.github.janhurn9400.liquidy.data.VideoWallpaper
import io.github.janhurn9400.liquidy.motion.Motion
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What the glass bends while one of our wallpapers moves: copies of its frames. The wallpaper services run in this
 * process, so the frame on screen is copied off their surface, one GPU copy per frame: no second video decoder, and no
 * second run of a space wallpaper's shader (running it again for every glass pixel on every frame of a moving menu or
 * the App Library stuttered). Other apps' live wallpapers can't be copied; glass over them stays clear.
 */
object MovingWallpaper {
    private const val VIDEO_FRAME_MS = 83L // 12 per second [ESTIMATED]
    private const val VIDEO_LONG_SIDE_PX = 480
    private const val FLIGHT_FRAME_MS = 16L // as the space wallpapers draw while their camera flies
    private const val KEPT = 3
    private const val SPACE_DOWNSCALE = 2 // their picture is sharp and the glass over it clear [ESTIMATED]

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
    suspend fun runSpace(context: Context, sky: SpaceScene.Sky, screenW: Int, screenH: Int) =
        copy(context, screenW, screenH, max(screenW, screenH) / SPACE_DOWNSCALE, { SpaceWallpaperService.frameSource(sky) }) {
            if (SpaceCamera.flying) FLIGHT_FRAME_MS else (1000 / Motion.spaceFps.value).toLong()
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
        var copied = 0L
        try {
            while (true) {
                val source = frameSource()
                // a paused wallpaper needs one copy only, plus the one it stopped on
                // not while the launcher animates (LauncherBusy), nor held back during the zoom on unlock
                val waits = available && !SpaceCamera.flying && LauncherBusy.holds(SystemClock.uptimeMillis(), copied)
                if (!busy && source != null && (source.playing || wasPlaying || !available) && !waits) {
                    copied = SystemClock.uptimeMillis()
                    wasPlaying = source.playing
                    val scale = longSide.toFloat() / max(source.width, source.height)
                    val w = (source.width * scale).roundToInt().coerceAtLeast(1)
                    val h = (source.height * scale).roundToInt().coerceAtLeast(1)
                    val target = buffer?.takeIf { it.width == w && it.height == h }
                        ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { buffer = it }
                    busy = true
                    runCatching {
                        PixelCopy.request(source.surface, target, { result ->
                            val copy = if (result == PixelCopy.SUCCESS) runCatching { target.copy(Bitmap.Config.HARDWARE, false) }.getOrNull() else null
                            main.post {
                                busy = false
                                if (copy == null) return@post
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
                        }, copier)
                    }.onFailure { busy = false }
                }
                delay(pause())
            }
        } finally {
            thread.quitSafely()
        }
    }

    /** None of our wallpapers any more. */
    fun clear() { frame = null; available = false }
}
