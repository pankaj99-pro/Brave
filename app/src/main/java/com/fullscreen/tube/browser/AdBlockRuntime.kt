package com.fullscreen.tube.browser

import android.content.Context
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mlm.adblock.AdblockEngine
import org.mlm.adblock.BlockDecision
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.charset.StandardCharsets
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal data class AdBlockUiState(
    val enabled: Boolean = true,
    val ready: Boolean = false,
    val updating: Boolean = true,
    val loadedListCount: Int = 0,
    val blockedRequestCount: Long = 0,
    val failOpenCount: Long = 0,
    val unknownSourceCount: Long = 0,
    val statusMessage: String = "Preparing content filters"
)

private data class DownloadedFilterList(
    val name: String,
    val contents: String
)

private data class CachedFilterBundle(
    val rules: String,
    val listCount: Int,
    val updatedAt: Long
)

internal class AdBlockRuntime(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val updateInProgress = AtomicBoolean(false)
    private val enabled = AtomicBoolean(
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREFERENCE_ENABLED, true)
    )
    private val activePage = AtomicReference("")
    private val generationCounter = AtomicLong(0)
    private val engineLock = Any()
    private var engine: AdblockEngine? = null
    private var serviceWorkerClientInstalled = false
    private val cacheFile = File(appContext.filesDir, "content-filters.txt")
    private val _state = MutableStateFlow(AdBlockUiState(enabled = enabled.get()))

    val state: StateFlow<AdBlockUiState> = _state.asStateFlow()
    val isBlockingEnabled: Boolean get() = enabled.get()
    val generation: Long get() = generationCounter.get()
    val currentPageUrl: String get() = activePage.get()

    fun start() {
        if (started.compareAndSet(false, true)) {
            scope.launch { initialize() }
        }
    }

    fun setBlockingEnabled(value: Boolean) {
        enabled.set(value)
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREFERENCE_ENABLED, value)
            .apply()
        _state.update { it.copy(enabled = value) }
    }

    fun refreshFilters() {
        scope.launch { refreshFilters(force = true) }
    }

    fun setActivePage(url: String) {
        activePage.set(url)
    }

    fun checkNetworkRequest(url: String, source: String, type: String): BlockDecision? {
        if (source.isBlank()) {
            _state.update { it.copy(unknownSourceCount = it.unknownSourceCount + 1) }
        }
        return synchronized(engineLock) {
            val activeEngine = engine
            if (activeEngine == null) {
                _state.update { it.copy(failOpenCount = it.failOpenCount + 1) }
                return@synchronized null
            }
            try {
                activeEngine.checkNetworkRequest(url, source, type)
            } catch (exception: Exception) {
                Log.e(TAG, "Filter request check failed; allowing the request", exception)
                _state.update { it.copy(failOpenCount = it.failOpenCount + 1) }
                null
            }
        }
    }

    fun cosmeticResources(url: String) = synchronized(engineLock) {
        try {
            engine?.cosmeticResources(url)
        } catch (exception: Exception) {
            Log.e(TAG, "Cosmetic rules could not be loaded for the page", exception)
            null
        }
    }

    fun recordBlockedRequest() {
        _state.update { it.copy(blockedRequestCount = it.blockedRequestCount + 1) }
    }

    fun installServiceWorkerClient(pipeline: RequestPipeline): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) {
            return false
        }
        return try {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(
                object : ServiceWorkerClientCompat() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                        val headers = request.requestHeaders
                        val source = chooseSource(
                            referer = headers.entries.firstOrNull {
                                it.key.equals("referer", ignoreCase = true)
                            }?.value.orEmpty(),
                            tabUrl = currentPageUrl,
                            origin = headers.entries.firstOrNull {
                                it.key.equals("origin", ignoreCase = true)
                            }?.value.orEmpty()
                        )
                        return pipeline.intercept(
                            url = request.url.toString(),
                            source = source,
                            type = classifyRequest(
                                request.url.toString(),
                                headers,
                                isMainFrame = false
                            ),
                            isMainFrame = false
                        )
                    }
                }
            )
            serviceWorkerClientInstalled = true
            true
        } catch (exception: UnsupportedOperationException) {
            Log.w(TAG, "This WebView provider does not support service-worker filtering", exception)
            false
        }
    }

    fun removeServiceWorkerClient() {
        if (!serviceWorkerClientInstalled) return
        try {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(null)
        } catch (exception: UnsupportedOperationException) {
            Log.w(TAG, "Could not remove the service-worker filtering client", exception)
        } finally {
            serviceWorkerClientInstalled = false
        }
    }

    private suspend fun initialize() {
        try {
            val resources = loadBundledResources()
            val emptyEngine = AdblockEngine.create()
            if (!emptyEngine.loadFilterList("! BraveO filter engine initialized\n") ||
                !emptyEngine.loadResources(resources)
            ) {
                emptyEngine.close()
                throw IllegalStateException("The native filter engine rejected its baseline resources")
            }
            publishEngine(emptyEngine)
            _state.update {
                it.copy(ready = true, statusMessage = "Updating content filter lists")
            }
            refreshFilters(force = false)
        } catch (error: LinkageError) {
            Log.e(TAG, "Native ad-blocking engine is unavailable", error)
            _state.update {
                it.copy(
                    ready = false,
                    updating = false,
                    statusMessage = "Content filtering is unavailable on this device"
                )
            }
        } catch (exception: Exception) {
            Log.e(TAG, "Content filter initialization failed", exception)
            _state.update {
                it.copy(
                    ready = engine != null,
                    updating = false,
                    statusMessage = "Content filter initialization failed"
                )
            }
        }
    }

    private suspend fun refreshFilters(force: Boolean) {
        if (!updateInProgress.compareAndSet(false, true)) return
        try {
            updateFilters(force)
        } finally {
            updateInProgress.set(false)
        }
    }

    private suspend fun updateFilters(force: Boolean) {
        val cached = readCachedFilters()
        if (cached != null) {
            if (_state.value.loadedListCount == 0) {
                try {
                    publishEngine(buildEngine(cached.rules))
                    _state.update {
                        it.copy(
                            ready = true,
                            loadedListCount = cached.listCount,
                            statusMessage = "Using saved filter lists"
                        )
                    }
                } catch (exception: Exception) {
                    Log.e(TAG, "Saved filter lists could not be loaded", exception)
                }
            }
            if (!force && System.currentTimeMillis() - cached.updatedAt < UPDATE_INTERVAL_MS) {
                _state.update {
                    it.copy(
                        updating = false,
                        statusMessage = "Filter lists are up to date"
                    )
                }
                return
            }
        }

        _state.update {
            it.copy(updating = true, statusMessage = "Updating content filter lists")
        }

        val fetched = try {
            kotlinx.coroutines.coroutineScope {
                FILTER_LISTS.map { filter ->
                    async { downloadFilterList(filter) }
                }.awaitAll().filterNotNull()
            }
        } catch (exception: Exception) {
            Log.e(TAG, "Filter-list update failed", exception)
            emptyList()
        }

        if (fetched.size < MINIMUM_LISTS_FOR_UPDATE) {
            val haveUsableEngine = synchronized(engineLock) { engine != null }
            _state.update {
                it.copy(
                    ready = haveUsableEngine,
                    updating = false,
                    statusMessage = if (cached != null) {
                        "Using saved filters; update failed"
                    } else {
                        "Filter lists unavailable; browsing continues without filtering"
                    }
                )
            }
            return
        }

        val combinedRules = fetched.joinToString("\n\n") { list ->
            "! BraveO source: ${list.name}\n${list.contents}"
        }
        try {
            val replacement = buildEngine(combinedRules)
            saveCachedFilters(
                CachedFilterBundle(
                    rules = combinedRules,
                    listCount = fetched.size,
                    updatedAt = System.currentTimeMillis()
                )
            )
            if (!publishEngine(replacement)) return
            _state.update {
                it.copy(
                    ready = true,
                    updating = false,
                    loadedListCount = fetched.size,
                    statusMessage = "Protection active with ${fetched.size} filter lists"
                )
            }
        } catch (exception: Exception) {
            Log.e(TAG, "New filter lists could not be activated", exception)
            _state.update {
                it.copy(
                    ready = engine != null,
                    updating = false,
                    statusMessage = "Using previous filters; update could not be activated"
                )
            }
        } catch (error: LinkageError) {
            Log.e(TAG, "Native filter-list update failed", error)
            _state.update {
                it.copy(
                    ready = synchronized(engineLock) { engine != null },
                    updating = false,
                    statusMessage = "Using previous filters; update failed"
                )
            }
        }
    }

    private fun buildEngine(rules: String): AdblockEngine {
        val newEngine = AdblockEngine.create()
        try {
            check(newEngine.loadFilterList(rules)) { "Filter list load failed" }
            check(newEngine.loadResources(loadBundledResources())) {
                "Scriptlet resources load failed"
            }
            return newEngine
        } catch (exception: Exception) {
            newEngine.close()
            throw exception
        } catch (error: LinkageError) {
            newEngine.close()
            throw error
        }
    }

    private fun publishEngine(replacement: AdblockEngine): Boolean {
        var wasPublished = false
        val previous = synchronized(engineLock) {
            if (closed.get()) {
                replacement.close()
                return@synchronized null
            }
            val old = engine
            engine = replacement
            generationCounter.incrementAndGet()
            wasPublished = true
            old
        }
        previous?.close()
        return wasPublished
    }

    private fun loadBundledResources(): String =
        appContext.assets.open(RESOURCES_ASSET).bufferedReader().use { it.readText() }

    private suspend fun downloadFilterList(filter: FilterList): DownloadedFilterList? =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(filter.url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "text/plain")
                }
                if (connection.responseCode !in 200..299) {
                    throw IOException("${filter.name} returned HTTP ${connection.responseCode}")
                }
                val bytes = BufferedInputStream(connection.inputStream).use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_BYTES_PER_LIST) {
                            throw IOException("${filter.name} exceeded the size limit")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.toByteArray()
                }
                val content = String(bytes, StandardCharsets.UTF_8)
                    .removePrefix("\uFEFF")
                    .takeIf(::isValidFilterList)
                    ?: throw IOException("${filter.name} did not look like a filter list")
                DownloadedFilterList(filter.name, content)
            } catch (exception: Exception) {
                Log.w(TAG, "Could not download ${filter.name}; keeping the current list set", exception)
                null
            } finally {
                connection?.disconnect()
            }
        }

    private fun isValidFilterList(content: String): Boolean {
        if (content.length < MIN_FILTER_LIST_CHARS) return false
        val prefix = content.take(256).trimStart().lowercase()
        if (prefix.startsWith("<!doctype html") || prefix.startsWith("<html")) return false
        val ruleCount = content.lineSequence().count { line ->
            val trimmed = line.trim()
            trimmed.startsWith("||") ||
                trimmed.startsWith("@@") ||
                trimmed.startsWith("/") ||
                trimmed.contains("##") ||
                trimmed.contains("#@#")
        }
        return ruleCount >= MIN_FILTER_RULE_COUNT
    }

    private fun readCachedFilters(): CachedFilterBundle? {
        if (!cacheFile.isFile || cacheFile.length() !in 1..MAX_COMBINED_BYTES) return null
        val contents = try {
            cacheFile.readText(StandardCharsets.UTF_8)
        } catch (exception: IOException) {
            Log.w(TAG, "Could not read the saved filter lists", exception)
            return null
        }
        val header = contents.substringBefore('\n')
        val metadata = CACHE_HEADER.matchEntire(header) ?: return null
        val updatedAt = metadata.groupValues[1].toLongOrNull() ?: return null
        val listCount = metadata.groupValues[2].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val rules = contents.substringAfter('\n', "").takeIf(::isValidFilterList) ?: return null
        return CachedFilterBundle(rules, listCount, updatedAt)
    }

    private fun saveCachedFilters(bundle: CachedFilterBundle) {
        if (bundle.rules.toByteArray(StandardCharsets.UTF_8).size > MAX_COMBINED_BYTES) {
            throw IOException("Combined filter lists exceeded the cache size limit")
        }
        val rulesTemp = File(appContext.filesDir, "$CACHE_FILE_NAME.tmp")
        try {
            FileOutputStream(rulesTemp).use { output ->
                val serialized = "$CACHE_HEADER_PREFIX${bundle.updatedAt} lists=${bundle.listCount}\n${bundle.rules}"
                output.write(serialized.toByteArray(StandardCharsets.UTF_8))
                output.fd.sync()
            }
            try {
                Files.move(
                    rulesTemp.toPath(),
                    cacheFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    rulesTemp.toPath(),
                    cacheFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            rulesTemp.delete()
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        removeServiceWorkerClient()
        scope.cancel()
        synchronized(engineLock) {
            engine?.close()
            engine = null
        }
    }

    private data class FilterList(val name: String, val url: String)

    private companion object {
        const val TAG = "BraveOFilters"
        const val PREFERENCES_NAME = "content_filter_preferences"
        const val PREFERENCE_ENABLED = "enabled"
        const val RESOURCES_ASSET = "adblock/resources.json"
        const val CACHE_FILE_NAME = "content-filters.txt"
        const val CACHE_HEADER_PREFIX = "! BraveO cache updated="
        val CACHE_HEADER = Regex("""! BraveO cache updated=(\d+) lists=(\d+)""")
        const val CONNECT_TIMEOUT_MS = 12_000
        const val READ_TIMEOUT_MS = 18_000
        const val MAX_BYTES_PER_LIST = 8 * 1024 * 1024
        const val MAX_COMBINED_BYTES = 24 * 1024 * 1024
        const val MIN_FILTER_LIST_CHARS = 100
        const val MIN_FILTER_RULE_COUNT = 5
        const val MINIMUM_LISTS_FOR_UPDATE = 2
        const val UPDATE_INTERVAL_MS = 24 * 60 * 60 * 1000L
        const val USER_AGENT = "BraveO/1.0 (Android; filter-list update)"
        val FILTER_LISTS = listOf(
            FilterList(
                "EasyList",
                "https://easylist.to/easylist/easylist.txt"
            ),
            FilterList(
                "EasyPrivacy",
                "https://easylist.to/easylist/easyprivacy.txt"
            ),
            FilterList(
                "uBlock filters",
                "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt"
            ),
            FilterList(
                "uBlock quick fixes",
                "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/quick-fixes.txt"
            )
        )
    }
}
