package io.github.janhurn9400.liquidy.data

import android.os.SystemClock
import android.view.ViewTreeObserver
import android.view.Window

/**
 * Whether the launcher is drawing frame after frame right now (a swipe, a menu opening, a list scrolling). The space
 * wallpapers draw in this process, on the same render thread and GPU, so each of their frames can make one of the
 * launcher's late; they hold still for that moment (their drift is too slow to see it).
 */
object LauncherBusy {
    private const val CLOSE_MS = 30L // closer than the wallpaper's own pace (and the glass redraw that follows it)
    private const val RUN = 3        // this many close frames in a row: not a coincidence of two updates
    private const val LASTS_MS = 100L
    private const val HOLD_AT_MOST_MS = 1000L // something that never stops animating must not freeze the sky

    private var last = 0L
    private var close = 0
    @Volatile private var until = 0L

    fun watch(window: Window) {
        window.decorView.viewTreeObserver.addOnDrawListener(ViewTreeObserver.OnDrawListener { frame(SystemClock.uptimeMillis()) })
    }

    /** The launcher draws a frame. Main thread. */
    internal fun frame(now: Long) {
        close = if (now - last < CLOSE_MS) close + 1 else 0
        last = now
        if (close >= RUN) until = now + LASTS_MS
    }

    /** Whether a wallpaper frame should wait, [drawn] being when the last one was made. */
    fun holds(now: Long, drawn: Long): Boolean = now < until && now - drawn < HOLD_AT_MOST_MS
}
