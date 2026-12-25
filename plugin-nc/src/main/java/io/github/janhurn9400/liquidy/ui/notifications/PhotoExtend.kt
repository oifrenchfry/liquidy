package io.github.janhurn9400.liquidy.ui.notifications

import io.github.janhurn9400.liquidy.design.PhotoExtendTokens
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader

/**
 * Extend: show the photo's whole width, set lower so there is room for the clock, and continue it above and below. The
 * original draws new content with a generative model; here the photo's top and bottom rows are carried outwards and
 * softened, which suits sky and ground better than busy edges [ESTIMATED].
 */
object PhotoExtend {

    /** Top and bottom (px) of a [srcW] × [srcH] photo placed on a [w] × [h] screen; its width is the screen's. */
    fun place(srcW: Int, srcH: Int, w: Int, h: Int): Pair<Float, Float> {
        val ph = srcH * w.toFloat() / srcW
        val y = if (ph < h * (1f - PhotoExtendTokens.HEADROOM)) (h - ph) * PhotoExtendTokens.TOP_SHARE else h * PhotoExtendTokens.HEADROOM
        return y to y + ph
    }

    fun extend(src: Bitmap, w: Int, h: Int): Bitmap {
        val (top, bottom) = place(src.width, src.height, w, h)
        val scale = w.toFloat() / src.width
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val f = h * PhotoExtendTokens.FEATHER
        // the outermost row of the photo, carried outwards: nothing of the subject is repeated in the new space
        fun band(from: Float, to: Float, edge: Float, far: Float, row: Int) {
            if (to <= from) return
            val line = Bitmap.createBitmap(src, 0, row, src.width, 1)
            fun carried(b: Bitmap) = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply { setScale(w.toFloat() / b.width, 1f) })
                }
            }
            canvas.drawRect(0f, from, w.toFloat(), to, carried(line))
            // away from the photo the streaks dissolve into a few broad colours (small, then smoothly enlarged)
            val soft = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(line, PhotoExtendTokens.SOFT_W, 1, true), PhotoExtendTokens.SOFT_W * 16, 1, true)
            val layer = canvas.saveLayer(0f, from, w.toFloat(), to, null)
            canvas.drawRect(0f, from, w.toFloat(), to, carried(soft))
            canvas.drawRect(0f, from, w.toFloat(), to, Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                shader = LinearGradient(0f, edge, 0f, far, 0, -0x1000000, Shader.TileMode.CLAMP)
            })
            canvas.restoreToCount(layer)
        }
        band(0f, kotlin.math.ceil(top), top, top - f, 0)
        band(kotlin.math.floor(bottom), h.toFloat(), bottom, bottom + f, src.height - 1)
        canvas.drawBitmap(src, null, android.graphics.RectF(0f, top, w.toFloat(), bottom), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}
