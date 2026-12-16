package com.fullscreen.tube.browser.download

import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaQualityOption
import io.braveo.media.model.MediaSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class RangeValidationResult(
    val canAppend: Boolean,
    val totalBytes: Long? = null,
    val reason: String? = null
)

/**
 * Pure HTTP Range + entity-validator helper so resumed transfers never append to a
 * modified or non-partial server response.
 */
internal object HttpRangeValidator {
    private val CONTENT_RANGE_REGEX = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)

    fun validateResumeResponse(
        statusCode: Int,
        expectedOffset: Long,
        contentRangeHeader: String?,
        expectedETag: String?,
        responseETag: String?,
        expectedLastModified: String?,
        responseLastModified: String?
    ): RangeValidationResult {
        if (expectedOffset <= 0L) {
            return RangeValidationResult(canAppend = false, reason = "No partial offset to resume")
        }
        if (statusCode != HttpURLConnection.HTTP_PARTIAL) {
            return RangeValidationResult(
                canAppend = false,
                reason = "Server returned HTTP $statusCode instead of 206 Partial Content"
            )
        }
        if (!expectedETag.isNullOrBlank() && !responseETag.isNullOrBlank() && expectedETag != responseETag) {
            return RangeValidationResult(
                canAppend = false,
                reason = "Resource ETag changed since pause"
            )
        }
        if (!expectedLastModified.isNullOrBlank() && !responseLastModified.isNullOrBlank() && expectedLastModified != responseLastModified) {
            return RangeValidationResult(
                canAppend = false,
                reason = "Resource Last-Modified changed since pause"
            )
        }
        val match = contentRangeHeader?.trim()?.let { CONTENT_RANGE_REGEX.matchEntire(it) }
            ?: return RangeValidationResult(canAppend = false, reason = "Missing or invalid Content-Range header")
        val rangeStart = match.groupValues[1].toLongOrNull()
        val total = match.groupValues[3].toLongOrNull()
        if (rangeStart != expectedOffset) {
            return RangeValidationResult(
                canAppend = false,
                reason = "Content-Range start ($rangeStart) does not match offset ($expectedOffset)"
            )
        }
        return RangeValidationResult(canAppend = true, totalBytes = total)
    }
}

internal sealed class EnqueueMediaResult {
    data class Enqueued(val item: DownloadItem, val deduplicated: Boolean = false) : EnqueueMediaResult()
    data class Rejected(val reason: String) : EnqueueMediaResult()
}

/**
 * Integrates [MediaDetectionResult] and [MediaQualityOption] into BraveO's single
 * [BrowserDownloadEngine] + [DownloadRepository] lifecycle without duplicating managers.
 */
internal class MediaDownloadOrchestrator(
    private val engine: BrowserDownloadEngine,
    private val repository: DownloadRepository
) {

    fun enqueueOption(
        detection: MediaDetectionResult,
        option: MediaQualityOption,
        userAgent: String? = null
    ): EnqueueMediaResult {
        if (!detection.isDownloadEligible) {
            return EnqueueMediaResult.Rejected(
                detection.reason ?: "Media resource is not eligible for download (${detection.status})"
            )
        }

        val sourceUrl = when (val src = detection.source) {
            is MediaSource.Progressive -> src.url
            is MediaSource.Hls -> src.manifestUrl
            is MediaSource.Dash -> src.mpdUrl
            is MediaSource.YouTube -> return EnqueueMediaResult.Rejected(
                "No permitted direct stream URL exposed for this YouTube item"
            )
            is MediaSource.Blob -> return EnqueueMediaResult.Rejected(
                "Blob downloads must be triggered from the active WebView session"
            )
        }

        if (!sourceUrl.startsWith("http://", ignoreCase = true) &&
            !sourceUrl.startsWith("https://", ignoreCase = true)
        ) {
            return EnqueueMediaResult.Rejected("Unsupported download URL scheme")
        }

        repository.findActiveDuplicate(sourceUrl, option.label)?.let { existing ->
            return EnqueueMediaResult.Enqueued(existing, deduplicated = true)
        }

        if (detection.source is MediaSource.Hls || detection.source is MediaSource.Dash) {
            return EnqueueMediaResult.Rejected(
                "Segmented HLS/DASH downloading is not enabled in this build"
            )
        }

        val mime = option.videoFormat?.mimeType
            ?: option.audioFormat?.mimeType
            ?: detection.metadata.mimeType
        val totalBytes = option.estimatedBytes ?: detection.metadata.contentLengthBytes

        val item = engine.enqueueHttpDownload(
            url = sourceUrl,
            userAgent = userAgent,
            mimeType = mime,
            qualityLabel = option.label,
            totalBytes = totalBytes
        ) ?: return EnqueueMediaResult.Rejected("Failed to enqueue HTTP download")

        return EnqueueMediaResult.Enqueued(item, deduplicated = false)
    }

    /**
     * Streams an HTTP/HTTPS resource to [tempFile] with bounded memory (32 KB buffer),
     * exponential backoff on transient [IOException]s, and strict [HttpRangeValidator]
     * checks when resuming from an existing partial file.
     */
    suspend fun streamWithRetry(
        itemId: String,
        url: String,
        tempFile: File,
        userAgent: String? = null,
        maxAttempts: Int = 3
    ): Result<File> {
        var attempt = 0
        var lastError: Throwable? = null
        while (attempt < maxAttempts) {
            attempt++
            try {
                downloadOnce(itemId, url, tempFile, userAgent)
                return Result.success(tempFile)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ioe: IOException) {
                lastError = ioe
                if (attempt < maxAttempts) {
                    delay(1_000L * (1 shl (attempt - 1)))
                }
            } catch (t: Throwable) {
                runCatching { tempFile.delete() }
                return Result.failure(t)
            }
        }
        return Result.failure(lastError ?: IOException("Download failed after $maxAttempts attempts"))
    }

    private fun downloadOnce(
        itemId: String,
        url: String,
        tempFile: File,
        userAgent: String?
    ) {
        val currentItem = repository.downloads.value.firstOrNull { it.id == itemId }
        val existingOffset = if (tempFile.exists()) tempFile.length() else 0L
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            if (!userAgent.isNullOrBlank()) {
                setRequestProperty("User-Agent", userAgent)
            }
            if (existingOffset > 0L) {
                setRequestProperty("Range", "bytes=$existingOffset-")
            }
        }

        try {
            val status = connection.responseCode
            val eTag = connection.getHeaderField("ETag")
            val lastMod = connection.getHeaderField("Last-Modified")
            var append = false
            var totalBytes: Long? = null

            if (existingOffset > 0L) {
                val validation = HttpRangeValidator.validateResumeResponse(
                    statusCode = status,
                    expectedOffset = existingOffset,
                    contentRangeHeader = connection.getHeaderField("Content-Range"),
                    expectedETag = currentItem?.eTag,
                    responseETag = eTag,
                    expectedLastModified = currentItem?.lastModified,
                    responseLastModified = lastMod
                )
                if (validation.canAppend) {
                    append = true
                    totalBytes = validation.totalBytes
                } else {
                    // Resource changed or server ignored Range: start clean rather than corrupting file.
                    runCatching { tempFile.delete() }
                    if (status != HttpURLConnection.HTTP_OK) {
                        throw IOException(validation.reason ?: "Resume rejected (HTTP $status)")
                    }
                    totalBytes = connection.contentLengthLong.takeIf { it > 0L }
                }
            } else {
                if (status !in 200..299) {
                    throw IOException("Unexpected HTTP status $status")
                }
                totalBytes = connection.contentLengthLong.takeIf { it > 0L }
            }

            tempFile.parentFile?.mkdirs()
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            var written = if (append) existingOffset else 0L

            connection.inputStream.use { input ->
                FileOutputStream(tempFile, append).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        repository.updateProgress(itemId, written, totalBytes)
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val STREAM_BUFFER_BYTES = 32 * 1024
    }
}
