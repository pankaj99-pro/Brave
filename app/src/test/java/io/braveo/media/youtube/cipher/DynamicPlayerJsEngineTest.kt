package io.braveo.media.youtube.cipher

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.nio.file.Files

class DynamicPlayerJsEngineTest {

    @Test
    fun `normalizes relative and protocol-relative player URLs`() {
        val dir = Files.createTempDirectory("player_norm").toFile()
        val engine = DynamicPlayerJsEngine(
            source = object : PlayerJsSource {
                override suspend fun resolvePlayerUrl(videoId: String?) = null
                override suspend fun downloadScript(url: String) = null
            },
            cacheDir = dir
        )

        assertEquals(
            "https://www.youtube.com/s/player/abc12345/base.js",
            engine.normalizePlayerUrl("//www.youtube.com/s/player/abc12345/base.js")
        )
        assertEquals(
            "https://www.youtube.com/s/player/abc12345/base.js",
            engine.normalizePlayerUrl("/s/player/abc12345/base.js")
        )
        assertEquals("abc12345", engine.extractPlayerId("https://www.youtube.com/s/player/abc12345/base.js"))
    }

    @Test
    fun `caches by player hash, respects TTL, and supports forceRefresh`() = runBlocking {
        val dir = Files.createTempDirectory("player_cache").toFile()
        var now = 1_000_000L
        var fetchCount = 0
        var currentHash = "hash1111"

        val engine = DynamicPlayerJsEngine(
            source = object : PlayerJsSource {
                override suspend fun resolvePlayerUrl(videoId: String?): String {
                    fetchCount++
                    return "/s/player/$currentHash/player_ias.vflset/en_US/base.js"
                }

                override suspend fun downloadScript(url: String): String {
                    return "/* script for $currentHash */"
                }
            },
            cacheDir = dir,
            ttlMs = 10_000L,
            clockMs = { now }
        )

        val first = engine.getPlayerBundle("vid1")
        assertNotNull(first)
        assertEquals("hash1111", first?.playerId)
        assertEquals(1, fetchCount)

        // Within TTL -> cache hit
        now += 5_000L
        val cached = engine.getPlayerBundle("vid1")
        assertEquals("hash1111", cached?.playerId)
        assertEquals(1, fetchCount)

        // forceRefresh -> re-fetches even within TTL
        currentHash = "hash2222"
        val forced = engine.getPlayerBundle("vid1", forceRefresh = true)
        assertEquals("hash2222", forced?.playerId)
        assertEquals(2, fetchCount)

        // Past TTL -> re-fetches
        now += 20_000L
        currentHash = "hash3333"
        val expired = engine.getPlayerBundle("vid1")
        assertEquals("hash3333", expired?.playerId)
        assertEquals(3, fetchCount)
    }
}
