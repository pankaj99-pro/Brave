package io.braveo.media.youtube.cipher

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CipherExtractorAndDeobfuscatorTest {

    @Test
    fun `extracts signature, n-transform, and signatureTimestamp`() {
        val sampleJs = """
            var signatureTimestamp = 20555;
            var sigFn=function(a){a=a.split("");return a.join("")};
            var nFn=function(a){var b=a.split("");return b.join("")};
        """.trimIndent()

        val extractor = CipherExtractor()
        val spec = extractor.extract(sampleJs, playerId = "test1234")

        assertEquals("sigFn", spec.signatureFunctionName)
        assertEquals("nFn", spec.nTransformFunctionName)
        assertEquals(20555, spec.signatureTimestamp)
    }

    @Test
    fun `falls back to known config when regex does not match`() {
        val extractor = CipherExtractor()
        val spec = extractor.extract("/* obfuscated */", playerId = "74edf1a3")

        assertEquals("JI", spec.signatureFunctionName)
        assertEquals("GU", spec.nTransformFunctionName)
        assertEquals(20522, spec.signatureTimestamp)
    }

    @Test
    fun `detects computed array indices`() {
        val padding = "x".repeat(120)
        val js = """var aX="$padding".split(";"); var y=aX[b^c];"""
        assertTrue(CipherExtractor().hasComputedArrayIndices(js))
    }

    @Test
    fun `deobfuscateStreamUrl retries once with forceRefresh on initial failure`() = runBlocking {
        val dir = Files.createTempDirectory("cipher_retry").toFile()
        var version = 1
        val engine = DynamicPlayerJsEngine(
            source = object : PlayerJsSource {
                override suspend fun resolvePlayerUrl(videoId: String?) =
                    "/s/player/build00$version/base.js"

                override suspend fun downloadScript(url: String): String {
                    val v = version++
                    return "var sigFn=function(a){/* v$v */a=a.split(\"\");return a.join(\"\")};"
                }
            },
            cacheDir = dir
        )

        var sigCalls = 0
        val runner = object : JsCipherRunner {
            override suspend fun evalSignature(
                snippetOrScript: String,
                funcName: String?,
                encryptedSig: String
            ): String? {
                sigCalls++
                // Fail on v1, succeed on v2 after forceRefresh
                return if (snippetOrScript.contains("v1")) null else "DECRYPTED_SIG"
            }

            override suspend fun evalNParam(
                snippetOrScript: String,
                funcName: String?,
                nValue: String
            ): String = "NEW_N"
        }

        val deobfuscator = CipherDeobfuscator(engine, CipherExtractor(), runner)
        val result = deobfuscator.deobfuscateStreamUrl(
            signatureCipher = "s=ENC_SIG&sp=sig&url=https%3A%2F%2Fexample.com%2Fvideoplayback%3Fn%3DOLD_N",
            videoId = "vid123"
        )

        assertNotNull(result)
        assertEquals(2, sigCalls)
        assertTrue(result!!.contains("sig=DECRYPTED_SIG"))
        assertTrue(result.contains("n=NEW_N"))
    }
}
