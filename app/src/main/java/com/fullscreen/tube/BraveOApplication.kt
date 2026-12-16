package com.fullscreen.tube

import android.app.Application
import android.content.Context
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewStartUpConfig
import com.fullscreen.tube.browser.AdBlockRuntime
import com.fullscreen.tube.browser.BookmarkRepository
import com.fullscreen.tube.browser.HistoryRepository
import com.fullscreen.tube.browser.TabManager
import com.fullscreen.tube.browser.VideoSizeController
import com.fullscreen.tube.browser.download.BrowserDownloadEngine
import com.fullscreen.tube.browser.download.DownloadRepository
import io.braveo.media.youtube.MediaHttpClients
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.InetAddress
import java.util.concurrent.Executors

class BraveOApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    internal var adBlockRuntime: AdBlockRuntime? = null
        private set

    @Volatile
    internal var bookmarkRepository: BookmarkRepository? = null
        private set

    @Volatile
    internal var historyRepository: HistoryRepository? = null
        private set

    @Volatile
    internal var tabManager: TabManager? = null
        private set

    @Volatile
    internal var videoSizeController: VideoSizeController? = null
        private set

    @Volatile
    internal var downloadRepository: DownloadRepository? = null
        private set

    @Volatile
    internal var downloadEngine: BrowserDownloadEngine? = null
        private set

    override fun onCreate() {
        super.onCreate()
        // Kick off engine, storage, and network pre-warming off the main thread before Activity draws
        appScope.launch {
            MediaHttpClients.init(applicationContext)
            getSharedPreferences("braveo_ui_preferences", Context.MODE_PRIVATE)
            getOrCreateAdBlockRuntime()
            getOrCreateVideoSizeController()
            getOrCreateBookmarkRepository()
            getOrCreateTabManager()
            getOrCreateHistoryRepository()
            try {
                val executor = Executors.newSingleThreadExecutor()
                val config = WebViewStartUpConfig.Builder(executor).build()
                WebViewCompat.startUpWebView(
                    applicationContext,
                    config,
                    WebViewCompat.WebViewStartUpCallback { }
                )
            } catch (_: Throwable) {
                // Async WebView startup is best-effort
            }
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.START_SAFE_BROWSING)) {
                    WebViewCompat.startSafeBrowsing(applicationContext) { }
                }
            } catch (_: Throwable) {
                // Safe browsing pre-warm is best-effort
            }
            try {
                InetAddress.getByName("m.youtube.com")
                InetAddress.getByName("www.youtube.com")
                InetAddress.getByName("music.youtube.com")
            } catch (_: Throwable) {
                // DNS pre-warm is best-effort
            }
        }
    }

    internal fun getOrCreateAdBlockRuntime(): AdBlockRuntime =
        adBlockRuntime ?: synchronized(this) {
            adBlockRuntime ?: AdBlockRuntime(applicationContext).also {
                it.start()
                adBlockRuntime = it
            }
        }

    internal fun getOrCreateBookmarkRepository(): BookmarkRepository =
        bookmarkRepository ?: synchronized(this) {
            bookmarkRepository ?: BookmarkRepository(applicationContext).also {
                bookmarkRepository = it
            }
        }

    internal fun getOrCreateHistoryRepository(): HistoryRepository =
        historyRepository ?: synchronized(this) {
            historyRepository ?: HistoryRepository(applicationContext).also {
                historyRepository = it
            }
        }

    internal fun getOrCreateTabManager(): TabManager =
        tabManager ?: synchronized(this) {
            tabManager ?: TabManager(applicationContext).also {
                tabManager = it
            }
        }

    internal fun getOrCreateVideoSizeController(): VideoSizeController =
        videoSizeController ?: synchronized(this) {
            videoSizeController ?: VideoSizeController(applicationContext).also {
                videoSizeController = it
            }
        }

    internal fun getOrCreateDownloadRepository(): DownloadRepository =
        downloadRepository ?: synchronized(this) {
            downloadRepository ?: DownloadRepository(applicationContext).also {
                downloadRepository = it
            }
        }

    internal fun getOrCreateDownloadEngine(): BrowserDownloadEngine =
        downloadEngine ?: synchronized(this) {
            downloadEngine ?: BrowserDownloadEngine(
                context = applicationContext,
                repository = getOrCreateDownloadRepository()
            ).also {
                downloadEngine = it
            }
        }
}
