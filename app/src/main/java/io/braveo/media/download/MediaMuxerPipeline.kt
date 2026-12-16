/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Media3 + optional FFmpeg muxing pipeline.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.download

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.fullscreen.tube.BuildConfig
import io.braveo.media.engine.MuxCompatibilityResult
import io.braveo.media.engine.MediaMuxerHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

interface FfmpegExecutor {
    val isAvailable: Boolean
    fun remux(videoFile: File, audioFile: File, outputFile: File): Result<File>
}

class DefaultFfmpegExecutor(
    private val enabled: Boolean = BuildConfig.ENABLE_FFMPEG
) : FfmpegExecutor {
    override val isAvailable: Boolean
        get() = enabled && runCatching { Class.forName("com.arthenica.ffmpegkit.FFmpegKit") }.isSuccess

    override fun remux(videoFile: File, audioFile: File, outputFile: File): Result<File> = runCatching {
        check(isAvailable) { "FFmpeg is not enabled or unavailable" }
        if (outputFile.exists()) outputFile.delete()
        val cmd = listOf(
            "-y",
            "-i", videoFile.absolutePath,
            "-i", audioFile.absolutePath,
            "-c", "copy",
            "-map", "0:v:0",
            "-map", "1:a:0",
            outputFile.absolutePath
        ).joinToString(" ") { arg ->
            if (arg.contains(' ')) "\"$arg\"" else arg
        }
        val session = FFmpegKit.execute(cmd)
        if (!ReturnCode.isSuccess(session.returnCode) || !outputFile.exists() || outputFile.length() == 0L) {
            runCatching { outputFile.delete() }
            error("FFmpeg remux failed (rc=${session.returnCode})")
        }
        outputFile
    }
}

sealed class MuxedOutputSpec {
    data class Supported(
        val fileExtension: String,
        val mimeType: String,
        val usesFfmpeg: Boolean
    ) : MuxedOutputSpec()

    data class Unsupported(val reason: String) : MuxedOutputSpec()
}

class MediaMuxerPipeline(
    private val context: Context? = null,
    private val ffmpegExecutor: FfmpegExecutor = DefaultFfmpegExecutor()
) {
    fun resolveOutputSpec(
        videoMime: String?,
        audioMime: String?,
        requestedContainer: String? = null
    ): MuxedOutputSpec {
        when (val native = MediaMuxerHelper.selectOutputFormat(videoMime, audioMime, requestedContainer)) {
            is MuxCompatibilityResult.Compatible -> {
                return MuxedOutputSpec.Supported(
                    fileExtension = native.spec.fileExtension,
                    mimeType = native.spec.mimeType,
                    usesFfmpeg = false
                )
            }
            is MuxCompatibilityResult.Incompatible -> {
                if (!ffmpegExecutor.isAvailable) {
                    return MuxedOutputSpec.Unsupported(native.reason)
                }
                val ext = when (requestedContainer?.lowercase()?.trim()) {
                    "mkv", "matroska" -> "mkv"
                    "webm" -> "webm"
                    else -> "mp4"
                }
                val mime = when (ext) {
                    "mkv" -> "video/x-matroska"
                    "webm" -> "video/webm"
                    else -> "video/mp4"
                }
                return MuxedOutputSpec.Supported(
                    fileExtension = ext,
                    mimeType = mime,
                    usesFfmpeg = true
                )
            }
        }
    }

    fun isFormatSupported(
        videoMime: String?,
        audioMime: String?,
        requestedContainer: String? = null
    ): Boolean = resolveOutputSpec(videoMime, audioMime, requestedContainer) is MuxedOutputSpec.Supported

    suspend fun mux(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        videoMime: String?,
        audioMime: String?,
        requestedContainer: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        when (val spec = resolveOutputSpec(videoMime, audioMime, requestedContainer)) {
            is MuxedOutputSpec.Unsupported -> Result.failure(IllegalArgumentException(spec.reason))
            is MuxedOutputSpec.Supported -> {
                if (spec.usesFfmpeg) {
                    ffmpegExecutor.remux(videoFile, audioFile, outputFile)
                } else {
                    val native = MediaMuxerHelper.selectOutputFormat(videoMime, audioMime, requestedContainer)
                    if (native is MuxCompatibilityResult.Compatible) {
                        val platformResult = MediaMuxerHelper.muxTracks(videoFile, audioFile, outputFile, native.spec)
                        if (platformResult.isSuccess) {
                            platformResult
                        } else if (context != null) {
                            muxWithMedia3Transformer(context, videoFile, audioFile, outputFile)
                        } else if (ffmpegExecutor.isAvailable) {
                            ffmpegExecutor.remux(videoFile, audioFile, outputFile)
                        } else {
                            platformResult
                        }
                    } else {
                        Result.failure(IllegalStateException("Unexpected muxer state"))
                    }
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun muxWithMedia3Transformer(
        context: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): Result<File> = withContext(Dispatchers.Main) {
        runCatching {
            if (outputFile.exists()) outputFile.delete()
            suspendCancellableCoroutine<File> { cont ->
                val videoItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(videoFile))).build()
                val audioItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(audioFile))).build()
                val composition = Composition.Builder(
                    listOf(
                        EditedMediaItemSequence.Builder(videoItem).build(),
                        EditedMediaItemSequence.Builder(audioItem).build()
                    )
                ).build()

                val transformer = Transformer.Builder(context)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(outputFile)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            runCatching { outputFile.delete() }
                            if (cont.isActive) {
                                cont.resumeWith(Result.failure(exportException))
                            }
                        }
                    })
                    .build()

                cont.invokeOnCancellation { transformer.cancel() }
                transformer.start(composition, outputFile.absolutePath)
            }
        }
    }
}
