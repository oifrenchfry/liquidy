package io.github.janhurn9400.liquidy

import io.github.janhurn9400.liquidy.data.NewsRepository.sameSite
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsPictureTest {
    @Test fun picturesOnlyFromTheFeedsSite() {
        assertTrue(sameSite("https://globalvoices.org/a.webp", "https://de.globalvoices.org/feed/"))
        assertTrue(sameSite("https://pt.globalvoices.org/a.webp", "https://globalvoices.org/feed/"))
        assertTrue(sameSite("https://img.example.com/a.jpg", "https://www.example.com/rss"))
        assertFalse(sameSite("https://i0.wp.com/example.com/a.jpg", "https://example.com/rss"))
        assertFalse(sameSite("https://notexample.com/a.jpg", "https://example.com/rss"))
        assertFalse(sameSite("http://example.com/a.jpg", "https://example.com/rss"))
        assertFalse(sameSite("", "https://example.com/rss"))
    }
}
