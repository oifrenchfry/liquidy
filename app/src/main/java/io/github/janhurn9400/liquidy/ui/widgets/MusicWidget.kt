package io.github.janhurn9400.liquidy.ui.widgets

import android.graphics.Bitmap
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.data.SystemControls
import io.github.janhurn9400.liquidy.design.MusicWidgetLayout as L
import io.github.janhurn9400.liquidy.ui.Inter
import kotlinx.coroutines.delay

/**
 * What played lately, newest first. Android gives a launcher no other app's library, so it is what this widget saw itself;
 * kept in memory only, nothing about the person's listening is stored.
 */
internal object RecentlyPlayed {
    class Track(val title: String, val artist: String, val art: Bitmap?)

    val items = mutableStateListOf<Track>()

    fun note(title: String, artist: String, art: Bitmap?) {
        if (title.isBlank()) return
        val at = items.indexOfFirst { it.title == title && it.artist == artist }
        if (at == 0 && (items[0].art != null || art == null)) return
        val old = if (at >= 0) items.removeAt(at).art else null
        // cover art often arrives a moment after the title, and at full size
        val small = art?.let { Bitmap.createScaledBitmap(it, L.recentArtPx, L.recentArtPx, true) } ?: old
        items.add(0, Track(title, artist, small))
        while (items.size > L.recentMax) items.removeAt(items.lastIndex)
    }
}

/**
 * What is playing, with play / pause and, on the wide sizes, back and forward; large and extra large add the tracks played
 * before. Needs notification access.
 */
@Composable
internal fun MusicWidget(cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    LaunchedWhileStarted {
        while (true) {
            SystemControls.refreshMedia(context)
            SystemControls.media.value?.let { RecentlyPlayed.note(it.title, it.artist, it.art) }
            delay(L.refreshMs)
        }
    }
    val m by SystemControls.media
    val title = m?.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.widget_music_idle)
    val art: @Composable (Float) -> Unit = { side ->
        Box(Modifier.size(side.dp).clip(RoundedCornerShape(L.artCorner.dp)).background(L.artEmpty), contentAlignment = Alignment.Center) {
            val bitmap = m?.art
            if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.size(side.dp), contentScale = ContentScale.Crop)
            else Canvas(Modifier.size((side / 2).dp)) { // own note glyph
                val s = size.width
                drawCircle(Color.White, s * 0.18f, Offset(s * 0.3f, s * 0.78f))
                drawLine(Color.White, Offset(s * 0.46f, s * 0.78f), Offset(s * 0.46f, s * 0.12f), s * 0.09f)
                drawLine(Color.White, Offset(s * 0.46f, s * 0.14f), Offset(s * 0.76f, s * 0.3f), s * 0.13f)
            }
        }
    }
    val names: @Composable () -> Unit = {
        Column {
            BasicText(title, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = L.titleSize.sp, color = Color.White),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            m?.artist?.takeIf { it.isNotBlank() }?.let {
                BasicText(it, style = TextStyle(fontFamily = Inter, fontSize = L.artistSize.sp, color = Color.White.copy(alpha = L.artistAlpha)),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val playing = m?.playing == true
    val toggle: @Composable () -> Unit = {
        Transport(if (playing) "Pause" else "Play", m != null, { m?.controller?.transportControls?.let { if (playing) it.pause() else it.play() } }) { s ->
            if (playing) for (x in listOf(0.34f, 0.66f)) drawLine(Color.White, Offset(s * x, s * 0.24f), Offset(s * x, s * 0.76f), s * 0.17f)
            else drawPath(triangle(s * 0.28f, s * 0.8f, s), Color.White)
        }
    }
    val box = modifier.background(widgetBackground(L.background)).padding(L.pad.dp)
    val player: @Composable (Modifier) -> Unit = { frame ->
        Row(frame, verticalAlignment = Alignment.CenterVertically) {
            art(L.artWide)
            Spacer(Modifier.width(L.pad.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(L.pad.dp)) {
                names()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Transport("Previous", m != null, { m?.controller?.transportControls?.skipToPrevious() }) { s -> skip(s, back = true) }
                    toggle()
                    Transport("Next", m != null, { m?.controller?.transportControls?.skipToNext() }) { s -> skip(s, back = false) }
                }
            }
        }
    }
    if (cols >= 4 && rows >= 4) Column(box) {
        player(Modifier.fillMaxWidth())
        // the track on top is not repeated below
        val before = RecentlyPlayed.items.filterNot { it.title == m?.title && it.artist == m?.artist }
        RecentList(before, Modifier.fillMaxWidth().weight(1f))
    } else if (cols >= 4) player(box)
    else Column(box, verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) { art(L.artSmall); toggle() }
        names()
    }
}

@Composable
private fun RecentList(tracks: List<RecentlyPlayed.Track>, modifier: Modifier) {
    if (tracks.isEmpty()) return
    BoxWithConstraints(modifier) {
        // only whole rows
        val room = ((maxHeight.value - L.headH) / L.rowH).toInt().coerceAtLeast(0)
        Column {
            Box(Modifier.height(L.headH.dp), contentAlignment = Alignment.BottomStart) {
                BasicText(stringResource(R.string.widget_music_recent), style = TextStyle(fontFamily = Inter,
                    fontWeight = FontWeight.SemiBold, fontSize = L.headSize.sp, color = Color.White.copy(alpha = L.artistAlpha)))
            }
            tracks.take(room).forEach { track ->
                Row(Modifier.fillMaxWidth().height(L.rowH.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(L.rowArt.dp).clip(RoundedCornerShape(L.artCorner.dp)).background(L.artEmpty)) {
                        track.art?.let { Image(it.asImageBitmap(), null, Modifier.size(L.rowArt.dp), contentScale = ContentScale.Crop) }
                    }
                    Spacer(Modifier.width(L.pad.dp))
                    Column {
                        BasicText(track.title, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold,
                            fontSize = L.titleSize.sp, color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(track.artist, style = TextStyle(fontFamily = Inter, fontSize = L.artistSize.sp,
                            color = Color.White.copy(alpha = L.artistAlpha)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private fun triangle(from: Float, to: Float, s: Float) = Path().apply {
    moveTo(from, s * 0.2f); lineTo(to, s * 0.5f); lineTo(from, s * 0.8f); close()
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.skip(s: Float, back: Boolean) {
    for (start in listOf(0.08f, 0.5f)) {
        val a = s * start; val b = s * (start + 0.42f)
        drawPath(if (back) triangle(b, a, s) else triangle(a, b, s), Color.White)
    }
}

@Composable
private fun Transport(label: String, enabled: Boolean, onClick: () -> Unit, glyph: androidx.compose.ui.graphics.drawscope.DrawScope.(Float) -> Unit) {
    Box(Modifier.size(L.button.dp).clip(CircleShape).then(if (enabled) Modifier.widgetTap(onClick) else Modifier).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { Canvas(Modifier.size(L.glyph.dp)) { glyph(size.width) } }
}
