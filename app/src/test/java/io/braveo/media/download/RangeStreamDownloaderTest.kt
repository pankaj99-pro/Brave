package io.braveo.media.download

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread

class RangeStreamDownloaderTest {

    @Test
    fun `resumes partial file with HTTP Range and validates Content-Range`() = runBlocking {
        val dir = Files.createTempDirectory("range_dl").toFile()
        val partFile = File(dir, "video.part").apply { writeBytes("HELLO".toByteArray()) }

        var observedRangeHeader: String? = null
        val server = ServerSocket(0)
        val serverThread = thread {
            server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                var line = reader.readLine()
                while (!line.isNullOrEmpty()) {
                    if (line.startsWith("Range:", ignoreCase = true)) {
                        observedRangeHeader = line.substringAfter(':').trim()
                    }
                    line = reader.readLine()
                }
                val payload = "WORLD".toByteArray()
                val headers = buildString {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes 5-9/10\r\n")
                    append("Content-Length: ${payload.size}\r\n")
                    append("ETag: \"v1\"\r\n")
                    append("Connection: close\r\n\r\n")
                }
                socket.getOutputStream().write(headers.toByteArray())
                socket.getOutputStream().write(payload)
                socket.getOutputStream().flush()
            }
        }

        try {
            val downloader = RangeStreamDownloader(OkHttpClient())
            val res = downloader.downloadToFile(
                url = "http://127.0.0.1:${server.localPort}/stream",
                targetFile = partFile,
                expectedETag = "\"v1\""
            )
            assertEquals("bytes=5-", observedRangeHeader)
            assertEquals("HELLOWORLD", partFile.readText())
            assertEquals(10L, res.bytesWritten)
            assertEquals(10L, res.totalBytes)
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }

    @Test
    fun `throws HttpRangeMismatchException when Content-Range offset does not match`() = runBlocking {
        val dir = Files.createTempDirectory("range_mismatch").toFile()
        val partFile = File(dir, "video.part").apply { writeBytes("HELLO".toByteArray()) }

        val server = ServerSocket(0)
        val serverThread = thread {
            server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                while (!reader.readLine().isNullOrEmpty()) {}
                val headers = buildString {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes 0-4/10\r\n")
                    append("Content-Length: 5\r\n")
                    append("Connection: close\r\n\r\n")
                }
                socket.getOutputStream().write(headers.toByteArray())
                socket.getOutputStream().write("HELLO".toByteArray())
                socket.getOutputStream().flush()
            }
        }

        try {
            val downloader = RangeStreamDownloader(OkHttpClient())
            var threw = false
            try {
                downloader.downloadToFile(
                    url = "http://127.0.0.1:${server.localPort}/stream",
                    targetFile = partFile
                )
            } catch (_: HttpRangeMismatchException) {
                threw = true
            }
            assertTrue(threw)
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }

    @Test
    fun `refreshes URL once on HTTP 403 expiration`() = runBlocking {
        val dir = Files.createTempDirectory("range_403").toFile()
        val partFile = File(dir, "video.part")

        val server = ServerSocket(0)
        val serverThread = thread {
            repeat(2) { attempt ->
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) {}
                    if (attempt == 0) {
                        val resp = "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        socket.getOutputStream().write(resp.toByteArray())
                    } else {
                        val payload = "FRESH".toByteArray()
                        val resp = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                        socket.getOutputStream().write(resp.toByteArray())
                        socket.getOutputStream().write(payload)
                    }
                    socket.getOutputStream().flush()
                }
            }
        }

        try {
            val downloader = RangeStreamDownloader(OkHttpClient())
            var refreshCount = 0
            val res = downloader.downloadToFile(
                url = "http://127.0.0.1:${server.localPort}/expired",
                targetFile = partFile,
                onUrlExpired = {
                    refreshCount++
                    "http://127.0.0.1:${server.localPort}/fresh"
                }
            )
            assertEquals(1, refreshCount)
            assertEquals("FRESH", partFile.readText())
            assertEquals(5L, res.bytesWritten)
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }
}
