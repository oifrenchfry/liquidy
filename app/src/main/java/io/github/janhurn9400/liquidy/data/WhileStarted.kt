package io.github.janhurn9400.liquidy.data

import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope

/**
 * A [LaunchedEffect] for polling: it runs only while its window is at least started. The home screen stays composed
 * behind other apps and with the screen off, so a plain `while (true)` there would keep querying and waking the phone
 * all day. It is cancelled on stop and runs again from the top on return, so what is shown is fresh at once.
 */
@Composable
fun LaunchedWhileStarted(vararg keys: Any?, block: suspend CoroutineScope.() -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(block)
    LaunchedEffect(owner, *keys) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { current() } }
}

/**
 * The pause between two rounds of a widget's polling loop. Home pages, Today View and the App Library stay composed
 * while off screen, so after [kotlinx.coroutines.delay] this also waits until the widget's page shows again: a hidden
 * widget does no work, and one that is overdue catches up the moment its page comes in.
 */
@Composable
fun rememberPageDelay(): suspend (Long) -> Unit {
    val shown = io.github.janhurn9400.liquidy.glass.LocalPageShown.current
    return remember(shown) {
        { ms: Long ->
            kotlinx.coroutines.delay(ms)
            if (!shown()) snapshotFlow { shown() }.first { it }
        }
    }
}
