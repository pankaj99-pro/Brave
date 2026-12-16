/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Blob URL vs MSE-backed stream classifier.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.detector

import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaMetadata
import io.braveo.media.model.MediaSource
import io.braveo.media.model.stableMediaId
import java.net.URI

enum class BlobClassificationStatus {
    EXPORTABLE,
    INACCESSIBLE_SOURCE
}

data class BlobClassification(
    val status: BlobClassificationStatus,
    val detectionResult: MediaDetectionResult
)

/**
 * Distinguishes exportable same-origin `blob:` URLs from MSE-backed or cross-origin
 * streams (`INACCESSIBLE_SOURCE`).
 */
class BlobClassifier {
    fun classify(
        blobUrl: String,
        pageOrigin: String?,
        isMseBacked: Boolean,
        mimeType: String? = null,
        contentLengthBytes: Long? = null
    ): BlobClassification {
        val cleanBlob = blobUrl.trim()
        val blobOrigin = extractBlobOrigin(cleanBlob)
        val sameOrigin = !pageOrigin.isNullOrBlank() &&
            blobOrigin != null &&
            blobOrigin.equals(normalizeOrigin(pageOrigin), ignoreCase = true)

        val exportable = cleanBlob.startsWith("blob:", ignoreCase = true) &&
            !isMseBacked &&
            sameOrigin

        val status = if (exportable) {
            BlobClassificationStatus.EXPORTABLE
        } else {
            BlobClassificationStatus.INACCESSIBLE_SOURCE
        }

        val reason = when {
            isMseBacked -> "INACCESSIBLE_SOURCE: MediaSource (MSE) backed blob"
            !sameOrigin -> "INACCESSIBLE_SOURCE: Cross-origin or missing origin"
            else -> null
        }

        val result = MediaDetectionResult(
            id = stableMediaId(cleanBlob),
            source = MediaSource.Blob(cleanBlob, exportable = exportable),
            kind = MediaKind.UNKNOWN,
            status = if (exportable) MediaDownloadStatus.SUPPORTED else MediaDownloadStatus.INACCESSIBLE,
            metadata = MediaMetadata(
                mimeType = mimeType,
                contentLengthBytes = contentLengthBytes?.takeIf { it > 0L },
                acceptsByteRanges = false
            ),
            reason = reason
        )
        return BlobClassification(status, result)
    }

    private fun extractBlobOrigin(blobUrl: String): String? {
        if (!blobUrl.startsWith("blob:", ignoreCase = true)) return null
        val inner = blobUrl.substring(5)
        return normalizeOrigin(inner)
    }

    private fun normalizeOrigin(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val portPart = if (uri.port > 0) ":${uri.port}" else ""
        return "$scheme://$host$portPart"
    }
}
