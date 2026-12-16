package com.fullscreen.tube.browser.download

import java.util.UUID

internal enum class DownloadCategory(val label: String) {
    FILE("Files"),
    VIDEO("Video"),
    AUDIO("Audio")
}

internal enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    MUXING,
    SAVING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED;

    val isActive: Boolean
        get() = this == QUEUED || this == DOWNLOADING || this == MUXING || this == SAVING
}

@androidx.compose.runtime.Immutable
internal data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val sourceUrl: String,
    val mimeType: String,
    val category: DownloadCategory,
    val qualityLabel: String? = null,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val localUri: String? = null,
    val errorMessage: String? = null,
    val eTag: String? = null,
    val lastModified: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

internal fun sanitizeDownloadFileName(rawName: String?, fallback: String = "download"): String {
    val base = rawName.orEmpty()
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace(Regex("[\\x00-\\x1F\\x7F:*?\"<>|]"), "_")
        .trim()
        .trim('.')
        .replace("..", "_")
        .trim('.')
    if (base.isBlank() || base.all { it == '_' }) return fallback
    return if (base.length > 160) {
        val ext = base.substringAfterLast('.', "")
        if (ext.isNotBlank() && ext.length <= 10) {
            "${base.take(160 - ext.length - 1)}.$ext"
        } else {
            base.take(160)
        }
    } else {
        base
    }
}

internal fun categorizeDownload(mimeType: String?, fileName: String?): DownloadCategory {
    val lowerMime = mimeType.orEmpty().lowercase()
    val lowerName = fileName.orEmpty().lowercase()
    return when {
        lowerMime.startsWith("video/") ||
            lowerName.endsWith(".mp4") ||
            lowerName.endsWith(".webm") ||
            lowerName.endsWith(".mkv") -> DownloadCategory.VIDEO
        lowerMime.startsWith("audio/") ||
            lowerName.endsWith(".m4a") ||
            lowerName.endsWith(".mp3") ||
            lowerName.endsWith(".ogg") ||
            lowerName.endsWith(".opus") ||
            lowerName.endsWith(".wav") -> DownloadCategory.AUDIO
        else -> DownloadCategory.FILE
    }
}
