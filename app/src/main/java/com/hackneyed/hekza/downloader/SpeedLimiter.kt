package com.hackneyed.hekza.downloader

import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coarse global bandwidth limiter shared by every connection. The limit is
 * read on each chunk, so changing it in Settings applies to running downloads.
 * A limit of 0 means unlimited.
 */
class SpeedLimiter(private val limitBytesPerSecond: () -> Long) {

    private val mutex = Mutex()
    private var windowStart = SystemClock.elapsedRealtime()
    private var windowBytes = 0L

    suspend fun acquire(bytes: Int) {
        val limit = limitBytesPerSecond()
        if (limit <= 0L || bytes <= 0) return
        mutex.withLock {
            val now = SystemClock.elapsedRealtime()
            if (now - windowStart >= WINDOW_MS) {
                windowStart = now
                windowBytes = 0L
            }
            windowBytes += bytes
            val expected = windowBytes * 1000L / limit
            val elapsed = now - windowStart
            if (expected > elapsed) delay(expected - elapsed)
        }
    }

    companion object {
        private const val WINDOW_MS = 1000L
    }
}
