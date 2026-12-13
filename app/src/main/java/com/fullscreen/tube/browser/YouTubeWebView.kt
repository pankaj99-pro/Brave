package com.fullscreen.tube.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebSettings

fun createYouTubeWebView(
    context: Context,
    fullscreenVideoController: FullscreenVideoController,
    adBlockRuntime: AdBlockRuntime,
    requestPipeline: RequestPipeline,
    onInstallerCreated: (AdBlockInstaller) -> Unit,
    onPageStarted: (String) -> Unit,
    onUrlChanged: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onPageFinished: (String) -> Unit,
    onMainFrameError: (String) -> Unit
): WebView {
    return WebView(context).apply {
        val youtubeWebView = this

        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            safeBrowsingEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            mediaPlaybackRequiresUserGesture = true
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(youtubeWebView, false)

        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                onProgressChanged(newProgress)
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
        val installer = AdBlockInstaller(this, adBlockRuntime)
        onInstallerCreated(installer)
        webViewClient = BraveOWebViewClient(
            runtime = adBlockRuntime,
            requestPipeline = requestPipeline,
            installer = installer,
            onPageStarted = onPageStarted,
            onUrlChanged = onUrlChanged,
            onPageFinished = onPageFinished,
            onMainFrameError = onMainFrameError
        )
    }
}
