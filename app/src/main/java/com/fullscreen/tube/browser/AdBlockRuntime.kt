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
import org.json.JSONArray
import org.json.JSONException
import org.mlm.adblock.AdblockEngine
import org.mlm.adblock.BlockDecision
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.charset.StandardCharsets
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

internal enum class ShieldBlockingLevel(val label: String) {
    AGGRESSIVE("Aggressive"),
    STANDARD("Standard"),
    DISABLED("Disabled")
}

@androidx.compose.runtime.Immutable
internal data class AdBlockStats(
    val blockedRequestsCount: Long = 0L,
    val heuristicCatchesCount: Long = 0L,
    val estimatedBytesSaved: Long = 0L,
    val lastUpdatedTimestamp: Long = 0L
)

internal class AdBlockStatsTracker(
    private val estimatedBytesPerBlock: Long = 28_672L,
    private val estimatedBytesPerHeuristic: Long = 65_536L
) {
    private val _stats = MutableStateFlow(AdBlockStats())
    val stats: StateFlow<AdBlockStats> = _stats.asStateFlow()

    fun recordBlockedRequest() {
        _stats.update {
            it.copy(
                blockedRequestsCount = it.blockedRequestsCount + 1L,
                estimatedBytesSaved = it.estimatedBytesSaved + estimatedBytesPerBlock
            )
        }
    }

    fun recordHeuristicCatch() {
        _stats.update {
            it.copy(
                heuristicCatchesCount = it.heuristicCatchesCount + 1L,
                estimatedBytesSaved = it.estimatedBytesSaved + estimatedBytesPerHeuristic
            )
        }
    }

    fun recordFilterUpdated(timestampMs: Long) {
        _stats.update { it.copy(lastUpdatedTimestamp = timestampMs) }
    }
}

@androidx.compose.runtime.Immutable
internal data class AdBlockUiState(
    val enabled: Boolean = true,
    val blockingLevel: ShieldBlockingLevel = ShieldBlockingLevel.AGGRESSIVE,
    val blockRedirectsAndPopups: Boolean = true,
    val stripTrackingParams: Boolean = true,
    val backgroundPlayEnabled: Boolean = true,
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

internal val YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS = """
    music.youtube.com#@#ytmusic-app
    music.youtube.com#@#ytmusic-app-layout
    music.youtube.com#@#ytmusic-nav-bar
    music.youtube.com#@##browse-page
    music.youtube.com#@#ytmusic-browse-response
    music.youtube.com#@#ytmusic-section-list-renderer
    music.youtube.com#@#ytmusic-player
    music.youtube.com#@##player
    music.youtube.com#@#ytmusic-popup-container
    music.youtube.com#@#tp-yt-iron-dropdown
    music.youtube.com#@#tp-yt-iron-overlay-backdrop
    youtube.com#@#ytm-app
    youtube.com#@#ytm-watch
    youtube.com#@#ytm-page-manager
    youtube.com#@#ytm-watch-flexy
    youtube.com#@##player-container-id
    youtube.com#@#ytd-app
    youtube.com#@#ytd-page-manager
    youtube.com#@#ytd-watch-flexy
""".trimIndent()

internal fun ensureResourceAliases(rawJson: String): String {
    return try {
        val array = JSONArray(rawJson)
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.optString("name") == "noop-1s.mp4") {
                val aliases = item.optJSONArray("aliases") ?: JSONArray().also {
                    item.put("aliases", it)
                }
                var hasNoopMp4 = false
                for (j in 0 until aliases.length()) {
                    if (aliases.optString(j) == "noopmp4") {
                        hasNoopMp4 = true
                        break
                    }
                }
                if (!hasNoopMp4) {
                    aliases.put("noopmp4")
                }
                break
            }
        }
        array.toString()
    } catch (_: JSONException) {
        rawJson
    }
}

internal object AdSlipQuarantinePolicy {
    private val PROTECTED_ROOTS = setOf(
        "googlevideo.com",
        "youtube.com",
        "youtu.be",
        "ytimg.com",
        "googleapis.com",
        "google.com",
        "gstatic.com"
    )

    fun isQuarantineSafeHost(host: String): Boolean {
        val normalized = host.lowercase().trimEnd('.')
        if (normalized.isBlank() || !normalized.contains('.')) return false
        return PROTECTED_ROOTS.none { root ->
            normalized == root || normalized.endsWith(".$root")
        }
    }

    fun buildQuarantineRule(suspectUrl: String, currentPageUrl: String): String? {
        val host = try {
            URI(suspectUrl).host?.lowercase()?.trimEnd('.')
        } catch (_: Exception) {
            null
        } ?: return null
        if (!isQuarantineSafeHost(host)) return null
        if (currentPageUrl.isNotBlank() && !isCrossSiteNavigation(suspectUrl, currentPageUrl)) {
            return null
        }
        return "||$host^"
    }
}

internal class AdSlipRateLimiter(
    private val cooldownMs: Long = 15 * 60 * 1000L,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lastHealAt = AtomicLong(0L)

    fun tryAcquire(): Boolean {
        val now = nowMs()
        val prev = lastHealAt.get()
        if (prev != 0L && now - prev < cooldownMs) return false
        return lastHealAt.compareAndSet(prev, now)
    }
}

internal class AdBlockRuntime(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val updateInProgress = AtomicBoolean(false)
    private val prefs = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val enabled = AtomicBoolean(prefs.getBoolean(PREFERENCE_ENABLED, true))
    private val redirectAndPopupBlocking = AtomicBoolean(
        prefs.getBoolean(PREFERENCE_BLOCK_REDIRECTS_POPUPS, true)
    )
    private val trackingParamStripping = AtomicBoolean(
        prefs.getBoolean(PREFERENCE_STRIP_TRACKING, true)
    )
    private val backgroundPlay = AtomicBoolean(
        prefs.getBoolean(PREFERENCE_BACKGROUND_PLAY, true)
    )
    private val mediaPlaying = MutableStateFlow(false)
    private val activePage = AtomicReference("")
    private val generationCounter = AtomicLong(0)
    private val blockedRequestCounter = AtomicLong(0)
    private val failOpenCounter = AtomicLong(0)
    private val unknownSourceCounter = AtomicLong(0)
    private val engineRwLock = ReentrantReadWriteLock()
    @Volatile
    private var engine: AdblockEngine? = null
    private val engineSnapshot = AtomicReference<AdblockEngine?>(null)
    private var serviceWorkerClientInstalled = false
    private val cacheFile = File(appContext.filesDir, "content-filters.txt")
    private val quarantineFile = File(appContext.filesDir, QUARANTINE_FILE_NAME)
    private val adSlipRateLimiter = AdSlipRateLimiter(AD_SLIP_HEAL_COOLDOWN_MS)
    private val statsTracker = AdBlockStatsTracker()
    private val _state = MutableStateFlow(
        AdBlockUiState(
            enabled = enabled.get(),
            blockingLevel = loadInitialBlockingLevel(),
            blockRedirectsAndPopups = redirectAndPopupBlocking.get(),
            stripTrackingParams = trackingParamStripping.get(),
            backgroundPlayEnabled = backgroundPlay.get()
        )
    )

    val state: StateFlow<AdBlockUiState> = _state.asStateFlow()
    val stats: StateFlow<AdBlockStats> = statsTracker.stats
    val isBlockingEnabled: Boolean get() = enabled.get()
    val isRedirectAndPopupBlockingEnabled: Boolean get() = isBlockingEnabled && redirectAndPopupBlocking.get()
    val isTrackingParamStrippingEnabled: Boolean get() = isBlockingEnabled && trackingParamStripping.get()
    val isBackgroundPlayEnabled: Boolean get() = backgroundPlay.get()
    @Volatile
    var isDarkModeEnabled: Boolean = true
        private set
    val isMediaPlaying: Boolean get() = mediaPlaying.value
    val mediaPlayingState: StateFlow<Boolean> = mediaPlaying.asStateFlow()
    val generation: Long get() = generationCounter.get()
    val currentPageUrl: String get() = activePage.get()

    private fun loadInitialBlockingLevel(): ShieldBlockingLevel {
        if (!enabled.get()) return ShieldBlockingLevel.DISABLED
        val saved = prefs.getString(PREFERENCE_BLOCKING_LEVEL, ShieldBlockingLevel.AGGRESSIVE.name)
        return ShieldBlockingLevel.entries.firstOrNull { it.name == saved }
            ?: ShieldBlockingLevel.AGGRESSIVE
    }

    fun start() {
        if (started.compareAndSet(false, true)) {
            scope.launch { initialize() }
        }
    }

    fun setBlockingEnabled(value: Boolean) {
        val level = if (value) {
            _state.value.blockingLevel.takeIf { it != ShieldBlockingLevel.DISABLED }
                ?: ShieldBlockingLevel.AGGRESSIVE
        } else {
            ShieldBlockingLevel.DISABLED
        }
        setBlockingLevel(level)
    }

    fun setBlockingLevel(level: ShieldBlockingLevel) {
        val isEnabled = level != ShieldBlockingLevel.DISABLED
        enabled.set(isEnabled)
        prefs.edit()
            .putBoolean(PREFERENCE_ENABLED, isEnabled)
            .putString(PREFERENCE_BLOCKING_LEVEL, level.name)
            .apply()
        _state.update { it.copy(enabled = isEnabled, blockingLevel = level) }
    }

    fun setRedirectAndPopupBlocking(value: Boolean) {
        redirectAndPopupBlocking.set(value)
        prefs.edit().putBoolean(PREFERENCE_BLOCK_REDIRECTS_POPUPS, value).apply()
        _state.update { it.copy(blockRedirectsAndPopups = value) }
    }

    fun setTrackingParamStripping(value: Boolean) {
        trackingParamStripping.set(value)
        prefs.edit().putBoolean(PREFERENCE_STRIP_TRACKING, value).apply()
        _state.update { it.copy(stripTrackingParams = value) }
    }

    fun setBackgroundPlayEnabled(value: Boolean) {
        backgroundPlay.set(value)
        prefs.edit().putBoolean(PREFERENCE_BACKGROUND_PLAY, value).apply()
        _state.update { it.copy(backgroundPlayEnabled = value) }
    }

    fun setDarkModeEnabled(value: Boolean) {
        isDarkModeEnabled = value
    }

    fun setMediaPlaying(playing: Boolean) {
        mediaPlaying.value = playing
    }

    fun refreshFilters() {
        scope.launch { refreshFilters(force = true) }
    }

    fun onAdSlipDetected(reason: String, suspectUrl: String? = null): Boolean {
        if (closed.get() || !isBlockingEnabled) return false
        Log.i(TAG, "Ad-slip heuristic triggered: $reason")
        statsTracker.recordHeuristicCatch()
        if (!suspectUrl.isNullOrBlank()) {
            AdSlipQuarantinePolicy.buildQuarantineRule(suspectUrl, currentPageUrl)?.let { rule ->
                recordQuarantineRule(rule)
            }
        }
        if (!adSlipRateLimiter.tryAcquire()) return false
        scope.launch { healYouTubeFilters() }
        return true
    }

    fun setActivePage(url: String) {
        activePage.set(url)
    }

    fun shouldBlockNavigation(targetUrl: String, sourceUrl: String): Boolean {
        if (!isBlockingEnabled || sourceUrl.isBlank()) return false
        if (!isCrossSiteNavigation(targetUrl, sourceUrl)) return false
        val decision = checkNetworkRequest(targetUrl, sourceUrl, "document") ?: return false
        return decision.matched && !decision.exception
    }

    fun checkNetworkRequest(url: String, source: String, type: String): BlockDecision? {
        if (source.isBlank()) {
            unknownSourceCounter.incrementAndGet()
        }
        val activeEngine = engineSnapshot.get() ?: engineRwLock.read { engine }
        if (activeEngine == null) {
            val count = failOpenCounter.incrementAndGet()
            _state.update { it.copy(failOpenCount = count) }
            return null
        }
        return try {
            activeEngine.checkNetworkRequest(url, source, type)
        } catch (exception: Exception) {
            Log.e(TAG, "Filter request check failed; allowing the request", exception)
            val count = failOpenCounter.incrementAndGet()
            _state.update { it.copy(failOpenCount = count) }
            null
        }
    }

    fun cosmeticResources(url: String) = try {
        (engineSnapshot.get() ?: engine)?.cosmeticResources(url)
    } catch (exception: Exception) {
        Log.e(TAG, "Cosmetic rules could not be loaded for the page", exception)
        null
    }

    fun recordBlockedRequest() {
        statsTracker.recordBlockedRequest()
        val count = blockedRequestCounter.incrementAndGet()
        _state.update {
            it.copy(
                blockedRequestCount = count,
                unknownSourceCount = unknownSourceCounter.get()
            )
        }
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
            val cached = readCachedFilters()
            val initialRules = cached?.rules ?: loadBundledBaselineFilters()
            val initialEngine = buildEngine(initialRules)
            publishEngine(initialEngine)
            _state.update {
                it.copy(
                    ready = true,
                    loadedListCount = cached?.listCount ?: 1,
                    statusMessage = if (cached != null) {
                        "Using saved filter lists"
                    } else {
                        "Baseline protection active; updating filter lists"
                    }
                )
            }
            if (cached != null) {
                statsTracker.recordFilterUpdated(cached.updatedAt)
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
            val haveUsableEngine = engineRwLock.read { engine != null }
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
            val updatedAt = System.currentTimeMillis()
            saveCachedFilters(
                CachedFilterBundle(
                    rules = combinedRules,
                    listCount = fetched.size,
                    updatedAt = updatedAt
                )
            )
            statsTracker.recordFilterUpdated(updatedAt)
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
                    ready = engineRwLock.read { engine != null },
                    updating = false,
                    statusMessage = "Using previous filters; update failed"
                )
            }
        }
    }

    private fun buildEngine(rules: String): AdblockEngine {
        val newEngine = AdblockEngine.create()
        try {
            val quarantineRules = readQuarantineRules()
            val mergedRules = buildString {
                append(rules)
                append("\n\n! BraveO core ad & YouTube fallback rules\n")
                append(BRAVEO_CORE_FALLBACK_RULES)
                append("\n\n! BraveO YouTube Music layout protection\n")
                append(YOUTUBE_MUSIC_COSMETIC_EXCEPTIONS)
                if (quarantineRules.isNotBlank()) {
                    append("\n\n! BraveO dynamic quarantine\n")
                    append(quarantineRules)
                }
            }
            check(newEngine.loadFilterList(mergedRules)) { "Filter list load failed" }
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
        val previous = engineRwLock.write {
            if (closed.get()) {
                replacement.close()
                return@write null
            }
            val old = engine
            engine = replacement
            engineSnapshot.set(replacement)
            generationCounter.incrementAndGet()
            wasPublished = true
            old
        }
        previous?.close()
        return wasPublished
    }

    private suspend fun healYouTubeFilters() {
        if (!updateInProgress.compareAndSet(false, true)) return
        try {
            val healTargets = FILTER_LISTS.filter {
                it.name == "uBlock quick fixes" || it.name == "uBlock filters"
            }
            val fetched = kotlinx.coroutines.coroutineScope {
                healTargets.map { filter -> async { downloadFilterList(filter) } }
                    .awaitAll()
                    .filterNotNull()
            }
            if (fetched.isEmpty()) return
            val cached = readCachedFilters()
            val baseRules = cached?.rules ?: loadBundledBaselineFilters()
            val healedRules = fetched.joinToString("\n\n") { list ->
                "! BraveO auto-heal source: ${list.name}\n${list.contents}"
            }
            val combined = "$baseRules\n\n$healedRules"
            val replacement = buildEngine(combined)
            publishEngine(replacement)
            _state.update {
                it.copy(
                    ready = true,
                    statusMessage = "Auto-healed filters after ad-slip detection"
                )
            }
        } catch (exception: Exception) {
            Log.w(TAG, "Auto-heal filter refresh failed", exception)
        } finally {
            updateInProgress.set(false)
        }
    }

    private fun readQuarantineRules(): String {
        if (!quarantineFile.isFile) return ""
        return try {
            quarantineFile.readText(StandardCharsets.UTF_8)
        } catch (_: IOException) {
            ""
        }
    }

    private fun recordQuarantineRule(rule: String) {
        try {
            val existing = if (quarantineFile.isFile) {
                quarantineFile.readLines(StandardCharsets.UTF_8)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.startsWith("!") }
                    .toMutableList()
            } else {
                mutableListOf()
            }
            if (rule in existing) return
            existing.add(rule)
            val trimmed = existing.takeLast(MAX_QUARANTINE_RULES)
            quarantineFile.writeText(trimmed.joinToString("\n"), StandardCharsets.UTF_8)
        } catch (exception: IOException) {
            Log.w(TAG, "Could not persist dynamic quarantine rule", exception)
        }
    }

    private fun loadBundledResources(): String =
        ensureResourceAliases(
            appContext.assets.open(RESOURCES_ASSET).bufferedReader().use { it.readText() }
        )

    private fun loadBundledBaselineFilters(): String = try {
        appContext.assets.open(BASELINE_FILTERS_ASSET).bufferedReader().use { it.readText() }
    } catch (exception: IOException) {
        Log.w(TAG, "Bundled baseline filters missing; starting with empty rules", exception)
        "! BraveO filter engine initialized\n"
    }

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
        val old = engineRwLock.write {
            val current = engine
            engine = null
            engineSnapshot.set(null)
            current
        }
        old?.close()
    }

    private data class FilterList(val name: String, val url: String)

    private companion object {
        const val TAG = "BraveOFilters"
        const val PREFERENCES_NAME = "content_filter_preferences"
        const val PREFERENCE_ENABLED = "enabled"
        const val PREFERENCE_BLOCKING_LEVEL = "blocking_level"
        const val PREFERENCE_BLOCK_REDIRECTS_POPUPS = "block_redirects_popups"
        const val PREFERENCE_STRIP_TRACKING = "strip_tracking"
        const val PREFERENCE_BACKGROUND_PLAY = "background_play"
        const val RESOURCES_ASSET = "adblock/resources.json"
        const val BASELINE_FILTERS_ASSET = "adblock/baseline-filters.txt"
        const val QUARANTINE_FILE_NAME = "dynamic-quarantine.txt"
        const val MAX_QUARANTINE_RULES = 200
        const val AD_SLIP_HEAL_COOLDOWN_MS = 15 * 60 * 1000L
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
        val BRAVEO_CORE_FALLBACK_RULES = """
            ||doubleclick.net^
            ||googlesyndication.com^
            ||googleadservices.com^
            ||adservice.google.com^
            ||pagead2.googlesyndication.com^
            ||tpc.googlesyndication.com^
            ||youtube.com/pagead/*
            ||youtube.com/api/stats/ads*
            ||youtube.com/ptracking*
            ||youtube.com/get_midroll_info*
            ||music.youtube.com/pagead/*
            ||music.youtube.com/api/stats/ads*
            ||music.youtube.com/ptracking*
            ||music.youtube.com/get_midroll_info*
            m.youtube.com##ytm-promoted-sparkles-web-renderer
            m.youtube.com##ytm-companion-ad-renderer
            youtube.com##ytd-ad-slot-renderer
        """.trimIndent()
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
            ),
            FilterList(
                "uBlock privacy",
                "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/privacy.txt"
            ),
            FilterList(
                "uBlock annoyances",
                "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/annoyances-others.txt"
            )
        )
    }
}
