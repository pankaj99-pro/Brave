/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's Room-backed download persistence.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.download.db

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class MediaDownloadState {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    MUXING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Entity(tableName = "media_downloads")
data class MediaDownloadEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val sourceUrl: String,
    val audioSourceUrl: String? = null,
    val mimeType: String,
    val audioMimeType: String? = null,
    val qualityLabel: String? = null,
    val videoId: String? = null,
    val clientName: String? = null,
    val videoItag: Int? = null,
    val audioItag: Int? = null,
    val state: String = MediaDownloadState.QUEUED.name,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val eTag: String? = null,
    val lastModified: String? = null,
    val tempVideoPath: String? = null,
    val tempAudioPath: String? = null,
    val finalOutputUri: String? = null,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)
