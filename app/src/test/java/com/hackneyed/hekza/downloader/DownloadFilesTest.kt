package com.hackneyed.hekza.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadFilesTest {

    @get:Rule
    val temp = TemporaryFolder()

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

    @Test
    fun rootUrlFallsBackToTheHost() {
        assertEquals("example.com", DownloadFiles.fileNameFromUrl("https://example.com/"))
    }

    @Test
    fun decodesEncodedFileNames() {
        assertEquals("a b.zip", DownloadFiles.fileNameFromUrl("https://example.com/a%20b.zip?x=1"))
    }

    @Test
    fun parsesUnquotedContentDisposition() {
        assertEquals(
            "plain.zip",
            DownloadFiles.parseContentDisposition("attachment; filename=plain.zip"),
        )
        assertEquals(null, DownloadFiles.parseContentDisposition(null))
    }

    @Test
    fun reservesUniqueFileNames() {
        val first = DownloadFiles.reserveUniqueFile(temp.root, "movie.mp4")
        assertEquals("movie.mp4", first.name)
        assertTrue(first.exists())

        val second = DownloadFiles.reserveUniqueFile(temp.root, "movie.mp4")
        assertEquals("movie (1).mp4", second.name)

        val third = DownloadFiles.reserveUniqueFile(temp.root, "movie.mp4")
        assertEquals("movie (2).mp4", third.name)
    }

    @Test
    fun reservesUniqueNamesWithoutExtension() {
        DownloadFiles.reserveUniqueFile(temp.root, "README")
        val second = DownloadFiles.reserveUniqueFile(temp.root, "README")
        assertEquals("README (1)", second.name)
    }
}
