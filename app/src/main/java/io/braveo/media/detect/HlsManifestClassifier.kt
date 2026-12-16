package io.braveo.media.detect

import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.stableMediaId

internal data class ManifestClassification(
    val status: MediaDownloadStatus,
    val formats: List<MediaFormat> = emptyList(),
    val isMasterPlaylist: Boolean = false,
    val reason: String? = null
)

/**
 * Bounded, classification-only HLS playlist inspector.
 * Rejects encrypted playlists (#EXT-X-KEY / #EXT-X-SESSION-KEY with METHOD != NONE)
 * and malformed or oversized inputs without downloading segments.
 */
internal object HlsManifestClassifier {
    const val MAX_MANIFEST_BYTES = 512 * 1024
    const val MAX_LINES = 8_000

    private val METHOD_REGEX = Regex("""METHOD=([^,\s]+)""", RegexOption.IGNORE_CASE)
    private val RESOLUTION_REGEX = Regex("""RESOLUTION=(\d+)x(\d+)""", RegexOption.IGNORE_CASE)
    private val BANDWIDTH_REGEX = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)

    fun classify(manifestUrl: String, rawManifest: String): ManifestClassification {
        if (rawManifest.toByteArray(Charsets.UTF_8).size > MAX_MANIFEST_BYTES) {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "HLS manifest exceeds max size limit"
            )
        }

        val lines = rawManifest.lineSequence()
            .take(MAX_LINES + 1)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        if (lines.size > MAX_LINES) {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "HLS manifest exceeds max line count"
            )
        }

        if (lines.firstOrNull() != "#EXTM3U") {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "Missing #EXTM3U header"
            )
        }

        var isMaster = false
        var hasMediaTags = false
        val formats = mutableListOf<MediaFormat>()
        var variantIndex = 0

        for (line in lines) {
            if (line.startsWith("#EXT-X-KEY:", ignoreCase = true) ||
                line.startsWith("#EXT-X-SESSION-KEY:", ignoreCase = true)
            ) {
                val method = METHOD_REGEX.find(line)?.groupValues?.getOrNull(1)?.uppercase()
                if (method == null || method != "NONE") {
                    return ManifestClassification(
                        status = MediaDownloadStatus.PROTECTED,
                        reason = "Encrypted HLS playlist (METHOD=${method ?: "UNKNOWN"})"
                    )
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF:", ignoreCase = true)) {
                isMaster = true
                val resMatch = RESOLUTION_REGEX.find(line)
                val width = resMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
                val height = resMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
                val bandwidth = BANDWIDTH_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()
                formats.add(
                    MediaFormat(
                        id = stableMediaId("$manifestUrl#hls-$variantIndex"),
                        mimeType = "application/vnd.apple.mpegurl",
                        container = "hls",
                        width = width,
                        height = height,
                        bitrateBps = bandwidth,
                        hasAudio = true,
                        hasVideo = width != null || height != null,
                        contentLengthBytes = null
                    )
                )
                variantIndex++
            } else if (line.startsWith("#EXTINF:", ignoreCase = true) ||
                line.startsWith("#EXT-X-TARGETDURATION:", ignoreCase = true)
            ) {
                hasMediaTags = true
            }
        }

        if (!isMaster && !hasMediaTags) {
            return ManifestClassification(
                status = MediaDownloadStatus.UNKNOWN,
                reason = "Malformed HLS playlist without stream or segment tags"
            )
        }

        return ManifestClassification(
            status = MediaDownloadStatus.SUPPORTED,
            formats = formats,
            isMasterPlaylist = isMaster
        )
    }
}
