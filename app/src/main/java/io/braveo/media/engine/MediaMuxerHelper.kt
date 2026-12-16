package io.braveo.media.engine

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

internal data class MuxerContainerSpec(
    val outputFormat: Int,
    val fileExtension: String,
    val mimeType: String
)

internal sealed class MuxCompatibilityResult {
    data class Compatible(val spec: MuxerContainerSpec) : MuxCompatibilityResult()
    data class Incompatible(val reason: String) : MuxCompatibilityResult()
}

/**
 * Validates container/codec compatibility for Android's [MediaMuxer] and performs
 * quality-preserving track remuxing without transcoding or container mislabeling.
 *
 * Limitations documented for Android MediaMuxer:
 * - No MKV output format is supported by platform MediaMuxer.
 * - OUTPUT_FORMAT_MPEG_4 supports AVC/HEVC/MPEG-4 video + AAC audio; Opus/Vorbis in MP4 is rejected.
 * - OUTPUT_FORMAT_WEBM supports VP8/VP9 video + Vorbis/Opus audio.
 */
internal object MediaMuxerHelper {
    private const val BUFFER_SIZE_BYTES = 256 * 1024

    fun selectOutputFormat(
        videoMime: String?,
        audioMime: String?,
        requestedContainer: String? = null
    ): MuxCompatibilityResult {
        val v = videoMime?.lowercase()?.trim()
        val a = audioMime?.lowercase()?.trim()
        val container = requestedContainer?.lowercase()?.trim()

        if (container == "mkv" || container == "matroska") {
            return MuxCompatibilityResult.Incompatible("Android MediaMuxer does not support MKV output")
        }

        val isWebmVideo = v != null && (v == MediaFormat.MIMETYPE_VIDEO_VP8 || v == MediaFormat.MIMETYPE_VIDEO_VP9)
        val isWebmAudio = a != null && (a == MediaFormat.MIMETYPE_AUDIO_VORBIS || a == MediaFormat.MIMETYPE_AUDIO_OPUS)
        val isMp4Video = v != null && (v == MediaFormat.MIMETYPE_VIDEO_AVC || v == MediaFormat.MIMETYPE_VIDEO_HEVC || v == MediaFormat.MIMETYPE_VIDEO_MPEG4)
        val isMp4Audio = a != null && (a == MediaFormat.MIMETYPE_AUDIO_AAC || a == "audio/mp4a-latm")

        if (container == "webm" || isWebmVideo || isWebmAudio) {
            if ((v == null || isWebmVideo) && (a == null || isWebmAudio) && (v != null || a != null)) {
                return MuxCompatibilityResult.Compatible(
                    MuxerContainerSpec(
                        outputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM,
                        fileExtension = "webm",
                        mimeType = "video/webm"
                    )
                )
            }
            return MuxCompatibilityResult.Incompatible(
                "Incompatible WebM track codecs: video=$v, audio=$a"
            )
        }

        if ((v == null || isMp4Video) && (a == null || isMp4Audio) && (v != null || a != null)) {
            return MuxCompatibilityResult.Compatible(
                MuxerContainerSpec(
                    outputFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                    fileExtension = "mp4",
                    mimeType = "video/mp4"
                )
            )
        }

        return MuxCompatibilityResult.Incompatible(
            "Unsupported MediaMuxer codec combination: video=$v, audio=$a"
        )
    }

    fun muxTracks(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        spec: MuxerContainerSpec
    ): Result<File> = runCatching {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIdx = findTrackIndex(videoExtractor, "video/")
                ?: error("No video track found in ${videoFile.name}")
            val audioTrackIdx = findTrackIndex(audioExtractor, "audio/")
                ?: error("No audio track found in ${audioFile.name}")

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            muxer = MediaMuxer(outputFile.absolutePath, spec.outputFormat)
            val outVideoIdx = muxer.addTrack(videoExtractor.getTrackFormat(videoTrackIdx))
            val outAudioIdx = muxer.addTrack(audioExtractor.getTrackFormat(audioTrackIdx))
            muxer.start()

            val buffer = ByteBuffer.allocate(BUFFER_SIZE_BYTES)
            val bufferInfo = MediaCodec.BufferInfo()
            copyTrack(videoExtractor, muxer, outVideoIdx, buffer, bufferInfo)
            copyTrack(audioExtractor, muxer, outAudioIdx, buffer, bufferInfo)

            muxer.stop()
            outputFile
        } catch (t: Throwable) {
            runCatching { outputFile.delete() }
            throw t
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    private fun findTrackIndex(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(mimePrefix)) return i
        }
        return null
    }

    private fun copyTrack(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        outputTrackIndex: Int,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo
    ) {
        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            info.offset = 0
            info.size = sampleSize
            info.presentationTimeUs = extractor.sampleTime
            @Suppress("WrongConstant")
            info.flags = extractor.sampleFlags
            muxer.writeSampleData(outputTrackIndex, buffer, info)
            extractor.advance()
        }
    }
}
