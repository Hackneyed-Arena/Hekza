package com.hackneyed.hekza.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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

    suspend fun fetch(engine: SearchEngine, query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = engine.suggestUrl(query)
            val call = client.newCall(Request.Builder().url(url).build())
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val body = response.body?.string() ?: return@use emptyList()
                    engine.parseSuggestions(body)
                }
            } finally {
                call.cancel()
            }
        }.getOrDefault(emptyList())
    }
}
