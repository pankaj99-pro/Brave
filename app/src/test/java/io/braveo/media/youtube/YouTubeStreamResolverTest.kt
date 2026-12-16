package io.braveo.media.youtube

import io.braveo.media.model.YouTubeClient
import io.braveo.media.model.YouTubeDownloadStatus
import io.braveo.media.youtube.cipher.CipherDeobfuscator
import io.braveo.media.youtube.cipher.CipherExtractor
import io.braveo.media.youtube.cipher.DynamicPlayerJsEngine
import io.braveo.media.youtube.cipher.JsCipherRunner
import io.braveo.media.youtube.cipher.PlayerJsSource
import io.braveo.media.youtube.potoken.PoTokenGenerator
import io.braveo.media.youtube.potoken.PoTokenMinter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class YouTubeStreamResolverTest {

    private fun testDeobfuscator(): CipherDeobfuscator {
        val dir = Files.createTempDirectory("resolver_cipher").toFile()
        val engine = DynamicPlayerJsEngine(
            source = object : PlayerJsSource {
                override suspend fun resolvePlayerUrl(videoId: String?) = "/s/player/abc12345/base.js"
                override suspend fun downloadScript(url: String) =
                    "var signatureTimestamp=20555; var sigFn=function(a){a=a.split(\"\");return a.join(\"\")};"
            },
            cacheDir = dir
        )
        val runner = object : JsCipherRunner {
            override suspend fun evalSignature(snippetOrScript: String, funcName: String?, encryptedSig: String) =
                "SIG_$encryptedSig"

            override suspend fun evalNParam(snippetOrScript: String, funcName: String?, nValue: String) =
                "N_$nValue"
        }
        return CipherDeobfuscator(engine, CipherExtractor(), runner)
    }

    @Test
    fun `Tier 1 client resolves without initializing PoTokenGenerator`() = runBlocking {
        var minterCreated = 0
        val poTokenGen = PoTokenGenerator {
            minterCreated++
            object : PoTokenMinter {
                override val isExpired = false
                override val isDestroyed = false
                override suspend fun attest() {}
                override suspend fun mintPoToken(identifier: String) = "pot"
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
            ): RawPlayerResponse {
                return RawPlayerResponse(
                    playabilityStatus = "OK",
                    reason = null,
                    isLiveContent = false,
                    drmIndicators = emptyList(),
                    formats = listOf(
                        RawInnerTubeFormat(
                            itag = 18,
                            url = "https://rr1.googlevideo.com/videoplayback?itag=18",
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

        val resolver = YouTubeStreamResolver(
            transport = transport,
            cipherDeobfuscator = testDeobfuscator(),
            poTokenGenerator = poTokenGen
        )

        val result = resolver.resolveStream("tier1Vid")
        assertEquals(YouTubeDownloadStatus.SUPPORTED, result.status)
        assertTrue(result.isDownloadable)
        assertEquals(0, minterCreated)
        assertFalse(poTokenGen.isInitialized)
    }

    @Test
    fun `falls back to Tier 2 WEB_REMIX and recreates PoToken once on LOGIN_REQUIRED`() = runBlocking {
        var minterCreated = 0
        var mintCounter = 0
        val poTokenGen = PoTokenGenerator {
            minterCreated++
            val generation = minterCreated
            object : PoTokenMinter {
                override val isExpired = false
                override val isDestroyed = false
                override suspend fun attest() {}
                override suspend fun mintPoToken(identifier: String): String {
                    mintCounter++
                    return "pot_gen${generation}_$mintCounter"
                }
                override fun close() {}
            }
        }

        val seenClients = mutableListOf<YouTubeClient>()
        var webRemixAttempts = 0
        val transport = object : InnerTubePlayerTransport {
            override suspend fun fetchPlayer(
                videoId: String,
                client: YouTubeClient,
                signatureTimestamp: Int?,
                poToken: String?,
                visitorData: String?
            ): RawPlayerResponse {
                seenClients.add(client)
                if (client != YouTubeClient.WEB_REMIX) {
                    return RawPlayerResponse("UNPLAYABLE", "Tier 1 blocked", false, emptyList(), emptyList())
                }
                webRemixAttempts++
                return if (webRemixAttempts == 1) {
                    RawPlayerResponse("LOGIN_REQUIRED", "Stale PoToken", false, emptyList(), emptyList())
                } else {
                    RawPlayerResponse(
                        playabilityStatus = "OK",
                        reason = null,
                        isLiveContent = false,
                        drmIndicators = emptyList(),
                        formats = listOf(
                            RawInnerTubeFormat(
                                itag = 140,
                                url = "https://rr2.googlevideo.com/videoplayback?itag=140&n=rawN",
                                signatureCipher = null,
                                mimeType = """audio/mp4; codecs="mp4a.40.2"""",
                                bitrate = 128_000L,
                                width = null,
                                height = null,
                                contentLength = 1_200_000L,
                                audioTrackId = null,
                                hasDrmKeySystem = false
                            )
                        )
                    )
                }
            }
        }

        val resolver = YouTubeStreamResolver(
            transport = transport,
            cipherDeobfuscator = testDeobfuscator(),
            poTokenGenerator = poTokenGen
        )

        val result = resolver.resolveStream("tier2Vid")
        assertEquals(YouTubeDownloadStatus.SUPPORTED, result.status)
        assertEquals(
            listOf(
                YouTubeClient.VISIONOS,
                YouTubeClient.ANDROID_VR,
                YouTubeClient.TVHTML5,
                YouTubeClient.IOS,
                YouTubeClient.WEB_REMIX,
                YouTubeClient.WEB_REMIX
            ),
            seenClients
        )
        assertEquals(2, minterCreated)
        assertTrue(result.audioUrl!!.contains("n=N_rawN"))
        assertTrue(result.audioUrl!!.contains("pot="))
    }

    @Test
    fun `short-circuits to PROTECTED when drmParams is present`() = runBlocking {
        val poTokenGen = PoTokenGenerator { error("Should not be called") }
        val transport = object : InnerTubePlayerTransport {
            override suspend fun fetchPlayer(
                videoId: String,
                client: YouTubeClient,
                signatureTimestamp: Int?,
                poToken: String?,
                visitorData: String?
            ) = RawPlayerResponse(
                playabilityStatus = "OK",
                reason = null,
                isLiveContent = false,
                drmIndicators = listOf("drmParams"),
                formats = emptyList()
            )
        }

        val resolver = YouTubeStreamResolver(
            transport = transport,
            cipherDeobfuscator = testDeobfuscator(),
            poTokenGenerator = poTokenGen
        )

        val result = resolver.resolveStream("drmVid")
        assertEquals(YouTubeDownloadStatus.PROTECTED, result.status)
        assertFalse(result.isDownloadable)
    }
}
