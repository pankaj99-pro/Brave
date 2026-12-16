package com.fullscreen.tube.browser.download

import com.fullscreen.tube.browser.BookmarkStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

private class InMemoryDownloadStorage : BookmarkStorage {
    private val strings = mutableMapOf<String, String>()
    private val booleans = mutableMapOf<String, Boolean>()

    override fun getString(key: String): String? = strings[key]
    override fun putString(key: String, value: String) {
        strings[key] = value
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        booleans[key] ?: defaultValue

    override fun putBoolean(key: String, value: Boolean) {
        booleans[key] = value
    }
}

class DownloadManagerUnitTest {

    @Test
    fun `sanitizeDownloadFileName strips path traversal and illegal filesystem characters`() {
        assertEquals("passwd", sanitizeDownloadFileName("../../etc/passwd"))
        assertEquals("my_video_720p_.mp4", sanitizeDownloadFileName("folder\\my:video*720p?.mp4"))
        assertEquals("download", sanitizeDownloadFileName("..."))
        assertEquals("download", sanitizeDownloadFileName(null))

        val longName = "a".repeat(200) + ".mp4"
        val sanitized = sanitizeDownloadFileName(longName)
        assertTrue(sanitized.length <= 160)
        assertTrue(sanitized.endsWith(".mp4"))

        assertEquals(DownloadCategory.VIDEO, categorizeDownload("video/mp4", "clip.mp4"))
        assertEquals(DownloadCategory.AUDIO, categorizeDownload("audio/mp4", "song.m4a"))
        assertEquals(DownloadCategory.FILE, categorizeDownload("application/pdf", "doc.pdf"))
    }

    @Test
    fun `DownloadRepository transitions persist across reload without fabricating totalBytes`() {
        val storage = InMemoryDownloadStorage()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val repo1 = DownloadRepository(storage, scope)

        val item = DownloadItem(
            id = "dl-1",
            fileName = "../report:final.pdf",
            sourceUrl = "https://example.com/report.pdf",
            mimeType = "application/pdf",
            category = DownloadCategory.FILE,
            status = DownloadStatus.QUEUED
        )
        repo1.upsert(item)
        assertEquals("report_final.pdf", repo1.downloads.value.first().fileName)
        assertEquals(1, repo1.activeDownloadCount.value)

        // Unknown Content-Length stays null
        repo1.updateProgress("dl-1", downloadedBytes = 4096L, totalBytes = null)
        val downloading = repo1.downloads.value.first()
        assertEquals(DownloadStatus.DOWNLOADING, downloading.status)
        assertEquals(4096L, downloading.downloadedBytes)
        assertNull(downloading.totalBytes)

        repo1.markCompleted("dl-1", "content://media/external/downloads/42")
        assertEquals(DownloadStatus.COMPLETED, repo1.downloads.value.first().status)
        assertEquals(0, repo1.activeDownloadCount.value)

        // Reload from storage
        repo1.persistSync()
        val repo2 = DownloadRepository(storage, scope)
        val reloaded = repo2.downloads.value.firstOrNull { it.id == "dl-1" }
        assertNotNull(reloaded)
        assertEquals(DownloadStatus.COMPLETED, reloaded!!.status)
        assertEquals("content://media/external/downloads/42", reloaded.localUri)
        assertNull(reloaded.totalBytes)

        // Failed -> Retry -> Cancel
        repo2.markFailed("dl-1", "Network timeout")
        assertEquals(DownloadStatus.FAILED, repo2.downloads.value.first().status)
        val retried = repo2.retry("dl-1")
        assertNotNull(retried)
        assertEquals(DownloadStatus.QUEUED, retried!!.status)
        repo2.cancel("dl-1")
        assertEquals(DownloadStatus.CANCELED, repo2.downloads.value.first().status)
    }

    @Test
    fun `BlobTransferSession assembles bounded chunks and deletes temp file on abort`() {
        val tmpDir = createTempDirectory("braveo_blob_test").toFile()
        try {
            val part1 = File(tmpDir, "t1.part")
            val session = BlobTransferSession(
                transferId = "t1",
                ownerKey = 101,
                fileName = "archive.bin",
                mimeType = "application/octet-stream",
                totalBytes = 1024L,
                tempFile = part1
            )
            val c1 = ByteArray(512) { 1 }
            val c2 = ByteArray(512) { 2 }
            assertTrue(session.appendChunk(c1))
            assertTrue(session.appendChunk(c2))
            assertEquals(1024L, session.finishAndClose())
            assertArrayEquals(c1 + c2, part1.readBytes())

            // Oversized chunk (> 256 KB) is rejected
            val part2 = File(tmpDir, "t2.part")
            val aborted = BlobTransferSession(
                transferId = "t2",
                ownerKey = 101,
                fileName = "big.bin",
                mimeType = "application/octet-stream",
                totalBytes = null,
                tempFile = part2
            )
            var threw = false
            try {
                aborted.appendChunk(ByteArray(BlobTransferSession.MAX_BLOB_CHUNK_BYTES + 1))
            } catch (_: IllegalArgumentException) {
                threw = true
            }
            assertTrue(threw)
            aborted.abortAndDelete()
            assertFalse(part2.exists())
            assertFalse(aborted.appendChunk(ByteArray(16)))
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
