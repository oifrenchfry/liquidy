package io.github.janhurn9400.liquidy

import io.github.janhurn9400.liquidy.glass.WallpaperStore.systemWrite
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperSyncTest {
    @Test fun writesOnlyWhatTheUserChose() {
        // first write, a new choice here, a new window size
        assertTrue(systemWrite("a", "1x2", null, null, -1, 5, false))
        assertTrue(systemWrite("b", "1x2", "a", "1x2", 5, 5, false))
        assertTrue(systemWrite("a", "2x2", "a", "1x2", 5, 5, false))
        // app start with nothing changed
        assertFalse(systemWrite("a", "1x2", "a", "1x2", 5, 5, false))
        // another wallpaper was set since (Android settings, a live wallpaper): leave it, also after the update
        assertFalse(systemWrite("a", "1x2", "a", "1x2", 5, 9, false))
        assertFalse(systemWrite("a", "2x2", "a", "1x2", 5, 9, false))
        assertFalse(systemWrite("a", "1x2", null, null, 5, 9, false))
        // chosen again in the editor
        assertTrue(systemWrite("a", "1x2", "a", "1x2", 5, 9, true))
    }
}
