package com.fullscreen.tube.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.fullscreen.tube.browser.download.BrowserDownloadEngine
import com.fullscreen.tube.browser.download.LongPressTarget

internal fun sanitizeWebViewUserAgent(rawUa: String): String {
    if (rawUa.isBlank()) return rawUa
    return rawUa.replace("; wv)", ")").replace("; wv;", ";")
}

internal fun resolveEffectiveWindowVisibility(
    requestedVisibility: Int,
    isBackgroundPlaybackActive: Boolean
): Int = if (requestedVisibility != View.VISIBLE && isBackgroundPlaybackActive) {
    View.VISIBLE
} else {
    requestedVisibility
}

internal class BraveWebView(
    context: Context,
    private val isBackgroundPlaybackActive: () -> Boolean,
    private val onViewportWidthChanged: ((WebView) -> Unit)? = null
) : WebView(context) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(
            resolveEffectiveWindowVisibility(visibility, isBackgroundPlaybackActive())
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw && w > 0 && oldw > 0) {
            post {
                androidx.core.view.ViewCompat.requestApplyInsets(this)
                onViewportWidthChanged?.invoke(this)
            }
        }
    }
}

internal fun mergeYouTubePrefCookie(existingCookies: String?, darkEnabled: Boolean): String? {
    if (!darkEnabled) return null
    val raw = existingCookies.orEmpty()
    val prefPair = raw.split(';')
        .map { it.trim() }
        .firstOrNull { it.startsWith("PREF=") }
    if (prefPair == null) {
        return "PREF=f6=400"
    }
    val prefValue = prefPair.removePrefix("PREF=")
    val params = prefValue.split('&').filter { it.isNotBlank() }
    if (params.any { it.startsWith("f6=") }) {
        return null
    }
    val updated = if (prefValue.isBlank()) "f6=400" else "$prefValue&f6=400"
    return "PREF=$updated"
}

internal fun ensureYouTubeDarkCookie(darkEnabled: Boolean) {
    if (!darkEnabled) return
    try {
        val cm = CookieManager.getInstance()
        val existing = cm.getCookie("https://www.youtube.com")
        val updatedPref = mergeYouTubePrefCookie(existing, darkEnabled = true) ?: return
        val cookieHeader = "$updatedPref; Domain=.youtube.com; Path=/; Secure; SameSite=Lax"
        cm.setCookie("https://www.youtube.com", cookieHeader)
        cm.setCookie("https://m.youtube.com", cookieHeader)
    } catch (_: Throwable) {
        // Ignore in JVM or restricted environments
    }
}

internal fun applyDarkPremiumMode(webView: WebView, enabled: Boolean) {
    ensureYouTubeDarkCookie(enabled)
    webView.setBackgroundColor(
        if (enabled) android.graphics.Color.parseColor("#0B0C0E")
        else android.graphics.Color.WHITE
    )
    try {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, enabled)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            @Suppress("DEPRECATION")
            WebSettingsCompat.setForceDark(
                webView.settings,
                if (enabled) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF
            )
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK_STRATEGY)) {
            @Suppress("DEPRECATION")
            WebSettingsCompat.setForceDarkStrategy(
                webView.settings,
                WebSettingsCompat.DARK_STRATEGY_PREFER_WEB_THEME_OVER_USER_AGENT_DARKENING
            )
        }
    } catch (_: Throwable) {
        // Ignore on unsupported WebView providers
    }
    val js = if (enabled) {
        buildDarkModeDocumentScript(true)
    } else {
        "(function(){var r=document.documentElement;if(r)r.style.colorScheme='';" +
            "var m=document.querySelector('meta[name=\"color-scheme\"]');if(m&&m.parentNode)m.parentNode.removeChild(m);" +
            "var s=document.getElementById('braveo-dark-scheme');if(s&&s.parentNode)s.parentNode.removeChild(s);})();"
    }
    webView.evaluateJavascript(js, null)
}

internal fun applyDesktopUserAgent(rawUa: String, desktopMode: Boolean): String {
    val sanitized = sanitizeWebViewUserAgent(rawUa)
    return if (desktopMode) {
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    } else {
        sanitized
    }
}

/**
 * Normalizes YouTube mobile/desktop hosts when toggling Desktop Site so turning
 * Desktop ON loads www.youtube.com and turning Desktop OFF settles back on m.youtube.com.
 */
internal fun resolveDesktopToggleUrl(currentUrl: String, desktopMode: Boolean): String {
    if (currentUrl.isBlank() || currentUrl == "about:blank") return currentUrl
    val parsed = runCatching { java.net.URI(currentUrl) }.getOrNull() ?: return currentUrl
    val host = parsed.host?.lowercase() ?: return currentUrl
    val newHost = when {
        desktopMode && host == "m.youtube.com" -> "www.youtube.com"
        !desktopMode && host == "www.youtube.com" -> "m.youtube.com"
        else -> return currentUrl
    }
    return java.net.URI(
        parsed.scheme,
        parsed.userInfo,
        newHost,
        parsed.port,
        parsed.rawPath,
        parsed.rawQuery,
        parsed.rawFragment,
    ).toString()
}

/**
 * Applies Desktop or Mobile User-Agent and viewport settings cleanly.
 * Always derives the mobile User-Agent from WebSettings.getDefaultUserAgent(context)
 * so toggling Desktop Site OFF never stays stuck on the overwritten desktop UA.
 */
internal fun applyDesktopMode(webView: WebView, context: Context, desktopMode: Boolean) {
    val defaultMobileUa = runCatching { WebSettings.getDefaultUserAgent(context) }
        .getOrDefault(webView.settings.userAgentString)
    webView.settings.userAgentString = applyDesktopUserAgent(defaultMobileUa, desktopMode)
    webView.settings.useWideViewPort = true
    webView.settings.loadWithOverviewMode = true
    webView.settings.setSupportZoom(true)
    webView.settings.builtInZoomControls = true
    webView.settings.displayZoomControls = false
    // Recompute WebView's scale after either viewport mode is selected.
    webView.setInitialScale(0)
    webView.requestLayout()
}

internal fun createYouTubeWebView(
    context: Context,
    fullscreenVideoController: FullscreenVideoController,
    adBlockRuntime: AdBlockRuntime,
    requestPipeline: RequestPipeline,
    isPrivate: Boolean = false,
    darkPremiumMode: Boolean = true,
    desktopMode: Boolean = false,
    onInstallerCreated: (AdBlockInstaller) -> Unit,
    onPageStarted: (String) -> Unit,
    onUrlChanged: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onPageFinished: (String) -> Unit,
    onMainFrameError: (String) -> Unit,
    onRecordHistory: (url: String, title: String?) -> Unit = { _, _ -> },
    onViewportWidthChanged: ((WebView) -> Unit)? = null,
    downloadEngine: BrowserDownloadEngine? = null,
    onDownloadStarted: ((String) -> Unit)? = null,
    onLongPressTarget: ((LongPressTarget) -> Unit)? = null
): WebView {
    return BraveWebView(
        context = context,
        isBackgroundPlaybackActive = {
            BackgroundMediaBridge.isInPip ||
                (adBlockRuntime.isBackgroundPlayEnabled && adBlockRuntime.isMediaPlaying)
        },
        onViewportWidthChanged = onViewportWidthChanged
    ).apply {
        val youtubeWebView = this
        isFocusable = true
        isFocusableInTouchMode = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        isHorizontalScrollBarEnabled = false
        setInitialScale(0)

        settings.apply {
            javaScriptEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            domStorageEnabled = !isPrivate
            databaseEnabled = !isPrivate
            @Suppress("DEPRECATION")
            saveFormData = false
            cacheMode = if (isPrivate) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            safeBrowsingEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            loadsImagesAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = applyDesktopUserAgent(userAgentString, desktopMode)
            if (WebViewFeature.isFeatureSupported(WebViewFeature.OFF_SCREEN_PRERASTER)) {
                WebSettingsCompat.setOffscreenPreRaster(this, true)
            }
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(youtubeWebView, !isPrivate)
        if (isPrivate) {
            PrivateSessionIsolator.configurePrivateWebView(youtubeWebView)
        }
        applyDarkPremiumMode(youtubeWebView, darkPremiumMode)

        val installer = AdBlockInstaller(this, adBlockRuntime)
        onInstallerCreated(installer)
        downloadEngine?.attachBlobBridge(this)
        setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            if (downloadEngine == null) return@setDownloadListener
            if (url.startsWith("blob:", ignoreCase = true)) {
                downloadEngine.triggerBlobDownload(this, url, contentDisposition, mimeType)
                onDownloadStarted?.invoke("Starting download…")
            } else {
                val item = downloadEngine.enqueueHttpDownload(
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType
                )
                if (item != null) {
                    onDownloadStarted?.invoke("Downloading ${item.fileName}")
                }
            }
        }
        if (onLongPressTarget != null) {
            setOnLongClickListener {
                val hit = hitTestResult
                val extra = hit.extra?.takeIf { it.isNotBlank() }
                when (hit.type) {
                    WebView.HitTestResult.IMAGE_TYPE -> {
                        if (extra != null) {
                            onLongPressTarget(LongPressTarget(imageUrl = extra))
                            true
                        } else {
                            false
                        }
                    }
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                        if (extra != null) {
                            onLongPressTarget(LongPressTarget(linkUrl = extra))
                            true
                        } else {
                            false
                        }
                    }
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        val msg = Handler(Looper.getMainLooper()).obtainMessage()
                        requestFocusNodeHref(msg)
                        val href = msg.data?.getString("url")?.takeIf { it.isNotBlank() }
                        val imgSrc = msg.data?.getString("src")?.takeIf { it.isNotBlank() } ?: extra
                        if (href != null || imgSrc != null) {
                            onLongPressTarget(LongPressTarget(imageUrl = imgSrc, linkUrl = href))
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
        }
        addJavascriptInterface(
            YouTubeSignalBridge(
                onSignal = { reason, suspectUrl ->
                    adBlockRuntime.onAdSlipDetected(reason, suspectUrl)
                },
                onMediaStateChanged = { playing, title, artist, thumbnailUrl, durationMs, positionMs ->
                    adBlockRuntime.setMediaPlaying(playing)
                    BackgroundMediaBridge.setPlayingState(playing)
                    BackgroundMediaBridge.updateRichMetadata(
                        title = title,
                        artist = artist,
                        thumbnailUrl = thumbnailUrl,
                        durationMs = durationMs,
                        positionMs = positionMs
                    )
                },
                onVideoDimensionsChanged = { width, height ->
                    BackgroundMediaBridge.updateVideoDimensions(width, height)
                }
            ),
            "__braveoSignal"
        )

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                onProgressChanged(newProgress)
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (adBlockRuntime.isRedirectAndPopupBlockingEnabled && (!isUserGesture || resultMsg == null)) {
                    adBlockRuntime.recordBlockedRequest()
                    return false
                }
                if (resultMsg == null) return false
                val hitExtra = view.hitTestResult.extra
                if (
                    adBlockRuntime.isRedirectAndPopupBlockingEnabled &&
                    hitExtra != null &&
                    (hitExtra.startsWith("http://", ignoreCase = true) ||
                        hitExtra.startsWith("https://", ignoreCase = true)) &&
                    adBlockRuntime.shouldBlockNavigation(hitExtra, adBlockRuntime.currentPageUrl)
                ) {
                    adBlockRuntime.recordBlockedRequest()
                    return false
                }

                val transportView = WebView(view.context)
                transportView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        popupView: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        val targetUrl = request.url.toString()
                        val sourceUrl = adBlockRuntime.currentPageUrl
                        if (
                            adBlockRuntime.isRedirectAndPopupBlockingEnabled &&
                            (isBlockedExternalRedirect(targetUrl, isUserGesture) ||
                                adBlockRuntime.shouldBlockNavigation(targetUrl, sourceUrl))
                        ) {
                            adBlockRuntime.recordBlockedRequest()
                        } else {
                            val cleaned = if (adBlockRuntime.isTrackingParamStrippingEnabled) {
                                stripTrackingParams(targetUrl, sourceUrl)
                            } else {
                                targetUrl
                            }
                            adBlockRuntime.setActivePage(cleaned)
                            installer.prepareDocumentStart(cleaned)
                            view.loadUrl(cleaned)
                        }
                        popupView.destroy()
                        return true
                    }
                }
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: run {
                    transportView.destroy()
                    return false
                }
                transport.webView = transportView
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowCustomView(
                view: android.view.View,
                callback: CustomViewCallback
            ) {
                fullscreenVideoController.showCustomView(view, callback, this@apply)
            }

            override fun onHideCustomView() {
                fullscreenVideoController.hideCustomView()
            }
        }
        webViewClient = BraveOWebViewClient(
            runtime = adBlockRuntime,
            requestPipeline = requestPipeline,
            installer = installer,
            isPrivate = isPrivate,
            onPageStarted = onPageStarted,
            onUrlChanged = onUrlChanged,
            onPageFinished = onPageFinished,
            onMainFrameError = onMainFrameError,
            onRecordHistory = onRecordHistory
        )
    }
}
