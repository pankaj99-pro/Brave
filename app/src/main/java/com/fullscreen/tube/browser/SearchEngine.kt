package com.fullscreen.tube.browser

import java.net.URLEncoder

enum class SearchEngine(
    val key: String,
    val displayName: String,
    val searchUrlPrefix: String
) {
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q="),
    DUCKDUCKGO("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q="),
    GOOGLE("google", "Google", "https://www.google.com/search?q="),
    BING("bing", "Bing", "https://www.bing.com/search?q="),
    STARTPAGE("startpage", "Startpage", "https://www.startpage.com/sp/search?query="),
    ECOSIA("ecosia", "Ecosia", "https://www.ecosia.org/search?q=");

    fun buildSearchUrl(query: String): String =
        searchUrlPrefix + URLEncoder.encode(query.trim(), "UTF-8")

    companion object {
        fun fromKey(key: String?): SearchEngine =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: DUCKDUCKGO
    }
}
