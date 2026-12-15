package com.hackneyed.hekza.downloader

import java.util.concurrent.atomic.AtomicLong

/** One byte range of a file, with the number of bytes already written. */
class Segment(
    val start: Long,
    val end: Long,
    initialDone: Long,
) {
    val done = AtomicLong(initialDone)

    val length: Long get() = end - start + 1

    /** Absolute file offset the next byte belongs at. */
    val writePosition: Long get() = start + done.get()
}

/**
 * The segment layout of a download. Serialized into Room so a paused download
 * can pick up exactly where every parallel connection stopped.
 */
class SegmentPlan(val segments: List<Segment>) {

    fun totalDone(): Long = segments.sumOf { it.done.get() }

    fun serialize(): String = segments.joinToString(";") { "${it.start}:${it.end}:${it.done.get()}" }

    companion object {
        fun create(totalBytes: Long, requestedSegments: Int): SegmentPlan {
            if (totalBytes <= 0L) return SegmentPlan(listOf(Segment(0, -1, 0)))
            val count = if (totalBytes < requestedSegments) {
                totalBytes.toInt().coerceAtLeast(1)
            } else {
                requestedSegments.coerceIn(1, 32)
            }
            val segments = (0 until count).map { index ->
                val start = index * totalBytes / count
                val end = (index + 1) * totalBytes / count - 1
                Segment(start, end, 0)
            }
            return SegmentPlan(segments)
        }

        /**
         * Rebuild a plan from persisted state. Returns null when the state is
         * stale (different size, missing file content, corrupt data) so the
         * caller starts cleanly from zero.
         */
        fun restore(
            serialized: String,
            totalBytes: Long,
            targetSize: Long,
            fresh: Boolean,
        ): SegmentPlan? {
            if (fresh || serialized.isBlank() || totalBytes <= 0L) return null
            val segments = ArrayList<Segment>()
            var expectedStart = 0L
            for (part in serialized.split(';')) {
                val fields = part.split(':')
                if (fields.size != 3) return null
                val start = fields[0].toLongOrNull() ?: return null
                val end = fields[1].toLongOrNull() ?: return null
                val done = fields[2].toLongOrNull() ?: return null
                if (start != expectedStart) return null
                if (end < start || end >= totalBytes) return null
                if (done < 0 || done > end - start + 1) return null
                segments += Segment(start, end, done)
                expectedStart = end + 1
            }
            if (segments.isEmpty() || expectedStart != totalBytes) return null
            val highestWritten = segments
                .filter { it.done.get() > 0L }
                .maxOfOrNull { it.start + it.done.get() }
                ?: 0L
            if (targetSize < highestWritten) return null
            return SegmentPlan(segments)
        }
    }
}

class RangeNotSupportedException : java.io.IOException("Server does not support range requests")
