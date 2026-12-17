package com.hackneyed.hekza.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SegmentPlanTest {

    @Test
    fun createCoversTheWholeFileContiguously() {
        val plan = SegmentPlan.create(1_000L, 8)

        assertEquals(8, plan.segments.size)
        assertEquals(0L, plan.segments.first().start)
        assertEquals(999L, plan.segments.last().end)
        assertEquals(0L, plan.totalDone())
        plan.segments.zipWithNext().forEach { (a, b) ->
            assertEquals(a.end + 1, b.start)
        }
    }

    @Test
    fun createClampsSegmentsToFileSize() {
        val plan = SegmentPlan.create(3L, 8)
        assertEquals(3, plan.segments.size)
    }

    @Test
    fun unknownSizeProducesSingleOpenSegment() {
        val plan = SegmentPlan.create(-1L, 8)
        assertEquals(1, plan.segments.size)
        assertEquals(-1L, plan.segments.single().end)
    }

    @Test
    fun serializeAndRestorePreservesProgress() {
        val plan = SegmentPlan.create(1_000L, 4)
        plan.segments[0].done.set(100L)
        plan.segments[1].done.set(50L)

        val restored = SegmentPlan.restore(
            serialized = plan.serialize(),
            totalBytes = 1_000L,
            targetSize = 600L,
            fresh = false,
        )

        assertNotNull(restored)
        assertEquals(150L, restored!!.totalDone())
        assertEquals(4, restored.segments.size)
    }

    @Test
    fun restoreRejectsStateWhenTheFileIsGone() {
        val plan = SegmentPlan.create(1_000L, 4)
        plan.segments[2].done.set(100L)

        assertNull(
            SegmentPlan.restore(
                serialized = plan.serialize(),
                totalBytes = 1_000L,
                targetSize = 0L,
                fresh = false,
            ),
        )
    }

    @Test
    fun singleSegmentCoversTheWholeFile() {
        val plan = SegmentPlan.create(10L, 1)
        assertEquals(1, plan.segments.size)
        assertEquals(0L, plan.segments.single().start)
        assertEquals(9L, plan.segments.single().end)
    }

    @Test
    fun segmentCountIsCapped() {
        assertEquals(32, SegmentPlan.create(1_000L, 100).segments.size)
    }

    @Test
    fun restoreRejectsCorruptOrFreshState() {
        val plan = SegmentPlan.create(1_000L, 4)

        assertNull(SegmentPlan.restore("", 1_000L, 0L, fresh = false))
        assertNull(SegmentPlan.restore("0:100:200", 1_000L, 0L, fresh = false))
        assertNull(SegmentPlan.restore("nonsense", 1_000L, 0L, fresh = false))
        assertNull(SegmentPlan.restore(plan.serialize(), 1_000L, 1_000L, fresh = true))
        assertNull(SegmentPlan.restore(plan.serialize(), 2_000L, 1_000L, fresh = false))
    }
}
