package com.fullscreen.tube.browser

import android.net.Uri
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

internal class AdBlockInstaller(
    private val webView: WebView,
    private val runtime: AdBlockRuntime
) : AutoCloseable {
    private var scriptHandler: ScriptHandler? = null
    private var registeredOrigin: String? = null

    fun hasScriptFor(url: String): Boolean =
        scriptHandler != null && registeredOrigin == url.toHttpOrigin()

    fun prepareDocumentStart(url: String) {
        removeRegisteredScript()
        if (
            !runtime.isBlockingEnabled ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) {
            return
        }

        val origin = url.toHttpOrigin() ?: return
        val resources = runtime.cosmeticResources(url) ?: return
        val css = resources.css()
        val scriptlets = resources.js.trim()
        val usableCss = css.takeIf { it.isNotBlank() && it.length <= MAX_CSS_LENGTH }.orEmpty()
        val usableScriptlets = scriptlets
            .takeIf { it.isNotBlank() && it.length <= MAX_SCRIPTLET_LENGTH }
            .orEmpty()
        if (usableCss.isBlank() && usableScriptlets.isBlank()) return

        val injected = buildDocumentStartScript(usableCss, usableScriptlets)
        scriptHandler = WebViewCompat.addDocumentStartJavaScript(
            webView,
            injected,
            setOf(origin)
        )
        registeredOrigin = origin
    }

    fun applyCosmeticsAfterLoad(url: String) {
        if (!runtime.isBlockingEnabled) return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return

        val css = runtime.cosmeticResources(url)?.css()
            ?.takeIf { it.length <= MAX_CSS_LENGTH }
            ?: return
        if (css.isBlank()) return
        webView.evaluateJavascript(buildCssFallback(css), null)
    }

    private fun buildDocumentStartScript(css: String, scriptlets: String): String = buildString {
        append("(function(){try{")
        if (css.isNotBlank()) {
            append("var css=")
            append(JSONObject.quote(css.take(MAX_CSS_LENGTH)))
            append(";var addStyle=function(){if(!document.documentElement)return false;")
            append("if(document.getElementById('braveo-filter-style'))return true;")
            append("var s=document.createElement('style');s.id='braveo-filter-style';")
            append("s.textContent=css;document.documentElement.appendChild(s);return true;};")
            append("if(!addStyle()){var o=new MutationObserver(function(){if(addStyle())o.disconnect();});")
            append("o.observe(document,{childList:true,subtree:true});}")
        }
        if (scriptlets.isNotBlank()) {
            append("try{")
            append(scriptlets.take(MAX_SCRIPTLET_LENGTH))
            append("}catch(e){}")
        }
        append("}catch(e){}})();")
    }

    private fun buildCssFallback(css: String): String =
        "(function(){try{var c=${JSONObject.quote(css)};" +
            "var s=document.createElement('style');s.id='braveo-filter-style';" +
            "s.textContent=c;(document.head||document.documentElement).appendChild(s);" +
            "}catch(e){}})();"

    private fun removeRegisteredScript() {
        scriptHandler?.remove()
        scriptHandler = null
        registeredOrigin = null
    }

    override fun close() {
        removeRegisteredScript()
    }

    private fun String.toHttpOrigin(): String? {
        val uri = Uri.parse(this)
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host ?: return null
        if (scheme != "http" && scheme != "https") return null
        val port = uri.port.takeIf { it != -1 }?.let { ":$it" }.orEmpty()
        return "$scheme://$host$port"
    }

    private companion object {
        const val MAX_CSS_LENGTH = 256 * 1024
        const val MAX_SCRIPTLET_LENGTH = 256 * 1024
    }
}
