package io.braveo.media.detect

import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaMetadata
import io.braveo.media.model.MediaSource
import io.braveo.media.model.stableMediaId
import java.net.URI

data class MediaProbeInput(
    val url: String,
    val mimeType: String? = null,
    val contentLengthBytes: Long? = null,
    val acceptsByteRanges: Boolean = false,
    val fileName: String? = null,
    val title: String? = null,
    val manifestBody: String? = null,
    val blobExportable: Boolean = false
)

/**
 * Deterministic classifier for HTTP/HTTPS progressive media, HLS/DASH manifests, and Blob URLs.
 * Never infers quality or file size without explicit evidence, and rejects non-HTTP(S) or
 * non-media responses cleanly.
 */
class MediaResourceClassifier {

    fun classify(input: MediaProbeInput): MediaDetectionResult {
        val rawUrl = input.url.trim()
        if (rawUrl.isEmpty()) {
            return unknownResult(rawUrl, "Empty URL")
        }

        if (rawUrl.startsWith("blob:", ignoreCase = true)) {
            return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = MediaSource.Blob(rawUrl, exportable = input.blobExportable),
                kind = MediaKind.UNKNOWN,
                status = if (input.blobExportable) {
                    MediaDownloadStatus.SUPPORTED
                } else {
                    MediaDownloadStatus.INACCESSIBLE
                },
                metadata = MediaMetadata(
                    title = input.title,
                    fileName = input.fileName,
                    mimeType = normalizeMime(input.mimeType),
                    contentLengthBytes = validSize(input.contentLengthBytes),
                    acceptsByteRanges = false
                ),
                reason = if (input.blobExportable) null else "MSE or non-exportable blob URL"
            )
        }

        val parsed = try {
            URI(rawUrl)
        } catch (_: Exception) {
            return unknownResult(rawUrl, "Malformed URL")
        }

        val scheme = parsed.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = MediaSource.Progressive(rawUrl, normalizeMime(input.mimeType)),
                kind = MediaKind.UNKNOWN,
                status = MediaDownloadStatus.UNSUPPORTED,
                reason = "Unsupported URL scheme: ${scheme ?: "none"}"
            )
        }
        if (parsed.host.isNullOrBlank()) {
            return unknownResult(rawUrl, "Missing host")
        }

        val mime = normalizeMime(input.mimeType)
        val ext = extractExtension(parsed.rawPath, input.fileName)
        val validBytes = validSize(input.contentLengthBytes)

        // Reject explicit web-document or API MIME types regardless of URL/extension hints.
        if (mime != null && mime in NON_MEDIA_MIME_TYPES) {
            return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = MediaSource.Progressive(rawUrl, mime),
                kind = MediaKind.UNKNOWN,
                status = MediaDownloadStatus.UNSUPPORTED,
                metadata = MediaMetadata(
                    title = input.title,
                    fileName = input.fileName,
                    mimeType = mime,
                    contentLengthBytes = validBytes,
                    acceptsByteRanges = input.acceptsByteRanges
                ),
                reason = "Non-media MIME type: $mime"
            )
        }

        if (isHlsResource(mime, ext)) {
            val source = MediaSource.Hls(rawUrl)
            val metadata = MediaMetadata(
                title = input.title,
                fileName = input.fileName,
                mimeType = mime ?: "application/vnd.apple.mpegurl",
                contentLengthBytes = validBytes,
                acceptsByteRanges = input.acceptsByteRanges
            )
            val body = input.manifestBody ?: return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = source,
                kind = MediaKind.MANIFEST,
                status = MediaDownloadStatus.UNKNOWN,
                metadata = metadata,
                reason = "HLS manifest requires inspection before download"
            )
            val manifestResult = HlsManifestClassifier.classify(rawUrl, body)
            return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = source,
                kind = MediaKind.MANIFEST,
                status = manifestResult.status,
                formats = manifestResult.formats,
                metadata = metadata,
                reason = manifestResult.reason
            )
        }

        if (isDashResource(mime, ext)) {
            val source = MediaSource.Dash(rawUrl)
            val metadata = MediaMetadata(
                title = input.title,
                fileName = input.fileName,
                mimeType = mime ?: "application/dash+xml",
                contentLengthBytes = validBytes,
                acceptsByteRanges = input.acceptsByteRanges
            )
            val body = input.manifestBody ?: return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = source,
                kind = MediaKind.MANIFEST,
                status = MediaDownloadStatus.UNKNOWN,
                metadata = metadata,
                reason = "DASH manifest requires inspection before download"
            )
            val manifestResult = DashManifestClassifier.classify(rawUrl, body)
            return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = source,
                kind = MediaKind.MANIFEST,
                status = manifestResult.status,
                formats = manifestResult.formats,
                metadata = metadata,
                reason = manifestResult.reason
            )
        }

        val resolvedMedia = resolveProgressiveMedia(mime, ext)
            ?: return MediaDetectionResult(
                id = stableMediaId(rawUrl),
                source = MediaSource.Progressive(rawUrl, mime),
                kind = MediaKind.UNKNOWN,
                status = MediaDownloadStatus.UNSUPPORTED,
                metadata = MediaMetadata(
                    title = input.title,
                    fileName = input.fileName,
                    mimeType = mime,
                    contentLengthBytes = validBytes,
                    acceptsByteRanges = input.acceptsByteRanges
                ),
                reason = "Not a recognized downloadable media resource"
            )

        val format = MediaFormat(
            id = stableMediaId("$rawUrl#${resolvedMedia.container}"),
            mimeType = resolvedMedia.effectiveMime,
            container = resolvedMedia.container,
            hasAudio = resolvedMedia.kind == MediaKind.AUDIO || resolvedMedia.kind == MediaKind.VIDEO,
            hasVideo = resolvedMedia.kind == MediaKind.VIDEO,
            contentLengthBytes = validBytes
        )
        return MediaDetectionResult(
            id = stableMediaId(rawUrl),
            source = MediaSource.Progressive(rawUrl, resolvedMedia.effectiveMime),
            kind = resolvedMedia.kind,
            status = MediaDownloadStatus.SUPPORTED,
            formats = listOf(format),
            metadata = MediaMetadata(
                title = input.title,
                fileName = input.fileName,
                mimeType = resolvedMedia.effectiveMime,
                contentLengthBytes = validBytes,
                acceptsByteRanges = input.acceptsByteRanges
            )
        )
    }

    private fun unknownResult(rawUrl: String, reason: String): MediaDetectionResult =
        MediaDetectionResult(
            id = stableMediaId(rawUrl),
            source = MediaSource.Progressive(rawUrl, null),
            kind = MediaKind.UNKNOWN,
            status = MediaDownloadStatus.UNKNOWN,
            reason = reason
        )

    private fun normalizeMime(raw: String?): String? =
        raw?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private fun validSize(bytes: Long?): Long? = bytes?.takeIf { it > 0L }

    private fun extractExtension(rawPath: String?, fileName: String?): String? {
        val candidate = fileName?.takeIf { it.contains('.') } ?: rawPath ?: return null
        val lastSegment = candidate.substringAfterLast('/')
        val dotIdx = lastSegment.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == lastSegment.length - 1) return null
        return lastSegment.substring(dotIdx + 1).lowercase()
    }

    private fun isHlsResource(mime: String?, ext: String?): Boolean =
        mime in HLS_MIME_TYPES ||
            ((mime == null || mime == OCTET_STREAM) && ext == "m3u8")

    private fun isDashResource(mime: String?, ext: String?): Boolean =
        mime in DASH_MIME_TYPES ||
            ((mime == null || mime == OCTET_STREAM) && ext == "mpd")

    private fun resolveProgressiveMedia(mime: String?, ext: String?): ResolvedProgressive? {
        if (mime != null && mime != OCTET_STREAM) {
            return PROGRESSIVE_MIME_MAP[mime]
        }
        if (ext != null) {
            return PROGRESSIVE_EXT_MAP[ext]
        }
        return null
    }

    private data class ResolvedProgressive(
        val effectiveMime: String,
        val container: String,
        val kind: MediaKind
    )

    companion object {
        private const val OCTET_STREAM = "application/octet-stream"

        private val NON_MEDIA_MIME_TYPES = setOf(
            "text/html",
            "application/xhtml+xml",
            "application/json",
            "text/json",
            "text/plain",
            "text/css",
            "application/javascript",
            "text/javascript",
            "application/xml",
            "text/xml"
        )

        private val HLS_MIME_TYPES = setOf(
            "application/vnd.apple.mpegurl",
            "application/x-mpegurl",
            "audio/mpegurl",
            "audio/x-mpegurl"
        )

        private val DASH_MIME_TYPES = setOf(
            "application/dash+xml"
        )

        private val PROGRESSIVE_MIME_MAP = mapOf(
            "video/mp4" to ResolvedProgressive("video/mp4", "mp4", MediaKind.VIDEO),
            "video/webm" to ResolvedProgressive("video/webm", "webm", MediaKind.VIDEO),
            "video/x-matroska" to ResolvedProgressive("video/x-matroska", "mkv", MediaKind.VIDEO),
            "video/quicktime" to ResolvedProgressive("video/quicktime", "mov", MediaKind.VIDEO),
            "audio/mp4" to ResolvedProgressive("audio/mp4", "m4a", MediaKind.AUDIO),
            "audio/x-m4a" to ResolvedProgressive("audio/mp4", "m4a", MediaKind.AUDIO),
            "audio/mpeg" to ResolvedProgressive("audio/mpeg", "mp3", MediaKind.AUDIO),
            "audio/mp3" to ResolvedProgressive("audio/mpeg", "mp3", MediaKind.AUDIO),
            "audio/aac" to ResolvedProgressive("audio/aac", "aac", MediaKind.AUDIO),
            "audio/ogg" to ResolvedProgressive("audio/ogg", "ogg", MediaKind.AUDIO),
            "audio/opus" to ResolvedProgressive("audio/opus", "opus", MediaKind.AUDIO),
            "audio/flac" to ResolvedProgressive("audio/flac", "flac", MediaKind.AUDIO),
            "audio/webm" to ResolvedProgressive("audio/webm", "webm", MediaKind.AUDIO)
        )

        private val PROGRESSIVE_EXT_MAP = mapOf(
            "mp4" to ResolvedProgressive("video/mp4", "mp4", MediaKind.VIDEO),
            "m4v" to ResolvedProgressive("video/mp4", "mp4", MediaKind.VIDEO),
            "webm" to ResolvedProgressive("video/webm", "webm", MediaKind.VIDEO),
            "mkv" to ResolvedProgressive("video/x-matroska", "mkv", MediaKind.VIDEO),
            "m4a" to ResolvedProgressive("audio/mp4", "m4a", MediaKind.AUDIO),
            "mp3" to ResolvedProgressive("audio/mpeg", "mp3", MediaKind.AUDIO),
            "aac" to ResolvedProgressive("audio/aac", "aac", MediaKind.AUDIO),
            "ogg" to ResolvedProgressive("audio/ogg", "ogg", MediaKind.AUDIO),
            "opus" to ResolvedProgressive("audio/opus", "opus", MediaKind.AUDIO),
            "flac" to ResolvedProgressive("audio/flac", "flac", MediaKind.AUDIO)
        )
    }
}
