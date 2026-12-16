/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's DownloadDao.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.download.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDownloadDao {

    @Query("SELECT * FROM media_downloads ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<MediaDownloadEntity>>

    @Query("SELECT * FROM media_downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MediaDownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MediaDownloadEntity)

    @Query(
        """
        UPDATE media_downloads
        SET state = :state,
            downloadedBytes = :downloadedBytes,
            totalBytes = COALESCE(:totalBytes, totalBytes),
            updatedAtMs = :updatedAtMs
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: String,
        state: String,
        downloadedBytes: Long,
        totalBytes: Long?,
        updatedAtMs: Long
    )

    @Query(
        """
        UPDATE media_downloads
        SET state = 'PAUSED',
            downloadedBytes = :downloadedBytes,
            totalBytes = COALESCE(:totalBytes, totalBytes),
            eTag = COALESCE(:eTag, eTag),
            lastModified = COALESCE(:lastModified, lastModified),
            errorMessage = NULL,
            updatedAtMs = :updatedAtMs
        WHERE id = :id
        """
    )
    suspend fun markPaused(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long?,
        eTag: String?,
        lastModified: String?,
        updatedAtMs: Long
    )

    @Query(
        """
        UPDATE media_downloads
        SET state = 'COMPLETED',
            finalOutputUri = :finalOutputUri,
            totalBytes = COALESCE(:totalBytes, totalBytes),
            downloadedBytes = COALESCE(:totalBytes, downloadedBytes),
            errorMessage = NULL,
            updatedAtMs = :updatedAtMs
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: String,
        finalOutputUri: String,
        totalBytes: Long?,
        updatedAtMs: Long
    )

    @Query(
        """
        UPDATE media_downloads
        SET state = 'FAILED',
            errorMessage = :errorMessage,
            updatedAtMs = :updatedAtMs
        WHERE id = :id
        """
    )
    suspend fun markFailed(
        id: String,
        errorMessage: String,
        updatedAtMs: Long
    )

    @Query("UPDATE media_downloads SET state = :state, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun updateState(id: String, state: String, updatedAtMs: Long)

    @Query("DELETE FROM media_downloads WHERE id = :id")
    suspend fun deleteById(id: String)
}
