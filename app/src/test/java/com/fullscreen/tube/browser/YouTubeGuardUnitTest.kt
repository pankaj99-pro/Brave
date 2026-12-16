package com.fullscreen.tube.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeGuardUnitTest {

    @Test
    fun `prunePlayerJson strips all ad keys while preserving videoDetails streamingData captions and playabilityStatus`() {
        val raw = """
            {
              "videoDetails": {"videoId": "abc123", "title": "Test Song"},
              "streamingData": {"formats": [{"itag": 140}]},
              "captions": {"playerCaptionsTracklistRenderer": {"captionTracks": []}},
              "playabilityStatus": {"status": "OK"},
              "adPlacements": [{"adPlacementRenderer": {}}],
              "playerAds": [{"ad": 1}],
              "adSlots": [{"slot": 1}],
              "adBreakParams": "break_param",
              "adBreakHeartbeatParams": "hb_param",
              "masthead": {"banner": true},
              "promotedSparklesWebRenderer": {"ad": true},
              "adSlotRenderer": {"id": "slot_0"},
              "auxiliaryUi": {
                "messageRenderers": {
                  "enforcementMessageViewModel": {"text": "Ad blockers violate ToS"}
                }
              }
            }
        """.trimIndent()

        val result = YouTubeHeuristicGuard.prunePlayerJson(raw)
        assertTrue(result.strippedKeys.containsAll(
            listOf(
                "adPlacements",
                "playerAds",
                "adSlots",
                "adBreakParams",
                "adBreakHeartbeatParams",
                "masthead",
                "promotedSparklesWebRenderer",
                "adSlotRenderer",
                "enforcementMessageViewModel"
            )
        ))

        val obj = JSONObject(result.json)
        assertEquals(0, obj.getJSONArray("adPlacements").length())
        assertEquals(0, obj.getJSONArray("playerAds").length())
        assertEquals(0, obj.getJSONArray("adSlots").length())
        assertFalse(obj.has("adBreakParams"))
        assertFalse(obj.has("adBreakHeartbeatParams"))
        assertFalse(obj.has("masthead"))
        assertFalse(obj.has("promotedSparklesWebRenderer"))
        assertFalse(obj.has("adSlotRenderer"))
        assertFalse(
            obj.getJSONObject("auxiliaryUi")
                .getJSONObject("messageRenderers")
                .has("enforcementMessageViewModel")
        )

        assertEquals("Test Song", obj.getJSONObject("videoDetails").getString("title"))
        assertEquals(140, obj.getJSONObject("streamingData").getJSONArray("formats").getJSONObject(0).getInt("itag"))
        assertTrue(obj.has("captions"))
        assertEquals("OK", obj.getJSONObject("playabilityStatus").getString("status"))
    }

    @Test
    fun `prunePlayerJson handles malformed empty and array JSON safely`() {
        val emptyResult = YouTubeHeuristicGuard.prunePlayerJson("")
        assertEquals("", emptyResult.json)
        assertTrue(emptyResult.strippedKeys.isEmpty())

        val malformedResult = YouTubeHeuristicGuard.prunePlayerJson("{not valid json")
        assertEquals("{not valid json", malformedResult.json)
        assertTrue(malformedResult.strippedKeys.isEmpty())

        val arrayJson = """[{"adPlacements":[{"x":1}],"videoDetails":{"videoId":"v1"}}]"""
        val arrayResult = YouTubeHeuristicGuard.prunePlayerJson(arrayJson)
        assertTrue(arrayResult.strippedKeys.contains("adPlacements"))
        assertTrue(arrayResult.json.contains("v1"))
    }

    @Test
    fun `buildHeuristicScript uses non-destructive property traps and passive modal dismissal without video seeking`() {
        val js = YouTubeHeuristicGuard.buildHeuristicScript()
        assertTrue(js.contains("installGlobalTrap('ytInitialPlayerResponse')"))
        assertTrue(js.contains("installGlobalTrap('ytInitialData')"))
        assertTrue(js.contains("Response.prototype.json"))
        assertTrue(js.contains("hasTargetAdKey(text)"))
        assertTrue(js.contains("maxVisitedNodes: 250"))
        assertTrue(js.contains("subtree: false"))
        assertFalse(js.contains("reason.indexOf('json_prune:') !== 0"))
        assertFalse(js.contains("node.querySelector"))
        assertTrue(js.contains("ytmusic-mealbar-promo-renderer"))
        assertTrue(js.contains("ytd-enforcement-message-view-model"))
        assertFalse(js.contains("Response.prototype.text"))
        assertFalse(js.contains("XMLHttpRequest"))
        assertFalse(js.contains("video.currentTime"))
        assertFalse(js.contains("playbackRate"))
        assertFalse(js.contains("video.muted"))
        assertFalse(js.contains("requestAnimationFrame"))
        assertFalse(js.contains("timeupdate"))
    }

    @Test
    fun `isYouTubeUrl matches youtube and youtu be domains accurately`() {
        assertTrue(YouTubeHeuristicGuard.isYouTubeUrl("https://www.youtube.com/watch?v=1"))
        assertTrue(YouTubeHeuristicGuard.isYouTubeUrl("https://m.youtube.com/"))
        assertTrue(YouTubeHeuristicGuard.isYouTubeUrl("https://music.youtube.com/"))
        assertTrue(YouTubeHeuristicGuard.isYouTubeUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertFalse(YouTubeHeuristicGuard.isYouTubeUrl("https://notyoutube.com/"))
        assertFalse(YouTubeHeuristicGuard.isYouTubeUrl("https://example.com/"))
    }

    @Test
    fun `extractYouTubeThumbnailUrl resolves watch and youtu be links to hqdefault`() {
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
            YouTubeHeuristicGuard.extractYouTubeThumbnailUrl("https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=12s")
        )
        assertEquals(
            "https://i.ytimg.com/vi/abc123XYZ/hqdefault.jpg",
            YouTubeHeuristicGuard.extractYouTubeThumbnailUrl("https://youtu.be/abc123XYZ")
        )
        assertEquals(
            null,
            YouTubeHeuristicGuard.extractYouTubeThumbnailUrl("https://example.com/video")
        )
    }

    @Test
    fun `pip isolation script is decoupled from background play and cleans up styles and attributes`() {
        val bgScript = YouTubeHeuristicGuard.buildBackgroundPlayScript()
        assertFalse(bgScript.contains(PipVideoController.STYLE_ELEMENT_ID))
        assertFalse(bgScript.contains("window.__braveoSetPipMode"))
        assertTrue(bgScript.contains("extractMediaMetadata"))
        assertTrue(bgScript.contains("hqdefault.jpg"))
        assertTrue(bgScript.contains("freeze: 1"))

        val pipOnJs = PipVideoController.buildPipToggleJs(true)
        assertTrue(pipOnJs.contains("__braveo-pip-style"))
        assertTrue(pipOnJs.contains("width: 100% !important; height: 100% !important"))
        assertTrue(pipOnJs.contains("syncPipInlineOverrides"))
        assertTrue(pipOnJs.contains("shadowRoot"))
        assertTrue(pipOnJs.contains("contentDocument"))
        assertTrue(pipOnJs.contains("data-braveo-prev-style"))
        assertTrue(pipOnJs.contains("object-position: center center"))
        assertTrue(pipOnJs.contains("__braveoPipApplied"))
        assertTrue(pipOnJs.contains("ytmusic-player video"))
        assertFalse(pipOnJs.contains("querySelectorAll('*')"))
        assertTrue(pipOnJs.contains("MutationObserver"))
        assertTrue(pipOnJs.contains("HTMLMediaElement.prototype.pause"))
        assertTrue(pipOnJs.contains("clearPipFlagOnTouch"))
        assertTrue(pipOnJs.contains("window.__braveoSetPipMode(true)"))

        val pipOffJs = PipVideoController.buildPipToggleJs(false)
        assertTrue(pipOffJs.contains("__braveoCleanupPipDom"))
        assertTrue(pipOffJs.contains("restoreSavedInlineStyles"))
        assertTrue(pipOffJs.contains("notifyMediaState"))
        assertTrue(pipOffJs.contains("window.__braveoSetPipMode(false)"))

        val autoResumeJs = PipVideoController.buildPipAutoResumeCheckJs()
        assertTrue(autoResumeJs.contains("window.__braveoInPip"))
        assertTrue(autoResumeJs.contains("window.__braveoAllowPause"))
        assertTrue(autoResumeJs.contains(".play()"))
    }
}
