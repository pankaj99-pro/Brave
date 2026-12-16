/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Room database for adaptive media downloads.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.download.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [MediaDownloadEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MediaDownloadDatabase : RoomDatabase() {
    abstract fun mediaDownloadDao(): MediaDownloadDao

    companion object {
        @Volatile
        private var instance: MediaDownloadDatabase? = null

        fun getInstance(context: Context): MediaDownloadDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MediaDownloadDatabase::class.java,
                    "braveo_media_downloads.db"
                ).build().also { instance = it }
            }
    }
}
