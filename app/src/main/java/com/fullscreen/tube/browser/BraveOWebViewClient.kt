package com.fullscreen.tube.browser

import android.graphics.Bitmap
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.util.Log

internal class BraveOWebViewClient(
    private val runtime: AdBlockRuntime,
    private val requestPipeline: RequestPipeline,
    private val installer: AdBlockInstaller,
    private val isPrivate: Boolean = false,
    private val onPageStarted: (String) -> Unit,
    private val onUrlChanged: (String) -> Unit,
    private val onPageFinished: (String) -> Unit,
    private val onMainFrameError: (String) -> Unit,
    private val onRecordHistory: (url: String, title: String?) -> Unit = { _, _ -> }
) : WebViewClient() {
    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest
    ): WebResourceResponse? {
        val url = request.url.toString()
        val headers = request.requestHeaders
        val source = chooseSource(
            referer = headers.header("referer"),
            tabUrl = runtime.currentPageUrl,
            origin = headers.header("origin")
        )
        return requestPipeline.intercept(
            url = url,
            source = source,
            type = classifyRequest(url, headers, request.isForMainFrame),
            isMainFrame = request.isForMainFrame
        )
    }

    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest
    ): Boolean {
        val target = request.url.toString()
        if (runtime.isRedirectAndPopupBlockingEnabled && isBlockedExternalRedirect(target, request.hasGesture())) {
            runtime.recordBlockedRequest()
            return true
        }
        if (request.isForMainFrame) {
            val sourceUrl = runtime.currentPageUrl
            if (runtime.isRedirectAndPopupBlockingEnabled && runtime.shouldBlockNavigation(target, sourceUrl)) {
                runtime.recordBlockedRequest()
                return true
            }
            val cleaned = if (runtime.isTrackingParamStrippingEnabled) {
                stripTrackingParams(target, sourceUrl)
            } else {
                target
            }
            if (cleaned != target) {
                runtime.setActivePage(cleaned)
                installer.prepareDocumentStart(cleaned)
                view.loadUrl(cleaned)
                return true
            }
            runtime.setActivePage(target)
            installer.prepareDocumentStart(target)
        }
        return false
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        val previousUrl = runtime.currentPageUrl
        runtime.setActivePage(url)
        if (!installer.hasScriptFor(url)) {
            installer.prepareDocumentStart(url)
        }
        if (url != previousUrl) {
            if (!BackgroundMediaBridge.isInPip) {
                view.evaluateJavascript(PipVideoController.buildPipCleanupJs(), null)
            }
            installer.applyCosmeticsAfterLoad(url)
            if (!isPrivate) {
                onRecordHistory(url, view.title)
            }
        }
        onUrlChanged(url)
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        runtime.setActivePage(url)
        if (!installer.hasScriptFor(url)) {
            installer.prepareDocumentStart(url)
        }
        if (!BackgroundMediaBridge.isInPip) {
            view.evaluateJavascript(PipVideoController.buildPipCleanupJs(), null)
        }
        onPageStarted(url)
    }

    override fun onPageFinished(view: WebView, url: String) {
        runtime.setActivePage(url)
        installer.applyCosmeticsAfterLoad(url)
        if (!isPrivate) {
            onRecordHistory(url, view.title)
        }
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

    override fun onRenderProcessGone(
        view: WebView,
        detail: android.webkit.RenderProcessGoneDetail
    ): Boolean {
        Log.e(TAG, "WebView renderer exited; didCrash=${detail.didCrash()}")
        onMainFrameError("The page renderer stopped unexpectedly. Return home and reopen the page.")
        return true
    }

    private fun Map<String, String>.header(name: String): String =
        entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value.orEmpty()

    private companion object {
        const val TAG = "BraveOWebViewClient"
    }
}
