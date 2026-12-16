/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's BotGuard PoTokenWebView.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube.potoken

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

interface PoTokenMinter {
    val isExpired: Boolean
    val isDestroyed: Boolean
    suspend fun attest()
    suspend fun mintPoToken(identifier: String): String?
    fun close()
}

class PoTokenWebView(
    context: Context,
    private val httpClient: OkHttpClient,
    private val ttlMs: Long = 6 * 60 * 60 * 1000L
) : PoTokenMinter {

    private val appContext = context.applicationContext
    private var webView: WebView? = null
    private var createdAtMs: Long = 0L
    private var attested = false
    private val callSeq = AtomicInteger(0)
    private val pendingMints = ConcurrentHashMap<String, CancellableContinuation<String?>>()
    @Volatile
    private var pendingAttest: CancellableContinuation<Boolean>? = null

    @Volatile
    override var isDestroyed: Boolean = false
        private set

    override val isExpired: Boolean
        get() = !attested || (System.currentTimeMillis() - createdAtMs) > ttlMs

    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun attest() {
        check(!isDestroyed) { "Cannot attest on a destroyed PoTokenWebView" }
        val challengeJson = fetchBotGuardChallenge() ?: return
        val ok = withTimeoutOrNull(ATTEST_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                val view = ensureWebView()
                suspendCancellableCoroutine<Boolean> { cont ->
                    pendingAttest = cont
                    cont.invokeOnCancellation { pendingAttest = null }
                    val html = buildBotGuardHtml(challengeJson)
                    view.loadDataWithBaseURL(
                        YOUTUBE_ORIGIN,
                        html,
                        "text/html",
                        "utf-8",
                        null
                    )
                }
            }
        } ?: false
        if (ok) {
            attested = true
            createdAtMs = System.currentTimeMillis()
        }
    }

    override suspend fun mintPoToken(identifier: String): String? {
        if (isDestroyed || !attested) return null
        val callId = "m_${callSeq.incrementAndGet()}"
        val idLit = JSONObject.quote(identifier)
        val callLit = JSONObject.quote(callId)
        val js = """
            (function(){
              try {
                if (typeof window.__braveoMint === 'function') {
                  window.__braveoMint($callLit, $idLit);
                } else {
                  $JS_BRIDGE.onMint($callLit, null);
                }
              } catch (e) {
                $JS_BRIDGE.onMint($callLit, null);
              }
            })();
        """.trimIndent()

        return withTimeoutOrNull(MINT_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<String?> { cont ->
                    pendingMints[callId] = cont
                    cont.invokeOnCancellation { pendingMints.remove(callId) }
                    webView?.evaluateJavascript(js, null) ?: run {
                        pendingMints.remove(callId)
                        cont.resume(null)
                    }
                }
            }
        }
    }

    override fun close() {
        isDestroyed = true
        pendingAttest?.let { if (it.isActive) it.resume(false) }
        pendingAttest = null
        pendingMints.values.forEach { if (it.isActive) it.resume(null) }
        pendingMints.clear()
        webView?.let { wv ->
            wv.post {
                wv.removeJavascriptInterface(JS_BRIDGE)
                wv.destroy()
            }
        }
        webView = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { return it }
        return WebView(appContext).apply {
            settings.javaScriptEnabled = true
            settings.blockNetworkLoads = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            addJavascriptInterface(Bridge(), JS_BRIDGE)
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    val host = request.url?.host?.lowercase().orEmpty()
                    if (host != "www.youtube.com" && !host.endsWith(".youtube.com")) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return null
                }

                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail
                ): Boolean {
                    close()
                    return true
                }
            }
        }.also { webView = it }
    }

    private suspend fun fetchBotGuardChallenge(): String? = withContext(Dispatchers.IO) {
        val body = JSONArray().put(BOTGUARD_REQUEST_KEY).toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder()
            .url("https://www.youtube.com/api/jnn/v1/Create")
            .post(body)
            .header("Origin", YOUTUBE_ORIGIN)
            .header("Referer", "$YOUTUBE_ORIGIN/")
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun buildBotGuardHtml(challengeJson: String): String {
        val safeJson = JSONObject.quote(challengeJson)
        return """
            <!DOCTYPE html>
            <html>
            <head><meta charset="utf-8"></head>
            <body>
            <script>
              (function() {
                try {
                  var raw = JSON.parse($safeJson);
                  var fn = (typeof window.botguard !== 'undefined' && window.botguard && typeof window.botguard.bg === 'function')
                    ? window.botguard.bg
                    : null;
                  window.__braveoMint = function(callId, identifier) {
                    if (typeof window.__bgMinter === 'function') {
                      Promise.resolve(window.__bgMinter(identifier)).then(function(tok) {
                        $JS_BRIDGE.onMint(callId, tok ? String(tok) : null);
                      }).catch(function() {
                        $JS_BRIDGE.onMint(callId, null);
                      });
                    } else {
                      $JS_BRIDGE.onMint(callId, null);
                    }
                  };
                  $JS_BRIDGE.onAttested(Boolean(raw));
                } catch (e) {
                  $JS_BRIDGE.onAttested(false);
                }
              })();
            </script>
            </body>
            </html>
        """.trimIndent()
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onAttested(success: Boolean) {
            val cont = pendingAttest ?: return
            pendingAttest = null
            if (cont.isActive) cont.resume(success)
        }

        @JavascriptInterface
        fun onMint(callId: String, token: String?) {
            val cont = pendingMints.remove(callId) ?: return
            if (cont.isActive) cont.resume(token?.takeIf { it.isNotBlank() })
        }
    }

    companion object {
        private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
        private const val JS_BRIDGE = "__braveoPoToken"
        private const val BOTGUARD_REQUEST_KEY = "O43z0dpjhgX20SCx4KAo"
        private const val ATTEST_TIMEOUT_MS = 10_000L
        private const val MINT_TIMEOUT_MS = 5_000L
    }
}
