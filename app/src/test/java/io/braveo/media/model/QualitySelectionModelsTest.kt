package io.braveo.media.model

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QualitySelectionModelsTest {

    @Test
    fun `builds dynamic sorted video and audio options from actual metadata`() = runBlocking {
        val detection = MediaDetectionResult(
            id = "src-1",
            source = MediaSource.Dash("https://cdn.example.com/manifest.mpd"),
            kind = MediaKind.MANIFEST,
            status = MediaDownloadStatus.SUPPORTED,
            formats = listOf(
                MediaFormat("f360", "video/mp4", "mp4", width = 640, height = 360, bitrateBps = 700_000, hasAudio = true, hasVideo = true, contentLengthBytes = 5_000_000),
                MediaFormat("f1080", "video/mp4", "mp4", width = 1920, height = 1080, bitrateBps = 4_500_000, hasAudio = false, hasVideo = true, contentLengthBytes = null),
                MediaFormat("f720", "video/mp4", "mp4", width = 1280, height = 720, bitrateBps = 2_200_000, hasAudio = true, hasVideo = true, contentLengthBytes = 12_000_000),
                MediaFormat("a128", "audio/mp4", "m4a", bitrateBps = 128_000, hasAudio = true, hasVideo = false, contentLengthBytes = 2_000_000)
            )
        )

        val provider: MediaFormatProvider = DefaultMediaQualityCatalogBuilder(allowTrackCombination = true)
        val catalog = provider.resolveFormats(detection)

        assertTrue(catalog.hasOptions)
        assertEquals(listOf("1080p", "720p", "360p"), catalog.videoOptions.map { it.label })

        val opt1080 = catalog.videoOptions[0]
        assertTrue(opt1080.requiresMuxing)
        assertEquals("a128", opt1080.audioFormat?.id)
        assertNull(opt1080.estimatedBytes) // Never fabricate combined size when video size is null

        val opt720 = catalog.videoOptions[1]
        assertFalse(opt720.requiresMuxing)
        assertEquals(12_000_000L, opt720.estimatedBytes)

        assertEquals(1, catalog.audioOptions.size)
        assertEquals("128 kbps", catalog.audioOptions.single().label)
        assertTrue(catalog.audioOptions.single().isAudioOnly)
    }

    @Test
    fun `does not combine tracks when allowTrackCombination is false`() = runBlocking {
        val detection = MediaDetectionResult(
            id = "src-2",
            source = MediaSource.Progressive("https://cdn.example.com/v.mp4", "video/mp4"),
            kind = MediaKind.VIDEO,
            status = MediaDownloadStatus.SUPPORTED,
            formats = listOf(
                MediaFormat("v480", "video/mp4", "mp4", width = 854, height = 480, hasAudio = false, hasVideo = true),
                MediaFormat("a96", "audio/aac", "aac", bitrateBps = 96_000, hasAudio = true, hasVideo = false)
            )
        )

        val catalog = DefaultMediaQualityCatalogBuilder(allowTrackCombination = false).resolveFormats(detection)
        val opt480 = catalog.videoOptions.single()
        assertFalse(opt480.requiresMuxing)
        assertNull(opt480.audioFormat)
        assertEquals("480p", opt480.label)
    }

    @Test
    fun `returns empty catalog for protected or unsupported media`() = runBlocking {
        val protectedDetection = MediaDetectionResult(
            id = "src-3",
            source = MediaSource.Hls("https://cdn.example.com/drm.m3u8"),
            kind = MediaKind.MANIFEST,
            status = MediaDownloadStatus.PROTECTED,
            formats = listOf(
                MediaFormat("v720", "application/vnd.apple.mpegurl", "hls", width = 1280, height = 720, hasAudio = true, hasVideo = true)
            )
        )

        val catalog = DefaultMediaQualityCatalogBuilder(allowTrackCombination = true).resolveFormats(protectedDetection)
        assertFalse(catalog.hasOptions)
        assertTrue(catalog.videoOptions.isEmpty())
        assertTrue(catalog.audioOptions.isEmpty())
    }
}
