package com.fullscreen.tube.browser

import android.net.Uri
import android.util.Base64
import android.util.LruCache
import android.webkit.WebResourceResponse
import org.mlm.adblock.RequestTypeMapper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

internal data class CachedBlockDecision(
    val blocked: Boolean,
    val redirectDataUrl: String?
)

internal data class RequestCacheKey(
    val generation: Long,
    val url: String,
    val source: String,
    val type: String
)

internal fun chooseSource(referer: String, tabUrl: String, origin: String): String = when {
    referer.isNotBlank() -> referer
    tabUrl.isNotBlank() -> tabUrl
    origin.startsWith("http://", ignoreCase = true) ||
        origin.startsWith("https://", ignoreCase = true) -> "$origin/"
    else -> ""
}

internal class RequestPipeline(
    private val runtime: AdBlockRuntime
) {
    private val cacheLock = Any()
    private val blockCache = LruCache<RequestCacheKey, CachedBlockDecision>(512)

    fun intercept(
        url: String,
        source: String,
        type: String,
        isMainFrame: Boolean
    ): WebResourceResponse? {
        if (
            !runtime.isBlockingEnabled ||
            isMainFrame ||
            !url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        val generation = runtime.generation
        val key = RequestCacheKey(generation, url, source, type)
        val cached = synchronized(cacheLock) { blockCache.get(key) }
        val decision = cached ?: run {
            val result = runtime.checkNetworkRequest(url, source, type) ?: return null
            if (!result.matched) return null
            val blocked = CachedBlockDecision(
                blocked = true,
                redirectDataUrl = result.redirect
            )
            // Only cache blocking results; transient/native failures must never become cached ALLOWs.
            synchronized(cacheLock) {
                if (runtime.generation == generation) {
                    blockCache.put(key, blocked)
                }
            }
            blocked
        }

        val response = decision.redirectDataUrl
            ?.let(ResponseFactory::fromDataUrl)
            ?: if (decision.blocked) ResponseFactory.blocked() else null

        if (response != null) {
            runtime.recordBlockedRequest()
        }
        return response
    }

    fun clearCache() {
        synchronized(cacheLock) {
            blockCache.evictAll()
        }
    }
}

internal object ResponseFactory {
    private const val MAX_DATA_URL_CHARS = 1_048_576
    private const val MAX_RESPONSE_BYTES = 512 * 1024

    fun blocked(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        403,
        "Blocked by BraveO",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0))
    )

    fun fromDataUrl(dataUrl: String): WebResourceResponse? = try {
        decodeDataUrl(dataUrl)
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun decodeDataUrl(dataUrl: String): WebResourceResponse? {
        if (
            dataUrl.length > MAX_DATA_URL_CHARS ||
            !dataUrl.startsWith("data:", ignoreCase = true)
        ) {
            return null
        }
        val comma = dataUrl.indexOf(',')
        if (comma < 0) return null

        val metadata = dataUrl.substring(5, comma).split(';')
        val mimeType = metadata.firstOrNull()
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.contains('/') }
            ?: "text/plain"
        val base64Encoded = metadata.drop(1).any { it.equals("base64", ignoreCase = true) }
        val payload = dataUrl.substring(comma + 1)
        val bytes = if (base64Encoded) {
            Base64.decode(payload, Base64.DEFAULT).also {
                require(it.size <= MAX_RESPONSE_BYTES) { "Data URL payload is too large" }
            }
        } else {
            decodePercentEncoded(payload)
        }
        val textMime = mimeType.startsWith("text/") ||
            mimeType.contains("javascript") ||
            mimeType.contains("json") ||
            mimeType.contains("xml")

        return WebResourceResponse(
            mimeType,
            if (textMime) StandardCharsets.UTF_8.name() else null,
            200,
            "OK",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(bytes)
        )
    }

    private fun decodePercentEncoded(payload: String): ByteArray {
        val input = payload.toByteArray(StandardCharsets.UTF_8)
        val output = ByteArrayOutputStream(minOf(input.size, MAX_RESPONSE_BYTES))
        var index = 0
        while (index < input.size) {
            val value = input[index].toInt() and 0xff
            if (value == '%'.code) {
                require(index + 2 < input.size) { "Incomplete percent escape" }
                val high = Character.digit(input[index + 1].toInt().toChar(), 16)
                val low = Character.digit(input[index + 2].toInt().toChar(), 16)
                require(high >= 0 && low >= 0) { "Invalid percent escape" }
                output.write(high * 16 + low)
                index += 3
            } else {
                output.write(value)
                index++
            }
            require(output.size() <= MAX_RESPONSE_BYTES) { "Data URL payload is too large" }
        }
        return output.toByteArray()
    }
}

internal fun classifyRequest(
    url: String,
    headers: Map<String, String>,
    isMainFrame: Boolean
): String {
    if (isMainFrame) return "document"

    val lowered = headers.entries.associate { it.key.lowercase() to it.value.lowercase() }
    val fetchDestination = lowered["sec-fetch-dest"]
    val requestType = when (fetchDestination) {
        "iframe", "frame" -> "subdocument"
        "script", "worker", "sharedworker", "serviceworker" -> "script"
        "style" -> "stylesheet"
        "image" -> "image"
        "font" -> "font"
        "audio", "video", "track" -> "media"
        "websocket" -> "websocket"
        "empty" -> "xmlhttprequest"
        else -> lowered["accept"]
    }
    return RequestTypeMapper.from(Uri.parse(url), requestType)
}

