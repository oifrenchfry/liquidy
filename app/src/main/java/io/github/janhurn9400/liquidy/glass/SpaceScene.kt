package io.github.janhurn9400.liquidy.glass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.os.SystemClock
import io.github.janhurn9400.liquidy.design.AstronomyViews
import io.github.janhurn9400.liquidy.motion.Motion
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The built-in live wallpapers, after the Astronomy wallpaper's "views of the Earth, moon, and solar system" (Apple
 * Newsroom, "iOS 16 is available today"). Nothing of Apple's is used: the Earth is NASA's public-domain Blue Marble
 * and Black Marble imagery under clouds of our own, the Moon is NASA's LRO colour map (assets/space); the rest is
 * generated here.
 *  - [Sky.Earth] shows the side you are on (by time zone), sunlit as it is right now, city lights at night,
 *  - [Sky.Moon] shows today's phase and sways a little,
 *  - [Sky.Solar] starts the eight planets where they are today and lets them circle faster than real, seen from above,
 *  - [Sky.Mercury] to [Sky.Neptune] turn one planet (maps: NASA's MESSENGER, Magellan, Global Surveyor and Cassini;
 *    Saturn, Uranus and Neptune are painted), [Sky.Planets] shows all eight at their true sizes. These go beyond the
 *    original, which has no wallpapers of single planets.
 *
 * One AGSL picture: the wallpaper service draws it, and the glass bends copies of what it drew (MovingWallpaper).
 * The time comes from [seconds], which only advances while the wallpaper plays.
 */
object SpaceScene {
    enum class Sky { Earth, Moon, Solar, Mercury, Venus, Mars, Jupiter, Saturn, Uranus, Neptune, Planets }

    private const val SYNODIC_DAYS = 29.530588853
    private const val NEW_MOON_MS = 947_182_440_000L // 2000-01-06 18:14 UTC
    private const val J2000_MS = 946_728_000_000L // 2000-01-01 12:00 UTC

    /** One planet on its way round: mean longitude at J2000 (degrees), orbit (days), orbit and body size on screen. */
    private class Orbit(val longitude: Double, val period: Double, val orbit: Float, val size: Float)

    // longitudes and periods are the real ones; distances and sizes are squeezed so all of them fit and can be seen.
    // Mercury first: the order of the pictures in the "planets" map
    private val orbits = listOf(
        Orbit(252.25, 87.969, 0.21f, 0.016f),
        Orbit(181.98, 224.701, 0.30f, 0.025f),
        Orbit(100.46, 365.256, 0.39f, 0.034f),
        Orbit(355.45, 686.98, 0.49f, 0.020f),
        Orbit(34.40, 4332.59, 0.64f, 0.055f),
        Orbit(49.94, 10759.22, 0.80f, 0.041f), // the ringed one
        Orbit(313.23, 30688.5, 0.91f, 0.034f),
        Orbit(304.88, 60182.0, 1.00f, 0.032f),
    )
    /** One planet by itself: how its axis stands (radians), its air, how much the rim darkens, how big. */
    private class Look(val map: String, val roll: Float, val open: Float, val air: Int, val airAmount: Float, val limb: Float,
                       val size: Float = 0.43f)

    private val looks = mapOf(
        Sky.Mercury to Look("mercury", 0.02f, 0.10f, 0x000000, 0f, 0.15f),
        Sky.Venus to Look("venus", 0.05f, 0.14f, 0xFFC27A, 0.35f, 0.3f),
        Sky.Mars to Look("mars", 0.44f, 0.20f, 0xF0A077, 0.40f, 0.25f),
        Sky.Jupiter to Look("jupiter", 0.05f, 0.06f, 0xD8CBB4, 0.22f, 0.6f),
        Sky.Saturn to Look("saturn", 0.40f, 0.42f, 0xE8D6AA, 0.18f, 0.55f, size = 0.225f), // room for the rings
        Sky.Uranus to Look("uranus", 1.45f, 0.20f, 0x9FE6EC, 0.45f, 0.55f),
        Sky.Neptune to Look("neptune", 0.49f, 0.20f, 0x6C97FF, 0.50f, 0.5f),
    )

    // the planets together, true to size (radius as a share of the width), back to front: x, y, radius, map position
    private val parade = listOf(
        floatArrayOf(0.17f, 0.415f, 0.0105f, 0f), floatArrayOf(0.33f, 0.388f, 0.026f, 1f),
        floatArrayOf(0.52f, 0.385f, 0.0274f, 2f), floatArrayOf(0.69f, 0.402f, 0.0146f, 3f),
        floatArrayOf(0.79f, 0.485f, 0.106f, 7f), floatArrayOf(0.24f, 0.500f, 0.109f, 6f),
        floatArrayOf(0.63f, 0.610f, 0.250f, 5f), floatArrayOf(0.36f, 0.775f, 0.300f, 4f),
    )

    private const val VIEW_LATITUDE = 20f // degrees north; a time zone says nothing about latitude [ESTIMATED]
    private const val SWAY_DEGREES = 12f // [ESTIMATED]
    private const val CLOUD_DRIFT_S = 1800f // one trip of the clouds around the planet [ESTIMATED]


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
    private val pictures = HashMap<String, Bitmap>()

    private fun load(context: Context, name: String, config: Bitmap.Config) = context.assets.open("space/$name.jpg").use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = config; inScaled = false })!!
    }

    @Synchronized
    private fun earth(context: Context): Maps = maps ?: Maps(
        // the night side's dark gradients need all eight bits, the others save half their memory
        load(context, "earth_day", Bitmap.Config.RGB_565), load(context, "earth_night", Bitmap.Config.ARGB_8888),
        load(context, "earth_clouds", Bitmap.Config.RGB_565),
    ).also { maps = it }

    @Synchronized
    private fun map(context: Context, name: String): Bitmap =
        pictures[name] ?: load(context, name, Bitmap.Config.ARGB_8888).also { pictures[name] = it }

    /** A drawing instance; each user (service, still) has its own, as uniforms are per instance. */
    class Picture internal constructor(private val context: Context, private val sky: Sky, private val width: Int, private val height: Int) {
        private val look = looks[sky]
        val shader = RuntimeShader(when (sky) {
            Sky.Earth -> EARTH; Sky.Moon -> MOON; Sky.Solar -> SOLAR; Sky.Planets -> PARADE; else -> PLANET
        }).apply {
            setFloatUniform("size", width.toFloat(), height.toFloat())
            fun picture(uniform: String, b: Bitmap) {
                setInputShader(uniform, texture(b))
                setFloatUniform("${uniform}Size", b.width.toFloat(), b.height.toFloat())
            }
            when (sky) {
                Sky.Earth -> earth(context).let { picture("day", it.day); picture("night", it.night); picture("cloud", it.clouds) }
                Sky.Moon -> picture("surface", map(context, "moon"))
                Sky.Solar, Sky.Planets -> {
                    picture("atlas", map(context, "planets"))
                    picture("hero", map(context, "planets"))
                    setFloatUniform("heroIndex", -1f)
                }
                else -> picture("surface", map(context, look!!.map))
            }
            if (look != null) {
                // the north pole: tipped towards us by "open", then turned on the screen by "roll"
                setFloatUniform("axis", -sin(look.roll) * cos(look.open), cos(look.roll) * cos(look.open), sin(look.open))
                setFloatUniform("air", (look.air shr 16 and 0xFF) / 255f, (look.air shr 8 and 0xFF) / 255f, (look.air and 0xFF) / 255f)
                setFloatUniform("airAmount", look.airAmount)
                setFloatUniform("limb", look.limb)
                setFloatUniform("share", look.size)
                setFloatUniform("hasRings", if (sky == Sky.Saturn) 1f else 0f)
            }
        }
        private val bodies = FloatArray(orbits.size * 4)
        private val lights = FloatArray(orbits.size * 3)
        private var heroShown: Int? = null

        /** Sets the picture to the current moment; [zoomed] = how far the camera has flown in ([SpaceCamera]). */
        fun update(zoomed: Float = SpaceCamera.progress()): RuntimeShader {
            when (sky) {
                Sky.Earth -> updateEarth()
                Sky.Moon -> updateMoon()
                Sky.Solar -> updateSolar(zoomed)
                Sky.Planets -> updateParade()
                else -> shader.setFloatUniform("turn", turn())
            }
            if (sky != Sky.Solar) updateCamera(zoomed) // the Solar System's camera is three-dimensional (updateSolar)
            return shader
        }

        private fun updateCamera(zoomed: Float) {
            val view = SpaceCamera.view
            val lit = sky == Sky.Planets || look != null // the others are lit by the real Sun
            if (view == null || zoomed <= 0f) {
                shader.setFloatUniform("camera", 1f, 0f, 0f)
                if (lit) shader.setFloatUniform("sunSide", SUN_X, SUN_UP)
                return
            }
            val w = width.toFloat()
            val h = height.toFloat()
            val x0: Float
            val y0: Float
            val r0: Float
            val to: AstronomyViews.Target
            if (sky == Sky.Planets) {
                // several planets: fly to one of them, near enough to feel the move, far enough to see the others
                to = AstronomyViews.several.getValue(view)
                val i = parade.indexOfFirst { it[3].toInt() == to.planet }
                x0 = bodies[i * 4]; y0 = bodies[i * 4 + 1]; r0 = bodies[i * 4 + 2]
            } else {
                to = AstronomyViews.one.getValue(view)
                x0 = w * 0.5f; y0 = h * 0.64f
                r0 = if (look != null) min(w * look.size, h * look.size * 0.70f) else min(w * 0.43f, h * 0.30f)
            }
            // a ringed planet comes less close, so its rings stay recognisable
            val r1 = to.radius * h * if (sky == Sky.Saturn) AstronomyViews.ringedShare else 1f
            val c = SpaceCamera.transform(x0, y0, to.x * w + to.radiiX * r1, to.y * h + to.radiiY * r1, r1 / r0, zoomed)
            shader.setFloatUniform("camera", c[0], c[1], c[2])
            if (lit) shader.setFloatUniform("sunSide", SUN_X + (to.sunX - SUN_X) * zoomed, SUN_UP + (to.sunUp - SUN_UP) * zoomed)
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

        private fun turn() = seconds() / Motion.planetTurn.value % 1f

        /**
         * The system from straight above on the Lock Screen; unlocking flies to one of the composed
         * [AstronomyViews.shots], with the planets moving, growing and catching the light as they go.
         */
        private fun updateSolar(zoomed: Float) {
            // round paths, and no lines: stretched or tilted they read as one big oval
            val reach = min(width * 0.46f, height * 0.42f)
            val unit = min(width, height).toFloat()
            // shot sizes are shares of a tall screen's width; a wide one would blow them past the screen [ESTIMATED]
            val shotWidth = min(width.toFloat(), height * 0.5f)
            val days = (System.currentTimeMillis() - J2000_MS) / 86_400_000.0
            val drift = seconds() * Motion.solarDrift.value
            val shot = SpaceCamera.view?.let { AstronomyViews.shots.getValue(it) }
            val t = if (shot == null) 0f else zoomed
            fun mix(from: Float, to: Float) = from + (to - from) * t
            val sunX = mix(width * 0.5f, width * (shot?.sunX ?: 0f))
            val sunY = mix(height * SUN_Y, height * (shot?.sunY ?: 0f))
            // once there, a very slow push towards the foreground, so the shot stays alive
            val push = sin(seconds() / Motion.solarPush.value % 1f * 2 * PI.toFloat()) * t
            fun place(i: Int, slot: Int, end: AstronomyViews.Body?, rank: Float) {
                val p = orbits[i]
                // inner planets circle faster, as they do, but not so much faster that the outer ones stand still
                val degrees = p.longitude + 360 * days / p.period + drift / sqrt(p.period / orbits[0].period)
                val a = Math.toRadians(degrees.mod(360.0)).toFloat()
                var x = width * 0.5f + cos(a) * reach * p.orbit
                var y = height * SUN_Y - sin(a) * reach * p.orbit
                var r = unit * p.size
                if (end != null) {
                    x = mix(x, width * end.x)
                    y = mix(y, height * end.y)
                    r = exp(mix(ln(r), ln(shotWidth * end.r))) * (1f + PUSH * push * rank)
                }
                bodies[slot * 4] = x
                bodies[slot * 4 + 1] = y
                bodies[slot * 4 + 2] = r
                bodies[slot * 4 + 3] = i.toFloat()
                // the light: from the Sun, on screen, and from our side or from behind
                val dx = sunX - x
                val dy = y - sunY
                val d = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
                val z = mix(0.8f, -(end?.back ?: 0f) * BACKLIGHT)
                val l = sqrt(1f + z * z)
                lights[slot * 3] = dx / d / l
                lights[slot * 3 + 1] = dy / d / l
                lights[slot * 3 + 2] = z / l
            }
            val ends = if (shot == null) emptyList() else shot.far + shot.near
            if (shot == null || t <= 0f) orbits.indices.forEach { place(it, it, null, 0f) }
            else ends.forEachIndexed { slot, end -> place(end.index, slot, end, slot / 7f) }
            shader.setFloatUniform("sunAt", sunX, sunY)
            shader.setFloatUniform("sunRadius", mix(unit * 0.055f, shotWidth * (shot?.sunR ?: 0f)))
            shader.setFloatUniform("behind", if (t > 0f) shot!!.far.size.toFloat() else 0f)
            shader.setFloatUniform("flare", (shot?.flare ?: 0f) * t)
            shader.setFloatUniform("body", bodies)
            shader.setFloatUniform("lights", lights)
            shader.setFloatUniform("turn", turn())
            shader.setFloatUniform("camera", 1f, 0f, 0f)
            val hero = if (t > 0f) shot!!.hero else -1
            if (hero != heroShown) {
                heroShown = hero
                if (hero >= 0) {
                    val b = if (hero == 2) earth(context).day else map(context, PLANET_MAPS[hero])
                    shader.setInputShader("hero", texture(b))
                    shader.setFloatUniform("heroSize", b.width.toFloat(), b.height.toFloat())
                }
                shader.setFloatUniform("heroIndex", hero.toFloat())
            }
        }

        private fun updateParade() {
            val unit = min(width.toFloat(), height * 0.5f)
            parade.forEachIndexed { i, p ->
                bodies[i * 4] = width * p[0]
                bodies[i * 4 + 1] = height * p[1]
                bodies[i * 4 + 2] = unit * p[2]
                bodies[i * 4 + 3] = p[3]
            }
            shader.setFloatUniform("body", bodies)
            shader.setFloatUniform("turn", turn())
        }

        private fun texture(b: Bitmap) = BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
    }

    fun picture(context: Context, sky: Sky, width: Int, height: Int) = Picture(context, sky, width, height)

    /**
     * The picture as the screen shows it, after unlocking or ([zoomed] 0) on the Lock Screen, for what needs a plain bitmap.
     * A RuntimeShader only draws on the GPU, hence the offscreen renderer.
     */
    fun still(context: Context, sky: Sky, width: Int, height: Int, zoomed: Float = 1f): Bitmap? = runCatching {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        val renderer = HardwareRenderer()
        try {
            val node = RenderNode("sky").apply { setPosition(0, 0, width, height) }
            val shader = picture(context, sky, width, height).update(zoomed)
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

    // ── Shaders ──────────────────────────────────────────────────────────────
    private const val SUN_Y = 0.6f
    private const val PUSH = 0.03f // the slow push once a shot is reached: share the nearest planet grows [ESTIMATED]
    private const val BACKLIGHT = 1.6f // how far behind a planet the light goes at back = 1 [ESTIMATED]
    private val PLANET_MAPS = listOf("mercury", "venus", "earth_day", "mars", "jupiter", "saturn", "uranus", "neptune")
    // where a single planet's light comes from before any zoom: left and a little above
    private const val SUN_X = -0.62f
    private const val SUN_UP = 0.36f

    private const val STARS = """
uniform float2 size;
uniform float3 camera;   // zoom on unlock: scene = screen * camera.x + camera.yz

float starLayer(float2 p, float rare, float sharp) {
    float2 cell = floor(p);
    float h = fract(sin(dot(cell, float2(127.1, 311.7))) * 43758.5453);
    if (h < rare) return 0.0;
    float2 at = float2(fract(h * 71.3), fract(h * 37.7)) * 0.6 + 0.2;
    float d = max(0.0, 1.0 - length(fract(p) - at) * sharp);
    return d * d * (0.35 + 0.65 * fract(h * 913.7));
}

// many faint ones, a few bright ones; far away, so the camera barely moves them
float3 stars(float2 screen) {
    float2 coord = (screen - size * 0.5) * mix(1.0, camera.x, 0.12) + size * 0.5;
    float s = starLayer(coord / (size.x / 70.0), 0.90, 4.5) * 0.55 + starLayer(coord / (size.x / 17.0), 0.90, 13.0) * 1.3;
    return float3(s * 0.92, s * 0.95, s);
}
"""

    private const val MOON = STARS + """
uniform shader surface;
uniform float2 surfaceSize;
uniform float3 sun;
uniform float sway;

float4 main(float2 screen) {
    float2 coord = screen * camera.x + camera.yz;
    // the whole disc, under where the clock sits
    float radius = min(size.x * 0.43, size.y * 0.30);
    float2 centre = float2(size.x * 0.5, size.y * 0.64);
    float2 p = (coord - centre) / radius;
    p.y = -p.y;
    float r = length(p);
    float3 space = float3(0.004, 0.005, 0.012) + stars(screen);
    if (r >= 1.0) {
        // a soft halo, stronger the fuller the moon
        float full = 0.5 + 0.5 * sun.z;
        return float4(space + float3(0.55, 0.60, 0.72) * exp(-(r - 1.0) * 11.0) * (0.05 + 0.22 * full), 1.0);
    }
    float3 n = float3(p, sqrt(1.0 - r * r));
    float u = atan(n.x, n.z) / 6.2831853 + 0.5 + sway * 0.018; // the near side is the middle of the map
    float v = 0.5 - asin(clamp(n.y + sway * 0.015 * n.z, -1.0, 1.0)) / 3.1415927;
    float3 ground = surface.eval(float2(fract(u) * surfaceSize.x, v * surfaceSize.y)).rgb;
    ground = clamp((ground - 0.5) * 1.35 + 0.47, 0.0, 1.0); // the map is made flat
    float light = smoothstep(-0.04, 0.32, dot(n, sun));
    // the dark part in earthshine: still enough to see and bend
    float3 colour = ground * mix(float3(0.13, 0.15, 0.22), float3(1.12), light);
    colour *= 0.82 + 0.18 * n.z;
    return float4(mix(space, colour, smoothstep(1.0, 0.994, r)), 1.0);
}
"""

    /** What every planet shares: where a point of the ball lies on its map, its light, and Saturn's rings. */
    private const val GLOBE = STARS + """
// where on the map the point with normal n lies, for a planet whose north pole points along axis
float2 onMap(float3 n, float3 axis, float turn) {
    float3 east = normalize(cross(axis, float3(0.0, 0.0, 1.0)));
    float3 front = cross(east, axis);
    float u = atan(dot(n, east), dot(n, front)) / 6.2831853 + 0.5 - turn;
    float v = 0.5 - asin(clamp(dot(n, axis), -1.0, 1.0)) / 3.1415927;
    return float2(fract(u), clamp(v, 0.002, 0.998));
}

float3 light(float3 ground, float3 n, float3 sun, float limb) {
    float mu = dot(n, sun);
    float lit = smoothstep(-0.10, 0.30, mu) * (0.30 + 0.85 * clamp(mu, 0.0, 1.0));
    // the night side: still enough to see and bend
    float3 colour = ground * (float3(0.035, 0.042, 0.065) + float3(lit));
    return colour * (1.0 - limb * (1.0 - sqrt(max(n.z, 0.0))));
}

// how dense the rings are, by distance from the middle in planet radii: C, B, the gap, A with its thin gap
float ringDensity(float r) {
    float d = smoothstep(1.23, 1.26, r) * 0.22;
    d += smoothstep(1.51, 1.54, r) * 0.70;
    d -= smoothstep(1.94, 1.96, r) * 0.84;
    d += smoothstep(2.02, 2.04, r) * 0.62;
    d *= 1.0 - smoothstep(2.25, 2.28, r);
    d *= 1.0 - 0.8 * smoothstep(2.195, 2.205, r) * (1.0 - smoothstep(2.215, 2.225, r));
    return clamp(d * (0.86 + 0.10 * sin(r * 93.0) + 0.08 * sin(r * 241.0)), 0.0, 1.0);
}

float3 ringColour(float r) {
    float3 c = mix(float3(0.46, 0.40, 0.33), float3(0.93, 0.83, 0.64), smoothstep(1.45, 1.66, r));
    return mix(c, float3(0.76, 0.70, 0.60), smoothstep(1.96, 2.05, r));
}

// a ringed planet's picture over what is behind it; p in planet radii, y up
float3 ringed(float3 behind, float3 planet, float cover, float2 p, float3 axis, float3 sun) {
    float z = -(axis.x * p.x + axis.y * p.y) / axis.z; // where the line of sight meets the ring's plane
    float3 q = float3(p, z);
    float r = length(q);
    float density = ringDensity(r);
    // the ball's shadow on the ring
    float along = dot(q, sun);
    float shade = along < 0.0 ? smoothstep(0.93, 1.05, r * r - along * along) : 1.0;
    float3 ring = ringColour(r) * (0.12 + 0.95 * shade);
    float ball = sqrt(max(1.0 - dot(p, p), 0.0));
    if (cover > 0.0) {
        // the ring's shadow on the ball
        float3 n = float3(p, ball);
        float t = -dot(axis, n) / dot(axis, sun);
        if (t > 0.0) planet *= 1.0 - 0.65 * ringDensity(length(n + sun * t));
    }
    bool inFront = z > ball || dot(p, p) >= 1.0;
    float3 colour = inFront ? behind : mix(behind, ring, density);
    colour = mix(colour, planet, cover);
    return inFront ? mix(colour, ring, density) : colour;
}
"""

    private const val PLANET = GLOBE + """
uniform float2 sunSide;
uniform shader surface;
uniform float2 surfaceSize;
uniform float3 axis;
uniform float3 air;
uniform float airAmount;
uniform float limb;
uniform float share;    // radius as a share of the width
uniform float hasRings;
uniform float turn;

float4 main(float2 screen) {
    float2 coord = screen * camera.x + camera.yz;
    // the whole planet, under where the clock sits
    float radius = min(size.x * share, size.y * share * 0.70);
    float2 p = (coord - float2(size.x * 0.5, size.y * 0.64)) / radius;
    p.y = -p.y;
    float r = length(p);
    float3 sun = normalize(float3(sunSide, 0.70)); // turns with the view, so the near side is lit
    float3 space = float3(0.003, 0.004, 0.010) + stars(screen);
    if (r > 1.0 && airAmount > 0.0) {
        float lit = 0.12 + 0.88 * smoothstep(-0.3, 0.5, dot(float3(p / r, 0.0), sun));
        space += air * (exp(-(r - 1.0) * 45.0) * 0.8 + exp(-(r - 1.0) * 11.0) * 0.18) * airAmount * lit;
    }
    float cover = smoothstep(1.0 + camera.x / radius, 1.0 - camera.x / radius, r);
    float3 colour = float3(0.0);
    if (cover > 0.0) {
        float3 n = float3(p, sqrt(max(1.0 - r * r, 0.0)));
        float3 ground = surface.eval(onMap(n, axis, turn) * surfaceSize).rgb;
        colour = light(ground, n, sun, limb);
        float edge = pow(1.0 - n.z, 2.5);
        colour = mix(colour, air * smoothstep(-0.2, 0.5, dot(n, sun)), edge * airAmount);
    }
    if (hasRings > 0.5) return float4(ringed(space, colour, cover, p, axis, sun), 1.0);
    return float4(mix(space, colour, cover), 1.0);
}
"""

    // one tall picture holds all eight maps, one under the other
    private const val EIGHT = GLOBE + """
uniform shader atlas;
uniform float2 atlasSize;
uniform float4 body[8];
uniform float turn;

uniform shader hero;     // the full-size map of one planet, for when it fills the screen
uniform float2 heroSize;
uniform float heroIndex;

float3 map(float2 at, float which) {
    if (abs(which - heroIndex) < 0.5) return hero.eval(at * heroSize).rgb;
    return atlas.eval(float2(at.x * atlasSize.x, (which + at.y) * atlasSize.y / 8.0)).rgb;
}

// planet "which" with its middle at centre, over what is behind it
float3 planet(float3 behind, float2 coord, float2 centre, float radius, float which, float3 sun) {
    float2 p = (coord - centre) / radius;
    p.y = -p.y;
    bool isRinged = which > 4.5 && which < 5.5;
    float reach = isRinged ? 2.4 : 1.2;
    if (abs(p.x) > reach || abs(p.y) > reach) return behind;
    float r = length(p);
    float3 axis = isRinged ? float3(-0.359, 0.849, 0.388) : float3(-0.098, 0.975, 0.199);
    float cover = smoothstep(1.0 + camera.x / radius, 1.0 - camera.x / radius, r);
    float3 colour = float3(0.0);
    if (cover > 0.0) {
        float3 n = float3(p, sqrt(max(1.0 - r * r, 0.0)));
        float limb = which > 3.5 ? 0.55 : 0.2;
        colour = light(map(onMap(n, axis, turn * (1.0 + 0.13 * which)), which), n, sun, limb);
    }
    if (isRinged) return ringed(behind, colour, cover, p, axis, sun);
    return mix(behind, colour, cover);
}
"""

    private const val SOLAR = EIGHT + """
uniform float2 sunAt;
uniform float sunRadius;
uniform float behind;      // how many planets are farther away than the Sun
uniform float3 lights[8];
uniform float flare;

// the colour of each planet's air, lit up along the edge when the Sun is behind it
float3 airOf(float which) {
    if (which < 0.5) return float3(0.55, 0.50, 0.45);
    if (which < 1.5) return float3(1.00, 0.76, 0.45);
    if (which < 2.5) return float3(0.36, 0.64, 1.00);
    if (which < 3.5) return float3(1.00, 0.52, 0.32);
    if (which < 4.5) return float3(1.00, 0.86, 0.66);
    if (which < 5.5) return float3(1.00, 0.88, 0.62);
    if (which < 6.5) return float3(0.62, 0.92, 0.96);
    return float3(0.42, 0.60, 1.00);
}

float3 rimLight(float3 colour, float2 coord, float4 b, float3 sun) {
    float back = clamp(-sun.z * 1.6, 0.0, 1.0);
    float2 p = (coord - b.xy) / b.z;
    float r = length(p);
    if (back <= 0.0 || r < 0.85 || r > 1.3) return colour;
    float facing = max(dot(p / r, normalize(float2(sun.x, -sun.y) + 0.0001)), 0.0);
    float edge = r < 1.0 ? exp(-(1.0 - r) * 60.0) : exp(-(r - 1.0) * 28.0);
    return colour + mix(airOf(b.w), float3(1.0, 0.93, 0.82), pow(facing, 8.0)) * edge * (0.10 + 1.15 * pow(facing, 3.0)) * back;
}

float3 theSun(float3 colour, float2 coord) {
    float unit = min(size.x, size.y);
    float fromSun = length(coord - sunAt);
    float away = max(fromSun - sunRadius, 0.0) / unit;
    float bearing = atan(sunAt.y - coord.y, coord.x - sunAt.x);
    float rays = 0.8 + 0.2 * sin(bearing * 13.0 + sin(bearing * 5.0) * 2.0);
    colour += float3(1.0, 0.66, 0.28) * (exp(-away * 45.0) * 0.75 + exp(-away * 9.0) * 0.16 * rays);
    float2 g = (coord - sunAt) / sunRadius;
    float grain = sin(g.x * 11.0 + sin(g.y * 7.0) * 2.0) * sin(g.y * 13.0 + sin(g.x * 9.0) * 2.0);
    float3 fire = mix(float3(1.0, 0.97, 0.84), float3(1.0, 0.56, 0.10), pow(clamp(fromSun / sunRadius, 0.0, 1.0), 2.5));
    return mix(colour, fire + grain * 0.045, smoothstep(sunRadius + 1.5, sunRadius - 1.5, fromSun));
}

float4 main(float2 screen) {
    float2 coord = screen;
    float3 colour = float3(0.004, 0.005, 0.016) + stars(screen);
    for (int i = 0; i < 8; i++) {
        if (float(i) == behind) colour = theSun(colour, coord);
        colour = planet(colour, coord, body[i].xy, body[i].z, body[i].w, lights[i]);
        colour = rimLight(colour, coord, body[i], lights[i]);
    }
    if (behind > 7.5) colour = theSun(colour, coord);
    // the glare spilling over whatever is in front, and the streak a lens draws through it
    float2 d = (coord - sunAt) / size.x;
    float far = length(d);
    float glare = exp(-far * 9.0) * 0.42 + exp(-far * 2.8) * 0.13;
    float streak = exp(-abs(d.y) * 190.0) * exp(-abs(d.x) * 3.0) * 0.45;
    colour += float3(1.0, 0.72, 0.42) * (glare + streak) * flare;
    return float4(colour, 1.0);
}
"""

    private const val PARADE = EIGHT + """
uniform float2 sunSide;
float4 main(float2 screen) {
    float2 coord = screen * camera.x + camera.yz;
    float3 colour = float3(0.003, 0.004, 0.012) + stars(screen);
    float3 sun = normalize(float3(sunSide, 0.70)); // turns with the view, so the near side is lit
    for (int i = 0; i < 8; i++) colour = planet(colour, coord, body[i].xy, body[i].z, body[i].w, sun);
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

float4 main(float2 screen) {
    float2 coord = screen * camera.x + camera.yz;
    float radius = min(size.x * 0.43, size.y * 0.30);
    float2 middle = float2(size.x * 0.5, size.y * 0.64);
    float2 p = (coord - middle) / radius;
    p.y = -p.y;
    float r = length(p);
    float3 space = float3(0.002, 0.003, 0.008) + stars(screen);
    float3 air = float3(0.32, 0.58, 1.0);
    float3 outside = space;
    if (r > 0.99) {
        float mu = dot(tip(float3(p / r, 0.0)), sun);
        float lit = 0.10 + 0.90 * smoothstep(-0.25, 0.45, mu);
        float h = max(r - 1.0, 0.0);
        outside += air * (exp(-h * 60.0) * 0.85 + exp(-h * 13.0) * 0.22) * lit;
    }
    if (r >= 1.0 + camera.x / radius) return float4(outside, 1.0);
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
    // the faint towns are lifted more than the bright ones, without lifting the noise in the dark [ESTIMATED]
    float city = pow(max(dark.r - dark.b * 0.55 - 0.012, 0.0), 0.7);
    // (the ice comes out very bright in the night map)
    float3 shade = dark * mix(1.9, 0.65, smoothstep(0.14, 0.30, dark.b)) + float3(1.0, 0.76, 0.42) * city * 3.3 * (1.0 - clouds * 0.75) + float3(0.030, 0.040, 0.065) * clouds;

    float3 colour = mix(shade, lit, t);
    colour += float3(0.90, 0.36, 0.10) * exp(-mu * mu * 80.0) * (0.06 + 0.12 * clouds);
    // the air seen edge on
    float haze = pow(1.0 - n.z, 2.4);
    colour = mix(colour, air * (0.25 + 0.85 * t), haze * (0.12 + 0.70 * t));
    return float4(mix(outside, colour, smoothstep(1.0 + camera.x / radius, 1.0 - camera.x / radius, r)), 1.0);
}
"""
}
