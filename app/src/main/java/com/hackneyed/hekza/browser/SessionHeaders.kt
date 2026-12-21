package com.hackneyed.hekza.browser

import java.util.concurrent.ConcurrentHashMap

/**
 * Per-tab cache of the request headers the browser sent for a URL. The
 * downloader replays them so a captured media URL is fetched with the same
 * session (referer, origin, user agent, cookies) the player used.
 *
 * `shouldInterceptRequest` runs on a background thread, so the store is a
 * concurrent map.
 */
class SessionHeaders {

    private val byUrl = ConcurrentHashMap<String, Map<String, String>>()

    fun record(url: String, headers: Map<String, String>?) {
        if (headers.isNullOrEmpty()) return
        val filtered = headers.filterKeys { key ->
            ALLOWED.any { it.equals(key, ignoreCase = true) }
        }
        if (filtered.isNotEmpty()) byUrl[url] = filtered
    }

    fun forUrl(url: String): Map<String, String> = byUrl[url].orEmpty()

    fun clear() = byUrl.clear()

    private companion object {
        val ALLOWED = setOf("Referer", "Origin", "User-Agent", "Cookie")
    }
}
