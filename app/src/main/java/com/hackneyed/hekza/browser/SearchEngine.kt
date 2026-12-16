package com.hackneyed.hekza.browser

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Search engines offered in Settings. */
enum class SearchEngine(val id: String, val label: String) {
    GOOGLE("google", "Google"),
    DUCKDUCKGO("duckduckgo", "DuckDuckGo"),
    BING("bing", "Bing");

    fun searchUrl(query: String): String {
        val base = when (this) {
            GOOGLE -> "https://www.google.com/search?q="
            DUCKDUCKGO -> "https://duckduckgo.com/?q="
            BING -> "https://www.bing.com/search?q="
        }
        return base + URLEncoder.encode(query, "UTF-8")
    }

    fun suggestUrl(query: String): String {
        val base = when (this) {
            GOOGLE -> "https://suggestqueries.google.com/complete/search?client=firefox&q="
            DUCKDUCKGO -> "https://duckduckgo.com/ac/?type=list&q="
            BING -> "https://api.bing.com/osjson.aspx?query="
        }
        return base + URLEncoder.encode(query, "UTF-8")
    }

    fun parseSuggestions(body: String): List<String> = runCatching {
        val json = JSONArray(body)
        // Some engines return [{"phrase": "..."}], others ["query", ["...", ...]].
        val fromObjects = (0 until json.length()).mapNotNull { index ->
            (json.opt(index) as? JSONObject)
                ?.optString("phrase")
                ?.takeIf { it.isNotBlank() }
        }
        if (fromObjects.isNotEmpty()) return fromObjects

        val items = json.optJSONArray(1) ?: return emptyList()
        (0 until items.length()).mapNotNull { index ->
            items.optString(index).takeIf { it.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    companion object {
        fun fromId(id: String?): SearchEngine =
            entries.firstOrNull { it.id == id } ?: GOOGLE
    }
}
