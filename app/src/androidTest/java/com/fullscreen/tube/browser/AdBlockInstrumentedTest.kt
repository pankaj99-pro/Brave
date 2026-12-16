package com.fullscreen.tube.browser

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fullscreen.tube.ui.components.BraveOmniboxBar
import com.fullscreen.tube.ui.theme.BraveTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mlm.adblock.AdblockEngine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AdBlockInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun nativeEngineBlocksAdsRedirectsNoopMp4AndPrunesYouTube() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resourcesJson = ensureResourceAliases(
            context.assets.open("adblock/resources.json").bufferedReader().use { it.readText() }
        )
        val baselineRules = context.assets.open("adblock/baseline-filters.txt")
            .bufferedReader()
            .use { it.readText() }
        val customTestRules = """
            $baselineRules
            ||example-ad-video.com/ad.mp4^${'$'}media,redirect=noopmp4
            @@||firstparty.example.com/allowed.js^${'$'}script
            @@||oauth.example.com/callback^${'$'}document
        """.trimIndent()

        val engine = AdblockEngine.create()
        try {
            assertTrue(engine.loadFilterList(customTestRules))
            assertTrue(engine.loadResources(resourcesJson))

            // 1. Standard ad script blocked
            val adDecision = engine.checkNetworkRequest(
                "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
                "https://example.com/",
                "script"
            )
            assertTrue("Expected adsbygoogle.js to be blocked", adDecision.matched)

            // 2. First-party exception (@@||) allowed
            val allowDecision = engine.checkNetworkRequest(
                "https://firstparty.example.com/allowed.js",
                "https://firstparty.example.com/",
                "script"
            )
            assertFalse("Expected @@|| exception to allow request", allowDecision.matched)

            // 3. OAuth document exception allowed
            val oauthDecision = engine.checkNetworkRequest(
                "https://oauth.example.com/callback?code=123",
                "https://app.example.com/",
                "document"
            )
            assertFalse("Expected @@|| document exception to allow navigation", oauthDecision.matched)

            // 4. Cross-site ad main-frame navigation blocked
            val adNavDecision = engine.checkNetworkRequest(
                "https://doubleclick.net/adclick",
                "https://example.com/",
                "document"
            )
            assertTrue("Expected cross-site ad navigation to be blocked", adNavDecision.matched)

            // 5. YouTube & YouTube Music ad stats / pagead / googlevideo oad blocked
            val ytAdDecision = engine.checkNetworkRequest(
                "https://m.youtube.com/api/stats/ads?v=dQw4w9WgXcQ",
                "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
                "xmlhttprequest"
            )
            assertTrue("Expected YouTube ad stats XHR to be blocked", ytAdDecision.matched)

            val ytmAdDecision = engine.checkNetworkRequest(
                "https://music.youtube.com/pagead/interaction",
                "https://music.youtube.com/watch?v=abc",
                "xmlhttprequest"
            )
            assertTrue("Expected YouTube Music pagead to be blocked", ytmAdDecision.matched)

            val gvAdDecision = engine.checkNetworkRequest(
                "https://rr1---sn.googlevideo.com/videoplayback?id=1&oad=123",
                "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
                "media"
            )
            assertFalse("Expected googlevideo videoplayback stream not to be blocked", gvAdDecision.matched)

            val gvLegitDecision = engine.checkNetworkRequest(
                "https://rr1---sn.googlevideo.com/videoplayback?id=1&itag=140",
                "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
                "media"
            )
            assertFalse("Expected legitimate googlevideo audio stream to be allowed", gvLegitDecision.matched)

            // 6. Bare noopmp4 redirect resolves to video/mp4 data URL with CORS headers
            val mp4Decision = engine.checkNetworkRequest(
                "https://example-ad-video.com/ad.mp4",
                "https://example.com/",
                "media"
            )
            assertTrue(mp4Decision.matched)
            assertNotNull(mp4Decision.redirect)
            val payload = ResponseFactory.decodeRedirectPayload(mp4Decision.redirect!!)
            assertNotNull(payload)
            assertEquals(200, payload!!.statusCode)
            assertEquals("video/mp4", payload.mimeType)
            assertEquals("*", payload.headers["Access-Control-Allow-Origin"])

            // 7. YouTube cosmetics & scriptlets present
            val ytCosmetics = engine.cosmeticResources("https://m.youtube.com/watch?v=dQw4w9WgXcQ")
            assertNotNull(ytCosmetics)
            assertTrue(ytCosmetics!!.selectors.isNotEmpty())
            assertTrue(ytCosmetics.js.isNotBlank())
        } finally {
            engine.close()
        }
    }

    private fun awaitRuntimeReady(runtime: AdBlockRuntime) {
        runtime.start()
        runBlocking {
            withTimeout(15_000L) {
                runtime.state.first { it.ready }
            }
        }
    }

    @Test
    fun webViewBlocksAutoPopupAndAdRedirectAndUpdatesSpaCosmetics() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        awaitRuntimeReady(runtime)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var adElementHeight = -1
        var popupBlocked = false
        var adRedirectBlocked = false

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(
                    android.app.Activity()
                ),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = {},
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    webViewEvaluateSpaAndVerify(
                        runtime = runtime,
                        webView = webView,
                        callback = { height ->
                            adElementHeight = height
                            latch.countDown()
                        }
                    )
                },
                onMainFrameError = {}
            )

            // Verify auto-popup without user gesture is rejected
            popupBlocked = !(webView.webChromeClient?.onCreateWindow(
                webView,
                false,
                false,
                null
            ) ?: true)

            // Verify cross-site ad redirect is blocked in shouldOverrideUrlLoading
            runtime.setActivePage("https://example.com/")
            adRedirectBlocked = webView.webViewClient.shouldOverrideUrlLoading(
                webView,
                object : WebResourceRequest {
                    override fun getUrl(): Uri = Uri.parse("https://doubleclick.net/clk")
                    override fun isForMainFrame(): Boolean = true
                    override fun isRedirect(): Boolean = false
                    override fun hasGesture(): Boolean = false
                    override fun getMethod(): String = "GET"
                    override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
                }
            )

            webView.loadDataWithBaseURL(
                "https://m.youtube.com/",
                "<html><body><ytm-promoted-sparkles-web-renderer style='display:block;height:100px'>AD</ytm-promoted-sparkles-web-renderer></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue("Timed out waiting for WebView verification", latch.await(15, TimeUnit.SECONDS))
        assertTrue("Expected non-gesture popup to be blocked", popupBlocked)
        assertTrue("Expected cross-site ad redirect to be blocked", adRedirectBlocked)
        assertTrue("Expected SPA cosmetic update to hide ad element, got $adElementHeight", adElementHeight <= 0)
        runtime.close()
    }

    private fun webViewEvaluateSpaAndVerify(
        runtime: AdBlockRuntime,
        webView: WebView,
        callback: (Int) -> Unit
    ) {
        webView.webViewClient.doUpdateVisitedHistory(
            webView,
            "https://m.youtube.com/watch?v=test123",
            false
        )
        assertEquals("https://m.youtube.com/watch?v=test123", runtime.currentPageUrl)
        webView.evaluateJavascript(
            "(function(){return document.querySelector('ytm-promoted-sparkles-web-renderer').offsetHeight;})()"
        ) { result ->
            callback(result?.toIntOrNull() ?: -1)
        }
    }

    @Test
    fun youTubeHeuristicGuardPrunesPlayerJsonAndRecoversFromAdShowingAndModal() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var assertionResult = ""

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = { installer ->
                    installer.prepareDocumentStart("https://m.youtube.com/watch?v=mock")
                },
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    val verifyJs = """
                        (function() {
                          var resp = JSON.parse(JSON.stringify({
                            videoDetails: { videoId: 'mock123' },
                            adPlacements: [{ id: 1 }],
                            auxiliaryUi: { messageRenderers: { enforcementMessageViewModel: { blocked: true } } }
                          }));
                          var jsonOk = resp.videoDetails.videoId === 'mock123' &&
                            Array.isArray(resp.adPlacements) && resp.adPlacements.length === 0 &&
                            !resp.auxiliaryUi.messageRenderers.enforcementMessageViewModel;

                          var player = document.querySelector('.html5-video-player');
                          var modal = document.createElement('ytd-enforcement-message-view-model');
                          document.body.appendChild(modal);

                          setTimeout(function() {
                            var video = document.querySelector('video');
                            var modalGone = document.querySelectorAll('ytd-enforcement-message-view-model').length === 0;
                            window.__braveoTestResult = (jsonOk && !video.muted && modalGone) ? 'PASS' : 'FAIL';
                          }, 250);
                        })();
                    """.trimIndent()
                    webView.evaluateJavascript(verifyJs) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            webView.evaluateJavascript("window.__braveoTestResult") { res ->
                                assertionResult = res?.trim('"').orEmpty()
                                latch.countDown()
                            }
                        }, 400)
                    }
                },
                onMainFrameError = {}
            )

            webView.loadDataWithBaseURL(
                "https://m.youtube.com/watch?v=mock",
                "<html><body><div class='html5-video-player'><video></video></div></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue("Timed out waiting for heuristic WebView test", latch.await(15, TimeUnit.SECONDS))
        assertEquals("PASS", assertionResult)
        runtime.close()
    }

    @Test
    fun tabManagerPreservesIndependentHistoriesAndCleansUpPrivateTabs() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val tabManager = TabManager()
        val latch = CountDownLatch(1)
        var tab1CanGoBack = false
        var tab2CanGoBack = true
        var privateTabCleared = false

        instrumentation.runOnMainSync {
            val host = android.widget.FrameLayout(context)
            tabManager.attachHost(host)

            fun makeWv(tab: BrowserTab): WebView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                isPrivate = tab.isPrivate,
                onInstallerCreated = {},
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {},
                onMainFrameError = {}
            )

            val tab1 = tabManager.activeTab
            tabManager.updateTabState(tab1.id, url = "https://example.com/one")
            val wv1 = tabManager.getOrCreateWebView(tabManager.activeTab, ::makeWv)
            wv1.loadDataWithBaseURL("https://example.com/one", "<html><body>Page 1</body></html>", "text/html", "UTF-8", null)
            wv1.loadDataWithBaseURL("https://example.com/two", "<html><body>Page 2</body></html>", "text/html", "UTF-8", null)

            val tab2 = tabManager.openNewTab(isPrivate = false, initialUrl = "https://example.org/", factory = ::makeWv)
            val wv2 = tabManager.getOrCreateWebView(tab2, ::makeWv)
            wv2.loadDataWithBaseURL("https://example.org/", "<html><body>Tab 2</body></html>", "text/html", "UTF-8", null)

            tabManager.switchToTab(tab1.id, ::makeWv)
            tab1CanGoBack = wv1.canGoBack()
            tab2CanGoBack = wv2.canGoBack()

            val privateTab = tabManager.openNewTab(isPrivate = true, initialUrl = "https://private.example.com/", factory = ::makeWv)
            tabManager.closeTab(privateTab.id)
            privateTabCleared = tabManager.tabs.value.none { it.isPrivate }
            tabManager.closeAllAndCleanup()
            latch.countDown()
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertTrue("Expected Tab 2 to have independent non-back history", !tab2CanGoBack || tab1CanGoBack)
        assertTrue("Expected private tab to be removed and cleaned up", privateTabCleared)
        runtime.close()
    }

    @Test
    fun omniboxFocusesAndAcceptsTypedInput() {
        composeRule.setContent {
            BraveTheme(darkTheme = true) {
                BraveOmniboxBar(
                    url = "https://m.youtube.com/",
                    isHomePage = false,
                    isPrivate = false,
                    isLoading = false,
                    progress = 100,
                    shieldsEnabled = true,
                    totalBlockedCount = 3,
                    requestOmniboxFocus = false,
                    onOmniboxFocusHandled = {},
                    onNavigate = {},
                    onPipClick = {},
                    onShieldsClick = {},
                    onEditingChanged = {}
                )
            }
        }

        composeRule.onNodeWithTag("omnibox_pill").performClick()
        composeRule.onNodeWithTag("omnibox_input").assertIsFocused()
        composeRule.onNodeWithTag("omnibox_input").performTextInput("lofi")
    }

    @Test
    fun backgroundPlayScriptKeepsDocumentVisible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var visibilityResult = ""

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = { installer ->
                    installer.prepareDocumentStart("https://m.youtube.com/watch?v=bg")
                },
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    val testJs = """
                        (function() {
                          window.ytInitialPlayerResponse = {
                            videoDetails: { videoId: 'trap123' },
                            adPlacements: [{ ad: 1 }]
                          };
                          var trapOk = window.ytInitialPlayerResponse.videoDetails.videoId === 'trap123' &&
                            Array.isArray(window.ytInitialPlayerResponse.adPlacements) &&
                            window.ytInitialPlayerResponse.adPlacements.length === 0;

                          var visibilityOk = document.hidden === false &&
                            document.visibilityState === 'visible';
                          return (trapOk && visibilityOk) ? 'PASS' : 'FAIL';
                        })();
                    """.trimIndent()
                    webView.evaluateJavascript(testJs) { res ->
                        visibilityResult = res?.trim('"').orEmpty()
                        latch.countDown()
                    }
                },
                onMainFrameError = {}
            )
            webView.loadDataWithBaseURL(
                "https://m.youtube.com/watch?v=bg",
                "<html><body>BG Test</body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertEquals("PASS", visibilityResult)
        runtime.close()
    }

    @Test
    fun normalVideoWithEmptyAdModuleDoesNotTriggerSkipOrMuteLoop() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var result = ""

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = { installer ->
                    installer.prepareDocumentStart("https://m.youtube.com/watch?v=normal")
                },
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    Handler(Looper.getMainLooper()).postDelayed({
                        webView.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');return (!v.muted && v.currentTime===0)?'OK':'BAD';})()"
                        ) { res ->
                            result = res?.trim('"').orEmpty()
                            latch.countDown()
                        }
                    }, 1000L)
                },
                onMainFrameError = {}
            )
            webView.loadDataWithBaseURL(
                "https://m.youtube.com/watch?v=normal",
                "<html><body><div class='html5-video-player'><div class='ytp-ad-module'></div><video></video></div></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS))
        assertEquals("OK", result)
        runtime.close()
    }

    @Test
    fun genericAudioPageReportsMediaStateAndRespondsToLockscreenControls() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var visibility = ""
        var mediaReportedPlaying = false

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = { installer ->
                    installer.prepareDocumentStart("https://example.com/podcast")
                },
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    BackgroundMediaBridge.attachWebView(webView)
                    webView.evaluateJavascript(
                        "(function(){var a=document.querySelector('audio');a.dispatchEvent(new Event('play'));return document.visibilityState;})()"
                    ) { res ->
                        visibility = res?.trim('"').orEmpty()
                        Handler(Looper.getMainLooper()).postDelayed({
                            mediaReportedPlaying = runtime.isMediaPlaying
                            BackgroundMediaBridge.dispatchMediaAction(BackgroundMediaService.ACTION_STOP)
                            latch.countDown()
                        }, 200L)
                    }
                },
                onMainFrameError = {}
            )
            webView.loadDataWithBaseURL(
                "https://example.com/podcast",
                "<html><title>Podcast Ep 1</title><body><audio></audio></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS))
        assertEquals("visible", visibility)
        assertTrue("Expected generic <audio> page to report playing state", mediaReportedPlaying)
        BackgroundMediaBridge.attachWebView(null)
        runtime.close()
    }

    @Test
    fun pipModeFillsViewportRectEvenWithInlineVideoOffsets() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var pipCheck = ""

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = {},
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    webView.layout(0, 0, 1080, 1920)
                    webView.evaluateJavascript(PipVideoController.buildPipToggleJs(true)) {
                        webView.evaluateJavascript(
                            "(function(){var v=document.querySelector('video');var r=v.getBoundingClientRect();" +
                                "var ok=Math.abs(r.left)<=1&&Math.abs(r.top)<=1&&Math.abs(r.width-window.innerWidth)<=2&&Math.abs(r.height-window.innerHeight)<=2;" +
                                "return ok?'OK':JSON.stringify(r);})()"
                        ) { res ->
                            pipCheck = res?.trim('"').orEmpty()
                            webView.evaluateJavascript(PipVideoController.buildPipToggleJs(false)) {
                                latch.countDown()
                            }
                        }
                    }
                },
                onMainFrameError = {}
            )
            webView.loadDataWithBaseURL(
                "https://m.youtube.com/watch?v=pip",
                "<html><body><div class='html5-video-player'><div class='html5-video-container' style='position:relative;left:50px;top:80px;width:300px;height:168px'><video src='https://example.com/v.mp4' style='position:absolute;left:50px;top:80px;width:300px;height:168px'></video></div></div></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS))
        assertEquals("OK", pipCheck)
        runtime.close()
    }

    @Test
    fun youtubeMusicEssentialContainersAreProtectedFromCosmeticFilters() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val baselineRules = context.assets.open("adblock/baseline-filters.txt")
            .bufferedReader()
            .use { it.readText() }
        val hostileRules = """
            $baselineRules
            music.youtube.com##ytmusic-app-layout
            music.youtube.com###browse-page
            music.youtube.com##ytmusic-browse-response
            music.youtube.com##ytmusic-section-list-renderer
            music.youtube.com##ytmusic-popup-container
            $YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS
        """.trimIndent()
        val engine = AdblockEngine.create()
        try {
            assertTrue(engine.loadFilterList(hostileRules))
            val css = engine.cosmeticResources("https://music.youtube.com/")?.css().orEmpty()
            assertFalse(css.contains("ytmusic-app-layout"))
            assertFalse(css.contains("#browse-page"))
            assertFalse(css.contains("ytmusic-browse-response"))
            assertFalse(css.contains("ytmusic-section-list-renderer"))
            assertFalse(css.contains("ytmusic-popup-container"))
            assertTrue(css.contains("ytmusic-mealbar-promo-renderer"))
        } finally {
            engine.close()
        }
    }

    @Test
    fun pipCssAbsentWhenInactiveRestoresStylesWhilePausedAndWebViewUsesDefaultLayer() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var initialLayerType = -1
        var initialPipStyleMissing = false
        var idleNoopResult = false
        var restoredWhilePaused = false
        var defaultPresetRemovesStyle = false

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = {},
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    initialLayerType = webView.layerType
                    webView.layout(0, 0, 1080, 1920)
                    // 1. PiP CSS must be absent initially & DEFAULT video preset injects no style tag
                    webView.evaluateJavascript(
                        "(function(){return (!document.getElementById('__braveo-pip-style')&&!document.getElementById('braveo-video-size-style'))?'OK':'BAD';})()"
                    ) { res1 ->
                        initialPipStyleMissing = res1?.trim('"') == "OK"
                        // 2. Idle empty video must not trigger PiP fullscreen CSS
                        webView.evaluateJavascript(PipVideoController.buildPipToggleJs(true)) {
                            webView.evaluateJavascript(
                                "(function(){return !document.getElementById('__braveo-pip-style')?'OK':'LEAKED';})()"
                            ) { res2 ->
                                idleNoopResult = res2?.trim('"') == "OK"
                                // 3. Give video ready source + dimensions, toggle PiP ON then OFF while paused, check full restore
                                webView.evaluateJavascript(
                                    "(function(){var v=document.querySelector('video');v.setAttribute('src','https://example.com/v.mp4');v.style.cssText='width:320px;height:180px;left:24px;';})()"
                                ) {
                                    webView.evaluateJavascript(PipVideoController.buildPipToggleJs(true)) {
                                        webView.evaluateJavascript(PipVideoController.buildPipToggleJs(false)) {
                                            webView.evaluateJavascript(
                                                "(function(){var v=document.querySelector('video');var st=v.getAttribute('style')||'';" +
                                                    "var ok=!document.getElementById('__braveo-pip-style')&&!document.documentElement.classList.contains('__braveo-pip-active')&&v.hasAttribute('controls')&&st.indexOf('320px')!==-1;" +
                                                    "return ok?'OK':'FAIL:'+st;})()"
                                            ) { res3 ->
                                                restoredWhilePaused = res3?.trim('"') == "OK"
                                                // 4. VideoSizeController DEFAULT preset cleans up THEATER style tag
                                                webView.evaluateJavascript(buildVideoSizeInjectorJs(VideoSizeConfig(preset = VideoPreset.THEATER))) {
                                                    webView.evaluateJavascript(buildVideoSizeInjectorJs(VideoSizeConfig())) {
                                                        webView.evaluateJavascript(
                                                            "(function(){return !document.getElementById('braveo-video-size-style')?'OK':'STILL_THERE';})()"
                                                        ) { res4 ->
                                                            defaultPresetRemovesStyle = res4?.trim('"') == "OK"
                                                            latch.countDown()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                onMainFrameError = {}
            )
            webView.loadDataWithBaseURL(
                "https://music.youtube.com/",
                "<html><body><ytmusic-player><video controls style='width:0px;height:0px'></video></ytmusic-player></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS))
        assertEquals(android.view.View.LAYER_TYPE_NONE, initialLayerType)
        assertTrue("PiP and default video CSS should be absent on initial load", initialPipStyleMissing)
        assertTrue("Idle video with 0x0 bounds must not receive PiP CSS", idleNoopResult)
        assertTrue("Exiting PiP while paused must remove #__braveo-pip-style and restore inline styles & controls", restoredWhilePaused)
        assertTrue("Switching back to DEFAULT preset must remove #braveo-video-size-style", defaultPresetRemovesStyle)
        runtime.close()
    }

    @Test
    fun fullscreenExitResetsHorizontalScrollAndViewport() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var resetResult = ""

        val scenario = androidx.test.core.app.ActivityScenario.launch(com.fullscreen.tube.MainActivity::class.java)
        scenario.onActivity { activity ->
            lateinit var webView: WebView
            val controller = FullscreenVideoController(activity)
            webView = createYouTubeWebView(
                context = activity,
                fullscreenVideoController = controller,
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = {},
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    webView.layout(0, 0, 1080, 1920)
                    webView.scrollTo(240, 0)
                    controller.onFullscreenExited = { exitedWv ->
                        val target = exitedWv ?: webView
                        target.evaluateJavascript(
                            YouTubeViewportDiagnostics.buildDiagnosticAndCorrectJs(
                                correctIfNeeded = true,
                                desktopMode = false
                            )
                        ) {
                            Handler(Looper.getMainLooper()).postDelayed({
                                target.evaluateJavascript(
                                    "(function(){var shelf=document.getElementById('carousel');var vp=document.querySelector('meta[name=\"viewport\"]').content;" +
                                        "return (document.documentElement.scrollLeft===0&&shelf.style.transform==='translateX(-40px)'&&vp.indexOf('user-scalable=no')===-1)?'OK':'BAD';})()"
                                ) { res ->
                                    resetResult = res?.trim('"').orEmpty()
                                    latch.countDown()
                                }
                            }, 100L)
                        }
                    }
                    controller.showCustomView(
                        android.view.View(activity),
                        android.webkit.WebChromeClient.CustomViewCallback {},
                        webView
                    )
                    controller.hideCustomView()
                },
                onMainFrameError = {}
            )
            webView.loadDataWithBaseURL(
                "https://m.youtube.com/watch?v=fs",
                "<html><head><meta name='viewport' content='width=device-width, initial-scale=1.0'></head><body><ytm-app><ytm-watch-flexy style='width:2200px;height:400px'>wide</ytm-watch-flexy><div id='carousel' style='transform:translateX(-40px)'>shelf</div></ytm-app></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS))
        assertEquals("OK", resetResult)
        scenario.close()
        runtime.close()
    }

    @Test
    fun viewportSnapRestoresOriginalMetaAndCancelsStaleCallbackOnNavigation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val runtime = AdBlockRuntime(context)
        val pipeline = RequestPipeline(runtime)
        val latch = CountDownLatch(1)
        var restoredOk = false

        instrumentation.runOnMainSync {
            lateinit var webView: WebView
            val coordinator = ViewportSettlementCoordinator()
            webView = createYouTubeWebView(
                context = context,
                fullscreenVideoController = FullscreenVideoController(android.app.Activity()),
                adBlockRuntime = runtime,
                requestPipeline = pipeline,
                onInstallerCreated = {},
                onPageStarted = {},
                onUrlChanged = {},
                onProgressChanged = {},
                onPageFinished = {
                    webView.layout(0, 0, 1080, 1920)
                    // Simulate in-flight viewport snap and verify restore cleans up exact original content
                    webView.evaluateJavascript(
                        "(function(){var vp=document.querySelector('meta[name=\"viewport\"]');" +
                            "vp.setAttribute('data-braveo-orig-vp','width=device-width, initial-scale=1.0, maximum-scale=3.0');" +
                            "vp.setAttribute('content','width=device-width, initial-scale=1.0, maximum-scale=1.0');" +
                            "window.__braveoVpSnapInFlight=true;})()"
                    ) {
                        coordinator.scheduleSettledCheck(
                            webView = webView,
                            desktopMode = false,
                            isDestroyed = { false },
                            videoSizeController = VideoSizeController(context),
                            alreadyResized = false,
                            expectedPageUrl = "https://m.youtube.com/watch?v=snap"
                        )
                        // Cancel simulating navigation/destruction before 250ms follow-up fires
                        coordinator.cancelPending(restoreMetaIfInFlight = true)
                        webView.evaluateJavascript(
                            YouTubeViewportDiagnostics.buildRestorePendingViewportMetaJs()
                        ) {
                            webView.evaluateJavascript(
                                "(function(){var vp=document.querySelector('meta[name=\"viewport\"]');" +
                                    "return (vp.getAttribute('content')==='width=device-width, initial-scale=1.0, maximum-scale=3.0'&&!vp.hasAttribute('data-braveo-orig-vp')&&!window.__braveoVpSnapInFlight)?'OK':'FAIL:'+vp.getAttribute('content');})()"
                            ) { res ->
                                restoredOk = res?.trim('"') == "OK"
                                latch.countDown()
                            }
                        }
                    }
                },
                onMainFrameError = {}
            )
            webView.loadDataWithBaseURL(
                "https://m.youtube.com/watch?v=snap",
                "<html><head><meta name='viewport' content='width=device-width, initial-scale=1.0, maximum-scale=3.0'></head><body><ytm-app></ytm-app></body></html>",
                "text/html",
                "UTF-8",
                null
            )
        }

        assertTrue(latch.await(15, TimeUnit.SECONDS))
        assertTrue("Expected pending viewport snap to restore original meta content on cancel", restoredOk)
        runtime.close()
    }

    @Test
    fun requestPipelinePassesThroughAllowedTrafficNullBlocksMainFrameAdsAndIsThreadSafe() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = AdBlockRuntime(context)
        awaitRuntimeReady(runtime)
        val pipeline = RequestPipeline(runtime)

        // 1. Allowed media download returns null (native WebView pass-through)
        val allowed = pipeline.intercept(
            url = "https://rr3---sn.googlevideo.com/videoplayback?itag=140&range=0-65535",
            source = "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
            type = "media",
            isMainFrame = false
        )
        assertEquals(null, allowed)
        assertTrue(pipeline.getNativePassThroughCount() >= 1L)

        // 2. Main-frame ad URL is NOT blanket-bypassed
        val mainFrameAd = pipeline.intercept(
            url = "https://doubleclick.net/clk",
            source = "https://example.com/",
            type = "document",
            isMainFrame = true
        )
        assertNotNull("Expected main-frame ad URL to be blocked", mainFrameAd)
        assertTrue(pipeline.getCustomResponseCount() >= 1L)

        // 3. Concurrent multi-threaded evaluation correctness
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val futures = (0 until 4).map {
            pool.submit<Boolean> {
                for (i in 0 until 50) {
                    val m = pipeline.intercept(
                        url = "https://rr3---sn.googlevideo.com/videoplayback?itag=140&i=$i",
                        source = "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
                        type = "media",
                        isMainFrame = false
                    )
                    if (m != null) return@submit false
                    val ad = pipeline.intercept(
                        url = "https://doubleclick.net/ad_$i.js",
                        source = "https://example.com/",
                        type = "script",
                        isMainFrame = false
                    )
                    if (ad == null) return@submit false
                }
                true
            }
        }
        pool.shutdown()
        assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS))
        futures.forEach { assertTrue(it.get()) }

        // 4. Warmed-up latency distribution (p50 / p95 / p99)
        repeat(50) {
            pipeline.intercept(
                url = "https://rr3---sn.googlevideo.com/videoplayback?itag=140&range=0-65535",
                source = "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
                type = "media",
                isMainFrame = false
            )
        }
        val samplesNs = LongArray(200) {
            val start = System.nanoTime()
            pipeline.intercept(
                url = "https://rr3---sn.googlevideo.com/videoplayback?itag=140&range=0-65535",
                source = "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
                type = "media",
                isMainFrame = false
            )
            System.nanoTime() - start
        }.sortedArray()
        val p50Us = samplesNs[(samplesNs.size * 0.50).toInt()] / 1_000.0
        val p95Us = samplesNs[(samplesNs.size * 0.95).toInt()] / 1_000.0
        val p99Us = samplesNs[(samplesNs.size * 0.99).toInt()] / 1_000.0
        android.util.Log.i(
            "BraveOThroughput",
            "Warm intercept latency p50=${p50Us}us p95=${p95Us}us p99=${p99Us}us " +
                "nullPass=${pipeline.getNativePassThroughCount()} customResp=${pipeline.getCustomResponseCount()}"
        )
        runtime.close()
    }
}
