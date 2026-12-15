package com.hackneyed.hekza.util

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {

    @Test
    fun bytesUsesReadableUnits() {
        assertEquals("512 B", Format.bytes(512L))
        assertEquals("1.0 KB", Format.bytes(1_024L))
        assertEquals("5.5 MB", Format.bytes((5.5 * 1024 * 1024).toLong()))
        assertEquals("14 MB", Format.bytes((14.2 * 1024 * 1024).toLong()))
        assertEquals("2.39 GB", Format.bytes(2_566_000_000L))
    }

    @Test
    fun speedIsIdleAtZero() {
        assertEquals("Idle", Format.speed(0L))
        assertEquals("1.0 MB/s", Format.speed(1024L * 1024L))
    }
}
