package com.fullscreen.tube.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.FrameLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors

@androidx.compose.runtime.Immutable
internal data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val url: String = "",
    val title: String = "New Tab",
    val isPrivate: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isLoading: Boolean = false,
    val isPlaying: Boolean = false,
    val lastAccessedAt: Long = System.currentTimeMillis(),
    val savedStateBundle: Bundle? = null,
    val thumbnail: Bitmap? = null
) {
    val isNewTab: Boolean get() = url.isBlank() || url == "about:blank"
}

/**
 * Pure LRU session store capping live WebView instances in memory.
 * Generic over [T] so eviction behavior can be unit-tested on the JVM without WebView stubs.
 */
internal class TabSessionStore<T>(
    private val maxLiveSessions: Int = DEFAULT_MAX_LIVE_SESSIONS
) {
    private val sessions = LinkedHashMap<String, T>(maxLiveSessions, 0.75f, true)

    val liveCount: Int get() = sessions.size

    fun get(tabId: String): T? = sessions[tabId]

    fun contains(tabId: String): Boolean = sessions.containsKey(tabId)

    fun put(
        tabId: String,
        session: T,
        activeTabId: String?,
        onEvict: (evictedTabId: String, evictedSession: T) -> Unit
    ) {
        sessions[tabId] = session
        while (sessions.size > maxLiveSessions) {
            val lruEntry = sessions.entries.firstOrNull { it.key != tabId && it.key != activeTabId }
                ?: sessions.entries.firstOrNull { it.key != tabId }
                ?: break
            sessions.remove(lruEntry.key)
            onEvict(lruEntry.key, lruEntry.value)
        }
    }

    fun remove(tabId: String): T? = sessions.remove(tabId)

    fun clearAll(onEach: (tabId: String, session: T) -> Unit) {
        val copy = sessions.entries.toList()
        sessions.clear()
        copy.forEach { onEach(it.key, it.value) }
    }

    fun liveTabIds(): Set<String> = sessions.keys.toSet()

    companion object {
        const val DEFAULT_MAX_LIVE_SESSIONS = 4
    }
}

internal fun shouldLoadUrlInWebView(requestedUrl: String, currentWebViewUrl: String?): Boolean {
    if (requestedUrl.isBlank() || requestedUrl == "about:blank") return false
    val current = currentWebViewUrl?.trim().orEmpty()
    return current != requestedUrl.trim()
}

internal class SharedPreferencesTabStorage(context: Context) : BookmarkStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("braveo_tabs_state", Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        prefs.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }
}

internal class TabManager(
    private val storage: BookmarkStorage? = null,
    maxLiveSessions: Int = TabSessionStore.DEFAULT_MAX_LIVE_SESSIONS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    cacheDir: File? = null
) {
    constructor(context: Context) : this(
        storage = SharedPreferencesTabStorage(context),
        cacheDir = File(context.applicationContext.cacheDir, "tab_thumbs")
    )

    private val thumbDir: File? = cacheDir?.apply { mkdirs() }
    private val thumbIoExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessionStore = TabSessionStore<WebView>(maxLiveSessions)
    private var hostContainer: FrameLayout? = null
    var onWebViewDestroyed: ((WebView) -> Unit)? = null

    private val restored = restorePersistedTabs()
    private val _tabs = MutableStateFlow(restored.first)
    private val _activeTabId = MutableStateFlow(restored.second)

    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    val activeTab: BrowserTab
        get() = _tabs.value.firstOrNull { it.id == _activeTabId.value } ?: _tabs.value.first()

    val activeWebView: WebView?
        get() = sessionStore.get(_activeTabId.value)

    private fun restorePersistedTabs(): Pair<List<BrowserTab>, String> {
        val raw = storage?.getString(KEY_TABS_JSON)
        if (!raw.isNullOrBlank()) {
            try {
                val root = JSONObject(raw)
                val arr = root.optJSONArray("tabs")
                val savedActiveId = root.optString("activeTabId", "")
                if (arr != null && arr.length() > 0) {
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val id = obj.optString("id").ifBlank { UUID.randomUUID().toString() }
                            val url = obj.optString("url", "")
                            val title = obj.optString("title", "New Tab").ifBlank { "New Tab" }
                            val cachedThumb = if (url.isNotBlank() && url != "about:blank") {
                                loadCachedThumbnail(id)
                            } else {
                                null
                            }
                            add(
                                BrowserTab(
                                    id = id,
                                    url = url,
                                    title = title,
                                    isPrivate = false,
                                    lastAccessedAt = nowMs(),
                                    thumbnail = cachedThumb
                                )
                            )
                        }
                    }
                    if (list.isNotEmpty()) {
                        val active = list.firstOrNull { it.id == savedActiveId }?.id ?: list.first().id
                        return list to active
                    }
                }
            } catch (_: JSONException) {
                // Fall back to fresh tab
            }
        }
        val initialTab = BrowserTab(
            title = "New Tab",
            isPrivate = false,
            lastAccessedAt = nowMs()
        )
        return listOf(initialTab) to initialTab.id
    }

    private fun persistNormalTabs() {
        val store = storage ?: return
        val normalTabs = _tabs.value.filter { !it.isPrivate }
        val arr = JSONArray()
        normalTabs.forEach { tab ->
            arr.put(
                JSONObject().apply {
                    put("id", tab.id)
                    put("url", tab.url)
                    put("title", tab.title)
                }
            )
        }
        val activeNormalId = normalTabs.firstOrNull { it.id == _activeTabId.value }?.id
            ?: normalTabs.firstOrNull()?.id
            ?: ""
        val root = JSONObject().apply {
            put("activeTabId", activeNormalId)
            put("tabs", arr)
        }
        store.putString(KEY_TABS_JSON, root.toString())
    }

    fun attachHost(container: FrameLayout) {
        if (hostContainer === container) return
        hostContainer = container
        // Re-attach any already-live WebViews if the host view was recreated
        sessionStore.liveTabIds().forEach { tabId ->
            val wv = sessionStore.get(tabId) ?: return@forEach
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.visibility = if (tabId == _activeTabId.value && !activeTab.isNewTab) {
                View.VISIBLE
            } else {
                View.GONE
            }
            container.addView(
                wv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
    }

    fun getOrCreateWebView(
        tab: BrowserTab,
        factory: (BrowserTab) -> WebView
    ): WebView {
        sessionStore.get(tab.id)?.let { existing ->
            return existing
        }
        val created = factory(tab)
        val bundle = if (tab.isPrivate) null else tab.savedStateBundle
        if (bundle != null) {
            created.restoreState(bundle)
            updateTab(tab.id) { it.copy(savedStateBundle = null) }
        } else if (!tab.isNewTab && shouldLoadUrlInWebView(tab.url, created.url)) {
            created.loadUrl(tab.url)
        }
        hostContainer?.let { host ->
            if (created.parent !== host) {
                (created.parent as? ViewGroup)?.removeView(created)
                host.addView(
                    created,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
        }
        sessionStore.put(
            tabId = tab.id,
            session = created,
            activeTabId = _activeTabId.value
        ) { evictedId, evictedWebView ->
            val evictedIsPrivate = _tabs.value.any { it.id == evictedId && it.isPrivate }
            if (!evictedIsPrivate) {
                val stateBundle = Bundle()
                evictedWebView.saveState(stateBundle)
                updateTab(evictedId) { it.copy(savedStateBundle = stateBundle) }
            }
            destroyWebView(evictedWebView, isPrivate = evictedIsPrivate)
        }
        syncVisibility()
        return created
    }

    private fun loadCachedThumbnail(tabId: String): Bitmap? {
        val dir = thumbDir ?: return null
        val file = File(dir, "$tabId.jpg")
        if (!file.isFile) return null
        return runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    }

    private fun saveCachedThumbnailAsync(tabId: String, bmp: Bitmap) {
        val dir = thumbDir ?: return
        thumbIoExecutor.execute {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, "$tabId.jpg")
                FileOutputStream(file).use { out ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
            }
        }
    }

    private fun deleteCachedThumbnail(tabId: String) {
        val dir = thumbDir ?: return
        thumbIoExecutor.execute {
            runCatching { File(dir, "$tabId.jpg").delete() }
        }
    }

    fun captureActiveThumbnail(window: Window? = null) {
        val tab = activeTab
        if (tab.isNewTab) return
        val wv = sessionStore.get(tab.id) ?: return
        if (wv.width <= 0 || wv.height <= 0) return
        val targetWidth = 360
        val targetHeight = ((wv.height.toFloat() / wv.width.toFloat()) * targetWidth)
            .toInt()
            .coerceIn(240, 720)

        fun commitThumbnail(bmp: Bitmap) {
            updateTab(tab.id) { it.copy(thumbnail = bmp) }
            if (!tab.isPrivate) {
                saveCachedThumbnailAsync(tab.id, bmp)
            }
        }

        if (window != null && wv.isAttachedToWindow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val loc = IntArray(2)
                wv.getLocationInWindow(loc)
                val rect = Rect(loc[0], loc[1], loc[0] + wv.width, loc[1] + wv.height)
                if (!rect.isEmpty) {
                    val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    PixelCopy.request(
                        window,
                        rect,
                        bmp,
                        { copyResult ->
                            if (copyResult == PixelCopy.SUCCESS) {
                                commitThumbnail(bmp)
                            } else {
                                bmp.recycle()
                                captureSoftwareThumbnail(wv, targetWidth, targetHeight)?.let(::commitThumbnail)
                            }
                        },
                        mainHandler
                    )
                    return
                }
            } catch (_: Throwable) {
                // Fall back to software canvas capture
            }
        }
        captureSoftwareThumbnail(wv, targetWidth, targetHeight)?.let(::commitThumbnail)
    }

    private fun captureSoftwareThumbnail(wv: WebView, targetWidth: Int, targetHeight: Int): Bitmap? {
        return try {
            val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
            val canvas = Canvas(bmp)
            val scale = targetWidth.toFloat() / wv.width.toFloat()
            canvas.scale(scale, scale)
            canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
            wv.draw(canvas)
            bmp
        } catch (_: Throwable) {
            null
        }
    }

    fun openNewTab(
        isPrivate: Boolean = false,
        initialUrl: String = "",
        factory: ((BrowserTab) -> WebView)? = null
    ): BrowserTab {
        val prevId = _activeTabId.value
        captureActiveThumbnail()
        sessionStore.get(prevId)?.let { prevWv ->
            prevWv.evaluateJavascript(PipVideoController.buildPipCleanupJs(), null)
            prevWv.onPause()
        }

        val domainTitle = if (initialUrl.isBlank()) {
            if (isPrivate) "Private Tab" else "New Tab"
        } else {
            extractRegistrableDomain(initialUrl) ?: initialUrl
        }
        val newTab = BrowserTab(
            url = initialUrl,
            title = domainTitle,
            isPrivate = isPrivate,
            lastAccessedAt = nowMs()
        )
        _tabs.update { it + newTab }
        _activeTabId.value = newTab.id
        if (factory != null && !newTab.isNewTab) {
            getOrCreateWebView(newTab, factory)
        }
        persistNormalTabs()
        syncVisibility()
        return newTab
    }

    fun switchToTab(
        tabId: String,
        factory: (BrowserTab) -> WebView
    ) {
        val target = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val prevId = _activeTabId.value
        if (prevId != tabId) {
            captureActiveThumbnail()
            sessionStore.get(prevId)?.let { prevWv ->
                prevWv.evaluateJavascript(PipVideoController.buildPipCleanupJs(), null)
                prevWv.onPause()
            }
        }
        updateTab(tabId) { it.copy(lastAccessedAt = nowMs()) }
        _activeTabId.value = tabId
        val wv = if (!target.isNewTab || sessionStore.contains(tabId)) {
            getOrCreateWebView(target, factory)
        } else {
            null
        }
        wv?.onResume()
        persistNormalTabs()
        syncVisibility()
    }

    fun updateTabState(
        tabId: String,
        url: String? = null,
        title: String? = null,
        canGoBack: Boolean? = null,
        canGoForward: Boolean? = null,
        isLoading: Boolean? = null,
        isPlaying: Boolean? = null
    ) {
        updateTab(tabId) { current ->
            val nextUrl = url ?: current.url
            val nextTitle = title ?: if (nextUrl.isBlank()) {
                if (current.isPrivate) "Private Tab" else "New Tab"
            } else {
                extractRegistrableDomain(nextUrl) ?: current.title
            }
            current.copy(
                url = nextUrl,
                title = nextTitle,
                canGoBack = canGoBack ?: current.canGoBack,
                canGoForward = canGoForward ?: current.canGoForward,
                isLoading = isLoading ?: current.isLoading,
                isPlaying = isPlaying ?: current.isPlaying,
                lastAccessedAt = nowMs()
            )
        }
        if (tabId == _activeTabId.value) {
            syncVisibility()
        }
    }

    fun resetTabToNewTab(tabId: String) {
        sessionStore.remove(tabId)?.let { wv ->
            val isPriv = _tabs.value.firstOrNull { it.id == tabId }?.isPrivate == true
            destroyWebView(wv, isPrivate = isPriv)
        }
        deleteCachedThumbnail(tabId)
        updateTab(tabId) {
            it.copy(
                url = "",
                title = if (it.isPrivate) "Private Tab" else "New Tab",
                canGoBack = false,
                canGoForward = false,
                isLoading = false,
                isPlaying = false,
                savedStateBundle = null,
                thumbnail = null,
                lastAccessedAt = nowMs()
            )
        }
        syncVisibility()
    }

    fun closeTab(tabId: String) {
        val closing = _tabs.value.firstOrNull { it.id == tabId } ?: return
        deleteCachedThumbnail(tabId)
        sessionStore.remove(tabId)?.let { wv ->
            destroyWebView(wv, isPrivate = closing.isPrivate)
        }

        val remaining = _tabs.value.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            val replacement = BrowserTab(
                title = "New Tab",
                isPrivate = false,
                lastAccessedAt = nowMs()
            )
            _tabs.value = listOf(replacement)
            _activeTabId.value = replacement.id
        } else {
            _tabs.value = remaining
            if (_activeTabId.value == tabId) {
                val next = remaining.maxByOrNull { it.lastAccessedAt } ?: remaining.first()
                _activeTabId.value = next.id
                sessionStore.get(next.id)?.onResume()
            }
        }

        if (closing.isPrivate && _tabs.value.none { it.isPrivate }) {
            cleanupPrivateStorage()
        }
        persistNormalTabs()
        syncVisibility()
    }

    fun closeAllTabs(isPrivate: Boolean) {
        val toClose = _tabs.value.filter { it.isPrivate == isPrivate }
        toClose.forEach { tab ->
            deleteCachedThumbnail(tab.id)
            sessionStore.remove(tab.id)?.let { wv ->
                destroyWebView(wv, isPrivate = tab.isPrivate)
            }
        }
        val remaining = _tabs.value.filterNot { it.isPrivate == isPrivate }
        if (remaining.isEmpty()) {
            val replacement = BrowserTab(
                title = "New Tab",
                isPrivate = false,
                lastAccessedAt = nowMs()
            )
            _tabs.value = listOf(replacement)
            _activeTabId.value = replacement.id
        } else {
            _tabs.value = remaining
            if (remaining.none { it.id == _activeTabId.value }) {
                val next = remaining.maxByOrNull { it.lastAccessedAt } ?: remaining.first()
                _activeTabId.value = next.id
                sessionStore.get(next.id)?.onResume()
            }
        }
        if (isPrivate) {
            cleanupPrivateStorage()
        }
        persistNormalTabs()
        syncVisibility()
    }

    fun closeAllAndCleanup() {
        val hadPrivate = _tabs.value.any { it.isPrivate }
        sessionStore.clearAll { tabId, wv ->
            val isPriv = _tabs.value.any { it.id == tabId && it.isPrivate }
            destroyWebView(wv, isPrivate = isPriv)
        }
        if (hadPrivate) {
            cleanupPrivateStorage()
        }
        hostContainer?.removeAllViews()
        hostContainer = null
        thumbIoExecutor.shutdown()
    }

    fun syncVisibility() {
        val current = activeTab
        sessionStore.liveTabIds().forEach { tabId ->
            val wv = sessionStore.get(tabId) ?: return@forEach
            val targetVisibility = if (tabId == current.id && !current.isNewTab) {
                View.VISIBLE
            } else {
                View.GONE
            }
            if (wv.visibility != targetVisibility) {
                wv.visibility = targetVisibility
            }
        }
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) transform(it) else it }
        }
        persistNormalTabs()
    }

    private fun destroyWebView(webView: WebView, isPrivate: Boolean) {
        onWebViewDestroyed?.invoke(webView)
        webView.evaluateJavascript(PipVideoController.buildPipCleanupJs(), null)
        webView.onPause()
        webView.stopLoading()
        webView.webChromeClient = null
        webView.webViewClient = android.webkit.WebViewClient()
        if (isPrivate) {
            webView.clearCache(true)
            webView.clearHistory()
            webView.clearFormData()
        }
        webView.loadUrl("about:blank")
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.removeAllViews()
        webView.destroy()
    }

    private fun cleanupPrivateStorage() {
        PrivateSessionIsolator.wipePrivateProfileStorage()
    }

    companion object {
        private const val KEY_TABS_JSON = "tabs_state_json"
    }
}
