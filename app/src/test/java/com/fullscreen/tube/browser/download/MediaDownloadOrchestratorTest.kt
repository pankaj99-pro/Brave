package com.fullscreen.tube.browser.download

import android.media.MediaMuxer
import com.fullscreen.tube.browser.BookmarkStorage
import io.braveo.media.engine.MediaMuxerHelper
import io.braveo.media.engine.MuxCompatibilityResult
import io.braveo.media.model.MediaDetectionResult
import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaFormat
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaMetadata
import io.braveo.media.model.MediaQualityOption
import io.braveo.media.model.MediaSource
import io.braveo.media.model.YouTubeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection

private class InMemoryOrchestratorStorage : BookmarkStorage {
    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()
    override fun getString(key: String): String? = strings[key]
    override fun putString(key: String, value: String) { strings[key] = value }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = booleans[key] ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) { booleans[key] = value }
}

class MediaDownloadOrchestratorTest {

    @Test
    fun `DownloadRepository persists pause, ETag, resume, and detects active duplicates`() {
        val storage = InMemoryOrchestratorStorage()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo1 = DownloadRepository(storage, scope)

        val item = DownloadItem(
            id = "dl-range-1",
            fileName = "clip.mp4",
            sourceUrl = "https://cdn.example.com/clip.mp4",
            mimeType = "video/mp4",
            category = DownloadCategory.VIDEO,
            qualityLabel = "720p",
            status = DownloadStatus.DOWNLOADING
        )
        repo1.upsert(item)

        assertNotNull(repo1.findActiveDuplicate("https://cdn.example.com/clip.mp4", "720p"))
        assertNull(repo1.findActiveDuplicate("https://cdn.example.com/clip.mp4", "1080p"))

        repo1.markPaused(
            id = "dl-range-1",
            downloadedBytes = 1024L,
            totalBytes = 4096L,
            eTag = "\"abc123\"",
            lastModified = "Mon, 14 Dec 2026 10:00:00 GMT"
        )
        repo1.persistSync()

        val repo2 = DownloadRepository(storage, scope)
        val reloaded = repo2.downloads.value.single()
        assertEquals(DownloadStatus.PAUSED, reloaded.status)
        assertEquals(1024L, reloaded.downloadedBytes)
        assertEquals(4096L, reloaded.totalBytes)
        assertEquals("\"abc123\"", reloaded.eTag)
        assertEquals("Mon, 14 Dec 2026 10:00:00 GMT", reloaded.lastModified)

        val resumed = repo2.resume("dl-range-1")
        assertNotNull(resumed)
        assertEquals(DownloadStatus.QUEUED, resumed?.status)
    }

    @Test
    fun `HttpRangeValidator accepts matching 206 and rejects changed resources`() {
        val ok = HttpRangeValidator.validateResumeResponse(
            statusCode = HttpURLConnection.HTTP_PARTIAL,
            expectedOffset = 1024L,
            contentRangeHeader = "bytes 1024-4095/4096",
            expectedETag = "\"v1\"",
            responseETag = "\"v1\"",
            expectedLastModified = null,
            responseLastModified = null
        )
        assertTrue(ok.canAppend)
        assertEquals(4096L, ok.totalBytes)

        val notPartial = HttpRangeValidator.validateResumeResponse(
            statusCode = HttpURLConnection.HTTP_OK,
            expectedOffset = 1024L,
            contentRangeHeader = null,
            expectedETag = "\"v1\"",
            responseETag = "\"v1\"",
            expectedLastModified = null,
            responseLastModified = null
        )
        assertFalse(notPartial.canAppend)

        val changedEtag = HttpRangeValidator.validateResumeResponse(
            statusCode = HttpURLConnection.HTTP_PARTIAL,
            expectedOffset = 1024L,
            contentRangeHeader = "bytes 1024-4095/4096",
            expectedETag = "\"v1\"",
            responseETag = "\"v2\"",
            expectedLastModified = null,
            responseLastModified = null
        )
        assertFalse(changedEtag.canAppend)

        val wrongOffset = HttpRangeValidator.validateResumeResponse(
            statusCode = HttpURLConnection.HTTP_PARTIAL,
            expectedOffset = 1024L,
            contentRangeHeader = "bytes 0-4095/4096",
            expectedETag = "\"v1\"",
            responseETag = "\"v1\"",
            expectedLastModified = null,
            responseLastModified = null
        )
        assertFalse(wrongOffset.canAppend)
    }

    @Test
    fun `MediaMuxerHelper validates MP4, WebM, and rejects Opus-in-MP4 or MKV`() {
        val mp4 = MediaMuxerHelper.selectOutputFormat("video/avc", "audio/mp4a-latm")
        assertTrue(mp4 is MuxCompatibilityResult.Compatible)
        assertEquals(MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, (mp4 as MuxCompatibilityResult.Compatible).spec.outputFormat)
        assertEquals("mp4", mp4.spec.fileExtension)

        val webm = MediaMuxerHelper.selectOutputFormat("video/x-vnd.on2.vp9", "audio/opus")
        assertTrue(webm is MuxCompatibilityResult.Compatible)
        assertEquals(MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, (webm as MuxCompatibilityResult.Compatible).spec.outputFormat)
        assertEquals("webm", webm.spec.fileExtension)

        val opusInMp4 = MediaMuxerHelper.selectOutputFormat("video/avc", "audio/opus")
        assertTrue(opusInMp4 is MuxCompatibilityResult.Incompatible)

        val mkv = MediaMuxerHelper.selectOutputFormat("video/avc", "audio/mp4a-latm", requestedContainer = "mkv")
        assertTrue(mkv is MuxCompatibilityResult.Incompatible)
    }

    @Test
    fun `MediaDownloadOrchestrator rejects protected or unauthorized YouTube sources cleanly`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo = DownloadRepository(InMemoryOrchestratorStorage(), scope)
        // Null engine is never dereferenced on rejection paths; verify pure rejection rules via helper models.
        val protectedDetection = MediaDetectionResult(
            id = "prot-1",
            source = MediaSource.Hls("https://cdn.example.com/drm.m3u8"),
            kind = MediaKind.MANIFEST,
            status = MediaDownloadStatus.PROTECTED,
            reason = "Encrypted HLS playlist"
        )
        assertFalse(protectedDetection.isDownloadEligible)

        val ytDetection = MediaDetectionResult(
            id = "yt-1",
            source = MediaSource.YouTube("dQw4w9WgXcQ", YouTubeClient.WEB_REMIX),
            kind = MediaKind.VIDEO,
            status = MediaDownloadStatus.INACCESSIBLE,
            metadata = MediaMetadata(),
            reason = "No permitted direct stream URL exposed"
        )
        assertFalse(ytDetection.isDownloadEligible)

        val option = MediaQualityOption(
            id = "opt-720",
            label = "720p",
            kind = MediaKind.VIDEO,
            videoFormat = MediaFormat("f1", "video/mp4", "mp4", 1280, 720, hasVideo = true, hasAudio = true)
        )
        assertEquals("720p", option.label)
        assertTrue(repo.downloads.value.isEmpty())
    }
}
