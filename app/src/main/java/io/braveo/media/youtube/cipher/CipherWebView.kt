/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's isolated offline CipherWebView.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube.cipher

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.resume

/**
 * Isolated, offline-safe WebView for executing extracted signature and n-transform
 * functions without exposing the main browsing WebView.
 */
class CipherWebView(
    context: Context
) : JsCipherRunner {
    private val appContext = context.applicationContext
    private val evalMutex = Mutex()
    private var webView: WebView? = null
    private var loadedScriptHash: Int? = null
    private var callSeq = 0
    @Volatile
    private var pending: Pair<Int, CancellableContinuation<String?>>? = null

    override suspend fun evalSignature(
        snippetOrScript: String,
        funcName: String?,
        encryptedSig: String
    ): String? = evalMutex.withLock {
        if (funcName.isNullOrBlank()) return@withLock null
        runJsFunction(snippetOrScript, funcName, encryptedSig)
    }

    override suspend fun evalNParam(
        snippetOrScript: String,
        funcName: String?,
        nValue: String
    ): String? = evalMutex.withLock {
        if (funcName.isNullOrBlank()) return@withLock null
        runJsFunction(snippetOrScript, funcName, nValue)
    }

    private suspend fun runJsFunction(
        snippetOrScript: String,
        funcName: String,
        argument: String
    ): String? {
        if (!SAFE_IDENT_REGEX.matches(funcName)) return null
        ensureLoaded(snippetOrScript, funcName)
        val callId = ++callSeq
        val argLiteral = JSONObject.quote(argument)
        val js = """
            (function(){
              try {
                var fn = (typeof $funcName === 'function') ? $funcName : window[$funcName];
                if (typeof fn !== 'function') {
                  $JS_BRIDGE.onResult($callId, null);
                  return;
                }
                var out = fn($argLiteral);
                $JS_BRIDGE.onResult($callId, out == null ? null : String(out));
              } catch (e) {
                $JS_BRIDGE.onResult($callId, null);
              }
            })();
        """.trimIndent()

        return withTimeoutOrNull(EVAL_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<String?> { cont ->
                    pending = callId to cont
                    cont.invokeOnCancellation {
                        if (pending?.first == callId) pending = null
                    }
                    webView?.evaluateJavascript(js, null) ?: cont.resume(null)
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureLoaded(snippetOrScript: String, exportFuncName: String) = withContext(Dispatchers.Main) {
        val hash = snippetOrScript.hashCode() xor exportFuncName.hashCode()
        if (webView != null && loadedScriptHash == hash) return@withContext

        val exportCode = "; window[${exportFuncNameQuoted(exportFuncName)}] = (typeof $exportFuncName === 'function') ? $exportFuncName : null;"
        val preparedScript = if (snippetOrScript.contains("})(_yt_player);")) {
            snippetOrScript.replace("})(_yt_player);", "$exportCode })(_yt_player);")
        } else {
            "$snippetOrScript\n$exportCode"
        }

        val view = webView ?: WebView(appContext).apply {
            settings.javaScriptEnabled = true
            settings.blockNetworkLoads = true
            settings.allowFileAccess = true
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = true
            addJavascriptInterface(Bridge(), JS_BRIDGE)
            webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail
                ): Boolean {
                    pending?.second?.let { if (it.isActive) it.resume(null) }
                    pending = null
                    webView = null
                    loadedScriptHash = null
                    return true
                }
            }
        }.also { webView = it }

        val cacheDir = File(appContext.cacheDir, "braveo_cipher").apply { mkdirs() }
        val scriptFile = File(cacheDir, "cipher_bundle.js")
        scriptFile.writeText(preparedScript)
        val html = """<!DOCTYPE html><html><head><script src="cipher_bundle.js"></script></head><body></body></html>"""
        view.loadDataWithBaseURL(
            "file://${cacheDir.absolutePath}/",
            html,
            "text/html",
            "utf-8",
            null
        )
        loadedScriptHash = hash
    }

    private fun exportFuncNameQuoted(name: String): String = JSONObject.quote(name)

    fun close() {
        webView?.let { wv ->
            wv.post {
                wv.removeJavascriptInterface(JS_BRIDGE)
                wv.destroy()
            }
        }
        webView = null
        loadedScriptHash = null
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onResult(callId: Int, value: String?) {
            val current = pending ?: return
            if (current.first == callId) {
                pending = null
                if (current.second.isActive) {
                    current.second.resume(value)
                }
            }
        }
    }

    companion object {
        private const val JS_BRIDGE = "__braveoCipher"
        private const val EVAL_TIMEOUT_MS = 5_000L
        private val SAFE_IDENT_REGEX = Regex("""^[a-zA-Z_${'$'}][a-zA-Z0-9_${'$'}]*$""")
    }
}
