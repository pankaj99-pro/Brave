package com.fullscreen.tube.browser

import com.fullscreen.tube.pipAspectRatio
import com.fullscreen.tube.shouldAutoEnterPip
import com.fullscreen.tube.ui.components.formatOmniboxDisplayUrl
import com.fullscreen.tube.ui.components.initialOmniboxEditText
import com.fullscreen.tube.ui.resolveAddress
import com.fullscreen.tube.ui.theme.BraveDarkPalette
import com.fullscreen.tube.ui.theme.BraveLightPalette
import com.fullscreen.tube.ui.theme.BravePrivatePalette
import com.fullscreen.tube.ui.theme.selectBravePalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryBookmarkStorage : BookmarkStorage {
    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()

    override fun getString(key: String): String? = strings[key]

    override fun putString(key: String, value: String) {
        strings[key] = value
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        booleans[key] ?: defaultValue

    override fun putBoolean(key: String, value: Boolean) {
        booleans[key] = value
    }
}

class BrowserSessionUnitTest {

    @Test
    fun `tabSessionStore evicts least recently used tabs when exceeding capacity`() {
        val store = TabSessionStore<String>(maxLiveSessions = 4)
        val evicted = mutableListOf<String>()

        (1..6).forEach { i ->
            val tabId = "tab-$i"
            store.put(tabId, "wv-$i", activeTabId = tabId) { evictedId, _ ->
                evicted.add(evictedId)
            }
        }

        assertEquals(4, store.liveCount)
        assertEquals(listOf("tab-1", "tab-2"), evicted)
        assertFalse(store.contains("tab-1"))
        assertFalse(store.contains("tab-2"))
        assertTrue(store.contains("tab-3"))
        assertTrue(store.contains("tab-6"))
    }

    @Test
    fun `bookmarkRepository persists across instances, deduplicates URLs, and tracks pinned top sites`() {
        val storage = InMemoryBookmarkStorage()
        val repo1 = BookmarkRepository(storage, nowMs = { 1_000L })

        // Default top sites seeded on first launch (including YouTube Music)
        assertEquals(5, repo1.pinnedTopSites.size)
        assertTrue(repo1.isBookmarked("https://m.youtube.com/"))
        assertTrue(repo1.isBookmarked("https://music.youtube.com/"))

        // Add bookmark & toggle duplicate URL (trailing slash normalized)
        val added = repo1.toggleBookmark("https://example.org/article", "Example Article")
        assertTrue(added)
        assertTrue(repo1.isBookmarked("https://example.org/article/"))

        // Remove a seeded default site and verify it stays deleted on re-instantiation
        repo1.removeBookmark("seed-gh")

        val repo2 = BookmarkRepository(storage, nowMs = { 2_000L })
        assertTrue(repo2.isBookmarked("https://example.org/article"))
        assertFalse(repo2.isBookmarked("https://github.com/"))
        assertEquals(4, repo2.pinnedTopSites.size)

        // Toggle off existing bookmark
        val stillBookmarked = repo2.toggleBookmark("https://example.org/article", "Example Article")
        assertFalse(stillBookmarked)
        assertFalse(repo2.isBookmarked("https://example.org/article"))

        // Pin & unpin custom bookmark to Top Sites
        val custom = repo2.addOrUpdateBookmark("Reddit", "https://www.reddit.com/", isPinnedTopSite = false)
        assertFalse(custom.isPinnedTopSite)
        repo2.togglePinTopSite(custom.id)
        assertTrue(repo2.pinnedTopSites.any { it.url == "https://www.reddit.com/" })
    }

    @Test
    fun `selectBravePalette switches between Normal Dark, Normal Light, and Private Purple`() {
        assertEquals(BraveDarkPalette, selectBravePalette(darkTheme = true, isPrivate = false))
        assertEquals(BraveLightPalette, selectBravePalette(darkTheme = false, isPrivate = false))
        val priv = selectBravePalette(darkTheme = true, isPrivate = true)
        assertEquals(BravePrivatePalette, priv)
        assertEquals(BravePrivatePalette, selectBravePalette(darkTheme = false, isPrivate = true))
        assertEquals(0xFF13101CL, priv.surfaceBackground.value.toLong() shr 32 and 0xFFFFFFFFL)
        assertEquals(0xFF8C4BFFL, priv.accentPrimary.value.toLong() shr 32 and 0xFFFFFFFFL)
    }

    @Test
    fun `omnibox normalizes URLs, search queries, and about blank edit text`() {
        assertEquals("https://youtube.com", resolveAddress("youtube.com"))
        assertEquals("https://duckduckgo.com/?q=lofi+beats", resolveAddress("lofi beats"))
        assertEquals("", initialOmniboxEditText("about:blank", isHomePage = true))
        assertEquals("", initialOmniboxEditText("", isHomePage = true))
        assertEquals(
            "https://m.youtube.com/watch?v=123",
            initialOmniboxEditText("https://m.youtube.com/watch?v=123", isHomePage = false)
        )
    }

    @Test
    fun `tabManager persists normal tabs across restarts and excludes private tabs`() {
        val storage = InMemoryBookmarkStorage()
        val tm1 = TabManager(storage = storage, nowMs = { 100L })
        val firstId = tm1.activeTab.id
        tm1.updateTabState(firstId, url = "https://m.youtube.com/watch?v=abc", title = "Video 1")
        tm1.openNewTab(isPrivate = false, initialUrl = "https://music.youtube.com/")
        tm1.openNewTab(isPrivate = true, initialUrl = "https://secret.example.com/")

        val tm2 = TabManager(storage = storage, nowMs = { 200L })
        assertEquals(2, tm2.tabs.value.size)
        assertTrue(tm2.tabs.value.none { it.isPrivate })
        assertTrue(tm2.tabs.value.any { it.url == "https://m.youtube.com/watch?v=abc" })
        assertTrue(tm2.tabs.value.any { it.url == "https://music.youtube.com/" })
    }

    @Test
    fun `shouldLoadUrlInWebView prevents duplicate SPA reload when URL matches`() {
        assertFalse(shouldLoadUrlInWebView("https://m.youtube.com/watch?v=1", "https://m.youtube.com/watch?v=1"))
        assertFalse(shouldLoadUrlInWebView("about:blank", ""))
        assertTrue(shouldLoadUrlInWebView("https://m.youtube.com/watch?v=2", "https://m.youtube.com/watch?v=1"))
    }

    @Test
    fun `omnibox displays full URL and PiP eligibility checks media state`() {
        assertEquals(
            "m.youtube.com/watch?v=Oq123",
            formatOmniboxDisplayUrl("https://m.youtube.com/watch?v=Oq123", isHomePage = false)
        )
        assertEquals(
            "Search Brave or type URL",
            formatOmniboxDisplayUrl("", isHomePage = true)
        )
        assertTrue(shouldAutoEnterPip(supportsPip = true, backgroundPlayEnabled = true, isMediaPlaying = true))
        assertFalse(shouldAutoEnterPip(supportsPip = true, backgroundPlayEnabled = true, isMediaPlaying = false))
        assertEquals(16 to 9, pipAspectRatio())
    }

    @Test
    fun `historyRepository persists and searches visited URLs`() {
        val storage = InMemoryBookmarkStorage()
        val h1 = HistoryRepository(storage, nowMs = { 500L })
        h1.recordVisit("https://m.youtube.com/watch?v=1", "Test Song")
        h1.recordVisit("https://music.youtube.com/", "YouTube Music")

        val h2 = HistoryRepository(storage, nowMs = { 600L })
        assertEquals(2, h2.history.value.size)
        assertEquals(1, h2.search("Song").size)
        h2.clearHistory()
        assertTrue(h2.history.value.isEmpty())
    }

    @Test
    fun `backgroundPlayDocumentScript injects universally across all http and https sites`() {
        val disabled = buildBackgroundPlayDocumentScript("https://soundcloud.com/track", false)
        assertEquals("", disabled)

        val blank = buildBackgroundPlayDocumentScript("about:blank", true)
        assertEquals("", blank)

        listOf(
            "https://music.youtube.com/watch?v=1",
            "https://soundcloud.com/artist/track",
            "https://example.com/podcast"
        ).forEach { url ->
            val enabled = buildBackgroundPlayDocumentScript(url, true)
            assertTrue("Expected script for $url", enabled.contains("Document.prototype, 'hidden'"))
            assertTrue(enabled.contains("Document.prototype, 'visibilityState'"))
            assertTrue(enabled.contains("'visible'"))
            assertTrue(enabled.contains("visibilitychange"))
            assertTrue(enabled.contains("pagehide"))
            assertTrue(enabled.contains("notifyMediaState"))
        }
    }

    @Test
    fun `resolveEffectiveWindowVisibility keeps VISIBLE only while background playback is active`() {
        assertEquals(
            android.view.View.VISIBLE,
            resolveEffectiveWindowVisibility(android.view.View.GONE, isBackgroundPlaybackActive = true)
        )
        assertEquals(
            android.view.View.VISIBLE,
            resolveEffectiveWindowVisibility(android.view.View.INVISIBLE, isBackgroundPlaybackActive = true)
        )
        assertEquals(
            android.view.View.GONE,
            resolveEffectiveWindowVisibility(android.view.View.GONE, isBackgroundPlaybackActive = false)
        )
    }

    @Test
    fun `videoSizeCss handles theater preset and omits CSS on default preset`() {
        val defaultCss = buildVideoSizeCss(VideoSizeConfig())
        assertEquals("", defaultCss)
        val defaultJs = buildVideoSizeInjectorJs(VideoSizeConfig())
        assertTrue(defaultJs.contains("removeChild(s)"))
        assertTrue(defaultJs.contains("removeProperty('--braveo-video-scale')"))

        val theater = buildVideoSizeCss(VideoSizeConfig(preset = VideoPreset.THEATER, scale = 3.5f))
        assertTrue(theater.contains("--braveo-theater-height: 65vh;"))
        assertTrue(theater.contains("--braveo-video-scale: 2.00;"))

        val belowMin = buildVideoSizeCss(VideoSizeConfig(preset = VideoPreset.DEFAULT, scale = 0.10f))
        assertTrue(belowMin.contains("--braveo-video-scale: 0.50;"))
    }

    @Test
    fun `pullToRefresh damping and threshold only trigger on deliberate downward drag`() {
        assertEquals(0f, computeDampedPullOffset(-40f, 300f), 0.01f)
        assertEquals(90f, computeDampedPullOffset(200f, 300f), 0.01f)
        assertEquals(300f, computeDampedPullOffset(1200f, 300f), 0.01f)

        assertFalse(shouldTriggerPullRefresh(90f, 200f))
        assertTrue(shouldTriggerPullRefresh(200f, 200f))
        assertTrue(shouldTriggerPullRefresh(240f, 200f))
    }

    @Test
    fun `tabManager cleans up cached thumbnail file when tab is closed`() {
        val tempDir = java.nio.file.Files.createTempDirectory("braveo-thumbs-test").toFile()
        try {
            val storage = InMemoryBookmarkStorage()
            val manager = TabManager(storage = storage, cacheDir = tempDir)
            val tab = manager.openNewTab(isPrivate = false, initialUrl = "https://m.youtube.com/")
            val thumbFile = java.io.File(tempDir, "${tab.id}.jpg")
            thumbFile.writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(thumbFile.isFile)

            manager.closeTab(tab.id)
            Thread.sleep(150L)
            assertFalse(thumbFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `darkModeDocumentScript injects color-scheme meta when enabled and omits when disabled`() {
        val enabledJs = buildDarkModeDocumentScript(darkModeEnabled = true)
        assertTrue(enabledJs.contains("color-scheme"))
        assertTrue(enabledJs.contains("dark light"))
        assertTrue(enabledJs.contains("colorScheme='dark'"))

        assertEquals("", buildDarkModeDocumentScript(darkModeEnabled = false))

        // YouTube PREF cookie merges f6=400 cleanly
        assertEquals("PREF=f6=400", mergeYouTubePrefCookie(null, darkEnabled = true))
        assertEquals("PREF=tz=UTC&f6=400", mergeYouTubePrefCookie("VISITOR=1; PREF=tz=UTC", darkEnabled = true))
        assertEquals(null, mergeYouTubePrefCookie("PREF=tz=UTC&f6=400", darkEnabled = true))
        assertEquals(null, mergeYouTubePrefCookie("PREF=tz=UTC", darkEnabled = false))
    }

    @Test
    fun `clampPipAspectRatio stays within Android PiP bounds for Shorts and ultra-wide videos`() {
        val (sW, sH) = com.fullscreen.tube.clampPipAspectRatio(1080, 1920)
        val shortsRatio = sW.toFloat() / sH.toFloat()
        assertTrue(shortsRatio in 0.42f..2.39f)

        val (narrowW, narrowH) = com.fullscreen.tube.clampPipAspectRatio(100, 1000)
        assertTrue(narrowW.toFloat() / narrowH.toFloat() in 0.42f..2.39f)

        val (wideW, wideH) = com.fullscreen.tube.clampPipAspectRatio(3200, 900)
        assertTrue(wideW.toFloat() / wideH.toFloat() in 0.42f..2.39f)

        assertEquals(16 to 9, com.fullscreen.tube.clampPipAspectRatio(0, 0))
    }

    @Test
    fun `fullscreen video-only zoom targets video elements across all sites and clears cleanly`() {
        val zoomJs = buildFullscreenVideoOnlyCssJs(1.45f, "cover")
        assertTrue(zoomJs.contains("--braveo-fs-scale"))
        assertTrue(zoomJs.contains("1.450"))
        assertTrue(zoomJs.contains("cover"))
        assertTrue(zoomJs.contains(":fullscreen video"))
        assertTrue(zoomJs.contains("video:fullscreen"))
        assertTrue(zoomJs.contains("ytmusic-player video"))
        assertFalse(zoomJs.contains(".ytp-chrome-bottom"))

        val defaultJs = buildFullscreenVideoOnlyCssJs(1.0f, "contain")
        assertTrue(defaultJs.contains("removeProperty('--braveo-fs-scale')"))
        assertTrue(defaultJs.contains("removeChild(s)"))
    }
}
