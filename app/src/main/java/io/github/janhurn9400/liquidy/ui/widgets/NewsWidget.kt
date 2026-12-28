package io.github.janhurn9400.liquidy.ui.widgets

import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.data.NewsRepository
import io.github.janhurn9400.liquidy.design.NewsWidgetLayout as L
import io.github.janhurn9400.liquidy.ui.Inter

private fun style(size: Float, colour: Color = Color.White, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = (size * 1.22f).sp, color = colour, fontWeight = weight)

/** Top stories: one headline small, two wide, five large, three with big pictures extra large. */
@Composable
internal fun NewsWidget(cols: Int, rows: Int, modifier: Modifier, config: String? = null) {
    val context = LocalContext.current
    val count = newsCount(cols, rows)
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted(config, count) {
        while (true) {
            NewsRepository.refresh(context, config)
            if (cols >= 4) NewsRepository.loadPictures(context, config, count)
            pause(L.checkMs)
        }
    }
    NewsContent(NewsRepository.stories(config), cols, rows, modifier)
}

private fun newsCount(cols: Int, rows: Int) = if (rows >= 6) L.listXl else if (rows >= 4) L.listLarge else if (cols >= 4) L.listWide else 1

@Composable
internal fun NewsContent(stories: List<NewsRepository.Story>, cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    if (rows >= 6 && stories.isNotEmpty()) {
        NewsFull(stories, modifier)
        return
    }
    Column(modifier.background(widgetBackground(L.background)).padding(horizontal = L.pad.dp, vertical = L.padV.dp)) {
        // "Top Stories" with the app's mark opposite, on white (iOS 27 user guide, Today View picture)
        TopStories(L.head)
        Spacer(Modifier.height(L.gap.dp))
        if (stories.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                BasicText(stringResource(R.string.widget_news_waiting), style = style(L.title, L.grey).copy(textAlign = TextAlign.Center))
            }
            return@Column
        }
        val count = newsCount(cols, rows)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(L.gap.dp)) {
            repeat(count) { i ->
                val story = stories.getOrNull(i)
                if (story == null) Spacer(Modifier.weight(1f))
                else Row(Modifier.weight(1f).fillMaxWidth().widgetTap { openLink(context, story.link) }) {
                    Column(Modifier.weight(1f)) {
                        BasicText(story.source, style = style(L.source, L.grey, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(story.title, style = style(L.title, if (LocalWidgetTinted.current) Color.White else Color.Black, FontWeight.SemiBold),
                            maxLines = if (count == 1) L.linesSmall else 2, overflow = TextOverflow.Ellipsis)
                    }
                    // the story's picture, a rounded square at the right (none on the small widget)
                    val picture = if (cols >= 4) NewsRepository.picture(story) else null
                    if (picture != null) {
                        Spacer(Modifier.width(L.gap.dp))
                        Image(picture, null, Modifier.size(L.picture.dp).clip(RoundedCornerShape(L.pictureCorner.dp)), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
    }
}

/** "Top Stories" with the app's mark opposite. */
@Composable
private fun TopStories(size: Float) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    BasicText(stringResource(R.string.widget_news_top), Modifier.weight(1f), style = style(size, L.accent, FontWeight.Bold), maxLines = 1)
    Canvas(Modifier.size(L.mark.dp)) { // own glyph: a folded sheet
        val w = this.size.width; val h = this.size.height
        drawRoundRect(L.accent, cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.2f))
        for (k in 0..2) drawLine(Color.White, androidx.compose.ui.geometry.Offset(w * 0.22f, h * (0.3f + k * 0.2f)),
            androidx.compose.ui.geometry.Offset(w * (if (k == 2) 0.6f else 0.78f), h * (0.3f + k * 0.2f)), h * 0.09f)
    }
}

/**
 * Extra large: three stories in equal blocks, each with a large picture, a line between them. Measured off the extra
 * large News widget on iOS 27 (video "How To Get Full Screen Widgets"). The original heads the second and third block
 * with a topic ("Emmy Awards", "Today's Podcast"); here that is the category the feed files the story under, and a
 * story without one gets no heading.
 */
@Composable
private fun NewsFull(stories: List<NewsRepository.Story>, modifier: Modifier) {
    val context = LocalContext.current
    val ink = if (LocalWidgetTinted.current) Color.White else Color.Black
    Column(modifier.background(widgetBackground(L.background)).padding(horizontal = L.fullPad.dp, vertical = L.fullPadV.dp)) {
        repeat(L.listXl) { i ->
            val story = stories.getOrNull(i)
            if (i > 0) Box(Modifier.fillMaxWidth().height(0.6.dp).background(ink.copy(alpha = L.lineAlpha)))
            val topic = if (i > 0) story?.topic.orEmpty() else ""
            // without a heading a story sits in the middle of its block
            Column(Modifier.weight(1f).fillMaxWidth().then(if (story == null) Modifier else Modifier.widgetTap { openLink(context, story.link) }),
                verticalArrangement = if (i == 0 || topic.isNotEmpty()) Arrangement.Top else Arrangement.Center) {
                if (i == 0) TopStories(L.fullHead)
                else if (topic.isNotEmpty()) BasicText(topic, Modifier.padding(top = L.fullTopicTop.dp),
                    style = style(L.fullHead, L.topic, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (story != null) Row(Modifier.fillMaxWidth().padding(top = L.gap.dp)) {
                    Column(Modifier.weight(1f)) {
                        BasicText(story.source, style = style(L.source, L.grey, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(story.title, style = style(L.fullTitle, ink, FontWeight.Medium), maxLines = L.linesSmall, overflow = TextOverflow.Ellipsis)
                    }
                    NewsRepository.picture(story)?.let {
                        Spacer(Modifier.width(L.gap.dp))
                        Image(it, null, Modifier.size(L.fullPicture.dp).clip(RoundedCornerShape(L.pictureCorner.dp)), contentScale = ContentScale.Crop)
                    }
                }
            }
        }
    }
}
