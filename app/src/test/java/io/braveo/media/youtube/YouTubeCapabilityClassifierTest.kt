package io.braveo.media.youtube

import io.braveo.media.model.MediaSource
import io.braveo.media.model.YouTubeClient
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.model.YouTubeStreamFormat
import io.braveo.media.model.YouTubeStreamProbeResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class YouTubeCapabilityClassifierTest {

    @Test
    fun `returns SUPPORTED when WEB_REMIX yields valid non-DRM stream`() = runBlocking {
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = YouTubeStreamProbe { videoId, client ->
                YouTubeStreamProbeResult(
                    videoId = videoId,
                    client = client,
                    playabilityStatus = "OK",
                    formats = listOf(
                        YouTubeStreamFormat(
                            itag = 18,
                            url = "https://rr1---sn-example.googlevideo.com/videoplayback?itag=18",
                            mimeType = "video/mp4",
                            hasAudio = true,
                            hasVideo = true,
                            width = 640,
                            height = 360
                        )
                    )
                )
            }
        )

        val result = classifier.classify("dQw4w9WgXcQ")
        assertEquals(YouTubeDownloadStatus.SUPPORTED, result.status)
        assertEquals(YouTubeClient.WEB_REMIX, result.client)
        assertEquals(1, result.playableStreams.size)
        assertTrue(result.canShowDownloadButton)
        assertTrue(classifier.shouldShowDownloadButton(result))
    }

    @Test
    fun `returns PROTECTED immediately when DRM is detected and never shows download button`() = runBlocking {
        val calledClients = mutableListOf<YouTubeClient>()
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = YouTubeStreamProbe { videoId, client ->
                calledClients.add(client)
                YouTubeStreamProbeResult(
                    videoId = videoId,
                    client = client,
                    playabilityStatus = "OK",
                    isDrmProtected = true,
                    formats = listOf(
                        YouTubeStreamFormat(
                            itag = 137,
                            url = "https://rr1---sn-example.googlevideo.com/videoplayback?itag=137",
                            isDrmProtected = true
                        )
                    )
                )
            }
        )

        val result = classifier.classify("drmVideo123")
        assertEquals(YouTubeDownloadStatus.PROTECTED, result.status)
        assertEquals(listOf(YouTubeClient.WEB_REMIX), calledClients)
        assertFalse(result.canShowDownloadButton)
        assertFalse(classifier.shouldShowDownloadButton(result))
    }

    @Test
    fun `returns INACCESSIBLE when no playable non-DRM stream URL exists`() = runBlocking {
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = YouTubeStreamProbe { videoId, client ->
                YouTubeStreamProbeResult(
                    videoId = videoId,
                    client = client,
                    playabilityStatus = "UNPLAYABLE",
                    formats = emptyList(),
                    errorReason = "Video unavailable"
                )
            }
        )

        val result = classifier.classify("missingVideo")
        assertEquals(YouTubeDownloadStatus.INACCESSIBLE, result.status)
        assertFalse(result.canShowDownloadButton)
        assertFalse(classifier.shouldShowDownloadButton(result))
    }

    @Test
    fun `falls back from WEB_REMIX to ANDROID_VR when first client fails`() = runBlocking {
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = YouTubeStreamProbe { videoId, client ->
                if (client == YouTubeClient.ANDROID_VR) {
                    YouTubeStreamProbeResult(
                        videoId = videoId,
                        client = client,
                        playabilityStatus = "OK",
                        formats = listOf(
                            YouTubeStreamFormat(
                                itag = 140,
                                url = "https://rr2---sn-example.googlevideo.com/videoplayback?itag=140",
                                mimeType = "audio/mp4",
                                hasAudio = true
                            )
                        )
                    )
                } else {
                    YouTubeStreamProbeResult(
                        videoId = videoId,
                        client = client,
                        playabilityStatus = "LOGIN_REQUIRED",
                        formats = emptyList()
                    )
                }
            }
        )

        val result = classifier.classify("fallback123")
        assertEquals(YouTubeDownloadStatus.SUPPORTED, result.status)
        assertEquals(YouTubeClient.ANDROID_VR, result.client)
        assertTrue(result.canShowDownloadButton)
    }

    @Test
    fun `returns UNKNOWN on blank videoId or transport failures`() = runBlocking {
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = YouTubeStreamProbe { _, _ -> throw IOException("Offline") }
        )

        val blankResult = classifier.classify("   ")
        assertEquals(YouTubeDownloadStatus.UNKNOWN, blankResult.status)
        assertFalse(blankResult.canShowDownloadButton)

        val errorResult = classifier.classify("abc123")
        assertEquals(YouTubeDownloadStatus.UNKNOWN, errorResult.status)
        assertFalse(errorResult.canShowDownloadButton)
    }

    @Test
    fun `MediaSource variants hold expected metadata`() {
        val progressive = MediaSource.Progressive("https://example.com/a.mp4", "video/mp4")
        val hls = MediaSource.Hls("https://example.com/master.m3u8")
        val dash = MediaSource.Dash("https://example.com/manifest.mpd")
        val yt = MediaSource.YouTube("dQw4w9WgXcQ", YouTubeClient.WEB_REMIX)
        val blob = MediaSource.Blob("blob:https://example.com/123", exportable = false)

        assertEquals("video/mp4", progressive.mime)
        assertEquals("https://example.com/master.m3u8", hls.manifestUrl)
        assertEquals("https://example.com/manifest.mpd", dash.mpdUrl)
        assertEquals(YouTubeClient.WEB_REMIX, yt.client)
        assertFalse(blob.exportable)
    }

    @Test
    fun `classifyStream populates YouTubeStreamResult for adaptive video and audio`() = runBlocking {
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = YouTubeStreamProbe { videoId, client ->
                YouTubeStreamProbeResult(
                    videoId = videoId,
                    client = client,
                    playabilityStatus = "OK",
                    formats = listOf(
                        YouTubeStreamFormat(
                            itag = 248,
                            url = "https://rr1---sn-example.googlevideo.com/videoplayback?itag=248",
                            mimeType = "video/webm",
                            codec = "vp9",
                            bitrate = 1_500_000L,
                            hasVideo = true,
                            width = 1920,
                            height = 1080,
                            contentLength = 10_000_000L
                        ),
                        YouTubeStreamFormat(
                            itag = 251,
                            url = "https://rr1---sn-example.googlevideo.com/videoplayback?itag=251",
                            mimeType = "audio/webm",
                            codec = "opus",
                            bitrate = 128_000L,
                            hasAudio = true,
                            contentLength = 1_000_000L,
                            audioTrackId = "en"
                        ),
                        YouTubeStreamFormat(
                            itag = 251,
                            url = "https://rr1---sn-example.googlevideo.com/videoplayback?itag=251&lang=es",
                            mimeType = "audio/webm",
                            codec = "opus",
                            bitrate = 128_000L,
                            hasAudio = true,
                            contentLength = 1_000_000L,
                            audioTrackId = "es"
                        )
                    )
                )
            }
        )

        val streamResult = classifier.classifyStream("adaptive123")
        assertEquals(YouTubeDownloadStatus.SUPPORTED, streamResult.status)
        assertTrue(streamResult.isDownloadable)
        assertTrue(classifier.shouldShowDownloadButton(streamResult))
        assertEquals("https://rr1---sn-example.googlevideo.com/videoplayback?itag=248", streamResult.videoUrl)
        assertEquals("https://rr1---sn-example.googlevideo.com/videoplayback?itag=251", streamResult.audioUrl)
        assertEquals("video/webm", streamResult.mimeType)
        assertEquals("vp9", streamResult.codec)
        assertEquals(11_000_000L, streamResult.contentLength)
        assertTrue(streamResult.hasAudioTrackSelection)
    }

    @Test
    fun `detects Widevine or drmParams indicators as PROTECTED`() = runBlocking {
        val classifier = YouTubeCapabilityClassifier(
            streamProbe = YouTubeStreamProbe { videoId, client ->
                YouTubeStreamProbeResult(
                    videoId = videoId,
                    client = client,
                    playabilityStatus = "OK",
                    drmIndicators = listOf("widevine", "drmParams"),
                    formats = emptyList()
                )
            }
        )

        val streamResult = classifier.classifyStream("widevine123")
        assertEquals(YouTubeDownloadStatus.PROTECTED, streamResult.status)
        assertFalse(streamResult.isDownloadable)
        assertFalse(classifier.shouldShowDownloadButton(streamResult))
    }
}
