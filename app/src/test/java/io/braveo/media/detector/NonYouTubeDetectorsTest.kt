package io.braveo.media.detector

import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NonYouTubeDetectorsTest {

    @Test
    fun `ProgressiveDetector inspects headers and rejects misleading extensions`() {
        val detector = ProgressiveDetector()

        val flac = detector.detect(
            url = "https://cdn.example.com/audio/stream",
            headers = mapOf(
                "Content-Type" to "audio/flac",
                "Content-Length" to "12345678",
                "Accept-Ranges" to "bytes"
            )
        )
        assertEquals(MediaDownloadStatus.SUPPORTED, flac.status)
        assertEquals(MediaKind.AUDIO, flac.kind)
        assertEquals(12345678L, flac.metadata.contentLengthBytes)
        assertTrue(flac.metadata.acceptsByteRanges)

        val fakeMp4 = detector.detect(
            url = "https://example.com/page.mp4",
            headers = mapOf("Content-Type" to "text/html; charset=utf-8")
        )
        assertEquals(MediaDownloadStatus.UNSUPPORTED, fakeMp4.status)
        assertFalse(fakeMp4.isDownloadEligible)
    }

    @Test
    fun `HlsDetector extracts audio renditions and rejects encrypted playlists`() {
        val detector = HlsDetector()
        val masterWithAudio = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aac",NAME="English",LANGUAGE="en",URI="audio_en.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720,AUDIO="aac"
            video_720.m3u8
        """.trimIndent()

        val supported = detector.detect("https://cdn.example.com/master.m3u8", masterWithAudio)
        assertEquals(MediaDownloadStatus.SUPPORTED, supported.status)
        assertEquals(2, supported.formats.size)
        assertTrue(supported.formats.any { it.hasVideo && it.height == 720 })
        assertTrue(supported.formats.any { it.hasAudio && !it.hasVideo })

        val encrypted = """
            #EXTM3U
            #EXT-X-KEY:METHOD=SAMPLE-AES,URI="https://keys.example.com/k"
            #EXTINF:4.0,
            seg1.ts
        """.trimIndent()
        val protectedRes = detector.detect("https://cdn.example.com/enc.m3u8", encrypted)
        assertEquals(MediaDownloadStatus.PROTECTED, protectedRes.status)
    }

    @Test
    fun `DashDetector parses SegmentTemplate MPD and rejects ContentProtection`() {
        val detector = DashDetector()
        val mpd = """
            <?xml version="1.0" encoding="UTF-8"?>
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <SegmentTemplate media="seg_${'$'}Number$.m4s" />
                  <Representation id="1" width="1280" height="720" bandwidth="2000000" />
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val ok = detector.detect("https://cdn.example.com/manifest.mpd", mpd)
        assertEquals(MediaDownloadStatus.SUPPORTED, ok.status)
        assertEquals(1, ok.formats.size)

        val drmMpd = """
            <?xml version="1.0" encoding="UTF-8"?>
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" />
                  <Representation id="1" width="1280" height="720" bandwidth="2000000" />
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val drm = detector.detect("https://cdn.example.com/drm.mpd", drmMpd)
        assertEquals(MediaDownloadStatus.PROTECTED, drm.status)
    }

    @Test
    fun `BlobClassifier distinguishes exportable same-origin blobs from MSE and cross-origin`() {
        val classifier = BlobClassifier()

        val exportable = classifier.classify(
            blobUrl = "blob:https://example.com/550e8400-e29b-41d4-a716-446655440000",
            pageOrigin = "https://example.com",
            isMseBacked = false,
            mimeType = "video/mp4"
        )
        assertEquals(BlobClassificationStatus.EXPORTABLE, exportable.status)
        assertEquals(MediaDownloadStatus.SUPPORTED, exportable.detectionResult.status)

        val mse = classifier.classify(
            blobUrl = "blob:https://www.youtube.com/123",
            pageOrigin = "https://www.youtube.com",
            isMseBacked = true
        )
        assertEquals(BlobClassificationStatus.INACCESSIBLE_SOURCE, mse.status)
        assertEquals(MediaDownloadStatus.INACCESSIBLE, mse.detectionResult.status)

        val crossOrigin = classifier.classify(
            blobUrl = "blob:https://other.example.com/123",
            pageOrigin = "https://example.com",
            isMseBacked = false
        )
        assertEquals(BlobClassificationStatus.INACCESSIBLE_SOURCE, crossOrigin.status)
        assertEquals(MediaDownloadStatus.INACCESSIBLE, crossOrigin.detectionResult.status)
    }
}
