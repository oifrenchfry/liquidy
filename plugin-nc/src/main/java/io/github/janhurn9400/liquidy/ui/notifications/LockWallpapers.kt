package io.github.janhurn9400.liquidy.ui.notifications

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * The Notification Center's own lock-screen wallpapers (like the original's lock / home pair). Ids:
 * "home" = the home screen's (Android's), "stripes", "gradient", "colour", "photo:<file in filesDir>". Each has
 * variants that the new-face editor swipes through (label + dots at the bottom, user's recording 2026-11-30 20–26 s).
 */
object LockWallpapers {
    class Featured(val id: String, val variant: Int, val label: String)

    /** How a photo is enlarged and moved ([LockStyle.cropZoom]); default = centred, filling the screen. */
    data class Crop(val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f)

    const val EMOJI = "emoji:"
    private val emojiLayouts = listOf("Small Grid", "Medium Grid", "Large Grid", "Rings", "Spiral")
    private val emojiGrounds = listOf(Color(0xFF1C3A5E), Color(0xFF5E2B45), Color(0xFF20503C), Color(0xFF4A3B6B), Color(0xFF6B4A1F))

    private val gradients = listOf(
        "Dusk" to listOf(Color(0xFF2B5876), Color(0xFF4E4376)),
        "Coral" to listOf(Color(0xFFFF9A8B), Color(0xFFFF6A88)),
        "Mint" to listOf(Color(0xFF1D976C), Color(0xFF93F9B9)),
        "Graphite" to listOf(Color(0xFF232526), Color(0xFF414345)),
        "Sunshine" to listOf(Color(0xFFF7971E), Color(0xFFFFD200)),
        "Violet" to listOf(Color(0xFF6A82FB), Color(0xFFFC5C7D)),
    )
    private val colours = listOf(
        "Ocean" to Color(0xFF1F4E79), "Rose" to Color(0xFFB4546A), "Forest" to Color(0xFF2F5D46),
        "Slate" to Color(0xFF3A3F47), "Amber" to Color(0xFFB8781F), "Plum" to Color(0xFF5B3A73),
    )
    private val filters = listOf("Natural", "Mono", "Dim")
    private val photoVariants = filters + PhotoStyles.RETRO + PhotoStyles.ANIMATION
    /** Photo Shuffle's variants: how often the photo changes. */
    private val frequencies = listOf("Each Time", "Hourly", "Daily")
    const val SHUFFLE = "shuffle:"
    private const val SEPARATOR = '|'
    /** Counts the openings, for "Each Time". */
    var opens by androidx.compose.runtime.mutableIntStateOf(0)

    fun shuffleFiles(id: String) = if (id.startsWith(SHUFFLE)) id.removePrefix(SHUFFLE).split(SEPARATOR).filter { it.isNotEmpty() } else emptyList()

    /** Which of [count] photos is up: changes with each opening, each hour or each day (local time). */
    fun shuffleIndex(count: Int, variant: Int, opened: Int, now: Long, offsetMs: Int): Int {
        if (count <= 0) return 0
        val step = when (variant) { 1 -> (now + offsetMs) / HOUR_MS; 2 -> (now + offsetMs) / (24 * HOUR_MS); else -> opened.toLong() }
        return (step % count).toInt()
    }

    /** Which photo a shuffle shows right now (0 for any other wallpaper). */
    fun shuffleKey(id: String, variant: Int): Int {
        // the live ones are redrawn when what they show has moved on
        if (id == WEATHER) return weatherNow().let { (code, day) -> code * 2 + if (day) 1 else 0 }
        if (id == ASTRONOMY) return (System.currentTimeMillis() / HOUR_MS).toInt()
        val n = shuffleFiles(id).size
        if (n == 0) return 0
        val now = System.currentTimeMillis()
        return shuffleIndex(n, variant, opens, now, java.util.TimeZone.getDefault().getOffset(now))
    }

    const val WEATHER = "weather"
    const val ASTRONOMY = "astronomy"
    private val skies = listOf("Moon", "Solar System", "Stars")

    /** Code and daylight where you are; without a location a clear sky by the clock. */
    private fun weatherNow(): Pair<Int, Boolean> {
        val w = (io.github.janhurn9400.liquidy.data.WeatherRepository.state.value as? io.github.janhurn9400.liquidy.data.WeatherRepository.State.Ready)?.w
        return if (w != null) w.code to w.day else 0 to (java.time.LocalTime.now().hour in 7..18)
    }

    /** "Featured" in Add New: Home Screen, Stripes, then the gradients. */
    val featured: List<Featured> = listOf(Featured("home", 0, "Home Screen"), Featured("stripes", 0, "Stripes")) +
        gradients.mapIndexed { i, g -> Featured("gradient", i, g.first) }

    fun variants(id: String): List<String> = when {
        id == "gradient" -> gradients.map { it.first }
        id == ASTRONOMY -> skies
        id == "colour" -> colours.map { it.first }
        id == "stripes" -> filters
        id.startsWith("photo:") -> photoVariants
        id.startsWith(SHUFFLE) -> frequencies
        id.startsWith(EMOJI) -> emojiLayouts
        else -> emptyList()
    }

    /** Gallery title above the card (the original shows the collection: PRIDE, PHOTO, COLLECTIONS …). */
    fun title(id: String): String = when {
        id == "home" -> "HOME SCREEN"
        id == "stripes" -> "STRIPES"
        id == "gradient" -> "GRADIENTS"
        id == WEATHER -> "WEATHER"
        id == ASTRONOMY -> "ASTRONOMY"
        id == "colour" -> "COLOUR"
        id.startsWith(EMOJI) -> "EMOJI"
        id.startsWith("photo:") -> "PHOTO"
        id.startsWith(SHUFFLE) -> "PHOTO SHUFFLE"
        else -> "LOCK SCREEN"
    }

    /** First version's single ids ("dusk" …) → gradient + variant. */
    fun migrate(id: String): Pair<String, Int>? {
        val i = gradients.indexOfFirst { it.first.lowercase() == id }
        return if (i >= 0) "gradient" to i else null
    }

    /** Draws [id] / [variant] over the whole draw area (not photos and not "home"). */
    fun DrawScope.drawPreset(id: String, variant: Int) {
        if (id.startsWith(EMOJI)) { drawEmoji(id.removePrefix(EMOJI).split(SEPARATOR).filter { it.isNotEmpty() }, variant); return }
        when (id) {
            "stripes" -> {
                // vertical grey bands like the reference recording's lock screen (21.0 s), a little darker at the bottom
                val greys = floatArrayOf(0.22f, 0.32f, 0.12f, 0.45f, 0.28f, 0.05f, 0.38f, 0.18f)
                val band = size.width / greys.size
                greys.forEachIndexed { i, g -> drawRect(Color(g, g, g), Offset(i * band, 0f), Size(band + 1f, size.height)) }
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f)))
            }
            "gradient" -> drawRect(Brush.verticalGradient(gradients[variant.coerceIn(0, gradients.lastIndex)].second))
            WEATHER -> weatherNow().let { (code, day) -> with(SkyWallpapers) { weather(code, day) } }
            ASTRONOMY -> with(SkyWallpapers) { astronomy(variant, System.currentTimeMillis()) }
            "colour" -> drawRect(colours[variant.coerceIn(0, colours.lastIndex)].second)
        }
    }

    /**
     * The chosen emoji repeated in turn over a plain ground, after the original's Emoji wallpaper and its layouts
     * (spacing, sizes and grounds are estimates).
     */
    private fun DrawScope.drawEmoji(emoji: List<String>, variant: Int) {
        if (emoji.isEmpty()) return
        drawRect(emojiGrounds[(emoji[0].codePointAt(0) + emoji.size).mod(emojiGrounds.size)])
        val w = size.width
        val h = size.height
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }
        var n = 0
        fun put(x: Float, y: Float, s: Float) {
            paint.textSize = s
            drawContext.canvas.nativeCanvas.drawText(emoji[n++ % emoji.size], x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
        val centre = Offset(w / 2, h / 2)
        val reach = kotlin.math.hypot(w, h) / 2
        when (variant) {
            3 -> { // rings around the middle
                put(centre.x, centre.y, w * 0.16f)
                var ring = 1
                while (ring * w * 0.19f < reach) {
                    val r = ring * w * 0.19f
                    val count = ring * 6
                    repeat(count) { val a = it * 2 * Math.PI.toFloat() / count; put(centre.x + r * kotlin.math.cos(a), centre.y + r * kotlin.math.sin(a), w * 0.11f) }
                    ring++
                }
            }
            4 -> { // a spiral, growing outwards
                var i = 1
                while (true) {
                    val r = w * 0.085f * kotlin.math.sqrt(i.toFloat())
                    if (r > reach) break
                    val a = i * 2.39996f
                    put(centre.x + r * kotlin.math.cos(a), centre.y + r * kotlin.math.sin(a), w * (0.055f + 0.09f * r / reach))
                    i++
                }
            }
            else -> {
                val columns = listOf(7, 5, 3)[variant.coerceIn(0, 2)]
                val step = w / columns
                var row = 0
                while (row * step < h + step) {
                    val shift = if (row % 2 == 0) step / 2 else 0f // every other row half a step over
                    var x = shift
                    while (x < w + step / 2) { put(x, row * step + step / 2, step * 0.55f); x += step }
                    row++
                }
            }
        }
    }

    /** A new Emoji wallpaper's id. */
    fun emojiId(emoji: List<String>) = EMOJI + emoji.joinToString(SEPARATOR.toString())

    /**
     * What Extend would make of the photo: it sits where it will, sharp, and what is still to be filled in around it is
     * blurred (the original's preview before "Extend", from a video of iOS 27).
     */
    fun extendPreview(context: Context, id: String, variant: Int, w: Int, h: Int): ImageBitmap? = runCatching {
        val file = if (id.startsWith(SHUFFLE)) shuffleFiles(id).getOrNull(shuffleKey(id, variant)) else id.removePrefix("photo:")
        val src = source(context, file ?: return null) ?: return null
        val full = PhotoExtend.extend(src, w, h)
        val small = android.graphics.Bitmap.createScaledBitmap(full, (w / PREVIEW_BLUR).coerceAtLeast(1), (h / PREVIEW_BLUR).coerceAtLeast(1), true)
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(small, null, android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
        val (top, bottom) = PhotoExtend.place(src.width, src.height, w, h)
        canvas.drawBitmap(src, null, android.graphics.RectF(0f, top, w.toFloat(), bottom), paint)
        out.asImageBitmap()
    }.getOrNull()

    private var lastSource: Pair<String, android.graphics.Bitmap>? = null
    /** The decoded photo; the last one is kept, as pinching redraws it many times. */
    private fun source(context: Context, file: String): android.graphics.Bitmap? {
        lastSource?.let { if (it.first == file) return it.second }
        return android.graphics.BitmapFactory.decodeFile(java.io.File(context.filesDir, file).path)?.also { lastSource = file to it }
    }

    /** Screen-sized bitmap of [id] / [variant]; null = use the home's wallpaper. */
    fun bitmap(context: Context, id: String, variant: Int, w: Int, h: Int, extend: Boolean = false, crop: Crop = Crop()): ImageBitmap? {
        if (id == "home" || w <= 0 || h <= 0) return null
        if (id.startsWith(SHUFFLE)) {
            val file = shuffleFiles(id).getOrNull(shuffleKey(id, variant)) ?: return null
            return loadPhoto(context, file, w, h, extend, crop)?.asImageBitmap()
        }
        val base: android.graphics.Bitmap = if (id.startsWith("photo:")) {
            loadPhoto(context, id.removePrefix("photo:"), w, h, extend, crop) ?: return null
        } else {
            val img = ImageBitmap(w, h)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(img), Size(w.toFloat(), h.toFloat())) {
                drawPreset(id, variant)
            }
            if (variants(id) != filters) return img
            img.asAndroidBitmap()
        }
        val name = variants(id).getOrNull(variant)
        return when (name) {
            PhotoStyles.RETRO, PhotoStyles.ANIMATION -> PhotoStyles.apply(base, name)
            else -> applyFilter(base, variant)
        }.asImageBitmap()
    }

    private fun applyFilter(b: android.graphics.Bitmap, variant: Int): android.graphics.Bitmap {
        if (variant == 0) return b
        val out = android.graphics.Bitmap.createBitmap(b.width, b.height, android.graphics.Bitmap.Config.ARGB_8888)
        val cm = android.graphics.ColorMatrix()
        if (variant == 1) cm.setSaturation(0f) else cm.setScale(DIM, DIM, DIM, 1f)
        android.graphics.Canvas(out).drawBitmap(b, 0f, 0f, android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(cm) })
        return out
    }

    /** Photo copied into filesDir, centre-cropped to the screen, or placed whole and continued (Extend). */
    private fun loadPhoto(context: Context, file: String, w: Int, h: Int, extend: Boolean, crop: Crop): android.graphics.Bitmap? = runCatching {
        val src = source(context, file) ?: return null
        if (extend) return PhotoExtend.extend(src, w, h)
        val sc = maxOf(w.toFloat() / src.width, h.toFloat() / src.height) * crop.zoom.coerceIn(1f, MAX_CROP)
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val m = android.graphics.Matrix().apply { setScale(sc, sc); // x / y: how far from centred, as a share of what is cut off on that side
            postTranslate((w - src.width * sc) / 2 * (1f - crop.x.coerceIn(-1f, 1f)), (h - src.height * sc) / 2 * (1f - crop.y.coerceIn(-1f, 1f))) }
        android.graphics.Canvas(out).drawBitmap(src, m, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        out
    }.getOrNull()

    /** Copies a picked photo (content uri) into filesDir; returns its wallpaper id. */
    fun importPhoto(context: Context, uri: String, suffix: String = ""): String? = runCatching {
        val name = "lock_${System.currentTimeMillis()}$suffix.jpg"
        context.contentResolver.openInputStream(android.net.Uri.parse(uri))!!.use { input ->
            java.io.File(context.filesDir, name).outputStream().use { input.copyTo(it) }
        }
        "photo:$name"
    }.getOrNull()

    /** Copies the picked photos into filesDir; returns the shuffle's wallpaper id (one photo: a plain photo). */
    fun importShuffle(context: Context, uris: List<String>): String? {
        val files = uris.mapIndexedNotNull { i, u -> importPhoto(context, u, "_$i")?.removePrefix("photo:") }
        return when (files.size) { 0 -> null; 1 -> "photo:" + files[0]; else -> SHUFFLE + files.joinToString(SEPARATOR.toString()) }
    }

    /** Average colour of the bottom of [img] (the gallery's Customise rim picks it up, user 2026-11-30). */
    fun bottomTint(img: ImageBitmap?): Color? {
        val b = img?.let { it.asAndroidBitmap() } ?: return null
        val s = android.graphics.Bitmap.createScaledBitmap(b, 8, 16, true)
        var r = 0; var g = 0; var bl = 0; var n = 0
        for (y in 12 until 16) for (x in 0 until 8) { val p = s.getPixel(x, y); r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255; n++ }
        return Color(r / n / 255f, g / n / 255f, bl / n / 255f)
    }

    private const val DIM = 0.6f
    const val MAX_CROP = 4f
    private const val PREVIEW_BLUR = 28
    private const val HOUR_MS = 60 * 60 * 1000L
}
