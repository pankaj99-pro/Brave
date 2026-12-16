/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Bounded-buffer HTTP Range + Content-Range stream downloader.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.download

import android.util.Log
import io.braveo.media.model.ClientHttpProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

data class StreamRecoveryTarget(
    val url: String,
    val httpProfile: ClientHttpProfile? = null
)

data class StreamDownloadResult(
    val file: File,
    val bytesWritten: Long,
    val totalBytes: Long?,
    val eTag: String?,
    val lastModified: String?
)

class HttpRangeMismatchException(message: String) : IllegalStateException(message)
class ExpiredStreamUrlException(val code: Int, message: String) : IllegalStateException(message)

/**
 * Downloads media streams into a staging `.part` file with bounded 64 KB buffers,
 * HTTP `Range` + `Content-Range` validation, `ETag`/`Last-Modified` tracking, and
 * 1-shot URL refresh on HTTP 403/410 expiration.
 */
class RangeStreamDownloader(
    private val httpClient: OkHttpClient,
    private val bufferSizeBytes: Int = DEFAULT_BUFFER_SIZE_BYTES,
    private val parallelSegments: Int = DEFAULT_PARALLEL_SEGMENTS,
    private val parallelThresholdBytes: Long = DEFAULT_PARALLEL_THRESHOLD_BYTES
) {
    suspend fun downloadToFile(
        url: String,
        targetFile: File,
        expectedETag: String? = null,
        httpProfile: ClientHttpProfile? = null,
        maxExpiryRetries: Int = 2,
        enableSegmentedDownload: Boolean = false,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
        onUrlExpired: (suspend () -> String?)? = null,
        onRecovery: (suspend (attempt: Int) -> StreamRecoveryTarget?)? = null
    ): StreamDownloadResult {
        var activeUrl = url
        var activeProfile = httpProfile
        var recoveryAttempts = 0

        while (true) {
            try {
                return executeDownload(
                    url = activeUrl,
                    targetFile = targetFile,
                    expectedETag = expectedETag,
                    httpProfile = activeProfile,
                    enableSegmentedDownload = enableSegmentedDownload,
                    onProgress = onProgress,
                    isCancelled = isCancelled
                )
            } catch (expired: ExpiredStreamUrlException) {
                if (recoveryAttempts >= maxExpiryRetries) throw expired
                val nextAttempt = recoveryAttempts + 1
                val recovered = onRecovery?.invoke(nextAttempt)
                    ?: onUrlExpired?.invoke()?.let { StreamRecoveryTarget(it, activeProfile) }
                    ?: throw expired
                activeUrl = recovered.url
                activeProfile = recovered.httpProfile ?: activeProfile
                recoveryAttempts = nextAttempt
            }
        }
    }

    internal fun buildRequest(
        url: String,
        existingBytes: Long,
        expectedETag: String?,
        httpProfile: ClientHttpProfile?
    ): Request {
        val reqBuilder = Request.Builder().url(url)
        httpProfile?.let { profile ->
            reqBuilder.header("User-Agent", profile.userAgent)
            profile.origin?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Origin", it) }
            profile.referer?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Referer", it) }
        }
        if (existingBytes > 0L) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
            if (!expectedETag.isNullOrBlank()) {
                reqBuilder.header("If-Range", expectedETag)
            }
        }
        return reqBuilder.build()
    }

    private suspend fun executeDownload(
        url: String,
        targetFile: File,
        expectedETag: String?,
        httpProfile: ClientHttpProfile?,
        enableSegmentedDownload: Boolean,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        isCancelled: () -> Boolean
    ): StreamDownloadResult = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()
        var existingBytes = if (targetFile.exists()) targetFile.length().coerceAtLeast(0L) else 0L

        if (enableSegmentedDownload && existingBytes == 0L && parallelSegments > 1) {
            val probe = probeRangeCapability(url, httpProfile)
            if (probe != null && probe.acceptsRanges && probe.contentLength >= parallelThresholdBytes) {
                val segmented = trySegmentedDownload(
                    url = url,
                    targetFile = targetFile,
                    totalBytes = probe.contentLength,
                    eTag = probe.eTag,
                    lastModified = probe.lastModified,
                    httpProfile = httpProfile,
                    onProgress = onProgress,
                    isCancelled = isCancelled
                )
                if (segmented != null) {
                    return@withContext segmented
                }
            }
        }

        val request = buildRequest(url, existingBytes, expectedETag, httpProfile)

        httpClient.newCall(request).execute().use { resp ->
            val code = resp.code
            if (code == 403 || code == 410) {
                val cParam = extractClientParam(url) ?: "unknown"
                val hasPot = url.contains("pot=")
                val xReason = resp.header("X-Reason")
                runCatching {
                    Log.w(
                        "RangeStreamDownloader",
                        "HTTP $code for ${redactUrlForLog(url)} c=$cParam hasPot=$hasPot xReason=$xReason"
                    )
                }
                throw ExpiredStreamUrlException(code, "Stream URL expired (HTTP $code)")
            }
            if (code == 416) {
                // Range not satisfiable -> restart from 0
                targetFile.delete()
                existingBytes = 0L
                return@withContext executeFreshDownload(url, targetFile, httpProfile, onProgress, isCancelled)
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP $code downloading stream")
            }

            val eTag = resp.header("ETag")
            val lastModified = resp.header("Last-Modified")

            val appendMode = if (existingBytes > 0L) {
                if (code == 206) {
                    val contentRange = resp.header("Content-Range")
                    val rangeStart = parseContentRangeStart(contentRange)
                    if (rangeStart == null || rangeStart != existingBytes) {
                        throw HttpRangeMismatchException(
                            "Invalid Content-Range '$contentRange' for offset $existingBytes"
                        )
                    }
                    true
                } else {
                    // Server ignored Range and returned 200 OK -> overwrite from 0
                    existingBytes = 0L
                    false
                }
            } else {
                false
            }

            val totalBytes = parseTotalLength(
                code = code,
                contentRange = resp.header("Content-Range"),
                contentLength = resp.body?.contentLength()?.takeIf { it > 0L },
                offset = existingBytes
            )

            val body = resp.body ?: throw IllegalStateException("Empty response body")
            val buffer = ByteArray(bufferSizeBytes)
            var downloaded = existingBytes

            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(targetFile, appendMode), bufferSizeBytes).use { output ->
                    while (!isCancelled()) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, totalBytes)
                    }
                    output.flush()
                }
            }

            if (isCancelled()) {
                throw InterruptedException("Download paused or cancelled")
            }

            return@withContext StreamDownloadResult(
                file = targetFile,
                bytesWritten = downloaded,
                totalBytes = totalBytes,
                eTag = eTag,
                lastModified = lastModified
            )
        }
    }

    private data class RangeProbe(
        val acceptsRanges: Boolean,
        val contentLength: Long,
        val eTag: String?,
        val lastModified: String?
    )

    private fun probeRangeCapability(url: String, httpProfile: ClientHttpProfile?): RangeProbe? {
        val reqBuilder = Request.Builder().url(url).head()
        httpProfile?.let { profile ->
            reqBuilder.header("User-Agent", profile.userAgent)
            profile.origin?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Origin", it) }
            profile.referer?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Referer", it) }
        }
        return runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val acceptRanges = resp.header("Accept-Ranges")
                    ?.contains("bytes", ignoreCase = true) == true
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                RangeProbe(
                    acceptsRanges = acceptRanges,
                    contentLength = contentLength,
                    eTag = resp.header("ETag"),
                    lastModified = resp.header("Last-Modified")
                )
            }
        }.getOrNull()
    }

    private class FallbackSingleStreamException : RuntimeException()

    private suspend fun trySegmentedDownload(
        url: String,
        targetFile: File,
        totalBytes: Long,
        eTag: String?,
        lastModified: String?,
        httpProfile: ClientHttpProfile?,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        isCancelled: () -> Boolean
    ): StreamDownloadResult? {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.seg.tmp")
        if (tempFile.exists()) tempFile.delete()
        val segmentCount = parallelSegments.coerceIn(2, 8)
        val chunkSize = totalBytes / segmentCount
        val totalDownloaded = AtomicLong(0L)

        return try {
            RandomAccessFile(tempFile, "rw").use { raf ->
                raf.setLength(totalBytes)
                val channel = raf.channel
                coroutineScope {
                    val jobs = (0 until segmentCount).map { idx ->
                        val start = idx * chunkSize
                        val end = if (idx == segmentCount - 1) totalBytes - 1L else ((idx + 1) * chunkSize - 1L)
                        async(Dispatchers.IO) {
                            val reqBuilder = Request.Builder().url(url)
                            httpProfile?.let { profile ->
                                reqBuilder.header("User-Agent", profile.userAgent)
                                profile.origin?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Origin", it) }
                                profile.referer?.takeIf { it.isNotBlank() }?.let { reqBuilder.header("Referer", it) }
                            }
                            reqBuilder.header("Range", "bytes=$start-$end")
                            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                                val code = resp.code
                                if (code == 403 || code == 410) {
                                    throw ExpiredStreamUrlException(code, "Stream URL expired (HTTP $code)")
                                }
                                if (code != 206) {
                                    throw FallbackSingleStreamException()
                                }
                                val body = resp.body ?: throw FallbackSingleStreamException()
                                val buf = ByteArray(bufferSizeBytes)
                                var writePos = start
                                body.byteStream().use { input ->
                                    while (!isCancelled()) {
                                        val read = input.read(buf)
                                        if (read < 0) break
                                        if (read == 0) continue
                                        val bb = ByteBuffer.wrap(buf, 0, read)
                                        while (bb.hasRemaining()) {
                                            writePos += channel.write(bb, writePos)
                                        }
                                        val nowTotal = totalDownloaded.addAndGet(read.toLong())
                                        onProgress(nowTotal, totalBytes)
                                    }
                                }
                                if (isCancelled()) throw InterruptedException("Download paused or cancelled")
                                val expectedSegmentBytes = (end - start) + 1L
                                if (writePos - start != expectedSegmentBytes) {
                                    throw FallbackSingleStreamException()
                                }
                            }
                        }
                    }
                    jobs.awaitAll()
                }
            }
            if (isCancelled()) throw InterruptedException("Download paused or cancelled")
            if (tempFile.length() != totalBytes) {
                tempFile.delete()
                return null
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            StreamDownloadResult(
                file = targetFile,
                bytesWritten = totalBytes,
                totalBytes = totalBytes,
                eTag = eTag,
                lastModified = lastModified
            )
        } catch (expired: ExpiredStreamUrlException) {
            tempFile.delete()
            throw expired
        } catch (interrupted: InterruptedException) {
            tempFile.delete()
            throw interrupted
        } catch (_: FallbackSingleStreamException) {
            tempFile.delete()
            null
        } catch (_: Throwable) {
            tempFile.delete()
            null
        }
    }

    private suspend fun executeFreshDownload(
        url: String,
        targetFile: File,
        httpProfile: ClientHttpProfile?,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        isCancelled: () -> Boolean
    ): StreamDownloadResult {
        val req = buildRequest(url, existingBytes = 0L, expectedETag = null, httpProfile = httpProfile)
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code} downloading stream")
            val body = resp.body ?: throw IllegalStateException("Empty response body")
            val totalBytes = body.contentLength().takeIf { it > 0L }
            val buffer = ByteArray(bufferSizeBytes)
            var downloaded = 0L
            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(targetFile, false), bufferSizeBytes).use { output ->
                    while (!isCancelled()) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, totalBytes)
                    }
                    output.flush()
                }
            }
            if (isCancelled()) throw InterruptedException("Download paused or cancelled")
            return StreamDownloadResult(
                file = targetFile,
                bytesWritten = downloaded,
                totalBytes = totalBytes,
                eTag = resp.header("ETag"),
                lastModified = resp.header("Last-Modified")
            )
        }
    }

    internal fun parseContentRangeStart(contentRange: String?): Long? {
        if (contentRange.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.find(contentRange.trim()) ?: return null
        return match.groupValues.getOrNull(1)?.toLongOrNull()
    }

    internal fun parseTotalLength(
        code: Int,
        contentRange: String?,
        contentLength: Long?,
        offset: Long
    ): Long? {
        if (code == 206 && !contentRange.isNullOrBlank()) {
            val match = CONTENT_RANGE_REGEX.find(contentRange.trim())
            val total = match?.groupValues?.getOrNull(3)?.toLongOrNull()
            if (total != null && total > 0L) return total
        }
        return contentLength?.let { if (code == 206) offset + it else it }
    }

    companion object {
        const val DEFAULT_BUFFER_SIZE_BYTES = 128 * 1024
        const val DEFAULT_PARALLEL_SEGMENTS = 4
        const val DEFAULT_PARALLEL_THRESHOLD_BYTES = 2L * 1024L * 1024L
        private val CONTENT_RANGE_REGEX = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)
        private val SENSITIVE_QUERY_REGEX = Regex("""([?&])(sig|s|n|pot|ip|expire)=([^&#]*)""", RegexOption.IGNORE_CASE)

        fun redactUrlForLog(url: String): String =
            SENSITIVE_QUERY_REGEX.replace(url) { match ->
                "${match.groupValues[1]}${match.groupValues[2]}=REDACTED"
            }

        private fun extractClientParam(url: String): String? =
            Regex("""[?&]c=([^&#]+)""").find(url)?.groupValues?.getOrNull(1)
    }
}
