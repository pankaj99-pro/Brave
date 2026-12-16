package io.braveo.media.download

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MediaMuxerPipelineTest {

    private fun fakeFfmpeg(available: Boolean, onRemux: ((File, File, File) -> Unit)? = null) =
        object : FfmpegExecutor {
            override val isAvailable: Boolean = available
            override fun remux(videoFile: File, audioFile: File, outputFile: File): Result<File> {
                onRemux?.invoke(videoFile, audioFile, outputFile)
                outputFile.writeText("muxed")
                return Result.success(outputFile)
            }
        }

    @Test
    fun `native MediaMuxer supports MP4 H264+AAC and WebM VP9+Opus without FFmpeg`() {
        val pipeline = MediaMuxerPipeline(ffmpegExecutor = fakeFfmpeg(available = false))

        val mp4 = pipeline.resolveOutputSpec("video/avc", "audio/mp4a-latm")
        assertTrue(mp4 is MuxedOutputSpec.Supported)
        assertEquals("mp4", (mp4 as MuxedOutputSpec.Supported).fileExtension)
        assertFalse(mp4.usesFfmpeg)

        val webm = pipeline.resolveOutputSpec("video/x-vnd.on2.vp9", "audio/opus")
        assertTrue(webm is MuxedOutputSpec.Supported)
        assertEquals("webm", (webm as MuxedOutputSpec.Supported).fileExtension)
        assertFalse(webm.usesFfmpeg)
    }

    @Test
    fun `MKV and mixed codecs are hidden when FFmpeg is unavailable`() {
        val pipeline = MediaMuxerPipeline(ffmpegExecutor = fakeFfmpeg(available = false))

        assertFalse(pipeline.isFormatSupported("video/avc", "audio/mp4a-latm", "mkv"))
        assertFalse(pipeline.isFormatSupported("video/x-vnd.on2.vp9", "audio/mp4a-latm"))
    }

    @Test
    fun `MKV and mixed codecs route through FFmpeg when enabled`() = runBlocking {
        var remuxCalled = false
        val pipeline = MediaMuxerPipeline(
            ffmpegExecutor = fakeFfmpeg(available = true) { _, _, _ -> remuxCalled = true }
        )

        val spec = pipeline.resolveOutputSpec("video/x-vnd.on2.vp9", "audio/mp4a-latm", "mkv")
        assertTrue(spec is MuxedOutputSpec.Supported)
        assertTrue((spec as MuxedOutputSpec.Supported).usesFfmpeg)
        assertEquals("mkv", spec.fileExtension)

        val tmp = Files.createTempDirectory("ffmpeg_mux_test").toFile()
        val v = File(tmp, "v.part").apply { writeText("v") }
        val a = File(tmp, "a.part").apply { writeText("a") }
        val out = File(tmp, "out.mkv")

        val res = pipeline.mux(v, a, out, "video/x-vnd.on2.vp9", "audio/mp4a-latm", "mkv")
        assertTrue(res.isSuccess)
        assertTrue(remuxCalled)
        assertTrue(out.exists())
    }
}
