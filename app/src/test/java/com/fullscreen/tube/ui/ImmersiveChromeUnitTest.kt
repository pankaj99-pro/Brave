package com.fullscreen.tube.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmersiveChromeUnitTest {

    @Test
    fun `isYouTubeOrMusicHost matches youtube and music subdomains only`() {
        assertTrue(isYouTubeOrMusicHost("https://m.youtube.com/watch?v=123"))
        assertTrue(isYouTubeOrMusicHost("https://www.youtube.com/"))
        assertTrue(isYouTubeOrMusicHost("https://music.youtube.com/"))
        assertTrue(isYouTubeOrMusicHost("https://youtu.be/123"))

        assertFalse(isYouTubeOrMusicHost("https://duckduckgo.com/?q=youtube"))
        assertFalse(isYouTubeOrMusicHost("https://notyoutube.com/"))
        assertFalse(isYouTubeOrMusicHost("about:blank"))
        assertFalse(isYouTubeOrMusicHost(""))
    }

    @Test
    fun `shouldHideChromeForYouTubeImmersive respects expand and disable states`() {
        assertTrue(
            shouldHideChromeForYouTubeImmersive(
                url = "https://music.youtube.com/",
                isNewTab = false,
                immersiveEnabled = true,
                chromeExpanded = false,
                hideChromeForMediaOrPip = false
            )
        )
        assertFalse(
            shouldHideChromeForYouTubeImmersive(
                url = "https://music.youtube.com/",
                isNewTab = false,
                immersiveEnabled = true,
                chromeExpanded = true,
                hideChromeForMediaOrPip = false
            )
        )
        assertFalse(
            shouldHideChromeForYouTubeImmersive(
                url = "https://music.youtube.com/",
                isNewTab = false,
                immersiveEnabled = false,
                chromeExpanded = false,
                hideChromeForMediaOrPip = false
            )
        )
        assertFalse(
            shouldHideChromeForYouTubeImmersive(
                url = "https://example.com/video.mp4",
                isNewTab = false,
                immersiveEnabled = true,
                chromeExpanded = false,
                hideChromeForMediaOrPip = false
            )
        )
    }
}
