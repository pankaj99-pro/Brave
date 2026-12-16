/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * DASH MPD manifest detector.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.detector

import io.braveo.media.detect.DashManifestClassifier
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaMetadata
import io.braveo.media.model.MediaSource
import io.braveo.media.model.stableMediaId

/**
 * Parses DASH MPD manifests (`AdaptationSet`, `Representation`, `SegmentTemplate`, `SegmentTimeline`)
 * and rejects DRM-protected streams (`ContentProtection`).
 */
class DashDetector {
    fun detect(mpdUrl: String, rawMpd: String): MediaDetectionResult {
        val result = DashManifestClassifier.classify(mpdUrl, rawMpd)
        val hasSegments = rawMpd.contains("SegmentTemplate", ignoreCase = true) ||
            rawMpd.contains("SegmentTimeline", ignoreCase = true) ||
            rawMpd.contains("BaseURL", ignoreCase = true)

        val status = if (result.status == MediaDownloadStatus.SUPPORTED &&
            result.formats.isEmpty() &&
            !hasSegments
        ) {
            MediaDownloadStatus.UNKNOWN
        } else {
            result.status
        }

        val reason = if (status == MediaDownloadStatus.UNKNOWN && result.reason == null) {
            "DASH manifest contains no playable representations or segments"
        } else {
            result.reason
        }

        return MediaDetectionResult(
            id = stableMediaId(mpdUrl),
            source = MediaSource.Dash(mpdUrl),
            kind = MediaKind.MANIFEST,
            status = status,
            formats = result.formats,
            metadata = MediaMetadata(mimeType = "application/dash+xml"),
            reason = reason
        )
    }
}
