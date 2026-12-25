package io.github.janhurn9400.liquidy.glass

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.HardwareRenderer
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.SystemClock
import io.github.janhurn9400.liquidy.motion.Motion
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The "Earth" live wallpaper: a planet turning slowly under the real time of day's sunlight. After the Astronomy
 * wallpaper's "views of the Earth, moon, and solar system" (Apple Newsroom, "iOS 16 is available today"); the art is
 * generated here, nothing of Apple's is used.
 *
 * One AGSL picture, used twice: the wallpaper service draws it, and the glass samples the very same function, so it
 * bends exactly what is behind it without reading any pixels. Both take the time from [seconds], which only advances
 * while the wallpaper plays.
 */
object EarthScene {
    private const val TEX_W = 1024
    private const val TEX_H = 512

    private var played = 0L
    private var since = 0L // 0 = standing still

    /** Whether the wallpaper is moving (set by the service, which pauses when hidden or saving battery). */
    @get:Synchronized
    val playing: Boolean get() = since != 0L

    @Synchronized
    fun setPlaying(on: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (on && since == 0L) since = now
        if (!on && since != 0L) { played += now - since; since = 0L }
    }

    @Synchronized
    fun seconds(): Float = (played + if (since != 0L) SystemClock.uptimeMillis() - since else 0L) / 1000f

    /** Surface and clouds, equirectangular. Made once per process; takes a moment, so never call on the main thread. */
    private val textures: Pair<Bitmap, Bitmap> by lazy { makeSurface() to makeClouds() }

    /** A drawing instance; each user (service, glass, still) has its own, as uniforms are per instance. */
    class Picture internal constructor(private val width: Int, private val height: Int) {
        val shader = RuntimeShader(SHADER).apply {
            val (land, cloud) = textures
            setInputShader("land", texture(land))
            setInputShader("cloud", texture(cloud))
            setFloatUniform("size", width.toFloat(), height.toFloat())
            setFloatUniform("tex", TEX_W.toFloat(), TEX_H.toFloat())
        }

        /** Sets the picture to the current moment. */
        fun update(): RuntimeShader {
            val c = Calendar.getInstance()
            val hour = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f
            val a = ((hour - 12f) / 24f * 2 * PI).toFloat()
            // never fully behind the planet: at midnight a crescent stays
            val x = sin(a); val y = 0.25f; val z = max(cos(a), -0.3f)
            val l = sqrt(x * x + y * y + z * z)
            shader.setFloatUniform("sun", x / l, y / l, z / l)
            shader.setFloatUniform("turn", seconds() / Motion.earthTurn.value % 1f)
            return shader
        }

        private fun texture(b: Bitmap) = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }

    fun picture(width: Int, height: Int) = Picture(width, height)

    /**
     * The picture as the screen shows it ([zoom] as Android scales wallpapers), for what needs a plain bitmap.
     * A RuntimeShader only draws on the GPU, hence the offscreen renderer.
     */
    fun still(width: Int, height: Int, zoom: Float): Bitmap? = runCatching {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val renderer = HardwareRenderer()
        try {
            val node = RenderNode("earth").apply { setPosition(0, 0, width, height) }
            val shader = picture(width, height).update()
            shader.setLocalMatrix(Matrix().apply { setScale(zoom, zoom, width / 2f, height / 2f) })
            node.beginRecording().drawPaint(Paint().apply { this.shader = shader })
            node.endRecording()
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            reader.acquireNextImage().use { image ->
                image.hardwareBuffer!!.use { buffer -> Bitmap.wrapHardwareBuffer(buffer, null)!!.copy(Bitmap.Config.ARGB_8888, false) }
            }
        } finally { renderer.destroy(); reader.close() }
    }.onFailure { android.util.Log.w("EarthScene", "no still", it) }.getOrNull()

    // ── Artwork ──────────────────────────────────────────────────────────────
    private fun hash(x: Int, y: Int, z: Int): Float {
        var h = x * 374761393 + y * 668265263 + z * 1274126177
        h = (h xor (h ushr 13)) * 1103515245
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    private fun noise(x: Float, y: Float, z: Float): Float {
        val ix = floor(x).toInt(); val iy = floor(y).toInt(); val iz = floor(z).toInt()
        fun s(t: Float) = t * t * (3 - 2 * t)
        val fx = s(x - ix); val fy = s(y - iy); val fz = s(z - iz)
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        fun row(dy: Int, dz: Int) = mix(hash(ix, iy + dy, iz + dz), hash(ix + 1, iy + dy, iz + dz), fx)
        return mix(mix(row(0, 0), row(1, 0), fy), mix(row(0, 1), row(1, 1), fy), fz)
    }

    private fun fbm(x: Float, y: Float, z: Float): Float {
        var sum = 0f; var amp = 0.5f; var f = 1f
        repeat(5) { sum += amp * noise(x * f, y * f, z * f); amp *= 0.5f; f *= 2.1f }
        return sum
    }

    /** Calls [colour] for each texel with its point on the unit sphere (so the map has no seam). */
    private fun map(colour: (x: Float, y: Float, z: Float) -> Int): Bitmap {
        val px = IntArray(TEX_W * TEX_H)
        for (j in 0 until TEX_H) {
            val lat = (0.5f - (j + 0.5f) / TEX_H) * PI.toFloat()
            for (i in 0 until TEX_W) {
                val lon = (i + 0.5f) / TEX_W * 2 * PI.toFloat()
                px[j * TEX_W + i] = colour(cos(lat) * sin(lon), sin(lat), cos(lat) * cos(lon))
            }
        }
        return Bitmap.createBitmap(px, TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
    }

    private fun mixColour(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun c(shift: Int) = (((a shr shift) and 0xFF) + (((b shr shift) and 0xFF) - ((a shr shift) and 0xFF)) * k).toInt() shl shift
        return 0xFF000000.toInt() or c(16) or c(8) or c(0)
    }

    private fun makeSurface() = map { x, y, z ->
        val height = fbm(x * 1.7f + 11, y * 1.7f + 3, z * 1.7f + 7)
        val dry = fbm(x * 3f + 31, y * 3f, z * 3f)
        val sea = mixColour(0xFF0A2350.toInt(), 0xFF1D6FB0.toInt(), (height - 0.3f) / 0.22f)
        val ground = mixColour(mixColour(0xFF2F6B35.toInt(), 0xFFC2A667.toInt(), (dry - 0.45f) * 6f),
            0xFF6E5A45.toInt(), (height - 0.62f) * 8f)
        val base = if (height > 0.52f) ground else sea
        mixColour(base, 0xFFF2F7FA.toInt(), (abs(y) + (height - 0.5f) * 0.4f - 0.82f) * 14f)
    }

    private fun makeClouds() = map { x, y, z ->
        val d = fbm(x * 2.4f + 5, y * 6f + 17, z * 2.4f + 23)
        val v = (((d - 0.5f) * 4f).coerceIn(0f, 1f) * 255).toInt()
        0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
    }

    private const val SHADER = """
uniform shader land;
uniform shader cloud;
uniform float2 size;
uniform float2 tex;
uniform float3 sun;
uniform float turn;

float star(float2 p) {
    float2 cell = floor(p);
    float h = fract(sin(dot(cell, float2(127.1, 311.7))) * 43758.5453);
    if (h < 0.93) return 0.0;
    float2 at = float2(fract(h * 71.3), fract(h * 37.7)) * 0.6 + 0.2;
    return max(0.0, 1.0 - length(fract(p) - at) * 7.0) * (h - 0.93) * 14.0;
}

float4 main(float2 coord) {
    // the planet fills the lower part, where the dock's glass has something to bend
    float radius = min(size.x * 0.66, size.y * 0.42);
    float2 centre = float2(size.x * 0.5, size.y * 0.7);
    float2 p = (coord - centre) / radius;
    p.y = -p.y;
    float r = length(p);
    float3 space = float3(0.008, 0.012, 0.035) + float3(star(coord / (size.x / 28.0)));
    float3 air = float3(0.35, 0.62, 1.0);
    if (r >= 1.0) {
        float lit = smoothstep(-0.5, 0.6, dot(float3(p / r, 0.0), sun));
        float glow = exp(-(r - 1.0) * 16.0) * (0.15 + 0.85 * lit);
        return float4(space + air * glow, 1.0);
    }
    float3 n = float3(p, sqrt(1.0 - r * r));
    float tilt = 0.41; // the Earth's 23.4 degrees
    float3 m = float3(n.x * cos(tilt) - n.y * sin(tilt), n.x * sin(tilt) + n.y * cos(tilt), n.z);
    float u = atan(m.x, m.z) / 6.2831853;
    float v = 0.5 - asin(clamp(m.y, -1.0, 1.0)) / 3.1415927;
    float3 ground = land.eval(float2(fract(u + turn) * tex.x, v * tex.y)).rgb;
    float clouds = cloud.eval(float2(fract(u + turn * 1.3) * tex.x, v * tex.y)).r;
    float3 day = mix(ground, float3(0.97), clouds * 0.9);
    float light = smoothstep(-0.12, 0.45, dot(n, sun));
    float3 colour = day * mix(float3(0.13, 0.16, 0.24), float3(1.0), light); // night: still enough to see and bend
    float rim = pow(1.0 - n.z, 3.0);
    colour += air * rim * (0.1 + 0.9 * light);
    return float4(mix(space, colour, smoothstep(1.0, 0.995, r)), 1.0);
}
"""
}
