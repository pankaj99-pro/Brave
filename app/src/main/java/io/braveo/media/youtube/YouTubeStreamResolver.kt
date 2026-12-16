/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's client rotation & stream resolution pipeline.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube

import android.util.Log
import io.braveo.media.model.YouTubeClassificationResult
import io.braveo.media.model.YouTubeClient
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.model.YouTubeStreamFormat
import io.braveo.media.model.YouTubeStreamProbeResult
import io.braveo.media.model.YouTubeStreamResult
import io.braveo.media.youtube.cipher.CipherDeobfuscator
import io.braveo.media.youtube.potoken.PoTokenGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Resilient YouTube stream resolution pipeline:
 * 1. Tier 1 non-PoToken clients first (VISIONOS, ANDROID_VR, TVHTML5) without touching BotGuard.
 * 2. Tier 2 PoToken-capable clients (WEB_REMIX, WEB) lazily initialized only if Tier 1 fails.
 * 3. Single `forceRecreate = true` PoToken retry on rejected/stale token before rotating away.
 * 4. Dynamic `player.js` signatureCipher deobfuscation and n-parameter transformation.
 */
class YouTubeStreamResolver(
    private val transport: InnerTubePlayerTransport,
    private val cipherDeobfuscator: CipherDeobfuscator,
    private val poTokenGenerator: PoTokenGenerator,
    private val visitorDataProvider: () -> String? = { MediaHttpClients.lastVisitorData },
    private val clientOrder: List<YouTubeClient> = YouTubeCapabilityClassifier.PRIORITY_CLIENT_ORDER
) : YouTubeStreamProbe {

    private data class CachedClassification(
        val result: YouTubeClassificationResult,
        val expiresAtMs: Long
    )

    private val classifier = YouTubeCapabilityClassifier(
        streamProbe = this,
        clientOrder = clientOrder
    )
    private val inFlightClassifications = ConcurrentHashMap<String, Deferred<YouTubeClassificationResult>>()
    private val classificationCache = ConcurrentHashMap<String, CachedClassification>()

    suspend fun classify(videoId: String): YouTubeClassificationResult {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) {
            return classifier.classify(cleanId)
        }
        val now = System.currentTimeMillis()
        classificationCache[cleanId]?.let { cached ->
            if (cached.expiresAtMs > now) {
                return cached.result
            }
            classificationCache.remove(cleanId, cached)
        }

        inFlightClassifications[cleanId]?.let { existing ->
            return existing.await()
        }

        val deferred = CompletableDeferred<YouTubeClassificationResult>()
        val raceWinner = inFlightClassifications.putIfAbsent(cleanId, deferred)
        if (raceWinner != null) {
            return raceWinner.await()
        }

        return try {
            val result = classifier.classify(cleanId)
            val ttlMs = if (result.status == YouTubeDownloadStatus.SUPPORTED) {
                POSITIVE_CACHE_TTL_MS
            } else {
                NEGATIVE_CACHE_TTL_MS
            }
            if (classificationCache.size >= MAX_CACHE_ENTRIES) {
                classificationCache.clear()
            }
            classificationCache[cleanId] = CachedClassification(
                result = result,
                expiresAtMs = System.currentTimeMillis() + ttlMs
            )
            deferred.complete(result)
            result
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            inFlightClassifications.remove(cleanId, deferred)
        }
    }

    suspend fun resolveStream(videoId: String): YouTubeStreamResult =
        classify(videoId).toStreamResult()

    override suspend fun probe(videoId: String, client: YouTubeClient): YouTubeStreamProbeResult {
        val sigTs = if (client.requiresCipherDeobfuscation) {
            cipherDeobfuscator.ensureSignatureTimestamp(videoId)
        } else {
            null
        }

        val sessionId = visitorDataProvider()?.takeIf { it.isNotBlank() }

        // Lazy PoToken gating: never touch PoTokenGenerator for Tier 1 clients
        var poTokenBundle = if (client.requiresPoToken) {
            poTokenGenerator.getPoTokens(videoId, sessionId ?: DEFAULT_VISITOR_ID, forceRecreate = false)
        } else {
            null
        }

        // Do not surface un-tokenized Tier 2 formats when PoToken minting is unavailable
        if (client.requiresPoToken && poTokenBundle == null) {
            return YouTubeStreamProbeResult(
                videoId = videoId,
                client = client,
                playabilityStatus = "BOT_CHECK_REQUIRED",
                errorReason = "Tier 2 PoToken unavailable for ${client.clientName}"
            )
        }

        var raw = transport.fetchPlayer(
            videoId = videoId,
            client = client,
            signatureTimestamp = sigTs,
            poToken = poTokenBundle?.playerPoToken,
            visitorData = sessionId
        )

        // If a PoToken-backed client failed due to bot-check/rejection, recreate PoToken once
        if (client.requiresPoToken && shouldRetryPoToken(raw)) {
            poTokenBundle = poTokenGenerator.getPoTokens(videoId, sessionId ?: DEFAULT_VISITOR_ID, forceRecreate = true)
            raw = transport.fetchPlayer(
                videoId = videoId,
                client = client,
                signatureTimestamp = sigTs,
                poToken = poTokenBundle?.playerPoToken,
                visitorData = sessionId
            )
        }

        if (raw == null) {
            return YouTubeStreamProbeResult(
                videoId = videoId,
                client = client,
                playabilityStatus = "ERROR",
                errorReason = "Empty InnerTube response for ${client.clientName}"
            )
        }

        val resolvedFormats = mutableListOf<YouTubeStreamFormat>()
        for (fmt in raw.formats) {
            val resolved = resolveFormat(
                fmt = fmt,
                client = client,
                videoId = videoId,
                streamingPoToken = poTokenBundle?.streamingPoToken
            )
            if (resolved == null && !fmt.hasDrmKeySystem && (!fmt.signatureCipher.isNullOrBlank() || client.supportsNParamTransform)) {
                // Cipher or n-transform failed for this client; abort remaining formats and rotate fast
                resolvedFormats.clear()
                break
            }
            if (resolved != null) {
                resolvedFormats.add(resolved)
            }
        }
        Log.d(
            "YouTubeStreamResolver",
            "client=${client.clientName} status=${raw.playabilityStatus} rawFormats=${raw.formats.size} resolved=${resolvedFormats.size}"
        )

        return YouTubeStreamProbeResult(
            videoId = videoId,
            client = client,
            playabilityStatus = raw.playabilityStatus,
            isDrmProtected = raw.drmIndicators.isNotEmpty(),
            drmIndicators = raw.drmIndicators,
            isLiveStream = raw.isLiveContent,
            formats = resolvedFormats,
            errorReason = raw.reason ?: if (resolvedFormats.isEmpty()) {
                "client=${client.clientName} status=${raw.playabilityStatus} rawFormats=${raw.formats.size} resolved=0"
            } else {
                null
            }
        )
    }

    private suspend fun resolveFormat(
        fmt: RawInnerTubeFormat,
        client: YouTubeClient,
        videoId: String,
        streamingPoToken: String?
    ): YouTubeStreamFormat? {
        if (fmt.hasDrmKeySystem) {
            return YouTubeStreamFormat(
                itag = fmt.itag,
                url = null,
                mimeType = fmt.mimeType,
                isDrmProtected = true
            )
        }

        val baseUrl = when {
            !fmt.url.isNullOrBlank() -> {
                if (client.supportsNParamTransform) {
                    cipherDeobfuscator.transformNParamStrict(fmt.url, videoId)
                } else {
                    fmt.url
                }
            }
            !fmt.signatureCipher.isNullOrBlank() -> {
                cipherDeobfuscator.deobfuscateStreamUrl(fmt.signatureCipher, videoId)
            }
            else -> null
        } ?: return null

        val finalUrl = if (client.requiresPoToken && !streamingPoToken.isNullOrBlank() && !baseUrl.contains("pot=")) {
            val sep = if (baseUrl.contains('?')) "&" else "?"
            "$baseUrl${sep}pot=$streamingPoToken"
        } else {
            baseUrl
        }

        val mime = fmt.mimeType.orEmpty()
        val codec = extractCodecFromMime(mime)
        val hasVideo = mime.startsWith("video/", ignoreCase = true)
        val hasAudio = mime.startsWith("audio/", ignoreCase = true) ||
            (hasVideo && isMuxedItag(fmt.itag))

        return YouTubeStreamFormat(
            itag = fmt.itag,
            url = finalUrl,
            mimeType = mime.substringBefore(';').trim().ifBlank { null },
            codec = codec,
            bitrate = fmt.bitrate,
            isDrmProtected = false,
            hasAudio = hasAudio,
            hasVideo = hasVideo,
            width = fmt.width,
            height = fmt.height,
            contentLength = fmt.contentLength,
            audioTrackId = fmt.audioTrackId
        )
    }

    private fun shouldRetryPoToken(raw: RawPlayerResponse?): Boolean {
        if (raw == null) return true
        val status = raw.playabilityStatus?.uppercase().orEmpty()
        return status == "LOGIN_REQUIRED" || status == "UNPLAYABLE" || status == "ERROR"
    }

    private fun extractCodecFromMime(mimeType: String): String? {
        val match = Regex("""codecs="([^"]+)"""").find(mimeType) ?: return null
        return match.groupValues.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    private fun isMuxedItag(itag: Int): Boolean = itag in MUXED_ITAGS

    companion object {
        private const val DEFAULT_VISITOR_ID = "CgticmF2ZW9fcG8"
        private const val POSITIVE_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val NEGATIVE_CACHE_TTL_MS = 60 * 1000L
        private const val MAX_CACHE_ENTRIES = 64
        private val MUXED_ITAGS = setOf(18, 22, 37, 38, 43, 44, 45, 46, 59, 78, 82, 83, 84, 85, 91, 92, 93, 94, 95, 96)
    }
}
