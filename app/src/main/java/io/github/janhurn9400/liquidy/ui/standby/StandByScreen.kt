package io.github.janhurn9400.liquidy.ui.standby

import java.time.temporal.WeekFields
import java.time.YearMonth
import java.time.LocalDate
import java.time.DayOfWeek
import io.github.janhurn9400.liquidy.ui.widgets.monthWeeks
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.provider.MediaStore
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.data.LockScreen
import io.github.janhurn9400.liquidy.data.WidgetSpec
import io.github.janhurn9400.liquidy.design.DesignTokens
import io.github.janhurn9400.liquidy.design.StandByLayout
import io.github.janhurn9400.liquidy.ui.Inter
import io.github.janhurn9400.liquidy.ui.lock.PERSONAL
import io.github.janhurn9400.liquidy.ui.lock.RedactedWidget
import io.github.janhurn9400.liquidy.ui.widgets.IosWidget
import io.github.janhurn9400.liquidy.ui.widgets.IosWidgetTypes
import io.github.janhurn9400.liquidy.ui.widgets.LocalWidgetTinted
import io.github.janhurn9400.liquidy.ui.widgets.widgetLabel
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class Page { Widgets, Photos, Clock }

/** The pairs after the first, which is the clock and month of [ClockAndMonth]. */
private val widgetPairs = listOf(
    IosWidgetTypes.WEATHER to IosWidgetTypes.REMINDERS,
    IosWidgetTypes.BATTERY to IosWidgetTypes.SCREEN_TIME,
)

/** The clock page's faces, top to bottom. */
private const val FACES = 3

/**
 * StandBy, as the original arranges it: widgets, photos and clocks side by side; swiping up or down changes what the
 * page shows. Page and face are remembered. At night everything is red.
 */
@Composable
fun StandByScreen(onExit: () -> Unit, hourOverride: Int? = null, photosOverride: List<ImageBitmap>? = null) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("standby", Context.MODE_PRIVATE) }
    val now by produceState(LocalDateTime.now()) { while (true) { value = LocalDateTime.now(); delay(1000L - System.currentTimeMillis() % 1000) } }
    val hour = hourOverride ?: now.hour
    val night = hour >= StandByLayout.nightFrom || hour < StandByLayout.nightTo
    val keyguard = remember { context.getSystemService(KeyguardManager::class.java) }
    remember { LockScreen.load(context) }
    // asked again every second: the phone may lock only a while after StandBy has started
    val hidden = remember(now) { LockScreen.hidesPersonal(keyguard.isKeyguardLocked, keyguard.isDeviceSecure) }
    val locked = remember(now) { keyguard.isKeyguardLocked && keyguard.isDeviceSecure }
    // the query's answer together with what it was asked for: after locking, the unlocked list is not shown for a moment
    val query by produceState<Pair<Boolean, List<android.net.Uri>>?>(null, locked) {
        value = locked to withContext(Dispatchers.IO) { recentPhotos(context, cameraOnly = locked) }
    }
    val loaded = query?.takeIf { it.first == locked }?.second
    val photos = loaded.orEmpty()
    // without access to photos (or without any) there is no photo page
    val pages = if ((photosOverride?.size ?: photos.size) > 0) Page.entries else listOf(Page.Widgets, Page.Clock)
    val start = pages.indexOfFirst { it.name == prefs.getString("page", Page.Clock.name) }.takeIf { it >= 0 } ?: pages.lastIndex
    // the photo query answers a moment later and may add a page: the pager starts over on the remembered one
    val pager = key(pages.size) { rememberPagerState(start) { pages.size } }
    // not while the photos are still being asked for: that would forget that the photo page was the one in use
    LaunchedEffect(pager, pager.settledPage) { if (loaded != null) prefs.edit().putString("page", pages[pager.settledPage].name).apply() }
    val red = remember { redOnly() }

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { onExit() } }
        .graphicsLayer { renderEffect = if (night) red else null }.testTag("standby")) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { p ->
            val page = pages[p]
            val count = when (page) { Page.Widgets -> widgetPairs.size + 1; Page.Photos -> photosOverride?.size ?: photos.size; Page.Clock -> FACES }
            val key = "face_${page.name}"
            val faces = rememberPagerState(prefs.getInt(key, 0).coerceIn(0, count - 1)) { count }
            LaunchedEffect(faces.settledPage) { prefs.edit().putInt(key, faces.settledPage).apply() }
            VerticalPager(faces, Modifier.fillMaxSize()) { f ->
                when (page) {
                    Page.Clock -> ClockFace(f, now)
                    Page.Widgets -> if (f == 0) ClockAndMonth(now) else Widgets(widgetPairs[f - 1], hidden)
                    Page.Photos -> PhotoFace(photosOverride?.get(f) ?: photo(context, photos[f]), now)
                }
            }
        }
        if (pager.isScrollInProgress) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = StandByLayout.dotBottom.dp),
            horizontalArrangement = Arrangement.spacedBy(StandByLayout.dotGap.dp)) {
            repeat(pages.size) { i ->
                Box(Modifier.size(StandByLayout.dot.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else StandByLayout.dotIdleAlpha)))
            }
        }
    }
}

/** Brightness alone, in red. */
private fun redOnly() = android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(floatArrayOf(
    0.30f, 0.59f, 0.11f, 0f, 0f,
    0f, 0f, 0f, 0f, 0f,
    0f, 0f, 0f, 0f, 0f,
    0f, 0f, 0f, 1f, 0f,
))).asComposeRenderEffect()

@Composable
private fun Label(text: String, size: Float, color: Color = Color.White, weight: FontWeight = FontWeight.Medium) =
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontFamily = Inter, fontWeight = weight), maxLines = 1, softWrap = false)

@Composable
private fun timeText(now: LocalDateTime): String {
    val context = LocalContext.current
    val h = if (DateFormat.is24HourFormat(context)) now.hour else (now.hour % 12).let { if (it == 0) 12 else it }
    return "%d:%02d".format(h, now.minute)
}

@Composable
private fun dateLine(now: LocalDateTime): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val millis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val date = java.text.SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date(millis))
    val alarm = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime
    return listOfNotNull(date, alarm?.let { "⏰ " + DateFormat.getTimeFormat(context).format(Date(it)) }).joinToString("   ")
}

@Composable
private fun ClockFace(face: Int, now: LocalDateTime) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val share = if (maxWidth > maxHeight) StandByLayout.clockShareWide else StandByLayout.clockShareTall
        val digits = maxWidth.value * share
        if (face == 2) Dial(now, Modifier.size(minOf(maxWidth, maxHeight) * StandByLayout.dialShare))
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Label(timeText(now), if (face == 0) digits else digits * StandByLayout.thinShare,
                weight = if (face == 0) FontWeight.Medium else FontWeight.Thin)
            Label(dateLine(now), StandByLayout.lineSize, Color.White.copy(alpha = StandByLayout.lineAlpha))
        }
    }
}

@Composable
private fun Dial(now: LocalDateTime, modifier: Modifier) {
    Canvas(modifier) {
        val r = size.minDimension / 2
        fun at(turn: Float, length: Float) = (turn * 2 * Math.PI).let { Offset(center.x + (sin(it) * length).toFloat(), center.y - (cos(it) * length).toFloat()) }
        for (i in 0 until 60) {
            val hourTick = i % 5 == 0
            drawLine(Color.White.copy(alpha = if (hourTick) 1f else 0.4f), at(i / 60f, r * (if (hourTick) 0.88f else 0.93f)), at(i / 60f, r * 0.98f),
                r * (if (hourTick) 0.022f else 0.01f), StrokeCap.Round)
        }
        drawLine(Color.White, center, at((now.hour % 12 + now.minute / 60f) / 12f, r * 0.5f), r * 0.05f, StrokeCap.Round)
        drawLine(Color.White, center, at((now.minute + now.second / 60f) / 60f, r * 0.78f), r * 0.035f, StrokeCap.Round)
        drawLine(Color(0xFFFF9F0A), at(now.second / 60f + 0.5f, r * 0.12f), at(now.second / 60f, r * 0.84f), r * 0.012f, StrokeCap.Round)
        drawCircle(Color(0xFFFF9F0A), r * 0.035f, center)
    }
}

/**
 * The first widget page as Apple's iPhone User Guide shows it (iOS 27, "Use StandBy"; T-STANDBY.first): a numbered dial
 * on the left, the month on the right, both without plates. Sizes are for a 313 pt widget place and scale with it.
 */
@Composable
private fun ClockAndMonth(now: LocalDateTime) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val wide = maxWidth > maxHeight
        val side = minOf(maxOf(maxWidth, maxHeight) * StandByLayout.widgetShare, minOf(maxWidth, maxHeight) * StandByLayout.widgetMax)
        val k = side.value / StandByLayout.firstPlace
        val dial: @Composable () -> Unit = {
            Box(Modifier.size(side), contentAlignment = Alignment.Center) { NumberedDial(now, Modifier.size((StandByLayout.firstDial * k).dp)) }
        }
        val month: @Composable () -> Unit = { Box(Modifier.size(side), contentAlignment = Alignment.Center) { Month(now.toLocalDate(), k) } }
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(StandByLayout.widgetGap.dp)) { dial(); month() }
        else Column(verticalArrangement = Arrangement.spacedBy(StandByLayout.widgetGap.dp)) { dial(); month() }
    }
}

@Composable
private fun NumberedDial(now: LocalDateTime, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val family = Inter
    Canvas(modifier) {
        val r = size.minDimension / 2
        fun at(turn: Float, length: Float) = (turn * 2 * Math.PI).let { Offset(center.x + (sin(it) * length).toFloat(), center.y - (cos(it) * length).toFloat()) }
        for (i in 0 until 60) drawLine(Color.White.copy(alpha = if (i % 5 == 0) 1f else 0.4f), at(i / 60f, r * 0.93f), at(i / 60f, r * 0.99f), r * 0.02f, StrokeCap.Round)
        val style = TextStyle(color = Color.White, fontFamily = family, fontWeight = FontWeight.SemiBold, fontSize = (r * 0.23f).toSp())
        for (h in 1..12) {
            val t = measurer.measure(h.toString(), style)
            val p = at(h / 12f, r * 0.76f)
            drawText(t, topLeft = Offset(p.x - t.size.width / 2f, p.y - t.size.height / 2f))
        }
        // hands: a thin stem at the hub, then the broad blade
        fun hand(turn: Float, length: Float) {
            drawLine(Color.White, center, at(turn, r * 0.16f), r * 0.03f, StrokeCap.Round)
            drawLine(Color.White, at(turn, r * 0.16f), at(turn, r * length), r * 0.072f, StrokeCap.Round)
        }
        hand((now.hour % 12 + now.minute / 60f) / 12f, 0.57f)
        hand((now.minute + now.second / 60f) / 60f, 0.94f)
        val orange = Color(0xFFFF9F0A)
        drawLine(orange, at(now.second / 60f + 0.5f, r * 0.16f), at(now.second / 60f, r), r * 0.017f, StrokeCap.Round)
        drawCircle(Color.White, r * 0.06f, center)
        drawCircle(orange, r * 0.038f, center)
        drawCircle(Color.Black, r * 0.018f, center)
    }
}

/** Month name in red, weekday letters, days; today in a red disc, weekends grey. */
@Composable
private fun Month(today: LocalDate, k: Float) {
    val locale = LocalConfiguration.current.locales[0]
    val cell = StandByLayout.monthColumn * k
    val row = StandByLayout.monthRow * k
    // sizes follow the place, not Android's font size
    val scale = k / LocalDensity.current.fontScale
    fun style(color: Color, sp: Float, w: FontWeight = FontWeight.SemiBold) =
        TextStyle(color = color, fontFamily = Inter, fontWeight = w, fontSize = (sp * scale).sp)
    @Composable fun cellBox(content: @Composable () -> Unit) = Box(Modifier.size(cell.dp, row.dp), contentAlignment = Alignment.Center) { content() }
    fun weekend(d: DayOfWeek) = d == DayOfWeek.SATURDAY || d == DayOfWeek.SUNDAY
    val grey = Color.White.copy(alpha = 0.55f)
    Column {
        BasicText(today.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale).uppercase(locale),
            Modifier.padding(start = (cell * 0.22f).dp), style = style(StandByLayout.monthRed, 21f, FontWeight.Bold), maxLines = 1)
        val first = WeekFields.of(locale).firstDayOfWeek
        Row { for (i in 0L until 7) first.plus(i).let { d -> cellBox {
            BasicText(d.getDisplayName(java.time.format.TextStyle.NARROW_STANDALONE, locale), style = style(if (weekend(d)) grey else Color.White, 20f)) } } }
        monthWeeks(YearMonth.from(today), locale).forEach { week ->
            Row { week.forEach { day -> cellBox {
                if (day == today) Box(Modifier.size((StandByLayout.monthDisc * k).dp).background(StandByLayout.monthRed, CircleShape))
                if (day != null) BasicText("${day.dayOfMonth}", style = style(if (day != today && weekend(day.dayOfWeek)) grey else Color.White, 21f))
            } } }
        }
    }
}

@Composable
private fun Widgets(pair: Pair<String, String>, hidden: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val wide = maxWidth > maxHeight
        val side = minOf(maxOf(maxWidth, maxHeight) * StandByLayout.widgetShare, minOf(maxWidth, maxHeight) * StandByLayout.widgetMax)
        val one: @Composable (String) -> Unit = { type ->
            // on black the widgets drop their plates, so only their content shows
            CompositionLocalProvider(LocalWidgetTinted provides true) {
                val shape = Modifier.size(side).clip(RoundedCornerShape(DesignTokens.widgetCorner.dp))
                // locked without previews: personal widgets only say what they are, like on the Lock Screen
                if (hidden && type in PERSONAL) RedactedWidget(widgetLabel(WidgetSpec(type, 2, 2)), shape)
                else IosWidget(type, 2, 2, shape)
            }
        }
        if (wide) Row(horizontalArrangement = Arrangement.spacedBy(StandByLayout.widgetGap.dp)) { one(pair.first); one(pair.second) }
        else Column(verticalArrangement = Arrangement.spacedBy(StandByLayout.widgetGap.dp)) { one(pair.first); one(pair.second) }
    }
}

@Composable
private fun PhotoFace(image: ImageBitmap?, now: LocalDateTime) {
    Box(Modifier.fillMaxSize()) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Column(Modifier.align(Alignment.BottomStart).padding(StandByLayout.widgetGap.dp)) { Label(timeText(now), StandByLayout.lineSize * 3, weight = FontWeight.SemiBold) }
    }
}

internal const val CAMERA_PHOTOS =
    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE 'DCIM/%' AND ${MediaStore.MediaColumns.RELATIVE_PATH} NOT LIKE '%Screenshot%'"

/**
 * Newest first; empty without photo access. [cameraOnly] is for a locked phone: the original shows photos there too,
 * but picked by theme (Favorites, Nature, People …), never every saved picture. Keeping to the camera's own photos,
 * screenshots left out, is our guess at that.
 */
private fun recentPhotos(context: Context, cameraOnly: Boolean): List<android.net.Uri> {
    val access = listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        .any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    if (!access) return emptyList()
    val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val selection = if (cameraOnly) CAMERA_PHOTOS else null
    return runCatching {
        context.contentResolver.query(base, arrayOf(MediaStore.Images.Media._ID), selection, null, "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { c ->
            buildList { while (size < StandByLayout.recentPhotos && c.moveToNext()) add(ContentUris.withAppendedId(base, c.getLong(0))) }
        }
    }.getOrNull().orEmpty()
}

/** Decoded no larger than the screen, off the main thread. */
@Composable
private fun photo(context: Context, uri: android.net.Uri): ImageBitmap? = produceState<ImageBitmap?>(null, uri) {
    value = withContext(Dispatchers.IO) {
        runCatching {
            val screen = context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) }
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > screen) d.setTargetSampleSize(longest / screen)
            }.asImageBitmap()
        }.getOrNull()
    }
}.value
