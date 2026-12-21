package com.hackneyed.hekza.browser

import com.hackneyed.hekza.util.MediaUrls

/**
 * A playlist whose part URLs were refreshed from a live segment request.
 *
 * [delta] is the changed/added query parameter set, [origin] the origin it
 * was transplanted onto.
 */
data class PlaylistRefresh(
    val playlistUrl: String,
    val parts: List<String>,
    val delta: Map<String, String>,
    val origin: String,
)

/**
 * Bounded (32) per-tab cache of captured/pending playlists and their parts.
 *
 * Signed segment URLs expire while a stream is still playing. When the browser
 * requests a segment whose query-stripped path matches a known part, the
 * differing query parameters are treated as a refreshed token and applied to
 * every part of the same origin, preserving each part's own parameters.
 */
class PendingPlaylists(private val maxEntries: Int = 32) {

    private class Entry(val playlistUrl: String, val parts: MutableList<String>) {
        var updatedAt: Long = System.currentTimeMillis()
    }

    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)
    private val lock = Any()

    /** Registers (or updates) the parts of a playlist. */
    fun register(playlistUrl: String, parts: List<String>) {
        if (playlistUrl.isBlank() || parts.isEmpty()) return
        synchronized(lock) {
            val key = playlistUrl.substringBefore('#')
            val existing = entries[key]
            val merged = if (existing == null) {
                parts.toMutableList()
            } else {
                // A part already transplanted keeps its fresher URL.
                val known = existing.parts.associateBy { MediaUrls.normalizedPath(it) }
                parts.map { known[MediaUrls.normalizedPath(it)] ?: it }.toMutableList()
            }
            val entry = Entry(playlistUrl, merged)
            entries.remove(key)
            entries[key] = entry
            trim()
        }
    }

    /**
     * Offers a resource the browser loaded. Returns the refreshed playlist
     * when one of its parts matched with a different query.
     */
    fun onResourceLoaded(url: String): PlaylistRefresh? {
        if (url.isBlank()) return null
        val loaded = url.substringBefore('#')
        val loadedPath = MediaUrls.normalizedPath(loaded)
        val loadedQuery = MediaUrls.queryParameters(loaded)
        synchronized(lock) {
            val candidates = entries.values.toList().asReversed()
            for (entry in candidates) {
                val match = entry.parts.firstOrNull { part ->
                    MediaUrls.normalizedPath(part) == loadedPath &&
                        MediaUrls.queryParameters(part) != loadedQuery
                } ?: continue
                val partQuery = MediaUrls.queryParameters(match)
                val delta = loadedQuery.filter { (name, value) -> partQuery[name] != value }
                if (delta.isEmpty()) continue
                val origin = MediaUrls.origin(loaded)
                if (origin.isEmpty()) continue
                for (index in entry.parts.indices) {
                    val part = entry.parts[index]
                    if (MediaUrls.origin(part) == origin) {
                        entry.parts[index] = MediaUrls.withQueryDelta(part, delta)
                    }
                }
                entry.updatedAt = System.currentTimeMillis()
                return PlaylistRefresh(
                    playlistUrl = entry.playlistUrl,
                    parts = entry.parts.toList(),
                    delta = delta,
                    origin = origin,
                )
            }
        }
        return null
    }

    fun partsOf(playlistUrl: String): List<String>? = synchronized(lock) {
        entries[playlistUrl.substringBefore('#')]?.parts?.toList()
    }

    fun size(): Int = synchronized(lock) { entries.size }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    private fun trim() {
        while (entries.size > maxEntries) {
            val eldest = entries.keys.firstOrNull() ?: break
            entries.remove(eldest)
        }
    }
}
