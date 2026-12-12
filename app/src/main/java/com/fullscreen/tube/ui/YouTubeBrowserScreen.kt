package com.fullscreen.tube.ui

import android.net.Uri
import android.view.MotionEvent
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.fullscreen.tube.R
import com.fullscreen.tube.browser.FullscreenVideoController
import com.fullscreen.tube.browser.VideoDisplayMode
import com.fullscreen.tube.browser.createYouTubeWebView
import kotlinx.coroutines.delay

private const val YOUTUBE_HOME_URL = "https://m.youtube.com/"
private const val BRAVE_SEARCH_URL = "https://search.brave.com/search?q="
private const val BROWSER_CHROME_HIDE_DELAY_MS = 4_000L

private val BravePurple = Color(0xFF5B35D5)
private val AppBackground = Color(0xFFF6F6FA)
private val PrimaryText = Color(0xFF22212A)
private val SecondaryText = Color(0xFF777681)

@Composable
fun YouTubeBrowserScreen() {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val keyboardController = LocalSoftwareKeyboardController.current
    val fullscreenController = remember(activity) { FullscreenVideoController(activity) }
    val webViewState = remember { mutableStateOf<WebView?>(null) }
    var webView by webViewState
    var address by remember { mutableStateOf(YOUTUBE_HOME_URL) }
    var progress by remember { mutableStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var hasLoadedPage by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var showVideoModes by remember { mutableStateOf(false) }
    var showBrowserMenu by remember { mutableStateOf(false) }
    var showBrowserChrome by remember { mutableStateOf(true) }
    var isAddressEditing by remember { mutableStateOf(false) }
    var browserChromeInteraction by remember { mutableIntStateOf(0) }

    fun revealBrowserChrome() {
        showBrowserChrome = true
        browserChromeInteraction++
    }

    fun navigateToAddress() {
        val target = resolveAddress(address)
        address = target
        loadError = null
        isLoading = true
        isAddressEditing = false
        webView?.loadUrl(target)
        keyboardController?.hide()
    }

    LaunchedEffect(
        showBrowserChrome,
        browserChromeInteraction,
        hasLoadedPage,
        showBrowserMenu,
        showVideoModes,
        isAddressEditing,
        fullscreenController.isFullscreen
    ) {
        if (
            showBrowserChrome &&
            hasLoadedPage &&
            !showBrowserMenu &&
            !showVideoModes &&
            !isAddressEditing &&
            !fullscreenController.isFullscreen
        ) {
            delay(BROWSER_CHROME_HIDE_DELAY_MS)
            showBrowserChrome = false
        }
    }

    LaunchedEffect(fullscreenController.isFullscreen) {
        if (!fullscreenController.isFullscreen) {
            revealBrowserChrome()
        }
    }

    BackHandler(enabled = fullscreenController.isFullscreen || webView?.canGoBack() == true) {
        if (fullscreenController.isFullscreen) {
            fullscreenController.hideCustomView()
        } else {
            webView?.goBack()
        }
    }

    DisposableEffect(fullscreenController) {
        onDispose {
            fullscreenController.hideCustomView()
            webViewState.value?.let { view ->
                view.stopLoading()
                view.webChromeClient = null
                view.webViewClient = android.webkit.WebViewClient()
                view.loadUrl("about:blank")
                view.removeAllViews()
                view.destroy()
            }
        }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = BravePurple,
            onPrimary = Color.White,
            background = AppBackground,
            surface = Color.White,
            onSurface = PrimaryText,
            onBackground = PrimaryText,
            error = Color(0xFFB3261E)
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = AppBackground) {
            Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { viewContext ->
                        createYouTubeWebView(
                            context = viewContext,
                            fullscreenVideoController = fullscreenController,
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
                                    !fullscreenController.isFullscreen
                                ) {
                                    if (isAddressEditing) {
                                        isAddressEditing = false
                                        keyboardController?.hide()
                                    }
                                    revealBrowserChrome()
                                }
                                false
                            }
                            createdWebView.setOnScrollChangeListener {
                                    _, _, scrollY, _, oldScrollY ->
                                if (
                                    !fullscreenController.isFullscreen &&
                                    !isAddressEditing
                                ) {
                                    when {
                                        scrollY > oldScrollY + 8 -> showBrowserChrome = false
                                        oldScrollY > scrollY + 8 -> revealBrowserChrome()
                                    }
                                }
                            }
                            createdWebView.loadUrl(YOUTUBE_HOME_URL)
                        }
                    }
                )

                if (isLoading && !hasLoadedPage && loadError == null) {
                    InitialLoadingOverlay(progress = progress)
                }

                loadError?.let { message ->
                    BrowserError(message = message, onRetry = {
                        loadError = null
                        isLoading = true
                        webView?.reload()
                    })
                }

                if (
                    isLoading &&
                    hasLoadedPage &&
                    !showBrowserChrome &&
                    !fullscreenController.isFullscreen
                ) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0, 100) / 100f },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars),
                        color = BravePurple,
                        trackColor = AppBackground
                    )
                }

                if (showBrowserChrome && !fullscreenController.isFullscreen) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(Color.White)
                    ) {
                        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                        BraveOHeader(
                            onHome = {
                                revealBrowserChrome()
                                address = YOUTUBE_HOME_URL
                                webView?.loadUrl(YOUTUBE_HOME_URL)
                            },
                            menuExpanded = showBrowserMenu,
                            onMenuClick = {
                                revealBrowserChrome()
                                showBrowserMenu = true
                            },
                            onMenuDismiss = { showBrowserMenu = false },
                            onReload = {
                                revealBrowserChrome()
                                loadError = null
                                isLoading = true
                                webView?.reload()
                            },
                            onHideChrome = {
                                showBrowserMenu = false
                                showBrowserChrome = false
                            }
                        )

                        AddressBar(
                            address = address,
                            onAddressChange = { address = it },
                            onNavigate = ::navigateToAddress,
                            onReload = {
                                revealBrowserChrome()
                                loadError = null
                                isLoading = true
                                webView?.reload()
                            },
                            onStop = {
                                webView?.stopLoading()
                                isLoading = false
                            },
                            isLoading = isLoading,
                            onAddressFocusChanged = { isAddressEditing = it },
                            onInteraction = ::revealBrowserChrome
                        )

                        if (isLoading && hasLoadedPage) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0, 100) / 100f },
                                modifier = Modifier.fillMaxWidth(),
                                color = BravePurple,
                                trackColor = AppBackground
                            )
                        }
                    }

                    BrowserBottomBar(
                        webView = webView,
                        onHome = {
                            revealBrowserChrome()
                            address = YOUTUBE_HOME_URL
                            loadError = null
                            webView?.loadUrl(YOUTUBE_HOME_URL)
                        },
                        onVideoModes = {
                            revealBrowserChrome()
                            showVideoModes = true
                        },
                        onInteraction = ::revealBrowserChrome,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }
    }

    if (showVideoModes) {
        VideoModeDialog(
            selectedMode = fullscreenController.displayMode,
            canFill = fullscreenController.canFill,
            onSelectMode = fullscreenController::chooseDisplayMode,
            onDismiss = { showVideoModes = false }
        )
    }
}

@Composable
private fun BraveOHeader(
    onHome: () -> Unit,
    menuExpanded: Boolean,
    onMenuClick: () -> Unit,
    onMenuDismiss: () -> Unit,
    onReload: () -> Unit,
    onHideChrome: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.drawable.braveo_logo),
            contentDescription = "BraveO",
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = "BraveO",
            color = PrimaryText,
            fontSize = 19.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = onHome)
        )
        Spacer(Modifier.weight(1f))
        Box {
            TextButton(onClick = onMenuClick) {
                Text("⋮", fontSize = 24.sp, color = PrimaryText)
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = onMenuDismiss) {
                DropdownMenuItem(
                    text = { Text("Reload page") },
                    onClick = {
                        onMenuDismiss()
                        onReload()
                    }
                )
                DropdownMenuItem(
                    text = { Text("YouTube home") },
                    onClick = {
                        onMenuDismiss()
                        onHome()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Hide browser controls") },
                    onClick = {
                        onMenuDismiss()
                        onHideChrome()
                    }
                )
            }
        }
    }
}

@Composable
private fun AddressBar(
    address: String,
    onAddressChange: (String) -> Unit,
    onNavigate: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    isLoading: Boolean,
    onAddressFocusChanged: (Boolean) -> Unit,
    onInteraction: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .border(1.dp, Color(0xFFE7E6ED), RoundedCornerShape(18.dp)),
        color = Color(0xFFF4F3F8),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("◈", color = BravePurple, fontSize = 18.sp)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = address,
                onValueChange = {
                    onInteraction()
                    onAddressChange(it)
                },
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 14.dp)
                    .onFocusChanged { onAddressFocusChanged(it.isFocused) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = PrimaryText),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go
                ),
                keyboardActions = KeyboardActions(onGo = { onNavigate() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (address.isEmpty()) {
                            Text("Search or enter address", color = SecondaryText)
                        }
                        innerTextField()
                    }
                }
            )
            TextButton(
                onClick = {
                    onInteraction()
                    if (isLoading) onStop() else onReload()
                }
            ) {
                Text(if (isLoading) "×" else "↻", fontSize = 21.sp)
            }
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
            Image(
                painter = painterResource(R.drawable.braveo_logo),
                contentDescription = null,
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
            )
            CircularProgressIndicator(
                color = BravePurple,
                strokeWidth = 3.dp,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = if (progress > 0) "Loading YouTube · $progress%" else "Loading YouTube…",
                color = SecondaryText,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun BrowserError(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Page couldn't load", style = MaterialTheme.typography.titleMedium)
        Text(
            text = message,
            modifier = Modifier.padding(top = 8.dp),
            color = SecondaryText,
            style = MaterialTheme.typography.bodyMedium
        )
        Button(onClick = onRetry, modifier = Modifier.padding(top = 16.dp)) {
            Text("Try again")
        }
    }
}

@Composable
private fun BrowserBottomBar(
    webView: WebView?,
    onHome: () -> Unit,
    onVideoModes: () -> Unit,
    onInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.White,
        shadowElevation = 8.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                BrowserAction("‹", "Back", enabled = webView?.canGoBack() == true) {
                    onInteraction()
                    webView?.goBack()
                }
                BrowserAction("›", "Forward", enabled = webView?.canGoForward() == true) {
                    onInteraction()
                    webView?.goForward()
                }
                BrowserAction("⌂", "Home", onClick = onHome)
                BrowserAction("◧", "Video", onClick = onVideoModes)
            }
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

@Composable
private fun RowScope.BrowserAction(
    symbol: String,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = symbol,
            color = if (enabled) PrimaryText else Color(0xFFB7B6BE),
            fontSize = 22.sp
        )
        Text(
            text = label,
            color = if (enabled) SecondaryText else Color(0xFFB7B6BE),
            style = MaterialTheme.typography.labelSmall
        )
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
                                SecondaryText
                            } else {
                                BravePurple
                            }
                        )
                    }
                }
                Text(
                    "Fill becomes available when the page exposes the video dimensions.",
                    color = SecondaryText,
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
