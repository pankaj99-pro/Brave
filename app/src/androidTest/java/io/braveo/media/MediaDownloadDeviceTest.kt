package io.braveo.media

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.braveo.media.download.DefaultFfmpegExecutor
import io.braveo.media.download.MediaMuxerPipeline
import io.braveo.media.download.MuxedOutputSpec
import io.braveo.media.download.RangeStreamDownloader
import io.braveo.media.download.db.MediaDownloadDatabase
import io.braveo.media.download.db.MediaDownloadEntity
import io.braveo.media.download.db.MediaDownloadState
import io.braveo.media.model.DefaultMediaQualityCatalogBuilder
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaSource
import io.braveo.media.ui.filterValidatedOptions
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MediaDownloadDeviceTest {

    @Test
    fun deviceDownloadOptions_validateNativeAndFfmpegFormats() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val ffmpeg = DefaultFfmpegExecutor()
        val pipeline = MediaMuxerPipeline(context, ffmpeg)

        assertTrue("Expected FFmpeg to be available on device", ffmpeg.isAvailable)

        val mp4Spec = pipeline.resolveOutputSpec("video/avc", "audio/mp4a-latm")
        assertTrue(mp4Spec is MuxedOutputSpec.Supported)
        assertEquals("mp4", (mp4Spec as MuxedOutputSpec.Supported).fileExtension)

        val webmSpec = pipeline.resolveOutputSpec("video/x-vnd.on2.vp9", "audio/opus")
        assertTrue(webmSpec is MuxedOutputSpec.Supported)
        assertEquals("webm", (webmSpec as MuxedOutputSpec.Supported).fileExtension)

        val mkvSpec = pipeline.resolveOutputSpec("video/x-vnd.on2.vp9", "audio/opus", "mkv")
        assertTrue(mkvSpec is MuxedOutputSpec.Supported)
        assertTrue((mkvSpec as MuxedOutputSpec.Supported).usesFfmpeg)

        val detection = MediaDetectionResult(
            id = "device-test-1",
            source = MediaSource.YouTube("dQw4w9WgXcQ", io.braveo.media.model.YouTubeClient.ANDROID_VR),
            kind = MediaKind.VIDEO,
            status = MediaDownloadStatus.SUPPORTED,
            formats = listOf(
                MediaFormat("v1080", "video/mp4", "mp4", 1920, 1080, 3_000_000L, hasAudio = false, hasVideo = true, contentLengthBytes = 20_000_000L),
                MediaFormat("a128", "audio/mp4", "m4a", bitrateBps = 128_000L, hasAudio = true, hasVideo = false, contentLengthBytes = 2_000_000L)
            )
        )
        val catalog = DefaultMediaQualityCatalogBuilder(allowTrackCombination = true).build(detection)
        val validatedVideo = filterValidatedOptions(catalog.videoOptions, pipeline)
        assertEquals(1, validatedVideo.size)
        assertEquals("1080p", validatedVideo.single().label)
        assertEquals(22_000_000L, validatedVideo.single().estimatedBytes)
    }

    @Test
    fun deviceDownloadCheck_roomPersistenceAndRangeResumeWorkOnDevice() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dao = MediaDownloadDatabase.getInstance(context).mediaDownloadDao()

        val testId = "device_dl_check_1"
        val entity = MediaDownloadEntity(
            id = testId,
            fileName = "device_check.mp4",
            sourceUrl = "https://example.com/device_check.mp4",
            mimeType = "video/mp4",
            qualityLabel = "720p",
            state = MediaDownloadState.QUEUED.name,
            totalBytes = 10L
        )
        dao.upsert(entity)
        val loaded = dao.getById(testId)
        assertNotNull(loaded)
        assertEquals("device_check.mp4", loaded?.fileName)

        // Verify RangeStreamDownloader resumes partial file on device filesystem (strict HTTPS-only)
        val partFile = File(context.cacheDir, "device_range_check.part").apply {
            delete()
            writeBytes("BRAVE".toByteArray())
        }
        var seenRangeHeader: String? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenRangeHeader = req.header("Range")
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes 5-9/10")
                    .header("ETag", "\"device-v1\"")
                    .body("O_OK!".toByteArray().toResponseBody("video/mp4".toMediaType()))
                    .build()
            })
            .build()

        try {
            val downloader = RangeStreamDownloader(client)
            val res = downloader.downloadToFile(
                url = "https://127.0.0.1/device_check.mp4",
                targetFile = partFile
            )
            assertEquals("bytes=5-", seenRangeHeader)
            assertEquals("BRAVEO_OK!", partFile.readText())
            assertEquals(10L, res.bytesWritten)

            dao.markCompleted(testId, partFile.toURI().toString(), res.totalBytes, System.currentTimeMillis())
            val completed = dao.getById(testId)
            assertEquals(MediaDownloadState.COMPLETED.name, completed?.state)
        } finally {
            partFile.delete()
            dao.deleteById(testId)
        }
    }
}
