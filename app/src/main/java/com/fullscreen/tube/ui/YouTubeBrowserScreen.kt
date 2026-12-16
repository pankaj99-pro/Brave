package com.fullscreen.tube.ui

import android.app.UiModeManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.os.MessageQueue
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fullscreen.tube.BraveOApplication
import com.fullscreen.tube.browser.AdBlockInstaller
import com.fullscreen.tube.browser.AdBlockRuntime
import com.fullscreen.tube.browser.BackgroundMediaBridge
import com.fullscreen.tube.browser.BackgroundMediaService
import com.fullscreen.tube.browser.BookmarkRepository
import com.fullscreen.tube.browser.BrowserTab
import com.fullscreen.tube.browser.FullscreenVideoController
import com.fullscreen.tube.browser.HistoryRepository
import com.fullscreen.tube.browser.PrivateSessionIsolator
import com.fullscreen.tube.browser.PullToRefreshHost
import com.fullscreen.tube.browser.RequestPipeline
import com.fullscreen.tube.browser.SearchEngine
import com.fullscreen.tube.browser.TabManager
import com.fullscreen.tube.browser.VideoSizeController
import com.fullscreen.tube.browser.ViewportSettlementCoordinator
import com.fullscreen.tube.browser.applyDarkPremiumMode
import com.fullscreen.tube.browser.applyDesktopMode
import com.fullscreen.tube.browser.createYouTubeWebView
import com.fullscreen.tube.browser.download.BrowserDownloadEngine
import com.fullscreen.tube.browser.download.DownloadRepository
import com.fullscreen.tube.browser.download.EnqueueMediaResult
import com.fullscreen.tube.browser.download.LongPressTarget
import com.fullscreen.tube.browser.download.MediaDownloadOrchestrator
import com.fullscreen.tube.browser.resolveDesktopToggleUrl
import com.fullscreen.tube.shouldAutoEnterPip
import com.fullscreen.tube.ui.components.BraveBookmarksSheet
import com.fullscreen.tube.ui.components.BraveBottomBar
import com.fullscreen.tube.ui.components.BraveDownloadsSheet
import com.fullscreen.tube.ui.components.BraveHistorySheet
import com.fullscreen.tube.ui.components.BraveLongPressActionSheet
import com.fullscreen.tube.ui.components.BraveMenuSheet
import com.fullscreen.tube.ui.components.BraveNewTabPage
import com.fullscreen.tube.ui.components.BraveOmniboxBar
import com.fullscreen.tube.ui.components.BraveShieldsSheet
import com.fullscreen.tube.ui.components.BraveTabsSheet
import com.fullscreen.tube.ui.components.MediaSelectionSheet
import com.fullscreen.tube.ui.components.VideoSizeCustomizerSheet
import com.fullscreen.tube.ui.theme.BraveTheme
import com.fullscreen.tube.ui.theme.LocalBravePalette
import io.braveo.media.detect.MediaProbeInput
import io.braveo.media.detect.MediaResourceClassifier
import io.braveo.media.download.AdaptiveDownloadRequest
import io.braveo.media.download.MediaDownloadCoordinator
import io.braveo.media.model.DefaultMediaQualityCatalogBuilder
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaSource
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.ui.MediaDownloadSheet
import io.braveo.media.youtube.MediaHttpClients
import io.braveo.media.youtube.OkHttpInnerTubeTransport
import io.braveo.media.youtube.YouTubeCapabilityClassifier
import io.braveo.media.youtube.YouTubeStreamResolver
import io.braveo.media.youtube.cipher.CipherDeobfuscator
import io.braveo.media.youtube.cipher.CipherExtractor
import io.braveo.media.youtube.cipher.CipherWebView
import io.braveo.media.youtube.cipher.DynamicPlayerJsEngine
import io.braveo.media.youtube.cipher.OkHttpPlayerJsSource
import io.braveo.media.youtube.potoken.PoTokenGenerator
import io.braveo.media.youtube.potoken.PoTokenWebView
import io.braveo.ui.components.BraveActionIcon
import io.braveo.ui.components.ImmersiveTogglePill
import io.braveo.ui.icons.BraveIcons
import io.braveo.vpn.WireGuardTunnelManager
import io.braveo.vpn.model.VpnConnectionState
import io.braveo.vpn.model.VpnServerNode
import io.braveo.vpn.ui.BraveVpnSheet
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val YOUTUBE_HOME_URL = "https://m.youtube.com/"
private const val PREFS_UI = "braveo_ui_preferences"
private const val KEY_DARK_PREMIUM = "dark_premium_mode"
private const val KEY_SEARCH_ENGINE = "search_engine"

@Composable
fun YouTubeBrowserScreen(
    isInPipMode: Boolean = false,
    onPipEligibilityChanged: (Boolean) -> Unit = {},
    onRequestPip: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val uiPrefs = remember(context.applicationContext) {
        context.applicationContext.getSharedPreferences(PREFS_UI, Context.MODE_PRIVATE)
    }
    var darkPremiumMode by remember {
        mutableStateOf(uiPrefs.getBoolean(KEY_DARK_PREMIUM, true))
    }
    var selectedSearchEngine by remember {
        mutableStateOf(SearchEngine.fromKey(uiPrefs.getString(KEY_SEARCH_ENGINE, null)))
    }
    var desktopMode by remember { mutableStateOf(false) }

    val braveApp = remember(context.applicationContext) {
        context.applicationContext as? BraveOApplication
    }
    val fullscreenController = remember(activity) { FullscreenVideoController(activity) }
    val adBlockRuntime = remember(context.applicationContext) {
        braveApp?.getOrCreateAdBlockRuntime() ?: AdBlockRuntime(context.applicationContext)
    }
    val requestPipeline = remember(adBlockRuntime) { RequestPipeline(adBlockRuntime) }
    val videoSizeController = remember(context.applicationContext) {
        braveApp?.getOrCreateVideoSizeController() ?: VideoSizeController(context.applicationContext)
    }
    val viewportSettlement = remember { ViewportSettlementCoordinator() }
    var isScreenDisposed by remember { mutableStateOf(false) }
    val bookmarkRepository = remember(context.applicationContext) {
        braveApp?.getOrCreateBookmarkRepository() ?: BookmarkRepository(context.applicationContext)
    }
    val historyRepository = remember(context.applicationContext) {
        braveApp?.getOrCreateHistoryRepository() ?: HistoryRepository(context.applicationContext)
    }
    val tabManager = remember(context.applicationContext) {
        braveApp?.getOrCreateTabManager() ?: TabManager(context.applicationContext)
    }
    val downloadRepository = remember(context.applicationContext) {
        braveApp?.getOrCreateDownloadRepository() ?: DownloadRepository(context.applicationContext)
    }
    val downloadEngine = remember(context.applicationContext) {
        braveApp?.getOrCreateDownloadEngine() ?: BrowserDownloadEngine(context.applicationContext, downloadRepository)
    }
    val tabInstallers = remember { mutableMapOf<String, AdBlockInstaller>() }
    LaunchedEffect(tabManager, downloadEngine) {
        tabManager.onWebViewDestroyed = { wv ->
            downloadEngine.cancelBlobTransfersForWebView(wv)
        }
    }

    val adBlockState by adBlockRuntime.state.collectAsState()
    @OptIn(FlowPreview::class)
    val adBlockStats by remember(adBlockRuntime) {
        adBlockRuntime.stats.sample(350L)
    }.collectAsState(initial = adBlockRuntime.stats.value)
    val isMediaPlaying by adBlockRuntime.mediaPlayingState.collectAsState()
    val videoSizeConfig by videoSizeController.config.collectAsState()
    val bookmarks by bookmarkRepository.bookmarks.collectAsState()
    val historyEntries by historyRepository.history.collectAsState()
    val downloads by downloadRepository.downloads.collectAsState()
    val activeDownloadCount by downloadRepository.activeDownloadCount.collectAsState()
    val tabs by tabManager.tabs.collectAsState()
    val activeTabId by tabManager.activeTabId.collectAsState()
    val currentTab by remember {
        derivedStateOf { tabs.firstOrNull { it.id == activeTabId } ?: tabs.first() }
    }
    val pinnedSites = remember(bookmarks) { bookmarks.filter { it.isPinnedTopSite } }
    val activeDownloadProgress by remember {
        derivedStateOf {
            val active = downloads.firstOrNull { it.status.isActive }
            val total = active?.totalBytes
            if (active != null && total != null && total > 0L) {
                (active.downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
        }
    }

    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var requestOmniboxFocus by remember { mutableStateOf(false) }
    var requestEmptySearchFocus by remember { mutableStateOf(false) }
    var showShieldsSheet by remember { mutableStateOf(false) }
    var showVideoSheet by remember { mutableStateOf(false) }
    var showTabsSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showDownloadsSheet by remember { mutableStateOf(false) }
    var showMediaSelectionSheet by remember { mutableStateOf(false) }
    var showMenuSheet by remember { mutableStateOf(false) }
    var showVpnSheet by remember { mutableStateOf(false) }
    var pendingVpnServer by remember { mutableStateOf<VpnServerNode?>(null) }

    val vpnManager = remember(context.applicationContext) {
        WireGuardTunnelManager.getInstance(context.applicationContext)
    }
    val vpnState by vpnManager.connectionState.collectAsState()
    val vpnServers by vpnManager.servers.collectAsState()
    val vpnSelectedServer by vpnManager.selectedServer.collectAsState()
    val vpnRoutingConfig by vpnManager.routingConfig.collectAsState()
    val vpnDiagnostics by vpnManager.diagnosticSnapshot.collectAsState()
    val vpnHealthState by vpnManager.healthState.collectAsState()
    val vpnImportedProfile by vpnManager.importedProfile.collectAsState()
    val vpnSpeedTestResult by vpnManager.speedTestResult.collectAsState()
    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            vpnManager.connectFastestOrServer(pendingVpnServer)
            pendingVpnServer = null
        } else {
            pendingVpnServer = null
            coroutineScope.launch {
                snackbarHostState.showSnackbar("VPN permission denied")
            }
        }
    }

    fun requestVpnConnect(server: VpnServerNode?) {
        val prepIntent = vpnManager.prepareVpnIntent(context)
        if (prepIntent != null) {
            pendingVpnServer = server
            vpnPermissionLauncher.launch(prepIntent)
        } else {
            vpnManager.connectFastestOrServer(server)
        }
    }

    fun reloadActiveTab() {
        loadError = null
        isLoading = true
        progress = 5
        val wv = tabManager.activeWebView
        if (tabManager.activeTab.isPrivate) {
            PrivateSessionIsolator.wipePrivateSession(wv)
        }
        wv?.reload()
    }
    var longPressTarget by remember { mutableStateOf<LongPressTarget?>(null) }
    var immersiveVideoMode by remember { mutableStateOf(false) }
    var youtubeChromeExpanded by remember { mutableStateOf(false) }

    val mediaClassifier = remember { MediaResourceClassifier() }
    val qualityBuilder = remember { DefaultMediaQualityCatalogBuilder(allowTrackCombination = true) }
    val mediaOrchestrator = remember(downloadEngine, downloadRepository) {
        MediaDownloadOrchestrator(downloadEngine, downloadRepository)
    }
    val youTubeStreamResolver = remember(context.applicationContext) {
        val httpClient = MediaHttpClients.sharedClient
        val playerJsEngine = DynamicPlayerJsEngine(
            source = OkHttpPlayerJsSource(httpClient),
            cacheDir = File(context.applicationContext.cacheDir, "player_js_cache")
        )
        val cipherWebView = CipherWebView(context.applicationContext)
        val cipherDeobfuscator = CipherDeobfuscator(playerJsEngine, CipherExtractor(), cipherWebView)
        val poTokenGen = PoTokenGenerator { PoTokenWebView(context.applicationContext, httpClient) }
        YouTubeStreamResolver(
            transport = OkHttpInnerTubeTransport(httpClient),
            cipherDeobfuscator = cipherDeobfuscator,
            poTokenGenerator = poTokenGen
        )
    }
    val youTubeClassifier = remember(youTubeStreamResolver) {
        YouTubeCapabilityClassifier(
            streamProbe = youTubeStreamResolver,
            clientOrder = YouTubeCapabilityClassifier.PRIORITY_CLIENT_ORDER
        )
    }
    LaunchedEffect(downloadRepository) {
        MediaDownloadCoordinator.attachRepository(downloadRepository)
    }
    val tabDetectedMedia = remember { mutableStateMapOf<String, MediaDetectionResult>() }
    val lastProbedUrlByTab = remember { mutableMapOf<String, String>() }
    val activeProbeJobs = remember { mutableMapOf<String, kotlinx.coroutines.Job>() }

    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val hideChromeForMediaOrPip = isInPipMode ||
        fullscreenController.isFullscreen ||
        immersiveVideoMode ||
        (isLandscape && !currentTab.isNewTab)
    val hideChromeForYouTubeImmersive = shouldHideChromeForYouTubeImmersive(
        url = currentTab.url,
        isNewTab = currentTab.isNewTab,
        immersiveEnabled = true,
        chromeExpanded = youtubeChromeExpanded,
        hideChromeForMediaOrPip = hideChromeForMediaOrPip
    )
    val hideAllChrome = hideChromeForMediaOrPip || hideChromeForYouTubeImmersive

    fun extractYouTubeVideoId(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path.orEmpty()
        if (host == "youtu.be") {
            return path.trim('/').substringBefore('/').takeIf { it.isNotBlank() }
        }
        if (path.startsWith("/shorts/")) {
            return path.removePrefix("/shorts/").substringBefore('/').takeIf { it.isNotBlank() }
        }
        if (path.startsWith("/embed/")) {
            return path.removePrefix("/embed/").substringBefore('/').takeIf { it.isNotBlank() }
        }
        val query = uri.rawQuery ?: return null
        return query.split('&')
            .firstOrNull { it.startsWith("v=") }
            ?.substringAfter("v=")
            ?.substringBefore('&')
            ?.takeIf { it.isNotBlank() }
    }

    fun probeYouTubeVideoId(webView: WebView, tabId: String, videoId: String) {
        val probeKey = "yt:$videoId"
        if (lastProbedUrlByTab[tabId] == probeKey &&
            (tabDetectedMedia.containsKey(tabId) || activeProbeJobs[tabId]?.isActive == true)
        ) {
            return
        }
        lastProbedUrlByTab[tabId] = probeKey
        activeProbeJobs.remove(tabId)?.cancel()
        activeProbeJobs[tabId] = coroutineScope.launch {
            val classification = youTubeStreamResolver.classify(videoId)
            if (classification.status == YouTubeDownloadStatus.SUPPORTED) {
                val base = youTubeClassifier.toMediaDetectionResult(classification)
                val liveTitle = webView.title?.takeIf { it.isNotBlank() }
                tabDetectedMedia[tabId] = base.copy(
                    metadata = base.metadata.copy(title = liveTitle ?: "YouTube $videoId")
                )
            } else {
                tabDetectedMedia.remove(tabId)
            }
        }
    }

    fun probeActivePageMedia(webView: WebView, tabId: String, pageUrl: String) {
        if (pageUrl.isBlank() || pageUrl == "about:blank" || pageUrl.startsWith("braveo://")) {
            lastProbedUrlByTab.remove(tabId)
            activeProbeJobs.remove(tabId)?.cancel()
            tabDetectedMedia.remove(tabId)
            return
        }
        if (isYouTubeOrMusicHost(pageUrl)) {
            val videoId = extractYouTubeVideoId(pageUrl)
            if (videoId != null) {
                probeYouTubeVideoId(webView, tabId, videoId)
                return
            }
            // Fallback for YouTube Music SPA player bar when URL has no ?v= parameter
            val domVideoIdJs = """
                (function(){
                  try {
                    var mp = document.getElementById('movie_player');
                    if (mp && typeof mp.getVideoData === 'function') {
                      var vd = mp.getVideoData();
                      if (vd && vd.video_id && vd.video_id.length >= 6) return vd.video_id;
                    }
                  } catch(e) {}
                  try {
                    var ytmp = document.querySelector('ytmusic-player');
                    if (ytmp && ytmp.playerApi && typeof ytmp.playerApi.getVideoData === 'function') {
                      var yvd = ytmp.playerApi.getVideoData();
                      if (yvd && yvd.video_id && yvd.video_id.length >= 6) return yvd.video_id;
                    }
                  } catch(e) {}
                  var bar = document.querySelector('ytmusic-player-bar a[href*="watch?v="], ytmusic-player-bar a[href*="v="], a.ytp-title-link[href*="v="], ytm-player a[href*="watch?v="]');
                  if (bar && bar.href) {
                    var m = bar.href.match(/[?&]v=([a-zA-Z0-9_-]{6,})/);
                    if (m) return m[1];
                  }
                  var node = document.querySelector('ytmusic-player-bar[video-id], ytm-player[video-id], [video-id]');
                  if (node) {
                    var vid = node.getAttribute('video-id');
                    if (vid && vid.length >= 6) return vid;
                  }
                  var canon = document.querySelector('link[rel="canonical"]');
                  if (canon && canon.href) {
                    var cm = canon.href.match(/[?&]v=([a-zA-Z0-9_-]{6,})/);
                    if (cm) return cm[1];
                  }
                  try {
                    var cfgVid = window.ytplayer && window.ytplayer.config && window.ytplayer.config.args && window.ytplayer.config.args.video_id;
                    if (cfgVid && cfgVid.length >= 6) return cfgVid;
                  } catch(e) {}
                  return '';
                })();
            """.trimIndent()
            webView.evaluateJavascript(domVideoIdJs) { raw ->
                val domVideoId = runCatching {
                    if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") null
                    else org.json.JSONTokener(raw).nextValue()?.toString()?.trim()?.takeIf { it.isNotBlank() }
                }.getOrNull()
                if (domVideoId != null) {
                    probeYouTubeVideoId(webView, tabId, domVideoId)
                } else {
                    lastProbedUrlByTab.remove(tabId)
                    activeProbeJobs.remove(tabId)?.cancel()
                    tabDetectedMedia.remove(tabId)
                }
            }
            return
        }
        if (lastProbedUrlByTab[tabId] == pageUrl && tabDetectedMedia.containsKey(tabId)) {
            return
        }
        lastProbedUrlByTab[tabId] = pageUrl
        val js = """
            (function(){
              var nodes=document.querySelectorAll('video,audio');
              for(var i=0;i<nodes.length;i++){
                var src=nodes[i].currentSrc||nodes[i].src||'';
                if(src&&(src.indexOf('http://')===0||src.indexOf('https://')===0)){
                  return JSON.stringify({url:src,title:document.title||''});
                }
              }
              return '';
            })();
        """.trimIndent()
        webView.evaluateJavascript(js) { raw ->
            if (raw.isNullOrBlank() || raw == "null" || raw == "\"\"") {
                tabDetectedMedia.remove(tabId)
                return@evaluateJavascript
            }
            coroutineScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                val unquoted = runCatching {
                    org.json.JSONTokener(raw).nextValue()?.toString()
                }.getOrNull()
                if (unquoted.isNullOrBlank()) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        tabDetectedMedia.remove(tabId)
                    }
                    return@launch
                }
                val obj = runCatching { JSONObject(unquoted) }.getOrNull()
                val mediaUrl = obj?.optString("url").orEmpty()
                val title = obj?.optString("title")?.takeIf { it.isNotBlank() }
                if (mediaUrl.isBlank()) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        tabDetectedMedia.remove(tabId)
                    }
                    return@launch
                }
                val result = mediaClassifier.classify(
                    MediaProbeInput(url = mediaUrl, title = title)
                )
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    if (result.isDownloadEligible) {
                        tabDetectedMedia[tabId] = result
                    } else {
                        tabDetectedMedia.remove(tabId)
                    }
                }
            }
        }
    }

    LaunchedEffect(isMediaPlaying, currentTab.id, currentTab.url, currentTab.title) {
        if (isMediaPlaying && isYouTubeOrMusicHost(currentTab.url)) {
            tabManager.activeWebView?.let { wv ->
                probeActivePageMedia(wv, currentTab.id, currentTab.url)
                kotlinx.coroutines.delay(650L)
                if (tabDetectedMedia[currentTab.id] == null && activeProbeJobs[currentTab.id]?.isActive != true) {
                    probeActivePageMedia(wv, currentTab.id, currentTab.url)
                }
            }
        }
    }

    fun setDarkPremium(enabled: Boolean) {
        darkPremiumMode = enabled
        adBlockRuntime.setDarkModeEnabled(enabled)
        uiPrefs.edit().putBoolean(KEY_DARK_PREMIUM, enabled).apply()
        activity.setTheme(
            if (enabled) android.R.style.Theme_Material_NoActionBar
            else android.R.style.Theme_Material_Light_NoActionBar
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
                    if (enabled) UiModeManager.MODE_NIGHT_YES else UiModeManager.MODE_NIGHT_NO
                )
            } catch (_: Throwable) {
                // Ignore
            }
        }
        tabManager.activeWebView?.let { wv ->
            applyDarkPremiumMode(wv, enabled)
            if (!currentTab.isNewTab) {
                tabInstallers[currentTab.id]?.prepareDocumentStart(currentTab.url)
            }
        }
    }

    fun createTabWebView(tab: BrowserTab): WebView {
        var createdRef: WebView? = null
        val wv = createYouTubeWebView(
            context = context,
            fullscreenVideoController = fullscreenController,
            adBlockRuntime = adBlockRuntime,
            requestPipeline = requestPipeline,
            isPrivate = tab.isPrivate,
            darkPremiumMode = darkPremiumMode,
            desktopMode = desktopMode,
            onInstallerCreated = { installer ->
                tabInstallers[tab.id] = installer
            },
            onPageStarted = { url ->
                tabDetectedMedia.remove(tab.id)
                if (tabManager.activeTab.id == tab.id) {
                    viewportSettlement.cancelPending()
                }
                tabManager.updateTabState(
                    tabId = tab.id,
                    url = url,
                    canGoBack = createdRef?.canGoBack() == true,
                    canGoForward = createdRef?.canGoForward() == true,
                    isLoading = true
                )
                if (tabManager.activeTab.id == tab.id) {
                    progress = 0
                    isLoading = true
                    loadError = null
                }
            },
            onUrlChanged = { url ->
                // Passive SPA navigation update: never triggers WebView.loadUrl()
                tabManager.updateTabState(
                    tabId = tab.id,
                    url = url,
                    canGoBack = createdRef?.canGoBack() == true,
                    canGoForward = createdRef?.canGoForward() == true
                )
                videoSizeController.applyTo(createdRef)
                createdRef?.let { view ->
                    probeActivePageMedia(view, tab.id, url)
                }
            },
            onProgressChanged = { value ->
                if (value >= 100) tabManager.updateTabState(tab.id, isLoading = false)
                if (tabManager.activeTab.id == tab.id) {
                    progress = value
                    if (value >= 100) isLoading = false
                }
            },
            onPageFinished = { url ->
                tabManager.updateTabState(
                    tabId = tab.id,
                    url = url,
                    title = createdRef?.title?.takeIf { it.isNotBlank() },
                    canGoBack = createdRef?.canGoBack() == true,
                    canGoForward = createdRef?.canGoForward() == true,
                    isLoading = false
                )
                if (tabManager.activeTab.id == tab.id) {
                    progress = 100
                    isLoading = false
                    createdRef?.postDelayed({
                        if (tabManager.activeTab.id == tab.id) {
                            tabManager.captureActiveThumbnail(activity.window)
                        }
                    }, 250L)
                }
                createdRef?.let { view ->
                    applyDarkPremiumMode(view, darkPremiumMode)
                    fullscreenController.detectVideoAspectRatio(view)
                    videoSizeController.applyTo(view)
                    if (!desktopMode && view.scrollX != 0) {
                        view.scrollTo(0, view.scrollY)
                    }
                    probeActivePageMedia(view, tab.id, url)
                }
            },
            onMainFrameError = { message ->
                tabManager.updateTabState(tab.id, isLoading = false)
                if (tabManager.activeTab.id == tab.id) {
                    isLoading = false
                    loadError = message
                }
            },
            onRecordHistory = { url, title ->
                if (!tab.isPrivate) {
                    historyRepository.recordVisit(url, title)
                }
            },
            onViewportWidthChanged = { view ->
                if (!isInPipMode && !fullscreenController.isFullscreen) {
                    viewportSettlement.scheduleSettledCheck(
                        webView = view,
                        desktopMode = desktopMode,
                        isDestroyed = { isScreenDisposed },
                        videoSizeController = videoSizeController,
                        alreadyResized = true
                    )
                }
            },
            downloadEngine = downloadEngine,
            onDownloadStarted = { message ->
                coroutineScope.launch { snackbarHostState.showSnackbar(message) }
            },
            onLongPressTarget = { target ->
                longPressTarget = target
            }
        )
        createdRef = wv
        return wv
    }

    // Explicit user-initiated navigation (never called from passive SPA updates)
    fun openTarget(rawInput: String) {
        val target = resolveAddress(rawInput, selectedSearchEngine)
        val tab = tabManager.activeTab
        viewportSettlement.cancelPending()
        loadError = null
        isLoading = true
        progress = 0
        tabManager.updateTabState(tabId = tab.id, url = target)
        val wv = tabManager.getOrCreateWebView(tab, ::createTabWebView)
        tabInstallers[tab.id]?.prepareDocumentStart(target)
        wv.loadUrl(target)
        keyboardController?.hide()
    }

    fun openInNewTab(rawUrl: String = "", isPrivate: Boolean = false) {
        val normalized = if (rawUrl.isBlank()) "" else resolveAddress(rawUrl)
        val newTab = tabManager.openNewTab(
            isPrivate = isPrivate,
            initialUrl = normalized,
            factory = if (normalized.isBlank()) null else ::createTabWebView
        )
        loadError = null
        isLoading = !newTab.isNewTab
        if (!newTab.isNewTab) {
            tabInstallers[newTab.id]?.prepareDocumentStart(normalized)
        }
    }

    fun returnToNewTab() {
        val tab = tabManager.activeTab
        viewportSettlement.cancelPending()
        tabInstallers.remove(tab.id)?.close()
        tabManager.resetTabToNewTab(tab.id)
        isLoading = false
        loadError = null
    }

    fun toggleCurrentBookmark() {
        if (currentTab.isNewTab) return
        val url = currentTab.url
        val title = currentTab.title
        val added = bookmarkRepository.toggleBookmark(url, title)
        coroutineScope.launch {
            val result = snackbarHostState.showSnackbar(
                message = if (added) "Bookmarked" else "Bookmark removed",
                actionLabel = "Undo",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                bookmarkRepository.toggleBookmark(url, title)
            }
        }
    }

    fun normalizeViewportAfterTransition(webView: WebView) {
        viewportSettlement.scheduleSettledCheck(
            webView = webView,
            desktopMode = desktopMode,
            isDestroyed = { isScreenDisposed },
            videoSizeController = videoSizeController
        )
    }

    var wasExpandedMediaOrLandscape by remember { mutableStateOf(false) }

    SideEffect {
        val controller = WindowInsetsControllerCompat(activity.window, activity.window.decorView)
        val useLightSystemIcons = !darkPremiumMode && !currentTab.isPrivate
        controller.isAppearanceLightStatusBars = useLightSystemIcons
        controller.isAppearanceLightNavigationBars = useLightSystemIcons
        if (!fullscreenController.isFullscreen && !isInPipMode) {
            if (immersiveVideoMode || (isLandscape && !currentTab.isNewTab)) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(fullscreenController) {
        fullscreenController.onFullscreenExited = { wv ->
            (wv ?: tabManager.activeWebView)?.let(::normalizeViewportAfterTransition)
        }
    }

    LaunchedEffect(isInPipMode) {
        if (isInPipMode) {
            if (fullscreenController.isFullscreen) {
                fullscreenController.hideCustomView()
            }
            tabManager.activeWebView?.scrollTo(0, 0)
        }
    }

    LaunchedEffect(fullscreenController.isFullscreen, isInPipMode, isLandscape) {
        val inExpandedOrRotated = fullscreenController.isFullscreen || isInPipMode || isLandscape
        if (wasExpandedMediaOrLandscape && !inExpandedOrRotated && !currentTab.isNewTab) {
            tabManager.activeWebView?.let(::normalizeViewportAfterTransition)
        }
        wasExpandedMediaOrLandscape = inExpandedOrRotated
    }

    LaunchedEffect(adBlockRuntime, darkPremiumMode) {
        adBlockRuntime.setDarkModeEnabled(darkPremiumMode)
        adBlockRuntime.start()
        fullscreenController.syncFromConfig(videoSizeController.config.value)
    }

    LaunchedEffect(adBlockState.ready, adBlockState.loadedListCount) {
        val url = currentTab.url
        if (adBlockState.ready && !currentTab.isNewTab && url.isNotBlank()) {
            tabInstallers[currentTab.id]?.apply {
                prepareDocumentStart(url)
                applyCosmeticsAfterLoad(url)
            }
        }
    }

    LaunchedEffect(isMediaPlaying, adBlockState.backgroundPlayEnabled, currentTab.id, isInPipMode) {
        tabManager.updateTabState(currentTab.id, isPlaying = isMediaPlaying)
        BackgroundMediaBridge.setPlayingState(isMediaPlaying)
        val eligibleForAutoPip = shouldAutoEnterPip(
            supportsPip = true,
            backgroundPlayEnabled = adBlockState.backgroundPlayEnabled,
            isMediaPlaying = isMediaPlaying && !currentTab.isNewTab
        )
        onPipEligibilityChanged(eligibleForAutoPip)

        if (isMediaPlaying && adBlockState.backgroundPlayEnabled && !currentTab.isNewTab) {
            BackgroundMediaBridge.attachWebView(tabManager.activeWebView)
            BackgroundMediaService.start(
                context = context,
                title = BackgroundMediaBridge.currentTitle ?: currentTab.title,
                subtitle = BackgroundMediaBridge.currentHost ?: currentTab.url
            )
        } else if (
            !adBlockState.backgroundPlayEnabled ||
            (!isMediaPlaying && !isInPipMode &&
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        ) {
            BackgroundMediaService.stop(context)
        }
    }

    DisposableEffect(lifecycleOwner, adBlockRuntime, activity) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    val activeWv = tabManager.activeWebView
                    BackgroundMediaBridge.attachWebView(activeWv)
                    if (activity.isInPictureInPictureMode || adBlockRuntime.isBackgroundPlayEnabled) {
                        if (adBlockRuntime.isBackgroundPlayEnabled && !activity.isInPictureInPictureMode) {
                            activeWv?.evaluateJavascript("window.__braveoAppInBackground=true;", null)
                        }
                        return@LifecycleEventObserver
                    }
                    activeWv?.onPause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    tabManager.activeWebView?.apply {
                        evaluateJavascript("window.__braveoAppInBackground=false;", null)
                        onResume()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            BackgroundMediaService.stop(context)
        }
    }

    DisposableEffect(fullscreenController, adBlockRuntime, tabManager) {
        onDispose {
            isScreenDisposed = true
            viewportSettlement.cancelPending()
            BackgroundMediaBridge.attachWebView(null)
            fullscreenController.hideCustomView()
            tabInstallers.values.forEach { it.close() }
            tabInstallers.clear()
            tabManager.closeAllAndCleanup()
            if (braveApp == null) {
                adBlockRuntime.close()
            }
        }
    }

    LaunchedEffect(tabManager) {
        val idleHandler = MessageQueue.IdleHandler {
            if (!isScreenDisposed && tabManager.activeTab.isNewTab && tabManager.activeWebView == null) {
                tabManager.getOrCreateWebView(tabManager.activeTab) { createTabWebView(it) }
            }
            false
        }
        Looper.myQueue().addIdleHandler(idleHandler)
    }

    BackHandler(enabled = true) {
        when {
            fullscreenController.isFullscreen -> fullscreenController.hideCustomView()
            immersiveVideoMode -> immersiveVideoMode = false
            showMediaSelectionSheet -> showMediaSelectionSheet = false
            showShieldsSheet -> showShieldsSheet = false
            showVideoSheet -> showVideoSheet = false
            showTabsSheet -> showTabsSheet = false
            showBookmarksSheet -> showBookmarksSheet = false
            showHistorySheet -> showHistorySheet = false
            showMenuSheet -> showMenuSheet = false
            isYouTubeOrMusicHost(currentTab.url) && youtubeChromeExpanded -> {
                youtubeChromeExpanded = false
            }
            !currentTab.isNewTab && currentTab.canGoBack -> tabManager.activeWebView?.goBack()
            !currentTab.isNewTab -> returnToNewTab()
            else -> activity.moveTaskToBack(true)
        }
    }

    BraveTheme(darkTheme = darkPremiumMode, isPrivate = currentTab.isPrivate) {
        val palette = LocalBravePalette.current
        val totalBlockedCount = adBlockStats.blockedRequestsCount + adBlockStats.heuristicCatchesCount
        val isCurrentBookmarked = !currentTab.isNewTab && bookmarkRepository.isBookmarked(currentTab.url)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.surfaceBackground)
                .then(
                    if (shouldConsumeHorizontalDisplayCutout(isInPipMode)) {
                        Modifier.windowInsetsPadding(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                        )
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Fixed Top Header in Portrait; smoothly collapsed in Landscape/Fullscreen/PiP/YouTube Immersive
                AnimatedVisibility(
                    visible = !hideAllChrome,
                    enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
                ) {
                    val hasDetectedMediaForOmnibox = tabDetectedMedia[currentTab.id]?.isDownloadEligible == true
                    BraveOmniboxBar(
                        url = currentTab.url,
                        isHomePage = currentTab.isNewTab,
                        isPrivate = currentTab.isPrivate,
                        isLoading = isLoading,
                        progress = progress,
                        shieldsEnabled = adBlockState.enabled,
                        totalBlockedCount = totalBlockedCount,
                        requestOmniboxFocus = requestOmniboxFocus,
                        requestEmptySearchFocus = requestEmptySearchFocus,
                        hasDetectedMedia = hasDetectedMediaForOmnibox,
                        activeDownloadCount = activeDownloadCount,
                        activeDownloadProgress = activeDownloadProgress,
                        onOmniboxFocusHandled = {
                            requestOmniboxFocus = false
                            requestEmptySearchFocus = false
                        },
                        onNavigate = ::openTarget,
                        onReloadOrStopClick = {
                            if (isLoading) tabManager.activeWebView?.stopLoading()
                            else reloadActiveTab()
                        },
                        onMediaDownloadClick = {
                            val liveTitle = tabManager.activeWebView?.title?.takeIf { it.isNotBlank() }
                            if (liveTitle != null) {
                                tabDetectedMedia[currentTab.id]?.let { existing ->
                                    tabDetectedMedia[currentTab.id] = existing.copy(
                                        metadata = existing.metadata.copy(title = liveTitle)
                                    )
                                }
                            }
                            showMediaSelectionSheet = true
                        },
                        onPipClick = {
                            if (!currentTab.isNewTab) {
                                if (fullscreenController.isFullscreen) {
                                    fullscreenController.hideCustomView()
                                }
                                BackgroundMediaBridge.attachWebView(tabManager.activeWebView)
                                onRequestPip()
                            } else {
                                showVideoSheet = true
                            }
                        },
                        onShieldsClick = { showShieldsSheet = true },
                        onEditingChanged = {}
                    )
                }

                // Fixed Main Content Viewport
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            if (hideChromeForYouTubeImmersive) {
                                Modifier
                                    .statusBarsPadding()
                                    .navigationBarsPadding()
                            } else {
                                Modifier
                            }
                        )
                ) {
                    LaunchedEffect(currentTab.id, currentTab.isNewTab) {
                        if (!currentTab.isNewTab && currentTab.url.isNotBlank()) {
                            val wv = tabManager.getOrCreateWebView(currentTab, ::createTabWebView)
                            if (wv.url.isNullOrBlank()) {
                                tabInstallers[currentTab.id]?.prepareDocumentStart(currentTab.url)
                                wv.loadUrl(currentTab.url)
                            }
                        }
                        tabManager.syncVisibility()
                        BackgroundMediaBridge.attachWebView(tabManager.activeWebView)
                    }

                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { viewContext ->
                            adBlockRuntime.installServiceWorkerClient(requestPipeline)
                            PullToRefreshHost(viewContext).also { host ->
                                host.isRefreshEnabled = {
                                    !tabManager.activeTab.isNewTab &&
                                        !fullscreenController.isFullscreen &&
                                        !isInPipMode
                                }
                                host.activeWebViewProvider = { tabManager.activeWebView }
                                host.onRefreshTriggered = {
                                    reloadActiveTab()
                                }
                                tabManager.attachHost(host)
                            }
                        },
                        update = { host ->
                            host.setRefreshing(isLoading)
                        }
                    )

                    if (isLoading && !currentTab.isNewTab) {
                        val infiniteTransition = rememberInfiniteTransition(label = "starLoader")
                        val spinAngle by infiniteTransition.animateFloat(
                            initialValue = 0f,
                            targetValue = 360f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(durationMillis = 1400, easing = LinearEasing),
                                repeatMode = RepeatMode.Restart
                            ),
                            label = "starSpinAngle"
                        )
                        val starColor = palette.accentPrimary
                        Canvas(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 10.dp)
                                .size(26.dp)
                        ) {
                            val points = 12
                            val outerRadius = size.minDimension / 2f
                            val innerRadius = outerRadius * 0.55f
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val starPath = Path()
                            for (i in 0 until points * 2) {
                                val r = if (i % 2 == 0) outerRadius else innerRadius
                                val angleRad = Math.toRadians((i * (180.0 / points)) - 90.0)
                                val x = cx + (r * kotlin.math.cos(angleRad)).toFloat()
                                val y = cy + (r * kotlin.math.sin(angleRad)).toFloat()
                                if (i == 0) starPath.moveTo(x, y) else starPath.lineTo(x, y)
                            }
                            starPath.close()
                            rotate(degrees = spinAngle, pivot = center) {
                                drawPath(path = starPath, color = starColor)
                            }
                        }
                    }

                    if (currentTab.isNewTab) {
                        BraveNewTabPage(
                            isPrivate = currentTab.isPrivate,
                            stats = adBlockStats,
                            pinnedSites = pinnedSites,
                            onOpenUrl = ::openTarget,
                            onAddSite = { title, url ->
                                bookmarkRepository.addOrUpdateBookmark(
                                    title = title,
                                    url = resolveAddress(url),
                                    isPinnedTopSite = true
                                )
                            },
                            onOpenCustomize = { showMenuSheet = true }
                        )
                    } else if (loadError != null) {
                        Surface(
                            color = palette.sheetSurface,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = loadError.orEmpty(),
                                    color = palette.textPrimary,
                                    fontSize = 14.sp
                                )
                                Button(
                                    onClick = {
                                        loadError = null
                                        isLoading = true
                                        tabManager.activeWebView?.reload()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = palette.accentPrimary)
                                ) {
                                    Text("Retry", color = Color.White)
                                }
                            }
                        }
                    }

                    if (immersiveVideoMode && !fullscreenController.isFullscreen && !isInPipMode) {
                        BraveActionIcon(
                            icon = BraveIcons.FullscreenExit,
                            contentDescription = "Exit Fullscreen",
                            onClick = { immersiveVideoMode = false },
                            size = 40.dp,
                            iconSize = 18.dp,
                            shape = CircleShape,
                            containerColor = Color.Black.copy(alpha = 0.72f),
                            contentColor = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(16.dp)
                        )
                    }

                    val detectedMediaForTab = tabDetectedMedia[currentTab.id]
                    if (detectedMediaForTab?.isDownloadEligible == true && !hideChromeForMediaOrPip) {
                        BraveActionIcon(
                            icon = BraveIcons.Download,
                            contentDescription = "Download Media",
                            onClick = {
                                val liveTitle = tabManager.activeWebView?.title?.takeIf { it.isNotBlank() }
                                if (liveTitle != null) {
                                    tabDetectedMedia[currentTab.id]?.let { existing ->
                                        tabDetectedMedia[currentTab.id] = existing.copy(
                                            metadata = existing.metadata.copy(title = liveTitle)
                                        )
                                    }
                                }
                                showMediaSelectionSheet = true
                            },
                            active = true,
                            size = 42.dp,
                            iconSize = 20.dp,
                            shape = CircleShape,
                            containerColor = palette.accentPrimary.copy(alpha = 0.92f),
                            activeContainerColor = palette.accentPrimary,
                            contentColor = Color.White,
                            activeContentColor = Color.White,
                            progress = activeDownloadProgress,
                            indeterminateProgress = activeDownloadCount > 0 && activeDownloadProgress == null,
                            badgeCount = if (activeDownloadCount > 0) activeDownloadCount else null,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(14.dp)
                        )
                    }

                    val isYouTubeOrMusicDomain by remember {
                        derivedStateOf {
                            isYouTubeOrMusicHost(currentTab.url) && !currentTab.isNewTab
                        }
                    }
                    if (isYouTubeOrMusicDomain && !hideChromeForMediaOrPip) {
                        ImmersiveTogglePill(
                            isImmersiveHidden = hideChromeForYouTubeImmersive,
                            onToggleImmersive = {
                                youtubeChromeExpanded = hideChromeForYouTubeImmersive
                            }
                        )
                    }
                }

                // Fixed 46.dp Bottom Footer in Portrait; smoothly collapsed in Landscape/Fullscreen/PiP/YouTube Immersive
                AnimatedVisibility(
                    visible = !hideAllChrome,
                    enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
                ) {
                    BraveBottomBar(
                        isBookmarked = isCurrentBookmarked,
                        tabCount = PrivateSessionIsolator.isolatedTabCount(tabs, currentTab.isPrivate),
                        canGoBack = currentTab.canGoBack,
                        canGoForward = currentTab.canGoForward,
                        activeDownloadCount = activeDownloadCount,
                        onBackClick = { tabManager.activeWebView?.goBack() },
                        onForwardClick = { tabManager.activeWebView?.goForward() },
                        onHomeClick = ::returnToNewTab,
                        onBookmarkClick = ::toggleCurrentBookmark,
                        onBookmarkLongClick = { showBookmarksSheet = true },
                        onSearchClick = { requestEmptySearchFocus = true },
                        onTabsClick = {
                            tabManager.captureActiveThumbnail(activity.window)
                            showTabsSheet = true
                        },
                        onDownloadsClick = { showDownloadsSheet = true },
                        onMenuClick = { showMenuSheet = true }
                    )
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 54.dp)
            )
        }

        if (showShieldsSheet) {
            BraveShieldsSheet(
                currentUrl = currentTab.url,
                uiState = adBlockState,
                stats = adBlockStats,
                onToggleShields = { enabled ->
                    adBlockRuntime.setBlockingEnabled(enabled)
                    if (!currentTab.isNewTab) {
                        tabInstallers[currentTab.id]?.prepareDocumentStart(currentTab.url)
                        tabManager.activeWebView?.reload()
                    }
                },
                onSelectBlockingLevel = { level ->
                    adBlockRuntime.setBlockingLevel(level)
                    if (!currentTab.isNewTab) {
                        tabInstallers[currentTab.id]?.prepareDocumentStart(currentTab.url)
                        tabManager.activeWebView?.reload()
                    }
                },
                onToggleRedirectsAndPopups = adBlockRuntime::setRedirectAndPopupBlocking,
                onToggleStripTracking = adBlockRuntime::setTrackingParamStripping,
                onToggleBackgroundPlay = { enabled ->
                    adBlockRuntime.setBackgroundPlayEnabled(enabled)
                    if (!currentTab.isNewTab) {
                        tabInstallers[currentTab.id]?.prepareDocumentStart(currentTab.url)
                    }
                },
                onForceRefreshFilters = {
                    adBlockRuntime.refreshFilters()
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Filter lists refresh started")
                    }
                },
                onDismiss = { showShieldsSheet = false }
            )
        }

        if (showVideoSheet) {
            VideoSizeCustomizerSheet(
                config = videoSizeConfig,
                isFullscreenAvailable = !currentTab.isNewTab,
                onSelectPreset = { preset ->
                    videoSizeController.selectPreset(preset, tabManager.activeWebView)
                    fullscreenController.syncFromConfig(videoSizeController.config.value)
                },
                onScaleChange = { scale ->
                    videoSizeController.setScale(scale, tabManager.activeWebView)
                    fullscreenController.syncFromConfig(videoSizeController.config.value)
                },
                onSelectAspectRatio = { ratio ->
                    videoSizeController.setAspectRatio(ratio, tabManager.activeWebView)
                    fullscreenController.syncFromConfig(videoSizeController.config.value)
                },
                onPinchZoomToggle = { enabled -> videoSizeController.setPinchZoomEnabled(enabled, tabManager.activeWebView) },
                onEnterTrueFullscreen = {
                    fullscreenController.syncFromConfig(videoSizeController.config.value)
                    videoSizeController.requestVideoFullscreen(tabManager.activeWebView) {
                        immersiveVideoMode = true
                    }
                },
                onReset = {
                    immersiveVideoMode = false
                    videoSizeController.reset(tabManager.activeWebView)
                    fullscreenController.resetToDefault()
                },
                onDismiss = { showVideoSheet = false }
            )
        }

        if (showTabsSheet) {
            BraveTabsSheet(
                tabs = tabs,
                activeTabId = activeTabId,
                initialPrivateFilter = currentTab.isPrivate,
                onSelectTab = { tabId ->
                    loadError = null
                    isLoading = false
                    tabManager.switchToTab(tabId, ::createTabWebView)
                    showTabsSheet = false
                },
                onCloseTab = { tabId ->
                    tabInstallers.remove(tabId)?.close()
                    tabManager.closeTab(tabId)
                },
                onNewTab = { isPrivate ->
                    openInNewTab(isPrivate = isPrivate)
                    showTabsSheet = false
                },
                onCloseAll = { isPrivate ->
                    tabs.filter { it.isPrivate == isPrivate }.forEach { t ->
                        tabInstallers.remove(t.id)?.close()
                    }
                    tabManager.closeAllTabs(isPrivate)
                },
                onDismiss = { showTabsSheet = false }
            )
        }

        if (showBookmarksSheet) {
            BraveBookmarksSheet(
                bookmarks = bookmarks,
                onOpenInCurrentTab = ::openTarget,
                onOpenInNewTab = { url -> openInNewTab(url, isPrivate = false) },
                onOpenInPrivateTab = { url -> openInNewTab(url, isPrivate = true) },
                onTogglePinTopSite = bookmarkRepository::togglePinTopSite,
                onEditBookmark = { id, title, url ->
                    bookmarkRepository.addOrUpdateBookmark(
                        title = title,
                        url = resolveAddress(url),
                        id = id
                    )
                },
                onDeleteBookmark = bookmarkRepository::removeBookmark,
                onDismiss = { showBookmarksSheet = false }
            )
        }

        if (showHistorySheet) {
            BraveHistorySheet(
                history = historyEntries,
                onOpenUrl = ::openTarget,
                onClearHistory = historyRepository::clearHistory,
                onDismiss = { showHistorySheet = false }
            )
        }

        if (showDownloadsSheet) {
            BraveDownloadsSheet(
                downloads = downloads,
                onOpenItem = { item ->
                    val uriStr = item.localUri ?: return@BraveDownloadsSheet
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(uriStr), item.mimeType)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(intent)
                    }.onFailure {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("No app found to open ${item.fileName}")
                        }
                    }
                },
                onCancelItem = { id ->
                    downloadEngine.cancel(id)
                    coroutineScope.launch { MediaDownloadCoordinator.cancel(context, id) }
                },
                onRetryItem = { id ->
                    coroutineScope.launch {
                        if (MediaDownloadCoordinator.isAdaptiveDownload(context, id)) {
                            MediaDownloadCoordinator.retry(context, id)
                        } else {
                            downloadEngine.retry(id)
                        }
                    }
                },
                onDeleteItem = { id -> downloadEngine.delete(id, deleteLocalFile = true) },
                onPauseItem = { id ->
                    coroutineScope.launch { MediaDownloadCoordinator.pause(context, id) }
                },
                onResumeItem = { id ->
                    coroutineScope.launch {
                        if (MediaDownloadCoordinator.isAdaptiveDownload(context, id)) {
                            MediaDownloadCoordinator.resume(context, id)
                        } else {
                            downloadRepository.resume(id)?.let { downloadEngine.retry(it.id) }
                        }
                    }
                },
                onShareItem = { item ->
                    val uriStr = item.localUri ?: return@BraveDownloadsSheet
                    runCatching {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = item.mimeType
                            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, item.fileName))
                    }.onFailure {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Could not share ${item.fileName}")
                        }
                    }
                },
                onDismiss = { showDownloadsSheet = false }
            )
        }

        if (showMediaSelectionSheet) {
            val activeDetection = tabDetectedMedia[currentTab.id]
            val catalog = remember(activeDetection) {
                activeDetection?.let { qualityBuilder.build(it) }
            }
            if (activeDetection != null && catalog != null && catalog.hasOptions) {
                MediaDownloadSheet(
                    detectionResult = activeDetection,
                    catalog = catalog,
                    onSelectOption = { option ->
                        showMediaSelectionSheet = false
                        val ytSource = activeDetection.source as? MediaSource.YouTube
                        if (ytSource != null || option.requiresMuxing) {
                            val primaryFormat = option.videoFormat ?: option.audioFormat
                            val titleBase = activeDetection.metadata.title?.takeIf { it.isNotBlank() }
                                ?: ytSource?.videoId
                                ?: "braveo_media"
                            val ext = option.container ?: if (option.isAudioOnly) "m4a" else "mp4"
                            coroutineScope.launch {
                                val selectedUrl = if (option.isAudioOnly) {
                                    option.audioFormat?.url
                                } else {
                                    option.videoFormat?.url
                                }
                                val resolvedFallback = if (selectedUrl.isNullOrBlank() && ytSource != null) {
                                    youTubeStreamResolver.resolveStream(ytSource.videoId)
                                } else {
                                    null
                                }
                                val videoUrl = selectedUrl
                                    ?: (if (option.isAudioOnly) resolvedFallback?.audioUrl else resolvedFallback?.videoUrl)
                                    ?: return@launch
                                val audioUrl = if (!option.isAudioOnly && option.requiresMuxing) {
                                    option.audioFormat?.url ?: resolvedFallback?.audioUrl
                                } else {
                                    null
                                }
                                MediaDownloadCoordinator.enqueue(
                                    context = context,
                                    request = AdaptiveDownloadRequest(
                                        fileName = "${titleBase}_${option.label}.$ext",
                                        videoUrl = videoUrl,
                                        mimeType = primaryFormat?.mimeType ?: if (option.isAudioOnly) "audio/mp4" else "video/mp4",
                                        audioUrl = audioUrl,
                                        audioMimeType = option.audioFormat?.mimeType,
                                        qualityLabel = option.label,
                                        totalBytes = option.estimatedBytes,
                                        videoId = ytSource?.videoId,
                                        clientName = resolvedFallback?.client?.clientName ?: ytSource?.client?.clientName,
                                        videoItag = option.videoFormat?.itag,
                                        audioItag = option.audioFormat?.itag
                                    )
                                )
                                snackbarHostState.showSnackbar("Downloading ${titleBase}_${option.label}.$ext")
                            }
                        } else {
                            val res = mediaOrchestrator.enqueueOption(
                                detection = activeDetection,
                                option = option,
                                userAgent = tabManager.activeWebView?.settings?.userAgentString
                            )
                            coroutineScope.launch {
                                when (res) {
                                    is EnqueueMediaResult.Enqueued -> {
                                        val msg = if (res.deduplicated) {
                                            "Already downloading ${res.item.fileName}"
                                        } else {
                                            "Downloading ${res.item.fileName}"
                                        }
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                    is EnqueueMediaResult.Rejected -> {
                                        snackbarHostState.showSnackbar(res.reason)
                                    }
                                }
                            }
                        }
                    },
                    onDismiss = { showMediaSelectionSheet = false }
                )
            } else {
                showMediaSelectionSheet = false
            }
        }

        longPressTarget?.let { target ->
            BraveLongPressActionSheet(
                target = target,
                onDownloadImage = { imgUrl ->
                    downloadEngine.enqueueHttpDownload(imgUrl)
                    coroutineScope.launch { snackbarHostState.showSnackbar("Downloading image…") }
                },
                onDownloadLink = { linkUrl ->
                    downloadEngine.enqueueHttpDownload(linkUrl)
                    coroutineScope.launch { snackbarHostState.showSnackbar("Downloading link…") }
                },
                onOpenInNewTab = { url -> openInNewTab(url, isPrivate = currentTab.isPrivate) },
                onCopyLink = { link ->
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("URL", link))
                    coroutineScope.launch { snackbarHostState.showSnackbar("Link copied") }
                },
                onDismiss = { longPressTarget = null }
            )
        }

        if (showMenuSheet) {
            BraveMenuSheet(
                isHomePage = currentTab.isNewTab,
                canGoBack = currentTab.canGoBack,
                canGoForward = currentTab.canGoForward,
                darkPremiumMode = darkPremiumMode,
                backgroundPlayEnabled = adBlockState.backgroundPlayEnabled,
                desktopMode = desktopMode,
                videoBadgeLabel = videoSizeConfig.badgeLabel,
                activeDownloadCount = activeDownloadCount,
                vpnConnected = vpnState is VpnConnectionState.Connected,
                selectedSearchEngine = selectedSearchEngine,
                onSelectSearchEngine = { engine ->
                    selectedSearchEngine = engine
                    uiPrefs.edit().putString(KEY_SEARCH_ENGINE, engine.key).apply()
                },
                onOpenVpn = {
                    vpnManager.refreshServersAndMeasureLatency()
                    showVpnSheet = true
                },
                onBack = { tabManager.activeWebView?.goBack() },
                onForward = { tabManager.activeWebView?.goForward() },
                onReload = { reloadActiveTab() },
                onNewTab = { openInNewTab(isPrivate = false) },
                onNewPrivateTab = { openInNewTab(isPrivate = true) },
                onOpenBookmarks = { showBookmarksSheet = true },
                onOpenHistory = { showHistorySheet = true },
                onOpenDownloads = { showDownloadsSheet = true },
                onOpenVideoSize = { showVideoSheet = true },
                onEnterPip = {
                    if (fullscreenController.isFullscreen) {
                        fullscreenController.hideCustomView()
                    }
                    BackgroundMediaBridge.attachWebView(tabManager.activeWebView)
                    onRequestPip()
                },
                onToggleDarkPremium = ::setDarkPremium,
                onToggleBackgroundPlay = { enabled ->
                    adBlockRuntime.setBackgroundPlayEnabled(enabled)
                    if (!currentTab.isNewTab) {
                        tabInstallers[currentTab.id]?.prepareDocumentStart(currentTab.url)
                    }
                },
                onToggleDesktopMode = { enabled ->
                    desktopMode = enabled
                    showMenuSheet = false
                    tabManager.activeWebView?.let { wv ->
                        wv.scrollTo(0, 0)
                        applyDesktopMode(wv, context, enabled)
                        if (!currentTab.isNewTab) {
                            wv.stopLoading()
                            val target = resolveDesktopToggleUrl(currentTab.url, enabled)
                            tabInstallers[currentTab.id]?.prepareDocumentStart(target)
                            isLoading = true
                            wv.loadUrl(target)
                        }
                    }
                },
                onDismiss = { showMenuSheet = false }
            )
        }

        if (showVpnSheet) {
            BraveVpnSheet(
                connectionState = vpnState,
                servers = vpnServers,
                selectedServer = vpnSelectedServer,
                routingConfig = vpnRoutingConfig,
                publicKeyPreview = vpnManager.currentPublicKeyPreview(),
                diagnosticSnapshot = vpnDiagnostics,
                healthState = vpnHealthState,
                importedProfile = vpnImportedProfile,
                speedTestResult = vpnSpeedTestResult,
                onImportConf = { raw, name -> vpnManager.importWireGuardConfig(raw, name) },
                onClearImportedConf = { vpnManager.clearImportedConfig() },
                onConnectFastest = { requestVpnConnect(null) },
                onSelectServer = { node ->
                    vpnManager.selectServer(node)
                    requestVpnConnect(node)
                },
                onDisconnect = { vpnManager.disconnectAsync() },
                onRoutingModeChange = { mode -> vpnManager.setRoutingMode(mode) },
                onToggleIpv6Endpoint = { enabled -> vpnManager.setUseIpv6Endpoint(enabled) },
                onRotateKeys = { vpnManager.rotateDeviceKeys() },
                onRefreshLatency = { vpnManager.refreshServersAndMeasureLatency() },
                onRunSpeedTest = { vpnManager.runSpeedTest() },
                onCancelSpeedTest = { vpnManager.cancelSpeedTest() },
                onDismiss = { showVpnSheet = false }
            )
        }
    }
}

internal fun resolveAddress(
    input: String,
    searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO
): String {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return YOUTUBE_HOME_URL
    if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        return trimmed
    }
    if (!trimmed.contains(' ') && trimmed.contains('.')) {
        return "https://$trimmed"
    }
    return searchEngine.buildSearchUrl(trimmed)
}

internal fun shouldConsumeHorizontalDisplayCutout(isInPipMode: Boolean): Boolean = !isInPipMode

internal fun isYouTubeOrMusicHost(url: String): Boolean {
    if (url.isBlank() || url == "about:blank") return false
    val host = runCatching { URI(url).host?.lowercase()?.trimEnd('.') }.getOrNull() ?: return false
    return host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be"
}

internal fun shouldHideChromeForYouTubeImmersive(
    url: String,
    isNewTab: Boolean,
    immersiveEnabled: Boolean,
    chromeExpanded: Boolean,
    hideChromeForMediaOrPip: Boolean
): Boolean = immersiveEnabled &&
    !chromeExpanded &&
    !isNewTab &&
    !hideChromeForMediaOrPip &&
    isYouTubeOrMusicHost(url)
