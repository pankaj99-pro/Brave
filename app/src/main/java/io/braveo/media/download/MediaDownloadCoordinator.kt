/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Coordinates Room + WorkManager adaptive downloads with BraveO's DownloadRepository.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.fullscreen.tube.browser.download.DownloadCategory
import com.fullscreen.tube.browser.download.DownloadItem
import com.fullscreen.tube.browser.download.DownloadRepository
import com.fullscreen.tube.browser.download.DownloadStatus
import com.fullscreen.tube.browser.download.sanitizeDownloadFileName
import io.braveo.media.download.db.MediaDownloadDatabase
import io.braveo.media.download.db.MediaDownloadEntity
import io.braveo.media.download.db.MediaDownloadState
import java.lang.ref.WeakReference
import java.util.UUID

data class AdaptiveDownloadRequest(
    val fileName: String,
    val videoUrl: String,
    val mimeType: String,
    val audioUrl: String? = null,
    val audioMimeType: String? = null,
    val qualityLabel: String? = null,
    val totalBytes: Long? = null,
    val videoId: String? = null,
    val clientName: String? = null,
    val videoItag: Int? = null,
    val audioItag: Int? = null,
    val requireUnmeteredWifi: Boolean = false,
    val requireCharging: Boolean = false
)

internal object MediaDownloadCoordinator {
    private var repositoryRef: WeakReference<DownloadRepository>? = null

    fun attachRepository(repository: DownloadRepository) {
        repositoryRef = WeakReference(repository)
    }

    suspend fun enqueue(
        context: Context,
        request: AdaptiveDownloadRequest
    ): String {
        val id = UUID.randomUUID().toString()
        val safeName = sanitizeDownloadFileName(request.fileName)
        val now = System.currentTimeMillis()
        val entity = MediaDownloadEntity(
            id = id,
            fileName = safeName,
            sourceUrl = request.videoUrl,
            audioSourceUrl = request.audioUrl,
            mimeType = request.mimeType,
            audioMimeType = request.audioMimeType,
            qualityLabel = request.qualityLabel,
            videoId = request.videoId,
            clientName = request.clientName,
            videoItag = request.videoItag,
            audioItag = request.audioItag,
            state = MediaDownloadState.QUEUED.name,
            totalBytes = request.totalBytes,
            createdAtMs = now,
            updatedAtMs = now
        )
        MediaDownloadDatabase.getInstance(context).mediaDownloadDao().upsert(entity)

        repositoryRef?.get()?.upsert(
            DownloadItem(
                id = id,
                fileName = safeName,
                sourceUrl = request.videoUrl,
                mimeType = request.mimeType,
                category = if (request.mimeType.startsWith("audio/")) DownloadCategory.AUDIO else DownloadCategory.VIDEO,
                qualityLabel = request.qualityLabel,
                totalBytes = request.totalBytes,
                status = DownloadStatus.QUEUED
            )
        )

        scheduleWorker(context, id, request.requireUnmeteredWifi, request.requireCharging)
        return id
    }

    suspend fun pause(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(id))
        val dao = MediaDownloadDatabase.getInstance(context).mediaDownloadDao()
        val current = dao.getById(id) ?: return
        dao.markPaused(
            id = id,
            downloadedBytes = current.downloadedBytes,
            totalBytes = current.totalBytes,
            eTag = current.eTag,
            lastModified = current.lastModified,
            updatedAtMs = System.currentTimeMillis()
        )
        repositoryRef?.get()?.markPaused(
            id = id,
            downloadedBytes = current.downloadedBytes,
            totalBytes = current.totalBytes,
            eTag = current.eTag,
            lastModified = current.lastModified
        )
    }

    suspend fun isAdaptiveDownload(context: Context, id: String): Boolean =
        MediaDownloadDatabase.getInstance(context).mediaDownloadDao().getById(id) != null

    suspend fun resume(context: Context, id: String, requireUnmeteredWifi: Boolean = false) {
        val dao = MediaDownloadDatabase.getInstance(context).mediaDownloadDao()
        dao.updateState(id, MediaDownloadState.QUEUED.name, System.currentTimeMillis())
        repositoryRef?.get()?.resume(id)
        scheduleWorker(context, id, requireUnmeteredWifi, requireCharging = false)
    }

    suspend fun retry(context: Context, id: String, requireUnmeteredWifi: Boolean = false) {
        val dao = MediaDownloadDatabase.getInstance(context).mediaDownloadDao()
        val current = dao.getById(id)
        val preservedBytes = current?.downloadedBytes?.coerceAtLeast(0L) ?: 0L
        dao.updateProgress(
            id = id,
            state = MediaDownloadState.QUEUED.name,
            downloadedBytes = preservedBytes,
            totalBytes = current?.totalBytes,
            updatedAtMs = System.currentTimeMillis()
        )
        repositoryRef?.get()?.retry(id, preserveProgress = true)
        scheduleWorker(context, id, requireUnmeteredWifi, requireCharging = false)
    }

    suspend fun cancel(context: Context, id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(id))
        MediaDownloadDatabase.getInstance(context)
            .mediaDownloadDao()
            .updateState(id, MediaDownloadState.CANCELLED.name, System.currentTimeMillis())
        java.io.File(context.filesDir, "media_staging/$id").deleteRecursively()
        repositoryRef?.get()?.cancel(id)
    }

    private fun scheduleWorker(
        context: Context,
        id: String,
        requireUnmeteredWifi: Boolean,
        requireCharging: Boolean
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (requireUnmeteredWifi) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .setRequiresCharging(requireCharging)
            .build()

        val work = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
            .setInputData(workDataOf(MediaDownloadWorker.KEY_DOWNLOAD_ID to id))
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(id),
            ExistingWorkPolicy.REPLACE,
            work
        )
    }

    internal fun notifyDownloading(id: String) {
        repositoryRef?.get()?.markDownloading(id)
    }

    internal fun notifyMuxing(id: String) {
        repositoryRef?.get()?.markMuxing(id)
    }

    internal fun notifySaving(id: String) {
        repositoryRef?.get()?.markSaving(id)
    }

    internal fun notifyProgress(id: String, downloadedBytes: Long, totalBytes: Long?) {
        repositoryRef?.get()?.updateProgress(id, downloadedBytes, totalBytes)
    }

    internal fun notifyCompleted(id: String, localUri: String) {
        repositoryRef?.get()?.markCompleted(id, localUri)
    }

    internal fun notifyFailed(id: String, reason: String) {
        repositoryRef?.get()?.markFailed(id, reason)
    }

    private fun workName(id: String) = "braveo_media_dl_$id"
}
