package com.hackneyed.hekza.downloader.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContainerDetectorTest {

    private fun bytes(vararg values: Int): ByteArray =
        ByteArray(values.size) { values[it].toByte() }

    @Test
    fun detectsFragmentedMp4() {
        val header = bytes(0, 0, 0, 24, 'f'.code, 't'.code, 'y'.code, 'p'.code, 'i'.code, 's'.code)
        assertEquals(ContainerFormat.FMP4, ContainerDetector.detect(header))
        assertTrue(ContainerDetector.isDirectlyConcatenable(ContainerFormat.FMP4))
    }

    @Test
    fun detectsMpegTsByRepeatingSyncByte() {
        val header = ByteArray(377)
        header[0] = 0x47
        header[188] = 0x47
        assertEquals(ContainerFormat.MPEG_TS, ContainerDetector.detect(header))
        assertFalse(ContainerDetector.isDirectlyConcatenable(ContainerFormat.MPEG_TS))
    }

    @Test
    fun detectsAdtsAac() {
        assertEquals(
            ContainerFormat.ADTS_AAC,
            ContainerDetector.detect(bytes(0xFF, 0xF1, 0x50, 0x80)),
        )
    }

    @Test
    fun detectsWebm() {
        assertEquals(
            ContainerFormat.WEBM,
            ContainerDetector.detect(bytes(0x1A, 0x45, 0xDF, 0xA3, 0x01, 0x00)),
        )
    }

    @Test
    fun detectsMp3() {
        assertEquals(ContainerFormat.MP3, ContainerDetector.detect(bytes('I'.code, 'D'.code, '3'.code)))
    }

    @Test
    fun fallsBackToUnknown() {
        assertEquals(ContainerFormat.UNKNOWN, ContainerDetector.detect(bytes(0, 0, 0, 0)))
        assertEquals(ContainerFormat.UNKNOWN, ContainerDetector.detect(ByteArray(0)))
    }
}
