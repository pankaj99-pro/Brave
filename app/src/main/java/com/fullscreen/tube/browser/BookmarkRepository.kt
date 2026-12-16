package com.fullscreen.tube.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

internal data class BookmarkItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val createdAt: Long = System.currentTimeMillis(),
    val isPinnedTopSite: Boolean = false
)

internal interface BookmarkStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
}

internal class SharedPreferencesBookmarkStorage(context: Context) : BookmarkStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("braveo_bookmarks", Context.MODE_PRIVATE)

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

internal class BookmarkRepository(
    private val storage: BookmarkStorage,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(SharedPreferencesBookmarkStorage(context))

    private val _bookmarks = MutableStateFlow<List<BookmarkItem>>(loadInitial())
    val bookmarks: StateFlow<List<BookmarkItem>> = _bookmarks.asStateFlow()

    val pinnedTopSites: List<BookmarkItem>
        get() = _bookmarks.value.filter { it.isPinnedTopSite }

    private fun loadInitial(): List<BookmarkItem> {
        val raw = storage.getString(KEY_BOOKMARKS_JSON)
        if (raw != null) {
            return parseBookmarks(raw)
        }
        if (!storage.getBoolean(KEY_SEEDED_DEFAULTS, false)) {
            val defaults = defaultTopSites(nowMs())
            storage.putBoolean(KEY_SEEDED_DEFAULTS, true)
            persist(defaults)
            return defaults
        }
        return emptyList()
    }

    fun isBookmarked(url: String): Boolean {
        val normalized = normalizeUrlKey(url)
        if (normalized.isBlank()) return false
        return _bookmarks.value.any { normalizeUrlKey(it.url) == normalized }
    }

    fun toggleBookmark(url: String, title: String): Boolean {
        val normalized = normalizeUrlKey(url)
        if (normalized.isBlank()) return false
        val existing = _bookmarks.value.firstOrNull { normalizeUrlKey(it.url) == normalized }
        return if (existing != null) {
            removeBookmark(existing.id)
            false
        } else {
            addOrUpdateBookmark(
                title = title.ifBlank { extractRegistrableDomain(url) ?: url },
                url = url,
                isPinnedTopSite = false
            )
            true
        }
    }

    fun addOrUpdateBookmark(
        title: String,
        url: String,
        isPinnedTopSite: Boolean = false,
        id: String? = null
    ): BookmarkItem {
        val cleanUrl = url.trim()
        val cleanTitle = title.trim().ifEmpty { extractRegistrableDomain(cleanUrl) ?: cleanUrl }
        val normalized = normalizeUrlKey(cleanUrl)

        val current = _bookmarks.value.toMutableList()
        val existingIdx = current.indexOfFirst {
            (id != null && it.id == id) || normalizeUrlKey(it.url) == normalized
        }
        val saved = if (existingIdx >= 0) {
            val prev = current[existingIdx]
            prev.copy(
                title = cleanTitle,
                url = cleanUrl,
                isPinnedTopSite = isPinnedTopSite || prev.isPinnedTopSite
            ).also { current[existingIdx] = it }
        } else {
            BookmarkItem(
                id = id ?: UUID.randomUUID().toString(),
                title = cleanTitle,
                url = cleanUrl,
                createdAt = nowMs(),
                isPinnedTopSite = isPinnedTopSite
            ).also { current.add(0, it) }
        }
        _bookmarks.value = current
        persist(current)
        return saved
    }

    fun togglePinTopSite(id: String) {
        val updated = _bookmarks.value.map { item ->
            if (item.id == id) item.copy(isPinnedTopSite = !item.isPinnedTopSite) else item
        }
        _bookmarks.value = updated
        persist(updated)
    }

    fun removeBookmark(id: String) {
        val updated = _bookmarks.value.filterNot { it.id == id }
        _bookmarks.value = updated
        persist(updated)
    }

    private fun persist(items: List<BookmarkItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("url", item.url)
                    put("createdAt", item.createdAt)
                    put("isPinnedTopSite", item.isPinnedTopSite)
                }
            )
        }
        storage.putString(KEY_BOOKMARKS_JSON, array.toString())
    }

    private fun parseBookmarks(raw: String): List<BookmarkItem> {
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url").trim()
                    if (url.isEmpty()) continue
                    add(
                        BookmarkItem(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = obj.optString("title").ifBlank { url },
                            url = url,
                            createdAt = obj.optLong("createdAt", 0L),
                            isPinnedTopSite = obj.optBoolean("isPinnedTopSite", false)
                        )
                    )
                }
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    private fun normalizeUrlKey(url: String): String =
        url.trim().trimEnd('/').lowercase()

    companion object {
        private const val KEY_BOOKMARKS_JSON = "bookmarks_json"
        private const val KEY_SEEDED_DEFAULTS = "has_seeded_defaults"

        fun defaultTopSites(timestamp: Long = System.currentTimeMillis()): List<BookmarkItem> = listOf(
            BookmarkItem("seed-yt", "YouTube", "https://m.youtube.com/", timestamp, isPinnedTopSite = true),
            BookmarkItem("seed-ytm", "YouTube Music", "https://music.youtube.com/", timestamp, isPinnedTopSite = true),
            BookmarkItem("seed-google", "Google", "https://www.google.com/", timestamp, isPinnedTopSite = true),
            BookmarkItem("seed-wiki", "Wikipedia", "https://en.m.wikipedia.org/", timestamp, isPinnedTopSite = true),
            BookmarkItem("seed-gh", "GitHub", "https://github.com/", timestamp, isPinnedTopSite = true)
        )
    }
}
