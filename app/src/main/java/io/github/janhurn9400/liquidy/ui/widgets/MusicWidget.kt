package io.github.janhurn9400.liquidy.ui.widgets

import android.app.SearchManager
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Process
import android.util.Base64
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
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
import io.github.janhurn9400.liquidy.data.AppLocks
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import io.github.janhurn9400.liquidy.data.SystemControls
import io.github.janhurn9400.liquidy.design.MusicWidgetLayout as L
import io.github.janhurn9400.liquidy.ui.Inter
import kotlinx.coroutines.delay

/**
 * What played lately, newest first. Android gives a launcher no other app's library, so it is what this widget saw itself.
 * Saved on the phone only: "recent_music" is not named in data_extraction_rules.xml, so it stays out of cloud backups.
 */
internal object RecentlyPlayed {
    class Track(val title: String, val artist: String, val art: Bitmap?, val app: String = "")

    val items = mutableStateListOf<Track>()
    private var loaded = false

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        runCatching {
            val a = JSONArray(prefs(c).getString("items", "[]"))
            items.clear()
            repeat(a.length()) {
                val o = a.getJSONObject(it)
                val art = o.optString("art").takeIf { s -> s.isNotEmpty() }?.let { s ->
                    val bytes = Base64.decode(s, Base64.NO_WRAP)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                items.add(Track(o.getString("t"), o.optString("a"), art, o.optString("p")))
            }
        }
    }

    private fun save(c: Context) {
        val a = JSONArray()
        items.forEach { track ->
            val o = JSONObject().put("t", track.title).put("a", track.artist).put("p", track.app)
            track.art?.let { art ->
                val out = ByteArrayOutputStream()
                art.compress(Bitmap.CompressFormat.JPEG, L.recentArtQuality, out)
                o.put("art", Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
            }
            a.put(o)
        }
        prefs(c).edit().putString("items", a.toString()).apply()
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("recent_music", Context.MODE_PRIVATE)

    fun note(c: Context, title: String, artist: String, art: Bitmap?, app: String = "") {
        if (title.isBlank()) return
        load(c)
        val at = items.indexOfFirst { it.title == title && it.artist == artist }
        if (at == 0 && (items[0].art != null || art == null)) return
        val old = if (at >= 0) items.removeAt(at).art else null
        // cover art often arrives a moment after the title, and at full size
        val small = art?.let { Bitmap.createScaledBitmap(it, L.recentArtPx, L.recentArtPx, true) } ?: old
        items.add(0, Track(title, artist, small, app))
        while (items.size > L.recentMax) items.removeAt(items.lastIndex)
        save(c)
    }
}

/**
 * Small and medium: what is playing, with play / pause and, on medium, back and forward. Large and extra large: the
 * original's "Recently Played" list. Needs notification access.
 */
@Composable
internal fun MusicWidget(cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    remember { RecentlyPlayed.load(context) }
    LaunchedWhileStarted {
        while (true) {
            SystemControls.refreshMedia(context)
            // a hidden or locked app's listening is not written down
            SystemControls.media.value?.let {
                if (AppLocks.of(context, it.controller.packageName, Process.myUserHandle()) == AppLocks.State.Open)
                    RecentlyPlayed.note(context, it.title, it.artist, it.art, it.controller.packageName)
            }
            delay(L.refreshMs)
        }
    }
    val m by SystemControls.media
    val playing = m?.playing == true
    val play: (RecentlyPlayed.Track) -> Unit = { track ->
        val now = SystemControls.media.value
        if (now != null && now.title == track.title && now.artist == track.artist) {
            if (now.playing) now.controller.transportControls.pause() else now.controller.transportControls.play()
        } else playAgain(context, track)
    }
    if (cols >= 4 && rows >= 6) {
        RecentList(L.rowsXl, modifier, { it.title == m?.title && it.artist == m?.artist && playing }, play)
        return
    }
    // what is on, or else the last thing that was
    val playingNow = m?.takeIf { it.title.isNotBlank() }
    val last = RecentlyPlayed.items.firstOrNull()
    val shown = playingNow?.let { RecentlyPlayed.Track(it.title, it.artist, it.art) } ?: last
    val before = RecentlyPlayed.items.filterNot { it.title == shown?.title && it.artist == shown?.artist }
    MusicPlayer(shown, playingNow != null, playing, if (rows >= 4) before else null, cols, modifier, play)
}

/**
 * Small to large. Medium and large follow published pictures of the original's widget (MakeUseOf, iOS 17): the cover, "Now
 * Playing", title, artist and a Play / Pause capsule on a plate coloured after the cover; large adds three earlier tracks.
 * No iOS 27 picture was found, and the small size is a guess.
 */
@Composable
internal fun MusicPlayer(shown: RecentlyPlayed.Track?, live: Boolean, playing: Boolean, before: List<RecentlyPlayed.Track>?, cols: Int,
                         modifier: Modifier, play: (RecentlyPlayed.Track) -> Unit) {
    val tinted = LocalWidgetTinted.current
    val plate = remember(shown?.art) {
        shown?.art?.let { lerp(Color(Bitmap.createScaledBitmap(it, 1, 1, true).getPixel(0, 0)), Color.Black, L.plateShade) } ?: L.background
    }
    val faded = Color.White.copy(alpha = L.artistAlpha)
    fun style(size: Float, colour: Color = Color.White, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = (size * 1.25f).sp, color = colour, fontWeight = weight)
    val cover: @Composable (RecentlyPlayed.Track?, Modifier) -> Unit = { track, m ->
        Box(m.clip(RoundedCornerShape(L.artCorner.dp)).background(L.artEmpty), contentAlignment = Alignment.Center) {
            val art = track?.art
            if (art != null) Image(art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Canvas(Modifier.fillMaxSize(0.4f)) { note(size.width) }
        }
    }
    val words: @Composable () -> Unit = {
        if (shown != null) BasicText(stringResource(if (live) R.string.widget_music_now else R.string.widget_music_recent).uppercase(),
            style = style(L.caption, faded, FontWeight.SemiBold), maxLines = 1)
        BasicText(shown?.title ?: stringResource(R.string.widget_music_idle), style = style(L.titleSize, weight = FontWeight.SemiBold),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(shown?.artist.orEmpty(), style = style(L.artistSize, faded), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val box = modifier.then(if (tinted) Modifier else Modifier.background(plate)).padding(L.pad.dp)
    val head: @Composable (Modifier) -> Unit = { frame ->
        Row(frame) {
            cover(shown, Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true))
            Spacer(Modifier.width(L.pad.dp))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                words()
                if (shown != null) {
                    Spacer(Modifier.height(L.capsuleGap.dp))
                    val label = stringResource(if (live && playing) R.string.widget_music_pause else R.string.widget_music_play)
                    Row(Modifier.clip(CircleShape).background(Color.White.copy(alpha = L.capsuleAlpha)).widgetTap { play(shown) }
                        .padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(11.dp)) { playGlyph(live && playing) }
                        Spacer(Modifier.width(6.dp))
                        BasicText(label, style = style(L.artistSize, weight = FontWeight.SemiBold), maxLines = 1)
                    }
                }
            }
            Canvas(Modifier.size(L.headGlyph.dp)) { note(size.width) }
        }
    }
    when {
        cols < 4 -> Column(box, verticalArrangement = Arrangement.SpaceBetween) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                cover(shown, Modifier.size(L.artSmall.dp))
                Canvas(Modifier.size(L.headGlyph.dp)) { note(size.width) }
            }
            Column { words() }
        }
        before == null -> head(box)
        else -> Column(box) {
            head(Modifier.fillMaxWidth().height(L.headArt.dp))
            Spacer(Modifier.height(L.pad.dp))
            if (before.isNotEmpty()) BasicText(stringResource(R.string.widget_music_recent).uppercase(),
                style = style(L.caption, faded, FontWeight.SemiBold), maxLines = 1)
            before.take(L.rowsLarge).forEach { track ->
                Row(Modifier.fillMaxWidth().weight(1f).widgetTap { play(track) }, verticalAlignment = Alignment.CenterVertically) {
                    cover(track, Modifier.fillMaxHeight(0.84f).aspectRatio(1f, matchHeightConstraintsFirst = true))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        BasicText(track.title, style = style(L.titleSize), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(track.artist, style = style(L.artistSize, faded), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(Modifier.size(L.playCircle.dp).clip(CircleShape).background(Color.White.copy(alpha = L.capsuleAlpha))
                        .semantics { contentDescription = "Play" }, contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size((L.playCircle * 0.42f).dp)) { playGlyph(false) }
                    }
                }
            }
            repeat(L.rowsLarge - before.take(L.rowsLarge).size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.playGlyph(pause: Boolean) {
    val s = size.width
    if (pause) for (x in listOf(0.3f, 0.7f)) drawLine(Color.White, Offset(s * x, s * 0.12f), Offset(s * x, s * 0.88f), s * 0.22f)
    else drawPath(triangle(s * 0.14f, s * 0.96f, s), Color.White)
}

/** Asks the app a track came from to find and play it again; Android offers nothing more exact for a past track. */
private fun playAgain(c: Context, track: RecentlyPlayed.Track) {
    val ask = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        .putExtra(SearchManager.QUERY, "${track.title} ${track.artist}".trim())
        .putExtra(MediaStore.EXTRA_MEDIA_TITLE, track.title)
        .putExtra(MediaStore.EXTRA_MEDIA_ARTIST, track.artist)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (track.app.isNotEmpty()) ask.setPackage(track.app)
    // an app without that action is simply opened
    runCatching { c.startActivity(ask) }.onFailure {
        c.packageManager.getLaunchIntentForPackage(track.app)?.let { open -> runCatching { c.startActivity(open) } }
    }
}

@Composable
private fun RecentList(rows: Int, modifier: Modifier, isPlaying: (RecentlyPlayed.Track) -> Boolean, play: (RecentlyPlayed.Track) -> Unit) {
    val tinted = LocalWidgetTinted.current
    val back = if (tinted) Modifier else Modifier.background(Brush.verticalGradient(listOf(L.listTop, L.listBottom)))
    val faded = Color.White.copy(alpha = L.artistAlpha)
    Column(modifier.then(back).padding(start = L.listStart.dp, end = L.listEnd.dp, bottom = L.listEnd.dp)) {
        Row(Modifier.fillMaxWidth().height(L.listHead.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stringResource(R.string.widget_music_recent), Modifier.weight(1f), style = TextStyle(fontFamily = Inter,
                fontWeight = FontWeight.Bold, fontSize = L.headSize.sp, color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Canvas(Modifier.size(L.headGlyph.dp)) { note(size.width) }
        }
        val tracks = RecentlyPlayed.items.take(rows)
        if (tracks.isEmpty()) BasicText(stringResource(R.string.widget_music_idle),
            style = TextStyle(fontFamily = Inter, fontSize = L.rowTitleSize.sp, color = faded))
        tracks.forEach { track ->
            Row(Modifier.fillMaxWidth().weight(1f).widgetTap { play(track) }, verticalAlignment = Alignment.CenterVertically) {
                // square, as large as the measured art or what the row leaves
                Box(Modifier.heightIn(max = L.rowArt.dp).fillMaxHeight(0.82f).aspectRatio(1f, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(L.rowCorner.dp)).background(L.artEmpty)) {
                    track.art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Spacer(Modifier.width(L.rowTextGap.dp))
                Column(Modifier.weight(1f)) {
                    BasicText(track.title, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold,
                        fontSize = L.rowTitleSize.sp, color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicText(track.artist, style = TextStyle(fontFamily = Inter, fontSize = L.rowArtistSize.sp, color = faded),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(L.listEnd.dp))
                Box(Modifier.size(L.playCircle.dp).clip(CircleShape).background(Color.White.copy(alpha = L.playAlpha))
                    .semantics { contentDescription = "Play" }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size((L.playCircle * 0.42f).dp)) { playGlyph(isPlaying(track)) }
                }
            }
        }
        // rows keep their height when fewer tracks are known
        repeat(rows - maxOf(tracks.size, 1)) { Spacer(Modifier.weight(1f)) }
    }
}

/** Own note glyph. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.note(s: Float) {
    drawCircle(Color.White, s * 0.18f, Offset(s * 0.3f, s * 0.78f))
    drawLine(Color.White, Offset(s * 0.46f, s * 0.78f), Offset(s * 0.46f, s * 0.12f), s * 0.09f)
    drawLine(Color.White, Offset(s * 0.46f, s * 0.14f), Offset(s * 0.76f, s * 0.3f), s * 0.13f)
}

private fun triangle(from: Float, to: Float, s: Float) = Path().apply {
    moveTo(from, s * 0.2f); lineTo(to, s * 0.5f); lineTo(from, s * 0.8f); close()
}
