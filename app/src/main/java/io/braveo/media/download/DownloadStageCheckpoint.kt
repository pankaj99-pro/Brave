/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Persistent per-stage checkpoint for adaptive media downloads so retries resume
 * from the exact failed stage (video download, audio download, muxing, or saving).
 */
package io.braveo.media.download

import org.json.JSONObject
import java.io.File

internal enum class DownloadStage {
    VIDEO_DOWNLOAD,
    AUDIO_DOWNLOAD,
    MUXING,
    SAVING
}

internal data class DownloadStageCheckpoint(
    val videoCompleted: Boolean = false,
    val videoBytes: Long = 0L,
    val videoTotalBytes: Long? = null,
    val audioCompleted: Boolean = false,
    val audioBytes: Long = 0L,
    val audioTotalBytes: Long? = null,
    val muxedCompleted: Boolean = false,
    val muxedMimeType: String? = null,
    val failedStage: DownloadStage? = null
) {
    fun canReuseVideo(videoPartFile: File): Boolean =
        videoCompleted &&
            videoPartFile.exists() &&
            videoPartFile.length() > 0L &&
            (videoTotalBytes == null || videoTotalBytes <= 0L || videoPartFile.length() == videoTotalBytes)

    fun canReuseAudio(audioPartFile: File): Boolean =
        audioCompleted &&
            audioPartFile.exists() &&
            audioPartFile.length() > 0L &&
            (audioTotalBytes == null || audioTotalBytes <= 0L || audioPartFile.length() == audioTotalBytes)

    fun canReuseMuxed(muxedFile: File): Boolean =
        muxedCompleted &&
            !muxedMimeType.isNullOrBlank() &&
            muxedFile.exists() &&
            muxedFile.length() > 0L
}

internal class DownloadStageCheckpointStore(private val checkpointFile: File) {

    fun read(): DownloadStageCheckpoint {
        if (!checkpointFile.exists() || checkpointFile.length() <= 0L) {
            return DownloadStageCheckpoint()
        }
        return runCatching {
            val json = JSONObject(checkpointFile.readText())
            DownloadStageCheckpoint(
                videoCompleted = json.optBoolean("videoCompleted", false),
                videoBytes = json.optLong("videoBytes", 0L).coerceAtLeast(0L),
                videoTotalBytes = json.optLong("videoTotalBytes", -1L).takeIf { it > 0L },
                audioCompleted = json.optBoolean("audioCompleted", false),
                audioBytes = json.optLong("audioBytes", 0L).coerceAtLeast(0L),
                audioTotalBytes = json.optLong("audioTotalBytes", -1L).takeIf { it > 0L },
                muxedCompleted = json.optBoolean("muxedCompleted", false),
                muxedMimeType = json.optString("muxedMimeType", "").takeIf { it.isNotBlank() },
                failedStage = json.optString("failedStage", "")
                    .takeIf { it.isNotBlank() }
                    ?.let { name -> runCatching { DownloadStage.valueOf(name) }.getOrNull() }
            )
        }.getOrDefault(DownloadStageCheckpoint())
    }

    fun write(checkpoint: DownloadStageCheckpoint) {
        checkpointFile.parentFile?.mkdirs()
        val json = JSONObject().apply {
            put("videoCompleted", checkpoint.videoCompleted)
            put("videoBytes", checkpoint.videoBytes)
            checkpoint.videoTotalBytes?.let { put("videoTotalBytes", it) }
            put("audioCompleted", checkpoint.audioCompleted)
            put("audioBytes", checkpoint.audioBytes)
            checkpoint.audioTotalBytes?.let { put("audioTotalBytes", it) }
            put("muxedCompleted", checkpoint.muxedCompleted)
            checkpoint.muxedMimeType?.let { put("muxedMimeType", it) }
            checkpoint.failedStage?.let { put("failedStage", it.name) }
        }
        val tmp = File(checkpointFile.parentFile, "${checkpointFile.name}.tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(checkpointFile)) {
            checkpointFile.writeText(json.toString())
            tmp.delete()
        }
    }
}
