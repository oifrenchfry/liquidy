package io.github.janhurn9400.liquidy

import io.github.janhurn9400.liquidy.data.LauncherBusy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherBusyTest {
    @Test
    fun holdsOnlyWhileFramesFollowEachOtherAndNeverForLong() {
        // the wallpaper's own pace: not busy
        for (t in 0L..1000L step 50) LauncherBusy.frame(10_000 + t)
        assertFalse(LauncherBusy.holds(11_000, drawn = 11_000))
        // an animation at 120 Hz
        for (t in 0L..80L step 8) LauncherBusy.frame(20_000 + t)
        assertTrue(LauncherBusy.holds(20_090, drawn = 20_000))
        assertFalse(LauncherBusy.holds(20_090, drawn = 19_000)) // held long enough
        assertFalse(LauncherBusy.holds(20_300, drawn = 20_200)) // the animation is over
    }
}
