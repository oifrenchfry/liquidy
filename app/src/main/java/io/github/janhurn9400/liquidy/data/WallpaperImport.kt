package io.github.janhurn9400.liquidy.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Movie
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Turns what the user picked into a video [VideoWallpaperService] can play:
 *  - a video stays as it is; the video half of a Live Photo is recognised by the identifier its camera writes,
 *  - a motion photo (JPEG or HEIC with a video appended, developer.android.com/media/platform/motion-photo-format)
 *    gives its video,
 *  - a GIF is re-encoded.
 */
internal object WallpaperImport {
    class Result(val video: File, /** Plays once per wake and rests, as a Live Photo wallpaper does. */ val once: Boolean)

    private const val MAX_IMAGE_BYTES = 100L shl 20
    private const val MAX_LIVE_PHOTO_BYTES = 40L shl 20 // a few seconds of video; anything longer is an ordinary one
    private const val LIVE_PHOTO_KEY = "com.apple.quicktime.content.identifier"

    /** [source] may be rewritten or replaced; null if there is nothing in it that moves. */
    fun prepare(source: File): Result? {
        val head = ByteArray(12).also { h -> source.inputStream().use { it.read(h) } }
        val gif = head.startsWith("GIF8", 0)
        val jpeg = head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte()
        val heif = head.startsWith("ftyp", 4) && listOf("heic", "heix", "mif1", "msf1", "avif").any { head.startsWith(it, 8) }
        if (!gif && !jpeg && !heif) return Result(source, isLivePhotoVideo(source))
        if (source.length() > MAX_IMAGE_BYTES) return null
        val bytes = source.readBytes()
        val out = File(source.parentFile, source.name + ".mp4")
        if (gif) {
            if (!encodeGif(bytes, out)) { out.delete(); return null }
            return Result(out, once = false)
        }
        val start = embeddedVideoStart(bytes)
        if (start < 0) return null
        out.outputStream().use { it.write(bytes, start, bytes.size - start) }
        return Result(out, once = true)
    }

    /** Where the appended video begins in a motion photo, or -1. Position 0 is a HEIC's own header and is skipped. */
    fun embeddedVideoStart(bytes: ByteArray): Int {
        // an MP4 or MOV opens with its "ftyp" box: four bytes of size, the name, the brand
        var i = 12
        while (i + 8 <= bytes.size) {
            if (bytes.startsWith("ftyp", i) && bytes[i - 4] == 0.toByte() && bytes[i - 3] == 0.toByte() &&
                bytes[i - 2] == 0.toByte() && bytes[i - 1].toInt() in 16..64 &&
                (4 until 8).all { bytes[i + it].toInt() in 32..126 }
            ) return i - 4
            i++
        }
        return -1
    }

    fun isLivePhotoVideo(file: File): Boolean {
        if (file.length() > MAX_LIVE_PHOTO_BYTES) return false
        return String(file.readBytes(), Charsets.ISO_8859_1).contains(LIVE_PHOTO_KEY)
    }

    private fun ByteArray.startsWith(text: String, at: Int) =
        at + text.length <= size && text.indices.all { this[at + it] == text[it].code.toByte() }

    // ── GIF → H.264 ──────────────────────────────────────────────────────────
    private const val GIF_FPS = 25
    private const val GIF_MAX_MS = 30_000
    private const val LONG_SIDE_MAX = 1280
    private const val LONG_SIDE_MIN = 480 // encoders refuse tiny pictures

    @Suppress("DEPRECATION") // the only decoder that can be asked for the frame at a time
    private fun encodeGif(bytes: ByteArray, out: File): Boolean = runCatching {
        val gif = Movie.decodeByteArray(bytes, 0, bytes.size)?.takeIf { it.width() > 0 && it.duration() > 0 } ?: return false
        val long = max(gif.width(), gif.height())
        val scale = long.coerceIn(LONG_SIDE_MIN, LONG_SIDE_MAX).toFloat() / long
        fun even(v: Int) = max((v * scale / 16f).roundToInt(), 8) * 16
        val w = even(gif.width()); val h = even(gif.height())
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture).apply { scale(w / gif.width().toFloat(), h / gif.height().toFloat()) }
        val pixels = IntArray(w * h)
        val frames = max(1, min(gif.duration(), GIF_MAX_MS) * GIF_FPS / 1000)

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, w * h * 6)
            setInteger(MediaFormat.KEY_FRAME_RATE, GIF_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val info = MediaCodec.BufferInfo()
            var track = -1
            var fed = 0
            var done = false
            var idle = 0
            while (!done) {
                if (fed <= frames) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val time = fed * 1_000_000L / GIF_FPS
                        if (fed == frames) {
                            codec.queueInputBuffer(i, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        } else {
                            picture.eraseColor(Color.BLACK)
                            gif.setTime(fed * 1000 / GIF_FPS)
                            gif.draw(canvas, 0f, 0f)
                            picture.getPixels(pixels, 0, w, 0, 0, w, h)
                            fill(codec.getInputImage(i)!!, pixels, w, h)
                            codec.queueInputBuffer(i, 0, w * h * 3 / 2, time, 0)
                        }
                        fed++
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                } else if (o >= 0) {
                    idle = 0
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                    }
                    done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(o, false)
                } else if (fed > frames) {
                    check(++idle < 500) { "encoder never finished" }
                }
            }
            muxer.stop()
        } finally {
            runCatching { codec.stop() }
            codec.release()
            runCatching { muxer?.release() }
            picture.recycle()
        }
        true
    }.onFailure { android.util.Log.w("VideoWallpaper", "GIF not converted", it) }.getOrDefault(false)

    /** ARGB pixels into the encoder's YUV 4:2:0 planes (BT.601, video range). */
    private fun fill(image: Image, pixels: IntArray, w: Int, h: Int) {
        val (yPlane, uPlane, vPlane) = image.planes
        for (j in 0 until h) for (i in 0 until w) {
            val p = pixels[j * w + i]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            yPlane.buffer.put(j * yPlane.rowStride + i * yPlane.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
            if (i % 2 == 0 && j % 2 == 0) {
                uPlane.buffer.put(j / 2 * uPlane.rowStride + i / 2 * uPlane.pixelStride, (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).toByte())
                vPlane.buffer.put(j / 2 * vPlane.rowStride + i / 2 * vPlane.pixelStride, (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).toByte())
            }
        }
    }
}
