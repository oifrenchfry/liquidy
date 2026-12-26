package io.github.janhurn9400.liquidy.data

import android.os.SystemClock
import android.view.ViewTreeObserver
import android.view.Window

/**
 * Whether the launcher is drawing frame after frame right now (a swipe, a menu opening, a list scrolling). Copying a
 * moving wallpaper for the glass reads it back and uploads it on the launcher's render thread, which can make one of
 * those frames late; the copy waits for that moment (the glass shows the planets where they were a second ago at most).
 */
object LauncherBusy {
    private const val CLOSE_MS = 30L // closer than the pace of the copies (and the glass redraw that follows each)
    private const val RUN = 3        // this many close frames in a row: not a coincidence of two updates
    private const val LASTS_MS = 100L
    private const val HOLD_AT_MOST_MS = 1000L // something that never stops animating must not freeze the glass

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

    /** Whether the next copy should wait, [drawn] being when the last one was made. */
    fun holds(now: Long, drawn: Long): Boolean = now < until && now - drawn < HOLD_AT_MOST_MS
}
