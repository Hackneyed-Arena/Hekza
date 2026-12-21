package com.hackneyed.hekza.util

/**
 * Process-wide map of refreshed stream part URLs.
 *
 * The browser learns a fresh signed token when the player loads a segment
 * (see the pending-playlist cache) and records every updated part here. The
 * download engine then substitutes the refreshed URL for the stale one in the
 * playlist it parses, while a download is prepared or resumed in the same
 * process. It is bounded and best effort: after a process restart the
 * downloader simply re-fetches the original playlist.
 */
object PlaylistTokens {

    private const val MAX_ENTRIES = 4096

    private val entries = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_ENTRIES
    }

    /** Records the current (query-bearing) form of each part URL. */
    fun record(parts: List<String>) {
        synchronized(entries) {
            parts.forEach { part ->
                if (part.isNotBlank()) entries[MediaUrls.normalizedPath(part)] = part
            }
        }
    }

    /** Returns the refreshed form of [url], or [url] when nothing is known. */
    fun apply(url: String): String =
        synchronized(entries) { entries[MediaUrls.normalizedPath(url)] } ?: url

    fun size(): Int = synchronized(entries) { entries.size }

    fun clear() {
        synchronized(entries) { entries.clear() }
    }
}
