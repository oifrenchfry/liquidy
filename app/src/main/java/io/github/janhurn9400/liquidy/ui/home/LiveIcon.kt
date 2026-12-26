package io.github.janhurn9400.liquidy.ui.home

import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import io.github.janhurn9400.liquidy.data.LiveIcons
import io.github.janhurn9400.liquidy.motion.Motion
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * The live Clock or Calendar icon. The clock steps only while its window is visible; with battery saver on, its second
 * hand ticks once a second, as the original's does in Low Power Mode. [still] = the fixed 10:09:30 the original shows
 * in App Library search results.
 */
@Composable
fun LiveIcon(kind: LiveIcons.Kind, label: String, colors: LiveIcons.Colors, modifier: Modifier, still: Boolean = false) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    val moving = kind == LiveIcons.Kind.Clock && !still
    val shown = io.github.janhurn9400.liquidy.glass.LocalPageShown.current
    if (moving) LaunchedWhileStarted(kind) {
        val power = context.getSystemService(PowerManager::class.java)
        while (true) {
            // no ticking on a page out of view: each step would still ask for a frame
            snapshotFlow { shown() }.first { it }
            now = LocalDateTime.now()
            val step = if (power.isPowerSaveMode) Motion.CLOCK_ICON_SAVER_STEP_MS else Motion.CLOCK_ICON_STEP_MS
            delay(step - System.currentTimeMillis() % step)
        }
    }
    Canvas(modifier.semantics { contentDescription = label }) {
        val tick = LiveIcons.minute // a new minute or date redraws the calendar
        val time = when {
            kind == LiveIcons.Kind.Calendar -> if (tick >= 0) LocalDateTime.now() else now
            still -> LocalDateTime.of(LocalDate.now(), LocalTime.of(10, 9, 30))
            else -> now
        }
        drawIntoCanvas { LiveIcons.draw(it.nativeCanvas, size.width, kind, time, colors) }
    }
}
