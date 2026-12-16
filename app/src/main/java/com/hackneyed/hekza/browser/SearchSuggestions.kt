package com.hackneyed.hekza.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Search query completions. Failures are silent: suggestions are a
 * convenience, never a blocker for typing a URL.
 */
object SearchSuggestions {

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://suggestqueries.google.com/complete/search?client=firefox&q=" +
                URLEncoder.encode(query, "UTF-8")
            val call = client.newCall(Request.Builder().url(url).build())
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body?.string() ?: return@use emptyList()
                    val json = JSONArray(body)
                    val items = json.optJSONArray(1) ?: return@use emptyList()
                    (0 until items.length())
                        .mapNotNull { index ->
                            items.optString(index).takeIf { it.isNotBlank() }
                        }
                }
            } finally {
                call.cancel()
            }
        }.getOrDefault(emptyList())
    }
}
