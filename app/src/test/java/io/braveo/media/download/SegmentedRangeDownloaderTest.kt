package io.braveo.media.download

import io.braveo.media.youtube.MediaHttpClients
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class SegmentedRangeDownloaderTest {

    @Test
    fun `segmented parallel download matches single-stream bytes for 3MB payload`(): Unit = runBlocking {
        val totalSize = 3 * 1024 * 1024
        val payload = ByteArray(totalSize) { i -> ((i * 31) and 0xFF).toByte() }
        val dir = Files.createTempDirectory("seg_dl").toFile()
        val outFile = File(dir, "video.part")

        val rangeRequestCount = AtomicInteger(0)
        val server = ServerSocket(0)
        val serverThread = thread {
            // Expect 1 HEAD + 4 Range GETs
            repeat(5) {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    var rangeHeader: String? = null
                    var line = reader.readLine()
                    while (!line.isNullOrEmpty()) {
                        if (line.startsWith("Range:", ignoreCase = true)) {
                            rangeHeader = line.substringAfter(':').trim()
                        }
                        line = reader.readLine()
                    }
                    val out = socket.getOutputStream()
                    if (requestLine.startsWith("HEAD ")) {
                        val headers = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Accept-Ranges: bytes\r\n")
                            append("Content-Length: $totalSize\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray())
                        out.flush()
                    } else if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                        rangeRequestCount.incrementAndGet()
                        val parts = rangeHeader.removePrefix("bytes=").split("-")
                        val start = parts[0].toInt()
                        val end = parts[1].toInt()
                        val len = end - start + 1
                        val headers = buildString {
                            append("HTTP/1.1 206 Partial Content\r\n")
                            append("Content-Range: bytes $start-$end/$totalSize\r\n")
                            append("Content-Length: $len\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray())
                        out.write(payload, start, len)
                        out.flush()
                    }
                }
            }
        }

        val downloader = RangeStreamDownloader(OkHttpClient())
        val result = downloader.downloadToFile(
            url = "http://127.0.0.1:${server.localPort}/video.mp4",
            targetFile = outFile,
            enableSegmentedDownload = true
        )

        serverThread.join(5000)
        server.close()

        assertEquals(4, rangeRequestCount.get())
        assertEquals(totalSize.toLong(), result.bytesWritten)
        assertArrayEquals(payload, outFile.readBytes())
        dir.deleteRecursively()
    }

    @Test
    fun `falls back to single-stream 128KB download when Accept-Ranges is absent`(): Unit = runBlocking {
        val totalSize = 512 * 1024
        val payload = ByteArray(totalSize) { i -> (i and 0x7F).toByte() }
        val dir = Files.createTempDirectory("fallback_dl").toFile()
        val outFile = File(dir, "audio.part")

        val server = ServerSocket(0)
        val serverThread = thread {
            repeat(2) {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    var line = reader.readLine()
                    while (!line.isNullOrEmpty()) {
                        line = reader.readLine()
                    }
                    val out = socket.getOutputStream()
                    if (requestLine.startsWith("HEAD ")) {
                        val headers = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Length: $totalSize\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray())
                        out.flush()
                    } else {
                        val headers = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Length: $totalSize\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        out.write(headers.toByteArray())
                        out.write(payload)
                        out.flush()
                    }
                }
            }
        }

        val downloader = RangeStreamDownloader(OkHttpClient())
        val result = downloader.downloadToFile(
            url = "http://127.0.0.1:${server.localPort}/audio.m4a",
            targetFile = outFile,
            enableSegmentedDownload = true
        )

        serverThread.join(5000)
        server.close()

        assertEquals(totalSize.toLong(), result.bytesWritten)
        assertArrayEquals(payload, outFile.readBytes())
        assertTrue(MediaHttpClients.downloadClient.interceptors.isEmpty())
        assertNull(MediaHttpClients.downloadClient.cache)
        dir.deleteRecursively()
    }
}
