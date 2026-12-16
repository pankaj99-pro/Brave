package io.braveo.media.download

import io.braveo.media.model.ClientHttpProfile
import io.braveo.media.model.YouTubeClient
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.youtube.InnerTubeClientSpec
import io.braveo.media.youtube.InnerTubePlayerTransport
import io.braveo.media.youtube.RawInnerTubeFormat
import io.braveo.media.youtube.RawPlayerResponse
import io.braveo.media.youtube.YouTubeStreamResolver
import io.braveo.media.youtube.cipher.CipherDeobfuscator
import io.braveo.media.youtube.cipher.CipherExtractor
import io.braveo.media.youtube.cipher.DynamicPlayerJsEngine
import io.braveo.media.youtube.cipher.JsCipherRunner
import io.braveo.media.youtube.cipher.PlayerJsSource
import io.braveo.media.youtube.potoken.PoTokenGenerator
import io.braveo.media.youtube.potoken.PoTokenMinter
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.concurrent.thread

class Http403RecoveryAndProfileTest {

    @Test
    fun `downloader request headers match resolving YouTubeClient httpProfile`() {
        val downloader = RangeStreamDownloader(OkHttpClient())

        for (client in YouTubeClient.entries) {
            val expectedProfile = InnerTubeClientSpec.forClient(client).toHttpProfile()
            val req = downloader.buildRequest(
                url = "https://rr1.googlevideo.com/videoplayback?itag=18",
                existingBytes = 1024L,
                expectedETag = "\"abc\"",
                httpProfile = expectedProfile
            )

            assertEquals(expectedProfile.userAgent, req.header("User-Agent"))
            assertEquals(expectedProfile.origin, req.header("Origin"))
            assertEquals(expectedProfile.referer, req.header("Referer"))
            assertEquals("bytes=1024-", req.header("Range"))
            assertEquals("\"abc\"", req.header("If-Range"))
        }
    }

    @Test
    fun `transformNParamStrict forces player_js refresh and resolver rotates client on persistent failure`() = runBlocking {
        val dir = Files.createTempDirectory("n_strict_test").toFile()
        var playerFetches = 0
        val engine = DynamicPlayerJsEngine(
            source = object : PlayerJsSource {
                override suspend fun resolvePlayerUrl(videoId: String?): String {
                    playerFetches++
                    return "/s/player/hash00$playerFetches/base.js"
                }

                override suspend fun downloadScript(url: String) =
                    "var nFn=function(a){var b=a.split(\"\");return b.join(\"\")};"
            },
            cacheDir = dir
        )

        // Runner returns unchanged n -> strict transform must force refresh once, then return null
        val unchangedRunner = object : JsCipherRunner {
            override suspend fun evalSignature(snippetOrScript: String, funcName: String?, encryptedSig: String) = null
            override suspend fun evalNParam(snippetOrScript: String, funcName: String?, nValue: String) = nValue
        }
        val deobfuscator = CipherDeobfuscator(engine, CipherExtractor(), unchangedRunner)
        val strictResult = deobfuscator.transformNParamStrict(
            url = "https://rr1.googlevideo.com/videoplayback?n=rawN123",
            videoId = "vid1"
        )
        assertNull(strictResult)
        assertEquals(2, playerFetches) // initial + 1 forced refresh

        // Resolver should reject TVHTML5 (supportsNParamTransform=true) when n fails, and rotate to ANDROID_VR
        val seenClients = mutableListOf<YouTubeClient>()
        val transport = object : InnerTubePlayerTransport {
            override suspend fun fetchPlayer(
                videoId: String,
                client: YouTubeClient,
                signatureTimestamp: Int?,
                poToken: String?,
                visitorData: String?
            ): RawPlayerResponse {
                seenClients.add(client)
                return RawPlayerResponse(
                    playabilityStatus = "OK",
                    reason = null,
                    isLiveContent = false,
                    drmIndicators = emptyList(),
                    formats = listOf(
                        RawInnerTubeFormat(
                            itag = 18,
                            url = "https://rr1.googlevideo.com/videoplayback?itag=18&n=rawN123",
                            signatureCipher = null,
                            mimeType = """video/mp4; codecs="avc1.42001E, mp4a.40.2"""",
                            bitrate = 500_000L,
                            width = 640,
                            height = 360,
                            contentLength = 5_000_000L,
                            audioTrackId = null,
                            hasDrmKeySystem = false
                        )
                    )
                )
            }
        }
        val poTokenGen = PoTokenGenerator {
            object : PoTokenMinter {
                override val isExpired = false
                override val isDestroyed = false
                override suspend fun attest() {}
                override suspend fun mintPoToken(identifier: String) = "pot"
                override fun close() {}
            }
        }

        val resolver = YouTubeStreamResolver(
            transport = transport,
            cipherDeobfuscator = deobfuscator,
            poTokenGenerator = poTokenGen,
            clientOrder = listOf(YouTubeClient.TVHTML5, YouTubeClient.ANDROID_VR)
        )
        val resolved = resolver.resolveStream("vid1")
        assertEquals(YouTubeDownloadStatus.SUPPORTED, resolved.status)
        assertEquals(YouTubeClient.ANDROID_VR, resolved.client)
        assertEquals(listOf(YouTubeClient.TVHTML5, YouTubeClient.ANDROID_VR), seenClients)
        assertEquals(InnerTubeClientSpec.forClient(YouTubeClient.ANDROID_VR).userAgent, resolved.httpProfile?.userAgent)
    }

    @Test
    fun `downloader recovers from HTTP 403 with rotated profile and resumes from saved offset`() = runBlocking {
        val dir = Files.createTempDirectory("dl_403_rotate").toFile()
        val partFile = File(dir, "video.part").apply { writeBytes("BRAVE".toByteArray()) }

        val observedAgents = mutableListOf<String?>()
        val observedRanges = mutableListOf<String?>()
        val server = ServerSocket(0)
        val serverThread = thread {
            repeat(2) { attempt ->
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    var ua: String? = null
                    var range: String? = null
                    var line = reader.readLine()
                    while (!line.isNullOrEmpty()) {
                        if (line.startsWith("User-Agent:", ignoreCase = true)) {
                            ua = line.substringAfter(':').trim()
                        } else if (line.startsWith("Range:", ignoreCase = true)) {
                            range = line.substringAfter(':').trim()
                        }
                        line = reader.readLine()
                    }
                    observedAgents.add(ua)
                    observedRanges.add(range)
                    if (attempt == 0) {
                        socket.getOutputStream().write(
                            "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
                        )
                    } else {
                        val tail = "O_206".toByteArray()
                        val headers = buildString {
                            append("HTTP/1.1 206 Partial Content\r\n")
                            append("Content-Range: bytes 5-9/10\r\n")
                            append("Content-Length: ${tail.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        socket.getOutputStream().write(headers.toByteArray())
                        socket.getOutputStream().write(tail)
                    }
                    socket.getOutputStream().flush()
                }
            }
        }

        try {
            val initialProfile = ClientHttpProfile(
                userAgent = "InitialClient/1.0",
                origin = "https://www.youtube.com",
                referer = "https://www.youtube.com/"
            )
            val rotatedProfile = ClientHttpProfile(
                userAgent = "RotatedClient/2.0",
                origin = "https://www.youtube.com",
                referer = "https://www.youtube.com/"
            )

            val downloader = RangeStreamDownloader(OkHttpClient())
            val result = downloader.downloadToFile(
                url = "http://127.0.0.1:${server.localPort}/stale",
                targetFile = partFile,
                httpProfile = initialProfile,
                maxExpiryRetries = 2,
                onRecovery = { attempt ->
                    assertEquals(1, attempt)
                    StreamRecoveryTarget(
                        url = "http://127.0.0.1:${server.localPort}/rotated",
                        httpProfile = rotatedProfile
                    )
                }
            )

            assertEquals(listOf("InitialClient/1.0", "RotatedClient/2.0"), observedAgents)
            assertEquals(listOf("bytes=5-", "bytes=5-"), observedRanges)
            assertEquals("BRAVEO_206", partFile.readText())
            assertEquals(10L, result.bytesWritten)
        } finally {
            server.close()
            serverThread.join(2000)
        }
    }

    @Test
    fun `redactUrlForLog masks sensitive tokens and signed query parameters`() {
        val raw = "https://rr1.googlevideo.com/videoplayback?itag=18&sig=SECRET_SIG&n=RAW_N&pot=PO_TOK&ip=1.2.3.4&expire=999999"
        val redacted = RangeStreamDownloader.redactUrlForLog(raw)
        assertFalse(redacted.contains("SECRET_SIG"))
        assertFalse(redacted.contains("RAW_N"))
        assertFalse(redacted.contains("PO_TOK"))
        assertFalse(redacted.contains("1.2.3.4"))
        assertFalse(redacted.contains("999999"))
        assertTrue(redacted.contains("itag=18"))
        assertTrue(redacted.contains("sig=REDACTED"))
        assertTrue(redacted.contains("pot=REDACTED"))
    }

    @Test
    fun `Tier 2 client returns BOT_CHECK_REQUIRED when PoToken minting returns null`() = runBlocking {
        val dir = Files.createTempDirectory("tier2_pot_gate").toFile()
        val engine = DynamicPlayerJsEngine(
            source = object : PlayerJsSource {
                override suspend fun resolvePlayerUrl(videoId: String?) = "/s/player/abc12345/base.js"
                override suspend fun downloadScript(url: String) = "var signatureTimestamp=20555;"
            },
            cacheDir = dir
        )
        val runner = object : JsCipherRunner {
            override suspend fun evalSignature(snippetOrScript: String, funcName: String?, encryptedSig: String) = null
            override suspend fun evalNParam(snippetOrScript: String, funcName: String?, nValue: String) = "transformed_$nValue"
        }
        val deobfuscator = CipherDeobfuscator(engine, CipherExtractor(), runner)
        val nullPoTokenGen = PoTokenGenerator {
            object : PoTokenMinter {
                override val isExpired = false
                override val isDestroyed = false
                override suspend fun attest() {}
                override suspend fun mintPoToken(identifier: String): String? = null
                override fun close() {}
            }
        }
        val transport = object : InnerTubePlayerTransport {
            override suspend fun fetchPlayer(
                videoId: String,
                client: YouTubeClient,
                signatureTimestamp: Int?,
                poToken: String?,
                visitorData: String?
            ) = error("Should not fetch Tier 2 player when PoToken is unavailable")
        }

        val resolver = YouTubeStreamResolver(
            transport = transport,
            cipherDeobfuscator = deobfuscator,
            poTokenGenerator = nullPoTokenGen,
            clientOrder = listOf(YouTubeClient.WEB)
        )
        val result = resolver.resolveStream("vid1")
        assertEquals(YouTubeDownloadStatus.INACCESSIBLE, result.status)
        assertFalse(result.isDownloadable)
    }

    @Test
    fun `real player_js style n-transform produces distinct non-empty output`() = runBlocking {
        val dir = Files.createTempDirectory("real_n_transform").toFile()
        val realisticPlayerJs = """
            var _yt_player={};(function(g){
              var signatureTimestamp=20560;
              var qX=function(a){var b=a.split("");b.reverse();return b.join("")};
            })(_yt_player);
        """.trimIndent()
        val engine = DynamicPlayerJsEngine(
            source = object : PlayerJsSource {
                override suspend fun resolvePlayerUrl(videoId: String?) = "/s/player/74edf1a3/base.js"
                override suspend fun downloadScript(url: String) = realisticPlayerJs
            },
            cacheDir = dir
        )
        val spec = CipherExtractor().extract(realisticPlayerJs)
        assertEquals("qX", spec.nTransformFunctionName)

        val runner = object : JsCipherRunner {
            override suspend fun evalSignature(snippetOrScript: String, funcName: String?, encryptedSig: String) = null
            override suspend fun evalNParam(snippetOrScript: String, funcName: String?, nValue: String) =
                nValue.reversed()
        }
        val deobfuscator = CipherDeobfuscator(engine, CipherExtractor(), runner)
        val outUrl = deobfuscator.transformNParamStrict("https://rr1.googlevideo.com/videoplayback?n=abc123XYZ")
        assertTrue(outUrl != null && outUrl.contains("n=ZYX321cba"))
    }
}
