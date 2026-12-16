package com.fullscreen.tube.browser

import android.net.Uri
import android.util.LruCache
import android.webkit.WebResourceResponse
import org.mlm.adblock.RequestTypeMapper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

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

private val TWO_PART_SUFFIXES = setOf(
    "co.uk", "org.uk", "ac.uk", "gov.uk", "me.uk",
    "com.au", "net.au", "org.au", "edu.au",
    "co.jp", "ne.jp", "or.jp", "ac.jp",
    "com.br", "net.br", "org.br",
    "co.in", "net.in", "org.in",
    "co.nz", "co.za", "com.mx", "com.cn", "com.tw", "com.hk", "com.sg"
)

private val TRACKING_QUERY_PARAMS = setOf(
    "fbclid", "gclid", "dclid", "gbraid", "wbraid",
    "yclid", "mc_eid", "mc_cid", "_hsenc", "_hsmi",
    "msclkid", "igshid", "oly_enc_id", "oly_anon_id", "vero_id", "si"
)

internal fun extractRegistrableDomain(url: String): String? {
    val host = try {
        URI(url).host?.lowercase()?.trimEnd('.')
    } catch (_: Exception) {
        null
    } ?: return null
    if (host.isBlank()) return null
    val parts = host.split('.')
    if (parts.size <= 2) return host
    val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
    return if (lastTwo in TWO_PART_SUFFIXES && parts.size >= 3) {
        parts.takeLast(3).joinToString(".")
    } else {
        lastTwo
    }
}

internal fun isCrossSiteNavigation(targetUrl: String, sourceUrl: String): Boolean {
    if (sourceUrl.isBlank()) return false
    val targetDomain = extractRegistrableDomain(targetUrl) ?: return false
    val sourceDomain = extractRegistrableDomain(sourceUrl) ?: return false
    return targetDomain != sourceDomain
}

internal fun isBlockedExternalRedirect(url: String, hasGesture: Boolean): Boolean {
    if (hasGesture) return false
    val scheme = try {
        URI(url).scheme?.lowercase()
    } catch (_: Exception) {
        null
    } ?: return true
    return scheme != "http" && scheme != "https" && scheme != "about" && scheme != "data"
}

internal fun stripTrackingParams(url: String, sourceUrl: String): String {
    if (!isCrossSiteNavigation(url, sourceUrl)) return url
    val parsed = try {
        URI(url)
    } catch (_: Exception) {
        return url
    }
    val rawQuery = parsed.rawQuery ?: return url
    if (rawQuery.isBlank()) return url

    val kept = rawQuery.split('&').filter { param ->
        if (param.isBlank()) return@filter false
        val key = param.substringBefore('=').lowercase()
        !key.startsWith("utm_") && key !in TRACKING_QUERY_PARAMS
    }
    if (kept.size == rawQuery.split('&').size) return url

    val newQuery = kept.joinToString("&").takeIf { it.isNotEmpty() }
    return try {
        URI(
            parsed.scheme,
            parsed.rawAuthority,
            parsed.rawPath,
            newQuery,
            parsed.rawFragment
        ).toASCIIString()
    } catch (_: Exception) {
        url
    }
}

internal fun extractHostFast(url: String): String? {
    val schemeIdx = url.indexOf("://")
    if (schemeIdx <= 0) return null
    val start = schemeIdx + 3
    if (start >= url.length) return null
    val slashIdx = url.indexOf('/', start)
    val queryIdx = url.indexOf('?', start)
    val hashIdx = url.indexOf('#', start)
    var end = url.length
    if (slashIdx in start until end) end = slashIdx
    if (queryIdx in start until end) end = queryIdx
    if (hashIdx in start until end) end = hashIdx
    val atIdx = url.lastIndexOf('@', end - 1)
    val hostStart = if (atIdx >= start) atIdx + 1 else start
    val colonIdx = url.indexOf(':', hostStart)
    val hostEnd = if (colonIdx in hostStart until end) colonIdx else end
    if (hostEnd <= hostStart) return null
    return url.substring(hostStart, hostEnd).lowercase().trimEnd('.')
}

internal fun isFastPathAllowedHost(url: String): Boolean {
    val host = extractHostFast(url) ?: return false
    return host == "googlevideo.com" || host.endsWith(".googlevideo.com") ||
        host == "ytimg.com" || host.endsWith(".ytimg.com") ||
        host == "ggpht.com" || host.endsWith(".ggpht.com")
}

internal fun isProtectedMediaStreamUrl(url: String): Boolean {
    val host = extractHostFast(url) ?: return false
    if (host != "googlevideo.com" && !host.endsWith(".googlevideo.com")) return false
    val schemeIdx = url.indexOf("://")
    val pathStart = url.indexOf('/', schemeIdx + 3)
    if (pathStart < 0) return false
    val queryIdx = url.indexOf('?', pathStart)
    val pathEnd = if (queryIdx > pathStart) queryIdx else url.length
    return url.substring(pathStart, pathEnd).contains("/videoplayback", ignoreCase = true)
}

/**
 * Scoped allow-list for trusted YouTube media resolution, player.js, and BotGuard
 * endpoints so ad-block rules never break explicit stream resolution or PoToken minting,
 * while ad-telemetry endpoints (e.g. /youtubei/v1/player/ad_break, /log_event) stay blocked.
 */
internal fun isMediaResolutionEndpoint(url: String): Boolean {
    val host = extractHostFast(url) ?: return false
    val isYouTubeHost = host == "youtube.com" || host.endsWith(".youtube.com") ||
        host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
    if (!isYouTubeHost) return false

    val schemeIdx = url.indexOf("://")
    val pathStart = url.indexOf('/', schemeIdx + 3)
    if (pathStart < 0) return false
    val queryIdx = url.indexOf('?', pathStart)
    val pathEnd = if (queryIdx > pathStart) queryIdx else url.length
    val path = url.substring(pathStart, pathEnd).lowercase()

    if (path.contains("/ad_break") || path.contains("/log_event") || path.contains("/stats/ads")) {
        return false
    }
    return path == "/iframe_api" ||
        path.startsWith("/s/player/") ||
        path == "/youtubei/v1/player" ||
        path == "/api/jnn/v1/create"
}

internal class RequestPipeline(
    private val runtime: AdBlockRuntime
) {
    private val lastObservedGeneration = AtomicLong(-1L)
    private val blockCache = ConcurrentHashMap<RequestCacheKey, CachedBlockDecision>(256)
    private val allowedMediaCache = ConcurrentHashMap<RequestCacheKey, Boolean>(256)
    private val nativePassThroughCounter = AtomicLong(0)
    private val customResponseCounter = AtomicLong(0)

    fun getNativePassThroughCount(): Long = nativePassThroughCounter.get()

    fun getCustomResponseCount(): Long = customResponseCounter.get()

    fun intercept(
        url: String,
        source: String,
        type: String,
        isMainFrame: Boolean
    ): WebResourceResponse? {
        if (
            !runtime.isBlockingEnabled ||
            (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true))
        ) {
            nativePassThroughCounter.incrementAndGet()
            return null
        }

        if (!isMainFrame && isMediaResolutionEndpoint(url)) {
            nativePassThroughCounter.incrementAndGet()
            return null
        }

        val generation = runtime.generation
        val prevGen = lastObservedGeneration.get()
        if (prevGen != generation && lastObservedGeneration.compareAndSet(prevGen, generation)) {
            blockCache.clear()
            allowedMediaCache.clear()
        }

        val key = RequestCacheKey(generation, url, source, type)
        if (allowedMediaCache[key] == true) {
            nativePassThroughCounter.incrementAndGet()
            return null
        }
        val cached = blockCache[key]
        val decision = cached ?: run {
            // Rule-precedence: always evaluate explicit blocking rules (including main-frame) first
            val result = runtime.checkNetworkRequest(url, source, type) ?: run {
                nativePassThroughCounter.incrementAndGet()
                return null
            }
            if (!result.matched) {
                if (!isMainFrame && (isFastPathAllowedHost(url) || isProtectedMediaStreamUrl(url))) {
                    if (runtime.generation == generation) {
                        if (allowedMediaCache.size >= MAX_CACHE_ENTRIES) allowedMediaCache.clear()
                        allowedMediaCache[key] = true
                    }
                }
                nativePassThroughCounter.incrementAndGet()
                return null
            }
            val blocked = CachedBlockDecision(
                blocked = true,
                redirectDataUrl = result.redirect
            )
            // Only cache blocking results; transient/native failures must never become cached ALLOWs.
            if (runtime.generation == generation) {
                if (blockCache.size >= MAX_CACHE_ENTRIES) blockCache.clear()
                blockCache[key] = blocked
            }
            blocked
        }

        val response = decision.redirectDataUrl
            ?.let { ResponseFactory.fromRedirect(it) }
            ?: if (decision.blocked) ResponseFactory.blockedForUrl(url) else null

        if (response != null) {
            customResponseCounter.incrementAndGet()
            runtime.recordBlockedRequest()
        } else {
            nativePassThroughCounter.incrementAndGet()
        }
        return response
    }

    fun clearCache() {
        blockCache.clear()
        allowedMediaCache.clear()
    }

    companion object {
        private const val MAX_CACHE_ENTRIES = 512
    }
}

internal data class RedirectPayload(
    val mimeType: String,
    val encoding: String?,
    val statusCode: Int,
    val reasonPhrase: String,
    val headers: Map<String, String>,
    val bytes: ByteArray
)

internal object ResponseFactory {
    private const val MAX_DATA_URL_CHARS = 1_048_576
    private const val MAX_RESPONSE_BYTES = 512 * 1024

    private val EMPTY_JSON_BYTES = "{}".toByteArray(StandardCharsets.UTF_8)

    private val BEACON_PATH_MARKERS = arrayOf(
        "/ptracking",
        "/api/stats/ads",
        "/api/stats/qoe",
        "/pagead/lvz",
        "/pagead/interaction",
        "/youtubei/v1/log_event"
    )

    private val AD_TELEMETRY_JSON_MARKERS = arrayOf(
        "/youtubei/v1/player/ad_break",
        "/get_midroll_info",
        "/pagead/adview"
    )

    fun blocked(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        403,
        "Blocked by BraveO",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0))
    )

    fun noContentBeacon(): WebResourceResponse = WebResourceResponse(
        "text/plain",
        "UTF-8",
        204,
        "No Content",
        mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(ByteArray(0))
    )

    fun emptyAdTelemetryJson(): WebResourceResponse = WebResourceResponse(
        "application/json",
        "UTF-8",
        200,
        "OK",
        mapOf(
            "Cache-Control" to "no-store",
            "Access-Control-Allow-Origin" to "*",
            "Timing-Allow-Origin" to "*"
        ),
        ByteArrayInputStream(EMPTY_JSON_BYTES)
    )

    fun blockedPayloadForUrl(url: String): RedirectPayload {
        val lower = url.lowercase()
        if (BEACON_PATH_MARKERS.any { lower.contains(it) }) {
            return RedirectPayload(
                mimeType = "text/plain",
                encoding = "UTF-8",
                statusCode = 204,
                reasonPhrase = "No Content",
                headers = mapOf("Cache-Control" to "no-store"),
                bytes = ByteArray(0)
            )
        }
        if (AD_TELEMETRY_JSON_MARKERS.any { lower.contains(it) }) {
            return RedirectPayload(
                mimeType = "application/json",
                encoding = "UTF-8",
                statusCode = 200,
                reasonPhrase = "OK",
                headers = mapOf(
                    "Cache-Control" to "no-store",
                    "Access-Control-Allow-Origin" to "*",
                    "Timing-Allow-Origin" to "*"
                ),
                bytes = EMPTY_JSON_BYTES
            )
        }
        return RedirectPayload(
            mimeType = "text/plain",
            encoding = "UTF-8",
            statusCode = 403,
            reasonPhrase = "Blocked by BraveO",
            headers = mapOf("Cache-Control" to "no-store"),
            bytes = ByteArray(0)
        )
    }

    fun blockedForUrl(url: String): WebResourceResponse =
        blockedPayloadForUrl(url).let { payload ->
            WebResourceResponse(
                payload.mimeType,
                payload.encoding,
                payload.statusCode,
                payload.reasonPhrase,
                payload.headers,
                ByteArrayInputStream(payload.bytes)
            )
        }

    fun normalizeRedirectTarget(redirect: String): String =
        if (redirect.equals("noopmp4", ignoreCase = true)) "noop-1s.mp4" else redirect

    fun decodeRedirectPayload(
        redirect: String,
        aliasResolver: ((String) -> String?)? = null
    ): RedirectPayload? {
        val normalized = normalizeRedirectTarget(redirect.trim())
        val dataUrl = when {
            normalized.startsWith("data:", ignoreCase = true) -> normalized
            else -> aliasResolver?.invoke(normalized)?.takeIf {
                it.startsWith("data:", ignoreCase = true)
            } ?: return null
        }
        return try {
            decodeDataUrl(dataUrl)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun fromRedirect(
        redirect: String,
        aliasResolver: ((String) -> String?)? = null
    ): WebResourceResponse? = decodeRedirectPayload(redirect, aliasResolver)?.let { payload ->
        WebResourceResponse(
            payload.mimeType,
            payload.encoding,
            payload.statusCode,
            payload.reasonPhrase,
            payload.headers,
            ByteArrayInputStream(payload.bytes)
        )
    }

    fun fromDataUrl(dataUrl: String): WebResourceResponse? = fromRedirect(dataUrl)

    private fun decodeDataUrl(dataUrl: String): RedirectPayload? {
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
            Base64.getMimeDecoder().decode(payload).also {
                require(it.size <= MAX_RESPONSE_BYTES) { "Data URL payload is too large" }
            }
        } else {
            decodePercentEncoded(payload)
        }
        val textMime = mimeType.startsWith("text/") ||
            mimeType.contains("javascript") ||
            mimeType.contains("json") ||
            mimeType.contains("xml")

        return RedirectPayload(
            mimeType = mimeType,
            encoding = if (textMime) StandardCharsets.UTF_8.name() else null,
            statusCode = 200,
            reasonPhrase = "OK",
            headers = mapOf(
                "Cache-Control" to "no-store",
                "Access-Control-Allow-Origin" to "*",
                "Timing-Allow-Origin" to "*"
            ),
            bytes = bytes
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

