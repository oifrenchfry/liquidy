package io.github.janhurn9400.liquidy.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.setValue
import io.github.janhurn9400.liquidy.data.VideoWallpaper
import io.github.janhurn9400.liquidy.motion.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What the glass bends while one of our wallpapers moves. The space wallpapers are shaders the glass draws
 * itself ([SpaceScene]). For the video wallpaper these are small, low-rate copies: its service runs in this process, so
 * the frame it is showing is copied off its surface: no second decoder, one small GPU copy per [FRAME_MS].
 * Other apps' live wallpapers can't be copied; glass over them stays clear.
 */
object MovingWallpaper {
    private const val FRAME_MS = 83L // 12 per second [ESTIMATED]
    private const val LONG_SIDE_PX = 480

    /** The newest copy, stretched over the screen like Android shows the video. Read while drawing only. */
    internal var frame: Shader? by mutableStateOf(null, neverEqualPolicy())
        private set

    /** There is a copy to draw (changes rarely, unlike [frame]). */
    var available by mutableStateOf(false)
        private set

    /** Copies frames until cancelled; run it only while the home screen is visible. */
    suspend fun run(context: Context, screenW: Int, screenH: Int) {
        val zoom = WallpaperCropModel.liveZoom(context, screenW, screenH)
        val handler = Handler(Looper.getMainLooper())
        // two, so the one on screen is never written to
        val buffers = arrayOfNulls<Pair<Bitmap, BitmapShader>>(2)
        var next = 0
        var busy = false
        var wasPlaying = false
        while (true) {
            val source = VideoWallpaper.frameSource()
            // a paused video needs one copy only, plus the one it stopped on
            if (!busy && source != null && (source.playing || wasPlaying || !available)) {
                wasPlaying = source.playing
                val scale = LONG_SIDE_PX.toFloat() / max(source.width, source.height)
                val w = (source.width * scale).roundToInt().coerceAtLeast(1)
                val h = (source.height * scale).roundToInt().coerceAtLeast(1)
                val i = next
                val buffer = buffers[i]?.takeIf { it.first.width == w && it.first.height == h }
                    ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).let { b ->
                        b to BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                            val s = max(screenW.toFloat() / w, screenH.toFloat() / h) * zoom
                            setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate((screenW - w * s) / 2, (screenH - h * s) / 2) })
                            filterMode = BitmapShader.FILTER_MODE_LINEAR
                        }
                    }.also { buffers[i] = it }
                busy = true
                runCatching {
                    PixelCopy.request(source.surface, buffer.first, { result ->
                        busy = false
                        if (result == PixelCopy.SUCCESS) { frame = buffer.second; available = true; next = 1 - i }
                    }, handler)
                }.onFailure { busy = false }
            }
            delay(FRAME_MS)
        }
    }

    /** The same for the space wallpapers: nothing is copied, the glass draws the scene at the wallpaper's own pace. */
    suspend fun runSpace(context: Context, sky: SpaceScene.Sky, screenW: Int, screenH: Int) {
        val zoom = WallpaperCropModel.liveZoom(context, screenW, screenH)
        val picture = withContext(Dispatchers.Default) { SpaceScene.picture(context, sky, screenW, screenH) }
        picture.shader.setLocalMatrix(Matrix().apply { setScale(zoom, zoom, screenW / 2f, screenH / 2f) })
        var drawn = -1f
        var zoomed = -1f
        var view: SpaceCamera.View? = null
        while (true) {
            val now = SpaceScene.seconds()
            val z = SpaceCamera.progress()
            if (now != drawn || z != zoomed || view != SpaceCamera.view || !available) {
                drawn = now; zoomed = z; view = SpaceCamera.view
                frame = picture.update(z); available = true
            }
            delay(if (SpaceCamera.flying) 16L else (1000 / Motion.spaceFps.value).toLong())
        }
    }

    /** None of our wallpapers any more. */
    fun clear() { frame = null; available = false }
}
