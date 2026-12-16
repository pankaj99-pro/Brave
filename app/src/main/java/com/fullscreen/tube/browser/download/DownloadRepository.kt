package com.fullscreen.tube.browser.download

import android.content.Context
import android.net.Uri
import com.fullscreen.tube.browser.BookmarkStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal class SharedPreferencesDownloadStorage(context: Context) : BookmarkStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("braveo_downloads", Context.MODE_PRIVATE)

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

internal class DownloadRepository(
    private val storage: BookmarkStorage,
    private val ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    constructor(context: Context) : this(SharedPreferencesDownloadStorage(context))

    private val writeLock = Any()
    private val _downloads = MutableStateFlow(loadInitial())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    val activeDownloadCount: StateFlow<Int> = _downloads
        .map { list -> list.count { it.status.isActive } }
        .stateIn(ioScope, SharingStarted.Eagerly, _downloads.value.count { it.status.isActive })

    private fun loadInitial(): List<DownloadItem> {
        val raw = storage.getString(KEY_DOWNLOADS_JSON) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val fileName = obj.optString("fileName").trim()
                    val sourceUrl = obj.optString("sourceUrl").trim()
                    if (id.isEmpty() || fileName.isEmpty() || sourceUrl.isEmpty()) continue
                    val category = DownloadCategory.entries.firstOrNull {
                        it.name == obj.optString("category")
                    } ?: DownloadCategory.FILE
                    val status = DownloadStatus.entries.firstOrNull {
                        it.name == obj.optString("status")
                    } ?: DownloadStatus.FAILED
                    val total = if (obj.has("totalBytes") && !obj.isNull("totalBytes")) {
                        obj.optLong("totalBytes").takeIf { it > 0L }
                    } else {
                        null
                    }
                    add(
                        DownloadItem(
                            id = id,
                            fileName = sanitizeDownloadFileName(fileName),
                            sourceUrl = sourceUrl,
                            mimeType = obj.optString("mimeType").ifBlank { "application/octet-stream" },
                            category = category,
                            qualityLabel = obj.optString("qualityLabel").takeIf { it.isNotBlank() },
                            downloadedBytes = obj.optLong("downloadedBytes", 0L).coerceAtLeast(0L),
                            totalBytes = total,
                            status = status,
                            localUri = obj.optString("localUri").takeIf { it.isNotBlank() },
                            errorMessage = obj.optString("errorMessage").takeIf { it.isNotBlank() },
                            eTag = obj.optString("eTag").takeIf { it.isNotBlank() },
                            lastModified = obj.optString("lastModified").takeIf { it.isNotBlank() },
                            createdAt = obj.optLong("createdAt", 0L)
                        )
                    )
                }
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    fun upsert(item: DownloadItem) {
        val sanitized = item.copy(fileName = sanitizeDownloadFileName(item.fileName))
        val updated = updateList { list ->
            val filtered = list.filterNot { it.id == sanitized.id }
            listOf(sanitized) + filtered
        }
        persistAsync(updated)
    }

    fun updateProgress(id: String, downloadedBytes: Long, totalBytes: Long?) {
        val updated = updateItem(id) { item ->
            if (!item.status.isActive) return@updateItem item
            item.copy(
                downloadedBytes = downloadedBytes.coerceAtLeast(0L),
                totalBytes = totalBytes?.takeIf { it > 0L } ?: item.totalBytes,
                status = if (item.status == DownloadStatus.QUEUED) DownloadStatus.DOWNLOADING else item.status
            )
        }
        persistAsync(updated)
    }

    fun markDownloading(id: String) {
        val updated = updateItem(id) { item ->
            item.copy(
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null
            )
        }
        persistAsync(updated)
    }

    fun markMuxing(id: String) {
        val updated = updateItem(id) { item ->
            item.copy(
                status = DownloadStatus.MUXING,
                errorMessage = null
            )
        }
        persistAsync(updated)
    }

    fun markSaving(id: String) {
        val updated = updateItem(id) { item ->
            item.copy(
                status = DownloadStatus.SAVING,
                errorMessage = null
            )
        }
        persistAsync(updated)
    }

    fun markCompleted(id: String, localUri: String) {
        val updated = updateItem(id) { item ->
            item.copy(
                status = DownloadStatus.COMPLETED,
                localUri = localUri,
                downloadedBytes = item.totalBytes ?: item.downloadedBytes,
                errorMessage = null
            )
        }
        persistAsync(updated)
    }

    fun markFailed(id: String, reason: String) {
        val updated = updateItem(id) { item ->
            item.copy(
                status = DownloadStatus.FAILED,
                errorMessage = reason.ifBlank { "Download failed" }
            )
        }
        persistAsync(updated)
    }

    fun findActiveDuplicate(sourceUrl: String, qualityLabel: String? = null): DownloadItem? =
        _downloads.value.firstOrNull { item ->
            (item.status.isActive || item.status == DownloadStatus.PAUSED) &&
                item.sourceUrl == sourceUrl &&
                item.qualityLabel == qualityLabel
        }

    fun markPaused(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long? = null,
        eTag: String? = null,
        lastModified: String? = null
    ) {
        val updated = updateItem(id) { item ->
            item.copy(
                status = DownloadStatus.PAUSED,
                downloadedBytes = downloadedBytes.coerceAtLeast(0L),
                totalBytes = totalBytes?.takeIf { it > 0L } ?: item.totalBytes,
                eTag = eTag ?: item.eTag,
                lastModified = lastModified ?: item.lastModified,
                errorMessage = null
            )
        }
        persistAsync(updated)
    }

    fun resume(id: String): DownloadItem? {
        var resumed: DownloadItem? = null
        val updated = updateItem(id) { item ->
            if (item.status != DownloadStatus.PAUSED) return@updateItem item
            val next = item.copy(status = DownloadStatus.QUEUED, errorMessage = null)
            resumed = next
            next
        }
        persistAsync(updated)
        return resumed
    }

    fun cancel(id: String) {
        val updated = updateItem(id) { item ->
            item.copy(
                status = DownloadStatus.CANCELED,
                errorMessage = null
            )
        }
        persistAsync(updated)
    }

    fun retry(id: String, preserveProgress: Boolean = false): DownloadItem? {
        var retried: DownloadItem? = null
        val updated = updateItem(id) { item ->
            val next = item.copy(
                status = DownloadStatus.QUEUED,
                downloadedBytes = if (preserveProgress) item.downloadedBytes else 0L,
                errorMessage = null,
                localUri = null
            )
            retried = next
            next
        }
        persistAsync(updated)
        return retried
    }

    fun delete(id: String, deleteLocalFile: Boolean = false, context: Context? = null) {
        val target = _downloads.value.firstOrNull { it.id == id }
        val updated = updateList { list -> list.filterNot { it.id == id } }
        persistAsync(updated)
        if (deleteLocalFile && context != null && target?.localUri != null) {
            ioScope.launch {
                runCatching {
                    context.contentResolver.delete(Uri.parse(target.localUri), null, null)
                }
            }
        }
    }

    private fun updateItem(id: String, transform: (DownloadItem) -> DownloadItem): List<DownloadItem> =
        updateList { list -> list.map { if (it.id == id) transform(it) else it } }

    private fun updateList(transform: (List<DownloadItem>) -> List<DownloadItem>): List<DownloadItem> {
        var snapshot: List<DownloadItem> = emptyList()
        _downloads.update { current ->
            val next = transform(current).take(MAX_DOWNLOAD_ITEMS)
            snapshot = next
            next
        }
        return snapshot
    }

    private fun persistAsync(items: List<DownloadItem>) {
        ioScope.launch {
            persistSync(items)
        }
    }

    internal fun persistSync(items: List<DownloadItem> = _downloads.value) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("fileName", item.fileName)
                    put("sourceUrl", item.sourceUrl)
                    put("mimeType", item.mimeType)
                    put("category", item.category.name)
                    item.qualityLabel?.let { put("qualityLabel", it) }
                    put("downloadedBytes", item.downloadedBytes)
                    item.totalBytes?.let { put("totalBytes", it) }
                    put("status", item.status.name)
                    item.localUri?.let { put("localUri", it) }
                    item.errorMessage?.let { put("errorMessage", it) }
                    item.eTag?.let { put("eTag", it) }
                    item.lastModified?.let { put("lastModified", it) }
                    put("createdAt", item.createdAt)
                }
            )
        }
        synchronized(writeLock) {
            storage.putString(KEY_DOWNLOADS_JSON, array.toString())
        }
    }

    companion object {
        private const val KEY_DOWNLOADS_JSON = "downloads_json"
        private const val MAX_DOWNLOAD_ITEMS = 200
    }
}
