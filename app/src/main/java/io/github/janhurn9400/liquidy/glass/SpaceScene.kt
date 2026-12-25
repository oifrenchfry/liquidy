package io.github.janhurn9400.liquidy.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The built-in live wallpapers, after the Astronomy wallpaper's "views of the Earth, moon, and solar system" (Apple
 * Newsroom, "iOS 16 is available today"). Nothing of Apple's is used: the Earth is NASA's public-domain Blue Marble
 * and Black Marble imagery under clouds of our own (assets/space), the rest is generated here.
 *  - [Sky.Earth] shows the side you are on (by time zone), sunlit as it is right now, city lights at night,
 *  - [Sky.Moon] shows today's phase and sways a little,
 *  - [Sky.Solar] starts the eight planets where they are today and lets them circle faster than real.
 *
 * One AGSL picture, used twice: the wallpaper service draws it, and the glass samples the very same function, so it
 * bends exactly what is behind it without reading any pixels. Both take the time from [seconds], which only advances
 * while the wallpaper plays.
 */
object SpaceScene {
    enum class Sky { Earth, Moon, Solar }

    private const val SYNODIC_DAYS = 29.530588853
    private const val NEW_MOON_MS = 947_182_440_000L // 2000-01-06 18:14 UTC
    private const val J2000_MS = 946_728_000_000L // 2000-01-01 12:00 UTC

    /** One planet: mean longitude at J2000 (degrees), orbit (days), orbit and body size on screen, colour. */
    private class Planet(val longitude: Double, val period: Double, val orbit: Float, val size: Float, val colour: Int)

    // longitudes and periods are the real ones; distances and sizes are squeezed so all of them fit and can be seen
    private val planets = listOf(
        Planet(252.25, 87.969, 0.17f, 0.012f, 0xFFA9A29A.toInt()),
        Planet(181.98, 224.701, 0.27f, 0.019f, 0xFFE3C184.toInt()),
        Planet(100.46, 365.256, 0.37f, 0.020f, 0xFF3F86D9.toInt()),
        Planet(355.45, 686.98, 0.47f, 0.015f, 0xFFC9603C.toInt()),
        Planet(34.40, 4332.59, 0.62f, 0.044f, 0xFFD3AE85.toInt()),
        Planet(49.94, 10759.22, 0.76f, 0.036f, 0xFFDCC68F.toInt()), // the ringed one
        Planet(313.23, 30688.5, 0.89f, 0.027f, 0xFF8FD0D6.toInt()),
        Planet(304.88, 60182.0, 1.00f, 0.026f, 0xFF4B6FD6.toInt()),
    )

    private const val VIEW_LATITUDE = 20f // degrees north; a time zone says nothing about latitude [ESTIMATED]
    private const val SWAY_DEGREES = 12f // [ESTIMATED]
    private const val CLOUD_DRIFT_S = 1800f // one trip of the clouds around the planet [ESTIMATED]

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

    /** Surfaces, equirectangular. Loaded once per process; takes a moment, so never call on the main thread. */
    private class Maps(val day: Bitmap, val night: Bitmap, val clouds: Bitmap)
    private var maps: Maps? = null
    @Synchronized
    private fun earth(context: Context): Maps = maps ?: run {
        fun load(name: String, config: Bitmap.Config) = context.assets.open("space/$name.jpg").use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = config; inScaled = false })!!
        }
        // the night side's dark gradients need all eight bits, the others save half their memory
        Maps(load("earth_day", Bitmap.Config.RGB_565), load("earth_night", Bitmap.Config.ARGB_8888),
            load("earth_clouds", Bitmap.Config.RGB_565)).also { maps = it }
    }
    private val moon: Bitmap by lazy { makeMoon() }

    /** A drawing instance; each user (service, glass, still) has its own, as uniforms are per instance. */
    class Picture internal constructor(context: Context, private val sky: Sky, private val width: Int, private val height: Int) {
        val shader = RuntimeShader(when (sky) { Sky.Earth -> EARTH; Sky.Moon -> MOON; Sky.Solar -> SOLAR }).apply {
            setFloatUniform("size", width.toFloat(), height.toFloat())
            if (sky == Sky.Earth) {
                val m = earth(context)
                for ((name, b) in listOf("day" to m.day, "night" to m.night, "cloud" to m.clouds)) {
                    setInputShader(name, texture(b))
                    setFloatUniform("${name}Size", b.width.toFloat(), b.height.toFloat())
                }
            }
            if (sky == Sky.Moon) {
                setInputShader("surface", texture(moon))
                setFloatUniform("tex", TEX_W.toFloat(), TEX_H.toFloat())
            }
        }
        private val bodies = FloatArray(planets.size * 4)

        /** Sets the picture to the current moment. */
        fun update(): RuntimeShader {
            when (sky) {
                Sky.Earth -> updateEarth()
                Sky.Moon -> updateMoon()
                Sky.Solar -> updateSolar()
            }
            return shader
        }

        private fun updateEarth() {
            val now = System.currentTimeMillis()
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = now }
            val hours = utc.get(Calendar.HOUR_OF_DAY) + utc.get(Calendar.MINUTE) / 60f
            val day = utc.get(Calendar.DAY_OF_YEAR)
            // the point the sun stands over right now
            val tilt = Math.toRadians(-23.44 * cos(2 * PI * (day + 10) / 365)).toFloat()
            val sunAt = (12f - hours) * 15f
            val home = TimeZone.getDefault().getOffset(now) / 3_600_000f * 15f
            val sway = SWAY_DEGREES * sin(seconds() / Motion.earthSway.value % 1f * 2 * PI.toFloat())
            val centre = home + sway
            val a = Math.toRadians((sunAt - centre).toDouble()).toFloat()
            shader.setFloatUniform("sun", cos(tilt) * sin(a), sin(tilt), cos(tilt) * cos(a))
            shader.setFloatUniform("centre", centre / 360f)
            shader.setFloatUniform("view", Math.toRadians(VIEW_LATITUDE.toDouble()).toFloat())
            shader.setFloatUniform("drift", (0.37f + seconds() / CLOUD_DRIFT_S) % 1f)
        }

        private fun updateMoon() {
            // age since a known new moon → where the sunlight comes from (0 = new, half way = full)
            val age = ((System.currentTimeMillis() - NEW_MOON_MS) / 86_400_000.0).mod(SYNODIC_DAYS)
            val a = (age / SYNODIC_DAYS * 2 * PI).toFloat()
            shader.setFloatUniform("sun", sin(a), 0f, -cos(a))
            shader.setFloatUniform("sway", sin(seconds() / Motion.moonSway.value % 1f * 2 * PI.toFloat()))
        }

        private fun updateSolar() {
            val rx = min(width * 0.47f, height * 0.5f)
            val ry = min(height * 0.3f, rx * 1.45f)
            val days = (System.currentTimeMillis() - J2000_MS) / 86_400_000.0
            val drift = seconds() * Motion.solarDrift.value
            planets.forEachIndexed { i, p ->
                // inner planets circle faster, as they do, but not so much faster that the outer ones stand still
                val degrees = p.longitude + 360 * days / p.period + drift / kotlin.math.sqrt(p.period / planets[0].period)
                val a = Math.toRadians(degrees % 360).toFloat()
                bodies[i * 4] = width * 0.5f + cos(a) * rx * p.orbit
                bodies[i * 4 + 1] = height * SUN_Y - sin(a) * ry * p.orbit
                bodies[i * 4 + 2] = width.coerceAtMost(height) * p.size
                bodies[i * 4 + 3] = p.orbit
            }
            shader.setFloatUniform("orbits", rx, ry)
            shader.setFloatUniform("body", bodies)
            shader.setFloatUniform("tint", FloatArray(planets.size * 3) { k ->
                ((planets[k / 3].colour shr (16 - 8 * (k % 3))) and 0xFF) / 255f
            })
        }

        private fun texture(b: Bitmap) = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }

    fun picture(context: Context, sky: Sky, width: Int, height: Int) = Picture(context, sky, width, height)

    /**
     * The picture as the screen shows it ([zoom] as Android scales wallpapers), for what needs a plain bitmap.
     * A RuntimeShader only draws on the GPU, hence the offscreen renderer.
     */
    fun still(context: Context, sky: Sky, width: Int, height: Int, zoom: Float): Bitmap? = runCatching {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val renderer = HardwareRenderer()
        try {
            val node = RenderNode("sky").apply { setPosition(0, 0, width, height) }
            val shader = picture(context, sky, width, height).update()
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
    }.onFailure { android.util.Log.w("SpaceScene", "no still", it) }.getOrNull()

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

    /** Grey highlands, dark plains and craters. Ours, not a map of the real one. */
    private fun makeMoon(): Bitmap {
        val grey = FloatArray(TEX_W * TEX_H)
        val points = FloatArray(TEX_W * TEX_H * 3)
        for (j in 0 until TEX_H) {
            val lat = (0.5f - (j + 0.5f) / TEX_H) * PI.toFloat()
            for (i in 0 until TEX_W) {
                val lon = (i + 0.5f) / TEX_W * 2 * PI.toFloat()
                val x = cos(lat) * sin(lon); val y = sin(lat); val z = cos(lat) * cos(lon)
                val k = j * TEX_W + i
                points[k * 3] = x; points[k * 3 + 1] = y; points[k * 3 + 2] = z
                // the plains lie mostly on the side we see
                val plain = ((fbm(x * 1.9f + 41, y * 1.9f + 13, z * 1.9f + 29) - 0.47f) * 7f).coerceIn(0f, 1f) *
                    (z * 1.6f + 0.6f).coerceIn(0f, 1f)
                grey[k] = 0.66f + (fbm(x * 9f, y * 9f + 51, z * 9f) - 0.5f) * 0.32f - plain * 0.33f
            }
        }
        val random = java.util.Random(7)
        repeat(1800) { n ->
            val cz = random.nextFloat() * 2 - 1
            val around = random.nextFloat() * 2 * PI.toFloat()
            val flat = sqrt(1 - cz * cz)
            // many small ones, few large ones; the last two are young, with bright rays
            val rayed = n >= 1798
            val radius = if (rayed) 0.035f else 0.005f + 0.1f * random.nextFloat().let { it * it * it * it * it * it * it }
            val cx: Float; val cy: Float; val depth: Float
            if (rayed) {
                val up = if (n == 1798) -0.68f else 0.17f
                val side = if (n == 1798) -0.12f else -0.33f
                cx = side; cy = up; depth = sqrt(1 - side * side - up * up)
            } else { cx = flat * cos(around); cy = flat * sin(around); depth = cz }
            stamp(grey, points, cx, cy, depth, radius, if (rayed) 8f else 1.35f, rayed)
        }
        val px = IntArray(TEX_W * TEX_H) { k ->
            val v = grey[k].coerceIn(0f, 1f)
            // a touch warmer than neutral
            0xFF000000.toInt() or ((v * 255).toInt() shl 16) or ((v * 251).toInt() shl 8) or (v * 243).toInt()
        }
        return Bitmap.createBitmap(px, TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
    }

    /** One crater at ([cx], [cy], [cz]) with angular [radius]; [reach] × radius is how far it marks the ground. */
    private fun stamp(grey: FloatArray, points: FloatArray, cx: Float, cy: Float, cz: Float, radius: Float, reach: Float, rayed: Boolean) {
        val lat = kotlin.math.asin(cy)
        val lon = kotlin.math.atan2(cx, cz)
        val far = radius * reach
        val top = ((0.5f - (lat + far) / PI.toFloat()) * TEX_H).toInt().coerceAtLeast(0)
        val bottom = ((0.5f - (lat - far) / PI.toFloat()) * TEX_H).toInt().coerceAtMost(TEX_H - 1)
        // near a pole a circle covers every longitude
        val widest = cos((abs(lat) + far).coerceAtMost(PI.toFloat() / 2))
        val half = if (widest * PI.toFloat() <= far) TEX_W / 2 else (far / widest / (2 * PI.toFloat()) * TEX_W).toInt() + 1
        val mid = (lon / (2 * PI.toFloat()) * TEX_W).toInt()
        for (j in top..bottom) for (o in -half until half) {
            val k = j * TEX_W + (mid + o).mod(TEX_W)
            val dx = points[k * 3] - cx; val dy = points[k * 3 + 1] - cy; val dz = points[k * 3 + 2] - cz
            val t = sqrt(dx * dx + dy * dy + dz * dz) / radius // chord ≈ angle for circles this small
            if (t >= reach) continue
            if (t < 1.35f) {
                val rim = (1f - abs(t - 1f) / 0.3f).coerceAtLeast(0f)
                // the floor is shaded towards the top left, lit towards the bottom right: reads as a bowl
                val slope = if (t < 0.9f) ((dx - dy) / radius * 0.06f) - 0.05f else 0f
                grey[k] += rim * 0.07f + slope * 0.8f
            }
            if (rayed) {
                // streaks by bearing around the crater
                val bearing = kotlin.math.atan2(dy, dx * cz - dz * cx)
                val streak = ((noise(bearing * 7f, cx * 40f, cy * 40f) - 0.45f) * 3f).coerceIn(0f, 1f)
                grey[k] += (1f - t / reach) * (streak * 0.22f + if (t < 1.6f) 0.12f else 0f)
            }
        }
    }

    private const val SUN_Y = 0.6f

    private const val STARS = """
uniform float2 size;

float starLayer(float2 p, float rare, float sharp) {
    float2 cell = floor(p);
    float h = fract(sin(dot(cell, float2(127.1, 311.7))) * 43758.5453);
    if (h < rare) return 0.0;
    float2 at = float2(fract(h * 71.3), fract(h * 37.7)) * 0.6 + 0.2;
    float d = max(0.0, 1.0 - length(fract(p) - at) * sharp);
    return d * d * (0.35 + 0.65 * fract(h * 913.7));
}

// many faint ones, a few bright ones
float3 stars(float2 coord) {
    float s = starLayer(coord / (size.x / 70.0), 0.90, 4.5) * 0.55 + starLayer(coord / (size.x / 17.0), 0.90, 13.0) * 1.3;
    return float3(s * 0.92, s * 0.95, s);
}
"""

    private const val MOON = STARS + """
uniform shader surface;
uniform float2 tex;
uniform float3 sun;
uniform float sway;

float4 main(float2 coord) {
    // the whole disc, under where the clock sits
    float radius = min(size.x * 0.43, size.y * 0.30);
    float2 centre = float2(size.x * 0.5, size.y * 0.64);
    float2 p = (coord - centre) / radius;
    p.y = -p.y;
    float r = length(p);
    float3 space = float3(0.004, 0.005, 0.012) + stars(coord);
    if (r >= 1.0) {
        // a soft halo, stronger the fuller the moon
        float full = 0.5 + 0.5 * sun.z;
        return float4(space + float3(0.55, 0.60, 0.72) * exp(-(r - 1.0) * 11.0) * (0.05 + 0.22 * full), 1.0);
    }
    float3 n = float3(p, sqrt(1.0 - r * r));
    float u = atan(n.x, n.z) / 6.2831853 + sway * 0.018;
    float v = 0.5 - asin(clamp(n.y + sway * 0.015 * n.z, -1.0, 1.0)) / 3.1415927;
    float3 ground = surface.eval(float2(fract(u) * tex.x, v * tex.y)).rgb;
    float light = smoothstep(-0.04, 0.32, dot(n, sun));
    // the dark part in earthshine: still enough to see and bend
    float3 colour = ground * mix(float3(0.13, 0.15, 0.22), float3(1.12), light);
    colour *= 0.82 + 0.18 * n.z;
    return float4(mix(space, colour, smoothstep(1.0, 0.994, r)), 1.0);
}
"""

    private const val SOLAR = STARS + """
uniform float2 orbits;       // half axes of the outermost orbit
uniform float4 body[8];      // x, y, radius, orbit as a share of the outermost
uniform float3 tint[8];

float4 main(float2 coord) {
    float2 sunAt = float2(size.x * 0.5, size.y * 0.6);
    float unit = min(size.x, size.y);
    float3 colour = float3(0.006, 0.007, 0.022) + stars(coord);
    float2 q = (coord - sunAt) / orbits;
    float k = max(length(q), 0.0001);
    float slope = max(length(q / orbits) / k, 0.000001);
    for (int i = 0; i < 8; i++) {
        float off = abs(k - body[i].w) / slope;
        colour += float3(0.30, 0.38, 0.62) * 0.40 * smoothstep(unit * 0.0030, unit * 0.0008, off);
    }
    float sunR = unit * 0.062;
    float fromSun = length(coord - sunAt);
    colour += float3(1.0, 0.62, 0.22) * exp(-max(fromSun - sunR, 0.0) / (unit * 0.055)) * 0.55;
    float grain = sin(coord.x / sunR * 9.0) * sin(coord.y / sunR * 11.0);
    float3 fire = mix(float3(1.0, 0.95, 0.72), float3(1.0, 0.60, 0.16), pow(clamp(fromSun / sunR, 0.0, 1.0), 2.0));
    colour = mix(colour, fire + grain * 0.03, smoothstep(sunR + 1.5, sunR - 1.5, fromSun));
    for (int i = 0; i < 8; i++) {
        float2 d = coord - body[i].xy;
        float radius = body[i].z;
        if (abs(d.x) > radius * 2.6 || abs(d.y) > radius * 2.6) continue;
        // the ring lies tilted: its far half goes behind the planet
        float2 t = float2(d.x * 0.94 + d.y * 0.34, (-d.x * 0.34 + d.y * 0.94) * 2.8) / radius;
        float ring = i == 5 ? smoothstep(1.35, 1.45, length(t)) * smoothstep(2.35, 2.2, length(t)) : 0.0;
        float3 ringColour = float3(0.82, 0.74, 0.58) * (0.75 + 0.25 * sin(length(t) * 18.0));
        if (t.y < 0.0) colour = mix(colour, ringColour, ring * 0.85);
        float r = length(d) / radius;
        if (r < 1.0 + 1.5 / radius) {
            float2 p = d / radius;
            float3 n = float3(p, sqrt(max(1.0 - dot(p, p), 0.0)));
            float3 toSun = normalize(float3(normalize(sunAt - body[i].xy), 0.65));
            float lit = 0.16 + 0.94 * clamp(dot(n, toSun), 0.0, 1.0);
            // bands on the two giants
            float bands = (i == 4 || i == 5) ? 1.0 + 0.16 * sin(p.y * 13.0 + sin(p.x * 4.0)) : 1.0;
            colour = mix(colour, tint[i] * lit * bands, smoothstep(1.0 + 1.0 / radius, 1.0 - 1.0 / radius, r));
        }
        if (t.y >= 0.0) colour = mix(colour, ringColour, ring * 0.85);
    }
    return float4(colour, 1.0);
}
"""

    private const val EARTH = STARS + """
uniform shader day;
uniform shader night;
uniform shader cloud;
uniform float2 daySize;
uniform float2 nightSize;
uniform float2 cloudSize;
uniform float3 sun;      // towards the sun, with longitude counted from the middle of the view
uniform float centre;    // longitude in the middle of the view, in turns
uniform float view;      // latitude in the middle of the view
uniform float drift;

// from the screen's sphere to the planet's: tipped so that we look down on the view latitude
float3 tip(float3 n) {
    return float3(n.x, n.y * cos(view) + n.z * sin(view), n.z * cos(view) - n.y * sin(view));
}

float4 main(float2 coord) {
    float radius = min(size.x * 0.43, size.y * 0.30);
    float2 middle = float2(size.x * 0.5, size.y * 0.64);
    float2 p = (coord - middle) / radius;
    p.y = -p.y;
    float r = length(p);
    float3 space = float3(0.002, 0.003, 0.008) + stars(coord);
    float3 air = float3(0.32, 0.58, 1.0);
    float3 outside = space;
    if (r > 0.99) {
        float mu = dot(tip(float3(p / r, 0.0)), sun);
        float lit = 0.10 + 0.90 * smoothstep(-0.25, 0.45, mu);
        float h = max(r - 1.0, 0.0);
        outside += air * (exp(-h * 60.0) * 0.85 + exp(-h * 13.0) * 0.22) * lit;
    }
    if (r >= 1.0 + 1.0 / radius) return float4(outside, 1.0);
    float3 n = float3(p, sqrt(max(1.0 - r * r, 0.0)));
    float3 m = tip(n);
    float u = atan(m.x, m.z) / 6.2831853 + 0.5 + centre;
    float v = 0.5 - asin(clamp(m.y, -1.0, 1.0)) / 3.1415927;
    float3 ground = day.eval(float2(fract(u) * daySize.x, v * daySize.y)).rgb;
    float3 dark = night.eval(float2(fract(u) * nightSize.x, v * nightSize.y)).rgb;
    float clouds = cloud.eval(float2(fract(u + drift) * cloudSize.x, v * cloudSize.y)).r;
    float mu = dot(m, sun);
    float t = smoothstep(-0.10, 0.16, mu);

    float ocean = smoothstep(0.02, 0.10, ground.b - max(ground.r, ground.g));
    float3 lifted = pow(ground, float3(0.82)) * 1.12;
    float3 half_ = normalize(sun + tip(float3(0.0, 0.0, 1.0)));
    float glint = pow(max(dot(m, half_), 0.0), 160.0) * ocean * (1.0 - clouds);
    lifted += float3(1.0, 0.9, 0.7) * glint * 0.35;
    float3 lit = mix(lifted, float3(0.96, 0.97, 0.98), clouds * 0.93) * (0.22 + 0.86 * sqrt(clamp(mu, 0.0, 1.0)));

    // night: land in moonlight, and the cities
    float city = max(dark.r - dark.b * 0.55, 0.0);
    // (the ice comes out very bright in the night map)
    float3 shade = dark * mix(1.45, 0.65, smoothstep(0.14, 0.30, dark.b)) + float3(1.0, 0.76, 0.42) * city * 3.2 * (1.0 - clouds * 0.75) + float3(0.030, 0.040, 0.065) * clouds;

    float3 colour = mix(shade, lit, t);
    colour += float3(0.90, 0.36, 0.10) * exp(-mu * mu * 80.0) * (0.06 + 0.12 * clouds);
    // the air seen edge on
    float haze = pow(1.0 - n.z, 2.4);
    colour = mix(colour, air * (0.25 + 0.85 * t), haze * (0.12 + 0.70 * t));
    return float4(mix(outside, colour, smoothstep(1.0 + 1.0 / radius, 1.0 - 1.0 / radius, r)), 1.0);
}
"""
}
