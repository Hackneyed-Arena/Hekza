package com.hackneyed.hekza.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFilesTest {

    @Test
    fun sanitizesUnsafeCharacters() {
        assertEquals("a_b_c_d.zip", DownloadFiles.sanitizeFileName("a/b:c*d.zip"))
        assertEquals("file_name_.apk", DownloadFiles.sanitizeFileName("file_name_.apk"))
    }

    @Test
    fun blankNamesGetAFallback() {
        val name = DownloadFiles.sanitizeFileName("   ")
        assertTrue(name.startsWith("download_"))
    }

    @Test
    fun derivesFileNameFromUrl() {
        assertEquals("file.zip", DownloadFiles.fileNameFromUrl("https://example.com/a/file.zip?token=1"))
        assertEquals("movie.mp4", DownloadFiles.fileNameFromUrl("https://cdn.example.com/movie.mp4#t=10"))
    }

    @Test
    fun parsesContentDisposition() {
        assertEquals(
            "file name.zip",
            DownloadFiles.parseContentDisposition("attachment; filename=\"file name.zip\""),
        )
        assertEquals(
            "héllo.zip",
            DownloadFiles.parseContentDisposition("attachment; filename*=UTF-8''h%C3%A9llo.zip"),
        )
    }
}
