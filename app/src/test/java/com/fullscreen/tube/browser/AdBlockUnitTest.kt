package com.fullscreen.tube.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class AdBlockUnitTest {

    @Test
    fun `redirect response includes HTTP 200, MIME type, and CORS headers`() {
        val noopJsDataUrl = "data:application/javascript;base64,KGZ1bmN0aW9uKCkge30pKCk7"
        val payload = ResponseFactory.decodeRedirectPayload(noopJsDataUrl)
        assertNotNull(payload)
        payload!!

        assertEquals(200, payload.statusCode)
        assertEquals("application/javascript", payload.mimeType)
        assertEquals("UTF-8", payload.encoding)
        assertEquals("*", payload.headers["Access-Control-Allow-Origin"])
        assertEquals("*", payload.headers["Timing-Allow-Origin"])
        assertEquals("no-store", payload.headers["Cache-Control"])
        assertEquals("(function() {})();", String(payload.bytes, StandardCharsets.UTF_8))
    }

    @Test
    fun `redirect response decodes binary 1x1 gif with null text encoding and CORS headers`() {
        val gifDataUrl = "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"
        val payload = ResponseFactory.decodeRedirectPayload(gifDataUrl)
        assertNotNull(payload)
        payload!!

        assertEquals(200, payload.statusCode)
        assertEquals("image/gif", payload.mimeType)
        assertNull(payload.encoding)
        assertEquals("*", payload.headers["Access-Control-Allow-Origin"])
        assertTrue(payload.bytes.isNotEmpty())
    }

    @Test
    fun `noopmp4 redirect normalizes to noop-1s mp4 and resolves via aliasResolver`() {
        assertEquals("noop-1s.mp4", ResponseFactory.normalizeRedirectTarget("noopmp4"))
        assertEquals("noop-1s.mp4", ResponseFactory.normalizeRedirectTarget("NOOPMP4"))
        assertEquals("noopjs", ResponseFactory.normalizeRedirectTarget("noopjs"))

        val fakeMp4DataUrl = "data:video/mp4;base64,AAAA"
        val payload = ResponseFactory.decodeRedirectPayload("noopmp4") { alias ->
            if (alias == "noop-1s.mp4") fakeMp4DataUrl else null
        }
        assertNotNull(payload)
        assertEquals(200, payload!!.statusCode)
        assertEquals("video/mp4", payload.mimeType)
        assertEquals("*", payload.headers["Access-Control-Allow-Origin"])
    }

    @Test
    fun `ensureResourceAliases adds noopmp4 alias to noop-1s mp4`() {
        val input = """[{"name":"noop-1s.mp4","aliases":["noopmp4-1s"],"mime":"video/mp4","content":"AAAA"}]"""
        val output = ensureResourceAliases(input)
        val array = JSONArray(output)
        val aliases = array.getJSONObject(0).getJSONArray("aliases")
        val aliasList = (0 until aliases.length()).map { aliases.getString(it) }
        assertTrue(aliasList.contains("noopmp4-1s"))
        assertTrue(aliasList.contains("noopmp4"))
    }

    @Test
    fun `sliceAtLineBoundary slices oversized CSS at newline boundary without mid-rule truncation`() {
        val rule1 = ".ad-banner { display: none !important; }"
        val rule2 = "#player-ads { display: none !important; }"
        val rule3 = "ytd-ad-slot-renderer { display: none !important; }"
        val css = "$rule1\n$rule2\n$rule3"

        val limit = "$rule1\n$rule2".length + 10 // Cuts inside rule3
        val sliced = sliceAtLineBoundary(css, limit)

        assertEquals("$rule1\n$rule2", sliced)
        assertTrue(sliced.endsWith("}"))
        assertEquals("", sliceAtLineBoundary("", 100))
        assertEquals("", sliceAtLineBoundary(css, 0))
    }

    @Test
    fun `chooseSource prioritizes referer then tabUrl then origin`() {
        assertEquals(
            "https://m.youtube.com/watch?v=123",
            chooseSource(
                referer = "https://m.youtube.com/watch?v=123",
                tabUrl = "https://m.youtube.com/",
                origin = "https://m.youtube.com"
            )
        )
        assertEquals(
            "https://m.youtube.com/watch?v=abc",
            chooseSource(
                referer = "",
                tabUrl = "https://m.youtube.com/watch?v=abc",
                origin = "https://m.youtube.com"
            )
        )
        assertEquals(
            "https://m.youtube.com/",
            chooseSource(
                referer = "",
                tabUrl = "",
                origin = "https://m.youtube.com"
            )
        )
    }

    @Test
    fun `cross-site detection handles subdomains, multi-part TLDs, and external schemes`() {
        assertEquals("youtube.com", extractRegistrableDomain("https://m.youtube.com/watch?v=1"))
        assertEquals("bbc.co.uk", extractRegistrableDomain("https://www.bbc.co.uk/news"))
        assertFalse(
            isCrossSiteNavigation(
                targetUrl = "https://accounts.youtube.com/signin",
                sourceUrl = "https://m.youtube.com/"
            )
        )
        assertTrue(
            isCrossSiteNavigation(
                targetUrl = "https://doubleclick.net/clk",
                sourceUrl = "https://m.youtube.com/watch?v=1"
            )
        )
        assertTrue(isBlockedExternalRedirect("intent://scan/#Intent;end", hasGesture = false))
        assertTrue(isBlockedExternalRedirect("market://details?id=com.example", hasGesture = false))
        assertFalse(isBlockedExternalRedirect("intent://scan/#Intent;end", hasGesture = true))
        assertFalse(isBlockedExternalRedirect("https://example.com/", hasGesture = false))
        assertTrue(
            isCrossSiteNavigation(
                targetUrl = "https://ads.example.com.in/track",
                sourceUrl = "https://site.co.uk/page"
            )
        )
    }

    @Test
    fun `stripTrackingParams removes tracking params cross-site while preserving YouTube params`() {
        val crossSite = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s&list=PL123&utm_source=x&fbclid=abc&si=track"
        val cleaned = stripTrackingParams(crossSite, "https://search.brave.com/search?q=test")
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s&list=PL123", cleaned)

        // Same-site navigation must not be rewritten
        val sameSite = "https://m.youtube.com/watch?v=dQw4w9WgXcQ&si=keep"
        assertEquals(sameSite, stripTrackingParams(sameSite, "https://m.youtube.com/"))
    }

    @Test
    fun `buildCssUpdateScript updates existing style element when CSS changes`() {
        val js = buildCssUpdateScript(".ytp-ad-module { display: none !important; }")
        assertTrue(js.contains("document.getElementById('braveo-filter-style')"))
        assertTrue(js.contains("s.dataset.hash===h"))
        assertTrue(js.contains("if(s.textContent!==c)s.textContent=c"))
        assertTrue(js.contains(".ytp-ad-module"))
    }

    @Test
    fun `adSlipRateLimiter enforces cooldown and quarantine protects core YouTube domains`() {
        var fakeTime = 1_000_000L
        val limiter = AdSlipRateLimiter(
            cooldownMs = 15 * 60 * 1000L,
            nowMs = { fakeTime }
        )
        assertTrue(limiter.tryAcquire())
        fakeTime += 60_000L // 1 minute later
        assertFalse(limiter.tryAcquire())
        fakeTime += 15 * 60 * 1000L // past 15-minute cooldown
        assertTrue(limiter.tryAcquire())

        // Core playback domains must never be quarantined
        assertNull(
            AdSlipQuarantinePolicy.buildQuarantineRule(
                "https://rr3---sn-abc.googlevideo.com/videoplayback",
                "https://m.youtube.com/watch?v=1"
            )
        )
        assertNull(
            AdSlipQuarantinePolicy.buildQuarantineRule(
                "https://i.ytimg.com/vi/abc/hqdefault.jpg",
                "https://m.youtube.com/watch?v=1"
            )
        )
        assertNull(
            AdSlipQuarantinePolicy.buildQuarantineRule(
                "https://youtubei.googleapis.com/youtubei/v1/player",
                "https://m.youtube.com/watch?v=1"
            )
        )
        // Third-party ad beacon is quarantined
        assertEquals(
            "||ad-beacon.example.net^",
            AdSlipQuarantinePolicy.buildQuarantineRule(
                "https://ad-beacon.example.net/track",
                "https://m.youtube.com/watch?v=1"
            )
        )
    }

    @Test
    fun `prunePlayerJson strips ad keys and enforcement modal while preserving videoDetails and streamingData`() {
        val raw = """
            {
              "videoDetails": {"videoId": "dQw4w9WgXcQ", "title": "Test Video"},
              "streamingData": {"formats": [{"itag": 18}]},
              "adPlacements": [{"adPlacementRenderer": {"kind": "pre"}}],
              "playerAds": [{"playerLegacyDesktopWatchAdsRenderer": {}}],
              "adSlots": [{"adSlotRenderer": {}}],
              "adBreakParams": "secret_ad_param",
              "auxiliaryUi": {
                "messageRenderers": {
                  "enforcementMessageViewModel": {"title": "Ad blockers violate YouTube ToS"}
                }
              }
            }
        """.trimIndent()

        val result = YouTubeHeuristicGuard.prunePlayerJson(raw)
        assertTrue(result.strippedKeys.contains("adPlacements"))
        assertTrue(result.strippedKeys.contains("playerAds"))
        assertTrue(result.strippedKeys.contains("adSlots"))
        assertTrue(result.strippedKeys.contains("adBreakParams"))
        assertTrue(result.strippedKeys.contains("enforcementMessageViewModel"))

        val pruned = JSONObject(result.json)
        assertEquals(0, pruned.getJSONArray("adPlacements").length())
        assertEquals(0, pruned.getJSONArray("playerAds").length())
        assertEquals(0, pruned.getJSONArray("adSlots").length())
        assertFalse(pruned.has("adBreakParams"))
        assertFalse(
            pruned.getJSONObject("auxiliaryUi")
                .getJSONObject("messageRenderers")
                .has("enforcementMessageViewModel")
        )
        assertEquals("dQw4w9WgXcQ", pruned.getJSONObject("videoDetails").getString("videoId"))
        assertEquals(18, pruned.getJSONObject("streamingData").getJSONArray("formats").getJSONObject(0).getInt("itag"))

        // Verify property traps and YTM ad key pruning
        val ytmRaw = """
            {
              "videoDetails": {"videoId": "music1"},
              "masthead": {"banner": true},
              "promotedSparklesWebRenderer": {"ad": 1},
              "adSlotRenderer": {"id": "slot1"}
            }
        """.trimIndent()
        val ytmPruned = YouTubeHeuristicGuard.prunePlayerJson(ytmRaw)
        assertTrue(ytmPruned.strippedKeys.contains("masthead"))
        assertTrue(ytmPruned.strippedKeys.contains("promotedSparklesWebRenderer"))
        assertTrue(ytmPruned.strippedKeys.contains("adSlotRenderer"))
        val ytmObj = JSONObject(ytmPruned.json)
        assertFalse(ytmObj.has("masthead"))
        assertEquals("music1", ytmObj.getJSONObject("videoDetails").getString("videoId"))

        val heuristicJs = YouTubeHeuristicGuard.buildHeuristicScript()
        assertTrue(heuristicJs.contains("installGlobalTrap('ytInitialPlayerResponse')"))
        assertTrue(heuristicJs.contains("installGlobalTrap('ytInitialData')"))
    }

    @Test
    fun `sanitizeWebViewUserAgent removes wv token for YouTube Music compatibility`() {
        val raw = "Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36"
        val clean = sanitizeWebViewUserAgent(raw)
        assertFalse(clean.contains("; wv)"))
        assertTrue(clean.contains("Pixel 8)"))
    }

    @Test
    fun `isFastPathAllowedHost and isProtectedMediaStreamUrl bypass filter overhead for media hosts`() {
        assertTrue(isFastPathAllowedHost("https://rr3---sn.googlevideo.com/videoplayback?itag=140"))
        assertTrue(isFastPathAllowedHost("https://i.ytimg.com/vi/abc/hqdefault.jpg"))
        assertTrue(isFastPathAllowedHost("https://yt3.ggpht.com/ytc/avatar.jpg"))
        assertFalse(isFastPathAllowedHost("https://doubleclick.net/ad.js"))
        assertFalse(isFastPathAllowedHost("https://m.youtube.com/pagead/interaction"))

        assertTrue(isProtectedMediaStreamUrl("https://rr3---sn.googlevideo.com/videoplayback?itag=140&ctier=L"))
        assertTrue(isProtectedMediaStreamUrl("https://googlevideo.com/videoplayback?id=1&oad=1"))
        assertFalse(isProtectedMediaStreamUrl("https://m.youtube.com/pagead/interaction"))
        assertFalse(isProtectedMediaStreamUrl("https://doubleclick.net/ad.js"))

        val baseline = java.io.File("src/main/assets/adblock/baseline-filters.txt")
            .takeIf { it.isFile }
            ?.readText()
            ?: java.io.File("app/src/main/assets/adblock/baseline-filters.txt").readText()
        assertFalse(baseline.contains("googlevideo.com/videoplayback"))
    }

    @Test
    fun `buildVideoSizeCss generates GPU transform and preset rules across scales`() {
        val minCss = buildVideoSizeCss(
            VideoSizeConfig(preset = VideoPreset.COMPACT_MINI, scale = 0.50f)
        )
        assertTrue(minCss.contains("--braveo-video-scale: 0.50;"))
        assertTrue(minCss.contains("--braveo-video-fit: contain;"))
        assertTrue(minCss.contains("--braveo-theater-height: 32vh;"))

        val fillCss = buildVideoSizeCss(
            VideoSizeConfig(
                preset = VideoPreset.CROP_TO_FILL,
                scale = 2.00f,
                aspectRatio = VideoAspectRatio.RATIO_21_9
            )
        )
        assertTrue(fillCss.contains("--braveo-video-scale: 2.00;"))
        assertTrue(fillCss.contains("--braveo-video-fit: cover;"))
        assertTrue(fillCss.contains("--braveo-video-aspect: 21 / 9;"))
        assertTrue(fillCss.contains("width: 100% !important; height: 100% !important;"))
        assertTrue(fillCss.contains("transform: scale(var(--braveo-video-scale)) !important;"))
        assertTrue(minCss.contains("padding-bottom: 0 !important;"))
    }

    @Test
    fun `fullscreen scale and badgeLabel combine Fit Fill and Zoom accurately`() {
        val fillConfig = VideoSizeConfig(preset = VideoPreset.CROP_TO_FILL, scale = 1.35f)
        assertEquals("Fill 135%", fillConfig.badgeLabel)

        val fitScale = computeFullscreenVideoScale(
            displayMode = VideoDisplayMode.FIT,
            zoomLevel = 1.50f,
            videoAspectRatio = 16f / 9f,
            containerWidth = 2400,
            containerHeight = 1080
        )
        assertEquals(1.50f, fitScale, 0.01f)

        val fillScale = computeFullscreenVideoScale(
            displayMode = VideoDisplayMode.FILL,
            zoomLevel = 1.00f,
            videoAspectRatio = 16f / 9f,
            containerWidth = 2400,
            containerHeight = 1080
        )
        // (2400/1080) / (16/9) = 2.222 / 1.777 = 1.25
        assertEquals(1.25f, fillScale, 0.01f)
    }

    @Test
    fun `adBlockStatsTracker increments blocked requests, heuristic catches, and bytes saved`() {
        val tracker = AdBlockStatsTracker(
            estimatedBytesPerBlock = 20_000L,
            estimatedBytesPerHeuristic = 50_000L
        )
        tracker.recordBlockedRequest()
        tracker.recordBlockedRequest()
        tracker.recordHeuristicCatch()
        tracker.recordFilterUpdated(1_700_000_000_000L)

        val stats = tracker.stats.value
        assertEquals(2L, stats.blockedRequestsCount)
        assertEquals(1L, stats.heuristicCatchesCount)
        assertEquals(90_000L, stats.estimatedBytesSaved)
        assertEquals(1_700_000_000_000L, stats.lastUpdatedTimestamp)
    }

    @Test
    fun `applyDesktopUserAgent and resolveDesktopToggleUrl switch cleanly between mobile and desktop`() {
        val mobileUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/126.0.0.0 Mobile Safari/537.36"
        val desktopUa = applyDesktopUserAgent(mobileUa, desktopMode = true)
        assertTrue(desktopUa.contains("X11; Linux x86_64"))
        assertFalse(desktopUa.contains("Mobile"))

        // Turning Desktop OFF with the true mobile default UA restores mobile UA cleanly
        val restoredMobileUa = applyDesktopUserAgent(mobileUa, desktopMode = false)
        assertTrue(restoredMobileUa.contains("Mobile"))
        assertFalse(restoredMobileUa.contains("; wv)"))

        // Switching Desktop ON on m.youtube.com rewrites host to www.youtube.com
        assertEquals(
            "https://www.youtube.com/watch?v=abc123&t=42s",
            resolveDesktopToggleUrl("https://m.youtube.com/watch?v=abc123&t=42s", desktopMode = true)
        )
        // Switching Desktop OFF on www.youtube.com rewrites host back to m.youtube.com
        assertEquals(
            "https://m.youtube.com/watch?v=abc123&t=42s",
            resolveDesktopToggleUrl("https://www.youtube.com/watch?v=abc123&t=42s", desktopMode = false)
        )
        // Non-YouTube URLs remain unchanged
        assertEquals(
            "https://en.wikipedia.org/wiki/Brave_(web_browser)",
            resolveDesktopToggleUrl("https://en.wikipedia.org/wiki/Brave_(web_browser)", desktopMode = true)
        )
    }

    @Test
    fun `default video size preset injects no unnecessary CSS and YouTube Music layout containers are protected`() {
        assertEquals("", buildVideoSizeCss(VideoSizeConfig()))
        val defaultJs = buildVideoSizeInjectorJs(VideoSizeConfig())
        assertTrue(defaultJs.contains("removeChild(s)"))
        assertTrue(defaultJs.contains("music.youtube.com"))

        val mobileResetJs = buildViewportResetJs(desktopMode = false)
        assertTrue(mobileResetJs.contains("scrollLeft=0"))
        assertTrue(mobileResetJs.contains("new Event('resize')"))
        assertFalse(mobileResetJs.contains("ytm-app"))

        val safeguarded = appendEssentialLayoutSafeguard(
            "https://music.youtube.com/explore",
            "ytmusic-mealbar-promo-renderer { display: none !important; }"
        )
        assertTrue(safeguarded.contains("ytmusic-app-layout"))
        assertTrue(safeguarded.contains("#browse-page"))
        assertTrue(safeguarded.contains("ytmusic-browse-response"))
        assertTrue(safeguarded.contains("visibility: visible !important"))

        assertTrue(YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS.contains("music.youtube.com#@#ytmusic-app-layout"))
        assertTrue(YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS.contains("music.youtube.com#@##browse-page"))
        assertTrue(YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS.contains("music.youtube.com#@#ytmusic-browse-response"))
        assertTrue(YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS.contains("music.youtube.com#@#ytmusic-popup-container"))
        assertTrue(YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS.contains("youtube.com#@#ytm-app"))
        assertTrue(YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS.contains("youtube.com#@#ytm-watch-flexy"))

        val diagJs = YouTubeViewportDiagnostics.buildDiagnosticAndCorrectJs(
            correctIfNeeded = true,
            desktopMode = false
        )
        assertTrue(diagJs.contains("ytm-app"))
        assertTrue(diagJs.contains("ytm-watch"))
        assertTrue(diagJs.contains("ytm-page-manager"))
        assertTrue(diagJs.contains("ytm-watch-flexy"))
        assertTrue(diagJs.contains("#player-container-id"))
        assertTrue(diagJs.contains("#movie_player"))
        assertTrue(diagJs.contains(".html5-video-container"))
        assertTrue(diagJs.contains("visualViewport"))
        assertTrue(diagJs.contains("safeAreaEnv"))
        assertTrue(diagJs.contains("before"))
        assertTrue(diagJs.contains("after"))
        assertTrue(diagJs.contains("needsCorrection"))
        assertTrue(diagJs.contains("shiftedRight"))
        assertTrue(diagJs.contains("__braveoVpSnapInFlight"))
        assertTrue(diagJs.contains("data-braveo-orig-vp"))
        assertTrue(diagJs.contains("isHtml5Fs"))
        assertFalse(diagJs.contains("user-scalable=no"))

        val restoreJs = YouTubeViewportDiagnostics.buildRestorePendingViewportMetaJs()
        assertTrue(restoreJs.contains("data-braveo-orig-vp"))
        assertTrue(restoreJs.contains("__braveoVpSnapInFlight=false"))

        assertTrue(com.fullscreen.tube.ui.shouldConsumeHorizontalDisplayCutout(isInPipMode = false))
        assertFalse(com.fullscreen.tube.ui.shouldConsumeHorizontalDisplayCutout(isInPipMode = true))
    }

    @Test
    fun `blockedPayloadForUrl applies endpoint-specific 204, 200 JSON, and 403 contracts`() {
        val beacon = ResponseFactory.blockedPayloadForUrl("https://m.youtube.com/api/stats/ads?v=123")
        assertEquals(204, beacon.statusCode)
        assertEquals(0, beacon.bytes.size)
        assertEquals("no-store", beacon.headers["Cache-Control"])

        val ptracking = ResponseFactory.blockedPayloadForUrl("https://www.youtube.com/ptracking?pltype=content")
        assertEquals(204, ptracking.statusCode)
        assertEquals(0, ptracking.bytes.size)

        val adBreak = ResponseFactory.blockedPayloadForUrl("https://www.youtube.com/youtubei/v1/player/ad_break")
        assertEquals(200, adBreak.statusCode)
        assertEquals("application/json", adBreak.mimeType)
        assertEquals("{}", String(adBreak.bytes, StandardCharsets.UTF_8))
        assertEquals("*", adBreak.headers["Access-Control-Allow-Origin"])

        val unknown = ResponseFactory.blockedPayloadForUrl("https://ads.example.com/banner.js")
        assertEquals(403, unknown.statusCode)
        assertEquals("Blocked by BraveO", unknown.reasonPhrase)
    }

    @Test
    fun `extractHostFast and YouTube resource hints handle ports and non-YouTube exclusions`() {
        assertEquals("rr3---sn.googlevideo.com", extractHostFast("https://RR3---SN.googlevideo.com:443/videoplayback?itag=140"))
        assertEquals("example.com", extractHostFast("https://user@example.com/path#frag"))
        assertNull(extractHostFast("about:blank"))

        val ytHints = buildYouTubeResourceHintsScript("https://music.youtube.com/watch?v=abc")
        assertTrue(ytHints.contains("__braveoHintsInjected"))
        assertTrue(ytHints.contains("https://i.ytimg.com"))
        assertTrue(ytHints.contains("https://yt3.ggpht.com"))
        assertFalse(ytHints.contains("doubleclick.net"))

        assertEquals("", buildYouTubeResourceHintsScript("https://example.com/"))

        val keyGen1 = RequestCacheKey(1L, "https://rr3---sn.googlevideo.com/videoplayback", "https://m.youtube.com/", "media")
        val keyGen2 = RequestCacheKey(2L, "https://rr3---sn.googlevideo.com/videoplayback", "https://m.youtube.com/", "media")
        assertFalse(keyGen1 == keyGen2)
    }
}
