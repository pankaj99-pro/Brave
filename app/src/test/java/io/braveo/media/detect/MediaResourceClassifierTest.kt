package io.braveo.media.detect

import io.braveo.media.model.MediaDownloadStatus
import io.braveo.media.model.MediaKind
import io.braveo.media.model.MediaSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaResourceClassifierTest {
    private val classifier = MediaResourceClassifier()

    @Test
    fun `classifies valid video and audio MIME types as SUPPORTED`() {
        val video = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/media/clip.mp4",
                mimeType = "video/mp4; codecs=\"avc1.42E01E\"",
                contentLengthBytes = 10_485_760L,
                acceptsByteRanges = true
            )
        )
        assertEquals(MediaDownloadStatus.SUPPORTED, video.status)
        assertEquals(MediaKind.VIDEO, video.kind)
        assertTrue(video.isDownloadEligible)
        assertTrue(video.source is MediaSource.Progressive)
        assertEquals("mp4", video.formats.single().container)
        assertEquals(10_485_760L, video.metadata.contentLengthBytes)
        assertNull(video.formats.single().width)
        assertNull(video.formats.single().bitrateBps)

        val audio = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/tracks/song",
                mimeType = "audio/mpeg"
            )
        )
        assertEquals(MediaDownloadStatus.SUPPORTED, audio.status)
        assertEquals(MediaKind.AUDIO, audio.kind)
        assertTrue(audio.isDownloadEligible)
        assertNull(audio.metadata.contentLengthBytes)
    }

    @Test
    fun `rejects HTML pages, JSON APIs, and misleading video URLs`() {
        val html = classifier.classify(
            MediaProbeInput(
                url = "https://example.com/watch/video.mp4",
                mimeType = "text/html; charset=utf-8"
            )
        )
        assertEquals(MediaDownloadStatus.UNSUPPORTED, html.status)
        assertFalse(html.isDownloadEligible)

        val json = classifier.classify(
            MediaProbeInput(
                url = "https://api.example.com/v1/video/metadata",
                mimeType = "application/json"
            )
        )
        assertEquals(MediaDownloadStatus.UNSUPPORTED, json.status)
        assertFalse(json.isDownloadEligible)

        val misleadingNoMime = classifier.classify(
            MediaProbeInput(
                url = "https://example.com/api/video?id=42",
                mimeType = null
            )
        )
        assertEquals(MediaDownloadStatus.UNSUPPORTED, misleadingNoMime.status)
        assertFalse(misleadingNoMime.isDownloadEligible)
    }

    @Test
    fun `handles missing MIME types, invalid URLs, unsupported schemes, and blobs`() {
        val mp4ByExt = classifier.classify(
            MediaProbeInput(url = "https://cdn.example.com/files/sample.mp4", mimeType = null)
        )
        assertEquals(MediaDownloadStatus.SUPPORTED, mp4ByExt.status)
        assertEquals(MediaKind.VIDEO, mp4ByExt.kind)

        val emptyUrl = classifier.classify(MediaProbeInput(url = "   "))
        assertEquals(MediaDownloadStatus.UNKNOWN, emptyUrl.status)
        assertFalse(emptyUrl.isDownloadEligible)

        val malformedUrl = classifier.classify(MediaProbeInput(url = "not a valid url ^^^"))
        assertEquals(MediaDownloadStatus.UNKNOWN, malformedUrl.status)
        assertFalse(malformedUrl.isDownloadEligible)

        val jsScheme = classifier.classify(MediaProbeInput(url = "javascript:alert(1)"))
        assertEquals(MediaDownloadStatus.UNSUPPORTED, jsScheme.status)
        assertFalse(jsScheme.isDownloadEligible)

        val fileScheme = classifier.classify(MediaProbeInput(url = "file:///sdcard/video.mp4"))
        assertEquals(MediaDownloadStatus.UNSUPPORTED, fileScheme.status)
        assertFalse(fileScheme.isDownloadEligible)

        val mseBlob = classifier.classify(
            MediaProbeInput(url = "blob:https://example.com/uuid-123", blobExportable = false)
        )
        assertEquals(MediaDownloadStatus.INACCESSIBLE, mseBlob.status)
        assertFalse(mseBlob.isDownloadEligible)
    }

    @Test
    fun `classifies unencrypted vs encrypted HLS manifests`() {
        val unencryptedMaster = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720
            720p/index.m3u8
        """.trimIndent()

        val supported = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/live/master.m3u8",
                mimeType = "application/vnd.apple.mpegurl",
                manifestBody = unencryptedMaster
            )
        )
        assertEquals(MediaDownloadStatus.SUPPORTED, supported.status)
        assertEquals(MediaKind.MANIFEST, supported.kind)
        assertTrue(supported.isDownloadEligible)
        assertEquals(1280, supported.formats.single().width)
        assertEquals(720, supported.formats.single().height)
        assertEquals(1_200_000L, supported.formats.single().bitrateBps)

        val encryptedMedia = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-KEY:METHOD=AES-128,URI="https://keys.example.com/key"
            #EXTINF:6.0,
            seg0.ts
        """.trimIndent()

        val protectedResult = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/vod/index.m3u8",
                mimeType = "application/x-mpegurl",
                manifestBody = encryptedMedia
            )
        )
        assertEquals(MediaDownloadStatus.PROTECTED, protectedResult.status)
        assertFalse(protectedResult.isDownloadEligible)
    }

    @Test
    fun `classifies unencrypted vs protected DASH manifests and rejects XXE or malformed XML`() {
        val unencryptedMpd = """
            <?xml version="1.0" encoding="UTF-8"?>
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <Representation id="v1" width="1920" height="1080" bandwidth="4500000" />
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val supported = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/dash/manifest.mpd",
                mimeType = "application/dash+xml",
                manifestBody = unencryptedMpd
            )
        )
        assertEquals(MediaDownloadStatus.SUPPORTED, supported.status)
        assertTrue(supported.isDownloadEligible)
        assertEquals(1920, supported.formats.single().width)
        assertEquals(1080, supported.formats.single().height)
        assertEquals(4_500_000L, supported.formats.single().bitrateBps)

        val protectedMpd = """
            <?xml version="1.0" encoding="UTF-8"?>
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011">
              <Period>
                <AdaptationSet mimeType="video/mp4">
                  <ContentProtection schemeIdUri="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" />
                  <Representation id="v1" width="1280" height="720" bandwidth="2000000" />
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()

        val protectedResult = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/dash/drm.mpd",
                mimeType = "application/dash+xml",
                manifestBody = protectedMpd
            )
        )
        assertEquals(MediaDownloadStatus.PROTECTED, protectedResult.status)
        assertFalse(protectedResult.isDownloadEligible)

        val xxeMpd = """
            <?xml version="1.0"?>
            <!DOCTYPE MPD [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
            <MPD><Period>&xxe;</Period></MPD>
        """.trimIndent()

        val xxeResult = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/dash/xxe.mpd",
                mimeType = "application/dash+xml",
                manifestBody = xxeMpd
            )
        )
        assertEquals(MediaDownloadStatus.UNKNOWN, xxeResult.status)
        assertFalse(xxeResult.isDownloadEligible)
    }

    @Test
    fun `rejects oversized or malformed manifests and produces stable identifiers`() {
        val oversized = "#EXTM3U\n" + "#EXTINF:1.0,\nseg.ts\n".repeat(40_000)
        val oversizedHls = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/big.m3u8",
                mimeType = "application/vnd.apple.mpegurl",
                manifestBody = oversized
            )
        )
        assertEquals(MediaDownloadStatus.UNKNOWN, oversizedHls.status)
        assertFalse(oversizedHls.isDownloadEligible)

        val malformedHls = classifier.classify(
            MediaProbeInput(
                url = "https://cdn.example.com/bad.m3u8",
                mimeType = "application/vnd.apple.mpegurl",
                manifestBody = "<html>not a playlist</html>"
            )
        )
        assertEquals(MediaDownloadStatus.UNKNOWN, malformedHls.status)

        val input = MediaProbeInput(
            url = "https://cdn.example.com/video.mp4",
            mimeType = "video/mp4",
            contentLengthBytes = -1L
        )
        val first = classifier.classify(input)
        val second = classifier.classify(input)
        assertEquals(first.id, second.id)
        assertEquals(first.formats.single().id, second.formats.single().id)
        assertNull(first.metadata.contentLengthBytes)
    }
}
