package com.fullscreen.tube.browser

import android.net.http.SslError
import android.content.Context
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings

fun createYouTubeWebView(
    context: Context,
    fullscreenVideoController: FullscreenVideoController,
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
        webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                onUrlChanged(url)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                onPageStarted(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                onPageFinished(url)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    onMainFrameError("Couldn't load this page. Check your connection and try again.")
                }
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse
            ) {
                if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                    onMainFrameError("The page returned an error (${errorResponse.statusCode}).")
                }
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: SslError
            ) {
                handler.cancel()
                if (error.url == view.url) {
                    onMainFrameError("A secure connection couldn't be established.")
                }
            }
        }
    }
}
