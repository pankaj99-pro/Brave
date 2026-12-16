package com.fullscreen.tube.browser

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class HistoryEntry(
    val url: String,
    val title: String,
    val visitedAt: Long
)

internal class HistoryRepository(
    private val storage: BookmarkStorage,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(SharedPreferencesHistoryStorage(context))

    private val _history = MutableStateFlow(loadInitial())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private fun loadInitial(): List<HistoryEntry> {
        val raw = storage.getString(KEY_HISTORY_JSON) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url").trim()
                    if (url.isEmpty()) continue
                    add(
                        HistoryEntry(
                            url = url,
                            title = obj.optString("title").ifBlank { url },
                            visitedAt = obj.optLong("visitedAt", 0L)
                        )
                    )
                }
            }
        } catch (_: JSONException) {
            emptyList()
        }
    }

    fun recordVisit(url: String, title: String?) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank() || cleanUrl == "about:blank") return
        if (!cleanUrl.startsWith("http://", ignoreCase = true) &&
            !cleanUrl.startsWith("https://", ignoreCase = true)
        ) {
            return
        }
        val cleanTitle = title?.trim()?.takeIf { it.isNotEmpty() }
            ?: extractRegistrableDomain(cleanUrl)
            ?: cleanUrl
        val current = _history.value.filterNot { it.url == cleanUrl }.toMutableList()
        current.add(0, HistoryEntry(url = cleanUrl, title = cleanTitle, visitedAt = nowMs()))
        val trimmed = current.take(MAX_HISTORY_ENTRIES)
        _history.value = trimmed
        persist(trimmed)
    }

    fun search(query: String): List<HistoryEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return _history.value
        return _history.value.filter {
            it.title.lowercase().contains(q) || it.url.lowercase().contains(q)
        }
    }

    fun clearHistory() {
        _history.value = emptyList()
        storage.putString(KEY_HISTORY_JSON, "[]")
    }

    private fun persist(entries: List<HistoryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("url", entry.url)
                    put("title", entry.title)
                    put("visitedAt", entry.visitedAt)
                }
            )
        }
        storage.putString(KEY_HISTORY_JSON, array.toString())
    }

    companion object {
        private const val KEY_HISTORY_JSON = "history_json"
        private const val MAX_HISTORY_ENTRIES = 500
    }
}

private class SharedPreferencesHistoryStorage(context: Context) : BookmarkStorage {
    private val prefs = context.applicationContext
        .getSharedPreferences("braveo_history", Context.MODE_PRIVATE)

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
