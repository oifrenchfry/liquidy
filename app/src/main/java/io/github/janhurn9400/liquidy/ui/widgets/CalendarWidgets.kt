package io.github.janhurn9400.liquidy.ui.widgets

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.design.CalendarWidgetLayout as L
import io.github.janhurn9400.liquidy.ui.Inter
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

/*
 * The Calendar widget. Colours, the small layout and the two-day timeline of extra large follow the pictures in the
 * iOS 27 user guide (support.apple.com, "Add, edit, and remove widgets" and "What's new in iOS 27"). Medium and large
 * use the same pieces; their arrangement is a guess, no iOS 27 picture of them was found.
 */

private fun ink(tinted: Boolean, alpha: Float = 1f) = (if (tinted) Color.White else Color.Black).copy(alpha = alpha)

private fun style(size: Float, color: Color, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = (size * 1.2f).sp, color = color, fontWeight = weight)

/** "10–10:30AM" / "10:00–10:30": one half-day marker when both ends share it, no ":00" on the 12-hour clock. */
internal fun timeRange(start: LocalTime, end: LocalTime, is24: Boolean): String {
    if (is24) return "%d:%02d–%d:%02d".format(start.hour, start.minute, end.hour, end.minute)
    val half = { t: LocalTime -> if (t.hour < 12) "AM" else "PM" }
    val clock = { t: LocalTime -> "${(t.hour + 11) % 12 + 1}" + if (t.minute == 0) "" else ":%02d".format(t.minute) }
    return clock(start) + (if (half(start) == half(end)) "" else half(start)) + "–" + clock(end) + half(end)
}

private fun CalEvent.local(millis: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

@Composable
private fun CalEvent.times(): String {
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    return if (allDay || start == 0L) time else timeRange(local(start).toLocalTime(), local(end).toLocalTime(), is24)
}

@Composable
private fun DateHead(today: LocalDate, tinted: Boolean) {
    val locale = Locale.getDefault()
    BasicText(today.dayOfWeek.getDisplayName(JTextStyle.FULL, locale).uppercase(locale), maxLines = 1,
        style = style(L.weekday, L.red, FontWeight.SemiBold))
    BasicText(today.dayOfMonth.toString(), style = style(L.day, ink(tinted)))
}

@Composable
private fun AllDayRow(events: List<CalEvent>) {
    if (events.isEmpty()) return
    val tinted = LocalWidgetTinted.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(L.badge.dp).clip(CircleShape).background(Color(events[0].color)), contentAlignment = Alignment.Center) {
            BasicText("★", style = style(L.badge * 0.6f, Color.White))
        }
        Spacer(Modifier.width(4.dp))
        BasicText(if (events.size == 1) events[0].title else pluralStringResource(R.plurals.widget_all_day, events.size, events.size),
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = style(L.title, ink(tinted), FontWeight.SemiBold))
    }
}

/** Tinted box with the calendar's colour as a bar; [detail] lines only as far as the box is tall. */
@Composable
private fun EventBox(e: CalEvent, detail: Boolean, modifier: Modifier = Modifier, titleLines: Int = 1) {
    val tinted = LocalWidgetTinted.current
    val colour = Color(e.color)
    val text = lerp(colour, if (tinted) Color.White else Color.Black, L.textShade)
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(L.boxCorner.dp)).background(colour.copy(alpha = L.boxAlpha)).height(IntrinsicSize.Min)) {
        Box(Modifier.width(L.bar.dp).fillMaxHeight().background(colour))
        Column(Modifier.padding(horizontal = 4.dp, vertical = 1.dp)) {
            BasicText(e.title, maxLines = titleLines, overflow = TextOverflow.Ellipsis, style = style(L.event, text, FontWeight.SemiBold))
            if (detail) BasicText(e.times(), maxLines = 1, style = style(L.eventTime, text))
        }
    }
}

@Composable
private fun NoEvents() = BasicText(stringResource(R.string.no_events), style = style(L.event, ink(LocalWidgetTinted.current, L.faded)))

@Composable
private fun MoreEvents(events: List<CalEvent>) {
    if (events.isEmpty()) return
    val tinted = LocalWidgetTinted.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        events.take(2).forEach { Box(Modifier.width(2.dp).height(11.dp).background(Color(it.color))) }
        Spacer(Modifier.width(2.dp))
        BasicText(pluralStringResource(R.plurals.widget_more_events, events.size, events.size), maxLines = 1,
            style = style(L.eventTime, ink(tinted, L.faded)))
    }
}

/**
 * Small: date, all-day events, the next event, how many more. Medium: date and all-day events left, the next three events
 * right (iPadOS 27 user guide, Home Screen picture).
 */
@Composable
internal fun CalendarWidget(cols: Int, modifier: Modifier, config: String? = null) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val events by produceState(emptyList<CalEvent>(), today, config) { value = loadEvents(context, config, max = L.loadSmall) }
    CalendarContent(events, cols, modifier)
}

@Composable
internal fun CalendarContent(events: List<CalEvent>, cols: Int, modifier: Modifier) {
    val tinted = LocalWidgetTinted.current
    val today = LocalDate.now()
    val todays = events.filter { it.date == today }
    val allDay = todays.filter { it.allDay }
    val timed = todays.filter { !it.allDay }
    Row(modifier.background(widgetBackground(Color.White)).padding(L.pad.dp), horizontalArrangement = Arrangement.spacedBy(L.columnGap.dp)) {
        Column(Modifier.weight(1f)) {
            DateHead(today, tinted)
            Spacer(Modifier.height(L.gap.dp))
            if (cols < 4) {
                AllDayRow(allDay)
                if (allDay.isNotEmpty()) Spacer(Modifier.height(L.gap.dp))
                timed.firstOrNull()?.let { EventBox(it, detail = true) }
                if (todays.isEmpty()) NoEvents()
                if (timed.size > 1) { Spacer(Modifier.height(L.gap.dp)); MoreEvents(timed.drop(1)) }
            } else allDay.take(2).forEach { AllDayPill(it); Spacer(Modifier.height(L.gap.dp)) }
        }
        if (cols >= 4) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(L.gap.dp)) {
            timed.take(3).forEach { EventBox(it, detail = true) }
            if (todays.isEmpty()) NoEvents()
        }
    }
}

/** One all-day event on its own tinted pill, a star on the calendar's colour in front. */
@Composable
private fun AllDayPill(e: CalEvent) {
    val tinted = LocalWidgetTinted.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color(e.color).copy(alpha = L.boxAlpha)).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(L.badge.dp).clip(CircleShape).background(Color(e.color)), contentAlignment = Alignment.Center) {
            BasicText("★", style = style(L.badge * 0.6f, Color.White))
        }
        Spacer(Modifier.width(4.dp))
        BasicText(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style(L.event, ink(tinted), FontWeight.SemiBold))
    }
}

/**
 * The "List" widget: the coming week grouped by day, as many whole rows as fit, then how many more events the next day
 * holds. Measured on 9to5Mac's iOS 27 picture of the extra-large one (calendar-widget-list-ios-27.jpg); the large size
 * uses the same rows (guess).
 */
@Composable
internal fun CalendarList(modifier: Modifier, config: String?) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val events by produceState(emptyList<CalEvent>(), today, config) { value = loadEvents(context, config, days = L.listDays, max = L.listMax) }
    CalendarListContent(events, today, modifier)
}

@Composable
internal fun CalendarListContent(events: List<CalEvent>, today: LocalDate, modifier: Modifier) {
    val tinted = LocalWidgetTinted.current
    val locale = Locale.getDefault()
    val heading = remember(locale) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMM"), locale) }
    val tomorrow = stringResource(R.string.widget_tomorrow)
    BoxWithConstraints(modifier.background(widgetBackground(Color.White))
        .padding(horizontal = L.listPad.dp).padding(top = L.listPad.dp, bottom = L.listBottom.dp)) {
        val days = events.groupBy { it.date }.toSortedMap()
        var room = maxHeight.value - L.listHeading
        val shown = ArrayList<Pair<LocalDate, List<CalEvent>>>()
        var rest: Pair<LocalDate, List<CalEvent>>? = null // the first day with events that no longer fit
        for ((date, list) in days) {
            if (date != today) room -= L.listDayGap + L.listHeading
            var n = 0
            var used = 0f
            for (e in list) {
                val h = (if (e.allDay) L.listAllDay else L.listTimed) + L.listSpacing
                if (used + h > room) break
                used += h; n++
            }
            if (n > 0) shown += date to list.take(n)
            room -= used
            if (n < list.size) { rest = date to list.drop(n); break }
        }
        Column(Modifier.fillMaxWidth()) {
            @Composable
            fun head(date: LocalDate) = Box(Modifier.height(L.listHeading.dp), contentAlignment = Alignment.TopStart) {
                val text = if (date == today.plusDays(1)) tomorrow else date.format(heading).uppercase(locale)
                BasicText(text, maxLines = 1, style = style(L.listHead, if (date == today) L.red else ink(tinted, L.faded),
                    if (date == today) FontWeight.SemiBold else FontWeight.Medium))
            }
            if (shown.firstOrNull()?.first != today) { head(today); NoEvents() }
            shown.forEach { (date, list) ->
                if (date != today) Spacer(Modifier.height(L.listDayGap.dp))
                head(date)
                list.forEach { e -> ListRow(e); Spacer(Modifier.height(L.listSpacing.dp)) }
            }
            rest?.let { (date, list) ->
                if (shown.lastOrNull()?.first != date) {
                    // only with room for the day's name and the count
                    if (room >= 0f) { Spacer(Modifier.height(L.listDayGap.dp)); head(date); MoreEvents(list) }
                } else if (room >= L.listMore) MoreEvents(list)
            }
        }
    }
}

/** One event: bar, title, start over end at the right; all day: a round mark in the calendar's colour and the words. */
@Composable
private fun ListRow(e: CalEvent) {
    val tinted = LocalWidgetTinted.current
    val colour = Color(e.color)
    val text = lerp(colour, if (tinted) Color.White else Color.Black, L.textShade)
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    Row(Modifier.fillMaxWidth().height((if (e.allDay) L.listAllDay else L.listTimed).dp).clip(RoundedCornerShape(L.listCorner.dp))
        .background(colour.copy(alpha = L.listAlpha)).padding(start = 4.dp, end = 5.dp, top = 4.dp, bottom = 4.dp)) {
        if (e.allDay) Box(Modifier.align(Alignment.CenterVertically).size(L.badge.dp).clip(CircleShape).background(colour),
            contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size((L.badge * 0.55f).dp)) { // own calendar glyph
                val line = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx())
                drawRoundRect(Color.White, cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5.dp.toPx()), style = line)
                drawLine(Color.White, androidx.compose.ui.geometry.Offset(0f, size.height * 0.34f),
                    androidx.compose.ui.geometry.Offset(size.width, size.height * 0.34f), line.width)
            }
        } else Box(Modifier.width(L.bar.dp).fillMaxHeight().clip(RoundedCornerShape(50)).background(colour))
        Spacer(Modifier.width(4.dp))
        BasicText(e.title, Modifier.weight(1f).align(if (e.allDay) Alignment.CenterVertically else Alignment.Top),
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = style(L.listTitle, text, FontWeight.SemiBold))
        Spacer(Modifier.width(6.dp))
        if (e.allDay) BasicText(stringResource(R.string.widget_all_day_word), Modifier.align(Alignment.CenterVertically),
            style = style(L.listTitle, text))
        else if (e.start != 0L) Column(horizontalAlignment = Alignment.End) {
            listOf(e.start, e.end).forEach { at -> BasicText(clock(e.local(at).toLocalTime(), is24), maxLines = 1, style = style(L.listTitle, text)) }
        }
    }
}

/** "3:30PM" with the half-day letters small, "15:30" on the 24-hour clock. */
private fun clock(t: LocalTime, is24: Boolean) = androidx.compose.ui.text.buildAnnotatedString {
    if (is24) append("%d:%02d".format(t.hour, t.minute))
    else {
        append("%d:%02d".format((t.hour + 11) % 12 + 1, t.minute))
        pushStyle(androidx.compose.ui.text.SpanStyle(fontSize = L.listHalf.sp))
        append(if (t.hour < 12) "AM" else "PM")
    }
}

/** Extra large: today's and tomorrow's hours side by side, events as blocks, a red line at the current time. */
@Composable
internal fun CalendarDays(modifier: Modifier, config: String?) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    io.github.janhurn9400.liquidy.data.LaunchedWhileStarted {
        while (true) { now = LocalDateTime.now(); pause(L.tickMs) }
    }
    val events by produceState(emptyList<CalEvent>(), now.toLocalDate(), now.hour, config) {
        value = loadEvents(context, config, days = 2, max = L.listMax * 2)
    }
    CalendarDaysContent(events, now, modifier)
}

@Composable
internal fun CalendarDaysContent(events: List<CalEvent>, now: LocalDateTime, modifier: Modifier) {
    val tinted = LocalWidgetTinted.current
    val today = now.toLocalDate()
    val tomorrow = today.plusDays(1)
    Row(modifier.background(widgetBackground(Color.White)).padding(L.pad.dp), horizontalArrangement = Arrangement.spacedBy(L.columnGap.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val all = events.filter { it.date == today && it.allDay }
            DateHead(today, tinted)
            if (all.isNotEmpty()) Box(Modifier.padding(start = L.gutter.dp, top = 2.dp)) { AllDayRow(all) }
            Spacer(Modifier.height(L.gap.dp))
            Hours(events.filter { it.date == today && !it.allDay }, now.hour, now.toLocalTime(), Modifier.weight(1f))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            val all = events.filter { it.date == tomorrow && it.allDay }
            val timed = events.filter { it.date == tomorrow && !it.allDay }
            BasicText(stringResource(R.string.widget_tomorrow), style = style(L.weekday, ink(tinted, L.faded), FontWeight.SemiBold))
            if (all.isNotEmpty()) Box(Modifier.padding(top = 4.dp)) { AllDayRow(all) }
            Spacer(Modifier.height(L.gap.dp))
            val first = timed.minOfOrNull { java.time.Instant.ofEpochMilli(it.start).atZone(ZoneId.systemDefault()).hour } ?: L.morning
            Hours(timed, first, null, Modifier.weight(1f))
        }
    }
}

/** One day's hour lines from [first] on, [L.hour] apart; blocks that would overlap are pushed below the one before. */
@Composable
private fun Hours(events: List<CalEvent>, first: Int, marker: LocalTime?, modifier: Modifier) {
    val tinted = LocalWidgetTinted.current
    val is24 = DateFormat.is24HourFormat(LocalContext.current)
    BoxWithConstraints(modifier.fillMaxWidth().clip(RoundedCornerShape(0.dp))) {
        val height = maxHeight.value
        fun y(minutes: Float) = L.hourTop + (minutes - first * 60) / 60f * L.hour
        var h = first
        while (y(h * 60f) < height - 4) {
            Row(Modifier.offset(y = (y(h * 60f) - L.hourTop).dp).height((L.hourTop * 2).dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(if (is24) "${h % 24}" else "${(h + 11) % 12 + 1}", Modifier.width(L.gutter.dp),
                    style = style(L.eventTime, ink(tinted, L.faded), FontWeight.SemiBold))
                Box(Modifier.weight(1f).height(0.6.dp).background(ink(tinted, L.line)))
            }
            h++
        }
        var floor = 0f
        events.sortedBy { it.start }.forEach { e ->
            val from = LocalDateTime.ofInstant(Instant.ofEpochMilli(e.start), ZoneId.systemDefault()).toLocalTime()
            val begin = from.hour * 60f + from.minute
            val top = maxOf(y(begin), floor, 0f)
            val tall = maxOf(y(begin + (e.end - e.start) / 60_000f) - top, L.minBlock) - 1f
            if (top + L.minBlock <= height) {
                EventBox(e, detail = tall >= L.detailFrom, Modifier.padding(start = L.gutter.dp).offset(y = top.dp)
                    .height(minOf(tall, height - top).dp), titleLines = if (tall >= L.detailFrom) 2 else 1)
                floor = top + tall + 1f
            }
        }
        if (marker != null) {
            val at = y(marker.hour * 60f + marker.minute)
            Row(Modifier.offset(y = (at - 3).dp).padding(start = (L.gutter - 6).dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(L.red))
                Box(Modifier.weight(1f).height(1.5.dp).background(L.red))
            }
        }
    }
}
