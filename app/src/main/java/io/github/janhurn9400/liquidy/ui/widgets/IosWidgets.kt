package io.github.janhurn9400.liquidy.ui.widgets

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import androidx.compose.ui.text.drawText
import android.Manifest
import android.content.Context
import io.github.janhurn9400.liquidy.R
import androidx.compose.ui.res.stringResource
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.provider.CalendarContract
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import io.github.janhurn9400.liquidy.glass.widgetGlass
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.janhurn9400.liquidy.ui.Inter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Own iOS-like widgets (no Apple asset; structure after recording6/7). */
object IosWidgetTypes {
    const val CLOCK = "ios:clock"
    const val WORLD_CLOCK = "ios:worldclock"
    const val MONTH = "ios:month"
    const val CALENDAR = "ios:calendar"
    const val CALENDAR_LIST = "ios:calendar_list"
    const val BATTERY = "ios:battery"
    const val WEATHER = "ios:weather"
    const val PHOTOS = "ios:photos"
    const val REMINDERS = "ios:reminders"
    const val SCREEN_TIME = "ios:screentime"
    const val MUSIC = "ios:music"
    const val SHORTCUTS = "ios:shortcuts"
    const val NOTES = "ios:notes"
    const val STOCKS = "ios:stocks"
    const val NEWS = "ios:news"
    const val CONTACTS = "ios:contacts"
    val all = listOf(CLOCK, WORLD_CLOCK, CALENDAR, MONTH, BATTERY, WEATHER, PHOTOS, REMINDERS, SCREEN_TIME, MUSIC, SHORTCUTS, NOTES, STOCKS, NEWS, CONTACTS, CALENDAR_LIST)
    /** Offered as extra large (4×6, a whole page) — the same ones as in iOS 27; its clock and batteries aren't. */
    /**
     * Types without a large size, with how many of small and medium they have: the month one page in the gallery (same
     * recordings), the clock none larger than its medium World Clock (youtube xa33mu0Hl1M).
     */
    val limited = mapOf(MONTH to 1, CLOCK to 2, WORLD_CLOCK to 2)

    val extraLarge = setOf(CALENDAR, CALENDAR_LIST, WEATHER, PHOTOS, REMINDERS, MUSIC, SHORTCUTS, NOTES, STOCKS, NEWS)
}

/** Tapping an own widget opens the matching app (iOS: Calendar → Calendar, Clock → Clock, Batteries → nothing). */
fun openWidgetApp(context: Context, type: String, from: android.graphics.RectF? = null, widgetKey: String? = null) {
    if (type == IosWidgetTypes.REMINDERS) { RemindersStore.sheetOpen = true; return } // own list instead of a third-party app
    if (type == IosWidgetTypes.NOTES) { NotesStore.sheetOpen = true; return }
    val intent = when (type) {
        IosWidgetTypes.CALENDAR, IosWidgetTypes.CALENDAR_LIST, IosWidgetTypes.MONTH -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
        // open the clock APP (its normal start screen), found via the alarm action — only resolved, never sent: sending
        // SHOW_ALARMS is an alarm API that AOSP/LineageOS DeskClock guards with SET_ALARM (we only show a clock)
        IosWidgetTypes.CLOCK, IosWidgetTypes.WORLD_CLOCK -> context.packageManager.resolveActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS), 0)
            ?.activityInfo?.packageName?.let { context.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)
        IosWidgetTypes.SCREEN_TIME -> Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)
            .takeIf { io.github.janhurn9400.liquidy.data.ScreenTime.today(context) == null } ?: Intent("android.settings.DIGITAL_WELLBEING_SETTINGS")
        // the app that is playing, else any music app
        IosWidgetTypes.MUSIC -> io.github.janhurn9400.liquidy.data.SystemControls.media.value?.controller?.packageName
            ?.let { context.packageManager.getLaunchIntentForPackage(it) }
            ?: Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
        IosWidgetTypes.PHOTOS -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY)
        IosWidgetTypes.STOCKS -> Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://finance.yahoo.com/"))
        IosWidgetTypes.NEWS -> Intent(Intent.ACTION_VIEW, android.net.Uri.parse(io.github.janhurn9400.liquidy.data.NewsRepository.DEFAULT_SITE))
        // without the permission the widget asks for it: straight to the app's permission page
        IosWidgetTypes.CONTACTS -> if (io.github.janhurn9400.liquidy.data.FavoriteContacts.allowed(context))
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS)
            else Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
        else -> return
    }
    val locks = io.github.janhurn9400.liquidy.data.AppLocks
    val target = context.packageManager.resolveActivity(intent, 0)?.activityInfo
    if (target != null && locks.of(context, target.packageName, android.os.Process.myUserHandle()) != io.github.janhurn9400.liquidy.data.AppLocks.State.Open) {
        locks.unlock(context, target.loadLabel(context.packageManager).toString()) { runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        return
    }
    // with the Animation Module: the app grows out of the widget (same card as for the icon, starting with widget corners)
    val opts = from?.let { io.github.janhurn9400.liquidy.data.AppLaunchTransition.optionsFor(it,
        io.github.janhurn9400.liquidy.design.DesignTokens.widgetCorner.value * io.github.janhurn9400.liquidy.design.UiScale.density(context), widgetKey) }
    widgetKey?.let { k ->
        context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName?.let { io.github.janhurn9400.liquidy.data.AppLaunchTransition.widgetOrigins[it] = k }
    }
    val ok = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), opts?.toBundle()) }.isSuccess
    // nothing opened: show the widget again (the open animation had hidden it and waited for a window that never came)
    if (!ok) { io.github.janhurn9400.liquidy.data.AppLaunchTransition.launchingKey.value = null; widgetKey?.let { k -> io.github.janhurn9400.liquidy.data.AppLaunchTransition.widgetOrigins.values.remove(k) } }
}

/**
 * True while a widget is drawn in the Tinted icon style: widgets then paint their own background black, and [IosWidget]
 * maps the result by brightness from the tint plate (black) to the glyph colour (light content) — like iOS 27, where
 * widgets get the same opaque plate as the icons with light content (T-TINT, measured 10-16).
 */
internal val LocalWidgetTinted = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Background of an own widget: [normal], or black in the Tinted style (becomes the tint plate). */
@Composable
internal fun widgetBackground(normal: Color): Color = if (LocalWidgetTinted.current) Color.Transparent else normal

@Composable
fun IosWidget(type: String, cols: Int, rows: Int = 2, modifier: Modifier = Modifier, config: String? = null) {
    // the glass edge lies over every look; the caller clips to the widget's shape
    Box(modifier.widgetGlass()) { StyledIosWidget(type, cols, rows, Modifier.fillMaxSize(), config) }
}

@Composable
private fun StyledIosWidget(type: String, cols: Int, rows: Int, modifier: Modifier, config: String?) {
    val ia = io.github.janhurn9400.liquidy.design.IconAppearance
    // photos are the widget: nothing behind them, and a tint would falsify them
    val look = if (type == IosWidgetTypes.PHOTOS) WidgetLook.Original else WidgetLook.current()
    // Default: full colour on the widget's own solid background
    if (look == WidgetLook.Original || (look == WidgetLook.Dark && type == IosWidgetTypes.WEATHER)) {
        IosWidgetContent(type, cols, rows, modifier, config); return
    }
    if (look == WidgetLook.Dark) { // full colour on a solid dark card
        androidx.compose.runtime.CompositionLocalProvider(LocalWidgetTinted provides true) {
            IosWidgetContent(type, cols, rows, modifier.background(DARK_CARD), config)
        }
        return
    }
    val content = androidx.compose.runtime.remember(look, ia.hue, ia.saturation) { widgetContentEffect(look) }
    // Clear and Tinted: the folder's glass as the background; the widget drops its own and draws light on top
    androidx.compose.runtime.CompositionLocalProvider(LocalWidgetTinted provides true) {
        Box(modifier) {
            WidgetGlassPlate(look, Modifier.fillMaxSize())
            IosWidgetContent(type, cols, rows, Modifier.fillMaxSize().graphicsLayer { renderEffect = content }, config)
        }
    }
}

@Composable
private fun IosWidgetContent(type: String, cols: Int, rows: Int, modifier: Modifier, config: String?) {
    // a widget is a fixed frame: a larger system font would push its lower rows out (seen with the weather's hour row)
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
        androidx.compose.ui.unit.Density(density.density, minOf(density.fontScale, 1f))) { IosWidgetBody(type, cols, rows, modifier, config) }
}

@Composable
private fun IosWidgetBody(type: String, cols: Int, rows: Int, modifier: Modifier, config: String?) {
    when (type) {
        IosWidgetTypes.WEATHER -> WeatherWidget(cols, rows, modifier, io.github.janhurn9400.liquidy.data.WeatherRepository.Place.decode(config))
        IosWidgetTypes.PHOTOS -> PhotoWidget(modifier, config)
        IosWidgetTypes.REMINDERS -> RemindersWidget(cols, rows, modifier)
        IosWidgetTypes.CLOCK -> io.github.janhurn9400.liquidy.data.WorldClock.City.decode(config).let { if (cols >= 4) WorldClocks(modifier, it) else ClockWidget(modifier, it) }
        IosWidgetTypes.WORLD_CLOCK -> io.github.janhurn9400.liquidy.data.WorldClock.City.decode(config).let { if (cols >= 4) WorldClocks(modifier, it) else FourClocks(modifier, it) }
        IosWidgetTypes.CALENDAR_LIST -> if (rows >= 4) CalendarList(modifier, config) else CalendarWidget(cols, modifier, config)
        // "Up Next": large and extra large show today's and tomorrow's hours (gallery recordings, youtube qXTbxf84IeY and d3r6kq6ia3I)
        IosWidgetTypes.CALENDAR -> if (rows >= 4) CalendarDays(modifier, config) else CalendarWidget(cols, modifier, config)
        IosWidgetTypes.MONTH -> MonthWidget(cols, rows, modifier)
        IosWidgetTypes.BATTERY -> BatteryWidget(cols, rows, modifier)
        IosWidgetTypes.SCREEN_TIME -> ScreenTimeWidget(cols, rows, modifier)
        IosWidgetTypes.MUSIC -> MusicWidget(cols, rows, modifier)
        IosWidgetTypes.SHORTCUTS -> ShortcutsWidget(cols, rows, modifier)
        IosWidgetTypes.NOTES -> NotesWidget(cols, rows, modifier)
        IosWidgetTypes.STOCKS -> StocksWidget(cols, rows, modifier, config)
        IosWidgetTypes.NEWS -> NewsWidget(cols, rows, modifier, config)
        IosWidgetTypes.CONTACTS -> ContactsWidget(cols, rows, modifier)
        else -> Box(modifier.background(Color(0xFF1C1C1E)))
    }
}

// ── Clock (analogue, "Clock · City" in the picker, recording7 8.4 s; night look [MEASURED] user iPhone 10-18) ───────
// Night: grey plate with a slight gradient (58 → 42), slightly lighter dial (57), white numbers 1–12 and hour ticks, grey
// minute ticks, grey city abbreviation above and the hour offset ("-9") below the centre, white hands with a thin neck,
// orange second hand, white ring with an orange dot in the centre. Day: the same layout, white dial, black ink.
@Composable
private fun ClockWidget(modifier: Modifier, city: io.github.janhurn9400.liquidy.data.WorldClock.City? = null, bare: Boolean = false, small: Boolean = false) {
    val zone = city?.zoneId ?: java.time.ZoneId.systemDefault()
    var now by remember(zone) { mutableStateOf(LocalTime.now(zone)) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted(zone) { while (true) { now = LocalTime.now(zone); pause(1000L - System.currentTimeMillis() % 1000) } }
    val night = city != null && (now.hour < CLOCK_DAY_FROM || now.hour >= CLOCK_NIGHT_FROM)
    val tinted = LocalWidgetTinted.current
    val dark = night || tinted
    val face = if (night) CLOCK_NIGHT_DIAL else Color.White
    val ink = if (dark) Color.White else Color.Black
    val minorTick = if (dark) CLOCK_NIGHT_MINOR else CLOCK_DAY_MINOR
    val soft = if (dark) CLOCK_NIGHT_LABEL else CLOCK_DAY_LABEL
    val label = city?.name?.filter { it.isLetter() }?.take(3)?.uppercase()
    val offset = city?.zoneId?.let { z ->
        val t = java.time.Instant.now()
        val min = (z.rules.getOffset(t).totalSeconds - java.time.ZoneId.systemDefault().rules.getOffset(t).totalSeconds) / 60
        if (min == 0) null else (if (min > 0) "+" else "-") + kotlin.math.abs(min / 60) + (if (min % 60 != 0) ":%02d".format(kotlin.math.abs(min % 60)) else "")
    }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val plate = if (tinted || bare) Modifier
        else if (night) Modifier.background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(CLOCK_NIGHT_PLATE_TOP, CLOCK_NIGHT_PLATE_BOTTOM)))
        else Modifier.background(Color(0xFF1C1C1E))
    Box(modifier.then(plate), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension * if (bare) 0.5f else CLOCK_DIAL_SHARE
            val c = center
            if (!tinted) drawCircle(face, r, c) // tinted: the dial is part of the plate, ticks/hands light (iOS 27)
            fun text(t: String, size: Float, color: Color, at: Offset, weight: androidx.compose.ui.text.font.FontWeight) {
                val m = measurer.measure(t, androidx.compose.ui.text.TextStyle(fontFamily = io.github.janhurn9400.liquidy.ui.Inter,
                    fontWeight = weight, fontSize = (size / density / fontScale).sp, color = color))
                drawText(m, topLeft = Offset(at.x - m.size.width / 2f, at.y - m.size.height / 2f))
            }
            if (!small) for (i in 0 until 60) { // the four small dials have no ticks
                val a = Math.toRadians(i * 6.0)
                val long = i % 5 == 0
                val o = r * 0.945f; val inner = r * 0.88f // hour and minute ticks equally long, minute ticks grey [MEASURED]
                drawLine(if (long) ink else minorTick,
                    Offset(c.x + (sin(a) * inner).toFloat(), c.y - (cos(a) * inner).toFloat()),
                    Offset(c.x + (sin(a) * o).toFloat(), c.y - (cos(a) * o).toFloat()),
                    r * 0.017f, StrokeCap.Round)
            }
            for (h in 1..12) {
                val a = Math.toRadians(h * 30.0)
                // [MEASURED] cap height 0.16 r → font 0.22 r, bold, centres on 0.72 r
                val out = if (small) 0.8f else 0.72f
                text(h.toString(), r * if (small) 0.26f else 0.22f, ink, Offset(c.x + (sin(a) * r * out).toFloat(), c.y - (cos(a) * r * out).toFloat()),
                    androidx.compose.ui.text.font.FontWeight.Bold)
            }
            if (label != null && (!bare || small)) text(label, r * if (small) 0.26f else 0.2f, soft, Offset(c.x, c.y - r * 0.34f), androidx.compose.ui.text.font.FontWeight.SemiBold)
            if (offset != null && !bare) text(offset, r * 0.18f, soft, Offset(c.x, c.y + r * 0.38f), androidx.compose.ui.text.font.FontWeight.SemiBold)
            // hour/minute hand: thin neck from the centre, then the wide rounded body (iOS)
            fun hand(deg: Float, len: Float) = rotate(deg, c) {
                drawLine(ink, c, Offset(c.x, c.y - r * 0.17f), r * 0.025f)
                drawLine(ink, Offset(c.x, c.y - r * 0.17f), Offset(c.x, c.y - r * len), r * 0.075f, StrokeCap.Round)
            }
            hand(((now.hour % 12) + now.minute / 60f) * 30f, 0.52f)
            hand((now.minute + now.second / 60f) * 6f, 0.93f)
            drawCircle(ink, r * 0.07f, c)
            rotate(now.second * 6f, c) { drawLine(CLOCK_SECOND, Offset(c.x, c.y + r * 0.17f), Offset(c.x, c.y - r * 0.98f), r * 0.012f) }
            drawCircle(CLOCK_SECOND, r * 0.045f, c)
            drawCircle(if (dark) CLOCK_NIGHT_DIAL else Color.White, r * 0.015f, c)
        }
    }
}

/**
 * World Clock small: four dials with only the numerals and the city's three letters, light by day and dark by night,
 * off the gallery (youtube xa33mu0Hl1M).
 */
@Composable
private fun FourClocks(modifier: Modifier, chosen: io.github.janhurn9400.liquidy.data.WorldClock.City?) {
    val cities = worldCities(chosen)
    Column(modifier.background(widgetBackground(DARK_CARD)).padding(FOUR_PAD.dp), verticalArrangement = Arrangement.spacedBy(FOUR_GAP.dp)) {
        repeat(2) { line ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(FOUR_GAP.dp)) {
                repeat(2) { column -> ClockWidget(Modifier.weight(1f).fillMaxHeight(), cities[line * 2 + column], bare = true, small = true) }
            }
        }
    }
}

/** The chosen city (or this one) and the other places a World Clock shows. */
@Composable
private fun worldCities(chosen: io.github.janhurn9400.liquidy.data.WorldClock.City?): List<io.github.janhurn9400.liquidy.data.WorldClock.City> {
    val here = java.time.ZoneId.systemDefault()
    return remember(chosen, here) {
        val city = { z: String -> io.github.janhurn9400.liquidy.data.WorldClock.City(z, z.substringAfterLast('/').replace('_', ' ')) }
        (listOf(chosen ?: city(here.id).takeIf { '/' in here.id } ?: city("America/Los_Angeles")) +
            listOf("Asia/Tokyo", "Australia/Sydney", "Europe/Paris", "America/New_York").map(city)).distinctBy { it.zone }.take(4)
    }
}

/**
 * Medium: four cities in a row with day and hour difference under each dial, as in the iOS 27 user guide's Today View
 * picture (support.apple.com). The chosen city comes first; the other places are the defaults.
 */
@Composable
private fun WorldClocks(modifier: Modifier, chosen: io.github.janhurn9400.liquidy.data.WorldClock.City?) {
    val here = java.time.ZoneId.systemDefault()
    val cities = worldCities(chosen)
    var now by remember { mutableStateOf(java.time.Instant.now()) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted { while (true) { now = java.time.Instant.now(); pause(60_000L - System.currentTimeMillis() % 60_000L) } }
    val faded = Color(0xFF8E8E93)
    Row(modifier.background(widgetBackground(DARK_CARD)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cities.forEach { c ->
            val zone = c.zoneId ?: here
            val days = now.atZone(zone).toLocalDate().toEpochDay() - now.atZone(here).toLocalDate().toEpochDay()
            val hours = (zone.rules.getOffset(now).totalSeconds - here.rules.getOffset(now).totalSeconds) / 3600f
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                ClockWidget(Modifier.fillMaxWidth().aspectRatio(1f), c, bare = true)
                Spacer(Modifier.height(6.dp))
                val line: @Composable (String, Color) -> Unit = { t, colour ->
                    BasicText(t, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontFamily = Inter, fontSize = 12.sp, lineHeight = 13.sp, color = colour, fontWeight = FontWeight.Medium))
                }
                line(c.name, Color.White)
                line(stringResource(if (days < 0) R.string.widget_yesterday else if (days > 0) R.string.widget_tomorrow_short else R.string.widget_today), faded)
                line(stringResource(R.string.widget_hours, (if (hours < 0) "" else "+") + (if (hours % 1f == 0f) "${hours.toInt()}" else "$hours")), faded)
            }
        }
    }
}

// ── Calendar data (the widget itself: CalendarWidgets.kt) ─────────
data class CalEvent(val title: String, val time: String, val color: Int, val date: LocalDate = LocalDate.now(),
                    val start: Long = 0, val end: Long = 0, val allDay: Boolean = false)

/** The device's calendars (id, name, colour) for the widget setting "Calendars". */
internal fun deviceCalendars(context: Context): List<Triple<Long, String, Int>> {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
    val out = ArrayList<Triple<Long, String, Int>>()
    runCatching {
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf(CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.CALENDAR_COLOR), null, null, null)?.use { c ->
            while (c.moveToNext()) out += Triple(c.getLong(0), c.getString(1) ?: "", c.getInt(2) or (0xFF shl 24))
        }
    }
    return out
}

/**
 * The next [max] events within [days] days, today + tomorrow by default (only with calendar permission; without it the list
 * stays empty). [config] = selected calendar ids, comma-separated; null = all.
 */
suspend fun loadEvents(context: Context, config: String? = null, days: Int = 2, max: Int = 4): List<CalEvent> = withContext(Dispatchers.IO) {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return@withContext emptyList()
    val now = System.currentTimeMillis()
    val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        .let { ContentUrisCompat.appendRange(it, now, now + days * 24 * 3600_000L) }.build()
    val proj = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
        CalendarContract.Instances.DISPLAY_COLOR, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.CALENDAR_ID)
    val only = config?.split(',')?.mapNotNull { it.toLongOrNull() }?.toSet()
    val fmt = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
    val out = mutableListOf<CalEvent>()
    runCatching {
        context.contentResolver.query(uri, proj, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext() && out.size < max) {
                val end = c.getLong(2)
                if (end < now) continue
                if (only != null && c.getLong(5) !in only) continue
                val time = if (c.getInt(4) == 1) "" else fmt.format(java.util.Date(c.getLong(1))) + " – " + fmt.format(java.util.Date(end))
                // all-day events are stored as midnight UTC; one that has already begun counts for today
                val zone = if (c.getInt(4) == 1) java.time.ZoneOffset.UTC else java.time.ZoneId.systemDefault()
                val date = java.time.Instant.ofEpochMilli(c.getLong(1)).atZone(zone).toLocalDate()
                out += CalEvent(c.getString(0) ?: "", time, c.getInt(3) or (0xFF shl 24), maxOf(date, LocalDate.now()), c.getLong(1), end, c.getInt(4) == 1)
            }
        }
    }
    out
}

private object ContentUrisCompat {
    fun appendRange(b: android.net.Uri.Builder, start: Long, end: Long): android.net.Uri.Builder {
        android.content.ContentUris.appendId(b, start); android.content.ContentUris.appendId(b, end); return b
    }
}

// ── Batteries (ring + percent, iOS "Batteries") ────────────────────────────────────────────────
@Composable
private fun BatteryWidget(cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    var level by remember { mutableStateOf(batteryLevel(context)) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted { while (true) { level = batteryLevel(context); pause(60_000) } }
    // medium: four places in a row, the unused ones as empty rings; large: a line per device (published pictures of
    // older releases). Android gives a launcher no other device's charge, so only the phone's is filled
    if (rows >= 4) { BatteryList(level, modifier); return }
    if (cols >= 4) { BatteryRow(level, modifier); return }
    // small: ring with a phone glyph top left, percentage bottom left (iOS 27 user guide, Today View picture)
    val tinted = LocalWidgetTinted.current
    val ink = if (tinted) Color.White else Color.Black
    BoxWithConstraints(modifier.background(widgetBackground(Color.White))) {
        val side = minOf(maxWidth, maxHeight)
        Box(Modifier.fillMaxSize().padding(side * 0.09f)) {
            Box(Modifier.size(side * 0.39f), contentAlignment = Alignment.Center) {
                BatteryRing(level, ink, Modifier.fillMaxSize())
            }
            BasicText("$level%", Modifier.align(Alignment.BottomStart), maxLines = 1,
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Light, fontSize = (side.value * 0.26f).sp, color = ink))
        }
    }
}

/** A charge ring around a phone glyph; [level] null is an unused place, the grey ring alone. */
@Composable
private fun BatteryRing(level: Int?, ink: Color, modifier: Modifier) {
    Canvas(modifier) {
        val sw = size.minDimension * 0.11f
        val r = size.minDimension / 2 - sw / 2
        drawCircle(ink.copy(alpha = 0.12f), r, style = Stroke(sw))
        if (level == null) return@Canvas
        drawArc(if (level <= 20) Color(0xFFFF3B30) else Color(0xFF34C759), -90f, 360f * level / 100f, false, Offset(center.x - r, center.y - r),
            androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(sw, cap = StrokeCap.Round))
        phoneGlyph(ink, size.width)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.phoneGlyph(ink: Color, box: Float) {
    val w = box * 0.22f; val h = box * 0.4f
    drawRoundRect(ink, Offset(center.x - w / 2, center.y - h / 2), androidx.compose.ui.geometry.Size(w, h),
        androidx.compose.ui.geometry.CornerRadius(w * 0.25f), style = Stroke(box * 0.035f))
}

@Composable
private fun BatteryRow(level: Int, modifier: Modifier) {
    val ink = if (LocalWidgetTinted.current) Color.White else Color.Black
    Row(modifier.background(widgetBackground(Color.White)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(4) { i ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                BatteryRing(level.takeIf { i == 0 }, ink, Modifier.fillMaxWidth().aspectRatio(1f))
                Spacer(Modifier.height(12.dp))
                BasicText(if (i == 0) "$level%" else " ", maxLines = 1,
                    style = TextStyle(fontFamily = Inter, fontSize = 22.sp, color = ink))
            }
        }
    }
}

@Composable
private fun BatteryList(level: Int, modifier: Modifier) {
    val ink = if (LocalWidgetTinted.current) Color.White else Color.Black
    Column(modifier.background(widgetBackground(Color.White)).padding(horizontal = 18.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(24.dp)) { phoneGlyph(ink, size.width * 1.8f) }
            Spacer(Modifier.width(10.dp))
            BasicText(android.os.Build.MODEL, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = ink))
            BasicText("$level%", style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = ink))
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.size(28.dp, 13.dp)) {
                val body = size.width - 3.dp.toPx()
                drawRoundRect(ink.copy(alpha = 0.3f), size = androidx.compose.ui.geometry.Size(body, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()), style = Stroke(1.dp.toPx()))
                drawRoundRect(if (level <= 20) Color(0xFFFF3B30) else Color(0xFF34C759), Offset(2.dp.toPx(), 2.dp.toPx()),
                    androidx.compose.ui.geometry.Size((body - 4.dp.toPx()) * level / 100f, size.height - 4.dp.toPx()),
                    androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                drawRoundRect(ink.copy(alpha = 0.3f), Offset(body + 1.dp.toPx(), size.height * 0.3f),
                    androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height * 0.4f))
            }
        }
        // the unused places keep their lines
        repeat(6) {
            Box(Modifier.fillMaxWidth().height(0.6.dp).background(ink.copy(alpha = 0.12f)))
            Spacer(Modifier.height(48.dp))
        }
    }
}

/**
 * Today's time in apps: the total over a bar for each hour. Small shows nine hours of the day, medium the whole day with the
 * most used apps beside it, large the whole day with four apps below it. Off gallery and Home Screen recordings (Techrona and
 * Explore Error, how to add the Screen Time widget); which nine hours small shows is inferred from the two. The original
 * colours bars by app category and names the categories, which Android does not hand out. Without "Usage access" it says so
 * (tap opens it).
 */
@Composable
private fun ScreenTimeWidget(cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    var day by remember { mutableStateOf<io.github.janhurn9400.liquidy.data.ScreenTime.Day?>(null) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted {
        while (true) { day = withContext(Dispatchers.Default) { io.github.janhurn9400.liquidy.data.ScreenTime.today(context) }; pause(60_000) }
    }
    ScreenTimeContent(day, cols, modifier, rows)
}

@Composable
internal fun ScreenTimeContent(day: io.github.janhurn9400.liquidy.data.ScreenTime.Day?, cols: Int, modifier: Modifier, rows: Int = 2,
                               hour: Int = java.time.LocalTime.now().hour) {
    val context = LocalContext.current
    val tinted = LocalWidgetTinted.current
    val ink = if (tinted) Color.White else Color.Black
    val large = rows >= 4
    val summary: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(WIDGET_PAD.dp)) {
            if (day == null) {
                BasicText(stringResource(R.string.widget_screen_time), style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp, color = ink.copy(alpha = 0.55f)), maxLines = 1)
                BasicText(stringResource(R.string.widget_screen_time_access),
                    style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ink))
            } else {
                BasicText(io.github.janhurn9400.liquidy.data.ScreenTime.text(day.total), maxLines = 1,
                    style = TextStyle(fontFamily = Inter, fontSize = 26.sp, color = ink))
                Spacer(Modifier.height(8.dp))
                // small: nine hours up to the current one
                val window = if (cols >= 4) 0 until 24 else (hour - 7).coerceIn(0, 15).let { it until it + 9 }
                HourChart(day.hours, ink, Modifier.fillMaxWidth().weight(1f), window)
            }
        }
    }
    val app: @Composable (Int, Boolean) -> Unit = { i, named ->
        day?.top?.getOrNull(i)?.let { used ->
            val icon = remember(day.apps.getOrNull(i)) { day.apps.getOrNull(i)?.let { appBitmap(context, it) } }
            if (icon != null) androidx.compose.foundation.Image(icon, used.first, Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                if (named) BasicText(used.first, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = Inter, fontSize = 12.sp, color = ink))
                BasicText(io.github.janhurn9400.liquidy.data.ScreenTime.text(used.second), maxLines = 1,
                    style = TextStyle(fontFamily = Inter, fontSize = if (named) 11.sp else 13.sp, color = ink.copy(alpha = 0.55f)))
            }
        }
    }
    val strip = ink.copy(alpha = 0.06f)
    if (large) Column(modifier.background(widgetBackground(Color.White))) {
        summary(Modifier.weight(1.5f).fillMaxWidth())
        if (day != null) Column(Modifier.weight(1f).fillMaxWidth().background(strip).padding(horizontal = WIDGET_PAD.dp, vertical = 10.dp)) {
            repeat(2) { line ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(2) { column -> Row(Modifier.weight(1f).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) { app(line * 2 + column, true) } }
                }
            }
        }
    } else Row(modifier.background(widgetBackground(Color.White))) {
        summary(Modifier.weight(if (cols >= 4) 2.4f else 1f).fillMaxHeight())
        if (cols >= 4 && day != null) Column(Modifier.weight(1f).fillMaxHeight().background(strip)
            .padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            repeat(4) { i -> Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { app(i, false) } }
        }
    }
}

private fun appBitmap(context: Context, pkg: String): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val d = context.packageManager.getApplicationIcon(pkg)
    val b = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
    d.setBounds(0, 0, 96, 96); d.draw(android.graphics.Canvas(b)); b.asImageBitmap()
}.getOrNull()

/** A bar for each hour in [window], lines at 0, 30 and 60 minutes, a dotted line every six hours. */
@Composable
private fun HourChart(hours: LongArray, ink: Color, modifier: Modifier, window: IntRange = 0 until 24) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
    Canvas(modifier) {
        val label = TextStyle(fontFamily = Inter, fontSize = 9.sp, color = ink.copy(alpha = 0.45f))
        val right = 24.dp.toPx()
        val base = size.height - 12.dp.toPx()
        val top = 5.dp.toPx()
        val w = size.width - right
        listOf("0" to base, "30m" to (base + top) / 2, "60m" to top).forEach { (t, y) ->
            drawLine(ink.copy(alpha = 0.15f), Offset(0f, y), Offset(w, y), 0.6.dp.toPx())
            val m = measurer.measure(t, label)
            drawText(m, topLeft = Offset(w + 4.dp.toPx(), y - m.size.height / 2f))
        }
        val count = window.last - window.first + 1
        val slot = w / count
        // first mark: the next third hour from the start, then every six
        for (at in (window.first + 2) / 3 * 3..window.last step 6) {
            val x = slot * (at - window.first)
            val name = if (is24) "$at" else "${(at + 11) % 12 + 1} ${if (at < 12) "AM" else "PM"}"
            drawLine(ink.copy(alpha = 0.15f), Offset(x, top), Offset(x, size.height), 0.6.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())))
            drawText(measurer.measure(name, label), topLeft = Offset(x + 3.dp.toPx(), base + 1.dp.toPx()))
        }
        window.forEachIndexed { i, at ->
            val ms = hours.getOrElse(at) { 0L }
            if (ms > 0) {
                val h = (base - top) * (ms / 3_600_000f).coerceAtMost(1f)
                drawRoundRect(Color(0xFF007AFF), Offset(i * slot + slot * 0.15f, base - h),
                    androidx.compose.ui.geometry.Size(slot * 0.7f, h), androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()))
            }
        }
    }
}

private fun batteryLevel(context: Context): Int {
    val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0
    val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0); val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
    return (l * 100 / s.coerceAtLeast(1))
}

private const val WIDGET_PAD = 16f   // [ESTIMATED] padding of iOS widgets
private const val FOUR_PAD = 18f          // [MEASURED] World Clock small: margin, and between the dials
private const val FOUR_GAP = 9f
private const val CLOCK_DIAL_SHARE = 0.434f // dial radius ÷ widget edge [MEASURED 10-18: 182 / 420 px, side by side]
private val CLOCK_NIGHT_PLATE_TOP = Color(0xFF3A3A3C)    // [MEASURED] plate 58 at the top …
private val CLOCK_NIGHT_PLATE_BOTTOM = Color(0xFF2A2A2C) // … 42 at the bottom
private val CLOCK_NIGHT_DIAL = Color(0xFF39393B)         // [MEASURED] 57
private val CLOCK_NIGHT_MINOR = Color(0xFF8A8A8E)        // grey minute ticks
private val CLOCK_NIGHT_LABEL = Color(0xFFB4B4B8)        // [MEASURED] city/offset ≈ 180
private val CLOCK_DAY_MINOR = Color(0xFF9A9A9A)
private val CLOCK_DAY_LABEL = Color(0xFF8E8E93)
private val CLOCK_SECOND = Color(0xFFFF9F0A)
private const val CLOCK_DAY_FROM = 6     // iOS: light dial from 6 h …
private const val CLOCK_NIGHT_FROM = 18  // … dark from 18 h (local time of the city) [ESTIMATED]
private val DARK_CARD = Color(0xFF1C1C1E)
