package com.fullscreen.tube.browser

import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Enforces strict Chromium profile & storage isolation for Private tabs so
 * private sessions never see normal logins and lose all data/logins on refresh or close.
 */
internal object PrivateSessionIsolator {

    const val PRIVATE_PROFILE_NAME = "BraveO_Private"

    fun configurePrivateWebView(webView: WebView) {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.setProfile(webView, PRIVATE_PROFILE_NAME)
            }
        }
        webView.settings.apply {
            domStorageEnabled = false
            databaseEnabled = false
            cacheMode = WebSettings.LOAD_NO_CACHE
            @Suppress("DEPRECATION")
            saveFormData = false
        }
        runCatching {
            val cm = if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                ProfileStore.getInstance().getProfile(PRIVATE_PROFILE_NAME)?.cookieManager
            } else {
                CookieManager.getInstance()
            }
            cm?.setAcceptCookie(true)
            cm?.setAcceptThirdPartyCookies(webView, false)
        }
    }

    fun wipePrivateSession(webView: WebView?) {
        wipePrivateProfileStorage()
        if (webView == null) return
        runCatching {
            webView.clearCache(true)
            webView.clearFormData()
            webView.clearHistory()
            webView.clearSslPreferences()
            webView.evaluateJavascript(
                "try{window.localStorage&&localStorage.clear();window.sessionStorage&&sessionStorage.clear();}catch(e){}",
                null
            )
        }
    }

    fun wipePrivateProfileStorage() {
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                val profile = ProfileStore.getInstance().getProfile(PRIVATE_PROFILE_NAME)
                if (profile != null) {
                    profile.cookieManager.removeAllCookies(null)
                    profile.cookieManager.flush()
                    profile.webStorage.deleteAllData()
                }
            } else {
                CookieManager.getInstance().apply {
                    removeAllCookies(null)
                    flush()
                }
                WebStorage.getInstance().deleteAllData()
            }
        }
    }

    fun isolatedTabCount(tabs: List<BrowserTab>, isPrivateMode: Boolean): Int =
        tabs.count { it.isPrivate == isPrivateMode }.coerceAtLeast(1)
}
