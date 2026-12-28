package io.github.janhurn9400.liquidy.ui.widgets

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.data.AppLocks
import io.github.janhurn9400.liquidy.design.ShortcutsWidgetLayout as L
import io.github.janhurn9400.liquidy.ui.Inter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ShortcutTile(val label: String, val icon: ImageBitmap?, val open: () -> Unit)

/**
 * The order of the tiles: the apps you use most first, and one shortcut of each before any app gets a second one.
 * [items] are (package, rank inside the app); returns their indices.
 */
internal fun shortcutOrder(items: List<Pair<String, Int>>, usage: Map<String, Long>, count: Int): List<Int> {
    val byApp = items.indices.groupBy { items[it].first }.toSortedMap(compareByDescending<String> { usage[it] ?: 0L }.thenBy { it })
        .values.map { list -> list.sortedBy { items[it].second } }
    val out = ArrayList<Int>()
    var round = 0
    while (out.size < count && byApp.any { it.size > round }) {
        byApp.forEach { if (it.size > round && out.size < count) out += it[round] }
        round++
    }
    return out
}

/** One colour or nothing where the glyph belongs (the middle of the icon). */
internal fun isBlank(icon: android.graphics.Bitmap): Boolean {
    val from = icon.width / 5; val to = icon.width - from
    val first = icon.getPixel(icon.width / 2, icon.height / 2)
    for (y in from until to) for (x in from until to) {
        val p = icon.getPixel(x, y)
        if (kotlin.math.abs((p ushr 24) - (first ushr 24)) > 24 || kotlin.math.abs((p shr 16 and 255) - (first shr 16 and 255)) > 24 ||
            kotlin.math.abs((p shr 8 and 255) - (first shr 8 and 255)) > 24 || kotlin.math.abs((p and 255) - (first and 255)) > 24) return false
    }
    return true
}

/**
 * The tiles carry plain white symbols. A picture (ARGB pixels, [w] wide) is turned into one: a symbol on nothing is
 * painted white, a symbol on a disc or plate of one colour loses the plate, and the symbol is cut to size. [symbol] says
 * the picture is an icon's symbol layer, which is painted white whatever its colour. null for a picture that stays as it
 * is (a photo, a logo of several colours).
 */
internal fun whiteGlyph(pixels: IntArray, w: Int, symbol: Boolean = false): Pair<IntArray, Int>? {
    val h = pixels.size / w
    val seen = pixels.indices.filter { pixels[it] ushr 24 >= 40 }
    if (seen.isEmpty()) return null
    fun distance(a: Int, b: Int) = maxOf(kotlin.math.abs((a shr 16 and 255) - (b shr 16 and 255)),
        kotlin.math.abs((a shr 8 and 255) - (b shr 8 and 255)), kotlin.math.abs((a and 255) - (b and 255)))
    fun percentile(values: List<Int>) = values.sorted()[values.size * 9 / 10]
    // a disc or plate fills most of the square around it, wherever it sits and however far it is inset
    val xs = seen.map { it % w }; val ys = seen.map { it / w }
    val bw = xs.max() - xs.min() + 1; val bh = ys.max() - ys.min() + 1
    val plated = seen.size > bw * bh * 0.7 && minOf(bw, bh) > maxOf(bw, bh) * 0.9
    var ink: IntArray? = null
    if (plated) {
        val common = seen.groupingBy { pixels[it] and 0xF0F0F0 }.eachCount().maxBy { it.value }.key
        val plate = pixels[seen.first { pixels[it] and 0xF0F0F0 == common }]
        if (seen.count { distance(pixels[it], plate) <= 24 } < seen.size / 2) return null
        val apart = seen.filter { distance(pixels[it], plate) > 20 }
        if (apart.size > seen.size / 50) {
            val full = maxOf(1, percentile(apart.map { distance(pixels[it], plate) }) * 3 / 4) // softer parts still come out solid
            ink = IntArray(pixels.size) { val d = distance(pixels[it], plate); if (d <= 8) 0 else (pixels[it] ushr 24) * minOf(full, d) / full }
        }
    }
    if (ink == null) { // the shape itself is the symbol
        val coloured = seen.count { val p = pixels[it]; val r = p shr 16 and 255; val g = p shr 8 and 255; val b = p and 255
            maxOf(r, g, b) - minOf(r, g, b) > 32 && maxOf(r, g, b) > 80 && minOf(r, g, b) < 210 }
        if (!symbol && coloured > seen.size / 50) return null
        val full = percentile(seen.map { pixels[it] ushr 24 }) // a see-through symbol comes out solid
        ink = IntArray(pixels.size) { minOf(255, (pixels[it] ushr 24) * 255 / full) }
    }
    val alpha: IntArray = ink
    fun white(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) (alpha[y * w + x] shl 24) or 0xFFFFFF else 0x00FFFFFF
    var left = w; var top = h; var right = -1; var bottom = -1
    for (y in 0 until h) for (x in 0 until w) if (alpha[y * w + x] > 64) {
        left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
    }
    if (right < 0) return null
    val side = maxOf(right - left, bottom - top) * 6 / 5 + 1
    val x0 = (left + right - side) / 2; val y0 = (top + bottom - side) / 2
    return IntArray(side * side) { white(x0 + it % side, y0 + it / side) } to side
}

private fun whitened(icon: android.graphics.Bitmap, symbol: Boolean): android.graphics.Bitmap? {
    val pixels = IntArray(icon.width * icon.height).also { icon.getPixels(it, 0, icon.width, 0, 0, icon.width, icon.height) }
    val (out, side) = whiteGlyph(pixels, icon.width, symbol) ?: return null
    return android.graphics.Bitmap.createBitmap(out, side, side, android.graphics.Bitmap.Config.ARGB_8888)
}

private fun draw(px: Int, vararg layers: android.graphics.drawable.Drawable, spill: Int = 0): android.graphics.Bitmap {
    val b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(b)
    layers.forEach { it.setBounds(-spill, -spill, px + spill, px + spill); it.draw(canvas) }
    return b
}

/**
 * A shortcut's picture as a white symbol. Android builds most of them from a background and a symbol on top: the symbol
 * layer alone is used then. A flat picture has its plate worked out from the pixels.
 */
internal fun shortcutSymbol(d: android.graphics.drawable.Drawable, px: Int): android.graphics.Bitmap {
    val layer = when (d) {
        // an adaptive layer is drawn larger than what shows of it, by a quarter on each side
        is android.graphics.drawable.AdaptiveIconDrawable ->
            ((if (android.os.Build.VERSION.SDK_INT >= 33) d.monochrome else null) ?: d.foreground)?.let { draw(px, it, spill = px / 4) }
        is android.graphics.drawable.LayerDrawable ->
            if (d.numberOfLayers < 2) null else {
                d.setBounds(0, 0, px, px) // places the insets of the upper layers
                val b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(b)
                for (i in 1 until d.numberOfLayers) d.getDrawable(i)?.draw(canvas)
                b
            }
        else -> null
    }
    layer?.let { whitened(it, symbol = true) }?.let { return it }
    val flat = draw(px, d)
    return whitened(flat, symbol = false) ?: flat
}

/** null = not the default home app, so Android does not hand out other apps' shortcuts. */
private fun loadTiles(context: Context, count: Int): List<ShortcutTile>? {
    val launcher = context.getSystemService(LauncherApps::class.java) ?: return null
    if (!runCatching { launcher.hasShortcutHostPermission() }.getOrDefault(false)) return null
    val me = Process.myUserHandle()
    val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
    // hidden apps give nothing away here either
    val all: List<ShortcutInfo> = runCatching { launcher.getShortcuts(query, me) }.getOrNull().orEmpty()
        .filter { it.isEnabled && AppLocks.of(context, it.`package`, me) != AppLocks.State.Hidden }
    val now = System.currentTimeMillis()
    // empty without "Usage access": then the apps go by name
    val usage = runCatching { context.getSystemService(UsageStatsManager::class.java)!!.queryAndAggregateUsageStats(now - L.usageWindowMs, now)
        .mapValues { it.value.totalTimeInForeground } }.getOrDefault(emptyMap())
    return shortcutOrder(all.map { it.`package` to (if (it.isDeclaredInManifest) 0 else 100) + it.rank }, usage, count).map { i ->
        val s = all[i]
        val px = (L.icon * context.resources.displayMetrics.density).toInt()
        // some shortcut icons come out as an empty disc: the app's own icon then
        val icon = (runCatching { launcher.getShortcutIconDrawable(s, context.resources.displayMetrics.densityDpi)?.let { d ->
                if (isBlank(draw(px, d))) null else shortcutSymbol(d, px)
            } }.getOrNull()
            ?: runCatching { shortcutSymbol(context.packageManager.getApplicationIcon(s.`package`), px) }.getOrNull())?.asImageBitmap()
        ShortcutTile((s.shortLabel ?: s.longLabel ?: "").toString(), icon) {
            val start = { runCatching { launcher.startShortcut(s, null, null) }; Unit }
            io.github.janhurn9400.liquidy.data.LockScreen.unlockThen {
                if (AppLocks.of(context, s.`package`, me) == AppLocks.State.Open) start() else AppLocks.unlock(context, (s.shortLabel ?: "").toString(), start)
            }
        }
    }
}

/** App shortcuts as coloured tiles (the original's Shortcuts widget): 1 small, 4 wide, 8 large, 16 extra large. */
@Composable
internal fun ShortcutsWidget(cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    val columns = if (cols >= 4) 2 else 1
    val lines = if (rows >= 6) 8 else if (rows >= 4) 4 else if (cols >= 4) 2 else 1
    var tiles by remember(columns, lines) { mutableStateOf<List<ShortcutTile>?>(emptyList()) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted(columns, lines) {
        while (true) { tiles = withContext(Dispatchers.IO) { loadTiles(context, columns * lines) }; pause(L.refreshMs) }
    }
    ShortcutGrid(tiles, columns, lines, modifier)
}

@Composable
internal fun ShortcutGrid(tiles: List<ShortcutTile>?, columns: Int, lines: Int, modifier: Modifier) {
    // small: the one tile is the widget, with no panel round it
    val single = columns == 1 && lines == 1 && !tiles.isNullOrEmpty()
    Box(modifier.background(widgetBackground(Color.White.copy(alpha = L.platterAlpha))).padding(if (single) 0.dp else L.pad.dp),
        contentAlignment = Alignment.Center) {
        if (tiles.isNullOrEmpty()) {
            BasicText(stringResource(if (tiles == null) R.string.widget_shortcuts_default else R.string.widget_shortcuts_empty),
                style = TextStyle(fontFamily = Inter, fontSize = L.textSize.sp, color = Color.White.copy(alpha = L.hintAlpha), textAlign = TextAlign.Center))
            return@Box
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(L.gap.dp)) {
            repeat(lines) { line ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(L.gap.dp)) {
                    repeat(columns) { column ->
                        val i = line * columns + column
                        val tile = tiles.getOrNull(i)
                        if (tile == null) Spacer(Modifier.weight(1f).fillMaxSize())
                        else {
                            // on glass (Clear, Tinted) coloured tiles turn near white under the style and swallow their white
                            // labels: a faint pane there instead
                            val colours = if (LocalWidgetTinted.current) L.glassTile to L.glassTile else L.tiles[i % L.tiles.size]
                            Box(Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(if (single) 0.dp else L.corner.dp))
                                .background(Brush.verticalGradient(listOf(colours.first, colours.second))).widgetTap(tile.open).padding(if (single) L.singlePad.dp else L.tilePad.dp)) {
                                tile.icon?.let { icon ->
                                    Image(icon, null, Modifier.size((if (single) L.singleIcon else L.icon).dp).clip(CircleShape))
                                }
                                // one line, cut short with an ellipsis, as the original does
                                BasicText(tile.label, Modifier.align(Alignment.BottomStart),
                                    style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, color = Color.White,
                                        fontSize = (if (single) L.singleText else L.tileText).sp),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
