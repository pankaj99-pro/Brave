/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Progressive media header + URL detector.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.detector

import io.braveo.media.detect.MediaProbeInput
import io.braveo.media.detect.MediaResourceClassifier
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaMetadata
import io.braveo.media.model.MediaSource
import io.braveo.media.model.stableMediaId

/**
 * Inspects HTTP response headers (`Content-Type`, `Content-Length`, `Accept-Ranges`)
 * and URLs for MP4, WebM, M4A, MP3, AAC, OGG, and FLAC without trusting file extensions alone.
 */
class ProgressiveDetector(
    private val classifier: MediaResourceClassifier = MediaResourceClassifier()
) {
    fun detect(
        url: String,
        headers: Map<String, String> = emptyMap(),
        fileName: String? = null,
        title: String? = null
    ): MediaDetectionResult {
        val normalizedHeaders = headers.entries.associate { it.key.lowercase() to it.value }
        val contentType = normalizedHeaders["content-type"]?.substringBefore(';')?.trim()?.lowercase()
        val contentLength = normalizedHeaders["content-length"]?.trim()?.toLongOrNull()
        val acceptRanges = normalizedHeaders["accept-ranges"]?.contains("bytes", ignoreCase = true) == true

        // Never trust file extension when Content-Type explicitly indicates non-media
        if (contentType != null && !isProgressiveMediaMime(contentType)) {
            return MediaDetectionResult(
                id = stableMediaId(url),
                source = MediaSource.Progressive(url, contentType),
                kind = MediaKind.UNKNOWN,
                status = MediaDownloadStatus.UNSUPPORTED,
                metadata = MediaMetadata(
                    title = title,
                    fileName = fileName,
                    mimeType = contentType,
                    contentLengthBytes = contentLength?.takeIf { it > 0L },
                    acceptsByteRanges = acceptRanges
                ),
                reason = "Non-media Content-Type: $contentType"
            )
        }

        // Delegate to MediaResourceClassifier for URL/extension + FLAC/M4A/OGG/AAC/MP3/MP4/WebM support
        val result = classifier.classify(
            MediaProbeInput(
                url = url,
                mimeType = contentType,
                contentLengthBytes = contentLength,
                acceptsByteRanges = acceptRanges,
                fileName = fileName,
                title = title
            )
        )
        if (result.status == MediaDownloadStatus.SUPPORTED) return result

        // Explicitly support audio/flac & audio/x-flac if not covered by base classifier
        if (contentType in EXTRA_SUPPORTED_MIMES) {
            return MediaDetectionResult(
                id = stableMediaId(url),
                source = MediaSource.Progressive(url, contentType),
                kind = MediaKind.AUDIO,
                status = MediaDownloadStatus.SUPPORTED,
                metadata = MediaMetadata(
                    title = title,
                    fileName = fileName,
                    mimeType = contentType,
                    contentLengthBytes = contentLength?.takeIf { it > 0L },
                    acceptsByteRanges = acceptRanges
                )
            )
        }
        return result
    }

    private fun isProgressiveMediaMime(mime: String): Boolean =
        mime in SUPPORTED_MIMES || mime.startsWith("video/") || mime.startsWith("audio/")

    companion object {
        private val EXTRA_SUPPORTED_MIMES = setOf("audio/flac", "audio/x-flac", "audio/aac", "audio/x-m4a")
        private val SUPPORTED_MIMES = setOf(
            "video/mp4", "video/webm", "audio/mp4", "audio/mpeg", "audio/mp3",
            "audio/aac", "audio/ogg", "audio/opus", "audio/flac", "audio/x-flac", "audio/x-m4a"
        )
    }
}
