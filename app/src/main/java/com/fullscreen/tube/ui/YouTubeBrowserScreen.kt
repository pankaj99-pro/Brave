package com.fullscreen.tube.ui

import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsControllerCompat
import com.fullscreen.tube.R
import com.fullscreen.tube.browser.AdBlockInstaller
import com.fullscreen.tube.browser.AdBlockRuntime
import com.fullscreen.tube.browser.FullscreenVideoController
import com.fullscreen.tube.browser.RequestPipeline
import com.fullscreen.tube.browser.VideoDisplayMode
import com.fullscreen.tube.browser.createYouTubeWebView
import kotlinx.coroutines.delay

private const val YOUTUBE_HOME_URL = "https://m.youtube.com/"
private const val BRAVE_SEARCH_URL = "https://search.brave.com/search?q="
private const val BROWSER_CONTROLS_HIDE_DELAY_MS = 4_000L

private enum class BrowserDestination {
    HOME,
    FEED,
    BROWSER
}

@Composable
fun YouTubeBrowserScreen() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val keyboardController = LocalSoftwareKeyboardController.current
    val fullscreenController = remember(activity) { FullscreenVideoController(activity) }
    val adBlockRuntime = remember(context.applicationContext) {
        AdBlockRuntime(context.applicationContext)
    }
    val requestPipeline = remember(adBlockRuntime) { RequestPipeline(adBlockRuntime) }
    val adBlockState by adBlockRuntime.state.collectAsState()

    var webView by remember { mutableStateOf<WebView?>(null) }
    var adBlockInstaller by remember { mutableStateOf<AdBlockInstaller?>(null) }
    var destination by remember { mutableStateOf(BrowserDestination.HOME) }
    var address by remember { mutableStateOf("") }
    var homeSearch by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var hasLoadedPage by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var showBrowserControls by remember { mutableStateOf(true) }
    var isAddressEditing by remember { mutableStateOf(false) }
    var showVideoModes by remember { mutableStateOf(false) }
    var showApps by remember { mutableStateOf(false) }
    var unavailableMessage by remember { mutableStateOf<String?>(null) }
    var controlsInteraction by remember { mutableIntStateOf(0) }
    var pendingNavigation by remember { mutableStateOf<String?>(null) }
    var focusSearchOnHome by remember { mutableStateOf(false) }

    fun revealBrowserControls() {
        showBrowserControls = true
        controlsInteraction++
    }

    fun openTarget(target: String) {
        address = target
        loadError = null
        isLoading = true
        progress = 0
        destination = BrowserDestination.BROWSER
        showBrowserControls = true
        controlsInteraction++
        val activeWebView = webView
        if (activeWebView == null) {
            pendingNavigation = target
        } else {
            adBlockInstaller?.prepareDocumentStart(target)
            activeWebView.loadUrl(target)
        }
        keyboardController?.hide()
    }

    fun submitHomeSearch() {
        val target = resolveAddress(homeSearch)
        openTarget(target)
    }

    fun returnHome() {
        showApps = false
        showVideoModes = false
        isAddressEditing = false
        focusSearchOnHome = false
        destination = BrowserDestination.HOME
        keyboardController?.hide()
    }

    fun returnHomeAndSearch() {
        showApps = false
        destination = BrowserDestination.HOME
        focusSearchOnHome = true
    }

    fun openSearchQuery(query: String) {
        showApps = false
        openTarget(BRAVE_SEARCH_URL + Uri.encode(query))
    }

    SideEffect {
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = destination != BrowserDestination.HOME
            isAppearanceLightNavigationBars = true
        }
    }

    LaunchedEffect(adBlockRuntime) {
        adBlockRuntime.start()
    }

    LaunchedEffect(
        destination,
        showBrowserControls,
        controlsInteraction,
        isAddressEditing,
        showApps,
        showVideoModes,
        fullscreenController.isFullscreen
    ) {
        if (
            destination == BrowserDestination.BROWSER &&
            showBrowserControls &&
            !isAddressEditing &&
            !showApps &&
            !showVideoModes &&
            !fullscreenController.isFullscreen
        ) {
            delay(BROWSER_CONTROLS_HIDE_DELAY_MS)
            showBrowserControls = false
        }
    }

    LaunchedEffect(fullscreenController.isFullscreen) {
        if (!fullscreenController.isFullscreen && destination == BrowserDestination.BROWSER) {
            revealBrowserControls()
        }
    }

    BackHandler(
        enabled = showApps ||
            showVideoModes ||
            fullscreenController.isFullscreen ||
            destination != BrowserDestination.HOME
    ) {
        when {
            fullscreenController.isFullscreen -> fullscreenController.hideCustomView()
            showApps -> showApps = false
            showVideoModes -> showVideoModes = false
            destination == BrowserDestination.FEED -> returnHome()
            destination == BrowserDestination.BROWSER && webView?.canGoBack() == true ->
                webView?.goBack()
            destination == BrowserDestination.BROWSER -> returnHome()
        }
    }

    DisposableEffect(fullscreenController, adBlockRuntime) {
        onDispose {
            fullscreenController.hideCustomView()
            adBlockInstaller?.close()
            webView?.let { view ->
                view.stopLoading()
                view.webChromeClient = null
                view.webViewClient = android.webkit.WebViewClient()
                view.loadUrl("about:blank")
                view.removeAllViews()
                view.destroy()
            }
            webView = null
            adBlockRuntime.close()
        }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = BravePurple,
            onPrimary = Color.White,
            background = BrowserCanvas,
            surface = Color.White,
            onSurface = BrowserInk,
            onBackground = BrowserInk,
            error = Color(0xFFB3261E)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(BrowserCanvas)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    adBlockRuntime.installServiceWorkerClient(requestPipeline)
                    createYouTubeWebView(
                        context = viewContext,
                        fullscreenVideoController = fullscreenController,
                        adBlockRuntime = adBlockRuntime,
                        requestPipeline = requestPipeline,
                        onInstallerCreated = { adBlockInstaller = it },
                        onPageStarted = { url ->
                            address = url
                            progress = 0
                            isLoading = true
                            loadError = null
                        },
                        onUrlChanged = { url -> address = url },
                        onProgressChanged = { value ->
                            progress = value
                            if (value >= 100) {
                                isLoading = false
                                hasLoadedPage = true
                            }
                        },
                        onPageFinished = { url ->
                            address = url
                            progress = 100
                            isLoading = false
                            hasLoadedPage = true
                            webView?.let(fullscreenController::detectVideoAspectRatio)
                        },
                        onMainFrameError = { message ->
                            isLoading = false
                            loadError = message
                        }
                    ).also { createdWebView ->
                        webView = createdWebView
                        createdWebView.setOnTouchListener { _, event ->
                            if (
                                event.actionMasked == MotionEvent.ACTION_DOWN &&
                                destination == BrowserDestination.BROWSER &&
                                showBrowserControls
                            ) {
                                controlsInteraction++
                            }
                            false
                        }
                        createdWebView.setOnScrollChangeListener {
                                _, _, scrollY, _, oldScrollY ->
                            if (
                                destination == BrowserDestination.BROWSER &&
                                !isAddressEditing &&
                                !fullscreenController.isFullscreen
                            ) {
                                when {
                                    scrollY > oldScrollY + 8 -> showBrowserControls = false
                                    oldScrollY > scrollY + 8 -> revealBrowserControls()
                                }
                            }
                        }
                        createdWebView.visibility =
                            if (destination == BrowserDestination.BROWSER) View.VISIBLE else View.INVISIBLE
                        pendingNavigation?.let { target ->
                            pendingNavigation = null
                            adBlockInstaller?.prepareDocumentStart(target)
                            createdWebView.loadUrl(target)
                        }
                    }
                },
                update = { view ->
                    view.visibility =
                        if (destination == BrowserDestination.BROWSER) View.VISIBLE else View.INVISIBLE
                }
            )

            when (destination) {
                BrowserDestination.HOME -> BrowserHomeScreen(
                    searchValue = homeSearch,
                    onSearchValueChange = { homeSearch = it },
                    onSearch = ::submitHomeSearch,
                    onOpenUrl = ::openTarget,
                    onOpenFeed = { destination = BrowserDestination.FEED },
                    onOpenApps = { showApps = true },
                    onUnavailable = { unavailableMessage = it },
                    requestSearchFocus = focusSearchOnHome,
                    onSearchFocusHandled = { focusSearchOnHome = false }
                )
                BrowserDestination.FEED -> BrowserFeedScreen(
                    onHome = ::returnHome,
                    onSearch = ::returnHomeAndSearch,
                    onOpenApps = { showApps = true },
                    onBrowseYouTube = { openTarget(YOUTUBE_HOME_URL) }
                )
                BrowserDestination.BROWSER -> {
                    if (showBrowserControls && !fullscreenController.isFullscreen) {
                        BrowserControls(
                            address = address,
                            onAddressChange = { address = it },
                            onNavigate = { openTarget(resolveAddress(address)) },
                            onAddressFocusChanged = { isAddressEditing = it },
                            isLoading = isLoading,
                            progress = progress,
                            webView = webView,
                            onHome = ::returnHome,
                            onReload = {
                                loadError = null
                                isLoading = true
                                webView?.reload()
                                revealBrowserControls()
                            },
                            onStop = {
                                webView?.stopLoading()
                                isLoading = false
                            },
                            onVideoModes = { showVideoModes = true }
                        )
                    } else if (!fullscreenController.isFullscreen) {
                        RevealBrowserControls(onClick = ::revealBrowserControls)
                    }

                    if (isLoading && !hasLoadedPage && loadError == null) {
                        InitialLoadingOverlay(progress = progress)
                    }
                    loadError?.let { message ->
                        BrowserError(
                            message = message,
                            onRetry = {
                                loadError = null
                                isLoading = true
                                webView?.reload()
                            },
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }
            }
        }
    }

    if (showApps) {
        BrowserAppsSheet(
            onDismiss = { showApps = false },
            onSearchService = ::openSearchQuery,
            blockingEnabled = adBlockState.enabled,
            filtersReady = adBlockState.ready && adBlockState.loadedListCount > 0,
            filtersUpdating = adBlockState.updating,
            filterStatus = adBlockState.statusMessage,
            loadedListCount = adBlockState.loadedListCount,
            blockedRequestCount = adBlockState.blockedRequestCount,
            onBlockingEnabledChange = { enabled ->
                adBlockRuntime.setBlockingEnabled(enabled)
                if (destination == BrowserDestination.BROWSER) {
                    adBlockInstaller?.prepareDocumentStart(address)
                    webView?.reload()
                }
            },
            onRefreshFilters = adBlockRuntime::refreshFilters
        )
    }

    if (showVideoModes) {
        VideoModeDialog(
            selectedMode = fullscreenController.displayMode,
            canFill = fullscreenController.canFill,
            onSelectMode = fullscreenController::chooseDisplayMode,
            onDismiss = { showVideoModes = false }
        )
    }

    unavailableMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { unavailableMessage = null },
            title = { Text("Not available yet") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { unavailableMessage = null }) {
                    Text("OK")
                }
            }
        )
    }
}

@Composable
private fun BrowserControls(
    address: String,
    onAddressChange: (String) -> Unit,
    onNavigate: () -> Unit,
    onAddressFocusChanged: (Boolean) -> Unit,
    isLoading: Boolean,
    progress: Int,
    webView: WebView?,
    onHome: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    onVideoModes: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.96f))
                .padding(horizontal = 12.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    color = BravePurpleLight,
                    shape = CircleShape
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            "B",
                            color = BravePurple,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.size(8.dp))
                BrowserSearchField(
                    value = address,
                    onValueChange = onAddressChange,
                    onSubmit = onNavigate,
                    modifier = Modifier.weight(1f),
                    compact = true,
                    onFocusChanged = onAddressFocusChanged
                )
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable(onClick = if (isLoading) onStop else onReload),
                    contentAlignment = Alignment.Center
                ) {
                    BrowserGlyph(
                        if (isLoading) BrowserGlyph.Close else BrowserGlyph.Reload,
                        tint = BrowserInk,
                        description = if (isLoading) "Stop loading" else "Reload page"
                    )
                }
            }
            if (isLoading) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0, 100) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 7.dp),
                    color = BravePurple,
                    trackColor = BravePurpleLight
                )
            }
        }

        Spacer(Modifier.weight(1f))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White.copy(alpha = 0.97f),
            shadowElevation = 8.dp
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrowserControlAction(
                        BrowserGlyph.Back,
                        "Back",
                        enabled = webView?.canGoBack() == true,
                        onClick = { webView?.goBack() }
                    )
                    BrowserControlAction(
                        BrowserGlyph.Forward,
                        "Forward",
                        enabled = webView?.canGoForward() == true,
                        onClick = { webView?.goForward() }
                    )
                    BrowserControlAction(BrowserGlyph.Home, "Home", onClick = onHome)
                    BrowserControlAction(
                        BrowserGlyph.Movie,
                        "Video size",
                        onClick = onVideoModes
                    )
                }
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

@Composable
private fun BrowserControlAction(
    glyph: BrowserGlyph,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val color = if (enabled) BrowserInk else Color(0xFFB7B5BF)
    Column(
        modifier = Modifier
            .size(width = 64.dp, height = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        BrowserGlyph(glyph, modifier = Modifier.size(20.dp), tint = color)
        Text(label, color = color, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun BoxScope.RevealBrowserControls(onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .statusBarsPadding()
            .padding(top = 8.dp, end = 12.dp)
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        color = Color.White.copy(alpha = 0.94f),
        shape = CircleShape,
        shadowElevation = 5.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            BrowserGlyph(
                BrowserGlyph.Apps,
                tint = BravePurple,
                description = "Show browser controls"
            )
        }
    }
}

@Composable
private fun InitialLoadingOverlay(progress: Int) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White.copy(alpha = 0.96f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            CircularProgressIndicator(
                color = BravePurple,
                strokeWidth = 3.dp,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = if (progress > 0) "Loading page · $progress%" else "Loading page…",
                color = BrowserMuted,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun BrowserError(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        color = Color.White,
        shape = RoundedCornerShape(22.dp),
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Page couldn't load", style = MaterialTheme.typography.titleMedium)
            Text(
                text = message,
                modifier = Modifier.padding(top = 8.dp),
                color = BrowserMuted,
                style = MaterialTheme.typography.bodyMedium
            )
            Button(onClick = onRetry, modifier = Modifier.padding(top = 12.dp)) {
                Text("Try again")
            }
        }
    }
}

@Composable
private fun VideoModeDialog(
    selectedMode: VideoDisplayMode,
    canFill: Boolean,
    onSelectMode: (VideoDisplayMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fullscreen video") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Choose how fullscreen video should be displayed. " +
                        "Controls appear when the website opens its fullscreen player."
                )
                VideoDisplayMode.entries.forEach { mode ->
                    TextButton(
                        onClick = { onSelectMode(mode) },
                        enabled = mode != VideoDisplayMode.FILL || canFill
                    ) {
                        Text(
                            text = if (selectedMode == mode) "✓  ${mode.label}" else mode.label,
                            color = if (mode == VideoDisplayMode.FILL && !canFill) {
                                BrowserMuted
                            } else {
                                BravePurple
                            }
                        )
                    }
                }
                Text(
                    "Fill becomes available when the page exposes the video dimensions.",
                    color = BrowserMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

private fun resolveAddress(input: String): String {
    val value = input.trim()
    if (value.isEmpty()) return YOUTUBE_HOME_URL

    val hasScheme = value.startsWith("https://", ignoreCase = true) ||
        value.startsWith("http://", ignoreCase = true)
    if (hasScheme) return value

    val looksLikeAddress = !value.contains(' ') &&
        (value == "localhost" || value.contains('.') || value.startsWith("www."))
    if (looksLikeAddress) return "https://$value"

    return BRAVE_SEARCH_URL + Uri.encode(value)
}
