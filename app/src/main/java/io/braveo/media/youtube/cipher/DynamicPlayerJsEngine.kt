/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Clean-room reimplementation of Flow's dynamic player.js discovery & caching.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube.cipher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

data class PlayerJsBundle(
    val playerId: String,
    val jsUrl: String,
    val script: String,
    val fetchedAtMs: Long
)

interface PlayerJsSource {
    suspend fun resolvePlayerUrl(videoId: String?): String?
    suspend fun downloadScript(url: String): String?
}

class OkHttpPlayerJsSource(
    private val httpClient: OkHttpClient,
    private val userAgent: String = DEFAULT_USER_AGENT
) : PlayerJsSource {

    private val iframeRegex = Regex(
        """\\?/s\\?/player\\?/([a-zA-Z0-9_-]{6,})\\?/[^\s"'<>\\]+base\.js"""
    )
    private val jsUrlJsonRegex = Regex(
        """"(?:jsUrl|PLAYER_JS_URL)"\s*:\s*"([^"]*?/s/player/[a-zA-Z0-9_-]{6,}/[^"]+\.js)""""
    )

    override suspend fun resolvePlayerUrl(videoId: String?): String? = withContext(Dispatchers.IO) {
        // Primary: youtube.com/iframe_api
        val iframeBody = fetchText("https://www.youtube.com/iframe_api")
        if (!iframeBody.isNullOrBlank()) {
            val match = iframeRegex.find(iframeBody)?.value?.replace("\\/", "/")
            if (!match.isNullOrBlank()) return@withContext match
            // Fallback: extract player hash and construct canonical base.js path
            val hashOnly = Regex("""\\?/s\\?/player\\?/([a-zA-Z0-9_-]{6,})\\?/""")
                .find(iframeBody)
                ?.groupValues
                ?.getOrNull(1)
            if (!hashOnly.isNullOrBlank()) {
                return@withContext "/s/player/$hashOnly/player_ias.vflset/en_US/base.js"
            }
        }

        // Secondary fallback: embed metadata when videoId is available
        if (!videoId.isNullOrBlank()) {
            val embedBody = fetchText("https://www.youtube.com/embed/$videoId")
            if (!embedBody.isNullOrBlank()) {
                val jsUrl = jsUrlJsonRegex.find(embedBody)?.groupValues?.getOrNull(1)
                    ?.replace("\\/", "/")
                if (!jsUrl.isNullOrBlank()) return@withContext jsUrl
            }
        }
        null
    }

    override suspend fun downloadScript(url: String): String? = withContext(Dispatchers.IO) {
        fetchText(url)
    }

    private fun fetchText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    companion object {
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

class DynamicPlayerJsEngine(
    private val source: PlayerJsSource,
    private val cacheDir: File,
    private val ttlMs: Long = 6 * 60 * 60 * 1000L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val mutex = Mutex()
    private val playerIdRegex = Regex("""/s/player/([a-zA-Z0-9_-]{6,})/""")
    private val jsUrlRegex = Regex(
        """(?:/s/player/[a-zA-Z0-9_-]{6,}/[a-zA-Z0-9_./-]*base\.js|https?://[^\s"'<>]+/s/player/[a-zA-Z0-9_-]{6,}/[^\s"'<>]+\.js)"""
    )

    suspend fun getPlayerBundle(
        videoId: String? = null,
        forceRefresh: Boolean = false
    ): PlayerJsBundle? = mutex.withLock {
        val now = clockMs()
        if (!forceRefresh) {
            findFreshCachedBundle(now)?.let { return@withLock it }
        }

        val rawUrl = source.resolvePlayerUrl(videoId) ?: return@withLock findAnyCachedBundle()
        val normalizedUrl = normalizePlayerUrl(rawUrl)
        val playerId = extractPlayerId(normalizedUrl) ?: sha256Short(normalizedUrl)

        val script = source.downloadScript(normalizedUrl) ?: return@withLock findAnyCachedBundle()
        val bundle = PlayerJsBundle(
            playerId = playerId,
            jsUrl = normalizedUrl,
            script = script,
            fetchedAtMs = now
        )
        writeCache(bundle)
        bundle
    }

    suspend fun invalidateCache() = mutex.withLock {
        cacheDir.listFiles()?.forEach { it.delete() }
    }

    fun normalizePlayerUrl(raw: String): String = when {
        raw.startsWith("https://", ignoreCase = true) ||
            raw.startsWith("http://", ignoreCase = true) -> raw
        raw.startsWith("//") -> "https:$raw"
        raw.startsWith("/") -> "https://www.youtube.com$raw"
        else -> "https://www.youtube.com/$raw"
    }

    fun extractPlayerId(urlOrScript: String): String? =
        playerIdRegex.find(urlOrScript)?.groupValues?.getOrNull(1)

    fun extractPlayerUrlFromHtmlOrJs(content: String): String? =
        jsUrlRegex.find(content)?.value

    private fun bundleFile(playerId: String) = File(cacheDir, "player_$playerId.js")
    private fun metaFile(playerId: String) = File(cacheDir, "player_$playerId.meta")

    private fun findFreshCachedBundle(now: Long): PlayerJsBundle? {
        cacheDir.mkdirs()
        val metas = cacheDir.listFiles { f -> f.extension == "meta" } ?: return null
        for (meta in metas.sortedByDescending { it.lastModified() }) {
            val parts = meta.readText().lines()
            if (parts.size < 3) continue
            val playerId = parts[0]
            val jsUrl = parts[1]
            val fetchedAt = parts[2].toLongOrNull() ?: continue
            if (now - fetchedAt in 0L..ttlMs) {
                val scriptFile = bundleFile(playerId)
                if (scriptFile.exists() && scriptFile.length() > 0) {
                    return PlayerJsBundle(playerId, jsUrl, scriptFile.readText(), fetchedAt)
                }
            }
        }
        return null
    }

    private fun findAnyCachedBundle(): PlayerJsBundle? {
        cacheDir.mkdirs()
        val metas = cacheDir.listFiles { f -> f.extension == "meta" } ?: return null
        for (meta in metas.sortedByDescending { it.lastModified() }) {
            val parts = meta.readText().lines()
            if (parts.size < 3) continue
            val playerId = parts[0]
            val jsUrl = parts[1]
            val fetchedAt = parts[2].toLongOrNull() ?: 0L
            val scriptFile = bundleFile(playerId)
            if (scriptFile.exists() && scriptFile.length() > 0) {
                return PlayerJsBundle(playerId, jsUrl, scriptFile.readText(), fetchedAt)
            }
        }
        return null
    }

    private fun writeCache(bundle: PlayerJsBundle) {
        cacheDir.mkdirs()
        bundleFile(bundle.playerId).writeText(bundle.script)
        metaFile(bundle.playerId).writeText(
            "${bundle.playerId}\n${bundle.jsUrl}\n${bundle.fetchedAtMs}"
        )
    }

    private fun sha256Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }.take(12)
    }
}
