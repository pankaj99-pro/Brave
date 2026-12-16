/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's signature & n-parameter deobfuscator.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube.cipher

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

interface JsCipherRunner {
    suspend fun evalSignature(snippetOrScript: String, funcName: String?, encryptedSig: String): String?
    suspend fun evalNParam(snippetOrScript: String, funcName: String?, nValue: String): String?
}

class CipherDeobfuscator(
    private val playerJsEngine: DynamicPlayerJsEngine,
    private val extractor: CipherExtractor,
    private val runner: JsCipherRunner
) {
    private val nCache = ConcurrentHashMap<String, String>()
    private val sigCache = ConcurrentHashMap<String, String>()
    suspend fun ensureSignatureTimestamp(videoId: String? = null): Int? {
        val bundle = playerJsEngine.getPlayerBundle(videoId = videoId, forceRefresh = false) ?: return null
        return extractor.extract(bundle.script, bundle.playerId).signatureTimestamp
    }

    suspend fun deobfuscateStreamUrl(
        signatureCipher: String,
        videoId: String? = null,
        forceRefreshOnFailure: Boolean = true
    ): String? {
        val params = parseQueryMap(signatureCipher)
        val rawUrl = params["url"] ?: return null
        val encryptedSig = params["s"]
        val sp = params["sp"] ?: "signature"

        val resolvedBase = if (encryptedSig != null) {
            val sig = runWithRefresh(videoId, forceRefreshOnFailure) { bundle ->
                val cacheKey = "${bundle.playerId}:$encryptedSig"
                sigCache[cacheKey]?.let { return@runWithRefresh it }
                val spec = extractor.extract(bundle.script, bundle.playerId)
                val preparedScript = wrapCallSiteIfNeeded(bundle.script, spec)
                val targetFunc = if (spec.sigConstantArgs != null) "_braveoSig" else spec.signatureFunctionName
                runner.evalSignature(
                    snippetOrScript = if (spec.sigConstantArgs != null) preparedScript else (spec.signatureSnippet ?: preparedScript),
                    funcName = targetFunc,
                    encryptedSig = encryptedSig
                )?.also { sigCache[cacheKey] = it }
            } ?: return null

            appendQueryParam(rawUrl, sp, sig)
        } else {
            rawUrl
        }

        return transformNParamStrict(resolvedBase, videoId, forceRefreshOnFailure)
    }

    private fun wrapCallSiteIfNeeded(script: String, spec: ExtractedCipherSpec): String {
        val sigName = spec.signatureFunctionName ?: return script
        val constArgs = spec.sigConstantArgs ?: return script
        val argsStr = constArgs.joinToString(", ")
        val wrapper = if (spec.sigPreprocessFunc != null && !spec.sigPreprocessArgs.isNullOrEmpty()) {
            val prepArgs = spec.sigPreprocessArgs.joinToString(", ")
            "; window._braveoSig = function(s) { return $sigName($argsStr, ${spec.sigPreprocessFunc}($prepArgs, s)); };"
        } else {
            "; window._braveoSig = function(s) { return $sigName($argsStr, s); };"
        }
        return if (script.contains("})(_yt_player);")) {
            script.replace("})(_yt_player);", "$wrapper })(_yt_player);")
        } else {
            "$script\n$wrapper"
        }
    }

    /**
     * Strict n-parameter transform for clients that require it:
     * - If `n=` is absent, returns [url] unchanged.
     * - If `evalNParam` fails or returns [nValue] unchanged, force-refreshes `player.js` once.
     * - If it still fails or remains unchanged, returns `null` so the caller can reject the client and rotate.
     */
    suspend fun transformNParamStrict(
        url: String,
        videoId: String? = null,
        forceRefreshOnFailure: Boolean = true
    ): String? {
        val currentN = extractQueryParam(url, "n") ?: return url

        val transformedN = runWithRefresh(videoId, forceRefreshOnFailure) { bundle ->
            val cacheKey = "${bundle.playerId}:$currentN"
            nCache[cacheKey]?.let { return@runWithRefresh it }
            val spec = extractor.extract(bundle.script, bundle.playerId)
            val candidate = runner.evalNParam(
                snippetOrScript = spec.nTransformSnippet ?: bundle.script,
                funcName = spec.nTransformFunctionName,
                nValue = currentN
            )
            candidate?.takeIf { it.isNotBlank() && it != currentN }?.also { nCache[cacheKey] = it }
        } ?: return null

        return replaceQueryParam(url, "n", transformedN)
    }

    suspend fun transformNParamInUrl(
        url: String,
        videoId: String? = null,
        forceRefreshOnFailure: Boolean = true
    ): String = transformNParamStrict(url, videoId, forceRefreshOnFailure) ?: url

    private suspend fun <T> runWithRefresh(
        videoId: String?,
        allowRefresh: Boolean,
        block: suspend (PlayerJsBundle) -> T?
    ): T? {
        val initial = playerJsEngine.getPlayerBundle(videoId, forceRefresh = false) ?: return null
        block(initial)?.let { return it }

        if (!allowRefresh) return null
        val refreshed = playerJsEngine.getPlayerBundle(videoId, forceRefresh = true) ?: return null
        return block(refreshed)
    }

    internal fun parseQueryMap(cipher: String): Map<String, String> =
        cipher.split("&").mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = urlDecode(part.substring(0, idx))
            val value = urlDecode(part.substring(idx + 1))
            key to value
        }.toMap()

    private fun extractQueryParam(url: String, key: String): String? {
        val query = runCatching { URI(url).rawQuery }.getOrNull()
            ?: url.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return null
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            if (urlDecode(pair.substring(0, idx)) == key) {
                return urlDecode(pair.substring(idx + 1))
            }
        }
        return null
    }

    private fun appendQueryParam(url: String, key: String, value: String): String {
        val sep = if (url.contains('?')) "&" else "?"
        return "$url$sep${urlEncode(key)}=${urlEncode(value)}"
    }

    private fun replaceQueryParam(url: String, key: String, newValue: String): String {
        val hashSplit = url.split('#', limit = 2)
        val baseAndQuery = hashSplit[0]
        val fragment = hashSplit.getOrNull(1)?.let { "#$it" }.orEmpty()
        val qIdx = baseAndQuery.indexOf('?')
        if (qIdx < 0) return url
        val base = baseAndQuery.substring(0, qIdx)
        val rawQuery = baseAndQuery.substring(qIdx + 1)
        val updatedParams = rawQuery.split('&').map { part ->
            val idx = part.indexOf('=')
            if (idx > 0 && urlDecode(part.substring(0, idx)) == key) {
                "${urlEncode(key)}=${urlEncode(newValue)}"
            } else {
                part
            }
        }
        return "$base?${updatedParams.joinToString("&")}$fragment"
    }

    private fun urlDecode(value: String): String =
        URLDecoder.decode(value, Charsets.UTF_8.name())

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}
