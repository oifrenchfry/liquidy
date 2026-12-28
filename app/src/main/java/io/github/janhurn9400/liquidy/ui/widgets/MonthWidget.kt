package io.github.janhurn9400.liquidy.ui.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import io.github.janhurn9400.liquidy.ui.Inter
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle as JTextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/** The weeks of [month] as rows of seven, null where the day belongs to a neighbouring month. */
internal fun monthWeeks(month: YearMonth, locale: Locale): List<List<LocalDate?>> {
    val first = WeekFields.of(locale).firstDayOfWeek
    val lead = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
    val days = List<LocalDate?>(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
    return days.chunked(7).map { week -> week + List<LocalDate?>(7 - week.size) { null } }
}

/**
 * Calendar as a month: name and year in red, arrows to leaf through (where the widget is wide enough), this week on a
 * band and today in a red circle [from the original's video; sizes ESTIMATED].
 */
/**
 * The month's name, weekday letters and days, today in a red disc, weekends grey: the small size after a picture of the
 * original's widget gallery (iDownloadBlog, iOS 16). Medium and large are the same, larger; a guess.
 */
@Composable
internal fun MonthWidget(cols: Int, rows: Int, modifier: Modifier) {
    val locale = Locale.getDefault()
    var today by remember { mutableStateOf(LocalDate.now()) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted(Unit) { while (true) { today = LocalDate.now(); pause(60_000L) } }
    val month = YearMonth.from(today)
    val large = rows >= 4
    val size = if (large) 15f else 10f
    val ink = if (LocalWidgetTinted.current) Color.White else Color.Black
    val grey = ink.copy(alpha = 0.45f)
    fun weekend(day: java.time.DayOfWeek) = day == java.time.DayOfWeek.SATURDAY || day == java.time.DayOfWeek.SUNDAY
    fun style(color: Color, sp: Float = size, weight: FontWeight = FontWeight.SemiBold) =
        TextStyle(fontFamily = Inter, fontWeight = weight, fontSize = sp.sp, color = color, textAlign = TextAlign.Center)
    Column(modifier.background(widgetBackground(Color.White)).padding(if (large) 16.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(month.month.getDisplayName(JTextStyle.FULL_STANDALONE, locale).uppercase(locale), Modifier.padding(start = 3.dp),
            style = style(MONTH_RED, size + 1, FontWeight.Bold).copy(textAlign = TextAlign.Start), maxLines = 1)
        Row(Modifier.fillMaxWidth()) {
            val first = WeekFields.of(locale).firstDayOfWeek
            for (i in 0L until 7) first.plus(i).let { d ->
                BasicText(d.getDisplayName(JTextStyle.NARROW_STANDALONE, locale), Modifier.weight(1f), style = style(if (weekend(d)) grey else ink, size - 1))
            }
        }
        monthWeeks(month, locale).forEach { week ->
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                week.forEach { day ->
                    Box(Modifier.weight(1f).height((size + if (large) 14 else 6).dp), contentAlignment = Alignment.Center) {
                        if (day == today) Box(Modifier.size((size + if (large) 10 else 6).dp).background(MONTH_RED, CircleShape))
                        if (day != null) BasicText("${day.dayOfMonth}",
                            style = style(if (day == today) Color.White else if (weekend(day.dayOfWeek)) grey else ink), maxLines = 1)
                    }
                }
            }
        }
    }
}

private val MONTH_RED = Color(0xFFFF453A)
