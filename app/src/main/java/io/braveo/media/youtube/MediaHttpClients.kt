/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Shared OkHttpClient, CookieJar, and visitorData holder for InnerTube & MediaDownloadWorker.
 * See FLOW_ATTRIBUTION.md for upstream credits.
 */
package io.braveo.media.youtube

import android.content.Context
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object MediaHttpClients {

    @Volatile
    var lastVisitorData: String? = null

    @Volatile
    private var appCacheDir: File? = null

    fun init(context: Context) {
        if (appCacheDir == null) {
            appCacheDir = File(context.applicationContext.cacheDir, "okhttp_media_cache")
        }
    }

    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    private val sharedCookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host.lowercase()
            if (!isAllowedMediaHost(host)) return
            cookieStore[host] = cookies.toMutableList()
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val host = url.host.lowercase()
            if (!isAllowedMediaHost(host)) return emptyList()
            val now = System.currentTimeMillis()
            return cookieStore[host]?.filter { it.expiresAt > now }.orEmpty()
        }

        private fun isAllowedMediaHost(host: String): Boolean =
            host == "youtube.com" || host.endsWith(".youtube.com") ||
                host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    }

    private val sharedConnectionPool by lazy {
        ConnectionPool(8, 5, TimeUnit.MINUTES)
    }

    private val sharedDispatcher by lazy {
        Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        }
    }

    val sharedClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(sharedCookieJar)
            .connectionPool(sharedConnectionPool)
            .dispatcher(sharedDispatcher)
            .apply {
                appCacheDir?.let { dir ->
                    cache(Cache(dir, 20L * 1024L * 1024L))
                }
            }
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Dedicated high-throughput client for streaming downloads: reuses the shared
     * ConnectionPool and Dispatcher, disables HTTP disk caching, and carries zero
     * body-buffering or ad-block interceptors.
     */
    val downloadClient: OkHttpClient by lazy {
        sharedClient.newBuilder()
            .cache(null)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
