package io.github.janhurn9400.liquidy.ui.widgets

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import android.content.Intent
import androidx.compose.foundation.layout.size
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.data.FavoriteContacts
import io.github.janhurn9400.liquidy.data.FavoriteContacts.Person
import io.github.janhurn9400.liquidy.design.ContactsWidgetLayout as L
import io.github.janhurn9400.liquidy.ui.Inter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun style(size: Float, colour: Color = Color.White, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, color = colour, fontWeight = weight, textAlign = TextAlign.Center)

/** The starred contacts as round pictures: one small, four wide, six large. */
@Composable
internal fun ContactsWidget(cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    val count = if (rows >= 4) L.columnsLarge * L.rowsLarge else if (cols >= 4) L.columns else 1
    // empty while loading, null = no permission
    var people by remember(count) { mutableStateOf<List<Person>?>(emptyList()) }
    val pause = io.github.janhurn9400.liquidy.data.rememberPageDelay()
    LaunchedWhileStarted(count) {
        while (true) { people = withContext(Dispatchers.IO) { FavoriteContacts.load(context, count) }; pause(L.refreshMs) }
    }
    ContactsContent(people, cols, rows, modifier)
}

@Composable
internal fun ContactsContent(people: List<Person>?, cols: Int, rows: Int, modifier: Modifier) {
    val context = LocalContext.current
    // the small widget with its two buttons keeps them closer to the corners than the usual margin
    val buttons = cols < 4 && rows < 4 && people?.firstOrNull()?.phone != null
    Box(modifier.background(widgetBackground(L.background)).padding(if (buttons) 0.dp else L.pad.dp), contentAlignment = Alignment.Center) {
        if (people.isNullOrEmpty()) {
            BasicText(stringResource(if (people == null) R.string.widget_contacts_permission else R.string.widget_contacts_empty),
                style = style(if (rows >= 4) L.hintLarge else L.hint, L.grey))
            return@Box
        }
        // sizes and counts off the widget gallery and the small widget on the Home Screen (Foxtecc, How to Add Contact
        // Widget on iPhone): one, four in a row, three by two
        val columns = if (rows >= 4) L.columnsLarge else if (cols >= 4) L.columns else 1
        val lines = if (rows >= 4) L.rowsLarge else 1
        val open: (Person) -> Unit = { p -> p.uri?.let { openFromWidget(context, Intent(Intent.ACTION_VIEW, it)) } }
        val face: @Composable (Person, Modifier, Float) -> Unit = { person, m, initials ->
            Box(m.aspectRatio(1f).clip(CircleShape).background(Brush.verticalGradient(listOf(L.monogramTop, L.monogramBottom))),
                contentAlignment = Alignment.Center) {
                if (person.photo != null) Image(person.photo, person.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else BasicText(person.initials, style = style(initials, weight = FontWeight.SemiBold))
            }
        }
        val name: @Composable (Person, Float) -> Unit = { person, size ->
            BasicText(person.first, style = style(size, if (LocalWidgetTinted.current) Color.White else Color.Black), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        val one = people.first()
        if (buttons && one.phone != null) {
            // the person above, call and message in the bottom corners
            Column(Modifier.fillMaxSize().padding(top = L.smallTop.dp, start = L.smallSide.dp, end = L.smallSide.dp, bottom = L.smallBottom.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.weight(1f).fillMaxWidth().widgetTap { open(one) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    face(one, Modifier.weight(1f, fill = false), L.initialsBig)
                    Spacer(Modifier.height(L.nameGap.dp))
                    name(one, L.nameBig)
                }
                Row(Modifier.fillMaxWidth()) {
                    Round(R.string.widget_contacts_call, { drawPath(handset(size.width), if (it) Color.White else Color.Black) }) {
                        openFromWidget(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", one.phone, null)))
                    }
                    Spacer(Modifier.weight(1f))
                    Round(R.string.widget_contacts_message, { bubble(if (it) Color.White else Color.Black) }) {
                        openFromWidget(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", one.phone, null)))
                    }
                }
            }
            return@Box
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(L.gap.dp)) {
            repeat(lines) { line ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(L.gap.dp)) {
                    repeat(columns) { column ->
                        val person = people.getOrNull(line * columns + column)
                        val big = columns != L.columns // small and large have the larger circles
                        if (person == null) Spacer(Modifier.weight(1f))
                        else Column(Modifier.weight(1f).fillMaxSize().widgetTap { open(person) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            face(person, Modifier.weight(1f, fill = false).then(if (big) Modifier.sizeIn(maxWidth = L.faceBig.dp, maxHeight = L.faceBig.dp)
                                else Modifier), if (big) L.initialsBig else L.initials)
                            Spacer(Modifier.height(L.nameGap.dp))
                            name(person, if (big) L.nameBig else L.name)
                        }
                    }
                }
            }
        }
    }
}

/** A round button with an own glyph. */
@Composable
private fun Round(label: Int, glyph: DrawScope.(dark: Boolean) -> Unit, onClick: () -> Unit) {
    val tinted = LocalWidgetTinted.current
    val text = stringResource(label)
    Box(Modifier.size(L.button.dp).clip(CircleShape).background((if (tinted) Color.White else Color.Black).copy(alpha = L.buttonAlpha))
        .widgetTap(onClick).semantics { contentDescription = text }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size((L.button * 0.46f).dp)) { glyph(tinted) }
    }
}

/** A telephone handset: a thick arc with its two ends. */
private fun handset(s: Float) = Path().apply {
    moveTo(s * 0.18f, s * 0.06f); lineTo(s * 0.38f, s * 0.06f); lineTo(s * 0.46f, s * 0.32f); lineTo(s * 0.32f, s * 0.42f)
    quadraticTo(s * 0.44f, s * 0.64f, s * 0.6f, s * 0.7f); lineTo(s * 0.72f, s * 0.56f); lineTo(s * 0.96f, s * 0.66f)
    lineTo(s * 0.94f, s * 0.86f); quadraticTo(s * 0.86f, s * 0.98f, s * 0.66f, s * 0.94f)
    quadraticTo(s * 0.2f, s * 0.8f, s * 0.07f, s * 0.32f); quadraticTo(s * 0.04f, s * 0.12f, s * 0.18f, s * 0.06f); close()
}

/** A speech bubble. */
private fun DrawScope.bubble(colour: Color) {
    val s = size.width
    drawOval(colour, Offset(0f, s * 0.08f), Size(s, s * 0.76f))
    drawPath(Path().apply { moveTo(s * 0.16f, s * 0.66f); lineTo(s * 0.08f, s * 0.96f); lineTo(s * 0.42f, s * 0.8f); close() }, colour)
}
