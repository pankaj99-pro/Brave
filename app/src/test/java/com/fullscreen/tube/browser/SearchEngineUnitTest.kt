package com.fullscreen.tube.browser

import com.fullscreen.tube.ui.resolveAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineUnitTest {

    @Test
    fun `search engine fromKey falls back to DuckDuckGo`() {
        assertEquals(SearchEngine.BRAVE, SearchEngine.fromKey("brave"))
        assertEquals(SearchEngine.GOOGLE, SearchEngine.fromKey("GOOGLE"))
        assertEquals(SearchEngine.DUCKDUCKGO, SearchEngine.fromKey(null))
        assertEquals(SearchEngine.DUCKDUCKGO, SearchEngine.fromKey("unknown"))
    }

    @Test
    fun `resolveAddress uses selected search engine for queries`() {
        assertTrue(SearchEngine.entries.size >= 5)
        assertEquals(
            "https://search.brave.com/search?q=kotlin+coroutines",
            resolveAddress("kotlin coroutines", SearchEngine.BRAVE)
        )
        assertEquals(
            "https://www.google.com/search?q=braveo",
            resolveAddress("braveo", SearchEngine.GOOGLE)
        )
        assertEquals(
            "https://example.com",
            resolveAddress("example.com", SearchEngine.BRAVE)
        )
    }
}
