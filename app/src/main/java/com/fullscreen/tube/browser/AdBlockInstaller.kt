package com.fullscreen.tube.browser

import android.net.Uri
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

internal fun sliceAtLineBoundary(content: String, maxLength: Int): String {
    if (maxLength <= 0 || content.isEmpty()) return ""
    if (content.length <= maxLength) return content
    val cut = content.lastIndexOf('\n', maxLength)
    return if (cut > 0) content.substring(0, cut) else content.substring(0, maxLength)
}

internal fun buildCssUpdateScript(css: String): String {
    val hash = css.hashCode().toString()
    return "(function(){'use strict';try{var c=${JSONObject.quote(css)},h=${JSONObject.quote(hash)};" +
        "var s=document.getElementById('braveo-filter-style');" +
        "if(s&&s.dataset&&s.dataset.hash===h)return;" +
        "if(s){if(s.textContent!==c)s.textContent=c;if(s.dataset)s.dataset.hash=h;return;}" +
        "s=document.createElement('style');s.id='braveo-filter-style';if(s.dataset)s.dataset.hash=h;" +
        "s.textContent=c;(document.head||document.documentElement).appendChild(s);" +
        "}catch(e){}})();"
}

internal fun appendEssentialLayoutSafeguard(url: String, css: String): String {
    if (css.isBlank()) return css
    val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull().orEmpty()
    if (host != "music.youtube.com") return css
    // Never let dynamic cosmetic rules collapse YouTube Music's core layout or popup containers
    val protected = "ytmusic-app, ytmusic-app-layout, ytmusic-nav-bar, #browse-page, ytmusic-browse-response, ytmusic-section-list-renderer, ytmusic-popup-container"
    return "$css\n$protected { visibility: visible !important; }"
}

internal fun buildYouTubeResourceHintsScript(url: String): String {
    if (!YouTubeHeuristicGuard.isYouTubeUrl(url)) return ""
    return """
        (function(){'use strict';try{
          if(window.__braveoHintsInjected)return;
          window.__braveoHintsInjected=true;
          var root=document.head||document.documentElement;
          if(!root)return;
          var origins=['https://i.ytimg.com','https://yt3.ggpht.com','https://www.youtube.com','https://music.youtube.com'];
          for(var i=0;i<origins.length;i++){
            var o=origins[i];
            if(!root.querySelector('link[rel="preconnect"][href="'+o+'"]')){
              var p=document.createElement('link');p.rel='preconnect';p.href=o;p.crossOrigin='anonymous';root.appendChild(p);
            }
          }
        }catch(_){}})();
    """.trimIndent()
}

internal fun buildBackgroundPlayDocumentScript(
    url: String,
    backgroundPlayEnabled: Boolean
): String {
    if (!backgroundPlayEnabled) return ""
    val isHttp = url.startsWith("http://", ignoreCase = true) ||
        url.startsWith("https://", ignoreCase = true)
    if (!isHttp) return ""
    return YouTubeHeuristicGuard.buildBackgroundPlayScript()
}

internal fun buildDarkModeDocumentScript(darkModeEnabled: Boolean): String {
    if (!darkModeEnabled) return ""
    return """
        (function(){'use strict';try{
          var r=document.documentElement;
          if(r){r.style.colorScheme='dark';}
          var ensureMeta=function(){
            var parent=document.head||document.documentElement;
            if(!parent)return;
            var m=document.querySelector('meta[name="color-scheme"]');
            if(!m){
              m=document.createElement('meta');
              m.name='color-scheme';
              m.content='dark light';
              parent.insertBefore(m,parent.firstChild);
            }else if((m.content||'').indexOf('dark')===-1){
              m.content='dark light';
            }
          };
          ensureMeta();
          if(!document.head&&typeof MutationObserver==='function'&&r){
            var mo=new MutationObserver(function(){
              if(document.head){ensureMeta();mo.disconnect();}
            });
            mo.observe(r,{childList:true});
          }
        }catch(_){}})();
    """.trimIndent()
}

internal class AdBlockInstaller(
    private val webView: WebView,
    private val runtime: AdBlockRuntime
) : AutoCloseable {
    private var scriptHandler: ScriptHandler? = null
    private var registeredOrigin: String? = null
    private var lastAppliedCss: String? = null

    fun hasScriptFor(url: String): Boolean =
        scriptHandler != null && registeredOrigin == url.toHttpOrigin()

    fun prepareDocumentStart(url: String) {
        removeRegisteredScript()
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            return
        }

        val origin = url.toHttpOrigin() ?: return
        val blockingEnabled = runtime.isBlockingEnabled
        val resources = if (blockingEnabled) runtime.cosmeticResources(url) else null
        val css = resources?.css().orEmpty()
        val scriptlets = resources?.js?.trim().orEmpty()
        val usableCss = appendEssentialLayoutSafeguard(
            url,
            sliceAtLineBoundary(css, MAX_CSS_LENGTH).takeIf { it.isNotBlank() }.orEmpty()
        )
        val usableScriptlets = sliceAtLineBoundary(scriptlets, MAX_SCRIPTLET_LENGTH)
            .takeIf { it.isNotBlank() }
            .orEmpty()
        val heuristicGuard = buildString {
            if (blockingEnabled && YouTubeHeuristicGuard.isYouTubeUrl(url)) {
                append(YouTubeHeuristicGuard.buildHeuristicScript())
            }
            val bgScript = buildBackgroundPlayDocumentScript(url, runtime.isBackgroundPlayEnabled)
            if (bgScript.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(bgScript)
            }
            val darkScript = buildDarkModeDocumentScript(runtime.isDarkModeEnabled)
            if (darkScript.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(darkScript)
            }
            val hintsScript = buildYouTubeResourceHintsScript(url)
            if (hintsScript.isNotBlank()) {
                if (isNotEmpty()) append('\n')
                append(hintsScript)
            }
        }
        if (usableCss.isBlank() && usableScriptlets.isBlank() && heuristicGuard.isBlank()) return

        val injected = buildDocumentStartScript(usableCss, usableScriptlets, heuristicGuard)
        scriptHandler = WebViewCompat.addDocumentStartJavaScript(
            webView,
            injected,
            setOf(origin)
        )
        registeredOrigin = origin
    }

    fun applyCosmeticsAfterLoad(url: String) {
        if (!runtime.isBlockingEnabled) return

        val rawCss = runtime.cosmeticResources(url)?.css().orEmpty()
        val css = appendEssentialLayoutSafeguard(url, sliceAtLineBoundary(rawCss, MAX_CSS_LENGTH))
        if (css.isBlank() || css == lastAppliedCss) return
        lastAppliedCss = css
        webView.evaluateJavascript(buildCssFallback(css), null)
    }

    private fun buildDocumentStartScript(
        css: String,
        scriptlets: String,
        heuristicGuard: String = ""
    ): String = buildString {
        append("(function(){'use strict';try{")
        append("var cfg=Object.freeze({id:'braveo-filter-style'});")
        if (css.isNotBlank()) {
            append("var css=")
            append(JSONObject.quote(css))
            append(";var addStyle=function(){if(!document.documentElement)return false;")
            append("var existing=document.getElementById(cfg.id);")
            append("if(existing){if(existing.textContent!==css)existing.textContent=css;return true;}")
            append("var s=document.createElement('style');s.id=cfg.id;")
            append("s.textContent=css;document.documentElement.appendChild(s);return true;};")
            append("if(!addStyle()){var o=new MutationObserver(function(){if(addStyle())o.disconnect();});")
            append("o.observe(document,{childList:true,subtree:true});}")
        }
        if (scriptlets.isNotBlank()) {
            append("try{")
            append(scriptlets)
            append("}catch(e){}")
        }
        if (heuristicGuard.isNotBlank()) {
            append("try{")
            append(heuristicGuard)
            append("}catch(e){}")
        }
        append("}catch(e){}})();")
    }

    private fun buildCssFallback(css: String): String = buildCssUpdateScript(css)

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
        const val MAX_CSS_LENGTH = 1024 * 1024
        const val MAX_SCRIPTLET_LENGTH = 512 * 1024
    }
}
