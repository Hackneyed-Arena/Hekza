package com.hackneyed.hekza.util

import java.util.Locale
import kotlin.math.roundToInt

object Format {
    fun bytes(value: Long): String {
        if (value < 0) return "Unknown"
        if (value < 1024) return "$value B"
        val kb = value / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) {
            return if (mb < 10) {
                String.format(Locale.US, "%.1f MB", mb)
            } else {
                "${mb.roundToInt()} MB"
            }
        }
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun speed(bytesPerSecond: Long): String {
        if (bytesPerSecond <= 0) return "Idle"
        if (bytesPerSecond < 1024) return "$bytesPerSecond B/s"
        val kb = bytesPerSecond / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB/s", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB/s", mb)
        return String.format(Locale.US, "%.2f GB/s", mb / 1024.0)
    }
}
