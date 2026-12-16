/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * HLS master/media playlist & audio rendition detector.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.detector

import io.braveo.media.detect.HlsManifestClassifier
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaMetadata
import io.braveo.media.model.MediaSource
import io.braveo.media.model.stableMediaId

/**
 * Parses HLS master/media playlists, extracts video variants and `#EXT-X-MEDIA:TYPE=AUDIO`
 * audio renditions, and rejects encrypted streams (`#EXT-X-KEY` with `METHOD != NONE`).
 */
class HlsDetector {
    private val audioNameRegex = Regex("""NAME="([^"]+)"""")
    private val audioLangRegex = Regex("""LANGUAGE="([^"]+)"""")

    fun detect(manifestUrl: String, rawManifest: String): MediaDetectionResult {
        val base = HlsManifestClassifier.classify(manifestUrl, rawManifest)
        if (base.status != MediaDownloadStatus.SUPPORTED) {
            return MediaDetectionResult(
                id = stableMediaId(manifestUrl),
                source = MediaSource.Hls(manifestUrl),
                kind = MediaKind.MANIFEST,
                status = base.status,
                formats = base.formats,
                metadata = MediaMetadata(mimeType = "application/vnd.apple.mpegurl"),
                reason = base.reason
            )
        }

        val audioRenditions = parseAudioRenditions(manifestUrl, rawManifest)
        return MediaDetectionResult(
            id = stableMediaId(manifestUrl),
            source = MediaSource.Hls(manifestUrl),
            kind = MediaKind.MANIFEST,
            status = MediaDownloadStatus.SUPPORTED,
            formats = base.formats + audioRenditions,
            metadata = MediaMetadata(mimeType = "application/vnd.apple.mpegurl")
        )
    }

    private fun parseAudioRenditions(manifestUrl: String, rawManifest: String): List<MediaFormat> {
        val list = mutableListOf<MediaFormat>()
        var idx = 0
        rawManifest.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-MEDIA:", ignoreCase = true) &&
                line.contains("TYPE=AUDIO", ignoreCase = true)
            ) {
                val lang = audioLangRegex.find(line)?.groupValues?.getOrNull(1)
                val name = audioNameRegex.find(line)?.groupValues?.getOrNull(1) ?: lang ?: "Audio $idx"
                list.add(
                    MediaFormat(
                        id = stableMediaId("$manifestUrl#hls-audio-$idx-$name"),
                        mimeType = "audio/mp4",
                        container = "hls",
                        hasAudio = true,
                        hasVideo = false
                    )
                )
                idx++
            }
        }
        return list
    }
}
