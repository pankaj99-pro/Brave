package io.braveo.media.ui

import com.fullscreen.tube.browser.BookmarkStorage
import com.fullscreen.tube.browser.download.DownloadCategory
import com.fullscreen.tube.browser.download.DownloadItem
import com.fullscreen.tube.browser.download.DownloadRepository
import com.fullscreen.tube.browser.download.DownloadStatus
import com.fullscreen.tube.browser.download.sanitizeDownloadFileName
import com.fullscreen.tube.browser.isMediaResolutionEndpoint
import io.braveo.media.download.FfmpegExecutor
import io.braveo.media.download.MediaMuxerPipeline
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaQualityOption
import io.braveo.media.model.MediaSource
import io.braveo.media.model.YouTubeClassificationResult
import io.braveo.media.model.YouTubeClient
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.model.YouTubeStreamFormat
import io.braveo.media.youtube.YouTubeCapabilityClassifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaUiAndSecurityTest {

    @Test
    fun `TabMediaDetectionController shows indicator only for SUPPORTED after debounce`() = runBlocking {
        val controller = TabMediaDetectionController(this, debounceMs = 40L)

        val protectedResult = MediaDetectionResult(
            id = "1",
            source = MediaSource.YouTube("vid1", io.braveo.media.model.YouTubeClient.WEB_REMIX),
            kind = MediaKind.VIDEO,
            status = MediaDownloadStatus.PROTECTED
        )
        controller.onMediaDetected("tab1", protectedResult)
        delay(80L)
        assertFalse(controller.isIndicatorVisibleForTab("tab1"))

        val supportedResult = protectedResult.copy(status = MediaDownloadStatus.SUPPORTED)
        controller.onMediaDetected("tab1", supportedResult)
        assertFalse(controller.isIndicatorVisibleForTab("tab1")) // Debounced
        delay(80L)
        assertTrue(controller.isIndicatorVisibleForTab("tab1"))

        controller.clearTab("tab1")
        assertFalse(controller.isIndicatorVisibleForTab("tab1"))
    }

    @Test
    fun `filterValidatedOptions hides unvalidated muxing options when FFmpeg is absent`() {
        val noFfmpeg = MediaMuxerPipeline(
            ffmpegExecutor = object : FfmpegExecutor {
                override val isAvailable = false
                override fun remux(videoFile: File, audioFile: File, outputFile: File) =
                    Result.failure<File>(UnsupportedOperationException())
            }
        )

        val validMp4 = MediaQualityOption(
            id = "mp4",
            label = "1080p",
            kind = MediaKind.VIDEO,
            videoFormat = MediaFormat("v1", mimeType = "video/avc"),
            audioFormat = MediaFormat("a1", mimeType = "audio/mp4a-latm"),
            requiresMuxing = true,
            container = "mp4"
        )
        val unsupportedMkv = MediaQualityOption(
            id = "mkv",
            label = "1080p MKV",
            kind = MediaKind.VIDEO,
            videoFormat = MediaFormat("v2", mimeType = "video/x-vnd.on2.vp9"),
            audioFormat = MediaFormat("a2", mimeType = "audio/opus"),
            requiresMuxing = true,
            container = "mkv"
        )

        val filtered = filterValidatedOptions(listOf(validMp4, unsupportedMkv), noFfmpeg)
        assertEquals(1, filtered.size)
        assertEquals("mp4", filtered.single().id)
    }

    @Test
    fun `sanitizes filenames and restricts media bypasses to YouTube origins`() {
        val sanitized = sanitizeDownloadFileName("../../evil:\u0000name?.mp4")
        assertFalse(sanitized.contains(".."))
        assertFalse(sanitized.contains("/"))
        assertFalse(sanitized.contains(":"))
        assertFalse(sanitized.contains("?"))

        assertFalse(isMediaResolutionEndpoint("https://attacker.com/youtubei/v1/player"))
        assertFalse(isMediaResolutionEndpoint("https://youtube.com.evil.com/s/player/123/base.js"))
        assertTrue(isMediaResolutionEndpoint("https://www.youtube.com/youtubei/v1/player"))
    }

    @Test
    fun `toMediaDetectionResult assigns unique ids for duplicate itag audio tracks`() {
        val classifier = YouTubeCapabilityClassifier(streamProbe = { _, _ -> error("unused") })
        val result = classifier.toMediaDetectionResult(
            YouTubeClassificationResult(
                videoId = "pogo123",
                status = YouTubeDownloadStatus.SUPPORTED,
                client = YouTubeClient.IOS,
                playableStreams = listOf(
                    YouTubeStreamFormat(140, "https://a.com/en", "audio/mp4", hasAudio = true, audioTrackId = "en"),
                    YouTubeStreamFormat(140, "https://a.com/hi", "audio/mp4", hasAudio = true, audioTrackId = "hi"),
                    YouTubeStreamFormat(140, "https://a.com/es", "audio/mp4", hasAudio = true, audioTrackId = "es")
                )
            )
        )
        assertEquals(3, result.formats.map { it.id }.distinct().size)
    }

    @Test
    fun `DownloadRepository transitions FAILED to QUEUED on retry and exposes DOWNLOADING and MUXING`() {
        val storage = object : BookmarkStorage {
            private val map = mutableMapOf<String, String>()
            private val bools = mutableMapOf<String, Boolean>()
            override fun getString(key: String) = map[key]
            override fun putString(key: String, value: String) { map[key] = value }
            override fun getBoolean(key: String, defaultValue: Boolean) = bools[key] ?: defaultValue
            override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
        }
        val repo = DownloadRepository(storage)
        val item = DownloadItem(
            id = "dl-1",
            fileName = "test.mp4",
            sourceUrl = "https://example.com/test.mp4",
            mimeType = "video/mp4",
            category = DownloadCategory.VIDEO,
            status = DownloadStatus.FAILED,
            errorMessage = "403"
        )
        repo.upsert(item)
        assertEquals(DownloadStatus.FAILED, repo.downloads.value.single().status)

        repo.retry("dl-1")
        assertEquals(DownloadStatus.QUEUED, repo.downloads.value.single().status)

        repo.markDownloading("dl-1")
        assertEquals(DownloadStatus.DOWNLOADING, repo.downloads.value.single().status)

        repo.markMuxing("dl-1")
        assertEquals(DownloadStatus.MUXING, repo.downloads.value.single().status)
    }
}
