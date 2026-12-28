package io.github.janhurn9400.liquidy.ui.home

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.janhurn9400.liquidy.R
import io.github.janhurn9400.liquidy.data.AppLocks
import io.github.janhurn9400.liquidy.data.AppSwitcher
import io.github.janhurn9400.liquidy.design.SwitcherLayout
import io.github.janhurn9400.liquidy.motion.Motion
import io.github.janhurn9400.liquidy.ui.Inter
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The switcher (iPhone User Guide, "Switch between open apps" and "Quit and reopen an app"): the most recent app first,
 * swipe right for older ones, tap to return, swipe an app up to quit it. Card size, the overlapping stack and the name
 * above the card are measured (RESEARCH "App switcher"); the motion is estimated.
 */
@Composable
fun AppSwitcherView(model: HomeModel, wallpaper: ImageBitmap) {
    if (!AppSwitcher.open) return
    val context = LocalContext.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, Motion.switcherOpen.spec()) }
    // back to Home: the cards leave to the left while the home screen underneath comes clear
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val dismiss = {
        if (!leaving) {
            leaving = true
            scope.launch { shown.animateTo(0f, Motion.switcherClose.spec()); AppSwitcher.close() }
        }
        Unit
    }
    BackHandler { dismiss() }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value.coerceIn(0f, 1f) }.tapAway { dismiss() }) {
        Image(wallpaper, null, Modifier.fillMaxSize().blur(SwitcherLayout.BLUR.dp), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = SwitcherLayout.DIM)))
        val tasks = AppSwitcher.tasks
        when {
            !AppSwitcher.canList(context) -> NoAccess()
            tasks == null -> Unit
            tasks.isEmpty() -> Message(stringResource(R.string.switcher_empty), Modifier.align(Alignment.Center))
            else -> {
                val cardW = maxWidth * SwitcherLayout.CARD_SCALE
                val cardH = maxHeight * SwitcherLayout.CARD_SCALE
                Stack(model, tasks, cardW, cardH, Modifier.align(Alignment.Center).offset(y = -SwitcherLayout.RAISE.dp).graphicsLayer {
                    val s = SwitcherLayout.FROM_SCALE + (1f - SwitcherLayout.FROM_SCALE) * shown.value
                    scaleX = s; scaleY = s
                    if (leaving) translationX = -(1f - shown.value) * this@BoxWithConstraints.constraints.maxWidth
                })
            }
        }
    }
}

/**
 * The cards lie on top of each other, the newest topmost. Dragging right walks back to older ones; [position] is the
 * index of the card in front.
 */
@Composable
private fun Stack(model: HomeModel, tasks: List<AppSwitcher.Task>, width: Dp, height: Dp, modifier: Modifier) {
    val position = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val widthPx = with(LocalDensity.current) { width.toPx() }
    val step = widthPx * SwitcherLayout.STEP
    val last = (tasks.size - 1).coerceAtLeast(0).toFloat()
    LaunchedEffect(last) { if (position.value > last) position.animateTo(last, Motion.switcherSnap.spec()) }
    Box(modifier.fillMaxWidth().draggable(
        rememberDraggableState { d -> scope.launch(start = CoroutineStart.UNDISPATCHED) { position.snapTo((position.value + d / step).coerceIn(0f, last)) } },
        Orientation.Horizontal,
        onDragStopped = { velocity ->
            val speed = velocity / step
            val target = (position.value + speed * SwitcherLayout.FLING).roundToInt().toFloat().coerceIn(0f, last)
            position.animateTo(target, Motion.switcherSnap.spec(), speed)
        }), contentAlignment = Alignment.Center) {
        val front = position.value.roundToInt()
        // Oldest first, so that each newer card is drawn over it. Only the ones that can be seen.
        for (i in minOf(front + 3, tasks.lastIndex) downTo maxOf(front - 2, 0)) {
            val task = tasks[i]
            key(task.id) {
                val index = remember { Animatable(i.toFloat()) }
                LaunchedEffect(i) { index.animateTo(i.toFloat(), Motion.switcherQuit.spec()) }
                val slot = { position.value - index.value }
                Card(model, task, width, height, slot, Modifier.graphicsLayer {
                    val s = slot()
                    translationX = widthPx * if (s > 0f) SwitcherLayout.STEP * s else SwitcherLayout.FAN * (3f.pow(s) - 1f)
                    val k = 1f - SwitcherLayout.OLDER_SHRINK * (-s).coerceIn(0f, 2f)
                    scaleX = k; scaleY = k
                })
            }
        }
    }
}

/** A tap beside the cards leaves the switcher; nothing below gets the touch. */
@Composable
private fun Modifier.tapAway(onTap: () -> Unit): Modifier =
    clickable(remember { MutableInteractionSource() }, indication = null, onClick = onTap)

@Composable
private fun Card(model: HomeModel, task: AppSwitcher.Task, width: Dp, height: Dp, slot: () -> Float, modifier: Modifier) {
    val context = LocalContext.current
    val pkg = task.component.packageName
    val app = model.apps.values.firstOrNull { it.component.packageName == pkg && it.user == task.user }
    val state = AppLocks.of(context, pkg, task.user)
    if (state == AppLocks.State.Hidden) return
    val label = app?.label ?: remember(pkg) {
        runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }
    val locked = state == AppLocks.State.Locked
    val lift = remember(task.id) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val quitAt = with(LocalDensity.current) { height.toPx() } * SwitcherLayout.QUIT_AT
    val gone = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    Column(modifier.width(width).graphicsLayer { translationY = lift.value }
        .draggable(rememberDraggableState { d ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) { lift.snapTo((lift.value + d).coerceAtMost(0f)) }
        }, Orientation.Vertical, onDragStopped = { velocity ->
            if (lift.value < -quitAt || velocity < -SwitcherLayout.QUIT_FLING.dp.value * context.resources.displayMetrics.density) {
                // The card leaves the list once it is off the screen, not when the spring has come to rest: that
                // left a gap for most of a second. A touch on the flying card must not keep it either.
                var quit = false
                fun quitOnce() { if (!quit) { quit = true; AppSwitcher.quit(task) } }
                try {
                    lift.animateTo(-gone * 1.5f, Motion.switcherQuit.spec(), velocity) { if (value <= -gone) quitOnce() }
                } finally {
                    quitOnce()
                }
            } else lift.animateTo(0f, Motion.switcherQuit.spec(), velocity)
        })) {
        Row(Modifier.height(SwitcherLayout.HEADER.dp).padding(start = SwitcherLayout.HEADER_INSET.dp), verticalAlignment = Alignment.CenterVertically) {
            app?.let { Image(it.icon, null, Modifier.size(SwitcherLayout.ICON.dp)); Spacer(Modifier.width(8.dp)) }
            // An older card's name would run under the newer one's: only its icon stays.
            BasicText(label, Modifier.graphicsLayer { alpha = (1f + slot()).coerceIn(0f, 1f) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = SwitcherLayout.NAME_SIZE.sp, color = Color.White))
        }
        Box(Modifier.width(width).height(height).clip(RoundedCornerShape(SwitcherLayout.CORNER.dp)).background(Color(0xFF1C1C1E))
            .tapAway {
                if (locked) { AppSwitcher.close(); AppLocks.unlock(context, label) { AppSwitcher.resume(context, task) } }
                else AppSwitcher.resume(context, task)
            }, contentAlignment = Alignment.Center) {
            val picture = AppSwitcher.pictures[task.id].takeIf { !locked }
            if (picture != null) Image(picture, label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            else app?.let { Image(it.icon, label, Modifier.size(SwitcherLayout.BIG_ICON.dp)) }
        }
    }
}

/** Nothing tells us which apps were opened: say what the accessibility service would be for. */
@Composable
private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.NoAccess() {
    val context = LocalContext.current
    Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Message(stringResource(R.string.switcher_no_access), Modifier)
        Spacer(Modifier.height(20.dp))
        Choice(stringResource(R.string.switcher_allow)) {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            AppSwitcher.close()
        }
    }
}

@Composable
private fun Message(text: String, modifier: Modifier) = BasicText(text, modifier,
    style = TextStyle(fontFamily = Inter, fontSize = 15.sp, color = Color.White, textAlign = TextAlign.Center))

@Composable
private fun Choice(label: String, onTap: () -> Unit) = Box(Modifier.clip(RoundedCornerShape(22.dp))
    .background(Color.White.copy(alpha = 0.18f)).tapAway(onTap).padding(horizontal = 24.dp, vertical = 12.dp)) {
    BasicText(label, style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Color.White))
}

/** The gesture or action. */
fun openAppSwitcher(context: android.content.Context) = AppSwitcher.show(context)
