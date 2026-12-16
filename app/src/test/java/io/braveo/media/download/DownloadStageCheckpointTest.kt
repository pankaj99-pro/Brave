package io.braveo.media.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DownloadStageCheckpointTest {

    @Test
    fun `checkpoint store persists stage progress and reuses completed parts only when intact`() {
        val dir = Files.createTempDirectory("stage_cp").toFile()
        val store = DownloadStageCheckpointStore(File(dir, "checkpoint.json"))

        val videoFile = File(dir, "video.part").apply { writeBytes(ByteArray(1024) { 1 }) }
        val audioFile = File(dir, "audio.part").apply { writeBytes(ByteArray(256) { 2 }) }
        val muxedFile = File(dir, "muxed_out.mp4")

        val initial = store.read()
        assertFalse(initial.canReuseVideo(videoFile))
        assertFalse(initial.canReuseAudio(audioFile))
        assertFalse(initial.canReuseMuxed(muxedFile))

        val afterDownloadMuxFailed = DownloadStageCheckpoint(
            videoCompleted = true,
            videoBytes = 1024L,
            videoTotalBytes = 1024L,
            audioCompleted = true,
            audioBytes = 256L,
            audioTotalBytes = 256L,
            muxedCompleted = false,
            failedStage = DownloadStage.MUXING
        )
        store.write(afterDownloadMuxFailed)

        val reloaded = store.read()
        assertEquals(DownloadStage.MUXING, reloaded.failedStage)
        assertTrue(reloaded.canReuseVideo(videoFile))
        assertTrue(reloaded.canReuseAudio(audioFile))
        assertFalse(reloaded.canReuseMuxed(muxedFile))

        // Corrupt/truncated audio part must not be reused
        audioFile.writeBytes(ByteArray(100) { 2 })
        assertFalse(reloaded.canReuseAudio(audioFile))

        // Muxed output reuse when saving failed
        muxedFile.writeBytes(ByteArray(1200) { 3 })
        val afterMuxSaveFailed = reloaded.copy(
            muxedCompleted = true,
            muxedMimeType = "video/mp4",
            failedStage = DownloadStage.SAVING
        )
        store.write(afterMuxSaveFailed)
        val reloadedSave = store.read()
        assertEquals(DownloadStage.SAVING, reloadedSave.failedStage)
        assertTrue(reloadedSave.canReuseMuxed(muxedFile))

        dir.deleteRecursively()
    }

    @Test
    fun `normalizeMediaStoreMime strips codec parameters`() {
        assertEquals("audio/mp4", MediaDownloadWorker.normalizeMediaStoreMime("audio/mp4; codecs=\"mp4a.40.2\""))
        assertEquals("audio/webm", MediaDownloadWorker.normalizeMediaStoreMime("audio/webm; codecs=\"opus\""))
        assertEquals("video/mp4", MediaDownloadWorker.normalizeMediaStoreMime("video/mp4; codecs=\"avc1.42001E\""))
    }
}
