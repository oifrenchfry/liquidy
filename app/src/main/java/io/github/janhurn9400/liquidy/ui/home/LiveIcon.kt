package io.github.janhurn9400.liquidy.ui.home

import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import android.os.PowerManager
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.viewinterop.AndroidView
import android.view.SurfaceView
import android.graphics.PorterDuff
import android.graphics.PixelFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.janhurn9400.liquidy.data.LaunchedWhileStarted
import io.github.janhurn9400.liquidy.data.LiveIcons
import io.github.janhurn9400.liquidy.motion.Motion
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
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
    val mayFloat = LocalHandMayFloat.current
    val focused = LocalWindowInfo.current.isWindowFocused // a dialog, the shade or another app: not floating
    val onSurface = moving && handOnSurface && mayFloat != null
    // and only while in front: going to Android's recent apps pauses the launcher before the focus is gone
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val front = focused && state.isAtLeast(Lifecycle.State.RESUMED)
    val floating by remember(onSurface, front, mayFloat, shown) {
        derivedStateOf { onSurface && front && mayFloat?.invoke() == true && shown() }
    }
    // true while the surface has the hand on screen: the window draws it until then, and again before it is taken away
    var onScreen by remember { mutableStateOf(false) }
    if (moving) LaunchedWhileStarted(kind, onScreen) {
        val power = context.getSystemService(PowerManager::class.java)
        while (true) {
            // no ticking on a page out of view: each step would still ask for a frame
            if (!shown()) snapshotFlow { shown() }.first { it }
            now = LocalDateTime.now()
            if (onScreen) { delay(10_000L - System.currentTimeMillis() % 10_000L); continue } // only the face
            val step = if (power.isPowerSaveMode) Motion.CLOCK_ICON_SAVER_STEP_MS else Motion.CLOCK_ICON_STEP_MS
            delay(step - System.currentTimeMillis() % step)
        }
    }
    if (kind == LiveIcons.Kind.Calendar) {
        Canvas(modifier.semantics { contentDescription = label }) {
            val tick = LiveIcons.minute // a new minute or date redraws the calendar
            val time = if (tick >= 0) LocalDateTime.now() else now
            drawIntoCanvas { LiveIcons.draw(it.nativeCanvas, size.width, kind, time, colors) }
        }
        return
    }
    fun time() = if (still) LocalDateTime.of(LocalDate.now(), LocalTime.of(10, 9, 30)) else now
    // The second hand is drawn alone in a layer of its own. The rest (ticks, numbers, two hands) costs far more to draw
    // and changes slowly: once every ten seconds, a degree of the minute hand.
    // Don't turn that layer with rotationZ: to Compose a moved layer is a layout change, and while any accessibility
    // service is on (our own power button one is) each of those walks the whole launcher's semantics tree.
    val face by remember(still) { derivedStateOf { time().let { it.withNano(0).withSecond(it.second / 10 * 10) } } }
    Box(modifier.semantics { contentDescription = label }) {
        Canvas(Modifier.matchParentSize().graphicsLayer()) {
            drawIntoCanvas { LiveIcons.draw(it.nativeCanvas, size.width, kind, face, colors, withSecond = false) }
        }
        if (onSurface) SurfaceHand(colors, Modifier.matchParentSize(), { floating }) { onScreen = it }
        if (!onScreen) Canvas(Modifier.matchParentSize().graphicsLayer()) {
            val degrees = time().let { (it.second + it.nano / 1e9f) * 6f }
            drawIntoCanvas { LiveIcons.secondHand(it.nativeCanvas, size.width, degrees, colors) }
        }
    }
}

/** How long both the window and the surface draw the hand while it changes over: two frames at 60 Hz. */
private const val HANDOVER_MS = 34L

/**
 * Set around the icons of the Home Screen pages and the dock: whether nothing covers or moves them right now. null
 * elsewhere (menus, drag copies, the App Library …), where the hand is always drawn in the window.
 */
val LocalHandMayFloat = androidx.compose.runtime.staticCompositionLocalOf<(() -> Boolean)?> { null }

/**
 * Under test, off unless `adb shell setprop debug.liquidy.surfaceclock 1` was set before Liquidy started: at rest the
 * second hand is drawn on a surface of its own, so that its steps don't redraw the window (about half the processor time
 * on the Pixel). The surface lies on top of the whole window, so it is emptied the moment anything opens or moves
 * ([LocalHandMayFloat]) and the hand is drawn in the window again.
 */
private val surfaceMode: String by lazy {
    runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
            .invoke(null, "debug.liquidy.surfaceclock") as String
    }.getOrDefault("")
}
private val handOnSurface: Boolean get() = surfaceMode == "1" || surfaceMode == "2"
/** 2: the surface is drawn by the processor, without the graphics chip's set-up for every step. To be compared with 1. */
private val drawnInSoftware: Boolean get() = surfaceMode == "2"

@Composable
private fun SurfaceHand(colors: LiveIcons.Colors, modifier: Modifier, floating: () -> Boolean, onScreen: (Boolean) -> Unit) {
    val context = LocalContext.current
    val view = remember {
        SurfaceView(context).apply { setZOrderOnTop(true); holder.setFormat(PixelFormat.TRANSLUCENT) }
    }
    val on by androidx.compose.runtime.rememberUpdatedState(floating)
    val report by androidx.compose.runtime.rememberUpdatedState(onScreen)
    LaunchedWhileStarted(view, colors) {
        val power = context.getSystemService(PowerManager::class.java)
        withContext(Dispatchers.Default) {
            fun post(hand: Boolean) {
                val holder = view.holder
                if (holder.surface.isValid) runCatching {
                    val canvas = if (drawnInSoftware) holder.lockCanvas() else holder.lockHardwareCanvas()
                    try {
                        canvas.drawColor(android.graphics.Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                        val t = LocalTime.now()
                        if (hand) LiveIcons.secondHand(canvas, canvas.width.toFloat(), (t.second + t.nano / 1e9f) * 6f, colors)
                    } finally { holder.unlockCanvasAndPost(canvas) }
                }
            }
            try {
                snapshotFlow { on() }.collectLatest { float ->
                    if (!float) {
                        report(false) // the window draws the hand again; only then empty the surface, or it blinks
                        delay(HANDOVER_MS)
                        post(false)
                    }
                    var up = false
                    while (float) {
                        post(true)
                        if (!up) { delay(HANDOVER_MS); report(true); up = true }
                        val step = if (power.isPowerSaveMode) Motion.CLOCK_ICON_SAVER_STEP_MS else Motion.CLOCK_ICON_STEP_MS
                        delay(step - System.currentTimeMillis() % step)
                    }
                }
            } finally { report(false); post(false) } // the window behind stops: nothing of the hand stays behind
        }
    }
    AndroidView({ view }, modifier)
}
