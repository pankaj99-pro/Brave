/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * WorkManager + Foreground notification worker for adaptive media downloads.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.fullscreen.tube.R
import io.braveo.media.download.db.MediaDownloadDatabase
import io.braveo.media.download.db.MediaDownloadEntity
import io.braveo.media.download.db.MediaDownloadState
import io.braveo.media.model.ClientHttpProfile
import io.braveo.media.model.YouTubeClient
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.youtube.InnerTubeClientSpec
import io.braveo.media.youtube.MediaHttpClients
import io.braveo.media.youtube.OkHttpInnerTubeTransport
import io.braveo.media.youtube.YouTubeCapabilityClassifier
import io.braveo.media.youtube.YouTubeStreamResolver
import io.braveo.media.youtube.cipher.CipherDeobfuscator
import io.braveo.media.youtube.cipher.CipherExtractor
import io.braveo.media.youtube.cipher.CipherWebView
import io.braveo.media.youtube.cipher.DynamicPlayerJsEngine
import io.braveo.media.youtube.cipher.OkHttpPlayerJsSource
import io.braveo.media.youtube.potoken.PoTokenGenerator
import io.braveo.media.youtube.potoken.PoTokenWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MediaDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val dao by lazy { MediaDownloadDatabase.getInstance(applicationContext).mediaDownloadDao() }
    private val httpClient get() = MediaHttpClients.downloadClient
    private val downloader by lazy { RangeStreamDownloader(httpClient) }
    private val muxerPipeline by lazy { MediaMuxerPipeline(applicationContext) }

    override suspend fun doWork(): Result {
        val downloadId = inputData.getString(KEY_DOWNLOAD_ID) ?: return Result.failure()
        val entity = dao.getById(downloadId) ?: return Result.failure()

        if (entity.state == MediaDownloadState.CANCELLED.name ||
            entity.state == MediaDownloadState.PAUSED.name
        ) {
            return Result.success()
        }

        ensureNotificationChannel()
        setForeground(createForegroundInfo(entity.fileName, 0, indeterminate = true))

        val stagingDir = File(applicationContext.filesDir, "media_staging/$downloadId").apply { mkdirs() }
        val videoPartFile = File(stagingDir, "video.part")
        val audioPartFile = File(stagingDir, "audio.part")
        val muxedTempFile = File(stagingDir, "muxed_${entity.fileName}")
        val checkpointStore = DownloadStageCheckpointStore(File(stagingDir, "checkpoint.json"))
        var checkpoint = checkpointStore.read()
        var currentStage = DownloadStage.VIDEO_DOWNLOAD

        val initialProfile = resolveHttpProfile(entity.clientName)
        val recoveryClients = buildRotatedClientList(entity.clientName)

        return try {
            dao.updateProgress(
                id = downloadId,
                state = MediaDownloadState.DOWNLOADING.name,
                downloadedBytes = entity.downloadedBytes,
                totalBytes = entity.totalBytes,
                updatedAtMs = System.currentTimeMillis()
            )
            MediaDownloadCoordinator.notifyDownloading(downloadId)

            val lastNotifiedPercent = AtomicInteger(-1)
            val lastUiUpdateMs = AtomicLong(0L)
            val lastUiUpdateBytes = AtomicLong(0L)
            val lastDbUpdateMs = AtomicLong(0L)
            val lastDbUpdateBytes = AtomicLong(0L)
            val knownTotalBytes = entity.totalBytes
            val checkpointLock = Any()

            suspend fun reportCombinedProgress(combinedDownloaded: Long, combinedTotal: Long?) {
                val now = System.currentTimeMillis()
                val prevUiMs = lastUiUpdateMs.get()
                val prevUiBytes = lastUiUpdateBytes.get()
                if ((now - prevUiMs >= 250L || combinedDownloaded - prevUiBytes >= 256L * 1024L) &&
                    lastUiUpdateMs.compareAndSet(prevUiMs, now)
                ) {
                    lastUiUpdateBytes.set(combinedDownloaded)
                    MediaDownloadCoordinator.notifyProgress(downloadId, combinedDownloaded, combinedTotal)
                }

                val prevDbMs = lastDbUpdateMs.get()
                val prevDbBytes = lastDbUpdateBytes.get()
                if ((now - prevDbMs >= 500L || combinedDownloaded - prevDbBytes >= 512L * 1024L) &&
                    lastDbUpdateMs.compareAndSet(prevDbMs, now)
                ) {
                    lastDbUpdateBytes.set(combinedDownloaded)
                    dao.updateProgress(
                        downloadId,
                        MediaDownloadState.DOWNLOADING.name,
                        combinedDownloaded,
                        combinedTotal,
                        now
                    )
                }
                val pct = if (combinedTotal != null && combinedTotal > 0L) {
                    ((combinedDownloaded * 100L) / combinedTotal).toInt().coerceIn(0, 99)
                } else {
                    -1
                }
                val prevPct = lastNotifiedPercent.get()
                if (pct != prevPct && (pct == -1 || pct % 5 == 0) && lastNotifiedPercent.compareAndSet(prevPct, pct)) {
                    setForegroundAsync(createForegroundInfo(entity.fileName, pct.coerceAtLeast(0), pct < 0))
                }
            }

            val finalFile: File
            val finalMime: String
            var finalTotalBytes: Long? = knownTotalBytes

            if (!entity.audioSourceUrl.isNullOrBlank()) {
                val videoDownloadedRef = AtomicLong(
                    if (checkpoint.canReuseVideo(videoPartFile)) videoPartFile.length() else 0L
                )
                val audioDownloadedRef = AtomicLong(
                    if (checkpoint.canReuseAudio(audioPartFile)) audioPartFile.length() else 0L
                )
                val videoKnownTotalRef = AtomicLong(checkpoint.videoTotalBytes ?: -1L)
                val audioKnownTotalRef = AtomicLong(checkpoint.audioTotalBytes ?: -1L)

                fun combinedTotalOrNull(): Long? {
                    val combinedDownloaded = videoDownloadedRef.get() + audioDownloadedRef.get()
                    val vT = videoKnownTotalRef.get().takeIf { it > 0L }
                    val aT = audioKnownTotalRef.get().takeIf { it > 0L }
                    val sumTotal = if (vT != null && aT != null) vT + aT else null
                    return knownTotalBytes?.takeIf { it >= combinedDownloaded } ?: sumTotal
                }

                val (videoBytes, videoTotalBytes, audioBytes, audioTotalBytes) = coroutineScope {
                    val videoDeferred = async(Dispatchers.IO) {
                        if (checkpoint.canReuseVideo(videoPartFile)) {
                            val len = videoPartFile.length()
                            len to (checkpoint.videoTotalBytes ?: len)
                        } else {
                            currentStage = DownloadStage.VIDEO_DOWNLOAD
                            val videoResult = downloader.downloadToFile(
                                url = entity.sourceUrl,
                                targetFile = videoPartFile,
                                expectedETag = entity.eTag,
                                httpProfile = initialProfile,
                                maxExpiryRetries = 2,
                                enableSegmentedDownload = true,
                                isCancelled = { isStopped },
                                onRecovery = { attempt ->
                                    recoverStreamUrl(entity, isAudio = false, recoveryClients, attempt)
                                },
                                onProgress = { downloaded, videoTotal ->
                                    videoDownloadedRef.set(downloaded)
                                    if (videoTotal != null && videoTotal > 0L) videoKnownTotalRef.set(videoTotal)
                                    reportCombinedProgress(
                                        videoDownloadedRef.get() + audioDownloadedRef.get(),
                                        combinedTotalOrNull()
                                    )
                                }
                            )
                            val bytes = videoResult.bytesWritten
                            val total = videoResult.totalBytes ?: bytes
                            synchronized(checkpointLock) {
                                checkpoint = checkpoint.copy(
                                    videoCompleted = true,
                                    videoBytes = bytes,
                                    videoTotalBytes = total,
                                    failedStage = null
                                )
                                checkpointStore.write(checkpoint)
                            }
                            bytes to total
                        }
                    }

                    val audioDeferred = async(Dispatchers.IO) {
                        if (checkpoint.canReuseAudio(audioPartFile)) {
                            val len = audioPartFile.length()
                            len to (checkpoint.audioTotalBytes ?: len)
                        } else {
                            val audioResult = downloader.downloadToFile(
                                url = entity.audioSourceUrl,
                                targetFile = audioPartFile,
                                httpProfile = initialProfile,
                                maxExpiryRetries = 2,
                                enableSegmentedDownload = true,
                                isCancelled = { isStopped },
                                onRecovery = { attempt ->
                                    recoverStreamUrl(entity, isAudio = true, recoveryClients, attempt)
                                },
                                onProgress = { downloaded, audioTotal ->
                                    audioDownloadedRef.set(downloaded)
                                    if (audioTotal != null && audioTotal > 0L) audioKnownTotalRef.set(audioTotal)
                                    reportCombinedProgress(
                                        videoDownloadedRef.get() + audioDownloadedRef.get(),
                                        combinedTotalOrNull()
                                    )
                                }
                            )
                            val bytes = audioResult.bytesWritten
                            val total = audioResult.totalBytes ?: bytes
                            synchronized(checkpointLock) {
                                checkpoint = checkpoint.copy(
                                    audioCompleted = true,
                                    audioBytes = bytes,
                                    audioTotalBytes = total,
                                    failedStage = null
                                )
                                checkpointStore.write(checkpoint)
                            }
                            bytes to total
                        }
                    }

                    val (vB, vT) = videoDeferred.await()
                    val (aB, aT) = audioDeferred.await()
                    listOf(vB, vT, aB, aT)
                }

                finalTotalBytes = knownTotalBytes ?: (videoBytes + audioBytes)
                dao.updateProgress(
                    downloadId,
                    MediaDownloadState.MUXING.name,
                    videoBytes + audioBytes,
                    finalTotalBytes,
                    System.currentTimeMillis()
                )

                if (checkpoint.canReuseMuxed(muxedTempFile)) {
                    finalFile = muxedTempFile
                    finalMime = checkpoint.muxedMimeType ?: entity.mimeType
                } else {
                    currentStage = DownloadStage.MUXING
                    if (muxedTempFile.exists()) muxedTempFile.delete()
                    MediaDownloadCoordinator.notifyMuxing(downloadId)
                    setForegroundAsync(createForegroundInfo("Muxing ${entity.fileName}", 100, indeterminate = true))

                    val outSpec = muxerPipeline.resolveOutputSpec(entity.mimeType, entity.audioMimeType)
                    if (outSpec !is MuxedOutputSpec.Supported) {
                        val reason = (outSpec as MuxedOutputSpec.Unsupported).reason
                        checkpointStore.write(checkpoint.copy(failedStage = DownloadStage.MUXING))
                        dao.markFailed(downloadId, reason, System.currentTimeMillis())
                        MediaDownloadCoordinator.notifyFailed(downloadId, reason)
                        return Result.failure()
                    }
                    finalMime = outSpec.mimeType
                    finalFile = muxerPipeline.mux(
                        videoFile = videoPartFile,
                        audioFile = audioPartFile,
                        outputFile = muxedTempFile,
                        videoMime = entity.mimeType,
                        audioMime = entity.audioMimeType
                    ).getOrThrow()
                    synchronized(checkpointLock) {
                        checkpoint = checkpoint.copy(
                            muxedCompleted = true,
                            muxedMimeType = finalMime,
                            failedStage = null
                        )
                        checkpointStore.write(checkpoint)
                    }
                }
            } else {
                val videoBytes: Long
                val videoTotalBytes: Long
                if (checkpoint.canReuseVideo(videoPartFile)) {
                    videoBytes = videoPartFile.length()
                    videoTotalBytes = checkpoint.videoTotalBytes ?: videoBytes
                } else {
                    currentStage = DownloadStage.VIDEO_DOWNLOAD
                    val videoResult = downloader.downloadToFile(
                        url = entity.sourceUrl,
                        targetFile = videoPartFile,
                        expectedETag = entity.eTag,
                        httpProfile = initialProfile,
                        maxExpiryRetries = 2,
                        enableSegmentedDownload = true,
                        isCancelled = { isStopped },
                        onRecovery = { attempt ->
                            val primaryIsAudio = entity.mimeType.startsWith("audio/", ignoreCase = true)
                            recoverStreamUrl(entity, isAudio = primaryIsAudio, recoveryClients, attempt)
                        },
                        onProgress = { downloaded, videoTotal ->
                            val effectiveTotal = knownTotalBytes?.takeIf { it >= downloaded } ?: videoTotal
                            reportCombinedProgress(downloaded, effectiveTotal)
                        }
                    )
                    videoBytes = videoResult.bytesWritten
                    videoTotalBytes = videoResult.totalBytes ?: videoBytes
                    synchronized(checkpointLock) {
                        checkpoint = checkpoint.copy(
                            videoCompleted = true,
                            videoBytes = videoBytes,
                            videoTotalBytes = videoTotalBytes,
                            failedStage = null
                        )
                        checkpointStore.write(checkpoint)
                    }
                }
                finalTotalBytes = videoTotalBytes
                finalFile = videoPartFile
                finalMime = entity.mimeType
            }

            currentStage = DownloadStage.SAVING
            MediaDownloadCoordinator.notifySaving(downloadId)
            setForegroundAsync(createForegroundInfo("Saving ${entity.fileName}", 100, indeterminate = true))
            val publishedUri = publishToMediaStore(finalFile, entity.fileName, finalMime)
                ?: throw IllegalStateException("Failed to publish output to MediaStore")

            val finalBytes = finalFile.length().takeIf { it > 0L } ?: finalTotalBytes
            dao.markCompleted(downloadId, publishedUri, finalBytes, System.currentTimeMillis())
            MediaDownloadCoordinator.notifyCompleted(downloadId, publishedUri)
            stagingDir.deleteRecursively()
            Result.success()
        } catch (interrupted: InterruptedException) {
            val videoCurrent = videoPartFile.length().coerceAtLeast(0L)
            val audioCurrent = if (checkpoint.videoCompleted) audioPartFile.length().coerceAtLeast(0L) else 0L
            val currentBytes = videoCurrent + audioCurrent
            dao.markPaused(
                id = downloadId,
                downloadedBytes = currentBytes,
                totalBytes = entity.totalBytes,
                eTag = entity.eTag,
                lastModified = entity.lastModified,
                updatedAtMs = System.currentTimeMillis()
            )
            Result.success()
        } catch (t: Throwable) {
            checkpointStore.write(checkpoint.copy(failedStage = currentStage))
            val rawMsg = t.message ?: t::class.java.simpleName
            val msg = when (currentStage) {
                DownloadStage.MUXING -> if (rawMsg.startsWith("Muxing", ignoreCase = true)) rawMsg else "Muxing failed: $rawMsg"
                DownloadStage.SAVING -> if (rawMsg.startsWith("Saving", ignoreCase = true) || rawMsg.startsWith("Failed to publish", ignoreCase = true)) rawMsg else "Saving failed: $rawMsg"
                else -> rawMsg
            }
            dao.markFailed(downloadId, msg, System.currentTimeMillis())
            MediaDownloadCoordinator.notifyFailed(downloadId, msg)
            Result.failure()
        }
    }

    private fun publishToMediaStore(sourceFile: File, fileName: String, mimeType: String): String? {
        val resolver = applicationContext.contentResolver
        val cleanMime = normalizeMediaStoreMime(mimeType)
        val isAudio = cleanMime.startsWith("audio/")
        val isVideo = cleanMime.startsWith("video/")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val useDownloadsDirectly = cleanMime == "audio/webm" || (!isVideo && !isAudio)
            val primaryCollection = when {
                useDownloadsDirectly -> MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                isVideo -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val primaryRelPath = when {
                useDownloadsDirectly -> "${Environment.DIRECTORY_DOWNLOADS}/BraveO"
                isVideo -> "${Environment.DIRECTORY_MOVIES}/BraveO"
                else -> "${Environment.DIRECTORY_MUSIC}/BraveO"
            }

            fun insertInto(collection: Uri, relPath: String): Uri? = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, cleanMime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                resolver.insert(collection, values)
            }.getOrNull()

            val uri = insertInto(primaryCollection, primaryRelPath)
                ?: if (!useDownloadsDirectly) {
                    insertInto(
                        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                        "${Environment.DIRECTORY_DOWNLOADS}/BraveO"
                    )
                } else {
                    null
                }
                ?: return null

            return try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: return null
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                uri.toString()
            } catch (_: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "BraveO"
            ).apply { mkdirs() }
            val dest = File(dir, fileName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            return Uri.fromFile(dest).toString()
        }
    }

    private fun createForegroundInfo(title: String, progress: Int, indeterminate: Boolean): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.braveo_logo)
            .setContentTitle(title)
            .setContentText(if (indeterminate) "Preparing media…" else "$progress%")
            .setOngoing(true)
            .setProgress(100, progress.coerceIn(0, 100), indeterminate)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Media Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progress notifications for adaptive media downloads"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun resolveHttpProfile(clientName: String?): ClientHttpProfile? {
        val client = clientName?.let { name ->
            YouTubeClient.entries.firstOrNull { it.clientName == name }
        } ?: return null
        return InnerTubeClientSpec.forClient(client).toHttpProfile()
    }

    private fun buildRotatedClientList(initialClientName: String?): List<YouTubeClient> {
        val all = YouTubeCapabilityClassifier.PRIORITY_CLIENT_ORDER
        val initial = initialClientName?.let { name -> all.firstOrNull { it.clientName == name } }
        return if (initial != null) {
            all.filterNot { it == initial } + initial
        } else {
            all
        }
    }

    private suspend fun recoverStreamUrl(
        entity: MediaDownloadEntity,
        isAudio: Boolean,
        rotatedClients: List<YouTubeClient>,
        attempt: Int
    ): StreamRecoveryTarget? {
        val videoId = entity.videoId?.takeIf { it.isNotBlank() } ?: return null
        val poTokenGen = PoTokenGenerator { PoTokenWebView(applicationContext, httpClient) }
        if (attempt > 1 || entity.clientName in setOf(YouTubeClient.WEB.clientName, YouTubeClient.WEB_REMIX.clientName)) {
            poTokenGen.resetSession()
        }
        val resolver = YouTubeStreamResolver(
            transport = OkHttpInnerTubeTransport(httpClient),
            cipherDeobfuscator = CipherDeobfuscator(
                playerJsEngine = DynamicPlayerJsEngine(
                    source = OkHttpPlayerJsSource(httpClient),
                    cacheDir = File(applicationContext.cacheDir, "player_js_cache")
                ),
                extractor = CipherExtractor(),
                runner = CipherWebView(applicationContext)
            ),
            poTokenGenerator = poTokenGen,
            clientOrder = rotatedClients
        )
        val classification = resolver.classify(videoId)
        if (classification.status != YouTubeDownloadStatus.SUPPORTED) return null
        val targetItag = if (isAudio) (entity.audioItag ?: entity.videoItag) else entity.videoItag
        val matchedStream = targetItag?.let { itag ->
            classification.playableStreams.firstOrNull { it.itag == itag }
        }
        val streamResult = classification.toStreamResult()
        val freshUrl = matchedStream?.url
            ?: if (isAudio) streamResult.audioUrl else (streamResult.videoUrl ?: streamResult.audioUrl)
        return freshUrl?.let { StreamRecoveryTarget(it, streamResult.httpProfile) }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        private const val CHANNEL_ID = "braveo_media_downloads"
        private const val NOTIFICATION_ID = 4092

        internal fun normalizeMediaStoreMime(rawMime: String): String =
            rawMime.substringBefore(';')
                .trim()
                .lowercase()
                .ifBlank { "application/octet-stream" }
    }
}
