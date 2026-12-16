package io.braveo.media.youtube

import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaMetadata
import io.braveo.media.model.MediaSource
import io.braveo.media.model.YouTubeClassificationResult
import io.braveo.media.model.YouTubeClient
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.model.YouTubeStreamProbeResult
import io.braveo.media.model.YouTubeStreamResult
import io.braveo.media.model.stableMediaId

/**
 * Abstraction over permitted stream metadata lookups so capability
 * classification can be unit-tested deterministically without network I/O.
 */
fun interface YouTubeStreamProbe {
    suspend fun probe(videoId: String, client: YouTubeClient): YouTubeStreamProbeResult
}

/**
 * Classifies whether a YouTube video exposes explicitly permitted, non-DRM
 * downloadable streams without bypassing access controls or DRM.
 */
class YouTubeCapabilityClassifier(
    private val streamProbe: YouTubeStreamProbe,
    private val clientOrder: List<YouTubeClient> = DEFAULT_CLIENT_ORDER
) {
    suspend fun classify(videoId: String): YouTubeClassificationResult {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) {
            return YouTubeClassificationResult(
                videoId = cleanId,
                status = YouTubeDownloadStatus.UNKNOWN,
                reason = "Missing video ID"
            )
        }

        var lastInaccessibleReason: String? = null
        var sawDefinitiveInaccessible = false
        var lastError: String? = null

        for (client in clientOrder) {
            val probeResult = try {
                streamProbe.probe(cleanId, client)
            } catch (t: Throwable) {
                lastError = t.message ?: t::class.java.simpleName
                continue
            }

            if (probeResult.hasDrmSignals() ||
                (probeResult.formats.isNotEmpty() && probeResult.formats.all { it.isDrmProtected })
            ) {
                return YouTubeClassificationResult(
                    videoId = cleanId,
                    status = YouTubeDownloadStatus.PROTECTED,
                    client = client,
                    reason = probeResult.errorReason ?: "DRM-protected stream"
                )
            }

            if (probeResult.isLiveStream) {
                sawDefinitiveInaccessible = true
                lastInaccessibleReason = "Live streams are not downloadable"
                continue
            }

            val statusOk = probeResult.playabilityStatus == null ||
                probeResult.playabilityStatus.equals("OK", ignoreCase = true)

            val playable = probeResult.formats.filter { it.isPlayableHttpStream }
            if (statusOk && playable.isNotEmpty()) {
                return YouTubeClassificationResult(
                    videoId = cleanId,
                    status = YouTubeDownloadStatus.SUPPORTED,
                    client = client,
                    playableStreams = playable
                )
            }

            sawDefinitiveInaccessible = true
            lastInaccessibleReason = probeResult.errorReason
                ?: probeResult.playabilityStatus
                ?: "No playable stream URLs returned"
        }

        return if (sawDefinitiveInaccessible) {
            YouTubeClassificationResult(
                videoId = cleanId,
                status = YouTubeDownloadStatus.INACCESSIBLE,
                reason = lastInaccessibleReason
            )
        } else {
            YouTubeClassificationResult(
                videoId = cleanId,
                status = YouTubeDownloadStatus.UNKNOWN,
                reason = lastError ?: "Stream probe could not complete"
            )
        }
    }

    suspend fun classifyStream(videoId: String): YouTubeStreamResult =
        classify(videoId).toStreamResult()

    fun shouldShowDownloadButton(result: YouTubeClassificationResult): Boolean =
        result.status == YouTubeDownloadStatus.SUPPORTED

    fun shouldShowDownloadButton(result: YouTubeStreamResult): Boolean =
        result.isDownloadable

    fun toMediaDetectionResult(result: YouTubeClassificationResult): MediaDetectionResult {
        val client = result.client ?: YouTubeClient.WEB_REMIX
        val formats = result.playableStreams.mapIndexed { index, stream ->
            MediaFormat(
                id = stableMediaId("${result.videoId}#$index#itag=${stream.itag}#${stream.audioTrackId.orEmpty()}"),
                mimeType = stream.mimeType,
                container = stream.mimeType?.substringAfter('/')?.substringBefore(';')?.trim(),
                width = stream.width,
                height = stream.height,
                bitrateBps = stream.bitrate,
                hasAudio = stream.hasAudio,
                hasVideo = stream.hasVideo,
                contentLengthBytes = stream.contentLength?.takeIf { it > 0L },
                url = stream.url,
                itag = stream.itag
            )
        }
        return MediaDetectionResult(
            id = stableMediaId("youtube:${result.videoId}"),
            source = MediaSource.YouTube(result.videoId, client),
            kind = if (formats.any { it.hasVideo }) MediaKind.VIDEO else MediaKind.AUDIO,
            status = result.status.toMediaDownloadStatus(),
            formats = formats,
            metadata = MediaMetadata(),
            reason = result.reason
        )
    }

    companion object {
        val DEFAULT_CLIENT_ORDER = listOf(
            YouTubeClient.WEB_REMIX,
            YouTubeClient.WEB,
            YouTubeClient.ANDROID_VR
        )

        val PRIORITY_CLIENT_ORDER = listOf(
            YouTubeClient.VISIONOS,
            YouTubeClient.ANDROID_VR,
            YouTubeClient.TVHTML5,
            YouTubeClient.IOS,
            YouTubeClient.WEB_REMIX,
            YouTubeClient.WEB
        )
    }
}
